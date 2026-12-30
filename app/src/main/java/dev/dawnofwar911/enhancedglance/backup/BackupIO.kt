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

package dev.dawnofwar911.enhancedglance.backup

import android.content.Context
import android.net.Uri
import android.util.Log
import dev.dawnofwar911.enhancedglance.BuildConfig
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceCardStore
import dev.dawnofwar911.enhancedglance.smartspace.glance.HomeAssistantCredentials
import dev.dawnofwar911.enhancedglance.smartspace.glance.OctopusCredentials
import dev.dawnofwar911.enhancedglance.smartspace.glance.googlehome.GoogleHomeCredentials
import dev.dawnofwar911.enhancedglance.smartspace.glance.googlehome.GoogleHomeCredentials.Account
import dev.dawnofwar911.enhancedglance.widget.GlanceWidgetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Backup & restore on the phone: writes and reads the file the user picked (Storage Access Framework). */
object BackupIO {
    private const val TAG = "GlanceBackup"
    private const val MAX_BYTES = 1_000_000

    /** Every setting this version has, with its kind, for [GlanceBackup.decode]. */
    fun known(): Map<String, GlanceBackup.Kind> =
        GlancePrefs.ALL.mapNotNull { p -> GlanceBackup.Kind.of(p.default)?.let { p.key.name to it } }.toMap()

    /** The keys and sign-ins saved on this phone, read from their Keystore-backed stores. */
    fun collectSecrets(context: Context): BackupSecrets {
        val octopus = OctopusCredentials.get(context).config.value
            ?.takeIf { it.apiKey.isNotEmpty() || it.account.isNotEmpty() }
            ?.let { BackupSecrets.Energy(it.apiKey, it.account) }
        val ha = HomeAssistantCredentials.get(context).config.value
            ?.takeIf { it.baseUrl.isNotEmpty() || it.token.isNotEmpty() }
            ?.let { BackupSecrets.HomeAssistant(it.baseUrl, it.token) }
        val google = GoogleHomeCredentials.get(context).account()?.let { BackupSecrets.GoogleHome(it.masterToken, it.androidId, it.email) }
        val cards = GlanceCardStore.get(context).key.value.takeIf { it.isNotEmpty() }
        return BackupSecrets(octopus, ha, google, cards)
    }

    /**
     * Writes the backup to [uri]; true when it was written. With a [password] the keys and sign-ins
     * go in too, encrypted with it ([SecretBox]); the array is wiped before this returns.
     */
    suspend fun export(context: Context, uri: Uri, password: CharArray? = null): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val values = GlancePrefs.get(context).snapshot().asMap().mapKeys { it.key.name }
            val box = password?.let { BackupSecrets.seal(collectSecrets(context), it) }
            val json = GlanceBackup.encode(values, System.currentTimeMillis(), "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", box)
            val out = context.contentResolver.openOutputStream(uri, "wt") ?: error("no output stream")
            out.use { it.write(json.toByteArray(Charsets.UTF_8)) }
            true
        }.onFailure { Log.w(TAG, "export failed: ${it.javaClass.simpleName}") }.getOrDefault(false)
            .also { password?.fill('\u0000') }
    }

    /** Opens the backup's encrypted section; the [password] array is wiped before this returns. */
    suspend fun unlock(parsed: GlanceBackup.Parsed, password: CharArray): Result<BackupSecrets> = withContext(Dispatchers.Default) {
        try {
            val box = parsed.secrets ?: return@withContext Result.failure(SecretBox.SecretBoxException(SecretBox.Failure.CORRUPT))
            runCatching { BackupSecrets.open(box, password) }
        } finally {
            password.fill('\u0000')
        }
    }

    /** Reads and checks the backup at [uri]. */
    suspend fun read(context: Context, uri: Uri): Result<GlanceBackup.Parsed> = withContext(Dispatchers.IO) {
        runCatching {
            val input = context.contentResolver.openInputStream(uri) ?: throw GlanceBackup.BackupException(GlanceBackup.Reason.UNREADABLE)
            val bytes = input.use { s ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8192)
                while (out.size() <= MAX_BYTES) {
                    val n = s.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
            if (bytes.size > MAX_BYTES) throw GlanceBackup.BackupException(GlanceBackup.Reason.NOT_A_BACKUP)
            GlanceBackup.decode(String(bytes, Charsets.UTF_8), known())
        }
    }

    /**
     * Replaces the settings with the backup's (the app's own bookkeeping untouched). Keys and
     * sign-ins change only when [secrets] is given (unlocked with the backup's password), and then
     * only the parts the backup has: each goes back into its own Keystore-backed store.
     */
    suspend fun restore(context: Context, parsed: GlanceBackup.Parsed, secrets: BackupSecrets? = null) {
        GlancePrefs.get(context).replaceSettings(parsed.values) { GlanceBackup.isBackedUp(it) }
        if (secrets != null) withContext(Dispatchers.IO) { restoreSecrets(context, secrets) }
        GlanceWidgetProvider.requestRefresh(context)
    }

    private fun restoreSecrets(context: Context, secrets: BackupSecrets) {
        secrets.octopus?.let { runCatching { OctopusCredentials.get(context).save(it.apiKey, it.account) } }
        secrets.homeAssistant?.let { runCatching { HomeAssistantCredentials.get(context).save(it.baseUrl, it.token) } }
        secrets.googleHome?.let { runCatching { GoogleHomeCredentials.get(context).save(Account(it.masterToken, it.androidId, it.email)) } }
        secrets.cardsApiKey?.let { runCatching { GlanceCardStore.get(context).restoreKey(it) } }
    }
}
