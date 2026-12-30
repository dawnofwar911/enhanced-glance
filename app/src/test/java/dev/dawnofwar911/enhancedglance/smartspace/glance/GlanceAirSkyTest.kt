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

import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceAirSky.Level
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceAirSky.Pollen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GlanceAirSkyTest {
    private val day = 1_798_588_800_000L // 2026-12-30T00:00Z
    private val h = 3_600_000L

    /** 24 hours from [day]: UV rising to 7 at 13:00, grass pollen up to 60, birch 20, others null. */
    private val air: String = run {
        val times = (0 until 24).map { (day + it * h) / 1000 }
        val uv = (0 until 24).map { hr -> if (hr in 9..16) 7.0 - kotlin.math.abs(13 - hr) * 1.5 else 0.0 }
        val grass = (0 until 24).map { hr -> if (hr in 10..18) 60.0 else 2.0 }
        val birch = (0 until 24).map { 20.0 }
        """{"hourly":{"time":$times,"uv_index":$uv,"grass_pollen":$grass,"birch_pollen":$birch,
           "alder_pollen":[${(0 until 24).joinToString(",") { "null" }}]}}"""
    }

    @Test fun uvAboveThreshold() {
        val hours = GlanceAirSky.parseAir(air)
        val uv = GlanceAirSky.uvToday(hours, 6.0, day, day + 24 * h)!!
        assertEquals(7.0, uv.max, 1e-9)
        assertEquals(day + 13 * h, uv.peakAt)
        assertEquals(day + 13 * h, uv.from) // only 13:00 reaches 6 (12:00 and 14:00 are 5.5)
        assertEquals(day + 14 * h, uv.until)
        assertNull(GlanceAirSky.uvToday(hours, 8.0, day, day + 24 * h))
        assertEquals(GlanceAirSky.UvBand.HIGH, GlanceAirSky.uvBand(7.0))
        assertEquals(GlanceAirSky.UvBand.EXTREME, GlanceAirSky.uvBand(11.0))
    }

    @Test fun pollenLevels() {
        val hours = GlanceAirSky.parseAir(air)
        val high = GlanceAirSky.pollenToday(hours, Level.HIGH, day, day + 24 * h)
        assertEquals(listOf(Pollen.GRASS), high.map { it.pollen })
        assertEquals(Level.HIGH, high[0].level)
        val moderate = GlanceAirSky.pollenToday(hours, Level.MODERATE, day, day + 24 * h)
        assertEquals(listOf(Pollen.GRASS, Pollen.BIRCH), moderate.map { it.pollen })
        assertEquals(Level.VERY_HIGH, GlanceAirSky.level(Pollen.GRASS, 250.0))
        assertEquals(Level.LOW, GlanceAirSky.level(Pollen.BIRCH, 10.0))
    }

    @Test fun sunAndGoldenHour() {
        val json = """{"daily":{"time":[1798588800,1798675200],"sunrise":[1798617966,1798704365],"sunset":[1798646396,1798732854]}}"""
        val suns = GlanceAirSky.parseSun(json)
        assertEquals(2, suns.size)
        val sun = GlanceAirSky.sunFor(suns, day + 12 * h)!!
        assertEquals(1_798_646_396_000L, sun.sunset)
        assertTrue(GlanceAirSky.goldenShowing(sun, sun.sunset - 30 * 60_000L))
        assertFalse(GlanceAirSky.goldenShowing(sun, sun.sunset - 2 * h))
        assertFalse(GlanceAirSky.goldenShowing(sun, sun.sunset + 60_000L))
    }
}
