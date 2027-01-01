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

import kotlin.math.ceil

/** The live card's optional lines. */
enum class F1LiveField(val key: String) {
    /** The first three in order with their gaps ("VER · NOR +1.2 · PIA +3.4"); includes the leader. */
    TOP3("top3"),
    LEADER("leader"),
    FOLLOWED("followed"),
    LAP("lap"),
    FLAGS("flags"),
    FASTEST_LAP("fastest_lap"),
    GAINED("gained"),
    PITS("pits"),
    RACE_CONTROL("race_control");

    companion object {
        fun of(key: String): F1LiveField? = entries.firstOrNull { it.key == key }

        /** The default live fields' keys, for new installs. */
        val DEFAULT_KEYS: Set<String> = setOf(TOP3.key, "followed", "lap", "flags")

        /**
         * The one-time move to Top 3 (2026-12-29): a stored field set with the leader on gets Top 3
         * in its place (Top 3 already shows the leader); anything else is kept as it is.
         */
        fun migrateToTop3(keys: Set<String>): Set<String> =
            if (LEADER.key in keys) (keys - LEADER.key) + TOP3.key else keys
    }
}

/** What a tap on an F1 card opens. */
enum class F1Tap(val key: String) {
    APP("app"),
    LIVE_TIMING("live_timing"),
    STANDINGS("standings");

    companion object {
        fun of(key: String?): F1Tap = entries.firstOrNull { it.key == key } ?: APP
    }
}

/** Every F1 setting, read from the app's preferences by the Android layer. */
data class F1Settings(
    val follow: F1Follow = F1Follow(),
    /** [F1Kind.settingKey]s shown. */
    val sessions: Set<String> = F1Kind.SETTING_KEYS.toSet(),
    /** How long before a session its countdown shows; 0 = off. */
    val countdownLeadMs: Long = DAY,
    val liveCard: Boolean = true,
    /** How long the results card stays after a session; 0 = off. */
    val resultsMs: Long = 3 * HOUR,
    val liveFields: Set<F1LiveField> = DEFAULT_FIELDS,
    val alerts: Set<F1AlertKind> = emptySet(),
    val tap: F1Tap = F1Tap.APP,
) {
    fun shows(kind: F1Kind): Boolean = kind.settingKey in sessions

    companion object {
        const val DAY = 24 * HOUR
        val DEFAULT_FIELDS = setOf(F1LiveField.TOP3, F1LiveField.FOLLOWED, F1LiveField.LAP, F1LiveField.FLAGS)

        /** "off" / "1h" / "1d" / "1w" → lead. */
        fun countdownLead(key: String?): Long = when (key) {
            "off" -> 0L
            "1h" -> HOUR
            "1w" -> 7 * DAY
            else -> DAY
        }

        val COUNTDOWN_KEYS = listOf("off", "1h", "1d", "1w")

        /**
         * Whether the Formula 1 page may fetch this season's standings for the follow pickers:
         * only while F1 is on, or once the user asks for them (1.0.1); otherwise the cache only.
         */
        fun followNetwork(f1On: Boolean, loadAsked: Boolean): Boolean = f1On || loadAsked
        val RESULTS_HOURS = listOf(0, 1, 3, 12)
    }
}

/** A card the F1 source shows. */
sealed interface F1Card {
    val weekend: F1Weekend
    val session: F1Session

    data class Countdown(override val weekend: F1Weekend, override val session: F1Session, val minutesUntil: Long) : F1Card
    data class Live(override val weekend: F1Weekend, override val session: F1Session) : F1Card
    /** Since [finishedAt], until [until]. */
    data class Results(override val weekend: F1Weekend, override val session: F1Session, val finishedAt: Long, val until: Long) : F1Card
}

/**
 * Which F1 cards show now, from the schedule, the settings and what live timing says.
 * - Countdown: the next shown session starting within the lead (1 h / 1 day / 1 week);
 *   score 3, rising to 9 over its last hour (like calendar events).
 * - Live: from the start until live timing says it's over (a red flag can run past the
 *   schedule; capped at [OVERRUN_MS] past the scheduled end); score 9.4.
 * - Results: from the finish for the chosen hours; score 6 for the first hour, then 3.5. Never
 *   more than [RESULTS_MAX_MS] (7 days) after the finish, whatever the stored setting says: after
 *   that nothing results-related shows until the next countdown or session applies.
 * Countdown and results can show together (qualifying's results, the race tomorrow); the ranker
 * puts the one that matters more in front.
 */
object F1Plan {
    const val SCORE_LATER = 3f
    const val SCORE_STARTING = 9f
    const val SCORE_LIVE = 9.4f
    const val SCORE_RESULTS_FRESH = 6f
    const val SCORE_RESULTS = 3.5f
    const val LAST_HOUR_MS = HOUR
    const val OVERRUN_MS = 3 * HOUR

    /** The longest any results card shows after its session, for every race (2027-01-01). */
    const val RESULTS_MAX_MS = 7 * F1Settings.DAY

    /** The results window actually used: the chosen hours, capped at [RESULTS_MAX_MS]; 0 = off. */
    fun resultsWindowMs(settings: F1Settings): Long = settings.resultsMs.coerceIn(0L, RESULTS_MAX_MS)

    /** Whether results for a session that finished at [finishedAt] may still show at [now] (at most 7 days). */
    fun resultsFresh(finishedAt: Long, now: Long): Boolean = now >= finishedAt && now - finishedAt < RESULTS_MAX_MS

    /** How long before a session the live connection opens (to catch the start). */
    const val LIVE_LEAD_MS = 5 * MINUTE

    /**
     * What live timing knows about [session]: running, or when it finished (null: unknown, so the
     * schedule decides).
     */
    data class LiveInfo(val sessionKind: F1Kind?, val sessionStart: Long?, val phase: SessionPhase, val finishedAt: Long?)

    fun cards(weekends: List<F1Weekend>, now: Long, settings: F1Settings, live: LiveInfo? = null): List<F1Card> {
        val out = ArrayList<F1Card>()
        val sessions = weekends.flatMap { w -> w.sessions.map { w to it } }.filter { settings.shows(it.second.kind) }

        // Live: the session under way by the schedule, kept on while live timing says it's still running.
        val liveNow = sessions.firstOrNull { (_, s) -> isLive(s, now, live) }
        if (liveNow != null && settings.liveCard) out += F1Card.Live(liveNow.first, liveNow.second)

        // Results: the latest finished session within the results window.
        val resultsMs = resultsWindowMs(settings)
        if (resultsMs > 0) {
            sessions.filter { (_, s) -> s != liveNow?.second }
                .mapNotNull { (w, s) -> finishedAt(s, now, live)?.let { Triple(w, s, it) } }
                .filter { (_, _, finished) -> now >= finished && now < finished + resultsMs && resultsFresh(finished, now) }
                .maxByOrNull { it.third }
                ?.let { (w, s, finished) -> out += F1Card.Results(w, s, finished, finished + resultsMs) }
        }

        // Countdown: the next shown session starting within the lead.
        if (settings.countdownLeadMs > 0) {
            sessions.firstOrNull { (_, s) -> s.start > now }?.let { (w, s) ->
                val until = s.start - now
                if (until <= settings.countdownLeadMs) {
                    out += F1Card.Countdown(w, s, ceil(until / MINUTE.toDouble()).toLong().coerceAtLeast(1))
                }
            }
        }
        return out
    }

    private fun matches(session: F1Session, live: LiveInfo?): Boolean =
        live != null && live.sessionKind == session.kind &&
            (live.sessionStart == null || kotlin.math.abs(live.sessionStart - session.start) < 6 * HOUR)

    fun isLive(session: F1Session, now: Long, live: LiveInfo?): Boolean {
        if (now < session.start) return false
        if (matches(session, live)) {
            live!!
            if (live.phase.isOver) return false
            if (live.phase == SessionPhase.RUNNING || live.phase == SessionPhase.STOPPED) return now < session.end + OVERRUN_MS
        }
        return now < session.end
    }

    /** When [session] finished: live timing's chequered flag, else the scheduled end once it's passed. */
    fun finishedAt(session: F1Session, now: Long, live: LiveInfo?): Long? {
        if (matches(session, live)) {
            live!!
            if (live.phase.isOver) return live.finishedAt ?: session.end
            if (live.phase == SessionPhase.RUNNING || live.phase == SessionPhase.STOPPED) {
                return (session.end + OVERRUN_MS).takeIf { now >= it }
            }
        }
        return session.end.takeIf { now >= it }
    }

    fun score(card: F1Card, now: Long): Float = when (card) {
        is F1Card.Live -> SCORE_LIVE
        is F1Card.Results -> if (now - card.finishedAt < HOUR) SCORE_RESULTS_FRESH else SCORE_RESULTS
        is F1Card.Countdown -> {
            val lastHour = LAST_HOUR_MS / MINUTE
            if (card.minutesUntil >= lastHour) {
                SCORE_LATER
            } else {
                SCORE_LATER + (SCORE_STARTING - SCORE_LATER) * (1f - card.minutesUntil.toFloat() / lastHour)
            }
        }
    }

    /** The session the live connection should cover now: live, or starting within [LIVE_LEAD_MS]. */
    fun liveWindow(weekends: List<F1Weekend>, now: Long, settings: F1Settings, live: LiveInfo? = null): Pair<F1Weekend, F1Session>? {
        if (!settings.liveCard && settings.alerts.isEmpty()) return null
        return weekends.flatMap { w -> w.sessions.map { w to it } }
            .filter { settings.shows(it.second.kind) }
            .firstOrNull { (_, s) -> (now >= s.start - LIVE_LEAD_MS && now < s.start) || isLive(s, now, live) }
    }

    /** When the cards next change by themselves: each minute in a countdown's last hour and live, else the next boundary. */
    fun nextChange(weekends: List<F1Weekend>, cards: List<F1Card>, now: Long, settings: F1Settings): Long {
        val minute = now + MINUTE - now % MINUTE
        if (cards.any { it is F1Card.Live || (it is F1Card.Countdown && it.minutesUntil <= LAST_HOUR_MS / MINUTE) }) return minute
        val marks = ArrayList<Long>()
        cards.filterIsInstance<F1Card.Results>().forEach { marks += it.until; marks += it.finishedAt + HOUR }
        weekends.flatMap { it.sessions }.filter { settings.shows(it.kind) }.forEach { s ->
            marks += s.start - settings.countdownLeadMs
            marks += s.start - LAST_HOUR_MS
            marks += s.start - LIVE_LEAD_MS
            marks += s.start
            marks += s.end
        }
        return (marks.filter { it > now }.minOrNull() ?: (now + HOUR)).coerceAtMost(now + 15 * MINUTE)
    }

    /** The weekends worth keeping from a season: the one just gone (results) and the next few. */
    fun relevant(weekends: List<F1Weekend>, now: Long): List<F1Weekend> =
        weekends.filter { w -> w.sessions.last().end + 2 * F1Settings.DAY > now && w.sessions.first().start < now + 14 * F1Settings.DAY }
}
