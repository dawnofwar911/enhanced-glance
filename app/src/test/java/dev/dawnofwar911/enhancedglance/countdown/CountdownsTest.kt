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
package dev.dawnofwar911.enhancedglance.countdown

import dev.dawnofwar911.enhancedglance.countdown.Countdowns.Countdown
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CountdownsTest {
    private val today = LocalDate.of(2026, 12, 30)

    @Test fun oneOffCountsDownAndThenGoes() {
        val c = Countdown("a", "Holiday", LocalDate.of(2027, 1, 11))
        assertEquals(12L, Countdowns.daysUntil(c, today))
        assertEquals(0L, Countdowns.daysUntil(c, LocalDate.of(2027, 1, 11)))
        assertNull(Countdowns.daysUntil(c, LocalDate.of(2027, 1, 12)))
    }

    @Test fun yearlyRollsOverAndKeepsLeapDays() {
        val xmas = Countdown("x", "Christmas", LocalDate.of(2020, 12, 25), yearly = true)
        assertEquals(LocalDate.of(2027, 12, 25), Countdowns.nextOccurrence(xmas, today))
        val leap = Countdown("l", "Leap", LocalDate.of(2024, 2, 29), yearly = true)
        assertEquals(LocalDate.of(2027, 2, 28), Countdowns.nextOccurrence(leap, today))
        assertEquals(LocalDate.of(2028, 2, 29), Countdowns.nextOccurrence(leap, LocalDate.of(2028, 1, 1)))
    }

    @Test fun dueWithinLeadSoonestFirst() {
        val list = listOf(
            Countdown("a", "Far", LocalDate.of(2027, 6, 1)),
            Countdown("b", "Soon", LocalDate.of(2027, 1, 2)),
            Countdown("c", "Today", today),
            Countdown("d", "Gone", LocalDate.of(2026, 12, 1)),
        )
        val due = Countdowns.due(list, today, leadDays = 30)
        assertEquals(listOf("Today", "Soon"), due.map { it.countdown.name })
        assertEquals(listOf(0L, 3L), due.map { it.days })
        assertEquals(1, Countdowns.due(list, today, 30, max = 1).size)
    }

    @Test fun jsonRoundTripAndBadEntriesDropped() {
        val list = listOf(
            Countdown("a", "Holiday", LocalDate.of(2027, 1, 11), yearly = false, emoji = "🏖️"),
            Countdown("b", "Anniversary", LocalDate.of(2015, 6, 20), yearly = true),
        )
        assertEquals(list, Countdowns.decode(Countdowns.encode(list)))
        assertEquals(1, Countdowns.decode("""[{"id":"x","name":" ","date":"2027-01-01"},{"id":"y","name":"Ok","date":"2027-01-01"},{"name":"Bad","date":"nope"}]""").size)
        assertTrue(Countdowns.decode("not json").isEmpty())
        assertTrue(Countdowns.decode("").isEmpty())
    }

    @Test fun upsertRemoveAndFirstAddTurnsOn() {
        val a = Countdown("a", "A", today)
        val list = Countdowns.upsert(emptyList(), a)
        assertEquals(listOf(a), list)
        assertEquals("B", Countdowns.upsert(list, a.copy(name = "B")).single().name)
        assertTrue(Countdowns.remove(list, "a").isEmpty())
        assertTrue(Countdowns.turnsOnWhenAdding(emptyList()))
        assertTrue(!Countdowns.turnsOnWhenAdding(list))
        assertEquals("🎄 Christmas", Countdown("x", "Christmas", today, emoji = "🎄").label)
    }
}
