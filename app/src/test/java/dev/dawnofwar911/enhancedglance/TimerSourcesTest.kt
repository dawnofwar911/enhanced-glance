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

import dev.dawnofwar911.enhancedglance.smartspace.glance.TimerSources
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimerSourcesTest {
    @Test fun knownAndClockNamedAppsAreClockApps() {
        assertTrue(TimerSources.isClockApp("com.sec.android.app.clockpackage"))
        assertTrue(TimerSources.isClockApp("com.google.android.deskclock"))
        assertTrue(TimerSources.isClockApp("org.fossify.clock"))
        assertTrue(TimerSources.isClockApp("com.oneplus.deskclock"))
        assertTrue(TimerSources.isClockApp("com.coloros.alarmclock"))
        assertTrue(TimerSources.isClockApp("com.example.kitchentimer"))
        assertFalse(TimerSources.isClockApp("com.whatsapp"))
        assertFalse(TimerSources.isClockApp("clock.example")) // the first segment alone doesn't count
    }

    @Test fun anyAppsAlarmOrStopwatchNotificationIsLookedAt() {
        assertTrue(TimerSources.mayDrawTimer("com.example.cooking", "alarm", ongoing = false, mentionsTimer = false))
        assertTrue(TimerSources.mayDrawTimer("com.example.workout", "stopwatch", ongoing = true, mentionsTimer = false))
        assertTrue(TimerSources.mayDrawTimer("com.example.cooking", "progress", ongoing = true, mentionsTimer = true))
        assertFalse(TimerSources.mayDrawTimer("com.example.cooking", "progress", ongoing = false, mentionsTimer = true))
        assertFalse(TimerSources.mayDrawTimer("com.example.chat", "msg", ongoing = true, mentionsTimer = true))
        assertFalse(TimerSources.mayDrawTimer("com.example.music", "transport", ongoing = true, mentionsTimer = false))
    }

    @Test fun textTimesOnlyFromClockAppsOngoingTimers() {
        assertTrue(TimerSources.mayWriteTimer("org.fossify.clock", null, ongoing = true, mentionsTimer = true))
        assertFalse(TimerSources.mayWriteTimer("org.fossify.clock", "stopwatch", ongoing = true, mentionsTimer = true))
        assertFalse(TimerSources.mayWriteTimer("org.fossify.clock", null, ongoing = false, mentionsTimer = true))
        assertFalse(TimerSources.mayWriteTimer("com.example.cooking", "alarm", ongoing = true, mentionsTimer = true))
    }

    @Test fun timerWordingExcludesAlarms() {
        assertTrue(TimerSources.mentionsTimer("Timer 4:32"))
        assertFalse(TimerSources.mentionsTimer("Alarm timer 7:00"))
        assertFalse(TimerSources.mentionsTimer("Stopwatch"))
    }

    @Test fun listenerRedrawsForWiderSources() {
        assertTrue(TimerSources.mayAffectTimers("org.fossify.clock", null))
        assertTrue(TimerSources.mayAffectTimers("com.example.workout", "stopwatch"))
        assertFalse(TimerSources.mayAffectTimers("com.example.chat", "msg"))
    }
}
