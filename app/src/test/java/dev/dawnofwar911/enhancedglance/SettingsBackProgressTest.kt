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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The progress predictive back follows: the system's, else the finger's travel, else none (played on release). */
class SettingsBackProgressTest {

    /** Feeds events until the shown value settles (it moves at most MAX_STEP per event). */
    private fun SettingsBackProgress.settle(progress: Float, touchX: Float): Float {
        repeat(20) { onEvent(progress, touchX) }
        return value
    }

    @Test
    fun startEvent_neverMovesThePage() {
        val p = SettingsBackProgress(rangePx = 600f)
        assertEquals(0f, p.onEvent(0.3f, 1000f), 0f)
        assertFalse(p.followingSystem)
        assertFalse(p.tracked)
    }

    @Test
    fun systemProgress_followedOnceItArrivesTwice_neverFasterThanTheCap() {
        val p = SettingsBackProgress(rangePx = 600f)
        p.onEvent(0f, 1000f)
        assertEquals(0f, p.onEvent(0.05f, 1000f), 1e-4f) // one event: not yet the system's
        assertEquals(0.06f, p.onEvent(0.06f, 1000f), 1e-4f)
        assertTrue(p.followingSystem)
        assertEquals(0.16f, p.onEvent(0.6f, 800f), 1e-4f) // capped step
        assertEquals(0.6f, p.settle(0.6f, 800f), 1e-4f)
        assertTrue(p.tracked)
    }

    @Test
    fun progressStuckAtZero_followsTheFinger_pastTheSlop() {
        val p = SettingsBackProgress(rangePx = 600f, slopPx = 20f)
        p.onEvent(0f, 1060f)
        assertEquals(0f, p.onEvent(0f, 1050f), 1e-4f) // inside the slop
        assertEquals(0.5f, p.settle(0f, 740f), 1e-4f) // 320 px - 20 px slop over 600
        assertEquals(1f, p.settle(0f, 100f), 1e-4f)
        assertTrue(p.tracked)
        assertFalse(p.followingSystem)
    }

    @Test
    fun fold8Recording_aStrayFirstValueThenZeros_followsTheFinger() {
        val p = SettingsBackProgress(rangePx = 600f)
        assertEquals(0f, p.onEvent(0.07f, 10f), 0f)
        assertEquals(0.5f, p.settle(0f, 310f), 1e-4f)
        assertFalse(p.followingSystem)
    }

    @Test
    fun systemProgressThatStops_handsBackToTheFinger() {
        val p = SettingsBackProgress(rangePx = 600f)
        p.onEvent(0f, 0f)
        p.onEvent(0.1f, 60f)
        p.onEvent(0.1f, 60f)
        assertTrue(p.followingSystem)
        repeat(SettingsBackProgress.ZERO_STREAK) { p.onEvent(0f, 300f) }
        assertFalse(p.followingSystem)
        assertEquals(0.5f, p.settle(0f, 300f), 1e-4f)
    }

    @Test
    fun noMovementAtAll_isNotTracked_soTheReleasePlaysTheShrink() {
        val p = SettingsBackProgress(rangePx = 600f)
        repeat(10) { p.onEvent(0f, 0f) }
        assertEquals(0f, p.value, 1e-4f)
        assertFalse(p.tracked)
        // No events at all (the back key, or no progress sent).
        assertFalse(SettingsBackProgress(rangePx = 600f).tracked)
    }

    @Test
    fun theFingerComingBack_stillCountsAsTracked() {
        val p = SettingsBackProgress(rangePx = 600f)
        p.onEvent(0f, 0f)
        p.settle(0f, 300f)
        assertEquals(0f, p.settle(0f, 0f), 1e-4f)
        assertTrue(p.tracked)
    }

    @Test
    fun nanValues_areIgnored() {
        val p = SettingsBackProgress(rangePx = 600f)
        assertEquals(0f, p.onEvent(0f, Float.NaN), 1e-4f)
        assertEquals(0f, p.onEvent(Float.NaN, Float.NaN), 1e-4f)
        assertFalse(p.tracked)
    }
}
