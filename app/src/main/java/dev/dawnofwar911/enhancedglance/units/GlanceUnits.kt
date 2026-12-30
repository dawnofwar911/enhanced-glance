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

import android.content.Context
import android.text.format.DateFormat
import androidx.datastore.preferences.core.Preferences
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Units and formats on the phone ([UnitChoices] decides). Every render and every settings change
 * calls [update] with the stored settings; the cards then format temperatures, distances and
 * times through here, so "Follow phone" and an explicit choice apply everywhere alike.
 */
object GlanceUnits {
    @Volatile private var temperaturePref: String = UnitChoices.FOLLOW
    @Volatile private var distancePref: String = UnitChoices.FOLLOW
    @Volatile private var clockPref: String = UnitChoices.FOLLOW

    fun update(prefs: Preferences) {
        temperaturePref = prefs[GlancePrefs.unitsTemperature]
        distancePref = prefs[GlancePrefs.unitsDistance]
        clockPref = prefs[GlancePrefs.timeFormat]
    }

    private fun formatLocale(): Locale = Locale.getDefault(Locale.Category.FORMAT)

    /**
     * The phone's own temperature preference (Android 14+ regional preferences, kept in the
     * default locale's "mu" Unicode extension: "celsius", "fahrenhe", "kelvin"), or null.
     */
    private fun phoneTemperatureUnit(): String? = runCatching { formatLocale().getUnicodeLocaleType("mu") }.getOrNull()

    fun fahrenheit(): Boolean = UnitChoices.fahrenheit(temperaturePref, phoneTemperatureUnit(), formatLocale())

    fun miles(): Boolean = UnitChoices.miles(distancePref, formatLocale())

    fun is24Hour(context: Context): Boolean = UnitChoices.is24Hour(clockPref, DateFormat.is24HourFormat(context))

    /** The time-of-day format every card uses (the phone's own while following it). */
    fun timeFormat(context: Context): java.text.DateFormat {
        if (clockPref != UnitChoices.H12 && clockPref != UnitChoices.H24) return DateFormat.getTimeFormat(context)
        val locale = formatLocale()
        val pattern = runCatching { DateFormat.getBestDateTimePattern(locale, UnitChoices.timeSkeleton(clockPref == UnitChoices.H24)) }
            .getOrDefault(if (clockPref == UnitChoices.H24) "HH:mm" else "h:mm a")
        return SimpleDateFormat(pattern, locale)
    }

    /** "9°C" from a value in the chosen unit. */
    fun temperature(value: Double): String = UnitChoices.temperature(value, fahrenheit())

    /** "12 km" / "7.6 mi". */
    fun distance(metres: Double): String = UnitChoices.distance(metres, miles())
}
