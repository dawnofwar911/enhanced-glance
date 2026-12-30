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

    /** Writes the backup to [uri]; true when it was written. */
    suspend fun export(context: Context, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val values = GlancePrefs.get(context).snapshot().asMap().mapKeys { it.key.name }
            val json = GlanceBackup.encode(values, System.currentTimeMillis(), "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            val out = context.contentResolver.openOutputStream(uri, "wt") ?: error("no output stream")
            out.use { it.write(json.toByteArray(Charsets.UTF_8)) }
            true
        }.onFailure { Log.w(TAG, "export failed: ${it.javaClass.simpleName}") }.getOrDefault(false)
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

    /** Replaces the settings with the backup's (secrets and the app's own bookkeeping untouched). */
    suspend fun restore(context: Context, parsed: GlanceBackup.Parsed) {
        GlancePrefs.get(context).replaceSettings(parsed.values) { GlanceBackup.isBackedUp(it) }
        GlanceWidgetProvider.requestRefresh(context)
    }
}
