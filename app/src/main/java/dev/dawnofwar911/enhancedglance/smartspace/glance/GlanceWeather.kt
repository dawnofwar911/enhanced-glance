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

package dev.dawnofwar911.enhancedglance.smartspace.glance

import java.util.Locale
import kotlin.math.roundToInt
import org.json.JSONObject

/**
 * Enhanced Glance: current temperature and conditions for the date card, from Open-Meteo (free,
 * no key; the same service as the rain nowcast). Origami takes these from Google's At a Glance
 * widget, which an app widget can't host, so this stands in for it.
 */
object GlanceWeather {
    const val MAX_AGE_MS = 30 * 60_000L
    /** Older than this, the temperature isn't shown. */
    const val STALE_MS = 3 * 60 * 60_000L

    enum class Kind { CLEAR, PARTLY_CLOUDY, CLOUDY, FOG, RAIN, SNOW, STORM }

    /** One hour of the forecast (Enhanced Glance: the wide date card's panel). [time] is epoch millis. */
    data class Hour(val time: Long, val temperature: Double, val code: Int, val isDay: Boolean, val rainChance: Int?) {
        val kind: Kind get() = kindOf(code)
    }

    data class Current(
        val temperature: Double,
        val code: Int,
        val isDay: Boolean,
        val fahrenheit: Boolean,
        /** The next hours, from the hour now on (may be empty). */
        val hours: List<Hour> = emptyList(),
        /** Today's high and low, when known. */
        val high: Double? = null,
        val low: Double? = null,
    ) {
        /** "9°C" */
        val text: String get() = "${temperature.roundToInt()}°${if (fahrenheit) "F" else "C"}"
        val kind: Kind get() = kindOf(code)
    }

    /** Fahrenheit where the locale uses it (the US and a few others), Celsius elsewhere. */
    fun usesFahrenheit(locale: Locale = Locale.getDefault()): Boolean =
        locale.country in setOf("US", "LR", "MM", "BS", "BZ", "KY", "PW")

    fun url(lat: Double, lon: Double, fahrenheit: Boolean): String =
        "https://api.open-meteo.com/v1/forecast?latitude=${"%.2f".format(Locale.ROOT, lat)}" +
            "&longitude=${"%.2f".format(Locale.ROOT, lon)}" +
            "&current=temperature_2m,weather_code,is_day&timeformat=unixtime" +
            // Enhanced Glance: the next hours and today's range, for the wide date card's panel
            "&hourly=temperature_2m,weather_code,precipitation_probability,is_day&forecast_hours=12" +
            "&daily=temperature_2m_max,temperature_2m_min&forecast_days=1" +
            if (fahrenheit) "&temperature_unit=fahrenheit" else ""

    fun parse(json: String, fahrenheit: Boolean): Current? {
        val current = JSONObject(json).optJSONObject("current") ?: return null
        if (!current.has("temperature_2m")) return null
        val root = JSONObject(json)
        val daily = root.optJSONObject("daily")
        return Current(
            temperature = current.optDouble("temperature_2m"),
            code = current.optInt("weather_code", 0),
            isDay = current.optInt("is_day", 1) == 1,
            fahrenheit = fahrenheit,
            hours = parseHours(root),
            high = daily?.optJSONArray("temperature_2m_max")?.optDouble(0)?.takeIf { !it.isNaN() },
            low = daily?.optJSONArray("temperature_2m_min")?.optDouble(0)?.takeIf { !it.isNaN() },
        )
    }

    /** Open-Meteo's hourly arrays (unixtime seconds) as hours; empty when the response has none. */
    internal fun parseHours(root: JSONObject): List<Hour> {
        val hourly = root.optJSONObject("hourly") ?: return emptyList()
        val times = hourly.optJSONArray("time") ?: return emptyList()
        val temps = hourly.optJSONArray("temperature_2m") ?: return emptyList()
        val codes = hourly.optJSONArray("weather_code")
        val rain = hourly.optJSONArray("precipitation_probability")
        val day = hourly.optJSONArray("is_day")
        return (0 until times.length()).mapNotNull { i ->
            val t = temps.optDouble(i)
            if (t.isNaN()) return@mapNotNull null
            Hour(
                time = times.optLong(i) * 1000L,
                temperature = t,
                code = codes?.optInt(i, 0) ?: 0,
                isDay = (day?.optInt(i, 1) ?: 1) == 1,
                rainChance = rain?.let { r -> if (r.isNull(i)) null else r.optInt(i) },
            )
        }
    }

    /**
     * The [count] whole hours after the one [now] is in, for the forecast strip after "Now": an hour
     * that has started is the current conditions, so the strip starts at the next one.
     */
    fun nextHours(hours: List<Hour>, now: Long, count: Int): List<Hour> =
        hours.filter { it.time > now }.sortedBy { it.time }.take(count)

    /** A chance of rain worth showing under an hour ("60%"): from 20%, rounded to 10s; else null. */
    fun rainText(chance: Int?): String? = chance?.takeIf { it >= 20 }?.let { "${(it + 5) / 10 * 10}%" }

    /** WMO weather interpretation codes, as Open-Meteo documents them. */
    fun kindOf(code: Int): Kind = when (code) {
        0, 1 -> Kind.CLEAR
        2 -> Kind.PARTLY_CLOUDY
        3 -> Kind.CLOUDY
        45, 48 -> Kind.FOG
        in 51..67, in 80..82 -> Kind.RAIN
        in 71..77, 85, 86 -> Kind.SNOW
        in 95..99 -> Kind.STORM
        else -> Kind.CLOUDY
    }
}
