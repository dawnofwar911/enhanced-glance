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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The open GLANCE_POST receiver's rules: this app's own key or a trusted package, nothing else. */
class GlancePostPolicyTest {
    private val own = "own-key-1234"

    // What Origami used to hand over with set_host_key: now just a wrong key.
    private val formerLauncherKey = "Origami-Key-5678"

    private fun accept(
        allowOpen: Boolean = false,
        key: String? = null,
        sender: String? = null,
        trusted: Set<String> = emptySet(),
    ) = GlancePostPolicy.accept(allowOpen, key, own, sender, trusted)

    @Test fun ownKeyNeedsAllowAppsToPost() {
        assertNull(accept(allowOpen = false, key = own))
        assertEquals(SOURCE_KEY, accept(allowOpen = true, key = own))
        // Trimmed and case-insensitive.
        assertEquals(SOURCE_KEY, accept(allowOpen = true, key = "  OWN-key-1234 "))
    }

    @Test fun noLauncherKeyIsAccepted() {
        assertNull(accept(allowOpen = false, key = formerLauncherKey))
        assertNull(accept(allowOpen = true, key = formerLauncherKey))
        // Origami's package with its old key gets nothing either, even when trusted, without the switch.
        assertNull(accept(allowOpen = false, key = formerLauncherKey, sender = "dev.dawnofwar911.foldlauncher", trusted = setOf("dev.dawnofwar911.foldlauncher")))
    }

    @Test fun missingOrWrongKeyIsRefused() {
        assertNull(accept(allowOpen = true, key = ""))
        assertNull(accept(allowOpen = true, key = "   "))
        assertNull(accept(allowOpen = true, key = null))
        assertNull(accept(allowOpen = true, key = "wrong"))
    }

    @Test fun blankOwnKeyNeverMatches() {
        assertNull(GlancePostPolicy.accept(true, "", "", null, emptySet()))
        assertNull(GlancePostPolicy.accept(true, " ", " ", null, emptySet()))
    }

    @Test fun trustedPackagesStillNeedAllowAppsToPost() {
        val trusted = setOf("net.dinglisch.android.taskerm")
        assertNull(accept(allowOpen = false, sender = "net.dinglisch.android.taskerm", trusted = trusted))
        assertEquals("net.dinglisch.android.taskerm", accept(allowOpen = true, sender = "net.dinglisch.android.taskerm", trusted = trusted))
        assertNull(accept(allowOpen = true, sender = "com.example.other", trusted = trusted))
    }

    @Test fun sameKey() {
        assertTrue(GlancePostPolicy.sameKey("AbC", "abc"))
        assertTrue(GlancePostPolicy.sameKey(" abc ", "abc"))
        assertFalse(GlancePostPolicy.sameKey("abc", "abcd"))
        assertFalse(GlancePostPolicy.sameKey("", "a"))
    }
}
