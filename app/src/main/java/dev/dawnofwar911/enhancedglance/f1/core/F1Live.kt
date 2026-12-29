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

/** Where a session is, from SessionStatus.Status. */
enum class SessionPhase {
    NOT_STARTED,
    RUNNING,
    /** Suspended (red flag) or aborted. */
    STOPPED,
    /** Chequered flag ("Finished" / "Ends"). */
    FINISHED,
    /** Results confirmed ("Finalised"). */
    FINALISED,
    UNKNOWN;

    val isOver: Boolean get() = this == FINISHED || this == FINALISED

    companion object {
        fun of(status: String?): SessionPhase = when (status?.trim()?.lowercase()) {
            "inactive" -> NOT_STARTED
            "started" -> RUNNING
            "aborted" -> STOPPED
            "finished", "ends" -> FINISHED
            "finalised", "finalized" -> FINALISED
            null, "" -> UNKNOWN
            else -> UNKNOWN
        }
    }
}

/** Who the user follows: driver codes ("NOR") and team names ("McLaren"). Empty follows nobody. */
data class F1Follow(val drivers: Set<String> = emptySet(), val teams: Set<String> = emptySet()) {
    val isEmpty: Boolean get() = drivers.isEmpty() && teams.isEmpty()

    fun matches(code: String?, number: String?, team: String?): Boolean {
        if (drivers.any { it.equals(code, ignoreCase = true) || it == number }) return true
        val t = teamKey(team) ?: return false
        return teams.any { teamKey(it) == t }
    }

    companion object {
        /**
         * One key per team, whichever feed named it: "Red Bull Racing" (live timing) and "Red Bull"
         * (Jolpica) are both "redbull"; "RB F1 Team" and "Racing Bulls" are "racingbulls".
         */
        fun teamKey(name: String?): String? {
            var k = name?.lowercase()?.filter { it.isLetterOrDigit() } ?: return null
            if (k.isEmpty()) return null
            ALIASES[k]?.let { return it }
            for (suffix in listOf("f1team", "formulaoneteam", "racing", "f1")) {
                if (k.length > suffix.length && k.endsWith(suffix)) k = k.removeSuffix(suffix)
            }
            k = k.removePrefix("scuderia").removePrefix("bwt").removePrefix("moneygram").removePrefix("stake")
            return ALIASES[k] ?: k
        }

        private val ALIASES = mapOf(
            "rb" to "racingbulls",
            "rbf1team" to "racingbulls",
            "visacashapprb" to "racingbulls",
            "racingbulls" to "racingbulls",
            "alphatauri" to "racingbulls",
            "kicksauber" to "sauber",
            "audi" to "sauber",
            "audif1team" to "sauber",
            "alfaromeo" to "sauber",
            "haasf1team" to "haas",
            "alpinef1team" to "alpine",
        )
    }
}

/** One car in the running order. */
data class F1Car(
    val number: String,
    /** Three-letter code ("NOR"); the number when the driver list hasn't arrived. */
    val code: String,
    val name: String?,
    val team: String?,
    val teamColour: String?,
    val position: Int?,
    /** "+8.790", "+1 LAP", "LAP 58" (the leader), or null. */
    val gapToLeader: String?,
    val interval: String?,
    val grid: Int?,
    val laps: Int?,
    val pitStops: Int,
    val inPit: Boolean,
    val retired: Boolean,
    val bestLap: String?,
    val bestLapNumber: Int?,
    val lastLap: String?,
    val followed: Boolean,
) {
    /** Places gained since the start (negative: lost); null without a grid slot. */
    val gained: Int? get() = if (grid != null && grid > 0 && position != null) grid - position else null
}

data class F1FastestLap(val code: String, val time: String, val lap: Int?)

data class F1RaceControl(val utc: Long?, val lap: Int?, val category: String?, val flag: String?, val message: String)

/** Everything the live card, alerts and standings need, derived from [F1State]. */
data class F1Live(
    val meeting: String?,
    val sessionName: String?,
    val sessionType: String?,
    val sessionKey: String?,
    /** The scheduled start, epoch millis (SessionInfo.StartDate is the circuit's local time). */
    val sessionStart: Long?,
    val phase: SessionPhase,
    val lap: Int?,
    val totalLaps: Int?,
    /** "00:12:34" left on the session clock (practice, qualifying), or null. */
    val remaining: String?,
    val track: TrackStatus,
    /** The running order, leader first. */
    val order: List<F1Car>,
    val fastestLap: F1FastestLap?,
    val latestMessage: F1RaceControl?,
    /** When the chequered flag fell (race control), or null. */
    val chequeredAt: Long?,
    val updatedAt: Long?,
) {
    val leader: F1Car? get() = order.firstOrNull()
    val followed: List<F1Car> get() = order.filter { it.followed }

    /** The first three still running, with short gaps ([F1Top]). */
    val top3: List<F1TopEntry> get() = F1Top.top(this)

    /** P1 to P2: P2's gap to the leader (or its interval), as the feed writes it. */
    val leaderGap: String? get() = order.getOrNull(1)?.let { p2 -> p2.gapToLeader?.takeIf { it.startsWith("+") } ?: p2.interval }

    val isRace: Boolean get() = sessionType.equals("Race", ignoreCase = true)

    fun car(number: String): F1Car? = order.firstOrNull { it.number == number }

    /** What [F1Plan] needs to know from live timing. */
    fun liveInfo(): F1Plan.LiveInfo = F1Plan.LiveInfo(
        sessionKind = F1Kind.ofSessionName(sessionName),
        sessionStart = sessionStart,
        phase = phase,
        finishedAt = chequeredAt ?: updatedAt.takeIf { phase.isOver },
    )

    /** Whether this state is about [session] (same kind, starting within a few hours of it). */
    fun isAbout(session: F1Session): Boolean =
        F1Kind.ofSessionName(sessionName) == session.kind &&
            (sessionStart == null || kotlin.math.abs(sessionStart - session.start) < 6 * HOUR)

    companion object {
        /** "2026-12-06T17:00:00" at "04:00:00" → 13:00 UTC; a time that names its zone is taken as it is. */
        internal fun startOf(start: String?, gmtOffset: String?): Long? {
            val at = F1Time.parse(start) ?: return null
            val zoned = start!!.endsWith("Z") || Regex("""[+-]\d{2}:\d{2}$""").containsMatchIn(start.substringAfter('T'))
            if (zoned) return at
            val m = Regex("""^(-)?(\d{1,2}):(\d{2})""").find(gmtOffset?.trim().orEmpty()) ?: return at
            val offset = (m.groupValues[2].toLong() * 60 + m.groupValues[3].toLong()) * MINUTE
            return if (m.groupValues[1] == "-") at + offset else at - offset
        }

        fun from(state: F1State, follow: F1Follow = F1Follow()): F1Live {
            val info = state["SessionInfo"]
            val drivers = state["DriverList"].obj()
            val lines = state["TimingData"]["Lines"].obj()
            val appLines = state["TimingAppData"]["Lines"].obj()
            val numbers = (lines?.keys.orEmpty() + drivers?.keys.orEmpty().filter { it.all(Char::isDigit) }).toSet()
            val cars = numbers.map { number ->
                val line = lines?.get(number)
                val driver = drivers?.get(number)
                val bestLap = line["BestLapTime"]["Value"].str()?.takeIf { it.isNotBlank() }
                    ?: line["BestLapTimes"].children().mapNotNull { it["Value"].str()?.takeIf { v -> v.isNotBlank() } }
                        .minByOrNull { F1Time.lapSeconds(it) ?: Double.MAX_VALUE }
                val code = driver["Tla"].str()?.takeIf { it.isNotBlank() } ?: number
                val team = driver["TeamName"].str()
                F1Car(
                    number = number,
                    code = code,
                    name = driver["FullName"].str() ?: driver["BroadcastName"].str(),
                    team = team,
                    teamColour = driver["TeamColour"].str(),
                    position = line["Position"].str()?.toIntOrNull() ?: line["Line"].int() ?: driver["Line"].int(),
                    gapToLeader = line["GapToLeader"].str()?.takeIf { it.isNotBlank() }
                        ?: line["TimeDiffToFastest"].str()?.takeIf { it.isNotBlank() }
                        ?: line["Stats"].children().lastOrNull { it["TimeDiffToFastest"].str()?.isNotBlank() == true }
                            ?.get("TimeDiffToFastest").str(),
                    interval = line["IntervalToPositionAhead"]["Value"].str()?.takeIf { it.isNotBlank() }
                        ?: line["TimeDiffToPositionAhead"].str()?.takeIf { it.isNotBlank() },
                    grid = appLines?.get(number)["GridPos"].str()?.toIntOrNull(),
                    laps = line["NumberOfLaps"].int(),
                    pitStops = line["NumberOfPitStops"].int() ?: 0,
                    inPit = line["InPit"].bool() == true || line["PitOut"].bool() == true,
                    retired = line["Retired"].bool() == true || line["Stopped"].bool() == true,
                    bestLap = bestLap,
                    bestLapNumber = line["BestLapTime"]["Lap"].int(),
                    lastLap = line["LastLapTime"]["Value"].str()?.takeIf { it.isNotBlank() },
                    followed = follow.matches(code, number, team),
                )
            }.sortedWith(compareBy({ it.retired && it.position == null }, { it.position ?: Int.MAX_VALUE }, { it.number.toIntOrNull() ?: 0 }))

            val fastest = cars.mapNotNull { car -> car.bestLap?.let { t -> F1Time.lapSeconds(t)?.let { Triple(car, t, it) } } }
                .minByOrNull { it.third }
                ?.let { (car, t, _) -> F1FastestLap(car.code, t, car.bestLapNumber) }

            val messages = state["RaceControlMessages"]["Messages"].children()
            val latest = messages.lastOrNull()?.let { m ->
                m["Message"].str()?.let { text ->
                    F1RaceControl(F1Time.parse(m["Utc"].str()), m["Lap"].int(), m["Category"].str(), m["Flag"].str(), text)
                }
            }
            val sessionStatus = state["SessionStatus"]["Status"].str() ?: info["SessionStatus"].str()
            val chequered = messages.lastOrNull { it["Flag"].str().equals("CHEQUERED", ignoreCase = true) }?.let { F1Time.parse(it["Utc"].str()) }
            return F1Live(
                meeting = info["Meeting"]["Name"].str(),
                sessionName = info["Name"].str(),
                sessionType = info["Type"].str(),
                sessionKey = info["Key"].str(),
                sessionStart = startOf(info["StartDate"].str(), info["GmtOffset"].str()),
                phase = SessionPhase.of(sessionStatus),
                lap = state["LapCount"]["CurrentLap"].int(),
                totalLaps = state["LapCount"]["TotalLaps"].int(),
                remaining = state["ExtrapolatedClock"]["Remaining"].str(),
                track = TrackStatus.of(state["TrackStatus"]["Status"].str()),
                order = cars,
                fastestLap = fastest,
                latestMessage = latest,
                chequeredAt = chequered,
                updatedAt = state.updatedAt,
            )
        }
    }
}
