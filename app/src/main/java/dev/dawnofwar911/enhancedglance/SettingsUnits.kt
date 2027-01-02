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

package dev.dawnofwar911.enhancedglance

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.datastore.preferences.core.Preferences
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import dev.dawnofwar911.enhancedglance.units.GlanceUnits
import dev.dawnofwar911.enhancedglance.units.UnitChoices

/*
 * Look and units › Units & formats: temperature, distance and the 12 / 24-hour clock, each "Follow
 * phone" by default, applied on every card (units/GlanceUnits). Each is a radio group on the page.
 */

/** "°C · km · 24-hour", the units in use now (following the phone resolved). */
@Composable
internal fun unitsSummary(prefs: Preferences): String {
    val context = LocalContext.current
    GlanceUnits.update(prefs)
    val temp = if (GlanceUnits.fahrenheit()) "°F" else "°C"
    val dist = stringResource(if (GlanceUnits.miles()) R.string.units_distance_mi_short else R.string.units_distance_km_short)
    val clock = stringResource(if (GlanceUnits.is24Hour(context)) R.string.units_clock_24_short else R.string.units_clock_12_short)
    return "$temp · $dist · $clock"
}

@Composable
internal fun UnitsPage() {
    val context = LocalContext.current
    val prefs = prefsState() ?: return
    GlanceUnits.update(prefs)
    SettingsPage(label = stringResource(R.string.units_title)) {
        PreferenceGroupDescription(stringResource(R.string.units_description))
        UnitGroup(
            heading = stringResource(R.string.units_temperature),
            selected = prefs[GlancePrefs.unitsTemperature],
            options = listOf(
                UnitChoices.FOLLOW to stringResource(R.string.units_follow_phone_now, if (GlanceUnits.fahrenheit()) "°F" else "°C"),
                UnitChoices.CELSIUS to stringResource(R.string.units_celsius),
                UnitChoices.FAHRENHEIT to stringResource(R.string.units_fahrenheit),
            ),
        ) { setPref(context, GlancePrefs.unitsTemperature, it) }
        UnitGroup(
            heading = stringResource(R.string.units_distance),
            selected = prefs[GlancePrefs.unitsDistance],
            options = listOf(
                UnitChoices.FOLLOW to stringResource(
                    R.string.units_follow_phone_now,
                    stringResource(if (GlanceUnits.miles()) R.string.units_distance_mi_short else R.string.units_distance_km_short),
                ),
                UnitChoices.KM to stringResource(R.string.units_km),
                UnitChoices.MILES to stringResource(R.string.units_miles),
            ),
            note = stringResource(R.string.units_distance_note),
        ) { setPref(context, GlancePrefs.unitsDistance, it) }
        UnitGroup(
            heading = stringResource(R.string.smartspace_time_format),
            selected = prefs[GlancePrefs.timeFormat],
            options = listOf(
                UnitChoices.FOLLOW to stringResource(R.string.smartspace_time_follow_system),
                UnitChoices.H12 to stringResource(R.string.smartspace_time_12_hour_format),
                UnitChoices.H24 to stringResource(R.string.smartspace_time_24_hour_format),
            ),
            note = stringResource(R.string.units_clock_note),
        ) { setPref(context, GlancePrefs.timeFormat, it) }
    }
}

@Composable
private fun UnitGroup(
    heading: String,
    selected: String,
    options: List<Pair<String, String>>,
    note: String? = null,
    onSelect: (String) -> Unit,
) {
    val known = options.any { it.first == selected }
    PreferenceGroup(heading = heading, description = note) {
        options.forEach { (value, label) ->
            RadioPreference(
                label = label,
                selected = value == selected || (!known && value == UnitChoices.FOLLOW),
            ) { onSelect(value) }
        }
    }
}
