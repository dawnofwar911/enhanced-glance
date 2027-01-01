/*
 * Copyright (c) 2024, Lawnchair
 * Copyright (c) 2026 dawnofwar911 (Origami / Enhanced Glance changes)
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

import kotlin.math.abs

/**
 * Fold Launcher: countdown timers on At a Glance (phone clock apps and Google Home speakers).
 *
 * Pure logic (no Android types) so it can be unit tested.
 */
object GlanceTimers {
    /**
     * Above every calendar score (max 9.5) and low battery (10), below the torch (11).
     * A running timer is the thing you need right now, Pixel-style; low battery returns when it ends.
     */
    const val SCORE = 10.5f

    /** A timer still ringing after this long is dropped, in case its source forgot to clear it. */
    const val RINGING_GRACE_MS = 10 * 60_000L

    /**
     * Enhanced Glance: a timer its clock app still shows as ringing ([Timer.ringing]) stays
     * "Time's up" this long after it ended (Samsung Clock rings for 5 minutes; this covers a longer
     * alert setting), so Stop is there for as long as the clock app's notification is.
     */
    const val RINGING_HOLD_MS = 60 * 60_000L

    /** Two timers ending this close together are taken to be the same timer seen twice. */
    const val SAME_TIMER_MS = 3_000L

    /** Speakers are polled faster once a timer is this close to done. */
    const val FAST_POLL_BELOW_MS = 2 * 60_000L

    /** Key in a target's extras holding the epoch millis its timer ends at. */
    const val EXTRA_ENDS_AT = "foldGlanceTimerEndsAt"

    /**
     * Enhanced Glance: key in a target's header extras holding its title with the time left as
     * "%s" ("Timer · %s left"), so the 1-row widget can count it down with a Chronometer.
     */
    const val EXTRA_TITLE_FORMAT = "enhancedGlanceTitleCountdownFormat"

    /** Enhanced Glance: [EXTRA_TITLE_FORMAT] for a string resource whose time argument is %s. */
    fun chronometerFormat(make: (String) -> String): String {
        val marker = "\u0000TIME\u0000"
        return make(marker).replace("%", "%%").replace(marker, "%s")
    }

    /** Key in a target's extras saying the timer came from a speaker (preferred when de-duplicating). */
    const val EXTRA_FROM_SPEAKER = "foldGlanceTimerFromSpeaker"

    data class Timer(
        val key: String,
        val label: String?,
        /** Epoch millis it ends at, or null when paused. */
        val endsAt: Long?,
        /** Remaining millis while paused. */
        val pausedRemaining: Long? = null,
        /**
         * Enhanced Glance: its clock app says it is ringing (a finished timer's notification, with
         * Stop / Dismiss and no Pause / Resume), whatever [endsAt] says. [endsAt] is then when it
         * ended, as far as it is known.
         */
        val ringing: Boolean = false,
    ) {
        val isPaused get() = endsAt == null
    }

    sealed interface State {
        data class Running(val remainingMs: Long) : State
        data class Paused(val remainingMs: Long) : State
        data object Ringing : State
    }

    fun stateOf(timer: Timer, now: Long): State? {
        if (timer.ringing) {
            val ended = timer.endsAt ?: return State.Ringing
            return if (now - ended < RINGING_HOLD_MS) State.Ringing else null
        }
        val endsAt = timer.endsAt
        if (endsAt == null) {
            return timer.pausedRemaining?.takeIf { it > 0 }?.let { State.Paused(it) }
        }
        val remaining = endsAt - now
        return when {
            remaining > 0 -> State.Running(remaining)
            -remaining < RINGING_GRACE_MS -> State.Ringing
            else -> null
        }
    }

    /**
     * "4:32", "12:05", "1:02:03": the whole seconds left, rounded down, exactly as
     * android.widget.Chronometer counts down (`(base - now) / 1000`) and so as Samsung Clock's
     * Now Bar / heads-up chip, Google Clock and Enhanced Glance's own widget Chronometers do. The
     * last second reads 0:00. (Up to 1.0.1 nightly 217 this rounded up, so every card drawn from
     * this text, and Origami's own copy of it, ran a second behind the phone's timer.)
     */
    fun formatRemaining(remainingMs: Long): String {
        val totalSeconds = shownSeconds(remainingMs)
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) {
            "%d:%02d:%02d".format(hours, minutes, seconds)
        } else {
            "%d:%02d".format(minutes, seconds)
        }
    }

    /** The whole seconds a Chronometer counting down shows with [remainingMs] left (floor, never negative). */
    fun shownSeconds(remainingMs: Long): Long = remainingMs.coerceAtLeast(0L) / 1000L

    /**
     * The phone's two clocks read at the same moment: [wall] (System.currentTimeMillis) and
     * [elapsed] (SystemClock.elapsedRealtime, a Chronometer's clock). A chronometer base is only
     * turned into an end time (or back) with a pair read together, right where it is used: a wall
     * time read before slow work (inflating a clock app's views) and an elapsed time read after it
     * would put the end early by however long that work took.
     */
    data class Clocks(val wall: Long, val elapsed: Long)

    /** The wall-clock end (epoch ms) of a chronometer counting down to [base] (elapsedRealtime ms). */
    fun endFromChronometerBase(base: Long, clocks: Clocks): Long = clocks.wall + (base - clocks.elapsed)

    /** The Chronometer base (elapsedRealtime ms) that counts down to wall-clock [endsAt]. */
    fun chronometerBaseFor(endsAt: Long, clocks: Clocks): Long = clocks.elapsed + (endsAt - clocks.wall)

    /** The soonest-ending running timer first, then ringing ones, then paused ones. */
    fun mostUrgent(timers: List<Timer>, now: Long): Timer? = timers
        .mapNotNull { t -> stateOf(t, now)?.let { t to it } }
        .minByOrNull { (_, state) ->
            when (state) {
                is State.Ringing -> -1L
                is State.Running -> state.remainingMs
                is State.Paused -> Long.MAX_VALUE / 2 + state.remainingMs
            }
        }
        ?.first

    /**
     * Milliseconds until the displayed seconds change, so the ticker lands right on the boundary
     * (just after it, so the new second is already true when it is drawn).
     */
    fun delayToNextSecond(timer: Timer, now: Long): Long {
        val endsAt = timer.endsAt ?: return 1000L
        val remaining = endsAt - now
        if (remaining <= 0) return 1000L
        val intoSecond = remaining % 1000
        return (if (intoSecond == 0L) 1000L else intoSecond) + 5
    }

    /** Whether two end times belong to the same timer seen from two places. */
    fun isSameTimer(endsAtA: Long?, endsAtB: Long?): Boolean =
        endsAtA != null && endsAtB != null && abs(endsAtA - endsAtB) <= SAME_TIMER_MS

    /**
     * Keeps one of each timer that shows on both the phone and a speaker.
     * [endsAtOf] reads a candidate's end time (null for non-timers, which are always kept);
     * [fromSpeaker] says which copy to keep (the speaker's, as it carries the room name).
     */
    fun <T> dedupe(items: List<T>, endsAtOf: (T) -> Long?, fromSpeaker: (T) -> Boolean): List<T> {
        val speakerEnds = items.filter(fromSpeaker).mapNotNull(endsAtOf)
        return items.filter { item ->
            if (fromSpeaker(item)) return@filter true
            val endsAt = endsAtOf(item) ?: return@filter true
            speakerEnds.none { isSameTimer(it, endsAt) }
        }
    }
}
