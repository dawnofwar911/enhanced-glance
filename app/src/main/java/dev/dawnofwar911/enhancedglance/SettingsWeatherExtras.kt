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
import androidx.compose.material.icons.rounded.LocalFlorist
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Source
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.Brightness4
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
 * Cards & sources > Weather, the rows added with the warnings sources and the air and sky cards:
 * where warnings come from (and the Met Office region, or the MeteoAlarm country and area), and
 * the UV, pollen and golden hour switches with their levels.
 */

/** Under the Weather warnings switch. */
@Composable
internal fun WarningSourceRows(prefs: Preferences) {
    val context = LocalContext.current
    val source = prefs[GlancePrefs.weatherWarningSource]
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
    if (source != GlanceWarnings.Source.METEOALARM.key) {
        ListPreference(
            label = stringResource(R.string.metoffice_region),
            options = listOf(GlanceWarnings.REGION_AUTO to stringResource(R.string.metoffice_region_auto)) +
                GlanceWarnings.Region.values().map { it.code to stringResource(WeatherWarningProvider.regionName(it)) },
            selected = prefs[GlancePrefs.weatherWarningRegion],
            icon = Icons.Rounded.Map,
        ) { setPref(context, GlancePrefs.weatherWarningRegion, it) }
    }
    if (source != GlanceWarnings.Source.MET_OFFICE.key) {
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

/** UV, pollen and golden hour: a switch each, with its level under it while it is on. */
@Composable
internal fun AirSkyRows(prefs: Preferences) {
    val context = LocalContext.current
    SwitchPreference(
        label = stringResource(R.string.smartspace_uv),
        checked = prefs[GlancePrefs.uvIndex],
        onCheckedChange = { setPref(context, GlancePrefs.uvIndex, it) },
        icon = Icons.Rounded.WbSunny,
        description = stringResource(R.string.settings_uv_description),
    )
    if (prefs[GlancePrefs.uvIndex]) {
        IntSliderPreference(
            label = stringResource(R.string.settings_uv_threshold),
            value = prefs[GlancePrefs.uvThreshold].coerceIn(3, 11),
            range = 3..11,
            valueText = { it.toString() },
            icon = Icons.Rounded.Tune,
        ) { setPref(context, GlancePrefs.uvThreshold, it) }
    }
    SwitchPreference(
        label = stringResource(R.string.smartspace_pollen),
        checked = prefs[GlancePrefs.pollen],
        onCheckedChange = { setPref(context, GlancePrefs.pollen, it) },
        icon = Icons.Rounded.LocalFlorist,
        description = stringResource(R.string.settings_pollen_description),
    )
    if (prefs[GlancePrefs.pollen]) {
        ListPreference(
            label = stringResource(R.string.settings_pollen_level),
            options = listOf(GlanceAirSky.Level.MODERATE, GlanceAirSky.Level.HIGH, GlanceAirSky.Level.VERY_HIGH)
                .map { level -> level.key to stringResource(PollenProvider.levelRes(level)).replaceFirstChar { it.titlecase(Locale.getDefault()) } },
            selected = GlanceAirSky.Level.fromKey(prefs[GlancePrefs.pollenLevel]).key,
            icon = Icons.Rounded.Tune,
        ) { setPref(context, GlancePrefs.pollenLevel, it) }
    }
    SwitchPreference(
        label = stringResource(R.string.smartspace_golden_hour),
        checked = prefs[GlancePrefs.goldenHour],
        onCheckedChange = { setPref(context, GlancePrefs.goldenHour, it) },
        icon = Icons.Rounded.Brightness4,
        description = stringResource(R.string.settings_golden_hour_description),
    )
}
