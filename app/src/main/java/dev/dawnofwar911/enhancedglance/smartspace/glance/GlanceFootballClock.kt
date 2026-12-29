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

package dev.dawnofwar911.enhancedglance.smartspace.glance

import kotlin.math.ceil

/**
 * Enhanced Glance: the live match minute, ticking on the device between fetches.
 *
 * ESPN reports the minute being played in whole minutes: status.clock is 1080.0 and displayClock
 * "18'" for the whole of the 18th minute, and the value changes the moment the next minute starts
 * (seen 29 Dec 2026, Spurs v Brighton: 780 → 840 between two polls 12 s apart). Commentary
 * entries carry seconds (335.0 is "6'"), so the displayed minute is ceil(clock / 60) either way.
 *
 * An [Anchor] remembers when the shown minute started (as well as one fetch can tell), so the card
 * moves to the next minute on time without another request. Ticking stops [MAX_AHEAD_MINUTES]
 * past the last minute the feed confirmed, so a feed that stops answering doesn't make up a
 * match; it never ticks through half time (the feed's own "HT" is shown then); and added time is
 * written ESPN's way, "45'+2'".
 */
object GlanceFootballClock {
    private const val MINUTE = 60_000L

    /** How far past the feed's last minute the card may tick on its own. */
    const val MAX_AHEAD_MINUTES = 3

    /** Statuses whose clock runs. Anything else (half time, breaks, penalties, delays) shows the feed's text. */
    private val RUNNING = setOf(
        "STATUS_IN_PROGRESS",
        "STATUS_FIRST_HALF",
        "STATUS_SECOND_HALF",
        "STATUS_OVERTIME",
        "STATUS_EXTRA_TIME",
        "STATUS_FIRST_HALF_EXTRA_TIME",
        "STATUS_SECOND_HALF_EXTRA_TIME",
    )

    /**
     * Minute [minute] of [period] began at [startedAt] (wall-clock millis, an estimate); the card
     * may tick up to [maxMinute].
     */
    data class Anchor(val minute: Int, val startedAt: Long, val period: Int, val maxMinute: Int)

    /** Whether a match in this state has a running clock worth ticking. */
    fun ticks(match: GlanceFootball.Match): Boolean =
        match.state == GlanceFootball.State.LIVE &&
            match.statusName in RUNNING &&
            match.period in 1..4 &&
            ((match.clockSeconds ?: 0.0) > 0.0 || minuteOf(match.clock) != null)

    /**
     * The anchor for a fetch of [match] made at [seenAt]. Null when the clock doesn't run (HT…).
     * The minute is the larger of ceil(clock / 60) and the minute in displayClock ("45'+2'" is
     * 47), in case the feed holds its clock during added time.
     */
    fun anchor(match: GlanceFootball.Match, seenAt: Long): Anchor? {
        if (!ticks(match)) return null
        val seconds = match.clockSeconds ?: 0.0
        val fromClock = if (seconds > 0.0) ceil(seconds / 60.0).toInt() else 0
        val fromText = minuteOf(match.clock) ?: 0
        val minute = maxOf(fromClock, fromText, 1)
        // Seconds already played in this minute: a whole-minute clock (1080.0) has just turned;
        // 335.0 is 35 s into the 6th minute. A minute read from text alone: assume it just turned.
        val into = if (fromClock == minute && seconds > 0.0) {
            val rest = seconds - (minute - 1) * 60.0
            if (rest >= 60.0) 0.0 else rest
        } else {
            0.0
        }
        return Anchor(minute, seenAt - (into * 1000).toLong(), match.period, minute + MAX_AHEAD_MINUTES)
    }

    /**
     * [fresh] merged with what was known: when the old anchor already predicts the fresh minute at
     * the time of the fetch, it is kept (it knows better when the minute turned) and allowed to
     * tick further; otherwise the fresh one wins.
     */
    fun refine(old: Anchor?, fresh: Anchor, seenAt: Long): Anchor {
        if (old == null || old.period != fresh.period) return fresh
        val predicted = old.minute + ((seenAt - old.startedAt).coerceAtLeast(0L) / MINUTE).toInt()
        return if (predicted == fresh.minute) old.copy(maxMinute = fresh.maxMinute) else fresh
    }

    /** The minute to show at [now]. */
    fun minuteAt(anchor: Anchor, now: Long): Int {
        val ahead = ((now - anchor.startedAt).coerceAtLeast(0L) / MINUTE).toInt()
        return (anchor.minute + ahead).coerceAtMost(anchor.maxMinute).coerceAtLeast(anchor.minute)
    }

    /** When the shown minute next changes, or null once ticking has stopped. */
    fun nextTick(anchor: Anchor, now: Long): Long? {
        val minute = minuteAt(anchor, now)
        if (minute >= anchor.maxMinute) return null
        return anchor.startedAt + (minute - anchor.minute + 1) * MINUTE
    }

    /** "18'", or with added time "45'+2'", "90'+4'", "105'+1'", "120'+3'". */
    fun label(minute: Int, period: Int): String {
        val end = when (period) {
            1 -> 45
            2 -> 90
            3 -> 105
            4 -> 120
            else -> Int.MAX_VALUE
        }
        return if (minute > end) "$end'+${minute - end}'" else "$minute'"
    }

    /** The clock text for [match] at [now]: ticking when it runs, else the feed's own ("HT"). */
    fun text(match: GlanceFootball.Match, anchor: Anchor?, now: Long): String? =
        if (anchor != null && ticks(match)) label(minuteAt(anchor, now), anchor.period) else match.clock

    /** The minute in a displayClock ("67'" is 67, "45'+2'" is 47), or null. */
    fun minuteOf(clock: String?): Int? {
        val m = Regex("""^\s*(\d{1,3})'?\s*(?:\+\s*(\d{1,2})'?)?\s*$""").find(clock ?: return null) ?: return null
        val base = m.groupValues[1].toIntOrNull() ?: return null
        val added = m.groupValues[2].toIntOrNull() ?: 0
        return (base + added).takeIf { it > 0 }
    }
}
