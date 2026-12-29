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

import java.time.Instant
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/**
 * The OpenF1 fallback (api.openf1.org, free, no key; live data lags a few seconds). Its rows are
 * turned into the same `[topic, patch]` updates live timing sends, so the state, the card and the
 * alerts don't care which source fed them. Also how the bundled replay was made.
 *
 * One [Converter] per session: it remembers what the patches need across polls (best laps,
 * pit counts, grid slots, race control message count).
 */
object OpenF1 {
    const val BASE = "https://api.openf1.org/v1"

    /** Endpoints a poll reads, in the order they're applied. */
    val ENDPOINTS = listOf("drivers", "position", "intervals", "laps", "pit", "race_control")

    fun sessionUrl(sessionKey: String = "latest"): String = "$BASE/sessions?session_key=$sessionKey"

    /** Rows of [endpoint] for [sessionKey], only those dated after [since] when given. */
    fun url(endpoint: String, sessionKey: String, since: Long? = null): String {
        val base = "$BASE/$endpoint?session_key=$sessionKey"
        if (since == null || endpoint == "drivers") return base
        val field = if (endpoint == "laps") "date_start" else "date"
        return "$base&$field%3E${Instant.ofEpochMilli(since)}"
    }

    fun rows(json: String): List<JsonElement> = runCatching { parseJson(json).children() }.getOrDefault(emptyList())

    /** The session a `sessions` answer describes. */
    data class SessionRef(val key: String, val name: String?, val type: String?, val start: Long?, val end: Long?, val location: String?)

    fun parseSession(json: String): SessionRef? = rows(json).lastOrNull()?.let { s ->
        SessionRef(
            key = s["session_key"].str() ?: return null,
            name = s["session_name"].str(),
            type = s["session_type"].str(),
            start = F1Time.parse(s["date_start"].str()),
            end = F1Time.parse(s["date_end"].str()),
            location = s["location"].str() ?: s["circuit_short_name"].str(),
        )
    }

    class Converter {
        private val best = HashMap<String, Double>()
        private val pitCount = HashMap<String, Int>()
        private val gridSeen = HashSet<String>()
        private var messageCount = 0
        private var maxLap = 0

        /** SessionInfo for [session] (and [meeting], the Grand Prix's name when known). */
        fun session(session: SessionRef, meeting: String? = null): List<FeedUpdate> = listOf(
            FeedUpdate(
                "SessionInfo",
                jsonOf(
                    "Meeting" to mapOf("Name" to (meeting ?: session.location)),
                    "Key" to session.key,
                    "Name" to session.name,
                    "Type" to session.type,
                    "StartDate" to session.start?.let { Instant.ofEpochMilli(it).toString() },
                    "EndDate" to session.end?.let { Instant.ofEpochMilli(it).toString() },
                ),
                session.start,
            ),
        )

        fun convert(endpoint: String, rows: List<JsonElement>): List<FeedUpdate> = when (endpoint) {
            "drivers" -> drivers(rows)
            "position" -> rows.flatMap { position(it) }
            "intervals" -> rows.mapNotNull { interval(it) }
            "laps" -> rows.flatMap { lap(it) }
            "pit" -> rows.flatMap { pit(it) }
            "race_control" -> rows.flatMap { raceControl(it) }
            "session_result" -> rows.flatMap { result(it) }
            else -> emptyList()
        }

        private fun drivers(rows: List<JsonElement>): List<FeedUpdate> {
            val list = rows.mapNotNull { d ->
                val n = d["driver_number"].str() ?: return@mapNotNull null
                n to mapOf(
                    "RacingNumber" to n,
                    "Tla" to d["name_acronym"].str(),
                    "BroadcastName" to d["broadcast_name"].str(),
                    "FullName" to d["full_name"].str(),
                    "LastName" to d["last_name"].str(),
                    "TeamName" to d["team_name"].str(),
                    "TeamColour" to d["team_colour"].str(),
                )
            }
            if (list.isEmpty()) return emptyList()
            return listOf(FeedUpdate("DriverList", toJson(list.toMap())!!, null))
        }

        private fun lines(number: String, fields: Map<String, Any?>) = jsonOf("Lines" to mapOf(number to fields))

        private fun position(row: JsonElement): List<FeedUpdate> {
            val n = row["driver_number"].str() ?: return emptyList()
            val p = row["position"].int() ?: return emptyList()
            val at = F1Time.parse(row["date"].str())
            val out = mutableListOf(FeedUpdate("TimingData", lines(n, mapOf("Position" to p.toString(), "Line" to p)), at))
            // The first position OpenF1 has for a car is its grid slot (written before the start).
            if (gridSeen.add(n)) out += FeedUpdate("TimingAppData", lines(n, mapOf("GridPos" to p.toString())), at)
            return out
        }

        private fun gap(value: JsonElement?): String? {
            val p = value as? JsonPrimitive ?: return null
            if (p.isString) return p.content.takeIf { it.isNotBlank() }
            val seconds = p.dbl() ?: return null
            return if (seconds <= 0.0) "" else F1Time.formatGap(seconds)
        }

        private fun interval(row: JsonElement): FeedUpdate? {
            val n = row["driver_number"].str() ?: return null
            val fields = buildMap<String, Any?> {
                gap(row["gap_to_leader"])?.let { put("GapToLeader", it) }
                gap(row["interval"])?.let { put("IntervalToPositionAhead", mapOf("Value" to it)) }
            }
            if (fields.isEmpty()) return null
            return FeedUpdate("TimingData", lines(n, fields), F1Time.parse(row["date"].str()))
        }

        private fun lap(row: JsonElement): List<FeedUpdate> {
            val n = row["driver_number"].str() ?: return emptyList()
            val number = row["lap_number"].int() ?: return emptyList()
            val start = F1Time.parse(row["date_start"].str())
            val out = ArrayList<FeedUpdate>()
            if (number > maxLap) {
                maxLap = number
                out += FeedUpdate("LapCount", jsonOf("CurrentLap" to number), start)
            }
            val duration = row["lap_duration"].dbl()
            if (duration != null && duration > 0) {
                val fields = linkedMapOf<String, Any?>("NumberOfLaps" to number, "LastLapTime" to mapOf("Value" to F1Time.formatLap(duration)))
                if (best[n]?.let { duration < it } != false) {
                    best[n] = duration
                    fields["BestLapTime"] = mapOf("Value" to F1Time.formatLap(duration), "Lap" to number)
                }
                out += FeedUpdate("TimingData", lines(n, fields), start?.let { it + (duration * 1000).toLong() })
            }
            return out
        }

        private fun pit(row: JsonElement): List<FeedUpdate> {
            val n = row["driver_number"].str() ?: return emptyList()
            val at = F1Time.parse(row["date"].str())
            val count = (pitCount[n] ?: 0) + 1
            pitCount[n] = count
            val lane = row["lane_duration"].dbl() ?: row["pit_duration"].dbl()
            val out = mutableListOf(FeedUpdate("TimingData", lines(n, mapOf("NumberOfPitStops" to count, "InPit" to true)), at))
            val outAt = if (at != null && lane != null) at + (lane * 1000).toLong() else at
            out += FeedUpdate("TimingData", lines(n, mapOf("InPit" to false)), outAt)
            return out
        }

        private fun raceControl(row: JsonElement): List<FeedUpdate> {
            val message = row["message"].str() ?: return emptyList()
            val at = F1Time.parse(row["date"].str())
            val category = row["category"].str()
            val flag = row["flag"].str()
            val scope = row["scope"].str()
            val out = ArrayList<FeedUpdate>()
            val utc = at?.let { Instant.ofEpochMilli(it).toString().removeSuffix("Z") }
            val entry = mapOf("Utc" to utc, "Lap" to row["lap_number"].int(), "Category" to category, "Flag" to flag, "Scope" to scope, "Message" to message)
            out += FeedUpdate("RaceControlMessages", jsonOf("Messages" to mapOf((messageCount++).toString() to entry)), at)
            trackStatus(category, flag, scope, message)?.let { out += FeedUpdate("TrackStatus", jsonOf("Status" to it.code), at) }
            sessionStatus(category, flag, message)?.let { out += FeedUpdate("SessionStatus", jsonOf("Status" to it), at) }
            return out
        }

        private fun result(row: JsonElement): List<FeedUpdate> {
            val n = row["driver_number"].str() ?: return emptyList()
            val fields = buildMap<String, Any?> {
                row["position"].int()?.let { put("Position", it.toString()); put("Line", it) }
                if (row["dnf"].bool() == true || row["dns"].bool() == true || row["dsq"].bool() == true) put("Retired", true)
                gap(row["gap_to_leader"])?.let { put("GapToLeader", it) }
                row["number_of_laps"].int()?.let { put("NumberOfLaps", it) }
            }
            return listOf(FeedUpdate("TimingData", lines(n, fields), null))
        }
    }

    /** Race control → TrackStatus, as live timing would have set it. */
    fun trackStatus(category: String?, flag: String?, scope: String?, message: String): TrackStatus? {
        val m = message.uppercase()
        return when {
            flag.equals("RED", true) || m.startsWith("RED FLAG") -> TrackStatus.RED_FLAG
            category.equals("SafetyCar", true) && (m.contains("VSC ENDING") || m.contains("VIRTUAL SAFETY CAR ENDING")) -> TrackStatus.VSC_ENDING
            category.equals("SafetyCar", true) && (m.contains("VSC DEPLOYED") || m.contains("VIRTUAL SAFETY CAR DEPLOYED")) -> TrackStatus.VSC
            category.equals("SafetyCar", true) && m.contains("SAFETY CAR DEPLOYED") -> TrackStatus.SAFETY_CAR
            scope.equals("Track", true) && (flag.equals("CLEAR", true) || flag.equals("GREEN", true)) -> TrackStatus.CLEAR
            scope.equals("Track", true) && (flag.equals("YELLOW", true) || flag.equals("DOUBLE YELLOW", true)) -> TrackStatus.YELLOW
            else -> null
        }
    }

    /** Race control → SessionStatus.Status. */
    fun sessionStatus(category: String?, flag: String?, message: String): String? {
        val m = message.uppercase()
        return when {
            category.equals("SessionStatus", true) && m.contains("STARTED") -> "Started"
            category.equals("SessionStatus", true) && m.contains("FINISHED") -> "Finished"
            category.equals("SessionStatus", true) && (m.contains("SUSPENDED") || m.contains("ABORTED")) -> "Aborted"
            category.equals("SessionStatus", true) && m.contains("RESUMED") -> "Started"
            flag.equals("CHEQUERED", true) -> "Finished"
            else -> null
        }
    }
}
