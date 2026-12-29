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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.dawnofwar911.enhancedglance.launcher.GlanceHostTrust
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceApi
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceCardStore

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
 * Trusted apps (gap #9): the packages whose GLANCE_POST broadcasts are accepted without the key
 * (Android 14+, sender identity shared), with Revoke and Add; and the launchers the user allowed to
 * share their Glance key (set_host_key), with Revoke.
 */
@Composable
internal fun TrustedAppsScreen() {
    val context = LocalContext.current
    val store = remember { GlanceCardStore.get(context) }
    val trust = remember { GlanceHostTrust.get(context) }
    val trusted by store.trustedPackages.collectAsState()
    var reload by remember { mutableIntStateOf(0) }
    val approved = remember(reload) { trust.approvedApps() }
    var adding by remember { mutableStateOf("") }
    val packages = store.trustedSet(trusted).sorted()

    Column(
        Modifier
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 16.dp),
    ) {
        Text(
            stringResource(R.string.glance_api_trusted_screen),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(horizontal = 24.dp),
        )
        Heading(stringResource(R.string.glance_api_trusted))
        Text(
            stringResource(R.string.glance_api_trusted_screen_description),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        if (packages.isEmpty()) {
            Text(stringResource(R.string.glance_api_trusted_none), modifier = Modifier.padding(16.dp))
        }
        packages.forEach { pkg ->
            ListItem(
                headlineContent = { Text(labelOf(context, pkg)) },
                supportingContent = { Text(pkg) },
                trailingContent = {
                    TextButton(onClick = { store.setTrustedPackages((packages - pkg).joinToString(", ")) }) {
                        Text(stringResource(R.string.glance_api_revoke))
                    }
                },
            )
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

        Heading(stringResource(R.string.glance_api_host_approved))
        if (approved.isEmpty()) {
            Text(stringResource(R.string.glance_api_trusted_none), modifier = Modifier.padding(16.dp))
        }
        approved.forEach { app ->
            ListItem(
                headlineContent = { Text(app.label) },
                supportingContent = { Text(app.packageName) },
                trailingContent = {
                    TextButton(onClick = {
                        trust.revoke(app.identity)
                        reload++
                    }) { Text(stringResource(R.string.glance_api_revoke)) }
                },
            )
        }
    }
}

private fun labelOf(context: Context, pkg: String): String = runCatching {
    val pm = context.packageManager
    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
}.getOrDefault(pkg).ifBlank { pkg }
