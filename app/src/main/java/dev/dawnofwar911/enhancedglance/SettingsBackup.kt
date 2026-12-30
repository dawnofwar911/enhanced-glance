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

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.dawnofwar911.enhancedglance.backup.BackupIO
import dev.dawnofwar911.enhancedglance.backup.GlanceBackup
import java.text.DateFormat
import java.time.LocalDate
import java.util.Date
import kotlinx.coroutines.launch

/*
 * About & troubleshooting › Backup & restore: export every setting to a JSON file (Storage Access
 * Framework, any folder or cloud drive the phone offers) and import one with a preview and a
 * confirmation. API keys, tokens and accounts are never in the file.
 */

@Composable
internal fun BackupPage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<GlanceBackup.Parsed?>(null) }
    var error by remember { mutableStateOf<GlanceBackup.Reason?>(null) }

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(GlanceBackup.MIME)) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = BackupIO.export(context, uri)
                Toast.makeText(context, if (ok) R.string.backup_exported else R.string.backup_export_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                BackupIO.read(context, uri)
                    .onSuccess { pending = it }
                    .onFailure { e -> error = (e as? GlanceBackup.BackupException)?.reason ?: GlanceBackup.Reason.UNREADABLE }
            }
        }
    }

    SettingsPage(label = stringResource(R.string.backup_title)) {
        PreferenceGroup(description = stringResource(R.string.backup_note)) {
            ClickablePreference(
                label = stringResource(R.string.backup_export),
                icon = Icons.Rounded.FileUpload,
                subtitle = stringResource(R.string.backup_export_description),
            ) { runCatching { exporter.launch(GlanceBackup.fileName(LocalDate.now().toString())) } }
            ClickablePreference(
                label = stringResource(R.string.backup_import),
                icon = Icons.Rounded.FileDownload,
                subtitle = stringResource(R.string.backup_import_description),
            ) { runCatching { importer.launch(arrayOf(GlanceBackup.MIME, "text/plain", "application/octet-stream")) } }
        }
    }

    pending?.let { parsed ->
        val preview = GlanceBackup.preview(parsed)
        val lines = mutableListOf<String>()
        if (parsed.exportedAt > 0) {
            lines += stringResource(R.string.backup_preview_from, DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(parsed.exportedAt)))
        }
        lines += pluralStringResource(R.plurals.backup_preview_settings, preview.settings, preview.settings)
        lines += pluralStringResource(R.plurals.backup_preview_cards, preview.cardsOn, preview.cardsOn)
        if (preview.footballTeams > 0) lines += pluralStringResource(R.plurals.backup_preview_teams, preview.footballTeams, preview.footballTeams)
        if (preview.f1Follows > 0) lines += pluralStringResource(R.plurals.backup_preview_f1, preview.f1Follows, preview.f1Follows)
        if (preview.countdowns > 0) lines += pluralStringResource(R.plurals.backup_preview_countdowns, preview.countdowns, preview.countdowns)
        val supplier = preview.energySupplier
        if (supplier != null) lines += stringResource(R.string.backup_preview_energy, supplier)
        if (preview.skipped > 0) lines += pluralStringResource(R.plurals.backup_preview_skipped, preview.skipped, preview.skipped)
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(stringResource(R.string.backup_preview_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    lines.forEach { Text("• $it") }
                    Text(stringResource(R.string.backup_preview_replace))
                    Text(stringResource(R.string.backup_preview_secrets))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    scope.launch {
                        BackupIO.restore(context, parsed)
                        Toast.makeText(context, R.string.backup_restored, Toast.LENGTH_LONG).show()
                    }
                }) { Text(stringResource(R.string.backup_restore)) }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
    error?.let { reason ->
        AlertDialog(
            onDismissRequest = { error = null },
            text = {
                Text(
                    stringResource(
                        when (reason) {
                            GlanceBackup.Reason.NEWER_VERSION -> R.string.backup_error_newer
                            GlanceBackup.Reason.NOT_A_BACKUP -> R.string.backup_error_not_backup
                            GlanceBackup.Reason.UNREADABLE -> R.string.backup_error_unreadable
                        },
                    ),
                )
            },
            confirmButton = { TextButton(onClick = { error = null }) { Text(stringResource(android.R.string.ok)) } },
        )
    }
}
