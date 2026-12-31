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

package dev.dawnofwar911.enhancedglance.smartspace.provider

import dev.dawnofwar911.enhancedglance.smartspace.model.withSubtitle
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceSubtitle
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.units.GlanceUnits
import dev.dawnofwar911.enhancedglance.prefs.get
import dev.dawnofwar911.enhancedglance.widget.GlanceWidgetProvider
import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.content.getSystemService
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceBackoff
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceNet
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceMeteoAlarm
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceWarnings
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceAction
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import dev.dawnofwar911.enhancedglance.R
import java.util.Date
import kotlinx.coroutines.CancellationException
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceLocation
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow

/**
 * Fold Launcher: Met Office severe weather warnings for your region on At a Glance
 * (see [GlanceWarnings]). The region comes from the phone's last known coarse location, or is
 * picked in At a Glance settings. Feed checked every 15 min. Tap opens the Met Office warnings page.
 *
 * Enhanced Glance: the feed is fetched in the 15-minute refresh job (GlanceNet keeps it on disk) and
 * read from there on redraws; the widget redraws when a warning starts or ends. Falls back to the
 * location kept when the app was last opened.
 */
class WeatherWarningProvider(context: Context) :
    SmartspaceDataSource(
        context,
        R.string.smartspace_weather_warnings,
        GlancePrefs.weatherWarnings,
    ) {

    private val icon = Icon.createWithResource(context, R.drawable.ic_smartspace_weather_warning)
    private val store = context.getSharedPreferences(STORE, Context.MODE_PRIVATE)

    override val usesNetwork: Boolean = true

    private val backoff = GlanceBackoff()
    private var retryAt = 0L

    override suspend fun snapshot(env: Env): Snapshot {
        val now = System.currentTimeMillis()
        val setting = env.prefs[GlancePrefs.weatherWarningRegion]
        // Enhanced Glance: the Met Office in the UK, MeteoAlarm elsewhere in Europe (or as chosen).
        val here = lastLocation()?.let { it.latitude to it.longitude } ?: GlanceLocation.last(context, env.prefs)
        val place = here?.let { (lat, lon) -> placeAt(lat, lon, env.network) }
        val source = GlanceWarnings.chooseSource(env.prefs[GlancePrefs.weatherWarningSource], setting, place?.country, here?.first, here?.second)
            ?: if (env.prefs[GlancePrefs.weatherWarningCountry] != GlanceWarnings.SOURCE_AUTO) {
                GlanceWarnings.Source.METEOALARM
            } else {
                GlanceWarnings.Source.MET_OFFICE
            }
        if (source == GlanceWarnings.Source.METEOALARM) return meteoAlarm(env, place, now)
        val region = regionFor(setting, env)
            ?: return Snapshot(emptyList(), fetchAt = now + GlanceWarnings.REFRESH_MS)
        val online = env.network && now >= retryAt
        val warnings = try {
            GlanceWarnings.parse(GlanceNet.get(context, region.feedUrl, GlanceWarnings.REFRESH_MS, network = online), now)
                .also { if (online) backoff.success() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "Warnings feed unavailable: ${e.javaClass.simpleName}")
            if (online) retryAt = now + backoff.failure()
            emptyList()
        }
        return snapshotOf(GlanceWarnings.relevant(warnings, now), context.getString(regionName(region)), region.feedUrl, now)
    }

    private fun snapshotOf(live: List<GlanceWarnings.Warning>, area: String?, url: String, now: Long): Snapshot {
        val nextEnd = live.mapNotNull { it.until }.filter { it > now }.minOrNull()
        val nextStart = live.mapNotNull { it.from }.filter { it > now }.minOrNull()
        return Snapshot(
            listOfNotNull(live.firstOrNull()?.let { toTarget(it, live.size - 1, area, now) }),
            redrawAt = listOfNotNull(nextEnd, nextStart).minOrNull()?.plus(50),
            fetchAt = maxOf(
                (GlanceNet.fetchedAt(context, url) ?: 0L) + GlanceWarnings.REFRESH_MS,
                retryAt,
            ),
        )
    }

    /** Enhanced Glance: MeteoAlarm's country feed, the user's area only. */
    private suspend fun meteoAlarm(env: Env, place: Place?, now: Long): Snapshot {
        val country = env.prefs[GlancePrefs.weatherWarningCountry].takeIf { it != GlanceWarnings.SOURCE_AUTO } ?: place?.country
        val url = country?.let { GlanceMeteoAlarm.feedUrl(it) } ?: return Snapshot(emptyList(), fetchAt = now + GlanceWarnings.REFRESH_MS)
        val typed = env.prefs[GlancePrefs.weatherWarningArea].split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val names = typed.ifEmpty { place?.names.orEmpty() }
        val online = env.network && now >= retryAt
        val warnings = try {
            GlanceMeteoAlarm.forArea(GlanceMeteoAlarm.parse(GlanceNet.get(context, url, GlanceWarnings.REFRESH_MS, network = online)), names)
                .also { if (online) backoff.success() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e !is GlanceNet.OfflineException) Log.d(TAG, "MeteoAlarm feed unavailable: ${e.javaClass.simpleName}")
            if (online) retryAt = now + backoff.failure()
            emptyList()
        }
        return snapshotOf(GlanceWarnings.relevant(warnings, now), typed.firstOrNull() ?: place?.names?.firstOrNull(), url, now)
    }

    /** Enhanced Glance: the country and area names around a location (Android's Geocoder, cached per ~1 km). */
    private data class Place(val country: String?, val names: List<String>)

    @Suppress("DEPRECATION") // the listener form is API 33+; refresh jobs run off the main thread
    private suspend fun placeAt(lat: Double, lon: Double, network: Boolean): Place? = withContext(Dispatchers.IO) {
        val key = String.format(Locale.ROOT, "%.2f,%.2f", lat, lon)
        store.getString(KEY_PLACE, null)?.split('|')?.takeIf { it.size == 3 && it[0] == key }?.let { parts ->
            return@withContext Place(parts[1].ifEmpty { null }, parts[2].split(';').filter { it.isNotEmpty() })
        }
        if (!network || !Geocoder.isPresent()) return@withContext null
        val address = runCatching { Geocoder(context, Locale.ENGLISH).getFromLocation(lat, lon, 1)?.firstOrNull() }.getOrNull()
            ?: return@withContext null
        val names = listOfNotNull(address.subAdminArea, address.adminArea, address.locality, address.subLocality)
            .map { it.replace("|", " ").replace(";", " ") }.distinct()
        val place = Place(address.countryCode?.uppercase(Locale.ROOT), names)
        store.edit { putString(KEY_PLACE, "$key|${place.country.orEmpty()}|${names.joinToString(";")}") }
        place
    }

    /** A chosen region, else the one around the last known location, else the last one found. */
    private suspend fun regionFor(setting: String, env: Env): GlanceWarnings.Region? {
        GlanceWarnings.Region.fromCode(setting)?.let { return it }
        val found = (lastLocation()?.let { it.latitude to it.longitude } ?: GlanceLocation.last(context, env.prefs))
            ?.let { (lat, lon) -> GlanceWarnings.Region.nearest(lat, lon) }
        if (found != null) {
            store.edit { putString(KEY_LAST_REGION, found.code) }
            return found
        }
        return GlanceWarnings.Region.fromCode(store.getString(KEY_LAST_REGION, null))
    }

    @SuppressLint("MissingPermission") // checked by hasLocation(), and SecurityException is caught
    private fun lastLocation(): Location? {
        if (!hasLocation()) return null
        val manager = context.getSystemService<LocationManager>() ?: return null
        return try {
            manager.getProviders(true)
                .mapNotNull { manager.getLastKnownLocation(it) }
                .maxByOrNull { it.time }
        } catch (e: SecurityException) {
            Log.d(TAG, "Location not allowed")
            null
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    private fun toTarget(w: GlanceWarnings.Warning, more: Int, area: String?, now: Long): SmartspaceTarget {
        val level = context.getString(
            when (w.level) {
                GlanceWarnings.Level.YELLOW -> R.string.smartspace_warning_yellow
                GlanceWarnings.Level.AMBER -> R.string.smartspace_warning_amber
                GlanceWarnings.Level.RED -> R.string.smartspace_warning_red
            },
        )
        val title = when {
            w.from != null && w.from > now -> context.getString(R.string.smartspace_warning_from, level, w.type, dayTime(w.from))
            w.until != null -> context.getString(R.string.smartspace_warning_until, level, w.type, dayTime(w.until))
            else -> context.getString(R.string.smartspace_warning, level, w.type)
        }
        // Enhanced Glance: the area is a detail that goes first when room is short (the wide panel
        // names it too); "+1 more" stays longer.
        val subtitle = listOf(
            GlanceSubtitle.part(area, priority = GlanceSubtitle.LOW),
            if (more > 0) GlanceSubtitle.part(context.resources.getQuantityString(R.plurals.smartspace_warning_more, more, more)) else null,
        )
        return SmartspaceTarget(
            id = "metoffice-${w.level}-${w.type}-${w.from}",
            headerAction = SmartspaceAction(
                id = "metofficeAction-${w.level}-${w.type}-${w.from}-${w.until}",
                icon = icon,
                title = title,
                intent = Intent(Intent.ACTION_VIEW, Uri.parse(w.link ?: GlanceWarnings.WARNINGS_PAGE)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            ).withSubtitle(subtitle),
            score = w.level.score,
            featureType = SmartspaceTarget.FeatureType.FEATURE_SEVERE_WEATHER_ALERT,
            // Enhanced Glance: the wide card's panel, for what the card can't hold: from and until, the
            // local areas covered, who issued it. What the card already says is left out when drawn
            // (GlanceWide.dedupe), so the start time goes when the title has it.
            wide = GlanceWide.Detail.Stats(
                stats = listOfNotNull(
                    GlanceWide.Stat(
                        value = w.from?.takeIf { it > now }?.let { dayTime(it) } ?: context.getString(R.string.wide_now),
                        label = context.getString(R.string.wide_from),
                    ),
                    w.until?.let { GlanceWide.Stat(value = dayTime(it), label = context.getString(R.string.wide_until), accent = true) },
                ),
                chips = listOfNotNull(area?.takeIf { it.isNotBlank() }, w.issuer),
                caption = w.areas,
            ),
        )
    }

    /** "18:00" today, else "Tue 18:00". */
    private fun dayTime(t: Long): String {
        val time = GlanceUnits.shortTime(context, t)
        return if (DateUtils.isToday(t)) time else "${DateFormat.format("EEE", t)} $time"
    }

    override fun sample(now: Long): List<SmartspaceTarget> {
        val until = now + 5 * 60 * 60_000L
        val warning = GlanceWarnings.Warning(
            GlanceWarnings.Level.YELLOW,
            context.getString(R.string.smartspace_sample_warning_type),
            now - 60 * 60_000L,
            until,
            null,
        )
        return listOf(toTarget(warning, 0, context.getString(regionName(GlanceWarnings.Region.LONDON_SOUTH_EAST)), now))
    }

    private fun hasLocation() =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    // Only "Automatic" needs location; a chosen region needs nothing.
    // Enhanced Glance: nor does a chosen MeteoAlarm country with the area typed in.
    override fun requiresSetup(prefs: androidx.datastore.preferences.core.Preferences): Boolean =
        prefs[GlancePrefs.weatherWarningRegion] == GlanceWarnings.REGION_AUTO && !hasLocation() &&
            !(prefs[GlancePrefs.weatherWarningCountry] != GlanceWarnings.SOURCE_AUTO && prefs[GlancePrefs.weatherWarningArea].isNotBlank())

    override val setupPermission: String = Manifest.permission.ACCESS_COARSE_LOCATION

    companion object {
        private const val TAG = "WeatherWarnings"
        private const val STORE = "fold_glance_weather_warnings"
        private const val KEY_LAST_REGION = "last_region"
        private const val KEY_PLACE = "place"

        fun regionName(region: GlanceWarnings.Region): Int = when (region) {
            GlanceWarnings.Region.ORKNEY_SHETLAND -> R.string.metoffice_region_os
            GlanceWarnings.Region.HIGHLANDS_EILEAN_SIAR -> R.string.metoffice_region_he
            GlanceWarnings.Region.GRAMPIAN -> R.string.metoffice_region_gr
            GlanceWarnings.Region.STRATHCLYDE -> R.string.metoffice_region_st
            GlanceWarnings.Region.CENTRAL_TAYSIDE_FIFE -> R.string.metoffice_region_ta
            GlanceWarnings.Region.DUMFRIES_LOTHIAN_BORDERS -> R.string.metoffice_region_dg
            GlanceWarnings.Region.NORTHERN_IRELAND -> R.string.metoffice_region_ni
            GlanceWarnings.Region.WALES -> R.string.metoffice_region_wl
            GlanceWarnings.Region.NORTH_WEST_ENGLAND -> R.string.metoffice_region_nw
            GlanceWarnings.Region.NORTH_EAST_ENGLAND -> R.string.metoffice_region_ne
            GlanceWarnings.Region.YORKSHIRE_HUMBER -> R.string.metoffice_region_yh
            GlanceWarnings.Region.WEST_MIDLANDS -> R.string.metoffice_region_wm
            GlanceWarnings.Region.EAST_MIDLANDS -> R.string.metoffice_region_em
            GlanceWarnings.Region.EAST_OF_ENGLAND -> R.string.metoffice_region_ee
            GlanceWarnings.Region.SOUTH_WEST_ENGLAND -> R.string.metoffice_region_sw
            GlanceWarnings.Region.LONDON_SOUTH_EAST -> R.string.metoffice_region_se
        }
    }
}
