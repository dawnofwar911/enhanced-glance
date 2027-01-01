/*
 * Copyright (C) 2027 dawnofwar911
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

package dev.dawnofwar911.enhancedglance.smartspace.glance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimerEventLogTest {

    private fun event(key: String, kind: TimerEventLog.Kind, at: Long, post: Long = at) = TimerEventLog.Event(
        at = at, kind = kind, packageName = "com.sec.android.app.clockpackage", id = 1, key = key, postTime = post,
        channelId = "timer_alert", category = "alarm", flags = 0x2 or 0x4, fullScreen = true, deleteIntent = false,
        contentIntent = true, whenMs = at, showChronometer = false, countDown = false,
        actions = listOf("0:'Dismiss' sem=0 role=stop"), viewButtons = null, texts = listOf("title:times-up"),
        ringing = TimerRinging.Verdict(true, "Stop/Dismiss action; times-up text"),
    )

    @Test fun keepsTheLastTwentyAndTellsUpdatesApart() {
        TimerEventLog.clear()
        assertEquals(TimerEventLog.Kind.POSTED, TimerEventLog.kindOfPost("a"))
        TimerEventLog.record(event("a", TimerEventLog.Kind.POSTED, 1_000))
        assertEquals(TimerEventLog.Kind.UPDATED, TimerEventLog.kindOfPost("a"))
        TimerEventLog.record(event("a", TimerEventLog.Kind.REMOVED, 2_000))
        assertEquals(TimerEventLog.Kind.POSTED, TimerEventLog.kindOfPost("a"))
        repeat(30) { TimerEventLog.record(event("k$it", TimerEventLog.Kind.POSTED, 3_000L + it)) }
        assertEquals(TimerEventLog.MAX, TimerEventLog.snapshot().size)
        assertEquals("k29", TimerEventLog.snapshot().last().key)
        TimerEventLog.clear()
    }

    @Test fun printsFlagsActionsAndVerdicts() {
        TimerEventLog.clear()
        TimerEventLog.record(event("a", TimerEventLog.Kind.POSTED, 10_000, post = 9_000))
        TimerEventLog.verdict("a", 9_000, "ringing")
        val lines = TimerEventLog.lines(20_000).joinToString("\n")
        assertTrue(lines, lines.contains("posted com.sec.android.app.clockpackage id=1 ch=timer_alert cat=alarm flags=0x6(ongoing+insistent)"))
        assertTrue(lines, lines.contains("actions: 0:'Dismiss' sem=0 role=stop"))
        assertTrue(lines, lines.contains("ringing? yes (Stop/Dismiss action; times-up text) | EG: ringing"))
        assertTrue(lines, lines.contains("texts=title:times-up"))
        TimerEventLog.clear()
        assertTrue(TimerEventLog.lines(0).single().contains("none"))
    }
}
