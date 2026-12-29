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

import java.util.Locale

/**
 * set_host_key (docs/LAUNCHER_API.md, section 11): who may hand Enhanced Glance a GLANCE_POST key.
 * A stored host key lets broadcasts carrying it post cards, so READ_GLANCE alone is not enough.
 *
 * Pure logic (no Android types) so it can be unit tested; [GlanceHostTrust] reads the caller's
 * package and signing certificate and applies it.
 */
object HostKeyPolicy {

    /**
     * Launchers trusted without asking: package to the SHA-256 of the certificate it is signed
     * with (uppercase hex, no separators).
     *
     * Origami (dev.dawnofwar911.foldlauncher, the "fold" flavour): every CI build of
     * dawnofwar911/origami is signed with the committed CI key fold/signing/fold-ci.p12 (alias
     * "fold", CN=Fold Launcher CI, O=dawnofwar911; see fold/signing/README.md there). Its certificate
     * SHA-256 is C7:77:03:D6:AC:E6:DE:1F:3A:4D:9F:18:7D:47:64:98:70:20:54:F7:AC:03:49:F4:EB:3D:E2:6B:D9:EA:DB:2E,
     * read from that keystore and checked against the APK signing block of the fold-nightly
     * release (Origami-16-dev-171-1514705.apk, main @ 1514705) on 2026-12-29. If Origami switches
     * to its private KEYSTORE secret, add that certificate's hash here; until then it falls back to
     * the user's one-time confirmation.
     */
    val TRUSTED: Map<String, Set<String>> = mapOf(
        "dev.dawnofwar911.foldlauncher" to setOf(
            "C77703D6ACE6DE1F3A4D9F187D476498702054F7AC0349F4EB3DE26BD9EADB2E",
        ),
    )

    enum class Decision {
        /** Store (or clear) the key now. */
        STORE,

        /** Unknown caller: keep the request and ask the user in settings. */
        ASK,

        /** Refuse without asking (denied before, or clearing someone else's key). */
        REFUSE,
    }

    /**
     * What to do with a set_host_key call.
     * - [allowlisted]: the caller is in [TRUSTED] and signed with a listed certificate.
     * - [approved] / [denied]: the user already answered for this package and certificate.
     * - [clear]: the key is empty (the caller asks to clear the stored key).
     * - [currentHost]: the caller is the package whose key is stored now.
     */
    fun decide(allowlisted: Boolean, approved: Boolean, denied: Boolean, clear: Boolean, currentHost: Boolean): Decision = when {
        allowlisted || approved -> Decision.STORE
        // A launcher may always take back its own key; nobody else may clear it.
        clear -> if (currentHost) Decision.STORE else Decision.REFUSE
        denied -> Decision.REFUSE
        else -> Decision.ASK
    }

    /** "c7:77:03…" or "C77703…" to "C77703…"; null when it is not a SHA-256. */
    fun normalizeSha256(hash: String): String? {
        val hex = hash.filterNot { it == ':' || it.isWhitespace() }.uppercase(Locale.ROOT)
        return hex.takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'A'..'F' } }
    }

    /** Uppercase hex of [bytes] (a certificate digest). */
    fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02X".format(it.toInt() and 0xff) }

    /** The bytes of a 64-character SHA-256 hex string, for PackageManager.hasSigningCertificate. */
    fun bytes(sha256: String): ByteArray {
        val hex = requireNotNull(normalizeSha256(sha256)) { "Not a SHA-256" }
        return ByteArray(32) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }

    /** Whether [packageName] is allowlisted with one of [certs] (SHA-256 hex, any form). */
    fun isAllowlisted(packageName: String, certs: Collection<String>): Boolean {
        val listed = TRUSTED[packageName] ?: return false
        return certs.mapNotNull { normalizeSha256(it) }.any { it in listed }
    }

    /** The id a user's answer is kept under: the package and its certificates. */
    fun identity(packageName: String, certs: Collection<String>): String =
        packageName + "|" + certs.mapNotNull { normalizeSha256(it) }.sorted().joinToString(",")
}
