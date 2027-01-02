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

package dev.dawnofwar911.enhancedglance.units

import java.util.Locale

/**
 * Units and formats (Look and units › Units & formats): temperature °C / °F, distance km / mi and the
 * 12 / 24-hour clock, each "Follow phone" by default. The choice logic, pure Kotlin and unit tested
 * on the JVM (UnitChoicesTest); [GlanceUnits] applies it on the phone.
 */
object UnitChoices {
    const val FOLLOW = "system"

    // Temperature (units_temperature)
    const val CELSIUS = "c"
    const val FAHRENHEIT = "f"

    // Distance (units_distance)
    const val KM = "km"
    const val MILES = "mi"

    // Clock (smartspace_time_format, Origami's key and values; it used to be the header's only)
    const val H12 = "12_hour_format"
    const val H24 = "24_hour_format"

    val TEMPERATURE = listOf(FOLLOW, CELSIUS, FAHRENHEIT)
    val DISTANCE = listOf(FOLLOW, KM, MILES)
    val CLOCK = listOf(FOLLOW, H12, H24)

    /** Countries that use °F for the weather. */
    private val FAHRENHEIT_COUNTRIES = setOf("US", "LR", "MM", "BS", "BZ", "KY", "PW", "FM", "MH")

    /** Countries whose road distances are in miles. */
    private val MILES_COUNTRIES = setOf("US", "GB", "LR", "MM", "BS", "BZ", "KY", "PW", "FM", "MH", "IM", "JE", "GG", "VG", "AG", "DM", "GD", "KN", "LC", "VC", "WS")

    /**
     * Whether temperatures are in °F. [phoneUnit] is the phone's own temperature preference
     * (Android 14+ regional preferences: "celsius", "fahrenhe(it)", "kelvin", or blank when unset),
     * which wins over the region when following the phone.
     */
    fun fahrenheit(pref: String?, phoneUnit: String?, locale: Locale): Boolean = when (pref) {
        CELSIUS -> false
        FAHRENHEIT -> true
        else -> when {
            phoneUnit.isNullOrBlank() || phoneUnit.startsWith("kelvin") -> locale.country.uppercase() in FAHRENHEIT_COUNTRIES
            else -> phoneUnit.lowercase().startsWith("fahren")
        }
    }

    fun miles(pref: String?, locale: Locale): Boolean = when (pref) {
        KM -> false
        MILES -> true
        else -> locale.country.uppercase() in MILES_COUNTRIES
    }

    /** Whether times are on the 24-hour clock; [phone24] is the phone's own setting. */
    fun is24Hour(pref: String?, phone24: Boolean): Boolean = when (pref) {
        H12 -> false
        H24 -> true
        else -> phone24
    }

    /** "9°C" / "48°F" from a temperature already in the chosen unit. */
    fun temperature(value: Double, fahrenheit: Boolean): String = "${Math.round(value)}°${if (fahrenheit) "F" else "C"}"

    /** °C to °F. */
    fun toFahrenheit(celsius: Double): Double = celsius * 9.0 / 5.0 + 32.0

    /** "12 km" / "7.5 mi" (one decimal under 10). */
    fun distance(metres: Double, miles: Boolean): String {
        val v = if (miles) metres / 1609.344 else metres / 1000.0
        val text = if (v < 10) String.format(Locale.ROOT, "%.1f", v).removeSuffix(".0") else Math.round(v).toString()
        return "$text ${if (miles) "mi" else "km"}"
    }

    /** The java.text pattern skeleton for a time of day: "Hm" (24-hour) or "hm" (12-hour, with am/pm). */
    fun timeSkeleton(is24: Boolean): String = if (is24) "Hm" else "hma"
}
