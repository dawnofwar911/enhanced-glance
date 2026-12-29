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

/** The alerts the user can turn on, each on its own. */
enum class F1AlertKind(val key: String) {
    SESSION_START("session_start"),
    RED_FLAG_SC("red_flag_sc"),
    OVERTAKE("overtakes"),
    RETIREMENT("retirements"),
    FINAL_RESULT("final_result");

    companion object {
        fun of(key: String): F1AlertKind? = entries.firstOrNull { it.key == key }
    }
}

/** One alert to post. [id] is stable, so the same event is never posted twice (across processes too). */
sealed interface F1Alert {
    val kind: F1AlertKind
    val id: String

    data class SessionStarted(val session: String?, val meeting: String?, override val id: String) : F1Alert {
        override val kind get() = F1AlertKind.SESSION_START
    }

    data class TrackNeutralised(val status: TrackStatus, val lap: Int?, override val id: String) : F1Alert {
        override val kind get() = F1AlertKind.RED_FLAG_SC
    }

    /** A followed driver moved [from] → [to] (to < from: an overtake). */
    data class PositionChange(val code: String, val from: Int, val to: Int, val lap: Int?, override val id: String) : F1Alert {
        override val kind get() = F1AlertKind.OVERTAKE
        val gained: Boolean get() = to < from
    }

    data class Retired(val code: String, val lap: Int?, override val id: String) : F1Alert {
        override val kind get() = F1AlertKind.RETIREMENT
    }

    /** The chequered flag: the top three and where the followed drivers finished. */
    data class FinalResult(
        val session: String?,
        val meeting: String?,
        val podium: List<F1Car>,
        val followed: List<F1Car>,
        override val id: String,
    ) : F1Alert {
        override val kind get() = F1AlertKind.FINAL_RESULT
    }
}

/**
 * What changed between two derived states that deserves an alert. Pure: the caller posts them
 * and remembers the ids it posted. [previous] null means this is the first state seen (an app
 * start mid-session): nothing is alerted from it except a session that has only just started.
 */
object F1Alerts {
    fun diff(previous: F1Live?, current: F1Live, enabled: Set<F1AlertKind>): List<F1Alert> {
        if (enabled.isEmpty()) return emptyList()
        val session = current.sessionKey ?: current.sessionName ?: "session"
        val out = ArrayList<F1Alert>()

        if (F1AlertKind.SESSION_START in enabled && current.phase == SessionPhase.RUNNING) {
            val justStarted = if (previous == null) (current.lap ?: 1) <= 1 else previous.phase != SessionPhase.RUNNING &&
                !previous.phase.isOver
            if (justStarted) out += F1Alert.SessionStarted(current.sessionName, current.meeting, "start-$session")
        }

        if (F1AlertKind.RED_FLAG_SC in enabled && previous != null && current.track != previous.track) {
            val now = current.track
            val raised = when (now) {
                TrackStatus.RED_FLAG, TrackStatus.SAFETY_CAR -> true
                // VSC ending is the same neutralisation winding down; a VSC after SC isn't news either.
                TrackStatus.VSC -> previous.track != TrackStatus.SAFETY_CAR && previous.track != TrackStatus.RED_FLAG
                else -> false
            }
            if (raised) out += F1Alert.TrackNeutralised(now, current.lap, "track-$session-${now.code}-${current.lap ?: 0}")
        }

        if (previous != null && current.phase == SessionPhase.RUNNING) {
            for (car in current.followed) {
                val before = previous.car(car.number) ?: continue
                if (F1AlertKind.RETIREMENT in enabled && car.retired && !before.retired) {
                    out += F1Alert.Retired(car.code, current.lap, "retired-$session-${car.number}")
                    continue
                }
                if (F1AlertKind.OVERTAKE in enabled && current.isRace && !car.retired) {
                    val from = before.position ?: continue
                    val to = car.position ?: continue
                    // Pit stops shuffle the order without anyone overtaking; so do safety car periods.
                    val pitting = car.inPit || before.inPit || car.pitStops != before.pitStops
                    if (from != to && !pitting && !current.track.isNeutralised) {
                        out += F1Alert.PositionChange(car.code, from, to, current.lap, "pos-$session-${car.number}-${current.lap ?: 0}-$to")
                    }
                }
            }
        }

        if (F1AlertKind.FINAL_RESULT in enabled && current.phase.isOver && previous != null && !previous.phase.isOver) {
            out += F1Alert.FinalResult(
                current.sessionName,
                current.meeting,
                current.order.filter { !it.retired }.take(3),
                current.followed,
                "final-$session",
            )
        }
        return out
    }
}
