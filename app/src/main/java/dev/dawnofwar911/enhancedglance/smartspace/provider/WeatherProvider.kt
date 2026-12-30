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
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceWeather
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceAction
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceScores
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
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

    override suspend fun snapshot(env: Env): Snapshot {
        val location = GlanceLocation.last(context, env.prefs) ?: return Snapshot(disabledTargets)
        val fahrenheit = GlanceUnits.fahrenheit()
        val url = GlanceWeather.url(location.first, location.second, fahrenheit)
        val current = try {
            GlanceWeather.parse(GlanceNet.get(context, url, GlanceWeather.MAX_AGE_MS, network = env.network), fahrenheit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e !is GlanceNet.OfflineException) Log.d(TAG, "Weather unavailable: ${e.javaClass.simpleName}")
            null
        }
        val fetchedAt = GlanceNet.fetchedAt(context, url) ?: 0L
        val shown = current?.takeIf { env.now - fetchedAt < GlanceWeather.STALE_MS }
        return Snapshot(listOf(dateTarget(shown)))
    }

    private fun dateTarget(current: GlanceWeather.Current?): SmartspaceTarget = SmartspaceTarget(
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
    )

    override fun sample(now: Long): List<SmartspaceTarget> =
        listOf(dateTarget(GlanceWeather.Current(9.0, 2, isDay = true, fahrenheit = false)))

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
        const val WEATHER_SEARCH = "https://www.google.com/search?q=weather"
        val WEATHER_COMPONENT = ComponentName(
            "com.google.android.googlequicksearchbox",
            "com.google.android.apps.search.weather.WeatherExportedActivity",
        )
    }
}
