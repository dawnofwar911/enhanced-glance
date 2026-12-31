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
import dev.dawnofwar911.core.protocol.GlanceSettings
import dev.dawnofwar911.core.protocol.Packages
import dev.dawnofwar911.core.protocol.SigningPins

/**
 * glance-settings v1, section 2: `content://<package>.glancesettings`, call() only. Origami reads
 * the typed schema of the options that decide the wide layout (getSettings) and writes one back
 * (setSetting: the same pref Appearance › Wide screens writes). Only Origami, signed by one of its
 * release pins, gets an answer ([GlanceSettingsRules.callerIsOrigami]); anything else gets null.
 * The rules are pure Kotlin in [GlanceSettingsRules]; [GlanceSettingsSync] keeps the revision,
 * sends the change broadcast and owns the [GlanceSettingsStore] that keeps every call fast.
 */
class GlanceSettingsProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    /**
     * Answers in well under a second (Origami waits at most 2.5 s): the caller check, then values
     * from memory and, for setSetting, an in-memory update; the store write and the widget / feed
     * refresh are posted to a background thread ([GlanceSettingsStore]). One [GlanceSettingsLog]
     * line per call (method, caller, duration, result, revision) or refusal.
     */
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val started = System.nanoTime()
        val context = context ?: return null
        val uid = Binder.getCallingUid()
        val packages = runCatching { context.packageManager.getPackagesForUid(uid) }.getOrNull()
        val allowed = GlanceSettingsRules.callerIsOrigami(packages) { signedByOrigami(context, it) }
        if (!allowed) {
            val reason = if (packages?.contains(Packages.ORIGAMI) == true) "origami_signing_pin_mismatch" else "not_origami_package"
            Log.w(TAG, "$method refused for uid $uid ($reason)")
            GlanceSettingsLog.refused(method, uid, packages, reason, elapsedMs(started))
            return null
        }
        val token = Binder.clearCallingIdentity()
        return try {
            val request = extras?.let { GlanceWideBundles.toMap(it) }
            val reply = GlanceSettingsRules.call(method, request, true, GlanceSettingsSync.store(context))
            GlanceSettingsLog.call(
                method, uid, Packages.ORIGAMI, elapsedMs(started),
                if (reply == null) "null(unknown_method)" else GlanceSettingsLog.resultOf(reply, GlanceSettings.KEY_OK, GlanceSettings.KEY_ERROR),
                (reply?.get(GlanceSettings.KEY_REVISION) as? Number)?.toLong(),
            )
            reply?.let { GlanceWideBundles.toBundle(it) }
        } catch (e: Exception) {
            Log.w(TAG, "$method failed", e)
            GlanceSettingsLog.call(method, uid, Packages.ORIGAMI, elapsedMs(started), "error ${e.javaClass.simpleName}", null)
            null
        } finally {
            Binder.restoreCallingIdentity(token)
        }
    }

    private fun elapsedMs(startedNanos: Long): Long = (System.nanoTime() - startedNanos) / 1_000_000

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
