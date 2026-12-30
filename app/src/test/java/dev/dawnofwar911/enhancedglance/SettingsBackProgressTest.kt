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

/** The progress predictive back follows: the system's, else the finger's travel, else none (fallback). */
class SettingsBackProgressTest {

    @Test
    fun systemProgress_isFollowedAsIs() {
        val p = SettingsBackProgress(rangePx = 600f)
        assertEquals(0f, p.onEvent(0f, 1000f), 1e-4f)
        assertEquals(0.3f, p.onEvent(0.3f, 900f), 1e-4f)
        assertEquals(0.6f, p.onEvent(0.6f, 800f), 1e-4f)
        assertTrue(p.tracked)
    }

    @Test
    fun progressStuckAtZero_followsTheFinger() {
        // One UI sending events with progress 0: the finger's travel from the first event counts.
        val p = SettingsBackProgress(rangePx = 600f)
        assertEquals(0f, p.onEvent(0f, 1060f), 1e-4f)
        assertEquals(0.5f, p.onEvent(0f, 760f), 1e-4f)
        assertEquals(1f, p.onEvent(0f, 100f), 1e-4f)
        assertTrue(p.tracked)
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
        p.onEvent(0f, 300f)
        assertEquals(0f, p.onEvent(0f, 0f), 1e-4f)
        assertTrue(p.tracked)
    }

    @Test
    fun nanTouch_isIgnored() {
        val p = SettingsBackProgress(rangePx = 600f)
        assertEquals(0f, p.onEvent(0f, Float.NaN), 1e-4f)
        assertFalse(p.tracked)
    }
}
