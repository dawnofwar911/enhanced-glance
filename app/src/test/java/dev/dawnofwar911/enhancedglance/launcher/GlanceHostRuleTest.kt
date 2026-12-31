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

import dev.dawnofwar911.enhancedglance.SettingsSearch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** glance-wide v1, section 3: "hosted by Origami" and the widget-only options it hides. */
class GlanceHostRuleTest {

    @Suppress("UNCHECKED_CAST")
    private val reply = GlanceWideFixtures.load("host-info.json")["host"] as Map<String, Any?>

    @Test fun hostInfoFixture() {
        assertTrue(GlanceHostRule.hosted(true, reply))
        assertTrue(GlanceHostRule.wideAllowed(true, reply))
        // Origami not home, no answer, another version, hosting off: not hosted.
        assertFalse(GlanceHostRule.hosted(false, reply))
        assertFalse(GlanceHostRule.hosted(true, null))
        assertFalse(GlanceHostRule.hosted(true, reply + ("version" to 2)))
        assertFalse(GlanceHostRule.hosted(true, reply + ("hosting" to false)))
        assertFalse(GlanceHostRule.hosted(true, reply + ("hosting" to "true")))
        assertFalse(GlanceHostRule.wideAllowed(true, reply + ("wideAllowed" to false)))
        assertFalse(GlanceHostRule.wideAllowed(false, reply))
    }

    @Test fun widgetOptions() {
        assertEquals(GlanceHostRule.WidgetOptions.SHOWN, GlanceHostRule.widgetOptions(false, 0))
        assertEquals(GlanceHostRule.WidgetOptions.SHOWN, GlanceHostRule.widgetOptions(false, 2))
        assertEquals(GlanceHostRule.WidgetOptions.HIDDEN, GlanceHostRule.widgetOptions(true, 0))
        assertEquals(GlanceHostRule.WidgetOptions.GROUPED, GlanceHostRule.widgetOptions(true, 1))
    }

    @Test fun searchHidesTheWidgetOnlyOptions() {
        val ids = SettingsSearch.OPTIONS.map { it.id }.toSet()
        // Every id in the contract's list is a real search entry.
        assertTrue(GlanceHostRule.WIDGET_ONLY_OPTIONS.all { it in ids })
        val hidden = SettingsSearch.OPTIONS.filterNot { GlanceHostRule.searchable(it.id, GlanceHostRule.WidgetOptions.HIDDEN) }.map { it.id }.toSet()
        assertEquals(GlanceHostRule.WIDGET_ONLY_OPTIONS, hidden)
        // What decides WHAT stays.
        listOf("wide_layout", "wide_tiles", "wide_pinned", "colours", "show_date").forEach {
            assertTrue(it, GlanceHostRule.searchable(it, GlanceHostRule.WidgetOptions.HIDDEN))
        }
        assertTrue(SettingsSearch.OPTIONS.all { GlanceHostRule.searchable(it.id, GlanceHostRule.WidgetOptions.GROUPED) })
    }
}
