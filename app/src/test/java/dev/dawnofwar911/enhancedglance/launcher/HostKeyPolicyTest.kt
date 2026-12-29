package dev.dawnofwar911.enhancedglance.launcher

import dev.dawnofwar911.enhancedglance.launcher.HostKeyPolicy.Decision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HostKeyPolicyTest {
    private val origamiCert = "C7:77:03:D6:AC:E6:DE:1F:3A:4D:9F:18:7D:47:64:98:70:20:54:F7:AC:03:49:F4:EB:3D:E2:6B:D9:EA:DB:2E"

    @Test fun origamiWithItsCiCertificateIsAllowlisted() {
        assertTrue(HostKeyPolicy.isAllowlisted("dev.dawnofwar911.foldlauncher", listOf(origamiCert.lowercase())))
        assertFalse(HostKeyPolicy.isAllowlisted("dev.dawnofwar911.foldlauncher", listOf("00".repeat(32))))
        assertFalse(HostKeyPolicy.isAllowlisted("com.example.launcher", listOf(origamiCert)))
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
