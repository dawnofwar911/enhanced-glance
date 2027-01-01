/*
 * Copyright (C) 2026 dawnofwar911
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

import android.content.ComponentName
import dev.dawnofwar911.enhancedglance.units.GlanceUnits
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.util.Log
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceLocation
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceNet
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceBackoff
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceBold
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceWeather
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceWeatherLog
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceWeatherLogStore
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceWeatherPlan
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceAction
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceScores
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide
import kotlinx.coroutines.CancellationException

/**
 * Enhanced Glance: the date card with the weather, in place of Origami's SmartspaceWidgetReader
 * (which reads Google's At a Glance widget). Shaped exactly like that card: an empty title (the
 * card shows the date), the temperature as the subtitle with the conditions icon, score 0, so it
 * sits behind every other card. Without weather (off, no location yet, offline) it is the plain
 * date card, like Origami's stand-in while the widget loads.
 */
class WeatherProvider(context: Context) :
    SmartspaceDataSource(
        context,
        R.string.smartspace_weather,
        GlancePrefs.weather,
    ) {

    override val usesNetwork = true

    override val disabledTargets: List<SmartspaceTarget> get() = listOf(dateTarget(null))

    /** A failed fetch's backoff (this process): no new fetch is asked for before [retryAt]. */
    private val backoff = GlanceBackoff()
    @Volatile private var retryAt = 0L

    init {
        GlanceWeatherLogStore.install(context)
    }

    /**
     * Enhanced Glance (weather on the move, 31 Dec 2026): the date card's weather is for the place
     * of the last good reading until the phone is more than [GlanceWeatherPlan.MOVE_KM] from it;
     * when the new place can't be fetched yet (a redraw never uses the network) or a fetch fails,
     * the last good reading stays on the card (up to [GlanceWeatherPlan.KEEP_MS]) and a fetch is
     * asked for. Every step goes to [GlanceWeatherLog] (no coordinates or places).
     */
    override suspend fun snapshot(env: Env): Snapshot {
        val kept = withContext(Dispatchers.IO) { loadKept(context) }
        val fix = GlanceLocation.fix(context, env.prefs, env.now, fresh = env.network)
        val here = fix?.let { GlanceWeatherPlan.Point(round2(it.lat), round2(it.lon)) }
        val query = GlanceWeatherPlan.query(here, kept?.point)
        if (query == null) {
            GlanceWeatherLog.add("no place: location permission ${GlanceLocation.permissionText(context)}, no fix and no kept reading; date only")
            return Snapshot(disabledTargets)
        }
        val fahrenheit = GlanceUnits.fahrenheit()
        val url = GlanceWeather.url(query.point.lat, query.point.lon, fahrenheit)
        var failure: String? = null
        val body = try {
            GlanceNet.get(context, url, GlanceWeather.MAX_AGE_MS, network = env.network)
        } catch (e: CancellationException) {
            throw e
        } catch (e: GlanceNet.OfflineException) {
            failure = "not fetched yet (redraw, no network use)"
            null
        } catch (e: Exception) {
            failure = "fetch failed: ${e.javaClass.simpleName}${(e as? GlanceNet.HttpException)?.code?.let { " $it" } ?: ""}"
            null
        }
        val fetchedAt = if (body != null) GlanceNet.fetchedAt(context, url) ?: env.now else 0L
        val parsed = body?.let { runCatching { GlanceWeather.parse(it, fahrenheit) }.getOrNull() }
        if (body != null && parsed == null) failure = "response without current weather"
        val fetched = if (body != null && parsed != null) GlanceWeatherPlan.Reading(query.point, fetchedAt, fahrenheit, body) else null
        // A network run that got nothing new (a stale copy on failure counts as a failure too).
        val fetchFailed = env.network && (fetched == null || env.now - fetchedAt >= GlanceWeather.MAX_AGE_MS)
        if (env.network) {
            if (fetchFailed) {
                retryAt = env.now + backoff.failure()
                if (failure == null) failure = "fetch failed: stale copy only"
            } else {
                backoff.success()
                retryAt = 0L
            }
        }
        if (GlanceWeatherPlan.shouldKeep(fetched, kept)) fetched?.let { r -> withContext(Dispatchers.IO) { saveKept(context, r) } }
        val choice = GlanceWeatherPlan.choose(fetched, kept, env.now, fahrenheit)
        val current = choice.reading?.let { r -> if (r === fetched) parsed else runCatching { GlanceWeather.parse(r.body, fahrenheit) }.getOrNull() }
        val shown = if (current != null) choice.shown else GlanceWeatherPlan.Shown.NONE
        val fetchAt = GlanceWeatherPlan.nextFetch(env.now, query, choice.reading.takeIf { current != null }, retryAt)

        GlanceWeatherLog.add(
            buildString {
                append(if (env.network) "refresh " else "redraw ")
                append(GlanceWeatherPlan.placeLine(fix?.source ?: "none", fix?.ageMs, query))
                append("; ")
                append(failure ?: if (fetched != null) "reading ${GlanceWeatherPlan.age(env.now - fetchedAt)} old" else "no reading")
                append("; shows ")
                append(
                    when (shown) {
                        GlanceWeatherPlan.Shown.FRESH -> "this place's reading"
                        GlanceWeatherPlan.Shown.LAST_GOOD ->
                            "last good reading (${GlanceWeatherPlan.age(env.now - (choice.reading?.fetchedAt ?: env.now))} old, " +
                                "${GlanceWeatherPlan.km(here?.let { h -> choice.reading?.point?.let { GlanceWeatherPlan.distanceKm(h, it) } })} away)"
                        GlanceWeatherPlan.Shown.NONE ->
                            "date only (" + (kept?.let { "kept reading ${GlanceWeatherPlan.age(env.now - it.fetchedAt)} old" } ?: "no kept reading") + ")"
                    },
                )
                append("; next fetch in ${GlanceWeatherPlan.age((fetchAt - env.now).coerceAtLeast(0L))}")
            },
            key = "${env.network} ${fix?.source} ${query.where} ${failure?.substringBefore(':')} $shown",
        )
        return Snapshot(listOf(dateTarget(current, env.now)), fetchAt = fetchAt)
    }

    private fun dateTarget(current: GlanceWeather.Current?, now: Long = System.currentTimeMillis()): SmartspaceTarget = SmartspaceTarget(
        id = "smartspaceWidgetWeather",
        headerAction = SmartspaceAction(
            id = "smartspaceWidgetWeatherAction",
            icon = current?.let { Icon.createWithResource(context, iconFor(it)) },
            title = "",
            subtitle = current?.text,
            contentDescription = current?.let { "${it.text}, ${context.getString(conditionFor(it.kind))}" },
            intent = weatherIntent(),
        ),
        score = SmartspaceScores.SCORE_WEATHER,
        featureType = SmartspaceTarget.FeatureType.FEATURE_WEATHER,
        wide = current?.let { hourly(it, now) },
    )

    /** The wide date card's panel: now, then the next hours (icon, temperature, chance of rain). */
    private fun hourly(current: GlanceWeather.Current, now: Long): GlanceWide.Detail? {
        val next = GlanceWeather.nextHours(current.hours, now, HOURS)
        if (next.isEmpty()) return null
        val format = GlanceUnits.timeFormat(context)
        val nowRain = current.hours.lastOrNull { it.time <= now }?.rainChance
        val hours = listOf(
            GlanceWide.Hour(
                label = context.getString(R.string.wide_now),
                icon = iconFor(current),
                temp = degrees(current.temperature),
                extra = GlanceWeather.rainText(nowRain),
                now = true,
            ),
        ) + next.map { h ->
            GlanceWide.Hour(
                label = format.format(java.util.Date(h.time)),
                icon = iconFor(GlanceWeather.Current(h.temperature, h.code, h.isDay, current.fahrenheit)),
                temp = degrees(h.temperature),
                extra = GlanceWeather.rainText(h.rainChance),
            )
        }
        // Today's conditions and range above the hours, where the Glance is tall enough for it
        // (GlanceWideWire.fitHeight leaves it out of a 1-row Glance).
        val range = current.high?.let { h -> current.low?.let { l -> context.getString(R.string.wide_high_low, Math.round(h).toInt(), Math.round(l).toInt()) } }
        val caption = listOfNotNull(context.getString(conditionFor(current.kind)), range).joinToString(GlanceBold.SEPARATOR)
        return GlanceWide.Detail.Hourly(hours, caption = caption)
    }

    private fun degrees(value: Double) = "${Math.round(value)}°"

    override fun sample(now: Long): List<SmartspaceTarget> =
        listOf(dateTarget(sampleWeather(now), now))

    private fun sampleWeather(now: Long): GlanceWeather.Current {
        val hour = now - now % 3_600_000L
        // Enhanced Glance: as many hours as the wide panel can show (HOURS).
        val codes = listOf(3, 3, 61, 61, 2, 1, 1, 1, 2, 3, 3)
        val temps = listOf(9.0, 9.0, 10.0, 10.0, 10.0, 9.0, 8.0, 7.0, 6.0, 5.0, 4.0)
        val rain = listOf(10, 10, 60, 40, 10, 0, 0, 0, 10, 20, 30)
        val hours = codes.indices.map { i -> GlanceWeather.Hour(hour + (i + 1) * 3_600_000L, temps[i], codes[i], true, rain[i]) }
        return GlanceWeather.Current(9.0, 2, isDay = true, fahrenheit = false, hours = hours, high = 10.0, low = 3.0)
    }

    private fun iconFor(current: GlanceWeather.Current): Int = when (current.kind) {
        GlanceWeather.Kind.CLEAR -> if (current.isDay) R.drawable.ic_weather_clear else R.drawable.ic_weather_clear_night
        GlanceWeather.Kind.PARTLY_CLOUDY -> R.drawable.ic_weather_partly_cloudy
        GlanceWeather.Kind.CLOUDY -> R.drawable.ic_weather_cloudy
        GlanceWeather.Kind.FOG -> R.drawable.ic_weather_fog
        GlanceWeather.Kind.RAIN -> R.drawable.ic_weather_rain
        GlanceWeather.Kind.SNOW -> R.drawable.ic_weather_snow
        GlanceWeather.Kind.STORM -> R.drawable.ic_weather_storm
    }

    private fun conditionFor(kind: GlanceWeather.Kind): Int = when (kind) {
        GlanceWeather.Kind.CLEAR -> R.string.weather_clear
        GlanceWeather.Kind.PARTLY_CLOUDY -> R.string.weather_partly_cloudy
        GlanceWeather.Kind.CLOUDY -> R.string.weather_cloudy
        GlanceWeather.Kind.FOG -> R.string.weather_fog
        GlanceWeather.Kind.RAIN -> R.string.weather_rain
        GlanceWeather.Kind.SNOW -> R.string.weather_snow
        GlanceWeather.Kind.STORM -> R.string.weather_storm
    }

    /** Google's weather screen (what Lawnchair's weather chip opens), else a weather search. */
    private fun weatherIntent(): Intent {
        val google = Intent().setComponent(WEATHER_COMPONENT).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val resolves = runCatching { context.packageManager.resolveActivity(google, 0) != null }.getOrDefault(false)
        return if (resolves) {
            google
        } else {
            Intent(Intent.ACTION_VIEW, Uri.parse(WEATHER_SEARCH)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private companion object {
        const val TAG = "WeatherProvider"
        const val KEPT_FILE = "weather_last_good.json"

        fun round2(v: Double): Double = Math.round(v * 100.0) / 100.0

        /** The last good reading (a private file; its place never leaves it). */
        fun loadKept(context: Context): GlanceWeatherPlan.Reading? = runCatching {
            val file = File(context.filesDir, KEPT_FILE)
            if (file.exists()) GlanceWeatherPlan.decode(file.readText()) else null
        }.getOrNull()

        fun saveKept(context: Context, reading: GlanceWeatherPlan.Reading) {
            runCatching { File(context.filesDir, KEPT_FILE).writeText(GlanceWeatherPlan.encode(reading)) }
                .onFailure { Log.w(TAG, "last good reading not saved: ${it.javaClass.simpleName}") }
        }

        /**
         * Hours after "Now" on the wide panel: all the forecast has (12 hours are fetched), up to
         * the contract's 12 with "Now"; each layout shows as many as its width holds (its room).
         */
        const val HOURS = 11
        const val WEATHER_SEARCH = "https://www.google.com/search?q=weather"
        val WEATHER_COMPONENT = ComponentName(
            "com.google.android.googlequicksearchbox",
            "com.google.android.apps.search.weather.WeatherExportedActivity",
        )
    }
}
