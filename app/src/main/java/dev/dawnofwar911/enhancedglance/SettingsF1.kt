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

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AlarmOn
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.datastore.preferences.core.Preferences
import dev.dawnofwar911.enhancedglance.f1.F1LiveAlarm
import dev.dawnofwar911.enhancedglance.f1.F1LiveHub
import dev.dawnofwar911.enhancedglance.f1.F1LiveService
import dev.dawnofwar911.enhancedglance.f1.F1Notifications
import dev.dawnofwar911.enhancedglance.f1.F1Repository
import dev.dawnofwar911.enhancedglance.f1.core.F1AlertKind
import dev.dawnofwar911.enhancedglance.f1.core.F1Follow
import dev.dawnofwar911.enhancedglance.f1.core.F1Kind
import dev.dawnofwar911.enhancedglance.f1.core.F1LiveField
import dev.dawnofwar911.enhancedglance.f1.core.F1Replay
import dev.dawnofwar911.enhancedglance.f1.core.F1Settings
import dev.dawnofwar911.enhancedglance.f1.core.F1Tap
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import dev.dawnofwar911.enhancedglance.smartspace.glance.PermissionRequestActivity

/**
 * Cards › Sport › Formula 1. Origami's single F1 switch is the main switch at the top; under it
 * Preview a race, who you follow, what shows on the widget (Sessions, Live card and Alerts are
 * their own pages) and the notifications.
 */
@Composable
internal fun F1SettingsScreen(onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val prefs = prefsState() ?: return
    val tick = LocalResumeTick.current
    SettingsPage(label = stringResource(R.string.settings_f1)) {
        PrefMainSwitch(
            GlancePrefs.f1,
            prefs,
            stringResource(R.string.settings_f1_switch),
            description = stringResource(R.string.f1_settings_description),
        ) {
            PreferenceGroup {
                F1PreviewRow(tick = tick)
            }
            F1FollowGroup(prefs)

            PreferenceGroup(heading = stringResource(R.string.settings_group_on_the_widget)) {
                ClickablePreference(
                    label = stringResource(R.string.f1_sessions_heading),
                    icon = Icons.Rounded.Flag,
                    subtitle = f1SessionsSummary(prefs),
                ) { onOpen(SettingsRoutes.F1_SESSIONS) }
                ListPreference(
                    label = stringResource(R.string.f1_countdown),
                    options = F1Settings.COUNTDOWN_KEYS.map { it to stringResource(countdownLabel(it)) },
                    selected = prefs[GlancePrefs.f1Countdown],
                    icon = Icons.Rounded.HourglassTop,
                ) { setPref(context, GlancePrefs.f1Countdown, it) }
                val fields = prefs[GlancePrefs.f1LiveFields].count { key -> F1LiveField.entries.any { it.key == key } }
                SwitchPreference(
                    label = stringResource(R.string.f1_live_card),
                    checked = prefs[GlancePrefs.f1LiveCard],
                    onCheckedChange = { setPref(context, GlancePrefs.f1LiveCard, it) },
                    icon = Icons.Rounded.Speed,
                    description = if (fields == 0) {
                        stringResource(R.string.f1_live_fields_none)
                    } else {
                        pluralStringResource(R.plurals.settings_f1_live_summary, fields, fields)
                    },
                    onClick = { onOpen(SettingsRoutes.F1_LIVE) },
                )
                ListPreference(
                    label = stringResource(R.string.f1_results),
                    options = F1Settings.RESULTS_HOURS.map { h ->
                        h.toString() to if (h == 0) stringResource(R.string.f1_results_off) else pluralStringResource(R.plurals.f1_results_hours, h, h)
                    },
                    selected = prefs[GlancePrefs.f1ResultsHours].toString(),
                    icon = Icons.Rounded.EmojiEvents,
                ) { setPref(context, GlancePrefs.f1ResultsHours, it.toInt()) }
                ListPreference(
                    label = stringResource(R.string.f1_tap_heading),
                    options = F1Tap.entries.map { it.key to stringResource(tapLabel(it)) },
                    selected = prefs[GlancePrefs.f1Tap],
                    icon = Icons.Rounded.TouchApp,
                ) { setPref(context, GlancePrefs.f1Tap, it) }
            }

            PreferenceGroup(heading = stringResource(R.string.settings_group_notifications)) {
                ClickablePreference(
                    label = stringResource(R.string.f1_alerts_heading),
                    icon = Icons.Rounded.NotificationsActive,
                    subtitle = f1AlertsSummary(prefs),
                ) { onOpen(SettingsRoutes.F1_ALERTS) }
            }
        }
    }
}

@Composable
private fun f1SessionsSummary(prefs: Preferences): String {
    val on = prefs[GlancePrefs.f1Sessions]
    return F1Kind.SETTING_KEYS.filter { it in on }.map { stringResource(sessionLabel(it)) }
        .joinToString(", ").ifEmpty { stringResource(R.string.settings_none) }
}

@Composable
private fun f1AlertsSummary(prefs: Preferences): String {
    val on = prefs[GlancePrefs.f1Alerts]
    return F1AlertKind.entries.filter { it.key in on }.map { stringResource(alertLabel(it)) }
        .joinToString(", ").ifEmpty { stringResource(R.string.settings_off) }
}

/** Cards › Sport › Formula 1 › Sessions: which sessions get cards. */
@Composable
internal fun F1SessionsPage() {
    val context = LocalContext.current
    val prefs = prefsState() ?: return
    SettingsPage(label = stringResource(R.string.f1_sessions_heading)) {
        PreferenceGroup(heading = stringResource(R.string.settings_group_show_cards_for)) {
            val sessions = prefs[GlancePrefs.f1Sessions]
            F1Kind.SETTING_KEYS.forEach { key ->
                SwitchPreference(
                    label = stringResource(sessionLabel(key)),
                    checked = key in sessions,
                    onCheckedChange = { on -> setPref(context, GlancePrefs.f1Sessions, if (on) sessions + key else sessions - key) },
                    icon = Icons.Rounded.Flag,
                )
            }
        }
    }
}

/** Cards › Sport › Formula 1 › Live card: its switch, then what it shows (a checklist on the page). */
@Composable
internal fun F1LiveCardPage() {
    val context = LocalContext.current
    val prefs = prefsState() ?: return
    SettingsPage(label = stringResource(R.string.f1_live_card)) {
        PrefMainSwitch(
            GlancePrefs.f1LiveCard,
            prefs,
            stringResource(R.string.f1_live_card),
            description = stringResource(R.string.f1_live_card_description),
        ) {
            val fields = prefs[GlancePrefs.f1LiveFields]
            PreferenceGroup(
                heading = stringResource(R.string.f1_live_fields),
                description = stringResource(R.string.settings_f1_live_note),
            ) {
                F1LiveField.entries.forEach { field ->
                    CheckboxPreference(
                        label = stringResource(fieldLabel(field)),
                        checked = field.key in fields,
                        onCheckedChange = { on ->
                            setPref(context, GlancePrefs.f1LiveFields, if (on) fields + field.key else fields - field.key)
                        },
                    )
                }
            }
        }
    }
}

/** Cards › Sport › Formula 1 › Alerts: what to be notified about, and the permissions it needs. */
@Composable
internal fun F1AlertsPage() {
    val context = LocalContext.current
    val prefs = prefsState() ?: return
    val tick = LocalResumeTick.current
    val alerts = prefs[GlancePrefs.f1Alerts]
    SettingsPage(label = stringResource(R.string.f1_alerts_heading)) {
        PreferenceGroup(heading = stringResource(R.string.settings_group_notify_about)) {
            F1AlertKind.entries.forEach { kind ->
                SwitchPreference(
                    label = stringResource(alertLabel(kind)),
                    checked = kind.key in alerts,
                    onCheckedChange = { on -> setPref(context, GlancePrefs.f1Alerts, if (on) alerts + kind.key else alerts - kind.key) },
                    icon = Icons.Rounded.NotificationsActive,
                )
            }
        }
        val notifyGranted = remember(tick) { F1Notifications.canNotify(context) }
        val exact = remember(tick) { F1LiveAlarm.canExact(context) }
        val askNotify = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        PreferenceGroup(heading = stringResource(R.string.settings_group_permissions)) {
            ClickablePreference(
                label = stringResource(R.string.f1_permission_notifications),
                icon = Icons.Rounded.Notifications,
                subtitle = if (notifyGranted) stringResource(R.string.settings_permission_allowed) else stringResource(R.string.f1_permission_notifications_description),
                onClick = if (notifyGranted || !askNotify) null else ({
                    runCatching {
                        context.startActivity(
                            PermissionRequestActivity.intent(context, Manifest.permission.POST_NOTIFICATIONS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                }),
            )
            ClickablePreference(
                label = stringResource(R.string.f1_permission_exact_alarm),
                icon = Icons.Rounded.AlarmOn,
                subtitle = if (exact) stringResource(R.string.settings_permission_allowed) else stringResource(R.string.f1_permission_exact_alarm_description),
                onClick = if (exact) null else ({
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.fromParts("package", context.packageName, null))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                }),
            )
        }
    }
}

/**
 * "Preview a race": one tap plays the bundled 2026 Abu Dhabi race at [F1Replay.PREVIEW_SPEED]
 * through the real F1 card (normal styling, labelled "Replay") and the notification; it ends by
 * itself shortly after the results card, or here / from the notification with Stop.
 */
@Composable
private fun F1PreviewRow(tick: Int) {
    val context = LocalContext.current
    val version by F1LiveHub.version.collectAsState()
    val run = remember(version, tick) { F1LiveHub.replay }
    val error = remember(version, tick) { F1LiveHub.replayError }
    if (run != null) {
        ClickablePreference(
            label = stringResource(R.string.f1_preview_stop),
            icon = Icons.Rounded.Stop,
            subtitle = stringResource(R.string.f1_preview_running, run.meetingName(null)),
        ) { F1LiveService.stop(context) }
    } else {
        ClickablePreference(
            label = stringResource(R.string.f1_preview),
            icon = Icons.Rounded.PlayArrow,
            subtitle = if (error != null) stringResource(R.string.f1_preview_failed) + " · " + error else stringResource(R.string.f1_preview_description),
        ) { F1LiveService.startPreview(context) }
    }
}

/**
 * About & troubleshooting › Developer options: the F1 replay at a chosen speed, Stop, why the
 * last one failed, and the live tracker's raw status. Kept out of the normal F1 settings.
 */
@Composable
internal fun F1DeveloperRows() {
    val context = LocalContext.current
    val version by F1LiveHub.version.collectAsState()
    val replay = remember(version) { F1LiveHub.replay }
    val replayError = remember(version) { F1LiveHub.replayError }
    val status = remember(version) {
        "source ${F1LiveHub.source.name.lowercase()}, service ${if (F1LiveService.running) "running" else "stopped"}" +
            (replay?.let { ", replay ${it.speed}x${if (it.preview) " (preview)" else ""}${if (it.finishedAt != null) ", finished" else ""}" } ?: "")
    }
    ClickablePreference(label = stringResource(R.string.f1_dev_status), icon = Icons.Rounded.Info, subtitle = status, onClick = null)
    if (replay != null) {
        ClickablePreference(
            label = stringResource(R.string.f1_dev_replay_stop),
            icon = Icons.Rounded.Stop,
            subtitle = stringResource(R.string.f1_dev_replay_running, replay.speed),
        ) { F1LiveService.stop(context) }
    }
    if (replay == null && replayError != null) {
        ClickablePreference(label = stringResource(R.string.f1_dev_replay_failed), icon = Icons.Rounded.Error, subtitle = replayError, onClick = null)
    }
    F1Replay.SPEEDS.forEach { speed ->
        ClickablePreference(
            label = stringResource(R.string.f1_dev_replay_start, speed),
            icon = Icons.Rounded.PlayArrow,
            subtitle = stringResource(R.string.f1_dev_replay_start_description),
        ) { F1LiveService.startReplay(context, speed) }
    }
}

/**
 * Drivers and teams to follow, picked from this season's standings. The standings are fetched
 * only while Formula 1 is on, or when the user taps Load the grid (1.0.1: the page used to fetch
 * them while F1 was off); otherwise whatever is cached is shown.
 */
@Composable
internal fun F1FollowGroup(prefs: Preferences) {
    val context = LocalContext.current
    val f1On = prefs[GlancePrefs.f1]
    var loadAsked by remember { mutableStateOf(false) }
    var drivers by remember { mutableStateOf<List<Pair<String, String>>?>(null) }
    var teams by remember { mutableStateOf<List<Pair<String, String>>?>(null) }
    var failed by remember { mutableStateOf(false) }
    val network = F1Settings.followNetwork(f1On, loadAsked)
    LaunchedEffect(network) {
        val standings = F1Repository.driverStandings(context, network = network)
        drivers = standings.map { it.code to "${it.givenName} ${it.familyName} (${it.code})" }
        teams = F1Repository.teamStandings(context, network = network).map { it.name to it.name }
            .ifEmpty { standings.mapNotNull { it.team }.distinct().map { it to it } }
        failed = network && standings.isEmpty()
    }
    val followedDrivers = prefs[GlancePrefs.f1FollowDrivers]
    val followedTeams = prefs[GlancePrefs.f1FollowTeams]
    val none = stringResource(R.string.f1_follow_none)
    val offline = !network && drivers.isNullOrEmpty()
    val status = when {
        failed -> stringResource(R.string.f1_follow_unavailable)
        offline && drivers != null -> stringResource(R.string.f1_follow_off)
        drivers == null -> stringResource(R.string.f1_follow_loading)
        else -> null
    }
    // Keep followed names the standings don't list (a driver who left) selectable, so they can be removed.
    val driverOptions = drivers.orEmpty() + followedDrivers.filter { code -> drivers.orEmpty().none { it.first == code } }.map { it to it }
    val teamOptions = teams.orEmpty() + followedTeams.filter { name -> teams.orEmpty().none { F1Follow.teamKey(it.first) == F1Follow.teamKey(name) } }.map { it to it }
    PreferenceGroup(heading = stringResource(R.string.f1_follow_heading)) {
        if (offline && drivers != null) {
            ClickablePreference(
                label = stringResource(R.string.f1_follow_load),
                icon = Icons.Rounded.Download,
                subtitle = stringResource(R.string.f1_follow_load_description),
            ) { loadAsked = true }
        }
        MultiChoicePreference(
            label = stringResource(R.string.f1_follow_drivers),
            options = driverOptions,
            selected = followedDrivers,
            none = status ?: none,
            icon = Icons.Rounded.Person,
            summary = followedDrivers.sorted().joinToString().ifEmpty { status ?: none },
        ) { setPref(context, GlancePrefs.f1FollowDrivers, it) }
        MultiChoicePreference(
            label = stringResource(R.string.f1_follow_teams),
            options = teamOptions,
            selected = followedTeams,
            none = status ?: none,
            icon = Icons.Rounded.Groups,
        ) { setPref(context, GlancePrefs.f1FollowTeams, it) }
    }
}

private fun sessionLabel(key: String) = when (key) {
    "race" -> R.string.f1_session_race
    "sprint" -> R.string.f1_session_sprint
    "qualifying" -> R.string.f1_session_qualifying
    "sprint_qualifying" -> R.string.f1_session_sprint_qualifying
    else -> R.string.f1_session_practice
}

private fun countdownLabel(key: String) = when (key) {
    "off" -> R.string.f1_countdown_off
    "1h" -> R.string.f1_countdown_1h
    "1w" -> R.string.f1_countdown_1w
    else -> R.string.f1_countdown_1d
}

private fun fieldLabel(field: F1LiveField) = when (field) {
    F1LiveField.TOP3 -> R.string.f1_field_name_top3
    F1LiveField.LEADER -> R.string.f1_field_name_leader
    F1LiveField.FOLLOWED -> R.string.f1_field_name_followed
    F1LiveField.LAP -> R.string.f1_field_name_lap
    F1LiveField.FLAGS -> R.string.f1_field_name_flags
    F1LiveField.FASTEST_LAP -> R.string.f1_field_name_fastest_lap
    F1LiveField.GAINED -> R.string.f1_field_name_gained
    F1LiveField.PITS -> R.string.f1_field_name_pits
    F1LiveField.RACE_CONTROL -> R.string.f1_field_name_race_control
}

private fun alertLabel(kind: F1AlertKind) = when (kind) {
    F1AlertKind.SESSION_START -> R.string.f1_alert_name_session_start
    F1AlertKind.RED_FLAG_SC -> R.string.f1_alert_name_red_flag_sc
    F1AlertKind.OVERTAKE -> R.string.f1_alert_name_overtakes
    F1AlertKind.RETIREMENT -> R.string.f1_alert_name_retirements
    F1AlertKind.FINAL_RESULT -> R.string.f1_alert_name_final_result
}

private fun tapLabel(tap: F1Tap) = when (tap) {
    F1Tap.APP -> R.string.f1_tap_app
    F1Tap.LIVE_TIMING -> R.string.f1_tap_live_timing
    F1Tap.STANDINGS -> R.string.f1_tap_standings
}
