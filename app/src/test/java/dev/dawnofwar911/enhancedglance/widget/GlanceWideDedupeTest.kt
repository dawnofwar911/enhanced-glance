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
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide.Detail
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide.Row
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide.Stat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** A wide panel leaves out what its card already says (GlanceWide.dedupe), for every panel type. */
class GlanceWideDedupeTest {

    // The weather warning as Alex saw it on 31 Dec 2026: the panel repeated the area, the start and the level.
    private val title = "Yellow warning · Snow from Fri 3:00 am"
    private val subtitle = "London & South East England"

    @Test fun `normalising ignores case, punctuation and accents`() {
        assertEquals("yellow warning snow", GlanceWide.normalised("Yellow warning · Snow"))
        assertEquals("london south east england", GlanceWide.normalised("London & South-East  England!"))
        assertEquals("munchen cafe", GlanceWide.normalised("München Café"))
        assertEquals("", GlanceWide.normalised(null))
    }

    @Test fun `a line repeats when it is the title, the subtitle or inside them, whole words only`() {
        val shown = listOf<CharSequence?>(title, subtitle)
        assertTrue(GlanceWide.repeats("YELLOW WARNING – SNOW", shown))
        assertTrue(GlanceWide.repeats("london & south east england", shown))
        assertTrue(GlanceWide.repeats("Fri 3:00 am", shown))
        // Across the title and the subtitle in a row.
        assertTrue(GlanceWide.repeats("Fri 3:00 am London", shown))
        // More than the card says is not a repeat.
        assertFalse(GlanceWide.repeats("Fri 3:00 pm", shown))
        assertFalse(GlanceWide.repeats("London & South East England: Kent, Surrey", shown))
        // Part of a word is not a repeat ("now" is not in "Snow").
        assertFalse(GlanceWide.repeats("Now", shown))
        assertFalse(GlanceWide.repeats("", shown))
        assertFalse(GlanceWide.repeats("Anything", listOf(null, "")))
    }

    @Test fun `the warning keeps only what the card doesn't say`() {
        val panel = Detail.Stats(
            stats = listOf(Stat("Fri 3:00 am", label = "From"), Stat("Fri 3:00 pm", label = "Until", accent = true)),
            chips = listOf("Yellow warning · Snow", "Met Office"),
            caption = "London & South East England",
        )
        val shown = GlanceWide.dedupe(panel, title, subtitle) as Detail.Stats
        assertEquals(listOf(Stat("Fri 3:00 pm", label = "Until", accent = true)), shown.stats)
        assertEquals(listOf("Met Office"), shown.chips)
        assertNull(shown.caption)
        // The local areas the card can't hold stay.
        val withAreas = GlanceWide.dedupe(panel.copy(caption = "Buckinghamshire, Oxfordshire"), title, subtitle) as Detail.Stats
        assertEquals("Buckinghamshire, Oxfordshire", withAreas.caption)
    }

    @Test fun `a short figure only goes when its label repeats too`() {
        val panel = Detail.Stats(listOf(Stat("3", label = "Gate"), Stat("12", label = "Seat")))
        val shown = GlanceWide.dedupe(panel, "Flight BA 123 boards in 3 min", "Gate 3") as Detail.Stats
        assertEquals(listOf(Stat("12", label = "Seat")), shown.stats)
        // A longer figure goes on its value alone (the label is only its name, in any language).
        val time = Detail.Stats(listOf(Stat("Fri 3:00 am", label = "Ab"), Stat("Fri 3:00 pm", label = "Bis")))
        assertEquals(1, (GlanceWide.dedupe(time, title, subtitle) as Detail.Stats).stats.size)
        // A figure whose line under it adds something stays.
        val sub = Detail.Stats(listOf(Stat("12 days", sub = "Holiday"), Stat("12 days", sub = "Wedding")))
        assertEquals(listOf(Stat("12 days", sub = "Wedding")), (GlanceWide.dedupe(sub, "Holiday in 12 days", null) as Detail.Stats).stats)
    }

    @Test fun `rows go only when everything in them repeats`() {
        val rows = Detail.Rows(
            listOf(
                Row("Pasta", endsAt = 1L, accent = true),
                Row("Eggs", endsAt = 2L),
                Row("Norris", lead = "1", trailing = "412"),
            ),
            caption = "Timers",
        )
        val shown = GlanceWide.dedupe(rows, "Pasta", "4:32 left") as Detail.Rows
        assertEquals(listOf("Eggs", "Norris"), shown.rows.map { it.title })
        assertEquals("Timers", shown.caption)
        // The leader's row stays when the card names him but not his position and points.
        assertEquals(3, (GlanceWide.dedupe(rows, "Norris leads", "Abu Dhabi next") as Detail.Rows).rows.size)
        // Every row repeats: no panel.
        assertNull(GlanceWide.dedupe(Detail.Rows(listOf(Row("Pasta"))), "Pasta timer", null))
    }

    @Test fun `a note loses a repeated title or body and goes when both do`() {
        val note = Detail.Note("Posted by Home Assistant", "Bins out tonight", listOf("Bins out tonight", "Home"))
        val shown = GlanceWide.dedupe(note, "Bins out tonight", null) as Detail.Note
        assertEquals("Posted by Home Assistant", shown.title)
        assertNull(shown.body)
        assertEquals(listOf("Home"), shown.chips)
        assertNull(GlanceWide.dedupe(Detail.Note("Bins", "out tonight"), "Bins out tonight", null))
    }

    @Test fun `series stay, captions and repeated figures go`() {
        val hourly = Detail.Hourly(listOf(GlanceWide.Hour("Now", 0, "8°", now = true), GlanceWide.Hour("11:00", 0, "9°")))
        assertSame(hourly, GlanceWide.dedupe(hourly, "8°", "Cloudy"))
        val captioned = hourly.copy(caption = "Cloudy")
        assertEquals(hourly, GlanceWide.dedupe(captioned, "8°", "Cloudy"))
        val range = hourly.copy(caption = "H 10° L 3°")
        assertSame(range, GlanceWide.dedupe(range, "8°", "Cloudy"))
        val steps = Detail.Steps(listOf("Ordered", "Shipped", "Delivered"), 1, caption = "Arriving today")
        assertEquals(steps.copy(caption = null), GlanceWide.dedupe(steps, "Parcel", "Arriving today"))
        val chart = Detail.Chart(
            GlanceWide.ChartData(GlanceWide.ChartKind.LEVEL_BARS, listOf(10f, 20f)),
            caption = "Agile prices",
            stats = listOf(Stat("12.3p", label = "Now"), Stat("4.1p", label = "Cheapest")),
        )
        val c = GlanceWide.dedupe(chart, "12.3p/kWh now", null) as Detail.Chart
        assertEquals(listOf("4.1p"), c.stats.map { it.value })
        assertEquals("Agile prices", c.caption)
        assertEquals(chart.chart, c.chart)
    }

    @Test fun `a card that says nothing leaves its panel as it is`() {
        val stats = Detail.Stats(listOf(Stat("1")))
        assertSame(stats, GlanceWide.dedupe(stats, null, null))
        assertSame(stats, GlanceWide.dedupe(stats, listOf("", " ")))
        assertNull(GlanceWide.dedupe(null, title, subtitle))
    }
}
