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

import dev.dawnofwar911.enhancedglance.smartspace.glance.TimerActions.Action
import dev.dawnofwar911.enhancedglance.smartspace.glance.TimerActions.Role
import dev.dawnofwar911.enhancedglance.smartspace.glance.TimerActions.State
import dev.dawnofwar911.enhancedglance.smartspace.glance.TimerRinging.Signals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Samsung-like ringing timers, and the alarms that must never read as one. */
class TimerRingingTest {

    private fun roles(vararg titles: String) = titles.map { TimerActions.classify(it) }

    private fun samsung(
        vararg titles: String,
        category: String? = null,
        channel: String? = "Timer",
        fullScreen: Boolean = false,
        insistent: Boolean = false,
        viewRoles: List<Role> = emptyList(),
        timesUp: Boolean = false,
        timerWords: Boolean = false,
        alarmWords: Boolean = false,
        atEnd: Boolean = false,
        wasTimer: Boolean = false,
    ) = Signals(
        isClockApp = true,
        category = category,
        channelId = channel,
        fullScreen = fullScreen,
        insistent = insistent,
        roles = roles(*titles),
        viewRoles = viewRoles,
        timesUpText = timesUp,
        timerWords = timerWords,
        alarmWords = alarmWords,
        postedAtTimerEnd = atEnd,
        wasTimer = wasTimer,
    )

    private fun ringing(s: Signals) = TimerRinging.classify(s).ringing

    @Test fun finishedWithDismissOnly() {
        // Samsung's finished timer: Dismiss and nothing else, even with EG not seeing it run first
        assertTrue(ringing(samsung("Dismiss", channel = "timer_alert")))
        assertTrue(ringing(samsung("Dismiss", channel = "notification_channel_id", timerWords = true)))
        assertTrue(ringing(samsung("Dismiss", channel = null, atEnd = true)))
    }

    @Test fun finishedWithDismissAndRestart() {
        assertTrue(ringing(samsung("Dismiss", "Restart", channel = null, wasTimer = true)))
        assertTrue(ringing(samsung("Stop", "Restart", channel = "Timer")))
        val picks = TimerActions.pick(State.RINGING, listOf(Action(0, "Dismiss"), Action(1, "Restart")))
        assertEquals(listOf(Role.STOP, Role.RESTART), picks.map { it.role })
        assertTrue(picks[0].primary)
    }

    @Test fun fullScreenAlarmCategoryTimer() {
        // No actions at all (buttons drawn in its own view or a full-screen ringing screen)
        assertTrue(ringing(samsung(category = "alarm", channel = null, fullScreen = true, timerWords = true)))
        assertTrue(ringing(samsung(category = "alarm", channel = null, fullScreen = true, wasTimer = true)))
        assertTrue(ringing(samsung(channel = null, insistent = true, atEnd = true)))
        assertTrue(ringing(samsung(channel = null, viewRoles = listOf(Role.STOP, Role.RESTART), timesUp = true)))
        // The same notification updated from running to finished: only end-a-timer buttons left
        assertTrue(ringing(samsung("Cancel", category = "alarm", channel = null, wasTimer = true)))
    }

    @Test fun alarmsAreExcluded() {
        // Snooze marks an alarm, whatever else
        assertFalse(ringing(samsung("Snooze", "Dismiss", category = "alarm", fullScreen = true, timerWords = true)))
        assertFalse(ringing(samsung("Dismiss", category = "alarm", channel = "alarm_alert", fullScreen = true)))
        assertFalse(ringing(samsung("Dismiss", category = "alarm", channel = null, fullScreen = true, alarmWords = true)))
        // Rings, but nothing says timer
        assertFalse(ringing(samsung("Dismiss", category = "alarm", channel = null, fullScreen = true)))
    }

    @Test fun runningAndPausedTimersAreNotRinging() {
        assertFalse(ringing(samsung("Pause", "Cancel", channel = "timer_alert", wasTimer = true)))
        assertFalse(ringing(samsung("Resume", "Cancel", wasTimer = true)))
        // A running timer whose Pause is drawn in its view
        assertFalse(ringing(samsung(channel = "Timer", viewRoles = listOf(Role.PAUSE, Role.CANCEL))))
        // No sign of ringing
        assertFalse(ringing(samsung(channel = "Timer", wasTimer = true)))
    }

    @Test fun notAClockApp() {
        val s = samsung("Dismiss", timerWords = true).copy(isClockApp = false)
        assertFalse(ringing(s))
        assertTrue(ringing(s.copy(fullScreen = true)))
    }

    @Test fun wordsInTheAppsLanguages() {
        assertTrue(TimerRinging.isTimesUp("Time’s up"))
        assertTrue(TimerRinging.isTimesUp("Temps écoulé"))
        assertTrue(TimerRinging.hasTimerWords("Minutnik"))
        assertTrue(TimerRinging.hasAlarmWords("Wecker"))
        assertFalse(TimerRinging.hasAlarmWords("Timer"))
        assertEquals(Role.STOP, TimerActions.classify("Close"))
    }

    @Test fun stopFallsBackWhenTheActionsHaveNone() {
        // A Stop drawn in its view, with a Restart beside it
        val view = TimerActions.Fallback(
            viewButtons = listOf(Action(TimerActions.VIEW_INDEX_BASE, "Dismiss"), Action(TimerActions.VIEW_INDEX_BASE - 1, "Restart")),
            deleteIntent = true,
            contentIntent = true,
        )
        val fromView = TimerActions.pick(State.RINGING, emptyList(), view)
        assertEquals(listOf(Role.STOP, Role.RESTART), fromView.map { it.role })
        assertEquals(TimerActions.VIEW_INDEX_BASE, fromView[0].action.index)
        assertTrue(fromView[0].primary)
        // Then the delete intent (what a swipe sends)
        val delete = TimerActions.pick(State.RINGING, emptyList(), TimerActions.Fallback(deleteIntent = true, contentIntent = true))
        assertEquals(listOf(Role.STOP), delete.map { it.role })
        assertEquals(TimerActions.DELETE_INTENT_INDEX, delete[0].action.index)
        // Then Open (the ringing screen)
        val open = TimerActions.pick(State.RINGING, listOf(Action(0, "+1:00")), TimerActions.Fallback(contentIntent = true))
        assertEquals(listOf(Role.OPEN), open.map { it.role })
        assertTrue(open[0].action.opensActivity)
        // A real Stop action always wins, and running / paused cards never use the fallback
        assertEquals(0, TimerActions.pick(State.RINGING, listOf(Action(0, "Dismiss")), view)[0].action.index)
        assertEquals(emptyList<Role>(), TimerActions.pick(State.RUNNING, emptyList(), view).map { it.role })
        assertTrue(TimerActions.pick(State.RINGING, emptyList(), TimerActions.Fallback()).isEmpty())
    }
}
