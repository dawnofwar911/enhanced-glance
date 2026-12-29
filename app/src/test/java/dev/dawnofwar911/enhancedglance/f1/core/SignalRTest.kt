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

class SignalRTest {

    @Test
    fun recordsEndWithTheSeparator() {
        assertEquals("{\"protocol\":\"json\",\"version\":1}\u001e", SignalR.handshake())
        assertEquals("{\"type\":6}\u001e", SignalR.PING)
        val sub = SignalR.subscribe(listOf("TimingData", "LapCount"))
        assertTrue(sub.endsWith("\u001e"))
        assertEquals(
            """{"type":1,"target":"Subscribe","arguments":[["TimingData","LapCount"]],"invocationId":"1"}""",
            sub.dropLast(1),
        )
    }

    @Test
    fun splitKeepsAPartialRecord() {
        val (records, rest) = SignalR.split("{}\u001e{\"type\":6}\u001e{\"type\":1,")
        assertEquals(listOf("{}", "{\"type\":6}"), records)
        assertEquals("{\"type\":1,", rest)
        assertEquals(emptyList<String>() to "", SignalR.split(""))
    }

    @Test
    fun parsesEachMessageType() {
        assertEquals(SignalR.Message.Handshake(null), SignalR.parse("{}"))
        assertEquals(SignalR.Message.Ping, SignalR.parse("""{"type":6}"""))
        assertEquals(SignalR.Message.Close("bye"), SignalR.parse("""{"type":7,"error":"bye"}"""))
        assertNull(SignalR.parse("nonsense"))
        val completion = SignalR.parse(F1Fixtures.text("subscribe_result.json")) as SignalR.Message.Completion
        assertEquals("1", completion.invocationId)
        assertTrue(completion.result!!.keys.containsAll(listOf("SessionInfo", "TimingData", "DriverList", "LapCount", "TrackStatus")))
    }

    @Test
    fun feedInvocationsBecomeUpdates() {
        val msg = SignalR.parse(
            """{"type":1,"target":"feed","arguments":["TrackStatus",{"Status":"4","Message":"SCDeployed"},"2026-12-06T13:20:00.123Z"]}""",
        )!!
        val updates = SignalR.updates(msg)
        assertEquals(1, updates.size)
        assertEquals("TrackStatus", updates[0].topic)
        assertEquals(F1Time.parse("2026-12-06T13:20:00.123Z"), updates[0].utc)
        assertTrue(SignalR.updates(SignalR.Message.Ping).isEmpty())
    }

    @Test
    fun negotiateTokenAndCookies() {
        assertEquals("abc+/=", SignalR.connectionToken("""{"negotiateVersion":1,"connectionToken":"abc+/=","availableTransports":[]}"""))
        assertNull(SignalR.connectionToken("{}"))
        assertEquals(
            "AWSALB=x1; AWSALBCORS=y2",
            SignalR.cookieHeader(listOf("AWSALB=x1; Expires=Tue; Path=/", "AWSALBCORS=y2; Path=/; SameSite=None; Secure")),
        )
        assertEquals("wss://livetiming.formula1.com/signalrcore?id=abc%2B%2F%3D", SignalR.socketUrl("abc+/="))
    }

    @Test
    fun timesInEveryShapeTheFeedsUse() {
        val t = 1796562211436L // 2026-12-06T13:03:31.436Z
        assertEquals(t, F1Time.parse("2026-12-06T13:03:31.436Z"))
        assertEquals(t, F1Time.parse("2026-12-06 13:03:31.436000+00:00"))
        assertEquals(t, F1Time.parse("2026-12-06T13:03:31.436"))
        assertEquals(1796562180000L, F1Time.parse("Sun 2026-12-06 1:03 PM GMT (UTC+00:00)"))
        assertNull(F1Time.parse(""))
        assertEquals(87.949, F1Time.lapSeconds("1:27.949")!!, 1e-9)
        assertEquals("1:27.949", F1Time.formatLap(87.949))
        assertEquals("+1.672", F1Time.formatGap(1.672))
    }
}
