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

package dev.dawnofwar911.enhancedglance.tasks

import dev.dawnofwar911.enhancedglance.tasks.GlanceTasks.Task
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlanceTasksTest {
    private val zone = ZoneId.of("Europe/London")
    private val app = GlanceTasks.APPS.first()
    // 30 Dec 2026 12:00 London (= UTC in winter)
    private val now = LocalDate.of(2026, 12, 30).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
    private fun at(day: Int, hour: Int) = LocalDate.of(2026, 12, day).atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
    private fun allDay(day: Int) = LocalDate.of(2026, 12, day).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    @Test fun sortsOverdueAndToday() {
        val tasks = listOf(
            Task(app, 1, "Yesterday", allDay(29), allDay = true),
            Task(app, 2, "This morning", at(30, 9), allDay = false),
            Task(app, 3, "Tonight", at(30, 19), allDay = false),
            Task(app, 4, "Today", allDay(30), allDay = true),
            Task(app, 5, "Tomorrow", at(31, 9), allDay = false),
            Task(app, 3, "Tonight (dupe)", at(30, 19), allDay = false),
        )
        val s = GlanceTasks.summarise(tasks, now, zone, includeOverdue = true)
        assertEquals(listOf("Yesterday", "This morning"), s.overdue.map { it.title })
        assertEquals(listOf("Tonight", "Today"), s.today.map { it.title })
        val noOverdue = GlanceTasks.summarise(tasks, now, zone, includeOverdue = false)
        assertTrue(noOverdue.overdue.isEmpty())
        assertEquals(2, noOverdue.today.size)
    }

    @Test fun allDayDueIsAUtcDateEvenWestOfUtc() {
        val ny = ZoneId.of("America/New_York")
        val t = Task(app, 1, "x", allDay(30), allDay = true)
        assertEquals(LocalDate.of(2026, 12, 30), GlanceTasks.dueDate(t, ny))
        val nyNoon = LocalDate.of(2026, 12, 30).atTime(12, 0).atZone(ny).toInstant().toEpochMilli()
        assertTrue(GlanceTasks.queryEnd(nyNoon, ny) > allDay(30))
    }

    @Test fun selectionAsksForOpenTasksDueBeforeTheEnd() {
        val (sel, args) = GlanceTasks.selection(123L)
        assertTrue(sel.contains("due < ?"))
        assertTrue(sel.contains("status < 2"))
        assertEquals(listOf("123"), args.toList())
        assertEquals(2, GlanceTasks.APPS.size)
    }
}
