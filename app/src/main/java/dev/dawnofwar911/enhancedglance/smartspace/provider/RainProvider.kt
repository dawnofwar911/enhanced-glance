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

import dev.dawnofwar911.enhancedglance.units.GlanceUnits
import java.util.Date
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWidePanels
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide
import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.util.Log
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceLocation
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceNet
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceRain
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceAction
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import java.util.Locale
import kotlinx.coroutines.CancellationException

/**
 * Fold Launcher: "Rain starting in 15 min" / "Light rain for the next 30 min" / "Rain stopping in
 * 20 min" on At a Glance, from Open-Meteo's free 15-minute forecast (Met Office UKV model in the
 * UK) at the phone's last known coarse location. Checked every 10 min, every 5 while rain is
 * close, and only while the home screen is showing. Hidden when it stays dry.
 */
class RainProvider(context: Context) :
    SmartspaceDataSource(
        context,
        R.string.smartspace_rain,
        GlancePrefs.rain,
    ) {

    private val icon = Icon.createWithResource(context, R.drawable.ic_smartspace_rain)

    @Volatile private var ukModelFailed = false

    override val usesNetwork = true

    // Enhanced Glance: Origami polls every 10 min (5 while rain is close) while the home screen
    // shows and keeps the forecast in memory. The widget keeps it in GlanceNet's disk cache, the
    // refresh job fetches it (every 15 min, 5 while rain is within the hour) and every redraw
    // recomputes the nowcast from it, each minute while a card shows.
    override suspend fun snapshot(env: Env): Snapshot {
        val now = env.now
        val location = GlanceLocation.last(context, env.prefs) ?: return Snapshot(emptyList())
        val (lat, lon) = location
        val useUk = GlanceRain.inUk(lat, lon) && !ukModelFailed
        var url = GlanceRain.url(lat, lon, useUk)
        var fetchedAt = GlanceNet.fetchedAt(context, url) ?: 0L
        var slots = cachedSlots(url)
        val due = now - fetchedAt > GlanceRain.refreshFor(GlanceRain.nowcast(slots, now))
        if (env.network && due) {
            try {
                val body = try {
                    GlanceNet.get(context, url, GlanceRain.REFRESH_SOON_MS, staleOk = false)
                } catch (e: GlanceNet.HttpException) {
                    // Open-Meteo answers 400 for a model it doesn't offer here; use its default blend instead.
                    if (!useUk || e.code != 400) throw e
                    ukModelFailed = true
                    url = GlanceRain.url(lat, lon, false)
                    GlanceNet.get(context, url, GlanceRain.REFRESH_SOON_MS, staleOk = false)
                }
                slots = GlanceRain.parse(body)
                fetchedAt = now
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.d(TAG, "Rain forecast unavailable: ${e.javaClass.simpleName}")
            }
        }
        val cast = GlanceRain.nowcast(slots.takeIf { now - fetchedAt < STALE_MS }.orEmpty(), now)
        val soon = GlanceRain.refreshFor(cast) == GlanceRain.REFRESH_SOON_MS
        return Snapshot(
            targets = listOfNotNull(cast?.let { toTarget(it).copy(wide = rainPanel(slots, now)) }),
            redrawAt = if (cast != null) nextMinute(now) else null,
            fetchAt = if (soon) fetchedAt + GlanceRain.REFRESH_SOON_MS else null,
        )
    }

    /**
     * Enhanced Glance: the wide card's panel: the next two hours in 15-minute bars (a chart), with
     * the heaviest spell and when it is.
     */
    private fun rainPanel(slots: List<GlanceRain.Slot>, now: Long): GlanceWide.Detail? {
        val points = GlanceWidePanels.upcoming(slots.map { GlanceWidePanels.Point(it.end - QUARTER, it.end, it.mm.toFloat()) }, now, RAIN_POINTS)
        if (points.size < 2) return null
        val heaviest = points.maxByOrNull { it.value }?.takeIf { it.value > 0f }
        val time = GlanceUnits.timeFormat(context)
        return GlanceWide.Detail.Chart(
            chart = GlanceWide.ChartData(
                kind = GlanceWide.ChartKind.BARS,
                values = points.map { it.value },
                labels = mapOf(0 to context.getString(R.string.wide_now)) +
                    listOf(4, 8).filter { it < points.size }.associateWith { "+${it / 4} ${context.getString(R.string.wide_unit_hour)}" },
                marker = 0,
                max = maxOf(1f, points.maxOf { it.value }),
            ),
            stats = listOfNotNull(
                heaviest?.let {
                    GlanceWide.Stat(
                        value = time.format(Date(it.from)),
                        label = context.getString(R.string.wide_heaviest),
                        sub = context.getString(R.string.wide_mm_per_hour, String.format(Locale.getDefault(), "%.1f", it.value * 4)),
                        accent = true,
                    )
                },
            ),
        )
    }

    private suspend fun cachedSlots(url: String): List<GlanceRain.Slot> = try {
        GlanceRain.parse(GlanceNet.get(context, url, GlanceRain.REFRESH_SOON_MS, network = false))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        emptyList()
    }

    private fun toTarget(cast: GlanceRain.Nowcast): SmartspaceTarget {
        val noun = context.getString(
            when (cast.intensity) {
                GlanceRain.Intensity.LIGHT -> R.string.smartspace_rain_noun_light
                GlanceRain.Intensity.MODERATE -> R.string.smartspace_rain_noun_moderate
                GlanceRain.Intensity.HEAVY -> R.string.smartspace_rain_noun_heavy
            },
        )
        val title = when (cast) {
            is GlanceRain.Nowcast.Starting -> context.getString(R.string.smartspace_rain_starting, duration(cast.minutes))
            is GlanceRain.Nowcast.Stopping -> context.getString(R.string.smartspace_rain_stopping, duration(cast.minutes))
            is GlanceRain.Nowcast.Continuing -> context.getString(R.string.smartspace_rain_for_next, noun, duration(cast.minutes))
        }
        val adjective = context.getString(
            when (cast.intensity) {
                GlanceRain.Intensity.LIGHT -> R.string.smartspace_rain_light
                GlanceRain.Intensity.MODERATE -> R.string.smartspace_rain_moderate
                GlanceRain.Intensity.HEAVY -> R.string.smartspace_rain_heavy
            },
        )
        val subtitle = context.getString(R.string.smartspace_rain_subtitle, adjective, String.format(Locale.getDefault(), "%.1f", cast.mm))
        val phase = cast.javaClass.simpleName
        return SmartspaceTarget(
            id = "rain-$phase",
            headerAction = SmartspaceAction(
                id = "rainAction-$phase",
                icon = icon,
                title = title,
                subtitle = subtitle,
                intent = weatherIntent(),
            ),
            score = GlanceRain.score(cast),
            featureType = SmartspaceTarget.FeatureType.FEATURE_WEATHER_ALERT,
        )
    }

    /** "15 min", "1 h 30 min". */
    private fun duration(minutes: Long): String {
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h == 0L -> context.getString(R.string.smartspace_rain_minutes, m)
            m == 0L -> context.getString(R.string.smartspace_rain_hours, h)
            else -> context.getString(R.string.smartspace_rain_hours_minutes, h, m)
        }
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

    override fun sample(now: Long): List<SmartspaceTarget> =
        listOf(toTarget(GlanceRain.Nowcast.Starting(15, GlanceRain.Intensity.LIGHT, 0.6)))

    override fun requiresSetup(): Boolean = !GlanceLocation.hasPermission(context)

    override val setupPermission: String = Manifest.permission.ACCESS_COARSE_LOCATION

    companion object {
        private const val TAG = "RainProvider"
        /** The wide panel's chart: the next two hours of 15-minute slots. */
        private const val RAIN_POINTS = 9
        private const val QUARTER = GlanceRain.SLOT_MS
        /** A forecast older than this isn't shown (phone was away from home screen, or offline). */
        private const val STALE_MS = 45 * 60_000L
        private const val WEATHER_SEARCH = "https://www.google.com/search?q=weather"
        private val WEATHER_COMPONENT = ComponentName(
            "com.google.android.googlequicksearchbox",
            "com.google.android.apps.search.weather.WeatherExportedActivity",
        )
    }
}
