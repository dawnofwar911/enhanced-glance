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

import dev.dawnofwar911.enhancedglance.smartspace.glance.LiveTimerExtras
import dev.dawnofwar911.enhancedglance.smartspace.glance.LiveTimerExtras.Found
import dev.dawnofwar911.enhancedglance.smartspace.glance.LiveTimerExtras.Opaque
import dev.dawnofwar911.enhancedglance.smartspace.glance.LiveTimerExtras.Views
import dev.dawnofwar911.enhancedglance.smartspace.glance.TimerSources
import dev.dawnofwar911.enhancedglance.smartspace.glance.TimerViewsScan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sample extras shaped like One UI Live Notification / Now Bar and Android 16 Live Update timers. */
class LiveTimerExtrasTest {
    private val wall = 1_800_000_000_000L
    private val elapsed = 400_000_000L // ~4.6 days of uptime
    private val posted = wall - 8_000L

    private fun find(extras: Map<String, Any?>) = LiveTimerExtras.find(extras, wall, elapsed, posted)

    /** Title only, as Samsung Clock's timer looked to build 213 (no time anywhere). */
    private val bare = mapOf<String, Any?>("android.title" to "Timer", "android.showChronometer" to false)

    @Test fun samsungOngoingActivityChronometerBaseIsTheEnd() {
        val extras = bare + mapOf(
            "android.ongoingActivityChronometerBase" to elapsed + 272_000L,
            "android.ongoingActivityChronometerCountdown" to true,
            "android.ongoingActivityChronometerStart" to true,
            "android.ongoingActivityChronometerSpeed" to 1.0f,
        )
        assertEquals(Found(wall + 272_000L, null, false, "android.ongoingActivityChronometerBase"), find(extras))
    }

    @Test fun aStoppedChronometerIsPausedWithTimeLeft() {
        val extras = bare + mapOf(
            "android.ongoingActivityChronometerBase" to elapsed + 90_000L,
            "android.ongoingActivityChronometerCountdown" to true,
            "android.ongoingActivityChronometerStart" to false,
        )
        val found = find(extras)!!
        assertTrue(found.stopped)
        assertEquals(90_000L, found.remaining)
        assertNull(found.endsAt)
    }

    @Test fun aWallClockBaseIsReadToo() {
        val extras = bare + mapOf("android.ongoingActivityChronometerBase" to wall + 60_000L)
        assertEquals(wall + 60_000L, find(extras)!!.endsAt)
    }

    @Test fun aPassedBaseThatIsNotACountdownIsAStopwatch() {
        val extras = bare + mapOf(
            "android.ongoingActivityChronometerBase" to elapsed - 60_000L,
            "android.ongoingActivityChronometerCountdown" to false,
        )
        assertNull(find(extras))
    }

    @Test fun chipRemoteViewsNestedInABundleIsScanned() {
        val chip = Views(2048, TimerViewsScan.Chrono(base = elapsed + 125_000L, countDown = true, started = true))
        val extras = bare + mapOf(
            "sem.android.capsule" to mapOf("chipView" to chip, "chipIcon" to Opaque("Icon")),
        )
        val found = find(extras)!!
        assertEquals(wall + 125_000L, found.endsAt)
        assertEquals("sem.android.capsule/chipView", found.source)
    }

    @Test fun chronometerRemoteViewUnderTheAndroidPrefixIsScanned() {
        val chip = Views(1500, TimerViewsScan.Chrono(base = elapsed + 30_000L, countDown = null, started = null))
        val extras = bare + mapOf(
            "android.ongoingActivityNoti.chronometerRemoteView" to chip,
            "android.ongoingActivityNoti.chronometerRemoteViewPosition" to 1,
            "android.ongoingActivityNoti.style" to 1,
        )
        assertEquals(wall + 30_000L, find(extras)!!.endsAt)
    }

    @Test fun shortCriticalTextIsTheTimeLeftWhenPosted() {
        assertEquals(posted + 272_000L, find(bare + mapOf("android.shortCriticalText" to "4:32"))!!.endsAt)
        assertEquals(posted + 300_000L, find(bare + mapOf("android.shortCriticalText" to "5 min"))!!.endsAt)
    }

    @Test fun chipExpandedTextCountsDown() {
        val extras = bare + mapOf("android.ongoingActivityNoti.chipExpandedText" to "1:02:03")
        assertEquals(posted + 3_723_000L, find(extras)!!.endsAt)
    }

    @Test fun anInfoTextClockTimeIsNotTakenAsTimeLeft() {
        val extras = bare + mapOf(
            "android.ongoingActivityNoti.nowbarPrimaryInfo" to "19:58",
            "android.ongoingActivityNoti.primaryInfo" to "Timer",
        )
        assertNull(find(extras))
        val worded = bare + mapOf("android.ongoingActivityNoti.nowbarSecondaryInfo" to "4 min left")
        assertEquals(posted + 240_000L, find(worded)!!.endsAt)
    }

    @Test fun anEndTimeOrRemainingKeyIsRead() {
        assertEquals(wall + 50_000L, find(bare + mapOf("timerEndTime" to wall + 50_000L))!!.endsAt)
        assertEquals(posted + 70_000L, find(bare + mapOf("remainingMillis" to 70_000L))!!.endsAt)
    }

    @Test fun nothingInTheBareSamsungTimer() {
        assertNull(find(bare))
        assertNull(find(emptyMap()))
    }

    @Test fun dumpShowsNamesAndTypesNeverTexts() {
        val extras = mapOf(
            "android.title" to "Pasta",
            "android.text" to "4:32 left",
            "android.ongoingActivityChronometerBase" to elapsed + 272_000L,
            "android.ongoingActivityNoti.chipBgColor" to -16777216,
            "android.ongoingActivityNoti.chronometerRemoteView" to Views(2048, TimerViewsScan.Chrono(elapsed + 272_000L, true, true)),
            "android.ongoingActivityNoti.progressSegments" to listOf(mapOf("android.ongoingActivityNoti.progressSegments.segmentStart" to 0.0f)),
            "android.largeIcon" to Opaque("Icon"),
            "android.when" to "1800000060000",
            "sem.android.capsule" to mapOf("endTime" to wall + 272_000L),
        )
        val lines = LiveTimerExtras.dump(extras, wall, elapsed)
        val text = lines.joinToString("\n")
        assertFalse(text.contains("Pasta"))
        assertFalse(text.contains("4:32"))
        assertTrue(text.contains("android.title: text(5) no-time"))
        assertTrue(text.contains("android.text: text(9) time"))
        assertTrue(text.contains("*android.ongoingActivityChronometerBase: long uptime +272s"))
        assertTrue(text.contains("chronometer base=uptime +272s countDown=true started=true"))
        assertTrue(text.contains("android.largeIcon: Icon"))
        assertTrue(text.contains("android.when: text number wall +60s"))
        assertTrue(text.contains("list(1 of Bundle)"))
        assertTrue(text.contains("segmentStart: float 0.0"))
        assertTrue(text.contains("     *endTime: long wall +272s")) // nested under its bundle
    }

    @Test fun wordedDurations() {
        assertEquals(300_000L, TimerSources.durationFromText("5 min"))
        assertEquals(5_400_000L, TimerSources.durationFromText("1 h 30 m"))
        assertEquals(90_000L, TimerSources.durationFromText("90 seconds"))
        assertEquals(600_000L, TimerSources.durationFromText("10-minute timer"))
        assertEquals(900_000L, TimerSources.durationFromText("15 m / 7:58 am"))
        assertNull(TimerSources.durationFromText("7:58 am"))
        assertNull(TimerSources.durationFromText("Timer"))
        assertNull(TimerSources.durationFromText("4:32"))
    }

    @Test fun samsungLiveKeysWithOrWithoutAndroidPrefix() {
        assertTrue(TimerSources.isSamsungLiveKey("android.ongoingActivityNoti.secondaryInfo"))
        assertTrue(TimerSources.isSamsungLiveKey("android.ongoingActivityChronometerBase"))
        assertTrue(TimerSources.isSamsungLiveKey("ongoingActivityNoti.secondaryInfo"))
        assertFalse(TimerSources.isSamsungLiveKey("android.title"))
    }
}
