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

class JolpicaTest {

    @Test
    fun seasonSchedule() {
        val season = Jolpica.parseSchedule(F1Fixtures.text("jolpica_season.json"))
        assertEquals(23, season.size)
        val abuDhabi = season.last()
        assertEquals("2026-23", abuDhabi.id)
        assertEquals("Abu Dhabi GP", abuDhabi.shortName)
        assertEquals(
            listOf(F1Kind.PRACTICE_1, F1Kind.PRACTICE_2, F1Kind.PRACTICE_3, F1Kind.QUALIFYING, F1Kind.RACE),
            abuDhabi.sessions.map { it.kind },
        )
        val race = abuDhabi.sessions.last()
        assertEquals(F1Time.parse("2026-12-06T13:00:00Z"), race.start)
        assertEquals(race.start + 2 * HOUR, race.end)
        assertEquals(F1Time.parse("2026-12-05T14:00:00Z"), abuDhabi.sessions[3].start)
    }

    @Test
    fun sprintWeekend() {
        val china = Jolpica.parseSchedule(F1Fixtures.text("jolpica_season.json")).first { it.round == "2" }
        assertEquals(
            listOf(F1Kind.PRACTICE_1, F1Kind.SPRINT_QUALIFYING, F1Kind.SPRINT, F1Kind.QUALIFYING, F1Kind.RACE),
            china.sessions.map { it.kind },
        )
        assertEquals(F1Time.parse("2026-03-14T03:00:00Z"), china.sessions[2].start)
    }

    @Test
    fun emptyAndBrokenAnswers() {
        assertTrue(Jolpica.parseSchedule(F1Fixtures.text("jolpica_next_empty.json")).isEmpty())
        assertTrue(Jolpica.parseSchedule("<html>").isEmpty())
        assertTrue(Jolpica.parseDriverStandings("{}").isEmpty())
        assertNull(Jolpica.parseResults("{}", F1Kind.RACE))
    }

    @Test
    fun emptySeasonResultsAreNoData() {
        // current/last/results.json answers 404 between seasons: no data, not an error.
        assertTrue(Jolpica.isNoData(404))
        assertTrue(!Jolpica.isNoData(500))
        assertTrue(!Jolpica.isNoData(429))
        // A 200 with an empty RaceTable, an error page or a truncated body: no results, never a throw.
        val empty = """{"MRData":{"RaceTable":{"season":"2027","Races":[]}}}"""
        assertNull(Jolpica.parseResults(empty, F1Kind.RACE))
        assertNull(Jolpica.parseResults("<html><body>404 Not Found</body></html>", F1Kind.RACE))
        assertNull(Jolpica.parseResults("", F1Kind.QUALIFYING))
        assertNull(Jolpica.parseResults(F1Fixtures.text("jolpica_last_results.json").take(200), F1Kind.SPRINT))
        assertTrue(Jolpica.parseSchedule(empty).isEmpty())
    }

    @Test
    fun driverStandings() {
        val standings = Jolpica.parseDriverStandings(F1Fixtures.text("jolpica_driver_standings.json"))
        assertEquals(25, standings.size)
        assertEquals((1..standings.size).toList(), standings.map { it.position })
        val leader = standings.first()
        assertTrue(leader.code.length == 3)
        assertTrue(leader.points.toDouble() > 0)
        assertTrue(leader.team != null)
    }

    @Test
    fun teamStandings() {
        val teams = Jolpica.parseTeamStandings(F1Fixtures.text("jolpica_team_standings.json"))
        assertEquals(11, teams.size)
        assertEquals(1, teams.first().position)
        assertTrue(teams.any { F1Follow.teamKey(it.name) == F1Follow.teamKey("Red Bull Racing") })
    }

    @Test
    fun lastRaceResults() {
        val results = Jolpica.parseResults(F1Fixtures.text("jolpica_last_results.json"), F1Kind.RACE)!!
        assertEquals("23", results.round)
        assertEquals(22, results.rows.size)
        assertEquals(1, results.rows.first().position)
        assertEquals("VER", results.rows.first().code)
    }

    @Test
    fun liveTimingSessionNames() {
        assertEquals(F1Kind.RACE, F1Kind.ofSessionName("Race"))
        assertEquals(F1Kind.SPRINT_QUALIFYING, F1Kind.ofSessionName("Sprint Qualifying"))
        assertEquals(F1Kind.PRACTICE_2, F1Kind.ofSessionName("Practice 2"))
        assertNull(F1Kind.ofSessionName("Pre-Season Test"))
    }
}
