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
package dev.dawnofwar911.enhancedglance.launcher

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The GlanceSettings lines of the debug report: shape, ring limit, restore, and no values beyond ids. */
class GlanceSettingsLogTest {
    private val sunk = mutableListOf<String>()
    private var persisted: List<String> = emptyList()

    @Before fun setUp() {
        GlanceSettingsLog.clear()
        GlanceSettingsLog.clock = { 0L }
        GlanceSettingsLog.sink = { sunk += it }
        GlanceSettingsLog.persist = { persisted = it }
    }

    @After fun tearDown() {
        GlanceSettingsLog.clear()
        GlanceSettingsLog.sink = {}
        GlanceSettingsLog.persist = {}
        GlanceSettingsLog.clock = { System.currentTimeMillis() }
    }

    @Test fun lines() {
        GlanceSettingsLog.call("setSetting", 10234, "dev.dawnofwar911.foldlauncher", 12, "ok", 5)
        GlanceSettingsLog.refused("getSettings", 10999, arrayOf("com.example.other"), "not_origami_package", 1)
        GlanceSettingsLog.broadcast(5, sent = true)
        GlanceSettingsLog.hosted(true, plate = true, plateFrosted = true, backing = GlanceHostRule.Backing.HOST_PLATE)
        val l = GlanceSettingsLog.lines()
        assertEquals(4, l.size)
        assertTrue(l[0], l[0].endsWith("call setSetting uid=10234 pkg=dev.dawnofwar911.foldlauncher 12ms result=ok rev=5"))
        assertTrue(l[1], l[1].endsWith("refused getSettings uid=10999 pkgs=com.example.other reason=not_origami_package 1ms"))
        assertTrue(l[2], l[2].endsWith("broadcast GLANCE_SETTINGS_CHANGED rev=5 sent"))
        assertTrue(l[3], l[3].endsWith("hosted=true plate=true frosted=true backing=host_plate"))
        assertEquals(4, sunk.size)
        assertEquals(l, persisted)
    }

    @Test fun ringKeepsTheLast() {
        GlanceSettingsLog.restore(List(70) { "old $it" })
        repeat(30) { GlanceSettingsLog.note("new $it") }
        val l = GlanceSettingsLog.lines()
        assertEquals(GlanceSettingsLog.MAX_LINES, l.size)
        assertEquals("old 20", l.first())
        assertTrue(l.last().endsWith("new 29"))
    }

    @Test fun restoreGoesBeforeThisProcess() {
        GlanceSettingsLog.note("mine")
        GlanceSettingsLog.restore(listOf("earlier"))
        assertEquals("earlier", GlanceSettingsLog.lines().first())
        assertTrue(GlanceSettingsLog.lines().last().endsWith("mine"))
    }

    @Test fun resultWords() {
        assertEquals("null", GlanceSettingsLog.resultOf(null, "ok", "error"))
        assertEquals("ok", GlanceSettingsLog.resultOf(mapOf("ok" to true), "ok", "error"))
        assertEquals("ok", GlanceSettingsLog.resultOf(mapOf("revision" to 3L), "ok", "error"))
        assertEquals("ok=false error=bad_value", GlanceSettingsLog.resultOf(mapOf("ok" to false, "error" to "bad_value"), "ok", "error"))
    }
}
