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

/** Developer options appear after seven quick taps on the version (About & troubleshooting). */
class VersionTapsTest {

    @Test
    fun `seven quick taps show developer options`() {
        val taps = VersionTaps()
        val left = (0 until 7).map { taps.tap(1_000L + it * 300L) }
        assertEquals(listOf(6, 5, 4, 3, 2, 1, 0), left)
    }

    @Test
    fun `a slow tap starts the count again`() {
        val taps = VersionTaps()
        repeat(5) { taps.tap(1_000L + it * 300L) }
        assertEquals(6, taps.tap(10_000L))
    }

    @Test
    fun `the count starts again after showing`() {
        val taps = VersionTaps(needed = 2)
        assertEquals(1, taps.tap(0L))
        assertEquals(0, taps.tap(100L))
        assertEquals(1, taps.tap(200L))
    }

    @Test
    fun `only the last few taps get a hint`() {
        assertFalse(VersionTaps.hint(6))
        assertFalse(VersionTaps.hint(4))
        assertTrue(VersionTaps.hint(3))
        assertTrue(VersionTaps.hint(1))
        assertFalse(VersionTaps.hint(0))
    }

    @Test
    fun `already enabled is said once, not stacked behind the message on screen`() {
        // Nothing shown yet (unlocked before this visit): the first tap says it.
        assertTrue(VersionTaps.sayAlready(now = 5_000L, lastMessageAt = null))
        // "Developer options enabled" at 5 s: taps while it is on screen are ignored.
        assertFalse(VersionTaps.sayAlready(now = 5_300L, lastMessageAt = 5_000L))
        assertFalse(VersionTaps.sayAlready(now = 5_000L + VersionTaps.MESSAGE_MS, lastMessageAt = 5_000L))
        // Once it has gone, the next tap says "already enabled" once.
        assertTrue(VersionTaps.sayAlready(now = 5_001L + VersionTaps.MESSAGE_MS, lastMessageAt = 5_000L))
    }
}
