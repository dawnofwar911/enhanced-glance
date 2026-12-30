/*
 * Copyright (c) 2026 dawnofwar911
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

import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide
import android.Manifest
import dev.dawnofwar911.enhancedglance.units.GlanceUnits
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.text.format.DateFormat
import android.util.Log
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceAirSky
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceBold
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceLocation
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceNet
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceAction
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import java.time.ZoneId
import java.util.Date
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException

/*
 * Enhanced Glance: the air and sky cards, from Open-Meteo (free, no key), each with its own switch
 * and off until turned on: UV index and pollen only on days they reach the chosen level, golden
 * hour before sunset. They share the location and the cached answers (GlanceNet), so turning on
 * more than one costs no extra requests.
 */

/** The air-quality / sunrise answers for the phone's location, from the network in refresh jobs, else the cache. */
internal object AirSkyData {
    private const val TAG = "AirSky"

    suspend fun air(context: Context, env: SmartspaceDataSource.Env): List<GlanceAirSky.Hour>? =
        read(context, env) { lat, lon -> GlanceAirSky.airUrl(lat, lon) }?.let { runCatching { GlanceAirSky.parseAir(it) }.getOrNull() }

    suspend fun sun(context: Context, env: SmartspaceDataSource.Env): List<GlanceAirSky.Sun>? =
        read(context, env) { lat, lon -> GlanceAirSky.skyUrl(lat, lon) }?.let { runCatching { GlanceAirSky.parseSun(it) }.getOrNull() }

    private suspend fun read(context: Context, env: SmartspaceDataSource.Env, url: (Double, Double) -> String): String? {
        val (lat, lon) = GlanceLocation.last(context, env.prefs) ?: return null
        return try {
            GlanceNet.get(context, url(lat, lon), GlanceAirSky.MAX_AGE_MS, network = env.network)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e !is GlanceNet.OfflineException) Log.d(TAG, "Open-Meteo unavailable: ${e.javaClass.simpleName}")
            null
        }
    }

    fun today(now: Long): Pair<Long, Long> {
        val zone = ZoneId.systemDefault()
        val day = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return day.atStartOfDay(zone).toInstant().toEpochMilli() to day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    }

    fun searchIntent(query: String): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(query))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun hourOfDay(now: Long): Int = java.time.Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).hour
}

/** Location-based air and sky sources: asks for coarse location like weather does. */
abstract class AirSkySource(context: Context, name: Int, pref: GlancePrefs.Pref<Boolean>) : SmartspaceDataSource(context, name, pref) {
    override val usesNetwork = true
    override fun requiresSetup(): Boolean = !GlanceLocation.hasPermission(context)
    override val setupPermission: String = Manifest.permission.ACCESS_COARSE_LOCATION

    protected fun time(t: Long): String = GlanceUnits.timeFormat(context).format(Date(t))

    protected fun target(id: String, icon: Int, title: String, subtitle: String?, score: Float, intent: Intent, bold: GlanceBold.Info?, type: SmartspaceTarget.FeatureType = SmartspaceTarget.FeatureType.FEATURE_WEATHER_ALERT) =
        SmartspaceTarget(
            id = id,
            headerAction = SmartspaceAction(
                id = "${id}Action",
                icon = Icon.createWithResource(context, icon),
                title = title,
                subtitle = subtitle,
                intent = intent,
            ),
            score = score,
            featureType = type,
            bold = bold,
        )

    protected fun nextFetch(): Long = System.currentTimeMillis() + GlanceAirSky.MAX_AGE_MS
}

/** "UV 7 high today · peaks 13:00", from 06:00 until the UV drops back under the threshold. */
class UvIndexProvider(context: Context) : AirSkySource(context, R.string.smartspace_uv, GlancePrefs.uvIndex) {

    override suspend fun snapshot(env: Env): Snapshot {
        val now = System.currentTimeMillis()
        val (start, end) = AirSkyData.today(now)
        val hours = AirSkyData.air(context, env) ?: return Snapshot(emptyList(), fetchAt = nextFetch())
        val uv = GlanceAirSky.uvToday(hours, env.prefs[GlancePrefs.uvThreshold].toDouble(), start, end)
        val shown = uv?.takeIf { now < it.until && AirSkyData.hourOfDay(now) >= SHOW_FROM_HOUR }
        return Snapshot(
            listOfNotNull(shown?.let { toTarget(it, now) }),
            redrawAt = shown?.let { if (now < it.from) it.from else it.until } ?: (start + SHOW_FROM_HOUR * HOUR).takeIf { it > now },
            fetchAt = nextFetch(),
        )
    }

    private fun bandName(uv: Double): String = context.getString(
        when (GlanceAirSky.uvBand(uv)) {
            GlanceAirSky.UvBand.LOW -> R.string.uv_low
            GlanceAirSky.UvBand.MODERATE -> R.string.uv_moderate
            GlanceAirSky.UvBand.HIGH -> R.string.uv_high
            GlanceAirSky.UvBand.VERY_HIGH -> R.string.uv_very_high
            GlanceAirSky.UvBand.EXTREME -> R.string.uv_extreme
        },
    )

    private fun toTarget(uv: GlanceAirSky.Uv, now: Long): SmartspaceTarget {
        val value = uv.max.roundToInt()
        val band = bandName(uv.max)
        val during = now >= uv.from
        val title = if (during) {
            context.getString(R.string.uv_now, value, band, time(uv.until))
        } else {
            context.getString(R.string.uv_today, value, band, time(uv.peakAt))
        }
        return target(
            "uv-${uv.from}",
            R.drawable.ic_weather_clear,
            title,
            context.getString(R.string.uv_advice),
            if (during) SCORE_DURING else SCORE,
            AirSkyData.searchIntent("UV index"),
            GlanceBold.Info(
                eyebrow = context.getString(R.string.uv_eyebrow, band),
                headline = value.toString(),
                support = if (during) context.getString(R.string.glance_bold_until, time(uv.until)) else context.getString(R.string.uv_peaks, time(uv.peakAt)),
                numeric = true,
            ),
        ).copy(wide = uvPanel(uv, band))
    }

    /** Enhanced Glance: the wide card's panel: where today's peak sits on the UV scale, the peak and the sun-cream hours. */
    private fun uvPanel(uv: GlanceAirSky.Uv, band: String): GlanceWide.Detail = GlanceWide.Detail.Chart(
        chart = GlanceWide.ChartData(
            kind = GlanceWide.ChartKind.SCALE,
            values = listOf(uv.max.toFloat()),
            labels = mapOf(0 to "0", 3 to "3", 6 to "6", 8 to "8", 11 to "11+"),
            low = 3f,
            high = 8f,
            min = 0f,
            max = 11f,
        ),
        caption = context.getString(R.string.uv_peaks, time(uv.peakAt)),
        stats = listOf(
            GlanceWide.Stat(value = "${uv.max.roundToInt()} · $band", label = context.getString(R.string.wide_peak), sub = time(uv.peakAt)),
            GlanceWide.Stat(value = "${time(uv.from)}–${time(uv.until)}", label = context.getString(R.string.wide_protect), accent = true),
        ),
    )

    override fun sample(now: Long): List<SmartspaceTarget> =
        listOf(toTarget(GlanceAirSky.Uv(7.0, now + 2 * HOUR, now + HOUR, now + 4 * HOUR), now))

    companion object {
        const val SCORE = 3f
        const val SCORE_DURING = 3.5f
        const val SHOW_FROM_HOUR = 6
        private const val HOUR = 3_600_000L
    }
}

/** "Grass pollen high today", from 06:00 to 21:00 on days a pollen reaches the chosen level. */
class PollenProvider(context: Context) : AirSkySource(context, R.string.smartspace_pollen, GlancePrefs.pollen) {

    override suspend fun snapshot(env: Env): Snapshot {
        val now = System.currentTimeMillis()
        val (start, end) = AirSkyData.today(now)
        val hours = AirSkyData.air(context, env) ?: return Snapshot(emptyList(), fetchAt = nextFetch())
        val hour = AirSkyData.hourOfDay(now)
        val days = if (hour in SHOW_FROM_HOUR until SHOW_UNTIL_HOUR) {
            GlanceAirSky.pollenToday(hours, GlanceAirSky.Level.fromKey(env.prefs[GlancePrefs.pollenLevel]), start, end)
        } else {
            emptyList()
        }
        return Snapshot(
            listOfNotNull(days.firstOrNull()?.let { toTarget(it, days.drop(1)) }),
            redrawAt = listOf(start + SHOW_FROM_HOUR * HOUR, start + SHOW_UNTIL_HOUR * HOUR, end + SHOW_FROM_HOUR * HOUR).firstOrNull { it > now },
            fetchAt = nextFetch(),
        )
    }

    private fun pollenName(p: GlanceAirSky.Pollen): String = context.getString(
        when (p) {
            GlanceAirSky.Pollen.ALDER -> R.string.pollen_alder
            GlanceAirSky.Pollen.BIRCH -> R.string.pollen_birch
            GlanceAirSky.Pollen.OLIVE -> R.string.pollen_olive
            GlanceAirSky.Pollen.GRASS -> R.string.pollen_grass
            GlanceAirSky.Pollen.MUGWORT -> R.string.pollen_mugwort
            GlanceAirSky.Pollen.RAGWEED -> R.string.pollen_ragweed
        },
    )

    internal fun levelName(l: GlanceAirSky.Level): String = context.getString(levelRes(l))

    private fun toTarget(worst: GlanceAirSky.PollenDay, others: List<GlanceAirSky.PollenDay>): SmartspaceTarget {
        val name = pollenName(worst.pollen)
        val level = levelName(worst.level)
        val more = others.take(2).joinToString(" · ") { context.getString(R.string.pollen_other, pollenName(it.pollen), levelName(it.level)) }
        return target(
            "pollen-${worst.pollen.key}",
            R.drawable.ic_smartspace_pollen,
            context.getString(R.string.pollen_today, name, level),
            more.ifEmpty { null },
            if (worst.level >= GlanceAirSky.Level.VERY_HIGH) SCORE_VERY_HIGH else SCORE,
            AirSkyData.searchIntent("pollen forecast"),
            GlanceBold.Info(
                eyebrow = context.getString(R.string.pollen_eyebrow),
                headline = context.getString(R.string.pollen_headline, name, level),
                support = more.ifEmpty { context.getString(R.string.pollen_support_today) },
            ),
        ).copy(
            // Enhanced Glance: the wide card's panel: each pollen over the level with its level as a bar
            wide = GlanceWide.Detail.Rows(
                (listOf(worst) + others).map { d ->
                    GlanceWide.Row(
                        title = pollenName(d.pollen),
                        trailing = levelName(d.level),
                        fraction = (d.level.ordinal + 1) / GlanceAirSky.Level.values().size.toFloat(),
                        trailingAccent = d.level >= GlanceAirSky.Level.HIGH,
                    )
                },
            ),
        )
    }

    override fun sample(now: Long): List<SmartspaceTarget> = listOf(
        toTarget(
            GlanceAirSky.PollenDay(GlanceAirSky.Pollen.GRASS, GlanceAirSky.Level.HIGH, 60.0),
            listOf(GlanceAirSky.PollenDay(GlanceAirSky.Pollen.BIRCH, GlanceAirSky.Level.MODERATE, 20.0)),
        ),
    )

    companion object {
        const val SCORE = 3f
        const val SCORE_VERY_HIGH = 4f
        const val SHOW_FROM_HOUR = 6
        const val SHOW_UNTIL_HOUR = 21
        private const val HOUR = 3_600_000L

        fun levelRes(l: GlanceAirSky.Level): Int = when (l) {
            GlanceAirSky.Level.LOW -> R.string.pollen_level_low
            GlanceAirSky.Level.MODERATE -> R.string.pollen_level_moderate
            GlanceAirSky.Level.HIGH -> R.string.pollen_level_high
            GlanceAirSky.Level.VERY_HIGH -> R.string.pollen_level_very_high
        }
    }
}

/** "Golden hour from 15:12 · sunset 15:58", from half an hour before golden hour until sunset. */
class GoldenHourProvider(context: Context) : AirSkySource(context, R.string.smartspace_golden_hour, GlancePrefs.goldenHour) {

    override suspend fun snapshot(env: Env): Snapshot {
        val now = System.currentTimeMillis()
        val suns = AirSkyData.sun(context, env) ?: return Snapshot(emptyList(), fetchAt = nextFetch())
        val sun = GlanceAirSky.sunFor(suns, now)
        val shown = sun?.takeIf { GlanceAirSky.goldenShowing(it, now) }
        val nextShow = suns.map { it.sunset - GlanceAirSky.GOLDEN_MS - GlanceAirSky.GOLDEN_LEAD_MS }.firstOrNull { it > now }
        return Snapshot(
            listOfNotNull(shown?.let { toTarget(it, now) }),
            redrawAt = if (shown != null) nextMinute(now) else nextShow,
            fetchAt = nextFetch(),
        )
    }

    private fun toTarget(sun: GlanceAirSky.Sun, now: Long): SmartspaceTarget {
        val starts = sun.sunset - GlanceAirSky.GOLDEN_MS
        val during = now >= starts
        val title = if (during) {
            context.getString(R.string.golden_hour_now, time(sun.sunset))
        } else {
            context.getString(R.string.golden_hour_from, time(starts), time(sun.sunset))
        }
        return target(
            "golden-${sun.sunset}",
            R.drawable.ic_smartspace_sunset,
            title,
            null,
            if (during) SCORE_DURING else SCORE,
            AirSkyData.searchIntent("sunset"),
            GlanceBold.Info(
                eyebrow = context.getString(R.string.golden_hour),
                headline = if (during) context.getString(R.string.golden_hour_sunset, time(sun.sunset)) else time(starts),
                support = if (during) null else context.getString(R.string.golden_hour_sunset, time(sun.sunset)),
                progress = if (during) ((now - starts).toFloat() / GlanceAirSky.GOLDEN_MS).coerceIn(0f, 1f) else null,
            ),
            SmartspaceTarget.FeatureType.FEATURE_WEATHER,
        ).copy(wide = goldenPanel(sun, starts, now))
    }

    /**
     * Enhanced Glance: the wide card's panel: the sun's arc from sunrise to sunset with golden hour
     * marked and where the sun is now, golden hour's times and sunrise / sunset.
     */
    private fun goldenPanel(sun: GlanceAirSky.Sun, starts: Long, now: Long): GlanceWide.Detail {
        val day = (sun.sunset - sun.sunrise).coerceAtLeast(1L).toFloat()
        return GlanceWide.Detail.Chart(
            chart = GlanceWide.ChartData(
                kind = GlanceWide.ChartKind.ARC,
                // Fractions of the day: golden hour's start, and now (the sun).
                values = listOf(((starts - sun.sunrise) / day).coerceIn(0f, 1f), ((now - sun.sunrise) / day).coerceIn(0f, 1f)),
                labels = mapOf(0 to time(sun.sunrise), 1 to time(sun.sunset)),
                min = 0f,
                max = 1f,
            ),
            caption = "${time(starts)}–${time(sun.sunset)}",
            stats = listOf(
                GlanceWide.Stat(value = "${time(starts)}–${time(sun.sunset)}", label = context.getString(R.string.golden_hour), accent = true),
                GlanceWide.Stat(value = time(sun.sunrise), label = context.getString(R.string.wide_sunrise)),
            ),
        )
    }

    override fun sample(now: Long): List<SmartspaceTarget> =
        listOf(toTarget(GlanceAirSky.Sun(now - 8 * HOUR, now + 80 * 60_000L), now))

    companion object {
        const val SCORE = 2f
        const val SCORE_DURING = 2.5f
        private const val HOUR = 3_600_000L
    }
}
