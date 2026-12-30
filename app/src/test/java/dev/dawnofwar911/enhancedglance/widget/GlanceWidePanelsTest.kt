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

import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceWeather
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWidePanels
import java.time.LocalDate
import java.time.MonthDay
import java.util.Locale
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What goes in the wide card's detail panels and how their figures are written. */
class GlanceWidePanelsTest {

    private data class Ev(val id: Long, val begin: Long)

    @Test
    fun `the agenda is the rest of today after the card's event`() {
        val events = listOf(Ev(1, 900), Ev(2, 1000), Ev(3, 1000), Ev(4, 1200), Ev(5, 2500), Ev(6, 1100))
        val rest = GlanceWidePanels.restOfDay(events, heroId = 2, heroBegin = 1000, dayEnd = 2400) { it.begin to it.id }
        assertEquals(listOf(3L, 6L, 4L), rest.map { it.id })
    }

    @Test
    fun `lengths, signed differences and money are written briefly`() {
        assertEquals("45 min", GlanceWidePanels.minutesText(45, "h", "min"))
        assertEquals("2 h", GlanceWidePanels.minutesText(120, "h", "min"))
        assertEquals("7 h 50 min", GlanceWidePanels.minutesText(470, "h", "min"))
        assertEquals("0 min", GlanceWidePanels.minutesText(-5, "h", "min"))
        assertEquals("+4", GlanceWidePanels.signed(4.2))
        assertEquals("\u22122.7", GlanceWidePanels.signed(-2.7, 1))
        assertEquals("0.0", GlanceWidePanels.signed(0.01, 1))
        val locale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.UK)
            assertEquals("12.00", GlanceWidePanels.money(12.0))
            assertEquals("8.33", GlanceWidePanels.money(8.333))
            assertEquals("1235", GlanceWidePanels.money(1234.6))
        } finally {
            Locale.setDefault(locale)
        }
    }

    @Test
    fun `a pass's gate, seat and boarding time are read from its notification`() {
        val fields = GlanceWidePanels.passFields("BA 117 London to New York · Gate A10 · Seat 32k · Boarding 07:45")
        assertEquals(
            listOf(GlanceWidePanels.PASS_GATE to "A10", GlanceWidePanels.PASS_SEAT to "32K", GlanceWidePanels.PASS_BOARDS to "07:45"),
            fields,
        )
        assertEquals(listOf(GlanceWidePanels.PASS_BOARDS to "18:05"), GlanceWidePanels.passFields("Boards at 18.05"))
        assertTrue(GlanceWidePanels.passFields("Your ticket for Saturday's concert").isEmpty())
    }

    @Test
    fun `device levels and countdowns become figures`() {
        val levels = GlanceWidePanels.levelStats(listOf("Buds" to 80, "Watch" to 18), low = 20)
        assertEquals(listOf("80%", "18%"), levels.map { it.value })
        assertEquals(listOf(false, true), levels.map { it.accent })
        assertEquals("Watch", levels[1].sub)
        val countdowns = GlanceWidePanels.countdownStats(
            listOf("Race" to 45, "Holiday" to 12, "Gone" to -1, "Anniversary" to 27, "Later" to 90),
            3,
        ) { if (it == 1) "$it day" else "$it days" }
        assertEquals(listOf("12 days", "27 days", "45 days"), countdowns.map { it.value })
        assertEquals(listOf("Holiday", "Anniversary", "Race"), countdowns.map { it.sub })
    }

    @Test
    fun `every timer card lists all the timers, soonest first, its own marked`() {
        val pasta = GlanceWide.Row(title = "Pasta", endsAt = 3_000L)
        val oven = GlanceWide.Row(title = "Oven", endsAt = 1_000L)
        val paused = GlanceWide.Row(title = "Bath", trailing = "Paused 0:48")
        val merged = GlanceWidePanels.mergeRows(listOf(listOf(pasta), listOf(oven), listOf(paused)))
        assertEquals(3, merged.size)
        merged.forEach { rows -> assertEquals(listOf("Oven", "Pasta", "Bath"), rows.map { it.title }) }
        assertEquals(listOf(false, true, false), merged[0].map { it.accent })
        assertEquals(listOf(true, false, false), merged[1].map { it.accent })
        assertEquals(listOf(false, false, true), merged[2].map { it.accent })
    }

    @Test
    fun `a series starts at the slot now is in, with its window and labels`() {
        val half = 30 * 60_000L
        val points = (0 until 10).map { GlanceWidePanels.Point(it * half, (it + 1) * half, it.toFloat()) }
        val up = GlanceWidePanels.upcoming(points.shuffled(), now = 2 * half + 5, max = 6)
        assertEquals(listOf(2f, 3f, 4f, 5f, 6f, 7f), up.map { it.value })
        assertEquals(1..2, GlanceWidePanels.rangeOf(up, 3 * half, 5 * half))
        assertNull(GlanceWidePanels.rangeOf(up, 20 * half, 22 * half))
        assertEquals(mapOf(0 to "${2 * half}", 4 to "${6 * half}"), GlanceWidePanels.labels(up, 4) { it.toString() })
    }

    @Test
    fun `team colours are read from the feed's hex`() {
        assertEquals(0xFFFF8000.toInt(), GlanceWidePanels.hexColour("FF8000"))
        assertEquals(0xFF3671C6.toInt(), GlanceWidePanels.hexColour("#3671c6"))
        assertNull(GlanceWidePanels.hexColour("orange"))
        assertNull(GlanceWidePanels.hexColour(null))
    }

    @Test
    fun `the next birthdays come soonest first, with the age they turn`() {
        val today = LocalDate.of(2027, 1, 12)
        val next = GlanceWidePanels.nextBirthdays(
            listOf(
                Triple("Priya", MonthDay.of(1, 24), null),
                Triple("Sam", MonthDay.of(1, 12), 1996),
                Triple("Jo", MonthDay.of(1, 15), 1990),
                Triple("Ann", MonthDay.of(1, 11), 1950), // yesterday: next year
                Triple("Leap", MonthDay.of(2, 29), 2000),
            ),
            today,
            4,
        )
        assertEquals(listOf("Sam", "Jo", "Priya", "Leap"), next.map { it.name })
        assertEquals(listOf(0L, 3L, 12L, 47L), next.map { it.days })
        assertEquals(31, next[0].turns)
        assertNull(next[2].turns)
        // 29 February is kept on the 28th in a year without one.
        assertEquals(LocalDate.of(2027, 2, 28), next[3].date)
    }

    @Test
    fun `the forecast strip starts at the next whole hour, with rain worth showing`() {
        val hour = 3_600_000L
        val json = JSONObject(
            """{"hourly":{"time":[3600,7200,10800,14400],"temperature_2m":[7.2,8.4,null,9.0],""" +
                """"weather_code":[2,3,61,0],"precipitation_probability":[10,60,null,40],"is_day":[1,1,1,0]}}""",
        )
        val hours = GlanceWeather.parseHours(json)
        assertEquals(3, hours.size) // the hour with no temperature is dropped
        assertEquals(listOf(hour, 2 * hour, 4 * hour), hours.map { it.time })
        assertEquals(GlanceWeather.Kind.CLOUDY, hours[1].kind)
        assertFalse(hours[2].isDay)
        val next = GlanceWeather.nextHours(hours, now = hour + 60_000L, count = 6)
        assertEquals(listOf(2 * hour, 4 * hour), next.map { it.time })
        assertEquals("60%", GlanceWeather.rainText(60))
        assertEquals("40%", GlanceWeather.rainText(36))
        assertNull(GlanceWeather.rainText(10))
        assertNull(GlanceWeather.rainText(null))
        assertTrue(GlanceWeather.parseHours(JSONObject("{}")).isEmpty())
    }
}
