/*
 * Copyright (c) 2024, Lawnchair
 * Copyright (c) 2026 dawnofwar911 (Origami / Enhanced Glance changes)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.dawnofwar911.enhancedglance.smartspace.glance

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import androidx.datastore.preferences.core.Preferences
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import java.util.Locale
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Enhanced Glance: the phone's coarse location for rain and weather. Origami's RainProvider reads
 * the last known location while the home screen is in front. A widget usually draws in the
 * background, where Android only hands out a location with "Allow all the time", so the last one
 * seen (rounded to about 1 km) is kept and used until a newer one arrives.
 */
object GlanceLocation {

    fun hasPermission(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun hasBackground(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Latitude and longitude, from the system if it has one for us now, else the last one kept. */
    suspend fun last(context: Context, prefs: Preferences): Pair<Double, Double>? {
        if (!hasPermission(context)) return null
        system(context)?.let { fresh ->
            val text = format(fresh)
            if (text != prefs[GlancePrefs.lastLocation]) GlancePrefs.get(context).set(GlancePrefs.lastLocation, text)
            return fresh
        }
        return parse(prefs[GlancePrefs.lastLocation])
    }

    /**
     * Enhanced Glance (weather on the move): a location and where it came from. [fresh] (a network
     * refresh) asks Android for a current one when the last known is older than [FRESH_AFTER_MS]
     * or missing, which matters when driving: no app may have asked for a location for a while.
     * Falls back to the last one kept. [source] is "system", "current" or "kept"; [ageMs] is null
     * for a kept one. Never logged with its coordinates.
     */
    data class Fix(val lat: Double, val lon: Double, val source: String, val ageMs: Long?)

    suspend fun fix(context: Context, prefs: Preferences, now: Long, fresh: Boolean): Fix? {
        if (!hasPermission(context)) return null
        val last: Location? = systemLocation(context)
        val asked: Location? =
            if (fresh && (last == null || now - last.time > FRESH_AFTER_MS)) current(context) else null
        val loc: Location? = asked ?: last
        if (loc != null) {
            val text = format(loc.latitude to loc.longitude)
            if (text != prefs[GlancePrefs.lastLocation]) GlancePrefs.get(context).set(GlancePrefs.lastLocation, text)
            val source = if (asked != null) "current" else "system"
            return Fix(loc.latitude, loc.longitude, source, (now - loc.time).coerceAtLeast(0L))
        }
        return parse(prefs[GlancePrefs.lastLocation])?.let { Fix(it.first, it.second, "kept", null) }
    }

    /** "coarse", "coarse+background", "none": for the weather log line (fine is never asked for). */
    fun permissionText(context: Context): String = when {
        !hasPermission(context) -> "none"
        hasBackground(context) -> "coarse+background"
        else -> "coarse"
    }

    /** Called while the app is in front, where Android always answers. */
    suspend fun remember(context: Context) {
        val fresh = system(context) ?: return
        GlancePrefs.get(context).set(GlancePrefs.lastLocation, format(fresh))
    }

    private fun system(context: Context): Pair<Double, Double>? =
        systemLocation(context)?.let { it.latitude to it.longitude }

    @SuppressLint("MissingPermission") // checked by hasPermission(), and SecurityException is caught
    private fun systemLocation(context: Context): Location? {
        if (!hasPermission(context)) return null
        val manager = context.getSystemService<LocationManager>() ?: return null
        return try {
            manager.getProviders(true)
                .mapNotNull { manager.getLastKnownLocation(it) }
                .maxByOrNull { it.time }
        } catch (e: SecurityException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    /** One current location from the fused (else network) provider, or null within [CURRENT_TIMEOUT_MS]. */
    @SuppressLint("MissingPermission") // checked by hasPermission(), and SecurityException is caught
    private suspend fun current(context: Context): Location? {
        if (!hasPermission(context)) return null
        val manager = context.getSystemService<LocationManager>() ?: return null
        val provider = listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .firstOrNull { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) } ?: return null
        return withTimeoutOrNull(CURRENT_TIMEOUT_MS) {
            suspendCancellableCoroutine<Location?> { cont ->
                val signal = CancellationSignal()
                cont.invokeOnCancellation { runCatching { signal.cancel() } }
                try {
                    manager.getCurrentLocation(provider, signal, context.mainExecutor) { location: Location? ->
                        if (cont.isActive) cont.resume(location)
                    }
                } catch (e: SecurityException) {
                    if (cont.isActive) cont.resume(null)
                } catch (e: IllegalArgumentException) {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
    }

    /** A last known location older than this makes a network refresh ask for a current one. */
    private const val FRESH_AFTER_MS = 10 * 60_000L
    private const val CURRENT_TIMEOUT_MS = 6_000L

    private fun format(p: Pair<Double, Double>) =
        String.format(Locale.ROOT, "%.2f,%.2f", p.first, p.second)

    private fun parse(text: String): Pair<Double, Double>? {
        val parts = text.split(',')
        if (parts.size != 2) return null
        val lat = parts[0].toDoubleOrNull() ?: return null
        val lon = parts[1].toDoubleOrNull() ?: return null
        return lat to lon
    }
}
