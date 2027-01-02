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

package dev.dawnofwar911.enhancedglance

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Source
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.datastore.preferences.core.Preferences
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceAirSky
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceMeteoAlarm
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceWarnings
import dev.dawnofwar911.enhancedglance.smartspace.provider.PollenProvider
import dev.dawnofwar911.enhancedglance.smartspace.provider.WeatherWarningProvider
import java.util.Locale

/*
 * Cards › Weather & sky's detail pages: Weather warnings (where they come from, and the Met Office
 * region or the MeteoAlarm country and area), UV index (show from) and Pollen (show from level).
 */

@Composable
private fun warningSourceLabel(source: String): String = stringResource(
    when (source) {
        GlanceWarnings.Source.MET_OFFICE.key -> R.string.warnings_source_metoffice
        GlanceWarnings.Source.METEOALARM.key -> R.string.warnings_source_meteoalarm
        else -> R.string.settings_warnings_source_auto_short
    },
)

/** "Automatic · South East England". */
@Composable
internal fun warningsSummary(prefs: Preferences): String {
    val source = prefs[GlancePrefs.weatherWarningSource]
    val region = GlanceWarnings.Region.values().firstOrNull { it.code == prefs[GlancePrefs.weatherWarningRegion] }
    val where = if (source != GlanceWarnings.Source.METEOALARM.key && region != null) stringResource(WeatherWarningProvider.regionName(region)) else null
    return listOfNotNull(warningSourceLabel(source), where).joinToString(" · ")
}

/** Cards › Weather & sky › Weather warnings. */
@Composable
internal fun WarningsPage() {
    val context = LocalContext.current
    val prefs = prefsState() ?: return
    val source = prefs[GlancePrefs.weatherWarningSource]
    SettingsPage(label = stringResource(R.string.smartspace_weather_warnings)) {
        PrefMainSwitch(
            GlancePrefs.weatherWarnings,
            prefs,
            stringResource(R.string.settings_warnings_switch),
            description = stringResource(R.string.warnings_description),
        ) {
            PreferenceGroup(heading = stringResource(R.string.settings_group_source)) {
                ListPreference(
                    label = stringResource(R.string.warnings_source),
                    options = listOf(
                        GlanceWarnings.SOURCE_AUTO to stringResource(R.string.warnings_source_auto),
                        GlanceWarnings.Source.MET_OFFICE.key to stringResource(R.string.warnings_source_metoffice),
                        GlanceWarnings.Source.METEOALARM.key to stringResource(R.string.warnings_source_meteoalarm),
                    ),
                    selected = source,
                    icon = Icons.Rounded.Source,
                ) { setPref(context, GlancePrefs.weatherWarningSource, it) }
                // Met Office region: not while the source is MeteoAlarm (hidden, value kept; DESIGN.md 4.7).
                ShownWhen(source != GlanceWarnings.Source.METEOALARM.key) {
                    ListPreference(
                        label = stringResource(R.string.metoffice_region),
                        options = listOf(GlanceWarnings.REGION_AUTO to stringResource(R.string.metoffice_region_auto)) +
                            GlanceWarnings.Region.values().map { it.code to stringResource(WeatherWarningProvider.regionName(it)) },
                        selected = prefs[GlancePrefs.weatherWarningRegion],
                        icon = Icons.Rounded.Map,
                    ) { setPref(context, GlancePrefs.weatherWarningRegion, it) }
                }
            }
            // MeteoAlarm: not while the source is the Met Office (hidden, values kept; DESIGN.md 4.7).
            ShownWhen(source != GlanceWarnings.Source.MET_OFFICE.key) {
                PreferenceGroup(
                    heading = stringResource(R.string.settings_group_meteoalarm),
                    description = stringResource(R.string.settings_warnings_note),
                ) {
                    val countries = GlanceMeteoAlarm.COUNTRIES.keys
                        .map { it to Locale("", it).getDisplayCountry(Locale.getDefault()) }
                        .sortedBy { it.second }
                    ListPreference(
                        label = stringResource(R.string.warnings_country),
                        options = listOf(GlanceWarnings.SOURCE_AUTO to stringResource(R.string.warnings_country_auto)) + countries,
                        selected = prefs[GlancePrefs.weatherWarningCountry],
                        icon = Icons.Rounded.Flag,
                    ) { setPref(context, GlancePrefs.weatherWarningCountry, it) }
                    val area = prefs[GlancePrefs.weatherWarningArea]
                    TextFieldPreference(
                        label = stringResource(R.string.warnings_area),
                        summary = area.ifBlank { stringResource(R.string.warnings_area_auto) },
                        initial = area,
                        icon = Icons.Rounded.Place,
                    ) { setPref(context, GlancePrefs.weatherWarningArea, it.trim()) }
                }
            }
        }
    }
}

private fun uvOf(prefs: Preferences) = prefs[GlancePrefs.uvThreshold].coerceIn(3, 11)

@Composable
internal fun uvSummary(prefs: Preferences): String = stringResource(R.string.settings_uv_summary, uvOf(prefs))

/** Cards › Weather & sky › UV index. */
@Composable
internal fun UvPage() {
    val context = LocalContext.current
    val prefs = prefsState() ?: return
    SettingsPage(label = stringResource(R.string.smartspace_uv)) {
        PrefMainSwitch(GlancePrefs.uvIndex, prefs, stringResource(R.string.settings_uv_switch)) {
            PreferenceGroup(
                heading = stringResource(R.string.settings_group_when_to_show),
                description = stringResource(R.string.settings_uv_note),
            ) {
                IntSliderPreference(
                    label = stringResource(R.string.settings_uv_threshold),
                    value = uvOf(prefs),
                    range = 3..11,
                    valueText = { it.toString() },
                    icon = Icons.Rounded.Tune,
                ) { setPref(context, GlancePrefs.uvThreshold, it) }
            }
        }
    }
}

private val POLLEN_LEVELS = listOf(GlanceAirSky.Level.MODERATE, GlanceAirSky.Level.HIGH, GlanceAirSky.Level.VERY_HIGH)

@Composable
private fun pollenLabel(level: GlanceAirSky.Level): String =
    stringResource(PollenProvider.levelRes(level)).replaceFirstChar { it.titlecase(Locale.getDefault()) }

@Composable
internal fun pollenSummary(prefs: Preferences): String =
    stringResource(R.string.settings_pollen_summary, stringResource(PollenProvider.levelRes(GlanceAirSky.Level.fromKey(prefs[GlancePrefs.pollenLevel]))))

/** Cards › Weather & sky › Pollen: the level as a radio group on the page. */
@Composable
internal fun PollenPage() {
    val context = LocalContext.current
    val prefs = prefsState() ?: return
    val level = GlanceAirSky.Level.fromKey(prefs[GlancePrefs.pollenLevel])
    SettingsPage(label = stringResource(R.string.smartspace_pollen)) {
        PrefMainSwitch(GlancePrefs.pollen, prefs, stringResource(R.string.settings_pollen_switch)) {
            PreferenceGroup(
                heading = stringResource(R.string.settings_group_when_to_show),
                description = stringResource(R.string.settings_pollen_note),
            ) {
                POLLEN_LEVELS.forEach { l ->
                    RadioPreference(label = pollenLabel(l), selected = l == level) {
                        setPref(context, GlancePrefs.pollenLevel, l.key)
                    }
                }
            }
        }
    }
}
