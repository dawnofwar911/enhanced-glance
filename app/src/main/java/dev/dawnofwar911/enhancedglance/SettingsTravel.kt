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

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CurrencyExchange
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.datastore.preferences.core.Preferences
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import dev.dawnofwar911.enhancedglance.smartspace.provider.TravelHome
import dev.dawnofwar911.enhancedglance.travel.TravelMode
import java.util.Locale
import java.util.TimeZone

/*
 * Cards › Calendar & travel › Travel mode: the main switch, home (country and time zone, detected
 * on first use) and what the card shows. The card appears only while abroad.
 */

private fun countryName(code: String): String =
    code.takeIf { it.isNotBlank() }?.let { Locale("", it).getDisplayCountry(Locale.getDefault()) }?.ifBlank { code } ?: ""

/** "Home: United Kingdom · you're at home" or "… · abroad: Spain". */
@Composable
internal fun travelSummary(prefs: Preferences): String {
    val context = LocalContext.current
    val home = prefs[GlancePrefs.travelHomeCountry]
    if (home.isBlank()) return stringResource(R.string.travel_summary_unset)
    val here = TravelMode.region(TravelHome.networkCountry(context))
    val abroad = TravelMode.isAbroad(home, here, prefs[GlancePrefs.travelHomeZone], TimeZone.getDefault().id, System.currentTimeMillis())
    val state = if (abroad) stringResource(R.string.travel_state_abroad, here?.let { countryName(it) } ?: TimeZone.getDefault().id) else stringResource(R.string.travel_state_home)
    return stringResource(R.string.travel_summary, countryName(home)) + " · " + state
}

@Composable
internal fun TravelPage() {
    val context = LocalContext.current
    val prefs = prefsState() ?: return
    val home = prefs[GlancePrefs.travelHomeCountry]
    val zone = prefs[GlancePrefs.travelHomeZone]
    val countries = remember {
        Locale.getISOCountries().map { it to countryName(it) }.sortedBy { it.second.lowercase() }
    }
    val zones = remember(home) {
        val forCountry = runCatching { android.icu.util.TimeZone.getAvailableIDs(home).toList() }.getOrDefault(emptyList())
        (forCountry + listOfNotNull(zone.takeIf { it.isNotBlank() }, TimeZone.getDefault().id)).distinct()
    }
    SettingsPage(label = stringResource(R.string.smartspace_travel)) {
        PrefMainSwitch(
            GlancePrefs.travel,
            prefs,
            stringResource(R.string.travel_switch),
            description = stringResource(R.string.travel_description),
        ) {
            PreferenceGroup(heading = stringResource(R.string.travel_group_home), description = travelSummary(prefs)) {
                ListPreference(
                    label = stringResource(R.string.travel_home_country),
                    options = countries,
                    selected = home,
                    icon = Icons.Rounded.Home,
                ) { code ->
                    setPref(context, GlancePrefs.travelHomeCountry, code)
                    // A new home country: its own time zone, unless the one stored is already in it.
                    val inCountry = runCatching { android.icu.util.TimeZone.getAvailableIDs(code).toList() }.getOrDefault(emptyList())
                    if (zone !in inCountry) inCountry.firstOrNull()?.let { setPref(context, GlancePrefs.travelHomeZone, it) }
                }
                ListPreference(
                    label = stringResource(R.string.travel_home_zone),
                    options = zones.map { it to it.replace('_', ' ') },
                    selected = zone,
                    icon = Icons.Rounded.Schedule,
                ) { setPref(context, GlancePrefs.travelHomeZone, it) }
                ClickablePreference(
                    label = stringResource(R.string.travel_detect),
                    icon = Icons.Rounded.MyLocation,
                    subtitle = stringResource(R.string.travel_detect_description),
                ) {
                    val (c, z) = TravelHome.detect(context)
                    if (c.isNotBlank()) setPref(context, GlancePrefs.travelHomeCountry, c)
                    setPref(context, GlancePrefs.travelHomeZone, z)
                }
            }
            PreferenceGroup(heading = stringResource(R.string.travel_group_card)) {
                PrefSwitch(GlancePrefs.travelShowTime, prefs, stringResource(R.string.travel_show_time), Icons.Rounded.Schedule)
                PrefSwitch(
                    GlancePrefs.travelShowRate,
                    prefs,
                    stringResource(R.string.travel_show_rate),
                    Icons.Rounded.CurrencyExchange,
                    description = stringResource(R.string.travel_show_rate_description),
                )
                PrefSwitch(GlancePrefs.travelShowWeather, prefs, stringResource(R.string.travel_show_weather), Icons.Rounded.WbSunny)
            }
        }
    }
}

