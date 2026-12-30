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
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.Business
import androidx.compose.material.icons.rounded.CalendarViewWeek
import androidx.compose.material.icons.rounded.Commute
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.datastore.preferences.core.Preferences
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceCommute
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

/*
 * Cards & sources: the morning commute (under Leave by: work address, days, arrival time) and the
 * earbuds & watch battery options (watches, low-battery nudge and its level).
 */

@Composable
internal fun CommuteRows(prefs: Preferences) {
    val context = LocalContext.current
    val address = prefs[GlancePrefs.commuteWorkAddress]
    SwitchPreference(
        label = stringResource(R.string.smartspace_commute),
        checked = prefs[GlancePrefs.commute],
        onCheckedChange = { setPref(context, GlancePrefs.commute, it) },
        icon = Icons.Rounded.Commute,
        description = if (prefs[GlancePrefs.commute] && address.isBlank()) {
            stringResource(R.string.commute_needs_address)
        } else {
            stringResource(R.string.commute_description)
        },
    )
    if (!prefs[GlancePrefs.commute]) return
    TextFieldPreference(
        label = stringResource(R.string.commute_address),
        summary = address.ifBlank { stringResource(R.string.commute_address_not_set) },
        initial = address,
        icon = Icons.Rounded.Business,
    ) { setPref(context, GlancePrefs.commuteWorkAddress, it.trim()) }
    val locale = Locale.getDefault()
    MultiChoicePreference(
        label = stringResource(R.string.commute_days),
        options = DayOfWeek.values().map { it.value.toString() to it.getDisplayName(TextStyle.FULL, locale) },
        selected = prefs[GlancePrefs.commuteDays],
        none = stringResource(R.string.commute_days_none),
        icon = Icons.Rounded.CalendarViewWeek,
        summary = DayOfWeek.values().filter { it.value.toString() in prefs[GlancePrefs.commuteDays] }
            .joinToString { it.getDisplayName(TextStyle.SHORT, locale) }
            .ifEmpty { stringResource(R.string.commute_days_none) },
    ) { setPref(context, GlancePrefs.commuteDays, it) }
    IntSliderPreference(
        label = stringResource(R.string.commute_arrive),
        value = prefs[GlancePrefs.commuteArriveMinutes].coerceIn(ARRIVE_RANGE),
        range = ARRIVE_RANGE,
        step = 15,
        valueText = { GlanceCommute.clock(it) },
        icon = Icons.Rounded.Schedule,
    ) { setPref(context, GlancePrefs.commuteArriveMinutes, it) }
}

/** 05:00 to 12:00 in quarter hours. */
private val ARRIVE_RANGE = 5 * 60..12 * 60

@Composable
internal fun DeviceBatteryRows(prefs: Preferences) {
    val context = LocalContext.current
    SwitchPreference(
        label = stringResource(R.string.device_battery_watches),
        checked = prefs[GlancePrefs.deviceBatteryWatch],
        onCheckedChange = { setPref(context, GlancePrefs.deviceBatteryWatch, it) },
        icon = Icons.Rounded.Watch,
        description = stringResource(R.string.device_battery_watches_description),
    )
    SwitchPreference(
        label = stringResource(R.string.device_battery_low_nudge),
        checked = prefs[GlancePrefs.deviceBatteryLowNudge],
        onCheckedChange = { setPref(context, GlancePrefs.deviceBatteryLowNudge, it) },
        icon = Icons.Rounded.BatteryAlert,
    )
    if (prefs[GlancePrefs.deviceBatteryLowNudge]) {
        IntSliderPreference(
            label = stringResource(R.string.device_battery_low_level),
            value = prefs[GlancePrefs.deviceBatteryLow].coerceIn(5, 50),
            range = 5..50,
            step = 5,
            valueText = { context.getString(R.string.n_percent, it) },
        ) { setPref(context, GlancePrefs.deviceBatteryLow, it) }
    }
}
