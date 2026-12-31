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

package dev.dawnofwar911.enhancedglance.launcher

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.util.Log
import dev.dawnofwar911.core.protocol.SigningPins
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.widget.GlanceWidgetProvider
import kotlinx.coroutines.runBlocking

/**
 * glance-settings v1, section 2: `content://<package>.glancesettings`, call() only. Origami reads
 * the typed schema of the options that decide the wide layout (getSettings) and writes one back
 * (setSetting: the same pref Appearance › Wide screens writes). Only Origami, signed by one of its
 * release pins, gets an answer ([GlanceSettingsRules.callerIsOrigami]); anything else gets null.
 * The rules are pure Kotlin in [GlanceSettingsRules]; [GlanceSettingsSync] keeps the revision and
 * sends the change broadcast.
 */
class GlanceSettingsProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val context = context ?: return null
        val uid = Binder.getCallingUid()
        val allowed = GlanceSettingsRules.callerIsOrigami(context.packageManager.getPackagesForUid(uid)) { signedByOrigami(context, it) }
        if (!allowed) {
            Log.w(TAG, "$method refused for uid $uid (not Origami)")
            return null
        }
        val token = Binder.clearCallingIdentity()
        return try {
            val request = extras?.let { GlanceWideBundles.toMap(it) }
            GlanceSettingsRules.call(method, request, true, AndroidBackend(context))?.let { GlanceWideBundles.toBundle(it) }
        } catch (e: Exception) {
            Log.w(TAG, "$method failed", e)
            null
        } finally {
            Binder.restoreCallingIdentity(token)
        }
    }

    private class AndroidBackend(private val context: Context) : GlanceSettingsRules.Backend {
        override fun values(): GlanceSettingsRules.Values = GlanceSettingsSync.values(runBlocking { GlancePrefs.get(context).snapshot() })

        override fun revision(): Long = GlanceSettingsSync.record(context, values())

        override fun write(values: GlanceSettingsRules.Values): Long {
            runBlocking {
                val prefs = GlancePrefs.get(context)
                prefs.set(GlancePrefs.wideLayout, values.layout)
                prefs.set(GlancePrefs.wideTiles, values.tiles)
            }
            GlanceWidgetProvider.requestRefresh(context)
            return GlanceSettingsSync.record(context, values)
        }

        override fun texts(): GlanceSettingsRules.Texts = GlanceSettingsSync.texts(context)
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        private const val TAG = "GlanceSettings"

        /**
         * Origami's package signed by its release key ([SigningPins.ORIGAMI_CERT_SHA256],
         * origami-release-2). Every Origami that speaks glance-settings v1 is signed with it; the
         * retired keys (the public fold-ci key, origami-release-1) aren't accepted here, since
         * hasSigningCertificate would match a package signed only with one of them.
         */
        fun signedByOrigami(context: Context, pkg: String): Boolean = runCatching {
            context.packageManager.hasSigningCertificate(pkg, hex(SigningPins.ORIGAMI_CERT_SHA256), PackageManager.CERT_INPUT_SHA256)
        }.getOrDefault(false)

        private fun hex(pin: String): ByteArray = pin.split(':').map { it.toInt(16).toByte() }.toByteArray()
    }
}
