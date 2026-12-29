package dev.dawnofwar911.enhancedglance.launcher

import dev.dawnofwar911.enhancedglance.launcher.HostKeyPolicy.Decision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HostKeyPolicyTest {
    private val origamiCert = "C7:77:03:D6:AC:E6:DE:1F:3A:4D:9F:18:7D:47:64:98:70:20:54:F7:AC:03:49:F4:EB:3D:E2:6B:D9:EA:DB:2E"
    private val origamiReleaseCert = "71:16:A6:5A:30:DD:2C:CF:3C:D3:69:6C:65:73:F3:73:C7:A5:B5:FF:46:4D:81:6F:58:47:68:92:A6:DE:0F:FF"

    @Test fun origamiWithItsReleaseCertificateIsAllowlisted() {
        assertEquals("dev.dawnofwar911.foldlauncher", HostKeyPolicy.ORIGAMI_PACKAGE)
        assertEquals(HostKeyPolicy.normalizeSha256(origamiReleaseCert), HostKeyPolicy.ORIGAMI_RELEASE_SHA256)
        assertTrue(HostKeyPolicy.isAllowlisted("dev.dawnofwar911.foldlauncher", listOf(origamiReleaseCert)))
        assertTrue(HostKeyPolicy.isAllowlisted("dev.dawnofwar911.foldlauncher", listOf(origamiReleaseCert.lowercase())))
        assertFalse(HostKeyPolicy.isAllowlisted("dev.dawnofwar911.foldlauncher", listOf("00".repeat(32))))
        // The package name is checked too: the right certificate on another package is not enough.
        assertFalse(HostKeyPolicy.isAllowlisted("com.example.launcher", listOf(origamiReleaseCert)))
        assertFalse(HostKeyPolicy.isAllowlisted("com.example.launcher", listOf(origamiCert)))
    }

    // TODO(origami-key-rotation): when ACCEPT_LEGACY_ORIGAMI_CI_CERT goes, assert the retired cert is refused.
    @Test fun retiredOrigamiCiCertificateOnlyWhileTheLegacySwitchIsOn() {
        assertEquals(HostKeyPolicy.normalizeSha256(origamiCert), HostKeyPolicy.ORIGAMI_LEGACY_CI_SHA256)
        assertEquals(HostKeyPolicy.ACCEPT_LEGACY_ORIGAMI_CI_CERT, HostKeyPolicy.isAllowlisted("dev.dawnofwar911.foldlauncher", listOf(origamiCert.lowercase())))
        val expected = buildSet {
            add(HostKeyPolicy.ORIGAMI_RELEASE_SHA256)
            if (HostKeyPolicy.ACCEPT_LEGACY_ORIGAMI_CI_CERT) add(HostKeyPolicy.ORIGAMI_LEGACY_CI_SHA256)
        }
        assertEquals(mapOf(HostKeyPolicy.ORIGAMI_PACKAGE to expected), HostKeyPolicy.TRUSTED)
    }

    @Test fun origamiRotatedCertificateIsPinnedExplicitly() {
        // Origami's new release certificate (its PR #34/#36 pins), in both forms, each written out.
        assertEquals(origamiReleaseCert, HostKeyPolicy.ORIGAMI_RELEASE_SHA256_COLONS)
        assertEquals(HostKeyPolicy.ORIGAMI_RELEASE_SHA256, HostKeyPolicy.normalizeSha256(HostKeyPolicy.ORIGAMI_RELEASE_SHA256_COLONS))
        assertTrue(HostKeyPolicy.ORIGAMI_RELEASE_SHA256 in HostKeyPolicy.TRUSTED.getValue(HostKeyPolicy.ORIGAMI_PACKAGE))
        assertTrue(HostKeyPolicy.isAllowlisted(HostKeyPolicy.ORIGAMI_PACKAGE, listOf(HostKeyPolicy.ORIGAMI_RELEASE_SHA256_COLONS)))
        // The pins stay colon-less; the colon form is never a pin of its own.
        assertTrue(HostKeyPolicy.TRUSTED.values.flatten().none { ':' in it })
    }

    @Test fun decisions() {
        fun d(allowlisted: Boolean = false, approved: Boolean = false, denied: Boolean = false, clear: Boolean = false, currentHost: Boolean = false) =
            HostKeyPolicy.decide(allowlisted, approved, denied, clear, currentHost)
        assertEquals(Decision.STORE, d(allowlisted = true))
        assertEquals(Decision.STORE, d(approved = true))
        assertEquals(Decision.ASK, d())
        assertEquals(Decision.REFUSE, d(denied = true))
        assertEquals(Decision.STORE, d(clear = true, currentHost = true))
        assertEquals(Decision.REFUSE, d(clear = true))
        assertEquals(Decision.STORE, d(allowlisted = true, clear = true))
    }

    @Test fun hashes() {
        val hex = "C77703D6ACE6DE1F3A4D9F187D476498702054F7AC0349F4EB3DE26BD9EADB2E"
        assertEquals(hex, HostKeyPolicy.normalizeSha256(origamiCert))
        assertNull(HostKeyPolicy.normalizeSha256("C7:77"))
        assertNull(HostKeyPolicy.normalizeSha256("Z".repeat(64)))
        assertEquals(32, HostKeyPolicy.bytes(hex).size)
        assertEquals(hex, HostKeyPolicy.hex(HostKeyPolicy.bytes(origamiCert)))
    }

    @Test fun identityIgnoresCertificateOrderAndFormat() {
        val a = "aa".repeat(32)
        val b = "BB".repeat(32)
        assertEquals(HostKeyPolicy.identity("p", listOf(a, b)), HostKeyPolicy.identity("p", listOf(b, a.uppercase())))
    }
}
