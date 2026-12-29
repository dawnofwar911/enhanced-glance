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

package dev.dawnofwar911.enhancedglance.f1.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Top 3 field and the podium, from the bundled Abu Dhabi replay at fixed times. */
class F1TopTest {

    private val replay by lazy { F1Replay.decode(F1Fixtures.replayFile().readBytes()) }
    private val startedAt = 1_798_570_000_000L

    /** The replay at 60x, [seconds] after it started. */
    private fun liveAt(seconds: Long, follow: F1Follow = F1Follow(setOf("NOR"))): F1Live =
        F1Live.from(replay.stateAt(replay.offsetAt(startedAt, 60, startedAt + seconds * 1000)), follow)

    @Test
    fun replayMidRaceTopThreeWithGaps() {
        // 45 s in at 60x: lap 29, PIA leads NOR by 5.2 s and VER by 8.4 s.
        val live = liveAt(45)
        assertEquals(29, live.lap)
        val top = live.top3
        assertEquals(listOf("PIA", "NOR", "VER"), top.map { it.code })
        assertEquals(listOf(null, "+5.2", "+8.4"), top.map { it.gap })
        val two = F1Top.line(live, withGaps = true)
        assertEquals("PIA · NOR +5.2 · VER +8.4", two.text)
        assertEquals(listOf("NOR"), two.marked)
    }

    @Test
    fun replayMidRaceOneRowIsCodesOnly() {
        val one = F1Top.line(liveAt(45), withGaps = false)
        assertEquals("PIA NOR VER", one.text)
        assertEquals(listOf("NOR"), one.marked)
        assertEquals(4..6, one.marks.single())
    }

    @Test
    fun followingATeamMarksBothCars() {
        val one = F1Top.line(liveAt(45, F1Follow(teams = setOf("McLaren"))), withGaps = false)
        assertEquals(listOf("PIA", "NOR"), one.marked)
    }

    @Test
    fun followingNobodyMarksNothing() {
        assertTrue(F1Top.line(liveAt(45, F1Follow()), withGaps = true).marks.isEmpty())
    }

    @Test
    fun replayEarlyLapsUseTheLiveOrder() {
        // 10 s in: lap 5, ANT leads.
        val live = liveAt(10)
        assertEquals("ANT · VER +1.4 · HAD +2.8", F1Top.line(live, withGaps = true).text)
    }

    @Test
    fun replayBeforeTheStartHasNoGaps() {
        // The grid order with no gaps yet: codes only, even on the 2-row Glance.
        val live = liveAt(2)
        assertEquals(SessionPhase.NOT_STARTED, live.phase)
        assertEquals("HAD · ANT · RUS", F1Top.line(live, withGaps = true).text)
    }

    @Test
    fun replayPodiumAtTheEnd() {
        val live = liveAt(300)
        assertTrue(live.phase.isOver)
        val podium = F1Top.podiumLine(F1Top.podium(live))
        assertEquals("1 VER 2 PIA 3 ANT", podium.text)
        assertTrue(podium.marks.isEmpty()) // NOR was 5th
        val mclaren = F1Top.podiumLine(F1Top.podium(liveAt(300, F1Follow(teams = setOf("McLaren")))))
        assertEquals(listOf("PIA"), mclaren.marked)
    }

    @Test
    fun shortGaps() {
        assertEquals("+8.8", F1Top.shortGap("+8.790"))
        assertEquals("+1.2", F1Top.shortGap("+1.234"))
        assertEquals("+0.1", F1Top.shortGap("+0.051"))
        assertEquals("+62.3", F1Top.shortGap("+1:02.345"))
        assertEquals("+5.0", F1Top.shortGap("5"))
        assertEquals("+1L", F1Top.shortGap("+1 LAP"))
        assertEquals("+2L", F1Top.shortGap("+2 LAPS"))
        assertEquals("+3L", F1Top.shortGap("3L"))
        assertNull(F1Top.shortGap("LAP 58")) // the leader
        assertNull(F1Top.shortGap(""))
        assertNull(F1Top.shortGap(null))
        assertNull(F1Top.shortGap("+0.000"))
        assertNull(F1Top.shortGap("n/a"))
    }

    @Test
    fun lappedCarsAndUnknownGaps() {
        val e = listOf(
            F1TopEntry(1, "VER", "1", null, false),
            F1TopEntry(2, "NOR", "4", null, true),
            F1TopEntry(3, "PIA", "81", "+1L", false),
        )
        assertEquals("VER · NOR · PIA +1L", F1Top.line(e, withGaps = true).text)
        assertEquals(listOf("NOR"), F1Top.line(e, withGaps = true).marked)
    }

    @Test
    fun retiredCarsAreSkipped() {
        val live = liveAt(45)
        val leader = live.order.first()
        val withLeaderOut = live.copy(order = live.order.map { if (it.number == leader.number) it.copy(retired = true) else it })
        assertEquals(listOf("NOR", "VER", "ANT"), withLeaderOut.top3.map { it.code })
        assertNull(withLeaderOut.top3.first().gap) // the new first car shows no gap
    }

    @Test
    fun migrationReplacesTheLeaderWithTopThree() {
        assertEquals(setOf("flags", "lap", "top3"), F1LiveField.migrateToTop3(setOf("flags", "lap", "leader")))
        assertEquals(setOf("followed", "lap"), F1LiveField.migrateToTop3(setOf("followed", "lap")))
        assertEquals(setOf("top3"), F1LiveField.migrateToTop3(setOf("leader", "top3")))
        assertEquals(emptySet<String>(), F1LiveField.migrateToTop3(emptySet()))
    }

    @Test
    fun topThreeIsOnByDefault() {
        assertTrue(F1LiveField.TOP3 in F1Settings().liveFields)
        assertTrue(F1LiveField.LEADER !in F1Settings().liveFields)
        assertEquals(F1Settings.DEFAULT_FIELDS.map { it.key }.toSet(), F1LiveField.DEFAULT_KEYS)
        assertEquals(F1LiveField.TOP3, F1LiveField.of("top3"))
    }
}
