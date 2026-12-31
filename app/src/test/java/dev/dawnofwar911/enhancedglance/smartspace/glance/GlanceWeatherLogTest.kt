/*
 * Copyright (c) 2026 dawnofwar911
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

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The weather lines of the debug report: repeats collapse, the ring is capped, restore keeps order. */
class GlanceWeatherLogTest {
    private val sunk = mutableListOf<String>()
    private var persisted: List<String> = emptyList()

    @Before fun setUp() {
        GlanceWeatherLog.clear()
        GlanceWeatherLog.clock = { 0L }
        GlanceWeatherLog.sink = { sunk += it }
        GlanceWeatherLog.persist = { persisted = it }
    }

    @After fun tearDown() {
        GlanceWeatherLog.clear()
        GlanceWeatherLog.sink = {}
        GlanceWeatherLog.persist = {}
        GlanceWeatherLog.clock = { System.currentTimeMillis() }
    }

    @Test fun repeatsCollapseByKey() {
        GlanceWeatherLog.add("redraw reading 1 min old", key = "a")
        GlanceWeatherLog.add("redraw reading 2 min old", key = "a")
        GlanceWeatherLog.add("redraw reading 3 min old", key = "a")
        GlanceWeatherLog.add("refresh fetch failed", key = "b")
        val l = GlanceWeatherLog.lines()
        assertEquals(2, l.size)
        assertTrue(l[0], l[0].endsWith("redraw reading 3 min old (x3)"))
        assertTrue(l[1], l[1].endsWith("refresh fetch failed"))
        assertEquals(listOf("redraw reading 1 min old", "refresh fetch failed"), sunk)
        assertEquals(l, persisted)
    }

    @Test fun ringIsCappedAndRestoreGoesFirst() {
        repeat(GlanceWeatherLog.MAX_LINES + 5) { GlanceWeatherLog.add("line $it") }
        assertEquals(GlanceWeatherLog.MAX_LINES, GlanceWeatherLog.lines().size)
        GlanceWeatherLog.clear()
        GlanceWeatherLog.add("own")
        GlanceWeatherLog.restore(listOf("old 1", "", "old 2"))
        val l = GlanceWeatherLog.lines()
        assertEquals("old 1", l[0])
        assertEquals("old 2", l[1])
        assertTrue(l[2].endsWith("own"))
    }
}
