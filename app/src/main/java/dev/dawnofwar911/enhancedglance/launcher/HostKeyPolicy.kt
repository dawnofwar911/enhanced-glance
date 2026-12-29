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
import dev.dawnofwar911.core.protocol.Packages

/**
 * set_host_key (docs/LAUNCHER_API.md, section 11): who may hand Enhanced Glance a GLANCE_POST key.
 * A stored host key lets broadcasts carrying it post cards, so READ_GLANCE alone is not enough.
 *
 * Pure logic (no Android types) so it can be unit tested; [GlanceHostTrust] reads the caller's
 * package and signing certificate and applies it.
 */
object HostKeyPolicy {

    /** Origami's package (the "fold" flavour of dawnofwar911/origami). */
    const val ORIGAMI_PACKAGE = Packages.ORIGAMI

    /**
     * Origami's current signing certificate: `origami-release` (alias `origami`, CN=Origami,
     * O=dawnofwar911), SHA-256
     * 71:16:A6:5A:30:DD:2C:CF:3C:D3:69:6C:65:73:F3:73:C7:A5:B5:FF:46:4D:81:6F:58:47:68:92:A6:DE:0F:FF.
     * Origami PR #34 (APK Signature Scheme v3 key rotation, fold/signing/README.md there; merged
     * to main as 4c6afaf) makes it the v3 signer, with a proof-of-rotation lineage from the retired fold-ci key. Checked against
     * the v3 signer and lineage printed by CI run 52575868945 (Origami-34-merge-180-11162d8.apk).
     */
    const val ORIGAMI_RELEASE_SHA256 = "7116A65A30DD2CCF3CD3696C6573F373C7A5B5FF464D816F58476892A6DE0FFF"

    /**
     * [ORIGAMI_RELEASE_SHA256] as Origami publishes it (fold/signing/README.md there, and its
     * FeedBridge / EnhancedAppPins), written out on its own, not derived from the pin, so a search
     * for either form finds it; HostKeyPolicyTest checks the two agree. [TRUSTED] keeps the
     * colon-less pin, which [isAllowlisted] compares after [normalizeSha256].
     */
    const val ORIGAMI_RELEASE_SHA256_COLONS =
        "71:16:A6:5A:30:DD:2C:CF:3C:D3:69:6C:65:73:F3:73:C7:A5:B5:FF:46:4D:81:6F:58:47:68:92:A6:DE:0F:FF"

    /**
     * TEMPORARY. Origami's retired CI certificate `fold-ci` (fold/signing/fold-ci.p12, alias "fold",
     * CN=Fold Launcher CI): SHA-256
     * C7:77:03:D6:AC:E6:DE:1F:3A:4D:9F:18:7D:47:64:98:70:20:54:F7:AC:03:49:F4:EB:3D:E2:6B:D9:EA:DB:2E.
     * Its keystore and password are public in the Origami repo, so anyone can sign an APK with it.
     * It is accepted only so Origami builds from before the rotation (main before 4c6afaf) keep
     * sharing their key.
     *
     * TODO(origami-key-rotation): Origami's rotation (PR #34) merged to main as 4c6afaf on
     * 2026-12-29. Set [ACCEPT_LEGACY_ORIGAMI_CI_CERT] to false and delete this constant once at
     * least one more Origami release after 4c6afaf has shipped (the phone has then installed a
     * rotated build). Also remove it from docs/LAUNCHER_API.md section 11, docs/PARITY.md and
     * HostKeyPolicyTest.
     */
    const val ORIGAMI_LEGACY_CI_SHA256 = "C77703D6ACE6DE1F3A4D9F187D476498702054F7AC0349F4EB3DE26BD9EADB2E"

    /** TEMPORARY switch for [ORIGAMI_LEGACY_CI_SHA256]; see its TODO. */
    const val ACCEPT_LEGACY_ORIGAMI_CI_CERT = true

    /**
     * Launchers trusted without asking: package to the SHA-256 of a certificate it must be signed
     * with (uppercase hex, no separators). [GlanceHostTrust] checks each with
     * PackageManager.hasSigningCertificate(package, sha256, CERT_INPUT_SHA256) on the calling UID's
     * packages, which follows a v3 rotation lineage, so a rotated build matches its new
     * certificate. Never compare raw signatures, apkContentsSigners or the v2 certificate.
     */
    val TRUSTED: Map<String, Set<String>> = mapOf(
        ORIGAMI_PACKAGE to buildSet {
            add(ORIGAMI_RELEASE_SHA256)
            if (ACCEPT_LEGACY_ORIGAMI_CI_CERT) add(ORIGAMI_LEGACY_CI_SHA256)
        },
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
