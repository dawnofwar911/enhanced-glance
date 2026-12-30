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

package dev.dawnofwar911.enhancedglance.widget

import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide.ChartKind
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWideChartModel
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWideChartModel.Tone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The chart panels' sums: bar heights, colour bands, label groups, the UV scale, the day's timeline and the ring. */
class GlanceWideChartModelTest {

    private fun bars(values: List<Float>, kind: ChartKind = ChartKind.LEVEL_BARS, labels: Map<Int, String> = emptyMap()) =
        GlanceWide.ChartData(kind = kind, values = values, labels = labels, highlight = 2..5, marker = 0, low = 12f, high = 25f)

    @Test
    fun `bars scale from the baseline to a little over the highest, never below a stub`() {
        assertEquals(1000, GlanceWideChartModel.barLevel(10f, 0f, 10f))
        assertEquals(500, GlanceWideChartModel.barLevel(5f, 0f, 10f))
        assertEquals(GlanceWideChartModel.MIN_BAR, GlanceWideChartModel.barLevel(0f, 0f, 10f))
        assertEquals(GlanceWideChartModel.MIN_BAR, GlanceWideChartModel.barLevel(-3f, 0f, 10f))
        assertEquals(1000, GlanceWideChartModel.barLevel(99f, 0f, 10f))
        assertEquals(GlanceWideChartModel.MIN_BAR, GlanceWideChartModel.barLevel(4f, 5f, 5f))
        // No max given: 5% headroom over the highest value.
        assertEquals(21f, GlanceWideChartModel.top(bars(listOf(10f, 20f))), 0.001f)
        // Negative prices: the baseline is the lowest, so they still draw.
        assertEquals(-2f + 22f * 1.05f, GlanceWideChartModel.top(bars(listOf(-2f, 20f)).copy(min = -2f)), 0.001f)
        // Rain: an explicit top.
        assertEquals(1f, GlanceWideChartModel.top(bars(listOf(0f, 0.2f), ChartKind.BARS).copy(max = 1f)), 0.001f)
        // All zero: still a range.
        assertEquals(1f, GlanceWideChartModel.top(bars(listOf(0f, 0f))), 0.001f)
    }

    @Test
    fun `price and carbon bars are green when cheap, red at the peak, blue below zero, rain blue when wet`() {
        assertEquals(Tone.BLUE, GlanceWideChartModel.barTone(ChartKind.LEVEL_BARS, -1.5f, 12f, 25f))
        assertEquals(Tone.GREEN, GlanceWideChartModel.barTone(ChartKind.LEVEL_BARS, 12f, 12f, 25f))
        assertEquals(Tone.ORANGE, GlanceWideChartModel.barTone(ChartKind.LEVEL_BARS, 18f, 12f, 25f))
        assertEquals(Tone.RED, GlanceWideChartModel.barTone(ChartKind.LEVEL_BARS, 25f, 12f, 25f))
        assertEquals(Tone.ORANGE, GlanceWideChartModel.barTone(ChartKind.LEVEL_BARS, 30f, null, null))
        assertEquals(Tone.BLUE, GlanceWideChartModel.barTone(ChartKind.BARS, 0.3f, null, null))
        assertEquals(Tone.DIM, GlanceWideChartModel.barTone(ChartKind.BARS, 0f, null, null))
    }

    @Test
    fun `colours are deeper over a light wallpaper and dim is the text colour faded`() {
        for (tone in Tone.values().filter { it != Tone.DIM }) {
            assertNotEquals(GlanceWideChartModel.colour(tone, false, 0), GlanceWideChartModel.colour(tone, true, 0))
            assertEquals(0xFF, GlanceWideChartModel.colour(tone, true, 0) ushr 24)
        }
        assertEquals(0x46FFFFFF, GlanceWideChartModel.colour(Tone.DIM, false, 0xFFFFFFFF.toInt()))
    }

    @Test
    fun `bars group evenly under their labels, the last group padded`() {
        // A day of half hours, a label every 4 hours: 6 groups of 8.
        val day = GlanceWideChartModel.groups(48, (0 until 48 step 8).associateWith { "t$it" })
        assertEquals(6, day.size)
        assertEquals(listOf(0, 8, 16, 24, 32, 40), day.map { it.start })
        assertEquals(setOf(8), day.map { it.size }.toSet())
        assertEquals("t40", day.last().label)
        // Rain: 9 quarters, labels at now, +1 h, +2 h: the last group holds one bar padded to 4.
        val rain = GlanceWideChartModel.groups(9, mapOf(0 to "Now", 4 to "+1 h", 8 to "+2 h"))
        assertEquals(listOf(4, 4, 1), rain.map { it.count })
        assertEquals(setOf(4), rain.map { it.size }.toSet())
        // Compact: labels beyond the bars are dropped.
        assertEquals(3, GlanceWideChartModel.groups(24, (0 until 48 step 8).associateWith { "t$it" }).size)
        // Uneven or missing labels: one group.
        assertEquals(listOf(GlanceWideChartModel.Group(0, 10, 10, null)), GlanceWideChartModel.groups(10, emptyMap()))
        assertEquals(1, GlanceWideChartModel.groups(10, mapOf(0 to "a", 3 to "b", 7 to "c")).size)
        assertEquals(1, GlanceWideChartModel.groups(10, mapOf(2 to "a", 4 to "b")).size)
        assertEquals(emptyList<GlanceWideChartModel.Group>(), GlanceWideChartModel.groups(0, emptyMap()))
    }

    @Test
    fun `a compact panel keeps the first bars and what falls inside them`() {
        val chart = bars((0 until 48).map { it.toFloat() }, labels = mapOf(0 to "a", 24 to "b", 40 to "c")).copy(highlight = 20..30)
        val cut = GlanceWideChartModel.capped(chart, 24)
        assertEquals(24, cut.values.size)
        assertEquals(setOf(0), cut.labels.keys)
        assertEquals(20..23, cut.highlight)
        assertEquals(0, cut.marker)
        assertNull(GlanceWideChartModel.capped(chart.copy(highlight = 30..33), 24).highlight)
        assertNull(GlanceWideChartModel.capped(chart.copy(marker = 30), 24).marker)
        // Short enough already, or not bars: unchanged.
        assertEquals(chart, GlanceWideChartModel.capped(chart, 48))
        val uv = GlanceWide.ChartData(kind = ChartKind.SCALE, values = listOf(6f), max = 11f)
        assertEquals(uv, GlanceWideChartModel.capped(uv, 1))
    }

    @Test
    fun `the UV scale has a cell per step with the WHO bands and today's value pointed at`() {
        val uv = GlanceWide.ChartData(kind = ChartKind.SCALE, values = listOf(6f), low = 3f, high = 8f, min = 0f, max = 11f)
        assertEquals(12, GlanceWideChartModel.scaleCells(uv))
        assertEquals(6, GlanceWideChartModel.scaleIndex(uv, 6.7f))
        assertEquals(11, GlanceWideChartModel.scaleIndex(uv, 14f))
        assertEquals(0, GlanceWideChartModel.scaleIndex(uv, -1f))
        val bands = (0 until 12).map { GlanceWideChartModel.scaleTone(it, uv) }
        assertEquals(
            listOf(Tone.GREEN, Tone.GREEN, Tone.GREEN, Tone.YELLOW, Tone.YELLOW, Tone.YELLOW, Tone.ORANGE, Tone.ORANGE, Tone.RED, Tone.RED, Tone.RED, Tone.VIOLET),
            bands,
        )
    }

    @Test
    fun `golden hour's timeline and the battery ring`() {
        val day = GlanceWide.ChartData(kind = ChartKind.ARC, values = listOf(0.9f, 0.5f), min = 0f, max = 1f)
        assertEquals(900 to 500, GlanceWideChartModel.timeline(day))
        assertEquals(1000 to 0, GlanceWideChartModel.timeline(day.copy(values = listOf(1.4f, -0.2f))))
        assertNull(GlanceWideChartModel.timeline(day.copy(values = listOf(0.9f))))
        val ring = GlanceWide.ChartData(kind = ChartKind.RING, values = listOf(64.7f))
        assertEquals(64, GlanceWideChartModel.ringPercent(ring))
        assertEquals(100, GlanceWideChartModel.ringPercent(ring.copy(values = listOf(130f))))
    }

    @Test
    fun `a chart panel is cut to the room it has`() {
        val stats = listOf(GlanceWide.Stat("21p"), GlanceWide.Stat("02:00"), GlanceWide.Stat("x"))
        val prices = GlanceWide.Detail.Chart(bars((0 until 48).map { it.toFloat() }), stats = stats)
        val full = GlanceWide.capped(prices, GlanceWide.ROOM_FULL) as GlanceWide.Detail.Chart
        assertEquals(48, full.chart.values.size)
        assertEquals(2, full.stats.size)
        val compact = GlanceWide.capped(prices, GlanceWide.ROOM_COMPACT) as GlanceWide.Detail.Chart
        assertEquals(24, compact.chart.values.size)
        assertEquals(0, compact.stats.size)
        // The ring keeps its figures beside it: one fewer than a row of figures.
        val battery = GlanceWide.Detail.Chart(GlanceWide.ChartData(kind = ChartKind.RING, values = listOf(64f)), stats = stats + stats)
        assertEquals(3, (GlanceWide.capped(battery, GlanceWide.ROOM_FULL) as GlanceWide.Detail.Chart).stats.size)
        assertEquals(2, (GlanceWide.capped(battery, GlanceWide.ROOM_COMPACT) as GlanceWide.Detail.Chart).stats.size)
        // UV: one value is enough; bars need two.
        assertEquals(1, (GlanceWide.capped(GlanceWide.Detail.Chart(GlanceWide.ChartData(kind = ChartKind.SCALE, values = listOf(6f), max = 11f)), GlanceWide.ROOM_FULL) as GlanceWide.Detail.Chart).chart.values.size)
        assertNull(GlanceWide.capped(GlanceWide.Detail.Chart(bars(listOf(1f))), GlanceWide.ROOM_FULL))
    }
}
