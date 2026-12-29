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

/** The OpenF1 fallback, on the captured rows of the same race. */
class OpenF1Test {

    private fun converted(): F1State {
        val conv = OpenF1.Converter()
        val updates = ArrayList<FeedUpdate>()
        for (endpoint in listOf("drivers", "position", "intervals", "laps", "race_control")) {
            updates += conv.convert(endpoint, OpenF1.rows(F1Fixtures.text("oa_$endpoint.json")))
        }
        val state = F1State()
        updates.sortedBy { it.utc ?: 0L }.forEach { state.apply(it) }
        conv.convert("session_result", OpenF1.rows(F1Fixtures.text("oa_session_result.json"))).forEach { state.apply(it) }
        return state
    }

    @Test
    fun driversPositionsAndGrid() {
        val live = F1Live.from(converted(), F1Follow(drivers = setOf("NOR")))
        assertEquals(22, live.order.size)
        assertEquals(listOf("VER", "PIA", "ANT"), live.order.take(3).map { it.code })
        val nor = live.followed.single()
        assertEquals("McLaren", nor.team)
        assertEquals(5, nor.position)
        assertEquals(7, nor.grid) // its first OpenF1 position, before the start
        assertEquals(2, nor.gained)
        assertTrue(live.car("77")!!.retired) // DNF in the session result
    }

    @Test
    fun lapsBecomeLapCountAndBestLaps() {
        val live = F1Live.from(converted())
        assertEquals(58, live.lap)
        assertEquals(F1FastestLap("VER", "1:27.335", 36), live.fastestLap) // laps fixture holds cars 1 and 3
        assertEquals("1:27.949", live.car("1")!!.bestLap)
    }

    @Test
    fun raceControlSetsTrackAndSessionStatus() {
        val state = converted()
        val live = F1Live.from(state)
        assertEquals(SessionPhase.FINISHED, live.phase) // chequered flag
        assertEquals(TrackStatus.CLEAR, live.track)
        assertEquals(163, state["RaceControlMessages"]["Messages"].children().size)
        assertEquals("BLACK AND WHITE FLAG FOR CAR 63 (RUS) - TRACK LIMITS", live.latestMessage?.message)
    }

    @Test
    fun trackStatusFromRaceControl() {
        assertEquals(TrackStatus.VSC, OpenF1.trackStatus("SafetyCar", null, null, "VSC DEPLOYED"))
        assertEquals(TrackStatus.VSC_ENDING, OpenF1.trackStatus("SafetyCar", null, null, "VSC ENDING"))
        assertEquals(TrackStatus.SAFETY_CAR, OpenF1.trackStatus("SafetyCar", null, null, "SAFETY CAR DEPLOYED"))
        assertEquals(TrackStatus.RED_FLAG, OpenF1.trackStatus("Flag", "RED", "Track", "RED FLAG"))
        assertEquals(TrackStatus.CLEAR, OpenF1.trackStatus("Flag", "CLEAR", "Track", "TRACK CLEAR"))
        assertNull(OpenF1.trackStatus("Flag", "YELLOW", "Sector", "YELLOW IN TRACK SECTOR 4"))
        assertNull(OpenF1.trackStatus("Other", null, null, "RACE START"))
        assertEquals("Started", OpenF1.sessionStatus("SessionStatus", null, "SESSION STARTED"))
        assertEquals("Finished", OpenF1.sessionStatus("Flag", "CHEQUERED", "CHEQUERED FLAG"))
    }

    @Test
    fun sessionAndUrls() {
        val ref = OpenF1.parseSession(
            """[{"session_key":11436,"session_name":"Race","session_type":"Race","date_start":"2026-12-06T13:00:00+00:00","date_end":"2026-12-06T15:00:00+00:00","location":"Yas Marina"}]""",
        )!!
        assertEquals("11436", ref.key)
        assertEquals(F1Time.parse("2026-12-06T13:00:00Z"), ref.start)
        val info = OpenF1.Converter().session(ref, "Abu Dhabi Grand Prix").single()
        val state = F1State().also { it.apply(info) }
        assertEquals("Abu Dhabi Grand Prix", F1Live.from(state).meeting)
        assertEquals(
            "https://api.openf1.org/v1/position?session_key=11436&date%3E2026-12-06T13:00:00Z",
            OpenF1.url("position", "11436", F1Time.parse("2026-12-06T13:00:00Z")),
        )
        assertEquals("https://api.openf1.org/v1/drivers?session_key=11436", OpenF1.url("drivers", "11436", 5L))
    }
}
