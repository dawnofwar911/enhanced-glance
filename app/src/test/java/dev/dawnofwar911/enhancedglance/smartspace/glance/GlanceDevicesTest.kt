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

import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceDevices.Device
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceDevices.Kind
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceDevices.Reason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlanceDevicesTest {
    private val now = 1_000_000_000L

    @Test fun kinds() {
        assertEquals(Kind.EARBUDS, GlanceDevices.kindOf(null, null, audioProfile = true))
        assertEquals(Kind.WATCH, GlanceDevices.kindOf(0x0700, 0x0704, audioProfile = false))
        assertEquals(Kind.EARBUDS, GlanceDevices.kindOf(0x0400, 0x0418, audioProfile = false))
        assertEquals(Kind.OTHER, GlanceDevices.kindOf(0x0100, 0x010C, audioProfile = false))
    }

    @Test fun connectedCardForAMinuteThenOnlyWhenLow() {
        var d = GlanceDevices.connected(emptyMap(), Device("A", "Buds", Kind.EARBUDS, now, -1))
        // second profile for the same buds keeps the first time
        d = GlanceDevices.connected(d, Device("A", "Buds", Kind.EARBUDS, now + 5_000, 80))
        assertEquals(now, d.getValue("A").connectedAt)
        assertEquals(80, d.getValue("A").level)
        assertEquals(listOf(Reason.CONNECTED), GlanceDevices.cards(d.values, now + 10_000, 20, watches = true).map { it.reason })
        assertTrue(GlanceDevices.cards(d.values, now + 61_000, 20, watches = true).isEmpty())
        d = GlanceDevices.level(d, "A", 15)
        assertEquals(listOf(Reason.LOW), GlanceDevices.cards(d.values, now + 61_000, 20, watches = true).map { it.reason })
        // nudge off
        assertTrue(GlanceDevices.cards(d.values, now + 61_000, 0, watches = true).isEmpty())
        d = GlanceDevices.disconnected(d, "A")
        assertTrue(d.isEmpty())
    }

    @Test fun watchesLowFirstAndOptional() {
        var d = GlanceDevices.connected(emptyMap(), Device("W", "Watch", Kind.WATCH, 0, 12))
        d = GlanceDevices.connected(d, Device("B", "Buds", Kind.EARBUDS, now, 90))
        val cards = GlanceDevices.cards(d.values, now + 1_000, 20, watches = true)
        assertEquals(listOf("W", "B"), cards.map { it.device.address })
        assertEquals(listOf("B"), GlanceDevices.cards(d.values, now + 1_000, 20, watches = false).map { it.device.address })
        assertEquals(now + GlanceDevices.CONNECTED_MS, GlanceDevices.nextChange(d.values, now + 1_000))
        // unknown level ignored by level()
        assertEquals(d, GlanceDevices.level(d, "W", -1))
    }
}
