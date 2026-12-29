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

    data class Current(val temperature: Double, val code: Int, val isDay: Boolean, val fahrenheit: Boolean) {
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
            if (fahrenheit) "&temperature_unit=fahrenheit" else ""

    fun parse(json: String, fahrenheit: Boolean): Current? {
        val current = JSONObject(json).optJSONObject("current") ?: return null
        if (!current.has("temperature_2m")) return null
        return Current(
            temperature = current.optDouble("temperature_2m"),
            code = current.optInt("weather_code", 0),
            isDay = current.optInt("is_day", 1) == 1,
            fahrenheit = fahrenheit,
        )
    }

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
