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
@file:OptIn(ExperimentalMaterial3Api::class)

package dev.dawnofwar911.enhancedglance

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.dawnofwar911.enhancedglance.update.UpdateVersion

/**
 * The first-run setup's and What's new's own state, apart from the Glance settings: whether the
 * setup was finished or skipped, and the build whose notes were last shown.
 */
internal object FirstRunPrefs {
    private const val FILE = "first_run"
    private const val KEY_SETUP_DONE = "setup_done"
    private const val KEY_LAST_SEEN_BUILD = "last_seen_build"
    private const val KEY_LAST_SEEN_VERSION = "last_seen_version"
    private const val KEY_LAST_SEEN_NOTES = "last_seen_notes"
    private const val KEY_WHATS_NEW_ENABLED = "whats_new_enabled"

    private fun prefs(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun setupDone(context: Context): Boolean = prefs(context).getBoolean(KEY_SETUP_DONE, false)

    fun setSetupDone(context: Context) = prefs(context).edit().putBoolean(KEY_SETUP_DONE, true).apply()

    fun lastSeenBuild(context: Context): Int = prefs(context).getInt(KEY_LAST_SEEN_BUILD, 0)

    /** The versionName last seen ("1.1.0-abc1234", "1.1.0"); null on an install from before it was kept. */
    fun lastSeenVersion(context: Context): String? = prefs(context).getString(KEY_LAST_SEEN_VERSION, null)

    /** The key ([FirstRun.notesKey]) of the stable release notes last shown; null when none were. */
    fun lastSeenNotes(context: Context): String? = prefs(context).getString(KEY_LAST_SEEN_NOTES, null)

    /**
     * Marks this build seen, so neither sheet opens for it again: its versionCode and versionName, and
     * on a stable release the key of its notes (kept across nightlies, so a stable release with the
     * same notes doesn't show them twice).
     */
    fun markSeen(context: Context, build: Int, version: String, stableNotesKey: String?) = prefs(context).edit().apply {
        putInt(KEY_LAST_SEEN_BUILD, build)
        putString(KEY_LAST_SEEN_VERSION, version)
        if (!stableNotesKey.isNullOrEmpty()) putString(KEY_LAST_SEEN_NOTES, stableNotesKey)
    }.apply()

    /** About › Updates › Show what's new after updates (on by default). */
    fun whatsNewEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_WHATS_NEW_ENABLED, true)

    fun setWhatsNewEnabled(context: Context, enabled: Boolean) = prefs(context).edit().putBoolean(KEY_WHATS_NEW_ENABLED, enabled).apply()
}

/**
 * This build's release notes, bundled by CI (build.yml writes the merged pull requests since the
 * previous nightly to assets/release_notes.txt before the build); empty for a local build.
 */
internal object ReleaseNotes {
    const val ASSET = "release_notes.txt"
    const val RELEASE_URL = "https://github.com/dawnofwar911/enhanced-glance/releases/tag/glance-nightly"

    /** A stable release's own page (its tag), else the rolling nightly. */
    fun pageFor(build: UpdateVersion.BuildId): String =
        if (build.isStable) "$SOURCE_URL/releases/tag/v${build.version}" else RELEASE_URL

    @Volatile private var cached: List<String>? = null

    fun read(context: Context): List<String> = cached ?: runCatching {
        context.assets.open(ASSET).bufferedReader().use { FirstRun.parseNotes(it.readText()) }
    }.getOrDefault(emptyList()).also { cached = it }
}

/** The installed build: a stable release ("1.0.0"), a nightly ("build 151 · abc1234") or a local build. */
internal fun installedBuild(): UpdateVersion.BuildId = UpdateVersion.installed(BuildConfig.VERSION_CODE, BuildConfig.VERSION_NAME)

/**
 * What's new: a bottom sheet with this build's release notes, shown once after an update and
 * from Settings › About › Updates.
 */
@Composable
internal fun WhatsNewSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val notes = ReleaseNotes.read(context)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 16.dp)) {
            Text(
                stringResource(R.string.whats_new_title),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                stringResource(R.string.update_installed, installedBuild().display),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 16.dp),
            )
            Column(
                Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (notes.isEmpty()) {
                    Text(stringResource(R.string.whats_new_none), style = MaterialTheme.typography.bodyLarge)
                }
                notes.forEach { note ->
                    Row {
                        Text("•", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary)
                        Text(markdown(note), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 12.dp))
                    }
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 24.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = { openUrl(context, ReleaseNotes.pageFor(installedBuild())) }) { Text(stringResource(R.string.whats_new_all)) }
                Button(onClick = onDismiss) { Text(stringResource(R.string.setup_done)) }
            }
        }
    }
}
