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

/**
 * Enhanced Glance: whether a notification is a phone timer that has finished and is ringing.
 * Pure logic (no Android types), unit tested (TimerRingingTest).
 *
 * Clock apps differ a lot here. AOSP / Google Clock post a heads-up, full-screen "Time's up"
 * notification with Stop and +1:00. Samsung Clock (One UI 9, Android 17) may update the running
 * timer's own notification (same id) to the finished state, post a separate alert notification
 * whose Dismiss / Restart buttons are drawn inside its custom view (no Notification.actions), or
 * show a full-screen ringing screen with a minimal notification. So a notification counts as a
 * ringing timer when:
 * 1. it can't be a running or paused timer (no Pause / Resume) nor an alarm (no Snooze, no alarm
 *    channel or alarm wording unless something says timer);
 * 2. something says it rings: a Stop / Dismiss action (or a Dismiss / Stop button drawn in its
 *    views), a full-screen intent, FLAG_INSISTENT, an alert-style channel, "Time's up" text, or
 *    (for a notification that was a timer a moment ago) category alarm or only end-a-timer actions
 *    (Cancel / Reset / Restart / +1:00) left;
 * 3. something says it is a timer: posted when a timer of the same app ended, the same
 *    notification was a running / paused timer, "Time's up" text, timer words (8 languages), or a
 *    timer channel.
 */
object TimerRinging {

    /** What is known about one notification, gathered on Android (TimerProvider, the event log). */
    data class Signals(
        val isClockApp: Boolean,
        val category: String?,
        val channelId: String?,
        val fullScreen: Boolean,
        val insistent: Boolean,
        /** Roles of its Notification.actions that need no typed input. */
        val roles: List<TimerActions.Role>,
        /** Roles of buttons drawn in its own views (Samsung's alert view), when they were read. */
        val viewRoles: List<TimerActions.Role> = emptyList(),
        val timesUpText: Boolean = false,
        val timerWords: Boolean = false,
        val alarmWords: Boolean = false,
        /** Posted from just before to a couple of minutes after a timer of this app was due to end. */
        val postedAtTimerEnd: Boolean = false,
        /** This same notification (key) was read as a running or paused timer a moment ago. */
        val wasTimer: Boolean = false,
    )

    data class Verdict(val ringing: Boolean, val reason: String)

    fun classify(s: Signals): Verdict {
        val all = s.roles + s.viewRoles
        if (all.any { it == TimerActions.Role.PAUSE || it == TimerActions.Role.RESUME }) {
            return Verdict(false, "has Pause/Resume (running or paused)")
        }
        if (all.any { it == TimerActions.Role.SNOOZE }) return Verdict(false, "has Snooze (an alarm)")
        val channel = TimerActions.normalise(s.channelId)
        val timerChannel = TIMER_CHANNEL.any { channel.contains(it) }
        val alarmChannel = channel.contains("alarm") && !timerChannel
        val timerEvidence = listOfNotNull(
            "posted at a timer's end".takeIf { s.postedAtTimerEnd },
            "was a timer".takeIf { s.wasTimer },
            "times-up text".takeIf { s.timesUpText },
            "timer words".takeIf { s.timerWords },
            "timer channel".takeIf { timerChannel },
        )
        if (!s.isClockApp && s.category != TimerSources.CATEGORY_ALARM && !s.fullScreen) {
            return Verdict(false, "not a clock app, alarm or full-screen notification")
        }
        val strongTimer = s.postedAtTimerEnd || s.wasTimer || timerChannel
        if ((alarmChannel || s.alarmWords && !s.timerWords) && !strongTimer) {
            return Verdict(false, "alarm channel or alarm wording")
        }
        val endsOnly = all.isNotEmpty() && all.all { it in END_ROLES }
        val ringEvidence = listOfNotNull(
            "Stop/Dismiss action".takeIf { TimerActions.Role.STOP in s.roles },
            "Stop/Dismiss in its view".takeIf { TimerActions.Role.STOP in s.viewRoles },
            "full-screen".takeIf { s.fullScreen },
            "insistent".takeIf { s.insistent },
            "alert channel".takeIf { ALERT_CHANNEL.any { channel.contains(it) } },
            "times-up text".takeIf { s.timesUpText },
            "alarm category".takeIf { strongTimer && s.category == TimerSources.CATEGORY_ALARM },
            "only end-a-timer buttons".takeIf { strongTimer && endsOnly },
        )
        if (ringEvidence.isEmpty()) return Verdict(false, "nothing says it rings")
        if (timerEvidence.isEmpty()) return Verdict(false, "rings (${ringEvidence.joinToString()}), but nothing says timer (an alarm?)")
        return Verdict(true, "${ringEvidence.joinToString()}; ${timerEvidence.joinToString()}")
    }

    private val END_ROLES = setOf(
        TimerActions.Role.STOP, TimerActions.Role.CANCEL, TimerActions.Role.RESET,
        TimerActions.Role.RESTART, TimerActions.Role.ADD_TIME,
    )

    /** Channel ids (normalised) that are a timer's ("TimerModelNotification", Samsung's "timer_alert"). */
    private val TIMER_CHANNEL = listOf("timer", "minuteur", "temporizador", "minutnik")

    /** Channel ids that alert: "timer_alert", "Firing", "expired", "ringing", "TimesUp". */
    private val ALERT_CHANNEL = listOf("alert", "firing", "fire", "expire", "ring", "timesup", "times_up", "finish")

    /** "Timer" in the app's 8 languages (normalised, as TimerActions.normalise). */
    private val TIMER_WORDS = listOf("timer", "minuteur", "temporizador", "minutnik", "cronometro")

    /** "Alarm" in the 8 languages. */
    private val ALARM_WORDS = listOf("alarm", "wecker", "reveil", "alarme", "alarma", "sveglia", "wekker", "budzik", "despertador")

    fun hasTimerWords(text: String): Boolean {
        val t = TimerActions.normalise(text)
        return TIMER_WORDS.any { t.contains(it) }
    }

    fun hasAlarmWords(text: String): Boolean {
        val t = TimerActions.normalise(text)
        return ALARM_WORDS.any { t.contains(it) }
    }

    /** "Time's up" in the app's 8 languages (lower case, accents off, as TimerActions.normalise). */
    val TIMES_UP = listOf(
        "time's up", "times up", "time is up", "timer done", "timer finished", "timer expired",
        "zeit abgelaufen", "zeit ist um", "timer abgelaufen", "temps ecoule", "minuteur termine",
        "tiempo agotado", "se acabo el tiempo", "tiempo terminado", "tempo scaduto", "tempo finito",
        "tijd is om", "tijd voorbij", "timer afgelopen", "czas minal", "czas uplynal", "koniec czasu",
        "tempo esgotado", "acabou o tempo", "tempo acabou", "timer ended", "timer complete",
    )

    /** Whether [text] says a timer is up ("Time's up", "Zeit abgelaufen"...). */
    fun isTimesUp(text: String): Boolean {
        val t = TimerActions.normalise(text).replace('\u2019', '\'')
        return TIMES_UP.any { t.contains(it) }
    }
}
