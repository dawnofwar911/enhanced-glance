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
package dev.dawnofwar911.enhancedglance.energy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GridCarbonTest {
    private val t0 = EnergyRates.parseInstant("2026-12-30T10:30Z")!!
    private val half = 30 * 60_000L

    // Shaped like GET /regional/intensity/<from>/fw24h/postcode/<outward>, trimmed
    private val regional = """
        {"data":{"regionid":10,"dnoregion":"UKPN East","shortname":"East England","postcode":"XX1","data":[
         {"from":"2026-12-30T10:30Z","to":"2026-12-30T11:00Z","intensity":{"forecast":67,"index":"low"},"generationmix":[]},
         {"from":"2026-12-30T11:00Z","to":"2026-12-30T11:30Z","intensity":{"forecast":49,"index":"low"},"generationmix":[]},
         {"from":"2026-12-30T11:30Z","to":"2026-12-30T12:00Z","intensity":{"forecast":34,"index":"very low"},"generationmix":[]},
         {"from":"2026-12-30T12:00Z","to":"2026-12-30T12:30Z","intensity":{"forecast":39,"index":"low"},"generationmix":[]},
         {"from":"2026-12-30T12:30Z","to":"2026-12-30T13:00Z","intensity":{"forecast":190,"index":"high"},"generationmix":[]},
         {"from":"2026-12-30T13:00Z","to":"2026-12-30T13:30Z","intensity":{"forecast":260,"index":"very high"},"generationmix":[]}
        ]}}
    """.trimIndent()

    private val national = """
        {"data":[
         {"from":"2026-12-30T10:30Z","to":"2026-12-30T11:00Z","intensity":{"forecast":250,"actual":null,"index":"high"}},
         {"from":"2026-12-30T11:00Z","to":"2026-12-30T11:30Z","intensity":{"forecast":120,"actual":null,"index":"moderate"}}
        ]}
    """.trimIndent()

    @Test fun parsesRegional() {
        val f = GridCarbon.parse(regional)
        assertEquals("East England", f.region)
        assertEquals(6, f.slots.size)
        assertEquals(t0, f.slots[0].from)
        assertEquals(GridCarbon.Index.VERY_LOW, f.slots[2].index)
    }

    @Test fun parsesNational() {
        val f = GridCarbon.parse(national)
        assertNull(f.region)
        assertEquals(2, f.slots.size)
        assertTrue(GridCarbon.isHigh(GridCarbon.current(f.slots, t0 + 60_000L)))
        assertEquals(t0 + half, GridCarbon.greenerFrom(f.slots, t0 + 60_000L))
    }

    @Test fun greenestWindow() {
        val slots = GridCarbon.parse(regional).slots
        val w = GridCarbon.greenest(slots, 1f, t0, Long.MAX_VALUE)!!
        assertEquals(t0 + 2 * half, w.from) // 34 + 39
        assertEquals(t0 + 4 * half, w.to)
        assertEquals(37, w.averageGrams)
    }

    @Test fun outwardCodes() {
        assertEquals("HP18", GridCarbon.outwardCode("hp18 0ng"))
        assertEquals("SW1A", GridCarbon.outwardCode("SW1A 1AA"))
        assertEquals("M1", GridCarbon.outwardCode("m1"))
        assertEquals("EC1A", GridCarbon.outwardCode("EC1A1BB"))
        assertNull(GridCarbon.outwardCode("75001"))
        assertNull(GridCarbon.outwardCode("../x"))
        assertNull(GridCarbon.outwardCode(""))
    }

    @Test fun urls() {
        assertEquals(
            "https://api.carbonintensity.org.uk/regional/intensity/2026-12-30T10:30Z/fw24h/postcode/HP18",
            GridCarbon.url("HP18", t0 + 10 * 60_000L),
        )
        assertEquals("https://api.carbonintensity.org.uk/intensity/2026-12-30T10:00Z/fw24h", GridCarbon.url(null, t0 - 60_000L))
    }

    @Test fun greatBritainOnly() {
        assertTrue(GridCarbon.inGreatBritain(51.5, -0.1)) // London
        assertTrue(GridCarbon.inGreatBritain(57.1, -2.1)) // Aberdeen
        assertFalse(GridCarbon.inGreatBritain(54.6, -5.9)) // Belfast
        assertFalse(GridCarbon.inGreatBritain(48.85, 2.35)) // Paris
    }
}
