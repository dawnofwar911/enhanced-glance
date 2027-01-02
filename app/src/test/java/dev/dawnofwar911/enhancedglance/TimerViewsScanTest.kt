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

import dev.dawnofwar911.enhancedglance.smartspace.glance.TimerViewsScan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Sample parcels of the RemoteViews a clock app's timer notification carries (Samsung Clock's
 * Now Bar chip, `ongoingActivityNoti.chronometerRemoteView`), written the way Parcel lays them out:
 * action tag, view id, method name (String8 on Android 12+, String16 before), type, value.
 */
class TimerViewsScanTest {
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

    // RemoteViews header noise: application info, layout id, a binder (reads as 0), a text action.
    private fun header(p: FakeParcel) = p.int(2).string8("com.example.clock").int(0x7f0d0042).int(0).int(0)
        .int(2).int(0x7f0a0010).string8("setText").int(10).string8("Timer")

    @Test fun readsSamsungChipChronometerFromString8Parcel() {
        val elapsedNow = 5_000_000L
        val base = elapsedNow + 532_000L // status bar shows 08:52 left
        val p = FakeParcel()
        header(p)
        p.int(2).int(0x7f0a0020).string8("setBase").int(6).long(base)
        p.int(2).int(0x7f0a0020).string8("setFormat").int(9).string8("%s")
        p.int(2).int(0x7f0a0020).string8("setStarted").int(1).int(1)
        p.int(2).int(0x7f0a0020).string8("setCountDown").int(1).int(1)
        val chrono = TimerViewsScan.scan(p.words())!!
        assertEquals(base, chrono.base)
        assertEquals(true, chrono.countDown)
        assertEquals(true, chrono.started)
        val wallNow = 1_800_000_000_000L
        assertEquals(wallNow + 532_000L, TimerViewsScan.endsAt(chrono, wallNow, elapsedNow))
    }

    @Test fun readsOlderString16Parcel() {
        val p = FakeParcel()
        p.int(2).int(7).string16("setBase").int(6).long(9_000_000L)
        p.int(2).int(7).string16("setCountDown").int(1).int(1)
        val chrono = TimerViewsScan.scan(p.words())!!
        assertEquals(9_000_000L, chrono.base)
        assertEquals(true, chrono.countDown)
        assertNull(chrono.started)
    }

    @Test fun largeBasesKeepTheirHighWord() {
        val base = 0x1_2345_6789L
        val p = FakeParcel().int(2).int(1).string8("setBase").int(6).long(base)
        assertEquals(base, TimerViewsScan.scan(p.words())!!.base)
    }

    /** When a chronometer's base says the timer ends (nowWall 10 000 000, nowElapsed 1 000 000). */
    @Test fun endsAtFromTheBase() {
        data class Row(val why: String, val chrono: TimerViewsScan.Chrono, val endsAt: Long?)
        val rows = listOf(
            Row("future base counts down even without the flag", TimerViewsScan.Chrono(1_060_000L, countDown = null, started = true), 10_060_000L),
            Row("past base counting up is a stopwatch", TimerViewsScan.Chrono(900_000L, countDown = false, started = true), null),
            Row("past base, direction unknown: a stopwatch", TimerViewsScan.Chrono(900_000L, countDown = null, started = true), null),
            Row("past base counting down has ended", TimerViewsScan.Chrono(990_000L, countDown = true, started = true), 9_990_000L),
            Row("a base more than a day away is ignored", TimerViewsScan.Chrono(1_000_000L + 2 * 86_400_000L, countDown = true, started = true), null),
        )
        for (r in rows) assertEquals(r.why, r.endsAt, TimerViewsScan.endsAt(r.chrono, nowWall = 10_000_000L, nowElapsed = 1_000_000L))
    }

    @Test fun noChronometerNoResult() {
        val p = FakeParcel()
        header(p)
        assertNull(TimerViewsScan.scan(p.words()))
        assertNull(TimerViewsScan.scan(IntArray(0)))
        // a truncated name at the very end doesn't read past the parcel
        assertNull(TimerViewsScan.scan(FakeParcel().int(7).words()))
    }

    // --- the chip view's texts (a paused timer's time left, see PausedTimersTest.resolveOrder) ---

    @Test fun readsChipTextsFromAndroid12PlusParcel() {
        // RemoteViews header, then setText reflection actions: CHAR_SEQUENCE (10), TextUtils kind 1, String8
        val p = FakeParcel().int(2).string8("com.example.clock").int(0x7f0d0042).int(0).int(0)
        p.int(2).int(0x7f0a0010).string8("setText").int(10).int(1).string8("Timer")
        p.int(2).int(0x7f0a0011).string8("setText").int(10).int(1).string8("12:49")
        p.int(2).int(0x7f0a0020).string8("setBase").int(6).long(5_000_000L)
        assertEquals(listOf("Timer", "12:49"), TimerViewsScan.texts(p.words()))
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
