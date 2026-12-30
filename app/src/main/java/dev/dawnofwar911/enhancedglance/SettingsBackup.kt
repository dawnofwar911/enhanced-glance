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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.dawnofwar911.enhancedglance.backup.BackupIO
import dev.dawnofwar911.enhancedglance.backup.BackupSecrets
import dev.dawnofwar911.enhancedglance.backup.GlanceBackup
import dev.dawnofwar911.enhancedglance.backup.SecretBox
import java.text.DateFormat
import java.time.LocalDate
import java.util.Date
import kotlinx.coroutines.launch

/*
 * About & troubleshooting › Backup & restore: export every setting to a JSON file (Storage Access
 * Framework, any folder or cloud drive the phone offers) and import one with a preview and a
 * confirmation. Keys and sign-ins go in only when the user turns that on for an export and picks
 * a password; they are then encrypted with it (SecretBox: PBKDF2-HMAC-SHA256 + AES-256-GCM) and
 * never written in plain text.
 */

@Composable
internal fun BackupPage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<GlanceBackup.Parsed?>(null) }
    var error by remember { mutableStateOf<GlanceBackup.Reason?>(null) }
    // Not a saved setting: off every time the page opens.
    var includeSecrets by remember { mutableStateOf(false) }
    var askPassword by remember { mutableStateOf(false) }
    val exportPassword = remember { arrayOfNulls<CharArray>(1) }

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(GlanceBackup.MIME)) { uri ->
        val password = exportPassword[0]
        exportPassword[0] = null
        if (uri == null) {
            password?.fill('\u0000')
        } else {
            scope.launch {
                val withSecrets = password != null
                val ok = BackupIO.export(context, uri, password)
                val message = when {
                    !ok -> R.string.backup_export_failed
                    withSecrets -> R.string.backup_exported_with_secrets
                    else -> R.string.backup_exported
                }
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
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
    val launchExport = { runCatching { exporter.launch(GlanceBackup.fileName(LocalDate.now().toString())) } }

    SettingsPage(label = stringResource(R.string.backup_title)) {
        PreferenceGroup(description = stringResource(R.string.backup_note)) {
            SwitchPreference(
                label = stringResource(R.string.backup_include_secrets),
                checked = includeSecrets,
                onCheckedChange = { includeSecrets = it },
                icon = Icons.Rounded.Key,
                description = stringResource(R.string.backup_include_secrets_description),
            )
            ClickablePreference(
                label = stringResource(R.string.backup_export),
                icon = Icons.Rounded.FileUpload,
                subtitle = stringResource(R.string.backup_export_description),
            ) {
                if (includeSecrets) askPassword = true else launchExport()
            }
            ClickablePreference(
                label = stringResource(R.string.backup_import),
                icon = Icons.Rounded.FileDownload,
                subtitle = stringResource(R.string.backup_import_description),
            ) { runCatching { importer.launch(arrayOf(GlanceBackup.MIME, "text/plain", "application/octet-stream")) } }
        }
    }

    if (askPassword) {
        NewPasswordDialog(
            onDismiss = { askPassword = false },
            onConfirm = { password ->
                askPassword = false
                exportPassword[0]?.fill('\u0000')
                exportPassword[0] = password
                launchExport()
            },
        )
    }

    pending?.let { parsed -> RestoreDialog(parsed, onDone = { pending = null }) }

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

private val passwordKeyboard = KeyboardOptions(keyboardType = KeyboardType.Password)

/** Asks for the backup password twice; hands back a fresh array the caller wipes. */
@Composable
private fun NewPasswordDialog(onDismiss: () -> Unit, onConfirm: (CharArray) -> Unit) {
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    val tooShort = first.length < SecretBox.MIN_PASSWORD
    val mismatch = second.isNotEmpty() && first != second
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.backup_password_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.backup_password_note))
                OutlinedTextField(
                    value = first,
                    onValueChange = { first = it },
                    label = { Text(stringResource(R.string.backup_password)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = passwordKeyboard,
                    supportingText = if (first.isNotEmpty() && tooShort) {
                        { Text(stringResource(R.string.backup_password_too_short, SecretBox.MIN_PASSWORD)) }
                    } else {
                        null
                    },
                )
                OutlinedTextField(
                    value = second,
                    onValueChange = { second = it },
                    label = { Text(stringResource(R.string.backup_password_again)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = passwordKeyboard,
                    isError = mismatch,
                    supportingText = if (mismatch) {
                        { Text(stringResource(R.string.backup_password_mismatch)) }
                    } else {
                        null
                    },
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = !tooShort && first == second,
                onClick = {
                    val password = first.toCharArray()
                    first = ""
                    second = ""
                    onConfirm(password)
                },
            ) { Text(stringResource(R.string.backup_export)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

@Composable
private fun RestoreDialog(parsed: GlanceBackup.Parsed, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val hasSecrets = parsed.secrets != null
    var password by remember { mutableStateOf("") }
    var unlockError by remember { mutableStateOf<SecretBox.Failure?>(null) }
    var busy by remember { mutableStateOf(false) }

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

    fun restore(secrets: BackupSecrets?) {
        // Every restore button (with or without secrets) is disabled from the first tap, so a double
        // tap can't run two restores
        busy = true
        scope.launch {
            BackupIO.restore(context, parsed, secrets)
            Toast.makeText(context, if (secrets != null) R.string.backup_restored_with_secrets else R.string.backup_restored, Toast.LENGTH_LONG).show()
            onDone()
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDone() },
        title = { Text(stringResource(R.string.backup_preview_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                lines.forEach { Text("• $it") }
                Text(stringResource(R.string.backup_preview_replace))
                if (hasSecrets) {
                    val failure = unlockError
                    Text(stringResource(R.string.backup_preview_secrets_encrypted))
                    OutlinedTextField(
                        value = password,
                        onValueChange = {
                            password = it
                            unlockError = null
                        },
                        label = { Text(stringResource(R.string.backup_password)) },
                        singleLine = true,
                        enabled = !busy,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = passwordKeyboard,
                        isError = unlockError != null,
                        supportingText = if (failure != null) {
                            {
                                Text(
                                    stringResource(
                                        if (failure == SecretBox.Failure.WRONG_PASSWORD) R.string.backup_password_wrong else R.string.backup_secrets_damaged,
                                    ),
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        } else {
                            null
                        },
                    )
                } else {
                    Text(stringResource(R.string.backup_preview_secrets))
                }
            }
        },
        confirmButton = {
            Row {
                if (hasSecrets) {
                    TextButton(enabled = !busy, onClick = { restore(null) }) { Text(stringResource(R.string.backup_restore_without_secrets)) }
                }
                TextButton(
                    enabled = !busy && (!hasSecrets || password.isNotEmpty()),
                    onClick = {
                        if (!hasSecrets) {
                            restore(null)
                        } else {
                            busy = true
                            val typed = password.toCharArray()
                            scope.launch {
                                BackupIO.unlock(parsed, typed)
                                    .onSuccess {
                                        password = ""
                                        restore(it)
                                    }
                                    .onFailure { e ->
                                        busy = false
                                        unlockError = (e as? SecretBox.SecretBoxException)?.failure ?: SecretBox.Failure.CORRUPT
                                    }
                            }
                        }
                    },
                ) { Text(stringResource(R.string.backup_restore)) }
            }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDone) { Text(stringResource(android.R.string.cancel)) } },
    )
}
