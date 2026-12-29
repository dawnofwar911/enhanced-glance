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

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.util.Log
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceCardStore
import java.security.MessageDigest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * set_host_key (docs/LAUNCHER_API.md, section 11): checks who is calling before a launcher's key
 * is stored. Origami, signed with its release certificate ([HostKeyPolicy.TRUSTED]; the retired
 * CI certificate is accepted temporarily, see [HostKeyPolicy.ORIGAMI_LEGACY_CI_SHA256]), is trusted
 * straight away. Any other READ_GLANCE holder's key waits for the user: settings asks once
 * ("<app> wants to share its Glance key: Allow?"), and the answer is kept for that package and
 * signing certificate.
 */
class GlanceHostTrust private constructor(private val context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** A key from an app the user hasn't answered for yet; settings asks on its next open. */
    data class Request(
        val packageName: String,
        val label: String,
        val identity: String,
        val key: String,
        val name: String,
    )

    private val _pending = MutableStateFlow(loadPending())
    val pending: StateFlow<Request?> = _pending.asStateFlow()

    /**
     * A set_host_key call from [uid] (Binder.getCallingUid(), read before clearing the identity)
     * with [key] ("" clears) and the launcher's [name]. Returns true when the key was stored or
     * cleared; false when refused or waiting for the user.
     */
    @Synchronized
    fun setHostKey(uid: Int, key: String, name: String): Boolean {
        val pm = context.packageManager
        val packages = pm.getPackagesForUid(uid)?.toList().orEmpty()
        if (packages.isEmpty()) return false
        val callers = packages.map { pkg -> pkg to certsOf(pm, pkg) }
        val allowlisted = callers.firstOrNull { (pkg, _) -> isAllowlisted(pm, pkg) }
        val approvedSet = prefs.getStringSet(KEY_APPROVED, emptySet()).orEmpty()
        val deniedSet = prefs.getStringSet(KEY_DENIED, emptySet()).orEmpty()
        val approved = callers.firstOrNull { (pkg, certs) -> certs.isNotEmpty() && HostKeyPolicy.identity(pkg, certs) in approvedSet }
        val denied = callers.any { (pkg, certs) -> HostKeyPolicy.identity(pkg, certs) in deniedSet }
        val hostPackage = prefs.getString(KEY_HOST_PACKAGE, null)
        val (callerPkg, callerCerts) = allowlisted ?: approved ?: callers.first()
        val decision = HostKeyPolicy.decide(
            allowlisted = allowlisted != null,
            approved = approved != null,
            denied = denied,
            clear = key.isEmpty(),
            currentHost = hostPackage != null && packages.contains(hostPackage),
        )
        Log.i(TAG, "set_host_key from $callerPkg -> $decision")
        return when (decision) {
            HostKeyPolicy.Decision.STORE -> {
                store(callerPkg, key, name)
                if (_pending.value?.packageName == callerPkg) setPending(null)
                true
            }
            HostKeyPolicy.Decision.REFUSE -> false
            HostKeyPolicy.Decision.ASK -> {
                if (callerCerts.isEmpty()) return false
                setPending(Request(callerPkg, labelOf(pm, callerPkg), HostKeyPolicy.identity(callerPkg, callerCerts), key, name))
                false
            }
        }
    }

    /**
     * import_settings (docs/LAUNCHER_API.md, section 12): the package of [uid] that is on the
     * trusted list ([HostKeyPolicy.TRUSTED], checked with hasSigningCertificate, the same check
     * as set_host_key's), or null. Unlike set_host_key there is no "ask the user" path: an import
     * carries credentials, so only an allowlisted launcher may send one.
     */
    fun trustedPackage(uid: Int): String? {
        val pm = context.packageManager
        val packages = pm.getPackagesForUid(uid)?.toList().orEmpty()
        return packages.firstOrNull { isAllowlisted(pm, it) }
    }

    /** The user's answer to [pending]: allow stores its key and remembers the app; deny remembers the no. */
    @Synchronized
    fun answer(allow: Boolean) {
        val request = _pending.value ?: return
        val setKey = if (allow) KEY_APPROVED else KEY_DENIED
        val otherKey = if (allow) KEY_DENIED else KEY_APPROVED
        val set = prefs.getStringSet(setKey, emptySet()).orEmpty() + request.identity
        val other = prefs.getStringSet(otherKey, emptySet()).orEmpty() - request.identity
        prefs.edit().putStringSet(setKey, set).putStringSet(otherKey, other).apply()
        if (allow) store(request.packageName, request.key, request.name)
        setPending(null)
    }

    /** An app the user allowed to share its key (by package and signing certificate). */
    data class Approved(val identity: String, val packageName: String, val label: String)

    /** The apps the user allowed, for the trusted apps screen. */
    fun approvedApps(): List<Approved> {
        val pm = context.packageManager
        return prefs.getStringSet(KEY_APPROVED, emptySet()).orEmpty().sorted().map { identity ->
            val pkg = identity.substringBefore('|')
            Approved(identity, pkg, labelOf(pm, pkg))
        }
    }

    /**
     * Takes back the user's "Allow" for [identity]: its next set_host_key asks again. When its key
     * is the one stored, the key is cleared too, so posts carrying it stop working.
     */
    @Synchronized
    fun revoke(identity: String) {
        val approved = prefs.getStringSet(KEY_APPROVED, emptySet()).orEmpty() - identity
        prefs.edit().putStringSet(KEY_APPROVED, approved).apply()
        val pkg = identity.substringBefore('|')
        if (prefs.getString(KEY_HOST_PACKAGE, null) == pkg) store(pkg, "", "")
        Log.i(TAG, "approval revoked for $pkg")
    }

    private fun store(packageName: String, key: String, name: String) {
        GlanceCardStore.get(context).setHostKey(key, name)
        prefs.edit().putString(KEY_HOST_PACKAGE, packageName.takeIf { key.isNotEmpty() }).apply()
    }

    /**
     * Whether [pkg] (one of the calling UID's packages, so the package name is checked too) is
     * signed with a [HostKeyPolicy.TRUSTED] certificate. hasSigningCertificate follows the APK
     * Signature Scheme v3 rotation lineage, so this matches a rotated Origami by its new key.
     */
    private fun isAllowlisted(pm: PackageManager, pkg: String): Boolean {
        val hashes = HostKeyPolicy.TRUSTED[pkg] ?: return false
        return hashes.any { hash ->
            runCatching { pm.hasSigningCertificate(pkg, HostKeyPolicy.bytes(hash), PackageManager.CERT_INPUT_SHA256) }
                .getOrDefault(false)
        }
    }

    /** SHA-256 of each certificate [pkg] is signed with now. */
    private fun certsOf(pm: PackageManager, pkg: String): List<String> = runCatching {
        val info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo ?: return@runCatching emptyList()
        val signers = if (info.hasMultipleSigners()) info.apkContentsSigners else info.signingCertificateHistory?.takeLast(1)?.toTypedArray()
        signers.orEmpty().map { HostKeyPolicy.hex(MessageDigest.getInstance("SHA-256").digest(it.toByteArray())) }
    }.getOrDefault(emptyList())

    private fun labelOf(pm: PackageManager, pkg: String): String = runCatching {
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg).ifBlank { pkg }

    private fun setPending(request: Request?) {
        prefs.edit().apply {
            if (request == null) {
                remove(KEY_PENDING_PACKAGE).remove(KEY_PENDING_LABEL).remove(KEY_PENDING_IDENTITY)
                remove(KEY_PENDING_KEY).remove(KEY_PENDING_NAME)
            } else {
                putString(KEY_PENDING_PACKAGE, request.packageName).putString(KEY_PENDING_LABEL, request.label)
                putString(KEY_PENDING_IDENTITY, request.identity).putString(KEY_PENDING_KEY, request.key)
                putString(KEY_PENDING_NAME, request.name)
            }
        }.apply()
        _pending.value = request
    }

    private fun loadPending(): Request? {
        val pkg = prefs.getString(KEY_PENDING_PACKAGE, null) ?: return null
        return Request(
            packageName = pkg,
            label = prefs.getString(KEY_PENDING_LABEL, null) ?: pkg,
            identity = prefs.getString(KEY_PENDING_IDENTITY, null) ?: return null,
            key = prefs.getString(KEY_PENDING_KEY, null) ?: return null,
            name = prefs.getString(KEY_PENDING_NAME, null).orEmpty(),
        )
    }

    companion object {
        private const val TAG = "GlanceHostTrust"
        private const val FILE = "glance_host_trust"
        private const val KEY_APPROVED = "approved"
        private const val KEY_DENIED = "denied"
        private const val KEY_HOST_PACKAGE = "host_package"
        private const val KEY_PENDING_PACKAGE = "pending_package"
        private const val KEY_PENDING_LABEL = "pending_label"
        private const val KEY_PENDING_IDENTITY = "pending_identity"
        private const val KEY_PENDING_KEY = "pending_key"
        private const val KEY_PENDING_NAME = "pending_name"

        @Volatile private var instance: GlanceHostTrust? = null

        fun get(context: Context): GlanceHostTrust = instance ?: synchronized(this) {
            instance ?: GlanceHostTrust(context.applicationContext).also { instance = it }
        }
    }
}
