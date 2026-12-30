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

package dev.dawnofwar911.enhancedglance

import dev.dawnofwar911.enhancedglance.FirstRun.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** First-run gating, the setup's steps, What's new and the bundled release notes. */
class FirstRunTest {

    private val fresh = FirstRun.Install(setupDone = false, openedBefore = false, cardSwitchStored = false)

    @Test
    fun freshInstall_getsTheSetup() {
        assertTrue(FirstRun.shouldShowSetup(fresh))
    }

    @Test
    fun finishedOrSkipped_neverAgainByItself() {
        assertFalse(FirstRun.shouldShowSetup(fresh.copy(setupDone = true)))
    }

    @Test
    fun existingUsers_dontGetTheSetup() {
        assertFalse(FirstRun.shouldShowSetup(fresh.copy(openedBefore = true)))
        assertFalse(FirstRun.shouldShowSetup(fresh.copy(cardSwitchStored = true)))
        assertTrue(fresh.copy(cardSwitchStored = true).existing)
    }

    @Test
    fun cardSwitchKeys_areTheSourceSwitchesButOnboarding() {
        assertTrue(FirstRun.isCardSwitchKey("enable_smartspace_weather"))
        assertFalse(FirstRun.isCardSwitchKey("enable_smartspace_onboarding"))
        assertFalse(FirstRun.isCardSwitchKey("glance_last_location"))
        assertFalse(FirstRun.isCardSwitchKey("glance_front_card_id"))
    }

    @Test
    fun followStep_onlyWhileFootballOrF1IsOn() {
        val base = listOf(Step.WELCOME, Step.PERMISSIONS, Step.CARDS, Step.WIDGET)
        assertEquals(base, FirstRun.steps(footballOn = false, f1On = false))
        val withFollow = listOf(Step.WELCOME, Step.PERMISSIONS, Step.CARDS, Step.FOLLOW, Step.WIDGET)
        assertEquals(withFollow, FirstRun.steps(footballOn = true, f1On = false))
        assertEquals(withFollow, FirstRun.steps(footballOn = false, f1On = true))
    }

    @Test
    fun whatsNew_afterAnUpdateOnly() {
        assertTrue(FirstRun.shouldShowWhatsNew(lastSeen = 108, current = 112, existing = true, hasNotes = true))
        assertFalse(FirstRun.shouldShowWhatsNew(lastSeen = 112, current = 112, existing = true, hasNotes = true))
        // A downgrade or reinstall of an older build
        assertFalse(FirstRun.shouldShowWhatsNew(lastSeen = 112, current = 110, existing = true, hasNotes = true))
    }

    @Test
    fun whatsNew_freshInstallNo_existingInstallOnce() {
        assertFalse(FirstRun.shouldShowWhatsNew(lastSeen = 0, current = 112, existing = false, hasNotes = true))
        assertTrue(FirstRun.shouldShowWhatsNew(lastSeen = 0, current = 112, existing = true, hasNotes = true))
    }

    @Test
    fun whatsNew_neverWithoutNotesOrForALocalBuild() {
        assertFalse(FirstRun.shouldShowWhatsNew(lastSeen = 108, current = 112, existing = true, hasNotes = false))
        assertFalse(FirstRun.shouldShowWhatsNew(lastSeen = 0, current = 1, existing = true, hasNotes = true))
    }

    @Test
    fun parseNotes_bulletsCommentsAndBlanks() {
        val text = "# Local build placeholder\n\n- Add first-run setup (#5)\n* Fix rain card (#6)\n  plain line  \n- \n"
        assertEquals(listOf("Add first-run setup (#5)", "Fix rain card (#6)", "plain line"), FirstRun.parseNotes(text))
        assertEquals(emptyList<String>(), FirstRun.parseNotes("# Local build. CI replaces this file.\n"))
    }

    @Test
    fun homeSupportsLauncherApi_whenItAsksForReadGlance() {
        val perm = "dev.dawnofwar911.enhancedglance.permission.READ_GLANCE"
        assertTrue(FirstRun.homeSupportsLauncherApi(listOf("android.permission.INTERNET", perm), perm))
        assertTrue(FirstRun.homeSupportsLauncherApi(listOf("dev.dawnofwar911.enhancedglance.debug.permission.READ_GLANCE"), perm))
        assertFalse(FirstRun.homeSupportsLauncherApi(listOf("android.permission.INTERNET"), perm))
        assertFalse(FirstRun.homeSupportsLauncherApi(null, perm))
    }
}
