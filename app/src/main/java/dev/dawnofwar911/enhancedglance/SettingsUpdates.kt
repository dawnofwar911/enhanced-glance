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

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import dev.dawnofwar911.enhancedglance.update.AppUpdater
import dev.dawnofwar911.enhancedglance.update.UpdateChanges
import dev.dawnofwar911.enhancedglance.update.UpdatePrefs
import dev.dawnofwar911.enhancedglance.update.UpdateState
import dev.dawnofwar911.enhancedglance.update.UpdateVersion

/** About & troubleshooting › Updates, as its own page (the update notification opens it). */
@Composable
internal fun UpdatesPage() {
    SettingsPage(label = stringResource(R.string.update_heading)) {
        UpdatesGroup()
    }
}

/**
 * About's Updates row: the update state, then whether it checks daily ("Installed: 1.0.0 · checks
 * daily", "Version 1.0.1 is available · checks daily"). The same as Enhanced Feed's.
 */
@Composable
internal fun updatesSummary(): String {
    val context = LocalContext.current
    val updater = remember { AppUpdater.get(context) }
    val state by updater.state.collectAsState()
    val tick = LocalResumeTick.current
    val auto = remember(tick) { UpdatePrefs.autoCheck(context) }
    return updateStateText(state, updater.installed.display) + " · " +
        stringResource(if (auto) R.string.settings_updates_daily else R.string.settings_updates_no_daily_check)
}

/**
 * Settings › About › Updates (Origami's in-app updater), laid out like Enhanced Feed's: Update channel,
 * Check for updates with the installed build, Download and install (first the Updates sheet: the
 * commits since the installed build, fetched first while the row says "Checking what's new…", then
 * Download update) with progress (then Android's install
 * prompt), What's new (this build's release notes) and the channel's latest release on GitHub; then what happens automatically: What's new after an update, the daily check, and the
 * notification permission the daily check needs to tell you.
 */
@Composable
internal fun UpdatesGroup() {
    val context = LocalContext.current
    val updater = remember { AppUpdater.get(context) }
    val state by updater.state.collectAsState()
    val tick = LocalResumeTick.current
    LaunchedEffect(tick) { updater.onResumed() }
    var auto by remember { mutableStateOf(UpdatePrefs.autoCheck(context)) }
    var channel by remember { mutableStateOf(UpdatePrefs.channel(context)) }
    var notificationsAllowed by remember(tick) {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
        )
    }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notificationsAllowed = it }
    val installed = updater.installed
    var notesOpen by remember { mutableStateOf(false) }
    var whatsNewAfterUpdate by remember { mutableStateOf(FirstRunPrefs.whatsNewEnabled(context)) }
    if (notesOpen) WhatsNewSheet(onDismiss = { notesOpen = false })
    // The Updates sheet (Origami's): the commits since the installed build, then Download update.
    // It opens with the list already fetched (the row says "Checking what's new…" meanwhile, at most
    // UpdateChanges.SHEET_WAIT_MS), so it rises once to its final height.
    val scope = rememberCoroutineScope()
    var changes by remember { mutableStateOf<Pair<UpdateState.Available, UpdateChanges.Result>?>(null) }
    var loadingChanges by remember { mutableStateOf(false) }
    val availableNow = state as? UpdateState.Available
    LaunchedEffect(availableNow) { if (availableNow == null) changes = null }
    changes?.let { (forBuild, result) ->
        if (forBuild == availableNow) {
            UpdatesSheet(available = forBuild, result = result, onDismiss = { changes = null }, onDownload = { updater.downloadAndInstall() })
        }
    }

    PreferenceGroup(
        description = stringResource(R.string.update_unknown_apps_note, stringResource(R.string.app_name)),
    ) {
        // Stable (v* releases) or Nightly (the rolling glance-nightly); switching checks again.
        SegmentedPreference(
            label = stringResource(R.string.update_source),
            options = listOf(
                UpdateVersion.Channel.STABLE.key to stringResource(R.string.update_source_stable),
                UpdateVersion.Channel.NIGHTLY.key to stringResource(R.string.update_source_nightly),
            ),
            selected = channel.key,
            description = stringResource(R.string.update_source_description),
        ) {
            val picked = UpdateVersion.Channel.fromKey(it)
            channel = picked
            updater.setChannel(picked)
        }
        ClickablePreference(
            label = stringResource(R.string.update_check),
            icon = Icons.Rounded.SystemUpdate,
            subtitle = updateStateText(state, installed.display),
            enabled = state !is UpdateState.Checking && state !is UpdateState.Downloading,
        ) { updater.check() }
        when (val s = state) {
            is UpdateState.Available -> ClickablePreference(
                label = stringResource(R.string.update_download_install),
                icon = Icons.Rounded.Download,
                subtitle = if (loadingChanges) {
                    stringResource(R.string.update_changes_loading)
                } else {
                    stringResource(
                        R.string.update_download_install_description,
                        listOf(s.latest.display, UpdateVersion.sizeLabel(s.size)).filter { it.isNotEmpty() }.joinToString(" · "),
                    )
                },
                enabled = !loadingChanges,
                endWidget = if (loadingChanges) {
                    { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp) }
                } else {
                    null
                },
            ) {
                loadingChanges = true
                scope.launch {
                    try {
                        changes = s to updater.changesForSheet(s)
                    } finally {
                        loadingChanges = false
                    }
                }
            }
            is UpdateState.Downloading -> ClickablePreference(
                label = stringResource(R.string.update_download_install),
                icon = Icons.Rounded.Download,
                subtitle = stringResource(R.string.update_downloading, (s.progress * 100).toInt()),
                enabled = false,
                endWidget = { CircularProgressIndicator(progress = { s.progress }, modifier = Modifier.size(24.dp)) },
                onClick = null,
            )
            is UpdateState.ReadyToInstall -> ClickablePreference(
                label = if (s.latest.version.isNotEmpty()) {
                    stringResource(R.string.update_ready_version, s.latest.version)
                } else {
                    stringResource(R.string.update_ready, s.latest.build)
                },
                icon = Icons.Rounded.InstallMobile,
                subtitle = stringResource(R.string.update_ready_description),
            ) { updater.downloadAndInstall() }
            else -> Unit
        }
        // What's new: this build's release notes, also shown once after an update.
        ClickablePreference(
            label = stringResource(R.string.whats_new_row),
            icon = Icons.Rounded.NewReleases,
            subtitle = stringResource(R.string.whats_new_row_description, installed.display),
        ) { notesOpen = true }
        // The update channel's newest build on GitHub: the latest release, or the rolling nightly.
        val stable = channel == UpdateVersion.Channel.STABLE
        ClickablePreference(
            label = stringResource(if (stable) R.string.update_latest_release else R.string.update_latest_nightly),
            icon = Icons.Rounded.Public,
            subtitle = stringResource(if (stable) R.string.update_latest_release_description else R.string.update_latest_nightly_description),
        ) { openUrl(context, UpdateVersion.releasePage(channel, SOURCE_URL, AppUpdater.TAG_NAME)) }
    }
    PreferenceGroup(heading = stringResource(R.string.settings_updates_automatic)) {
        SwitchPreference(
            label = stringResource(R.string.whats_new_switch),
            checked = whatsNewAfterUpdate,
            onCheckedChange = {
                whatsNewAfterUpdate = it
                FirstRunPrefs.setWhatsNewEnabled(context, it)
            },
            description = stringResource(R.string.whats_new_switch_description),
        )
        SwitchPreference(
            label = stringResource(R.string.update_auto),
            checked = auto,
            onCheckedChange = {
                auto = it
                UpdatePrefs.setAutoCheck(context, it)
                if (it && !notificationsAllowed) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            },
            description = stringResource(R.string.update_auto_description),
        )
        if (auto && !notificationsAllowed) {
            ClickablePreference(
                label = stringResource(R.string.update_allow_notifications),
                icon = Icons.Rounded.Notifications,
                subtitle = stringResource(R.string.update_allow_notifications_description),
            ) { askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS) }
        }
    }
}

/** The update check's state in words, with the installed build ("1.0.0", or "build 151 · abc1234"). */
@Composable
private fun updateStateText(state: UpdateState, installed: String): String = when (state) {
    UpdateState.Idle -> stringResource(R.string.update_installed, installed)
    UpdateState.Checking -> stringResource(R.string.update_checking)
    is UpdateState.UpToDate -> stringResource(R.string.update_up_to_date, installed)
    is UpdateState.AheadOfStable -> stringResource(R.string.update_ahead_of_stable, state.latest.display)
    is UpdateState.Available -> availableText(state.latest)
    is UpdateState.Downloading -> availableText(state.latest)
    is UpdateState.ReadyToInstall -> availableText(state.latest)
    is UpdateState.Failed -> stringResource(R.string.update_failed, state.reason)
}

/** "Version 1.0.0 is available" for a stable release, "Build 146 is available" for a nightly. */
@Composable
private fun availableText(latest: UpdateVersion.BuildId): String =
    if (latest.version.isNotEmpty()) {
        stringResource(R.string.update_available_version, latest.version)
    } else {
        stringResource(R.string.update_available, latest.build)
    }
