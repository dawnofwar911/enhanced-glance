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

class F1PlanTest {
    private val season = Jolpica.parseSchedule(F1Fixtures.text("jolpica_season.json"))
    private val abuDhabi = season.last()
    private val quali = abuDhabi.sessions.first { it.kind == F1Kind.QUALIFYING }
    private val race = abuDhabi.sessions.first { it.kind == F1Kind.RACE }
    private val defaults = F1Settings()

    @Test
    fun countdownWithinTheLead() {
        val now = race.start - 90 * MINUTE
        val cards = F1Plan.cards(season, now, defaults.copy(resultsMs = 0))
        val countdown = cards.single() as F1Card.Countdown
        assertEquals(race, countdown.session)
        assertEquals(90, countdown.minutesUntil)
        assertEquals(F1Plan.SCORE_LATER, F1Plan.score(countdown, now))
        // Last hour: the score climbs to 9
        val soon = F1Plan.cards(season, race.start - 6 * MINUTE, defaults).filterIsInstance<F1Card.Countdown>().single()
        assertTrue(F1Plan.score(soon, race.start - 6 * MINUTE) > 8f)
    }

    @Test
    fun countdownLeadSetting() {
        val now = race.start - 2 * HOUR
        assertTrue(F1Plan.cards(season, now, defaults.copy(countdownLeadMs = F1Settings.countdownLead("1h"), resultsMs = 0)).isEmpty())
        assertTrue(F1Plan.cards(season, now, defaults.copy(countdownLeadMs = F1Settings.countdownLead("off"), resultsMs = 0)).isEmpty())
        val weekAhead = abuDhabi.sessions.first().start - 5 * F1Settings.DAY
        val only = listOf(abuDhabi)
        assertTrue(F1Plan.cards(only, weekAhead, defaults.copy(countdownLeadMs = F1Settings.countdownLead("1w"))).single() is F1Card.Countdown)
        assertTrue(F1Plan.cards(only, weekAhead, defaults).isEmpty())
    }

    @Test
    fun sessionFilterSkipsToTheNextShownSession() {
        val now = quali.start - 30 * MINUTE
        val raceOnly = defaults.copy(sessions = setOf("race"), countdownLeadMs = F1Settings.countdownLead("1d"))
        val card = F1Plan.cards(season, now, raceOnly).single() as F1Card.Countdown
        assertEquals(F1Kind.RACE, card.session.kind)
    }

    @Test
    fun liveByTheScheduleAndPastItWhileLiveTimingSaysRunning() {
        val during = race.start + 30 * MINUTE
        assertTrue(F1Plan.cards(season, during, defaults).single() is F1Card.Live)
        assertEquals(F1Plan.SCORE_LIVE, F1Plan.score(F1Card.Live(abuDhabi, race), during))
        val overrun = race.end + 20 * MINUTE
        val running = F1Plan.LiveInfo(F1Kind.RACE, race.start, SessionPhase.RUNNING, null)
        assertTrue(F1Plan.cards(season, overrun, defaults, running).any { it is F1Card.Live })
        assertTrue(F1Plan.cards(season, overrun, defaults).none { it is F1Card.Live })
        // Live card off: nothing live
        assertTrue(F1Plan.cards(season, during, defaults.copy(liveCard = false)).isEmpty())
    }

    @Test
    fun resultsForTheChosenHoursAfterTheChequeredFlag() {
        val chequer = race.start + 88 * MINUTE
        val finished = F1Plan.LiveInfo(F1Kind.RACE, race.start, SessionPhase.FINISHED, chequer)
        val justAfter = F1Plan.cards(season, chequer + 5 * MINUTE, defaults, finished).single() as F1Card.Results
        assertEquals(chequer, justAfter.finishedAt)
        assertEquals(chequer + 3 * HOUR, justAfter.until)
        assertEquals(F1Plan.SCORE_RESULTS_FRESH, F1Plan.score(justAfter, chequer + 5 * MINUTE))
        assertEquals(F1Plan.SCORE_RESULTS, F1Plan.score(justAfter, chequer + 2 * HOUR))
        assertTrue(F1Plan.cards(season, chequer + 4 * HOUR, defaults, finished).isEmpty())
        val twelve = defaults.copy(resultsMs = 12 * HOUR)
        assertTrue(F1Plan.cards(season, chequer + 4 * HOUR, twelve, finished).single() is F1Card.Results)
        assertTrue(F1Plan.cards(season, chequer + 5 * MINUTE, defaults.copy(resultsMs = 0), finished).isEmpty())
        // Without live timing the schedule's end stands in
        assertEquals(race.end, (F1Plan.cards(season, race.end + MINUTE, defaults).single() as F1Card.Results).finishedAt)
    }

    @Test
    fun resultsShowAtMostSevenDaysAfterTheRace() {
        // A stored setting past the cap (a restored backup, an old build) still stops at 7 days.
        val long = defaults.copy(resultsMs = 30 * F1Settings.DAY, countdownLeadMs = 0)
        assertEquals(F1Plan.RESULTS_MAX_MS, F1Plan.resultsWindowMs(long))
        val within = F1Plan.cards(listOf(abuDhabi), race.end + 6 * F1Settings.DAY, long).single() as F1Card.Results
        assertEquals(race, within.session)
        assertEquals(race.end + F1Plan.RESULTS_MAX_MS, within.until)
        assertTrue(F1Plan.cards(listOf(abuDhabi), race.end + 7 * F1Settings.DAY - MINUTE, long).single() is F1Card.Results)
        assertTrue(F1Plan.cards(listOf(abuDhabi), race.end + 7 * F1Settings.DAY, long).isEmpty())
        assertTrue(F1Plan.cards(listOf(abuDhabi), race.end + 8 * F1Settings.DAY, long).isEmpty())
        assertTrue(F1Plan.resultsFresh(race.end, race.end + 6 * F1Settings.DAY))
        assertTrue(!F1Plan.resultsFresh(race.end, race.end + 7 * F1Settings.DAY))
        assertTrue(!F1Plan.resultsFresh(race.end, race.end - MINUTE))
        // Live timing's late chequered flag counts from the flag, still capped.
        val finished = F1Plan.LiveInfo(F1Kind.RACE, race.start, SessionPhase.FINISHED, race.end + HOUR)
        assertTrue(F1Plan.cards(listOf(abuDhabi), race.end + HOUR + 7 * F1Settings.DAY, long, finished).isEmpty())
        // Shorter settings are unchanged.
        assertEquals(3 * HOUR, F1Plan.resultsWindowMs(defaults))
        assertEquals(0L, F1Plan.resultsWindowMs(defaults.copy(resultsMs = -HOUR)))
    }

    @Test
    fun offSeasonShowsNothingResultsRelated() {
        // 1 Jan 2027: Abu Dhabi 2026 finished on 6 Dec, the 2027 calendar isn't out (empty season).
        val newYear = F1Time.parse("Fri 2027-01-01 12:36 PM GMT (UTC+00:00)")!!
        val long = defaults.copy(resultsMs = 30 * F1Settings.DAY)
        assertTrue(F1Plan.cards(season, newYear, long).isEmpty())
        assertTrue(F1Plan.cards(season, newYear, defaults.copy(resultsMs = 12 * HOUR, countdownLeadMs = F1Settings.countdownLead("1w"))).isEmpty())
        assertTrue(F1Plan.cards(emptyList(), newYear, long).isEmpty())
        assertTrue(F1Plan.cards(season + Jolpica.parseSchedule(F1Fixtures.text("jolpica_next_empty.json")), newYear, long).isEmpty())
    }

    @Test
    fun resultsAndTheNextCountdownTogether() {
        val now = quali.end + 30 * MINUTE
        val cards = F1Plan.cards(season, now, defaults)
        assertEquals(setOf(F1Card.Results::class, F1Card.Countdown::class), cards.map { it::class }.toSet())
    }

    @Test
    fun liveWindowOpensFiveMinutesEarlyAndNeedsAReason() {
        assertNull(F1Plan.liveWindow(season, race.start - 10 * MINUTE, defaults))
        assertEquals(race, F1Plan.liveWindow(season, race.start - 4 * MINUTE, defaults)?.second)
        assertEquals(race, F1Plan.liveWindow(season, race.start + HOUR, defaults)?.second)
        assertNull(F1Plan.liveWindow(season, race.start + HOUR, defaults.copy(liveCard = false)))
        assertEquals(race, F1Plan.liveWindow(season, race.start + HOUR, defaults.copy(liveCard = false, alerts = setOf(F1AlertKind.FINAL_RESULT)))?.second)
        val over = F1Plan.LiveInfo(F1Kind.RACE, race.start, SessionPhase.FINALISED, race.start + 90 * MINUTE)
        assertNull(F1Plan.liveWindow(season, race.start + 100 * MINUTE, defaults, over))
    }

    @Test
    fun nextChange() {
        val now = race.start - 3 * HOUR
        val cards = F1Plan.cards(season, now, defaults)
        val next = F1Plan.nextChange(season, cards, now, defaults)
        assertTrue(next > now && next <= now + 15 * MINUTE)
        val live = race.start + 10 * MINUTE + 5_000
        assertEquals(race.start + 11 * MINUTE, F1Plan.nextChange(season, F1Plan.cards(season, live, defaults), live, defaults))
    }

    @Test
    fun relevantWeekends() {
        val relevant = F1Plan.relevant(season, race.start - F1Settings.DAY)
        assertEquals(listOf("2026-23"), relevant.map { it.id })
    }

    @Test
    fun followPickersFetchOnlyWhileOnOrAsked() {
        assertTrue(F1Settings.followNetwork(f1On = true, loadAsked = false))
        assertTrue(F1Settings.followNetwork(f1On = false, loadAsked = true))
        assertTrue(!F1Settings.followNetwork(f1On = false, loadAsked = false))
    }
}
