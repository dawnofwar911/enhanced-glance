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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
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

/** Enhanced Glance: every F1 live tracker setting, on its own page under the Formula 1 switch. */
@Composable
internal fun F1SettingsScreen(tick: Int) {
    val context = LocalContext.current
    val prefs = prefsState() ?: return
    Column(
        Modifier
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 16.dp),
    ) {
        Text(
            stringResource(R.string.f1_settings),
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.padding(horizontal = 24.dp),
        )
        F1PreviewRow(f1On = prefs[GlancePrefs.f1], tick = tick)
        F1FollowSection(prefs)

        Heading(stringResource(R.string.f1_sessions_heading))
        val sessions = prefs[GlancePrefs.f1Sessions]
        F1Kind.SETTING_KEYS.forEach { key ->
            SwitchRow(stringResource(sessionLabel(key)), checked = key in sessions) { on ->
                setPref(context, GlancePrefs.f1Sessions, if (on) sessions + key else sessions - key)
            }
        }

        Heading(stringResource(R.string.f1_cards_heading))
        val countdowns = F1Settings.COUNTDOWN_KEYS.map { it to stringResource(countdownLabel(it)) }
        ChoiceRow(stringResource(R.string.f1_countdown), countdowns, prefs[GlancePrefs.f1Countdown]) {
            setPref(context, GlancePrefs.f1Countdown, it)
        }
        val liveCard = prefs[GlancePrefs.f1LiveCard]
        SwitchRow(stringResource(R.string.f1_live_card), stringResource(R.string.f1_live_card_description), liveCard) {
            setPref(context, GlancePrefs.f1LiveCard, it)
        }
        if (liveCard) {
            val fields = F1LiveField.entries.map { it.key to stringResource(fieldLabel(it)) }
            MultiChoiceRow(
                stringResource(R.string.f1_live_fields),
                fields,
                prefs[GlancePrefs.f1LiveFields],
                none = stringResource(R.string.f1_live_fields_none),
            ) { setPref(context, GlancePrefs.f1LiveFields, it) }
        }
        val results = F1Settings.RESULTS_HOURS.map { h ->
            h.toString() to if (h == 0) stringResource(R.string.f1_results_off) else pluralStringResource(R.plurals.f1_results_hours, h, h)
        }
        ChoiceRow(stringResource(R.string.f1_results), results, prefs[GlancePrefs.f1ResultsHours].toString()) {
            setPref(context, GlancePrefs.f1ResultsHours, it.toInt())
        }

        Heading(stringResource(R.string.f1_alerts_heading))
        val alerts = prefs[GlancePrefs.f1Alerts]
        F1AlertKind.entries.forEach { kind ->
            SwitchRow(stringResource(alertLabel(kind)), checked = kind.key in alerts) { on ->
                setPref(context, GlancePrefs.f1Alerts, if (on) alerts + kind.key else alerts - kind.key)
            }
        }
        val notifyGranted = remember(tick) { F1Notifications.canNotify(context) }
        if (alerts.isNotEmpty() && !notifyGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ClickRow(stringResource(R.string.f1_permission_notifications), stringResource(R.string.f1_permission_notifications_description)) {
                runCatching {
                    context.startActivity(
                        PermissionRequestActivity.intent(context, Manifest.permission.POST_NOTIFICATIONS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            }
        }
        val exact = remember(tick) { F1LiveAlarm.canExact(context) }
        if (!exact && (liveCard || alerts.isNotEmpty())) {
            ClickRow(stringResource(R.string.f1_permission_exact_alarm), stringResource(R.string.f1_permission_exact_alarm_description)) {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.fromParts("package", context.packageName, null))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            }
        }

        Heading(stringResource(R.string.f1_tap_heading))
        val taps = F1Tap.entries.map { it.key to stringResource(tapLabel(it)) }
        ChoiceRow(stringResource(R.string.f1_tap_heading), taps, prefs[GlancePrefs.f1Tap]) { setPref(context, GlancePrefs.f1Tap, it) }

        Spacer(Modifier.height(24.dp))
    }
}

/**
 * "Preview a race": one tap plays the bundled 2026 Abu Dhabi race at [F1Replay.PREVIEW_SPEED]
 * through the real F1 card (normal styling, labelled "Replay") and the notification; it ends by
 * itself shortly after the results card, or here / from the notification with Stop.
 */
@Composable
private fun F1PreviewRow(f1On: Boolean, tick: Int) {
    val context = LocalContext.current
    val version by F1LiveHub.version.collectAsState()
    val run = remember(version, tick) { F1LiveHub.replay }
    val error = remember(version, tick) { F1LiveHub.replayError }
    when {
        run != null -> ClickRow(
            stringResource(R.string.f1_preview_stop),
            stringResource(R.string.f1_preview_running, run.meetingName(null)),
        ) { F1LiveService.stop(context) }
        !f1On -> ClickRow(stringResource(R.string.f1_preview), stringResource(R.string.f1_preview_needs_f1)) {}
        else -> ClickRow(
            stringResource(R.string.f1_preview),
            if (error != null) stringResource(R.string.f1_preview_failed) + " · " + error else stringResource(R.string.f1_preview_description),
        ) { F1LiveService.startPreview(context) }
    }
}

/**
 * Developer options (Settings > Troubleshooting): the F1 replay at a chosen speed, Stop, why the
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
    ClickRow(stringResource(R.string.f1_dev_status), status, indent = true) {}
    if (replay != null) {
        ClickRow(stringResource(R.string.f1_dev_replay_stop), stringResource(R.string.f1_dev_replay_running, replay.speed), indent = true) {
            F1LiveService.stop(context)
        }
    }
    if (replay == null && replayError != null) {
        ClickRow(stringResource(R.string.f1_dev_replay_failed), replayError, indent = true) {}
    }
    F1Replay.SPEEDS.forEach { speed ->
        ClickRow(stringResource(R.string.f1_dev_replay_start, speed), stringResource(R.string.f1_dev_replay_start_description), indent = true) {
            F1LiveService.startReplay(context, speed)
        }
    }
}

/** Drivers and teams to follow, picked from this season's standings. */
@Composable
private fun F1FollowSection(prefs: Preferences) {
    val context = LocalContext.current
    var drivers by remember { mutableStateOf<List<Pair<String, String>>?>(null) }
    var teams by remember { mutableStateOf<List<Pair<String, String>>?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val standings = F1Repository.driverStandings(context, network = true)
        drivers = standings.map { it.code to "${it.givenName} ${it.familyName} (${it.code})" }
        teams = F1Repository.teamStandings(context, network = true).map { it.name to it.name }
            .ifEmpty { standings.mapNotNull { it.team }.distinct().map { it to it } }
        failed = standings.isEmpty()
    }
    Heading(stringResource(R.string.f1_follow_heading))
    val followedDrivers = prefs[GlancePrefs.f1FollowDrivers]
    val followedTeams = prefs[GlancePrefs.f1FollowTeams]
    val none = stringResource(R.string.f1_follow_none)
    val status = when {
        failed -> stringResource(R.string.f1_follow_unavailable)
        drivers == null -> stringResource(R.string.f1_follow_loading)
        else -> null
    }
    // Keep followed names the standings don't list (a driver who left) selectable, so they can be removed.
    val driverOptions = (drivers.orEmpty() + followedDrivers.filter { code -> drivers.orEmpty().none { it.first == code } }.map { it to it })
    val teamOptions = (teams.orEmpty() + followedTeams.filter { name -> teams.orEmpty().none { F1Follow.teamKey(it.first) == F1Follow.teamKey(name) } }.map { it to it })
    MultiChoiceRow(stringResource(R.string.f1_follow_drivers), driverOptions, followedDrivers, none = status ?: none, summary = followedDrivers.sorted().joinToString().ifEmpty { status ?: none }) {
        setPref(context, GlancePrefs.f1FollowDrivers, it)
    }
    MultiChoiceRow(stringResource(R.string.f1_follow_teams), teamOptions, followedTeams, none = status ?: none) {
        setPref(context, GlancePrefs.f1FollowTeams, it)
    }
}

/** A row showing the chosen option, opening a single-choice dialog. */
@Composable
private fun ChoiceRow(title: String, options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ClickRow(title, options.firstOrNull { it.first == selected }?.second ?: options.firstOrNull()?.second) { open = true }
    if (open) {
        ChoiceDialog(title, options, selected, { open = false }) {
            onSelect(it)
            open = false
        }
    }
}

/** A row listing the chosen options, opening a dialog of checkboxes. */
@Composable
private fun MultiChoiceRow(
    title: String,
    options: List<Pair<String, String>>,
    selected: Set<String>,
    none: String,
    summary: String? = null,
    onSave: (Set<String>) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val labels = options.filter { it.first in selected }.map { it.second }
    ClickRow(title, summary ?: labels.joinToString().ifEmpty { none }) { if (options.isNotEmpty()) open = true }
    if (open) {
        var picked by remember { mutableStateOf(selected) }
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(title) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    options.forEach { (value, label) ->
                        val checked = value in picked
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { picked = if (checked) picked - value else picked + value }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = checked, onCheckedChange = null)
                            Text(label, modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onSave(picked)
                    open = false
                }) { Text(stringResource(android.R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(android.R.string.cancel)) } },
        )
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
