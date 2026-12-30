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

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.ClearAll
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceApi
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceCardStore
import dev.dawnofwar911.enhancedglance.widget.GlanceWidgetProvider

/** The GLANCE_POST guide (docs/GLANCE_API.md, retargeted from Origami's to this app). */
internal const val GLANCE_API_GUIDE_URL = "https://github.com/dawnofwar911/enhanced-glance/blob/main/docs/GLANCE_API.md"

/** Opens the setup guide in the browser. */
internal fun openGlanceApiGuide(context: Context) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(GLANCE_API_GUIDE_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** Copies an example, as Origami's GlanceApiPreferences does (Android 13+ confirms by itself). */
internal fun copyGlanceApiExample(context: Context, label: String, text: String) {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(label, text))
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        Toast.makeText(context, context.getString(R.string.glance_api_example_copied), Toast.LENGTH_SHORT).show()
    }
}

/**
 * Ready-to-paste examples, Origami's GlanceApiPreferences ones aimed at this app: its package and
 * its own action name (Origami's action name works too when sent to this package).
 */
internal object GlanceApiExamples {
    /** A Home Assistant action (Developer tools → Actions, or an automation). */
    fun homeAssistant(packageName: String, key: String) = """
action: notify.mobile_app_YOUR_PHONE
data:
  message: command_broadcast_intent
  data:
    intent_package_name: $packageName
    intent_action: ${GlanceApi.ACTION_POST_APP}
    intent_extras: >-
      id:test,title:Hello from Home Assistant,priority:high,expires_in_s:300,key:$key
""".trimStart()

    /** A Tasker Run Shell command (Code → Run Shell). */
    fun tasker(packageName: String, key: String) =
        "am broadcast -p $packageName -a ${GlanceApi.ACTION_POST_APP} " +
            "--es id test --es title \"Hello from Tasker\" --es priority high --es expires_in_s 300 --es key $key"
}

/**
 * The cards API page (Origami's GlanceApiPreferences, aimed at this app with its own key): the
 * guide, whether open posting is allowed, the key (tap to copy), ready-to-paste examples, a new
 * key, trusted apps, a test card and clearing posted cards.
 */
@Composable
internal fun ApiPage(onTrustedApps: () -> Unit) {
    val context = LocalContext.current
    val store = remember { GlanceCardStore.get(context) }
    val allow by store.allowOpen.collectAsState()
    val key by store.key.collectAsState()
    val cards by store.cards.collectAsState()
    val trusted by store.trustedPackages.collectAsState()
    var confirmNewKey by remember { mutableStateOf(false) }
    val copied = stringResource(R.string.glance_api_key_copied)
    // Tap a key to copy it; Android 13+ shows its own clipboard confirmation.
    val copy = { label: String, value: String ->
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(label, value))
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) Toast.makeText(context, copied, Toast.LENGTH_SHORT).show()
    }
    val prefs = prefsState() ?: return
    SettingsPage(label = stringResource(R.string.settings_cards_api)) {
        // The same setting as Cards › From other apps › Cards from other apps.
        PrefMainSwitch(GlancePrefs.appCards, prefs, stringResource(R.string.settings_api_switch)) {}
        PreferenceGroup {
            ClickablePreference(
                label = stringResource(R.string.glance_api_guide),
                icon = Icons.AutoMirrored.Rounded.MenuBook,
                subtitle = stringResource(R.string.glance_api_guide_description),
            ) { openGlanceApiGuide(context) }
        }
        PreferenceGroup(heading = stringResource(R.string.glance_api_heading)) {
            SwitchPreference(
                label = stringResource(R.string.glance_api_allow),
                checked = allow,
                onCheckedChange = { store.setAllowOpen(it) },
                icon = Icons.Rounded.LockOpen,
                description = stringResource(R.string.glance_api_allow_description),
            )
            val keyTitle = stringResource(R.string.glance_api_key)
            ClickablePreference(
                label = keyTitle,
                icon = Icons.Rounded.Key,
                subtitle = stringResource(R.string.glance_api_key_description, key),
            ) { copy(keyTitle, key) }
            ClickablePreference(
                label = stringResource(R.string.glance_api_new_key),
                icon = Icons.Rounded.Refresh,
                subtitle = stringResource(R.string.glance_api_new_key_description),
            ) { confirmNewKey = true }
            val trustedCount = store.trustedSet(trusted).size
            ClickablePreference(
                label = stringResource(R.string.glance_api_trusted_screen),
                icon = Icons.Rounded.VerifiedUser,
                subtitle = context.resources.getQuantityString(R.plurals.glance_api_trusted_count, trustedCount, trustedCount),
                onClick = onTrustedApps,
            )
        }
        PreferenceGroup(heading = stringResource(R.string.settings_group_examples), description = stringResource(R.string.settings_api_actions)) {
            // Origami's copy-example rows, aimed at this app with this app's own key.
            val haLabel = stringResource(R.string.glance_api_copy_ha)
            ClickablePreference(
                label = haLabel,
                icon = Icons.Rounded.ContentCopy,
                subtitle = stringResource(R.string.glance_api_copy_ha_description),
            ) { copyGlanceApiExample(context, haLabel, GlanceApiExamples.homeAssistant(context.packageName, key)) }
            val taskerLabel = stringResource(R.string.glance_api_copy_tasker)
            ClickablePreference(
                label = taskerLabel,
                icon = Icons.Rounded.ContentCopy,
                subtitle = stringResource(R.string.glance_api_copy_tasker_description),
            ) { copyGlanceApiExample(context, taskerLabel, GlanceApiExamples.tasker(context.packageName, key)) }
            ClickablePreference(
                label = stringResource(R.string.glance_api_test),
                icon = Icons.AutoMirrored.Rounded.Send,
                subtitle = stringResource(R.string.glance_api_test_description),
            ) {
                val now = System.currentTimeMillis()
                store.post(
                    GlanceApi.Card(
                        id = "test",
                        title = context.getString(R.string.glance_api_test_title),
                        subtitle = context.getString(R.string.glance_api_test_subtitle),
                        icon = "info",
                        score = GlanceApi.SCORE_HIGH,
                        expiresAt = now + 60_000L,
                        tapUri = null,
                        postedAt = now,
                    ),
                )
                GlanceWidgetProvider.requestUpdate(context)
            }
            ClickablePreference(
                label = stringResource(R.string.glance_api_clear),
                icon = Icons.Rounded.ClearAll,
                subtitle = context.resources.getQuantityString(R.plurals.glance_api_clear_description, cards.size, cards.size),
            ) {
                store.clear()
                GlanceWidgetProvider.requestUpdate(context)
            }
        }
    }
    if (confirmNewKey) {
        AlertDialog(
            onDismissRequest = { confirmNewKey = false },
            text = { Text(stringResource(R.string.glance_api_new_key_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    store.regenerateKey()
                    confirmNewKey = false
                }) { Text(stringResource(R.string.glance_api_new_key)) }
            },
            dismissButton = { TextButton(onClick = { confirmNewKey = false }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
}

/**
 * Trusted apps (gap #9): the packages whose GLANCE_POST broadcasts are accepted without the key
 * (Android 14+, sender identity shared), with Revoke and Add.
 */
@Composable
internal fun TrustedAppsScreen() {
    val context = LocalContext.current
    val store = remember { GlanceCardStore.get(context) }
    val trusted by store.trustedPackages.collectAsState()
    var adding by remember { mutableStateOf("") }
    val packages = store.trustedSet(trusted).sorted()

    SettingsPage(label = stringResource(R.string.glance_api_trusted_screen)) {
        PreferenceGroup(
            heading = stringResource(R.string.glance_api_trusted),
            description = stringResource(R.string.glance_api_trusted_screen_description),
        ) {
            if (packages.isEmpty()) {
                ClickablePreference(label = stringResource(R.string.glance_api_trusted_none), icon = Icons.Rounded.VerifiedUser, onClick = null)
            }
            packages.forEach { pkg ->
                ClickablePreference(
                    label = labelOf(context, pkg),
                    icon = Icons.Rounded.Android,
                    subtitle = pkg,
                    endWidget = {
                        TextButton(onClick = { store.setTrustedPackages((packages - pkg).joinToString(", ")) }) {
                            Text(stringResource(R.string.glance_api_revoke))
                        }
                    },
                    onClick = null,
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = adding,
                onValueChange = { adding = it.trim().take(200) },
                label = { Text(stringResource(R.string.glance_api_trusted_add_hint)) },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            val valid = store.trustedSet(adding).isNotEmpty()
            TextButton(enabled = valid, onClick = {
                store.setTrustedPackages((packages + store.trustedSet(adding)).joinToString(", "))
                adding = ""
            }) { Text(stringResource(R.string.glance_api_trusted_add)) }
        }
    }
}

private fun labelOf(context: Context, pkg: String): String = runCatching {
    val pm = context.packageManager
    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
}.getOrDefault(pkg).ifBlank { pkg }
