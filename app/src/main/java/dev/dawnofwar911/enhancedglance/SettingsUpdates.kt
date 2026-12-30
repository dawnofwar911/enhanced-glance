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

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.dawnofwar911.enhancedglance.update.AppUpdater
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

/** The Updates row's summary on About: the installed build, and whether it checks daily. */
@Composable
internal fun updatesSummary(): String {
    val context = LocalContext.current
    val updater = remember { AppUpdater.get(context) }
    val state by updater.state.collectAsState()
    val now = when (val s = state) {
        is UpdateState.Available -> availableText(s.latest)
        is UpdateState.Downloading -> availableText(s.latest)
        is UpdateState.ReadyToInstall -> availableText(s.latest)
        else -> stringResource(R.string.update_installed, updater.installed.label)
    }
    val tick = LocalResumeTick.current
    val auto = remember(tick) { UpdatePrefs.autoCheck(context) }
    return if (auto) "$now · " + stringResource(R.string.settings_updates_daily) else now
}

/**
 * Settings › About › Updates (Origami's in-app updater): the installed build, Check for updates,
 * Download and install with progress (then Android's install prompt), What's new (this build's
 * release notes) and the daily check.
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
    val installed = updater.installed

    PreferenceGroup(
        description = stringResource(R.string.update_unknown_apps_note, stringResource(R.string.app_name)),
    ) {
        // Stable (v* releases) or Nightly (the rolling glance-nightly); switching checks again.
        ListPreference(
            label = stringResource(R.string.update_source),
            options = listOf(
                UpdateVersion.Channel.STABLE.key to stringResource(R.string.update_source_stable),
                UpdateVersion.Channel.NIGHTLY.key to stringResource(R.string.update_source_nightly),
            ),
            selected = channel.key,
            icon = Icons.Rounded.Tune,
            description = stringResource(R.string.update_source_description),
        ) {
            val picked = UpdateVersion.Channel.fromKey(it)
            channel = picked
            updater.setChannel(picked)
        }
        ClickablePreference(
            label = stringResource(R.string.update_check),
            icon = Icons.Rounded.SystemUpdate,
            subtitle = when (val s = state) {
                UpdateState.Idle -> stringResource(R.string.update_installed, installed.label)
                UpdateState.Checking -> stringResource(R.string.update_checking)
                is UpdateState.UpToDate -> stringResource(R.string.update_up_to_date, installed.label)
                is UpdateState.AheadOfStable -> stringResource(R.string.update_ahead_of_stable, s.latest.label)
                is UpdateState.Available -> availableText(s.latest)
                is UpdateState.Downloading -> availableText(s.latest)
                is UpdateState.ReadyToInstall -> availableText(s.latest)
                is UpdateState.Failed -> stringResource(R.string.update_failed, s.reason)
            },
            enabled = state !is UpdateState.Checking && state !is UpdateState.Downloading,
        ) { updater.check() }
        when (val s = state) {
            is UpdateState.Available -> ClickablePreference(
                label = stringResource(R.string.update_download_install),
                icon = Icons.Rounded.Download,
                subtitle = stringResource(
                    R.string.update_download_install_description,
                    listOf(s.latest.label, UpdateVersion.sizeLabel(s.size)).filter { it.isNotEmpty() }.joinToString(" · "),
                ),
            ) { updater.downloadAndInstall() }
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
        var notesOpen by remember { mutableStateOf(false) }
        ClickablePreference(
            label = stringResource(R.string.whats_new_row),
            icon = Icons.Rounded.NewReleases,
            subtitle = stringResource(R.string.whats_new_row_description, installed.label),
        ) { notesOpen = true }
        if (notesOpen) WhatsNewSheet(onDismiss = { notesOpen = false })
        SwitchPreference(
            label = stringResource(R.string.update_auto),
            checked = auto,
            onCheckedChange = {
                auto = it
                UpdatePrefs.setAutoCheck(context, it)
            },
            icon = Icons.Rounded.Schedule,
            description = stringResource(R.string.update_auto_description),
        )
    }
}

/** "Version 1.0.0 is available" for a stable release, "Build 146 is available" for a nightly. */
@Composable
private fun availableText(latest: UpdateVersion.BuildId): String =
    if (latest.version.isNotEmpty()) {
        stringResource(R.string.update_available_version, latest.version)
    } else {
        stringResource(R.string.update_available, latest.build)
    }
