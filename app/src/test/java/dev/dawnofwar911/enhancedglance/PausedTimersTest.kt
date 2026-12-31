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

package dev.dawnofwar911.enhancedglance

import dev.dawnofwar911.enhancedglance.smartspace.glance.PausedTimers
import dev.dawnofwar911.enhancedglance.smartspace.glance.PausedTimers.Source
import dev.dawnofwar911.enhancedglance.smartspace.glance.TimerViewsScan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A paused phone timer's time left (Samsung Clock, One UI 9: once paused, the chip's chronometer
 * is reset and no text holds the time, so the card said "Timer · Running").
 */
class PausedTimersTest {
    private val now = 1_800_000_000_000L

    @Test fun rememberedFromRunningIsEndLessWhenPaused() {
        val m = PausedTimers.Memory()
        m.onRunning("k", endsAt = now + 777_000L, now = now) // 12:57 left
        // paused 8 s later: the paused notification is posted then, first read 30 s later
        val left = m.onPaused("k", postedAt = now + 8_000L, now = now + 38_000L)
        assertEquals(769_000L, left) // 12:49
        // stays put however long it's paused
        assertEquals(769_000L, m.onPaused("k", postedAt = now + 8_000L, now = now + 600_000L))
        assertEquals(Source.REMEMBERED, m.pausedSource("k"))
    }

    @Test fun pauseFirstSeenNowWhenPostTimeIsOlder() {
        val m = PausedTimers.Memory()
        m.onRunning("k", endsAt = now + 600_000L, now = now + 10_000L)
        // a post time from before it was last seen running isn't the pause: the pause is first seen now
        assertEquals(500_000L, m.onPaused("k", postedAt = now, now = now + 100_000L))
    }

    @Test fun nothingRememberedWithoutARunningEnd() {
        val m = PausedTimers.Memory()
        assertNull(m.onPaused("k", postedAt = now, now = now))
        m.onRunning("k", endsAt = null, now = now) // ran with no known end
        assertNull(m.onPaused("k", postedAt = now + 1_000L, now = now + 1_000L))
        // an end already passed when paused isn't a time left
        m.onRunning("j", endsAt = now + 5_000L, now = now)
        assertNull(m.onPaused("j", postedAt = now + 9_000L, now = now + 9_000L))
    }

    @Test fun resumingForgetsThePausedTimeAndAFreshPauseRecomputes() {
        val m = PausedTimers.Memory()
        m.onRunning("k", endsAt = now + 600_000L, now = now)
        assertEquals(500_000L, m.onPaused("k", postedAt = now + 100_000L, now = now + 100_000L))
        // resumed 5 min later: 500 s left from then
        val resumedAt = now + 400_000L
        assertTrue(m.onRunning("k", endsAt = resumedAt + 500_000L, now = resumedAt))
        assertNull(m.entries["k"]!!.pausedRemaining)
        assertEquals(300_000L, m.onPaused("k", postedAt = resumedAt + 200_000L, now = resumedAt + 200_000L))
    }

    @Test fun runningUntimedAlsoForgetsThePause() {
        val m = PausedTimers.Memory()
        m.rememberPaused("k", 60_000L, Source.CHIP_TEXT, now)
        m.onRunning("k", endsAt = null, now = now + 1_000L)
        assertNull(m.onPaused("k", postedAt = now + 2_000L, now = now + 2_000L))
    }

    @Test fun sameRunningEndWithinJitterIsNoChange() {
        val m = PausedTimers.Memory()
        assertTrue(m.onRunning("k", now + 600_000L, now))
        assertFalse(m.onRunning("k", now + 600_400L, now + 5_000L))
        assertEquals(now, m.entries["k"]!!.seenAt)
    }

    @Test fun survivesARestart() {
        val m = PausedTimers.Memory()
        m.onRunning("k", endsAt = now + 777_000L, now = now)
        m.onPaused("k", postedAt = now + 8_000L, now = now + 9_000L)
        m.rememberPaused("j", 42_000L, Source.CHIP_TEXT, now)
        val restored = PausedTimers.Memory.decode(m.encode())
        assertEquals(769_000L, restored.onPaused("k", postedAt = now + 8_000L, now = now + 3_600_000L))
        assertEquals(42_000L, restored.onPaused("j", postedAt = now, now = now + 1_000L))
        assertEquals(Source.CHIP_TEXT, restored.pausedSource("j"))
        assertTrue(PausedTimers.Memory.decode("not json").entries.isEmpty())
        assertTrue(PausedTimers.Memory.decode(null).entries.isEmpty())
    }

    @Test fun retainDropsGoneAndStaleTimers() {
        val m = PausedTimers.Memory()
        m.onRunning("live", now + 60_000L, now)
        m.onRunning("gone", now + 60_000L, now)
        assertTrue(m.retain(setOf("live"), now))
        assertEquals(setOf("live"), m.entries.keys)
        assertFalse(m.retain(setOf("live"), now + 1_000L))
        assertTrue(m.retain(setOf("live"), now + PausedTimers.MAX_AGE_MS + 1))
        assertTrue(m.entries.isEmpty())
    }

    @Test fun resolveOrder() {
        // remembered beats everything
        assertEquals(PausedTimers.Result(769_000L, Source.REMEMBERED),
            PausedTimers.resolve(769_000L, listOf("12:48"), 5_000L, listOf("15 m")))
        // a bare m:ss in the chip view is the time left; a text with no time is skipped
        assertEquals(PausedTimers.Result(769_000L, Source.CHIP_TEXT),
            PausedTimers.resolve(null, listOf("Timer", "12:49"), 5_000L, listOf("15 m")))
        assertEquals(PausedTimers.Result(3_723_000L, Source.CHIP_TEXT),
            PausedTimers.resolve(null, listOf("1:02:03"), null, emptyList()))
        assertEquals(PausedTimers.Result(5_000L, Source.STOPPED_CHRONOMETER),
            PausedTimers.resolve(null, listOf("Timer"), 5_000L, listOf("15 m")))
        assertEquals(PausedTimers.Result(900_000L, Source.INFO_DURATION),
            PausedTimers.resolve(null, emptyList(), null, listOf("Timer", "15 m")))
        assertEquals(PausedTimers.Result(null, Source.NONE),
            PausedTimers.resolve(null, listOf("Timer"), null, listOf("Timer")))
    }

    @Test fun stoppedChronometerLeft() {
        // paused with 12:49 left: base = elapsed when posted + 769 s, not started
        assertEquals(769_000L, PausedTimers.stoppedLeft(base = 2_769_000L, countDown = true, started = false, elapsedAtPost = 2_000_000L))
        assertEquals(769_000L, PausedTimers.stoppedLeft(2_769_000L, countDown = null, started = false, elapsedAtPost = 2_000_000L))
        // running, counting up, nothing left (Samsung's paused chip: base reset to now)
        assertNull(PausedTimers.stoppedLeft(2_769_000L, true, started = true, elapsedAtPost = 2_000_000L))
        assertNull(PausedTimers.stoppedLeft(2_769_000L, countDown = false, started = false, elapsedAtPost = 2_000_000L))
        assertNull(PausedTimers.stoppedLeft(2_000_000L, true, started = false, elapsedAtPost = 2_000_000L))
    }

    // --- the chip view's texts, read from its parcel ---

    private class FakeParcel {
        val bytes = java.io.ByteArrayOutputStream()
        fun int(v: Int) = apply { for (i in 0 until 4) bytes.write((v ushr (8 * i)) and 0xff) }
        fun long(v: Long) = apply { int((v and 0xffffffffL).toInt()); int((v ushr 32).toInt()) }
        fun pad() = apply { while (bytes.size() % 4 != 0) bytes.write(0) }
        fun string8(s: String) = apply {
            val b = s.toByteArray(Charsets.UTF_8)
            int(b.size); bytes.write(b); bytes.write(0); pad()
        }
        fun string16(s: String) = apply {
            int(s.length)
            s.forEach { c -> bytes.write(c.code and 0xff); bytes.write(c.code ushr 8) }
            bytes.write(0); bytes.write(0); pad()
        }
        fun words(): IntArray {
            val b = bytes.toByteArray()
            return IntArray(b.size / 4) { i ->
                (0 until 4).fold(0) { acc, k -> acc or ((b[i * 4 + k].toInt() and 0xff) shl (8 * k)) }
            }
        }
    }

    @Test fun readsChipTextsFromAndroid12PlusParcel() {
        // RemoteViews header, then setText reflection actions: CHAR_SEQUENCE (10), TextUtils kind 1, String8
        val p = FakeParcel().int(2).string8("com.example.clock").int(0x7f0d0042).int(0).int(0)
        p.int(2).int(0x7f0a0010).string8("setText").int(10).int(1).string8("Timer")
        p.int(2).int(0x7f0a0011).string8("setText").int(10).int(1).string8("12:49")
        p.int(2).int(0x7f0a0020).string8("setBase").int(6).long(5_000_000L)
        val texts = TimerViewsScan.texts(p.words())
        assertEquals(listOf("Timer", "12:49"), texts)
        assertEquals(PausedTimers.Result(769_000L, Source.CHIP_TEXT), PausedTimers.resolve(null, texts, null, emptyList()))
    }

    @Test fun readsChipTextsFromOlderString16Parcel() {
        val p = FakeParcel()
        p.int(2).int(7).string16("setText").int(10).int(1).string16("1:02:03")
        p.int(2).int(8).string16("setText").int(10).int(0).string16("Timer").int(0) // spanned, no spans
        assertEquals(listOf("1:02:03", "Timer"), TimerViewsScan.texts(p.words()))
    }

    @Test fun chipTextWithoutKindWordAndNoTexts() {
        val p = FakeParcel().int(2).int(7).string8("setText").int(10).string8("Paused")
        assertEquals(listOf("Paused"), TimerViewsScan.texts(p.words()))
        assertTrue(TimerViewsScan.texts(IntArray(0)).isEmpty())
        assertTrue(TimerViewsScan.texts(FakeParcel().int(2).int(7).string8("setText").words()).isEmpty())
        val noText = FakeParcel().int(2).int(7).string8("setBase").int(6).long(1L)
        assertTrue(TimerViewsScan.texts(noText.words()).isEmpty())
    }
}
