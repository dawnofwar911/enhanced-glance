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
import org.junit.Assert.assertTrue
import org.junit.Test

/** The bundled 2026 Abu Dhabi race replay, played through the live state, card fields and alerts. */
class F1ReplayTest {
    private val replay = F1Replay.parse(F1Fixtures.replayText())
    private val follow = F1Follow(drivers = setOf("NOR"))
    private fun at(utc: String) = F1Time.parse(utc)!! - replay.t0

    @Test
    fun header() {
        assertEquals("2026 Abu Dhabi Grand Prix · Race", replay.name)
        assertEquals(F1Time.parse("2026-12-06T13:01:00Z"), replay.t0)
        assertTrue(replay.durationMs in 95 * MINUTE..98 * MINUTE)
        assertTrue(replay.events.zipWithNext().all { (a, b) -> a.offsetMs <= b.offsetMs })
    }

    @Test
    fun beforeTheStart() {
        val live = F1Live.from(F1State(replay.initial), follow)
        assertEquals(SessionPhase.NOT_STARTED, live.phase)
        assertEquals(58, live.totalLaps)
        assertEquals(22, live.order.size)
        assertEquals(7, live.followed.single().grid)
    }

    @Test
    fun virtualSafetyCarsAtTheirTimes() {
        assertEquals(TrackStatus.VSC, F1Live.from(replay.stateAt(at("2026-12-06T13:05:40Z"))).track)
        assertEquals(TrackStatus.CLEAR, F1Live.from(replay.stateAt(at("2026-12-06T13:10:00Z"))).track)
        assertEquals(TrackStatus.VSC, F1Live.from(replay.stateAt(at("2026-12-06T14:01:00Z"))).track)
        assertEquals(TrackStatus.VSC_ENDING, F1Live.from(replay.stateAt(at("2026-12-06T14:02:05Z"))).track)
    }

    @Test
    fun midRace() {
        val live = F1Live.from(replay.stateAt(at("2026-12-06T13:45:00Z")), follow)
        assertEquals(SessionPhase.RUNNING, live.phase)
        assertTrue(live.lap!! in 25..30)
        assertTrue(live.leaderGap!!.startsWith("+"))
        assertTrue(live.fastestLap != null)
    }

    @Test
    fun theEnd() {
        val live = F1Live.from(replay.stateAt(replay.durationMs), follow)
        assertTrue(live.phase.isOver)
        assertEquals(58, live.lap)
        assertEquals("VER", live.leader?.code)
        assertEquals("+1.672", live.leaderGap)
        assertEquals(F1FastestLap("VER", "1:27.335", 36), live.fastestLap)
        val nor = live.followed.single()
        assertEquals(5, nor.position)
        assertEquals(2, nor.gained)
        assertEquals(1, nor.pitStops)
        assertEquals(setOf("BOR", "BOT", "LIN"), live.order.filter { it.retired }.map { it.code }.toSet())
    }

    @Test
    fun cursorOnlyGoesForward() {
        val cursor = F1Replay.Cursor(replay)
        val first = cursor.advanceTo(10 * MINUTE)
        assertTrue(first > 0)
        assertEquals(0, cursor.advanceTo(5 * MINUTE))
        assertFalse(cursor.finished)
        cursor.advanceTo(replay.durationMs)
        assertTrue(cursor.finished)
        assertEquals(F1Live.from(replay.stateAt(replay.durationMs)), F1Live.from(cursor.state))
    }

    @Test
    fun speeds() {
        assertEquals(listOf(10, 30, 60), F1Replay.SPEEDS)
        val start = 1_000_000L
        assertEquals(10 * MINUTE, replay.offsetAt(start, 10, start + MINUTE))
        assertEquals(60 * MINUTE, replay.offsetAt(start, 60, start + MINUTE))
        assertEquals(replay.durationMs, replay.offsetAt(start, 60, start + 3 * HOUR))
        assertEquals(0L, replay.offsetAt(start, 30, start - 5))
    }

    @Test
    fun previewNamesTheMeetingLikeTheCard() {
        // The preview plays at 60x, one of the developer speeds, and names the meeting as cards do.
        assertTrue(F1Replay.PREVIEW_SPEED in F1Replay.SPEEDS)
        assertEquals("Abu Dhabi GP", F1Replay.shortMeeting("Abu Dhabi Grand Prix", "anything"))
        assertEquals("Abu Dhabi GP", F1Replay.shortMeeting(null, "2026 Abu Dhabi Grand Prix · Race"))
        assertEquals("Abu Dhabi GP", F1Replay.shortMeeting(" ", "2026 Abu Dhabi Grand Prix · Race"))
        // The bundled replay at preview speed: the race in a couple of minutes.
        assertTrue(replay.durationMs / F1Replay.PREVIEW_SPEED < 3 * MINUTE)
    }

    @Test
    fun encodeRoundTrips() {
        val back = F1Replay.parse(replay.encode())
        assertEquals(replay.events.size, back.events.size)
        assertEquals(F1Live.from(replay.stateAt(replay.durationMs)), F1Live.from(back.stateAt(back.durationMs)))
    }

    @Test
    fun alertsThroughTheWholeRace() {
        val cursor = F1Replay.Cursor(replay)
        var previous: F1Live? = F1Live.from(cursor.state, follow)
        val alerts = ArrayList<F1Alert>()
        var offset = 0L
        while (!cursor.finished) {
            offset += 30_000L // the job-mode cadence at 1x
            cursor.advanceTo(offset)
            val current = F1Live.from(cursor.state, follow)
            alerts += F1Alerts.diff(previous, current, F1AlertKind.entries.toSet())
            previous = current
        }
        assertEquals(1, alerts.count { it is F1Alert.SessionStarted })
        assertEquals(2, alerts.count { it is F1Alert.TrackNeutralised })
        assertEquals(1, alerts.count { it is F1Alert.FinalResult })
        assertTrue(alerts.filterIsInstance<F1Alert.PositionChange>().all { it.code == "NOR" })
        assertTrue(alerts.any { it is F1Alert.PositionChange })
        assertEquals(alerts.size, alerts.map { it.id }.toSet().size)
    }

    @Test
    fun buildCoalescesIntoBuckets() {
        val t0 = 1_000_000L
        val updates = listOf(
            FeedUpdate("LapCount", parseJson("""{"CurrentLap":0,"TotalLaps":3}"""), t0 - 1),
            FeedUpdate("TimingData", parseJson("""{"Lines":{"1":{"Position":"2"}}}"""), t0 + 1_000),
            FeedUpdate("TimingData", parseJson("""{"Lines":{"1":{"GapToLeader":"+1.0"}}}"""), t0 + 4_000),
            FeedUpdate("TrackStatus", parseJson("""{"Status":"4"}"""), t0 + 4_500),
            FeedUpdate("TimingData", parseJson("""{"Lines":{"1":{"Position":"1"}}}"""), t0 + 12_000),
        )
        val built = F1Replay.build("t", t0, updates, bucketMs = 10_000)
        assertEquals(3, built.events.size)
        assertEquals(parseJson("""{"CurrentLap":0,"TotalLaps":3}"""), built.initial["LapCount"])
        assertEquals(parseJson("""{"Lines":{"1":{"Position":"2","GapToLeader":"+1.0"}}}"""), built.events[0].patch)
        assertEquals(1, F1Live.from(built.stateAt(built.durationMs)).car("1")!!.position)
    }
}
