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
import dev.dawnofwar911.enhancedglance.update.UpdateChanges
import dev.dawnofwar911.enhancedglance.update.UpdateVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    private val nightly221 = UpdateVersion.installed(221, "1.0.0-a814867")
    private val nightly222 = UpdateVersion.installed(222, "1.1.0-b1c2d3e")
    private val stable = UpdateVersion.installed(230, "1.1.0")
    private val stableNotes = FirstRun.notesKey(listOf("Updates sheet (#50)", "What's on the TV (#45)"))

    private fun after(
        lastSeenBuild: Int = 221,
        lastSeenVersion: String? = "1.0.0-a814867",
        lastSeenNotesKey: String? = null,
        current: UpdateVersion.BuildId = nightly222,
        currentCode: Int = current.build,
        currentVersion: String = "1.1.0-b1c2d3e",
        currentNotesKey: String = FirstRun.notesKey(listOf("Previous nightly's notes (#49)")),
        existing: Boolean = true,
        enabled: Boolean = true,
    ) = FirstRun.afterUpdate(
        lastSeenBuild, lastSeenVersion, lastSeenNotesKey, current, currentCode, currentVersion, currentNotesKey, existing, enabled,
    )

    @Test
    fun nightlyUpdate_onlyTheUpdatesSheet_neverTheReleaseNotes() {
        // The Enhanced Feed bug: a nightly showed the old release notes sheet (as well as the commits).
        assertEquals(FirstRun.AfterUpdate.UPDATES, after())
        // Even with notes the user never saw, a nightly gets the Updates sheet and nothing else.
        assertEquals(FirstRun.AfterUpdate.UPDATES, after(lastSeenNotesKey = null, currentNotesKey = stableNotes))
        // And without bundled notes (the commits come from GitHub).
        assertEquals(FirstRun.AfterUpdate.UPDATES, after(currentNotesKey = ""))
    }

    @Test
    fun nightlyUpdate_rangeStartsAtTheBuildLastSeen() {
        val from = FirstRun.lastSeen(221, "1.0.0-a814867")
        assertEquals("a814867", from.sha)
        assertEquals(UpdateChanges.Range("a814867", "b1c2d3e"), UpdateChanges.range(from, nightly222))
        assertEquals(UpdateChanges.Header(false, "#221", "#222"), UpdateChanges.header(from, nightly222))
        // From a stable release to a nightly: its tag ... the nightly's commit.
        assertEquals(UpdateChanges.Range("v1.1.0", "b1c2d3e"), UpdateChanges.range(FirstRun.lastSeen(230, "1.1.0"), nightly222))
        // An install from before the versionName was kept: build number only, no range (the notes show).
        val old = FirstRun.lastSeen(221, null)
        assertEquals(221, old.build)
        assertNull(UpdateChanges.range(old, nightly222))
        assertEquals(FirstRun.AfterUpdate.UPDATES, after(lastSeenVersion = null))
    }

    @Test
    fun seenBuild_neverAgain() {
        // Marked seen at the launch that showed it: the same build opens nothing the next time.
        assertEquals(FirstRun.AfterUpdate.NONE, after(lastSeenBuild = 222, lastSeenVersion = "1.1.0-b1c2d3e"))
        assertEquals(FirstRun.AfterUpdate.NONE, after(lastSeenBuild = 222, lastSeenVersion = null))
        // A downgrade or reinstall of an older build
        assertEquals(FirstRun.AfterUpdate.NONE, after(lastSeenBuild = 225, lastSeenVersion = "1.1.0-0000000"))
        assertEquals(
            FirstRun.AfterUpdate.NONE,
            after(lastSeenBuild = 230, lastSeenVersion = "1.1.0", lastSeenNotesKey = stableNotes, current = stable, currentVersion = "1.1.0", currentNotesKey = stableNotes),
        )
    }

    @Test
    fun stableUpdate_releaseNotesOnlyWhenTheyChanged() {
        assertEquals(
            FirstRun.AfterUpdate.RELEASE_NOTES,
            after(current = stable, currentVersion = "1.1.0", currentNotesKey = stableNotes, lastSeenNotesKey = null),
        )
        // The same notes were shown for an earlier build of this release: nothing.
        assertEquals(
            FirstRun.AfterUpdate.NONE,
            after(current = stable, currentVersion = "1.1.0", currentNotesKey = stableNotes, lastSeenNotesKey = stableNotes),
        )
        // No notes bundled: nothing (and never the Updates sheet on a stable release).
        assertEquals(FirstRun.AfterUpdate.NONE, after(current = stable, currentVersion = "1.1.0", currentNotesKey = ""))
    }

    @Test
    fun freshInstallNo_existingInstallOnce_localNever_switchOff() {
        assertEquals(FirstRun.AfterUpdate.NONE, after(lastSeenBuild = 0, lastSeenVersion = null, existing = false))
        assertEquals(FirstRun.AfterUpdate.UPDATES, after(lastSeenBuild = 0, lastSeenVersion = null, existing = true))
        val local = UpdateVersion.installed(1, "1.1.0-local")
        assertEquals(FirstRun.AfterUpdate.NONE, after(current = local, currentCode = 1, currentVersion = "1.1.0-local"))
        assertEquals(FirstRun.AfterUpdate.NONE, after(enabled = false))
    }

    @Test
    fun notesKey_emptyForNoNotes_changesWithTheNotes() {
        assertEquals("", FirstRun.notesKey(emptyList()))
        assertTrue(FirstRun.notesKey(listOf("a")) != FirstRun.notesKey(listOf("b")))
        assertEquals(FirstRun.notesKey(listOf("a", "b")), FirstRun.notesKey(listOf("a", "b")))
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
