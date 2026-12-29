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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Derived fields, TrackStatus and alerts, on the captured Abu Dhabi race state. */
class F1LiveTest {

    private val follow = F1Follow(drivers = setOf("NOR"), teams = setOf("Red Bull"))

    @Test
    fun trackStatusCodes() {
        assertEquals(TrackStatus.CLEAR, TrackStatus.of("1"))
        assertEquals(TrackStatus.YELLOW, TrackStatus.of("2"))
        assertEquals(TrackStatus.SAFETY_CAR, TrackStatus.of("4"))
        assertEquals(TrackStatus.RED_FLAG, TrackStatus.of("5"))
        assertEquals(TrackStatus.VSC, TrackStatus.of("6"))
        assertEquals(TrackStatus.VSC_ENDING, TrackStatus.of("7"))
        assertEquals(TrackStatus.UNKNOWN, TrackStatus.of("3"))
        assertEquals(TrackStatus.UNKNOWN, TrackStatus.of(null))
        assertTrue(TrackStatus.SAFETY_CAR.isNeutralised && TrackStatus.VSC.isNeutralised && TrackStatus.RED_FLAG.isNeutralised)
        assertFalse(TrackStatus.CLEAR.isNeutralised || TrackStatus.YELLOW.isNeutralised)
    }

    @Test
    fun sessionPhases() {
        assertEquals(SessionPhase.NOT_STARTED, SessionPhase.of("Inactive"))
        assertEquals(SessionPhase.RUNNING, SessionPhase.of("Started"))
        assertEquals(SessionPhase.STOPPED, SessionPhase.of("Aborted"))
        assertEquals(SessionPhase.FINISHED, SessionPhase.of("Ends"))
        assertEquals(SessionPhase.FINALISED, SessionPhase.of("Finalised"))
    }

    @Test
    fun derivedFromTheCapturedState() {
        val live = F1Live.from(F1Fixtures.subscribeState(), follow)
        assertEquals("Abu Dhabi Grand Prix", live.meeting)
        assertEquals("Race", live.sessionName)
        assertEquals("11436", live.sessionKey)
        assertTrue(live.isRace)
        assertEquals(SessionPhase.FINISHED, live.phase)
        assertEquals(58, live.lap)
        assertEquals(58, live.totalLaps)
        assertEquals(TrackStatus.CLEAR, live.track)
        assertEquals(22, live.order.size)
        assertEquals("VER", live.leader?.code)
        assertEquals("+1.672", live.leaderGap)
        assertEquals(listOf("VER", "PIA", "ANT"), live.order.take(3).map { it.code })
        assertEquals(F1FastestLap("VER", "1:27.335", 36), live.fastestLap)
        assertEquals("BLACK AND WHITE FLAG FOR CAR 63 (RUS) - TRACK LIMITS", live.latestMessage?.message)
        assertEquals(58, live.latestMessage?.lap)
        // StartDate is Abu Dhabi time (GMT+4): 17:00 local is 13:00 UTC
        assertEquals(F1Time.parse("2026-12-06T13:00:00Z"), live.sessionStart)
        assertEquals(F1Time.parse("2026-12-06T14:31:07Z"), live.chequeredAt)
        val info = live.liveInfo()
        assertEquals(F1Kind.RACE, info.sessionKind)
        assertEquals(live.chequeredAt, info.finishedAt)
        assertTrue(live.isAbout(F1Session(F1Kind.RACE, F1Time.parse("2026-12-06T13:00:00Z")!!)))
        assertFalse(live.isAbout(F1Session(F1Kind.QUALIFYING, F1Time.parse("2026-12-05T14:00:00Z")!!)))
        assertFalse(live.isAbout(F1Session(F1Kind.RACE, F1Time.parse("2026-11-29T16:00:00Z")!!)))
    }

    @Test
    fun sessionStartFromLocalTimeAndOffset() {
        assertEquals(F1Time.parse("2026-12-06T13:00:00Z"), F1Live.startOf("2026-12-06T17:00:00", "04:00:00"))
        assertEquals(F1Time.parse("2026-06-07T18:00:00Z"), F1Live.startOf("2026-06-07T14:00:00", "-04:00:00"))
        assertEquals(F1Time.parse("2026-12-06T13:00:00Z"), F1Live.startOf("2026-12-06T13:00:00Z", "04:00:00"))
    }

    @Test
    fun followedDriversAndTeams() {
        val live = F1Live.from(F1Fixtures.subscribeState(), follow)
        // NOR by code; Red Bull ("Red Bull Racing" in live timing) by team: VER and HAD
        assertEquals(setOf("NOR", "VER", "HAD"), live.followed.map { it.code }.toSet())
        val nor = live.car("1")!!
        assertEquals(4, nor.position)
        assertEquals("+8.790", nor.gapToLeader)
        assertEquals("+6.475", nor.interval)
        assertEquals(1, nor.pitStops)
        assertNull(nor.gained) // no grid slot yet
        assertTrue(F1Live.from(F1Fixtures.subscribeState()).followed.isEmpty())
    }

    @Test
    fun retiredAndStoppedCars() {
        val live = F1Live.from(F1Fixtures.subscribeState())
        assertTrue(live.car("77")!!.retired) // BOT, Retired
        assertTrue(live.car("41")!!.retired) // LIN, Stopped on lap 1
        assertFalse(live.car("3")!!.retired)
    }

    @Test
    fun positionsGainedFromTheGrid() {
        val state = F1Fixtures.subscribeState()
        state.apply(FeedUpdate("TimingAppData", parseJson("""{"Lines":{"1":{"GridPos":"7"},"3":{"GridPos":"1"},"81":{"GridPos":"1"}}}""")))
        val live = F1Live.from(state)
        assertEquals(3, live.car("1")!!.gained)
        assertEquals(0, live.car("3")!!.gained)
        assertEquals(-1, live.car("81")!!.gained)
    }

    @Test
    fun teamKeysMatchAcrossFeeds() {
        fun same(a: String, b: String) = assertEquals("$a ~ $b", F1Follow.teamKey(a), F1Follow.teamKey(b))
        same("Red Bull", "Red Bull Racing")
        same("RB F1 Team", "Racing Bulls")
        same("Haas F1 Team", "Haas")
        same("Sauber", "Kick Sauber")
        same("Alpine F1 Team", "Alpine")
        same("McLaren", "McLaren F1 Team")
        same("Ferrari", "Scuderia Ferrari")
        assertFalse(F1Follow.teamKey("Red Bull") == F1Follow.teamKey("Racing Bulls"))
    }

    private fun running(lines: String, track: String = "1", status: String = "Started", lap: Int = 10): F1State {
        val state = F1Fixtures.subscribeState()
        state.apply(FeedUpdate("SessionStatus", parseJson("""{"Status":"$status"}""")))
        state.apply(FeedUpdate("TrackStatus", parseJson("""{"Status":"$track"}""")))
        state.apply(FeedUpdate("LapCount", parseJson("""{"CurrentLap":$lap}""")))
        state.apply(FeedUpdate("TimingData", parseJson("""{"Lines":$lines}""")))
        return state
    }

    private val all = F1AlertKind.entries.toSet()

    @Test
    fun alertOnSessionStart() {
        val before = F1Live.from(running("{}", status = "Inactive", lap = 1), follow)
        val after = F1Live.from(running("{}", lap = 1), follow)
        val alerts = F1Alerts.diff(before, after, all)
        assertEquals(listOf(F1Alert.SessionStarted("Race", "Abu Dhabi Grand Prix", "start-11436")), alerts)
        // Seen for the first time mid-race: no start alert
        assertTrue(F1Alerts.diff(null, F1Live.from(running("{}", lap = 20), follow), all).isEmpty())
        // Turned off: nothing
        assertTrue(F1Alerts.diff(before, after, all - F1AlertKind.SESSION_START).isEmpty())
    }

    @Test
    fun alertOnSafetyCarAndRedFlagOnly() {
        val clear = F1Live.from(running("{}"), follow)
        val sc = F1Live.from(running("{}", track = "4"), follow)
        val red = F1Live.from(running("{}", track = "5"), follow)
        val vsc = F1Live.from(running("{}", track = "6"), follow)
        val vscEnding = F1Live.from(running("{}", track = "7"), follow)
        val yellow = F1Live.from(running("{}", track = "2"), follow)
        assertEquals(TrackStatus.SAFETY_CAR, (F1Alerts.diff(clear, sc, all).single() as F1Alert.TrackNeutralised).status)
        assertEquals(TrackStatus.RED_FLAG, (F1Alerts.diff(sc, red, all).single() as F1Alert.TrackNeutralised).status)
        assertEquals(TrackStatus.VSC, (F1Alerts.diff(clear, vsc, all).single() as F1Alert.TrackNeutralised).status)
        assertTrue(F1Alerts.diff(vsc, vscEnding, all).isEmpty())
        assertTrue(F1Alerts.diff(sc, vsc, all).isEmpty())
        assertTrue(F1Alerts.diff(clear, yellow, all).isEmpty())
        assertTrue(F1Alerts.diff(sc, clear, all).isEmpty())
    }

    @Test
    fun alertWhenAFollowedDriverOvertakesOrIsOvertaken() {
        val before = F1Live.from(running("""{"1":{"Position":"4"},"63":{"Position":"5"}}"""), follow)
        val after = F1Live.from(running("""{"1":{"Position":"3"},"12":{"Position":"4"}}"""), follow)
        val alert = F1Alerts.diff(before, after, all).filterIsInstance<F1Alert.PositionChange>().single { it.code == "NOR" }
        assertEquals(4, alert.from)
        assertEquals(3, alert.to)
        assertTrue(alert.gained)
        // Pit stops shuffle the order: no alert
        val pitted = F1Live.from(running("""{"1":{"Position":"9","NumberOfPitStops":2,"InPit":true}}"""), follow)
        assertTrue(F1Alerts.diff(before, pitted, all).none { it is F1Alert.PositionChange && it.code == "NOR" })
        // Under the safety car: no alert
        val underSc = F1Live.from(running("""{"1":{"Position":"6"}}""", track = "4"), follow)
        assertTrue(F1Alerts.diff(before, underSc, all).none { it is F1Alert.PositionChange })
        // Not followed: no alert
        assertTrue(F1Alerts.diff(before, after, all).none { it is F1Alert.PositionChange && it.code == "ANT" })
    }

    @Test
    fun alertWhenAFollowedDriverRetires() {
        val before = F1Live.from(running("{}"), follow)
        val after = F1Live.from(running("""{"1":{"Retired":true}}"""), follow)
        assertEquals(listOf(F1Alert.Retired("NOR", 10, "retired-11436-1")), F1Alerts.diff(before, after, all))
    }

    @Test
    fun alertOnTheFinalResult() {
        val before = F1Live.from(running("{}", lap = 58), follow)
        val after = F1Live.from(F1Fixtures.subscribeState(), follow)
        val result = F1Alerts.diff(before, after, all).filterIsInstance<F1Alert.FinalResult>().single()
        assertEquals(listOf("VER", "PIA", "ANT"), result.podium.map { it.code })
        assertEquals("final-11436", result.id)
        assertTrue(result.followed.any { it.code == "NOR" && it.position == 4 })
        // Already over: not again
        assertTrue(F1Alerts.diff(after, after, all).isEmpty())
    }
}
