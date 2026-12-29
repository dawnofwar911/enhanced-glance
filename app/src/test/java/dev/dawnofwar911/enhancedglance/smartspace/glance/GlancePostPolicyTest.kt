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


package dev.dawnofwar911.enhancedglance.smartspace.glance

import dev.dawnofwar911.enhancedglance.smartspace.glance.GlancePostPolicy.SOURCE_KEY
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlancePostPolicy.SOURCE_LAUNCHER
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The open GLANCE_POST receiver's rules, including Origami's relay with its host key. */
class GlancePostPolicyTest {
    private val own = "own-key-1234"
    private val host = "Origami-Key-5678"

    private fun accept(
        allowOpen: Boolean = false,
        key: String? = null,
        hostKey: String = host,
        useHostKey: Boolean = true,
        sender: String? = null,
        trusted: Set<String> = emptySet(),
    ) = GlancePostPolicy.accept(allowOpen, key, own, hostKey, useHostKey, sender, trusted)

    @Test fun launcherKeyWorksWithAllowAppsToPostOff() {
        assertEquals(SOURCE_LAUNCHER, accept(allowOpen = false, key = host))
        assertEquals(SOURCE_LAUNCHER, accept(allowOpen = true, key = host))
        // Trimmed and case-insensitive, as Origami compares.
        assertEquals(SOURCE_LAUNCHER, accept(key = "  origami-key-5678 "))
    }

    @Test fun launcherKeyNeedsAHandedOverKeyAndTheSwitch() {
        assertNull(accept(key = host, hostKey = ""))
        assertNull(accept(key = host, useHostKey = false))
        assertNull(accept(key = "", hostKey = ""))
        assertNull(accept(key = null))
        assertNull(accept(key = "wrong"))
    }

    @Test fun ownKeyStillNeedsAllowAppsToPost() {
        assertNull(accept(allowOpen = false, key = own))
        assertEquals(SOURCE_KEY, accept(allowOpen = true, key = own))
        // With the launcher's key off, its key is just a wrong key.
        assertNull(accept(allowOpen = true, key = host, useHostKey = false))
    }

    @Test fun trustedPackagesStillNeedAllowAppsToPost() {
        val trusted = setOf("net.dinglisch.android.taskerm")
        assertNull(accept(allowOpen = false, sender = "net.dinglisch.android.taskerm", trusted = trusted))
        assertEquals("net.dinglisch.android.taskerm", accept(allowOpen = true, sender = "net.dinglisch.android.taskerm", trusted = trusted))
        assertNull(accept(allowOpen = true, sender = "com.example.other", trusted = trusted))
        // Trusting Origami's package doesn't stand in for its key with the switch off.
        assertNull(accept(allowOpen = false, sender = "dev.dawnofwar911.foldlauncher", trusted = setOf("dev.dawnofwar911.foldlauncher")))
    }

    @Test fun sameKey() {
        assertTrue(GlancePostPolicy.sameKey("AbC", "abc"))
        assertTrue(GlancePostPolicy.sameKey(" abc ", "abc"))
        assertFalse(GlancePostPolicy.sameKey("abc", "abcd"))
        assertFalse(GlancePostPolicy.sameKey("", "a"))
    }
}
