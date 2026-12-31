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

import dev.dawnofwar911.core.protocol.GlanceWide as Wire
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Modifier

/**
 * Double frost (Origami's follow-up of 31 Dec 2026): while Origami hosts this app with its plate
 * on, Origami's plate is the one backing and its cards the one blur, so nothing this app sends
 * carries a plate, blur or scrim of its own. Checks the rule and the real payload: the wide layouts
 * and every card's wide map built from the glance-wide fixtures, and every card Bundle key.
 */
class GlanceHostedBackingTest {

    @Test fun backingRule() {
        assertEquals(GlanceHostRule.Backing.WIDGET, GlanceHostRule.backing(hosted = false, plate = true))
        assertEquals(GlanceHostRule.Backing.WIDGET, GlanceHostRule.backing(hosted = false, plate = null))
        assertEquals(GlanceHostRule.Backing.HOST_PLATE, GlanceHostRule.backing(hosted = true, plate = true))
        assertEquals(GlanceHostRule.Backing.NONE, GlanceHostRule.backing(hosted = true, plate = false))
        // An older Origami (no hostSettings): still none of ours while hosted.
        assertEquals(GlanceHostRule.Backing.NONE, GlanceHostRule.backing(hosted = true, plate = null))
        assertTrue(GlanceHostRule.drawsOwnBacking(GlanceHostRule.Backing.WIDGET))
        assertFalse(GlanceHostRule.drawsOwnBacking(GlanceHostRule.Backing.HOST_PLATE))
        assertFalse(GlanceHostRule.drawsOwnBacking(GlanceHostRule.Backing.NONE))
    }

    @Test fun widePayloadCarriesNoBackingOfOurs() {
        val settings = listOf(Wire.LAYOUT_CARD, Wire.LAYOUT_TILES, Wire.LAYOUT_DASHBOARD).flatMap { layout ->
            listOf(Wire.TILES_NEXT, Wire.TILES_PINNED).map { GlanceWideWire.Settings(layout, it, setOf("WeatherProvider")) }
        }
        var maps = 0
        listOf("01-tiles-next.json", "02-dashboard.json", "03-tiles-pinned.json", "04-card-full.json").forEach { name ->
            val fixture = GlanceWideFixtures.load(name)
            @Suppress("UNCHECKED_CAST")
            val space = GlanceWideWire.parseSpace(fixture["space"] as Map<String, Any?>) ?: return@forEach
            settings.forEach { s ->
                GlanceWideWire.feedWide(space, GlanceWideWire.layouts(space, s))?.let { assertNoBacking("$name feed", it); maps++ }
            }
            @Suppress("UNCHECKED_CAST")
            val targets = (fixture["feed"] as Map<String, Any?>)["targets"] as List<Map<String, Any?>>
            targets.forEach { t ->
                @Suppress("UNCHECKED_CAST")
                val raw = (t[Wire.KEY_WIDE] as? Map<String, Any?>)?.get(Wire.KEY_DETAIL) as? Map<String, Any?>
                val detail = raw?.let { GlanceWideFixtures.detail(it) }
                val card = GlanceWideWire.Card(t["id"].toString(), "WeatherProvider", detail)
                settings.forEach { s -> GlanceWideWire.targetWide(card, s)?.let { assertNoBacking("$name ${t["id"]}", it); maps++ } }
            }
        }
        assertTrue("maps: $maps", maps > 20)
    }

    @Test fun cardBundleKeysCarryNoBacking() {
        val keys = GlanceBundles::class.java.declaredFields
            .filter { Modifier.isStatic(it.modifiers) && it.type == String::class.java && it.name.startsWith("KEY_") }
            .map { it.isAccessible = true; it.get(null) as String }
        assertTrue("keys: ${keys.size}", keys.size > 10)
        keys.forEach { assertFalse("card Bundle key $it", it in GlanceHostRule.HOSTED_BACKING_KEYS) }
    }

    private fun assertNoBacking(label: String, value: Any?, path: String = "") {
        when (value) {
            is Map<*, *> -> value.forEach { (k, v) ->
                assertFalse("$label: $path.$k is a backing", k in GlanceHostRule.HOSTED_BACKING_KEYS)
                assertNoBacking(label, v, "$path.$k")
            }
            is List<*> -> value.forEachIndexed { i, v -> assertNoBacking(label, v, "$path[$i]") }
        }
    }
}
