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
 * Cards › Calendar & travel › Leave by and › Morning commute (work address, days, arrival time),
 * and Cards › Phone & devices › Earbuds & watch battery (watches, low-battery nudge and its level).
 * Each is a detail page: the card's main switch at the top, its options under it.
 */

/** The buffer before leaving, 0 to 45 minutes. */
private fun bufferOf(prefs: Preferences) = prefs[GlancePrefs.leaveByBufferMinutes].coerceIn(0, 45)

@Composable
internal fun leaveBySummary(prefs: Preferences): String = stringResource(R.string.settings_leave_by_summary, bufferOf(prefs))

/** Cards › Calendar & travel › Leave by. */
@Composable
internal fun LeaveByPage() {
    val context = LocalContext.current
    val prefs = prefsState() ?: return
    SettingsPage(label = stringResource(R.string.settings_leave_by)) {
        PrefMainSwitch(GlancePrefs.leaveBy, prefs, stringResource(R.string.settings_leave_by_switch)) {
            PreferenceGroup(
                heading = stringResource(R.string.settings_group_timing),
                description = stringResource(R.string.settings_leave_by_note),
            ) {
                val unit = stringResource(R.string.glance_leave_by_minutes_unit)
                IntSliderPreference(
                    label = stringResource(R.string.glance_leave_by_buffer),
                    value = bufferOf(prefs),
                    range = 0..45,
                    step = 5,
                    valueText = { "$it $unit" },
                    icon = Icons.Rounded.Schedule,
                ) { setPref(context, GlancePrefs.leaveByBufferMinutes, it) }
            }
        }
    }
}

/** "Mon–Fri · arrive by 08:30", or that the work address is missing. */
@Composable
internal fun commuteSummary(prefs: Preferences): String {
    if (prefs[GlancePrefs.commuteWorkAddress].isBlank()) return stringResource(R.string.commute_address_not_set)
    val locale = Locale.getDefault()
    val days = DayOfWeek.values().filter { it.value.toString() in prefs[GlancePrefs.commuteDays] }
        .joinToString { it.getDisplayName(TextStyle.SHORT, locale) }
        .ifEmpty { stringResource(R.string.commute_days_none) }
    return stringResource(R.string.settings_commute_summary, days, GlanceCommute.clock(prefs[GlancePrefs.commuteArriveMinutes].coerceIn(ARRIVE_RANGE)))
}

/** Cards › Calendar & travel › Morning commute. */
@Composable
internal fun CommutePage() {
    val context = LocalContext.current
    val prefs = prefsState() ?: return
    val address = prefs[GlancePrefs.commuteWorkAddress]
    SettingsPage(label = stringResource(R.string.smartspace_commute)) {
        PrefMainSwitch(GlancePrefs.commute, prefs, stringResource(R.string.settings_commute_switch)) {
            PreferenceGroup(
                heading = stringResource(R.string.settings_group_where),
                description = if (prefs[GlancePrefs.commute] && address.isBlank()) stringResource(R.string.commute_needs_address) else null,
            ) {
                TextFieldPreference(
                    label = stringResource(R.string.commute_address),
                    summary = address.ifBlank { stringResource(R.string.commute_address_not_set) },
                    initial = address,
                    icon = Icons.Rounded.Business,
                ) { setPref(context, GlancePrefs.commuteWorkAddress, it.trim()) }
            }
            val locale = Locale.getDefault()
            PreferenceGroup(
                heading = stringResource(R.string.settings_group_when),
                description = stringResource(R.string.settings_commute_note, bufferOf(prefs)),
            ) {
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
        }
    }
}

/** 05:00 to 12:00 in quarter hours. */
private val ARRIVE_RANGE = 5 * 60..12 * 60

/** "Watches too · nudge at 20%". */
@Composable
internal fun earbudsSummary(prefs: Preferences): String = listOfNotNull(
    stringResource(R.string.device_battery_watches).takeIf { prefs[GlancePrefs.deviceBatteryWatch] },
    stringResource(R.string.settings_earbuds_nudge_at, prefs[GlancePrefs.deviceBatteryLow].coerceIn(5, 50))
        .takeIf { prefs[GlancePrefs.deviceBatteryLowNudge] },
).joinToString(" · ").ifEmpty { stringResource(R.string.settings_earbuds_summary_plain) }

/** Cards › Phone & devices › Earbuds & watch battery. */
@Composable
internal fun EarbudsPage() {
    val context = LocalContext.current
    val prefs = prefsState() ?: return
    SettingsPage(label = stringResource(R.string.smartspace_headphone_battery)) {
        PrefMainSwitch(GlancePrefs.headphoneBattery, prefs, stringResource(R.string.settings_earbuds_switch)) {
            PreferenceGroup(heading = stringResource(R.string.settings_group_devices)) {
                SwitchPreference(
                    label = stringResource(R.string.device_battery_watches),
                    checked = prefs[GlancePrefs.deviceBatteryWatch],
                    onCheckedChange = { setPref(context, GlancePrefs.deviceBatteryWatch, it) },
                    icon = Icons.Rounded.Watch,
                    description = stringResource(R.string.device_battery_watches_description),
                )
            }
            val nudge = prefs[GlancePrefs.deviceBatteryLowNudge]
            PreferenceGroup(heading = stringResource(R.string.settings_group_low_battery)) {
                SwitchPreference(
                    label = stringResource(R.string.device_battery_low_nudge),
                    checked = nudge,
                    onCheckedChange = { setPref(context, GlancePrefs.deviceBatteryLowNudge, it) },
                    icon = Icons.Rounded.BatteryAlert,
                )
                ShownWhen(nudge) {
                    IntSliderPreference(
                        label = stringResource(R.string.device_battery_low_level),
                        value = prefs[GlancePrefs.deviceBatteryLow].coerceIn(5, 50),
                        range = 5..50,
                        step = 5,
                        valueText = { context.getString(R.string.n_percent, it) },
                        icon = Icons.Rounded.BatteryAlert,
                    ) { setPref(context, GlancePrefs.deviceBatteryLow, it) }
                }
            }
        }
    }
}
