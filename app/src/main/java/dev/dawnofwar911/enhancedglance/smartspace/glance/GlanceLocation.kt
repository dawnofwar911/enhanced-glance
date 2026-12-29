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
import android.location.LocationManager
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import androidx.datastore.preferences.core.Preferences
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import java.util.Locale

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

    /** Called while the app is in front, where Android always answers. */
    suspend fun remember(context: Context) {
        val fresh = system(context) ?: return
        GlancePrefs.get(context).set(GlancePrefs.lastLocation, format(fresh))
    }

    @SuppressLint("MissingPermission") // checked by hasPermission(), and SecurityException is caught
    private fun system(context: Context): Pair<Double, Double>? {
        if (!hasPermission(context)) return null
        val manager = context.getSystemService<LocationManager>() ?: return null
        return try {
            manager.getProviders(true)
                .mapNotNull { manager.getLastKnownLocation(it) }
                .maxByOrNull { it.time }
                ?.let { it.latitude to it.longitude }
        } catch (e: SecurityException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
    }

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
