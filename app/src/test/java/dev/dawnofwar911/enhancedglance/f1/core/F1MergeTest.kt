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

class F1MergeTest {

    private fun merge(target: String?, patch: String) =
        F1Merge.merge(target?.let { parseJson(it) }, parseJson(patch)).toString()

    @Test
    fun objectsMergeKeyByKey() {
        assertEquals(
            """{"a":1,"b":{"c":2,"d":4},"e":5}""",
            merge("""{"a":1,"b":{"c":2,"d":3}}""", """{"b":{"d":4},"e":5}"""),
        )
    }

    @Test
    fun objectPatchOntoArrayAddressesByIndex() {
        // F1 appends race control messages as {"Messages": {"2": {...}}}
        assertEquals(
            """{"Messages":[{"m":"a"},{"m":"B","x":1},{"m":"c"}]}""",
            merge("""{"Messages":[{"m":"a"},{"m":"b","x":1}]}""", """{"Messages":{"1":{"m":"B"},"2":{"m":"c"}}}"""),
        )
    }

    @Test
    fun indexPastTheEndGrowsTheArray() {
        assertEquals("""[1,null,3]""", merge("""[1]""", """{"2":3}"""))
    }

    @Test
    fun deletedRemovesKeysAndKeyframeMarkerIsDropped() {
        assertEquals("""{"b":2,"c":3}""", merge("""{"a":1,"b":2,"_kf":true}""", """{"_deleted":["a"],"c":3,"_kf":true}"""))
        assertEquals("""[1,3]""", merge("""[1,2,3]""", """{"_deleted":[1]}"""))
    }

    @Test
    fun primitivesAndArraysReplace() {
        assertEquals("""{"a":[9]}""", merge("""{"a":[1,2]}""", """{"a":[9]}"""))
        assertEquals("""{"a":"x"}""", merge("""{"a":{"b":1}}""", """{"a":"x"}"""))
        assertEquals("""{"a":1}""", merge(null, """{"a":1}"""))
    }

    @Test
    fun feedPatchesMoveACarInTheCapturedState() {
        val state = F1Fixtures.subscribeState()
        assertEquals(4, F1Live.from(state).car("1")?.position)
        state.apply(FeedUpdate("TimingData", parseJson("""{"Lines":{"1":{"Position":"3","GapToLeader":"+2.100","NumberOfPitStops":2}}}"""), 1L))
        val car = F1Live.from(state).car("1")!!
        assertEquals(3, car.position)
        assertEquals("+2.100", car.gapToLeader)
        assertEquals(2, car.pitStops)
        assertEquals("1:27.949", car.bestLap) // untouched fields stay
        assertEquals(1L, state.updatedAt)
    }

    @Test
    fun raceControlMessagesAppendThroughTheFeed() {
        val state = F1Fixtures.subscribeState()
        val count = state["RaceControlMessages"]["Messages"].children().size
        state.apply(FeedUpdate("RaceControlMessages", parseJson("""{"Messages":{"$count":{"Utc":"2026-12-06T14:40:00","Category":"Other","Message":"TEST"}}}""")))
        assertEquals(count + 1, state["RaceControlMessages"]["Messages"].children().size)
        assertEquals("TEST", F1Live.from(state).latestMessage?.message)
    }

    @Test
    fun stateRoundTripsThroughJson() {
        val state = F1Fixtures.subscribeState()
        val back = F1State.fromJson(state.toJson())!!
        assertEquals(F1Live.from(state), F1Live.from(back))
        assertNull(F1State.fromJson("not json"))
    }

    @Test
    fun compressedTopicsAreIgnored() {
        val state = F1State()
        state.apply(FeedUpdate("CarData.z", parseJson("\"abc\"")))
        assertTrue(state.isEmpty)
        state.apply(FeedUpdate("LapCount", parseJson("""{"CurrentLap":3}""")))
        assertFalse(state.isEmpty)
    }
}
