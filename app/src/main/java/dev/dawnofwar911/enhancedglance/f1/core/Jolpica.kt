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

package dev.dawnofwar911.enhancedglance.f1.core

import kotlinx.serialization.json.JsonElement

/** A session of a race weekend. [settingKey] groups the three practices as "practice". */
enum class F1Kind(val durationMs: Long, val settingKey: String) {
    PRACTICE_1(60 * MINUTE, "practice"),
    PRACTICE_2(60 * MINUTE, "practice"),
    PRACTICE_3(60 * MINUTE, "practice"),
    SPRINT_QUALIFYING(60 * MINUTE, "sprint_qualifying"),
    SPRINT(60 * MINUTE, "sprint"),
    QUALIFYING(60 * MINUTE, "qualifying"),
    RACE(120 * MINUTE, "race");

    companion object {
        /** The settings' session keys, in the order the settings list them. */
        val SETTING_KEYS = listOf("race", "sprint", "qualifying", "sprint_qualifying", "practice")

        /** Live timing's SessionInfo.Name ("Race", "Sprint Qualifying", "Practice 2") → kind. */
        fun ofSessionName(name: String?): F1Kind? = when (name?.trim()?.lowercase()) {
            "race" -> RACE
            "sprint" -> SPRINT
            "qualifying" -> QUALIFYING
            "sprint qualifying", "sprint shootout" -> SPRINT_QUALIFYING
            "practice 1", "day 1" -> PRACTICE_1
            "practice 2", "day 2" -> PRACTICE_2
            "practice 3", "day 3" -> PRACTICE_3
            else -> null
        }
    }
}

internal const val MINUTE = 60_000L
internal const val HOUR = 60 * MINUTE

data class F1Session(val kind: F1Kind, val start: Long) {
    val end: Long get() = start + kind.durationMs
}

data class F1Weekend(val season: String, val round: String, val raceName: String, val sessions: List<F1Session>) {
    /** "Abu Dhabi GP" */
    val shortName: String get() = raceName.replace("Grand Prix", "GP").trim()
    val id: String get() = "$season-$round"
}

data class F1DriverStanding(
    val position: Int,
    val points: String,
    val wins: Int,
    val code: String,
    val givenName: String,
    val familyName: String,
    val number: String?,
    val team: String?,
)

data class F1TeamStanding(val position: Int, val points: String, val wins: Int, val name: String)

data class F1ResultRow(val position: Int?, val code: String, val team: String?, val status: String?, val time: String?, val points: String?)

data class F1Results(val season: String, val round: String, val raceName: String, val kind: F1Kind, val rows: List<F1ResultRow>)

/** The free Jolpica (Ergast-compatible) API: the season's schedule, standings and results. */
object Jolpica {
    const val BASE = "https://api.jolpi.ca/ergast/f1"
    const val SEASON_URL = "$BASE/current.json"
    const val NEXT_URL = "$BASE/current/next.json"
    const val DRIVER_STANDINGS_URL = "$BASE/current/driverStandings.json"
    const val TEAM_STANDINGS_URL = "$BASE/current/constructorStandings.json"
    const val LAST_RESULTS_URL = "$BASE/current/last/results.json"
    const val LAST_SPRINT_URL = "$BASE/current/last/sprint.json"
    const val LAST_QUALIFYING_URL = "$BASE/current/last/qualifying.json"

    /**
     * Whether an HTTP status from Jolpica means "nothing there" rather than a failure: the last
     * results, sprint and qualifying answer 404 while the current season has none yet (every New
     * Year until round 1). Treated as no data: no card, and never an error that stops the other F1 cards.
     */
    fun isNoData(httpCode: Int): Boolean = httpCode == 404

    /** Every race weekend in MRData.RaceTable.Races (the season, or just `next`), sessions in order. */
    fun parseSchedule(json: String): List<F1Weekend> {
        val races = runCatching { parseJson(json)["MRData"]["RaceTable"]["Races"].children() }.getOrDefault(emptyList())
        return races.mapNotNull { parseWeekend(it) }.sortedBy { it.sessions.first().start }
    }

    private fun parseWeekend(race: JsonElement): F1Weekend? {
        val sessions = buildList {
            fun session(kind: F1Kind, obj: JsonElement?) {
                val start = obj?.let { at(it["date"].str(), it["time"].str()) } ?: return
                add(F1Session(kind, start))
            }
            session(F1Kind.PRACTICE_1, race["FirstPractice"])
            session(F1Kind.PRACTICE_2, race["SecondPractice"])
            session(F1Kind.PRACTICE_3, race["ThirdPractice"])
            session(F1Kind.SPRINT_QUALIFYING, race["SprintQualifying"] ?: race["SprintShootout"])
            session(F1Kind.SPRINT, race["Sprint"])
            session(F1Kind.QUALIFYING, race["Qualifying"])
            session(F1Kind.RACE, race)
        }.sortedBy { it.start }
        if (sessions.isEmpty()) return null
        return F1Weekend(
            season = race["season"].str().orEmpty(),
            round = race["round"].str().orEmpty(),
            raceName = race["raceName"].str()?.takeIf { it.isNotBlank() } ?: "Grand Prix",
            sessions = sessions,
        )
    }

    /** "2026-12-06" + "13:00:00Z" → epoch millis (UTC). A missing time means it isn't scheduled yet. */
    private fun at(date: String?, time: String?): Long? {
        if (date.isNullOrBlank() || time.isNullOrBlank()) return null
        val t = if (time.endsWith("Z") || time.contains('+')) time else "${time}Z"
        return F1Time.parse("${date}T$t")
    }

    fun parseDriverStandings(json: String): List<F1DriverStanding> {
        val list = runCatching {
            parseJson(json)["MRData"]["StandingsTable"]["StandingsLists"].children().firstOrNull()["DriverStandings"].children()
        }.getOrDefault(emptyList())
        return list.mapNotNull { row ->
            val driver = row["Driver"] ?: return@mapNotNull null
            val family = driver["familyName"].str().orEmpty()
            F1DriverStanding(
                position = row["position"].int() ?: row["positionText"].int() ?: return@mapNotNull null,
                points = row["points"].str() ?: "0",
                wins = row["wins"].int() ?: 0,
                code = driver["code"].str()?.takeIf { it.isNotBlank() } ?: family.take(3).uppercase(),
                givenName = driver["givenName"].str().orEmpty(),
                familyName = family,
                number = driver["permanentNumber"].str(),
                team = row["Constructors"].children().lastOrNull()["name"].str(),
            )
        }.sortedBy { it.position }
    }

    fun parseTeamStandings(json: String): List<F1TeamStanding> {
        val list = runCatching {
            parseJson(json)["MRData"]["StandingsTable"]["StandingsLists"].children().firstOrNull()["ConstructorStandings"].children()
        }.getOrDefault(emptyList())
        return list.mapNotNull { row ->
            F1TeamStanding(
                position = row["position"].int() ?: row["positionText"].int() ?: return@mapNotNull null,
                points = row["points"].str() ?: "0",
                wins = row["wins"].int() ?: 0,
                name = row["Constructor"]["name"].str() ?: return@mapNotNull null,
            )
        }.sortedBy { it.position }
    }

    /** `last/results.json`, `last/sprint.json` or `last/qualifying.json`. */
    fun parseResults(json: String, kind: F1Kind): F1Results? = runCatching { parseResultsOrThrow(json, kind) }.getOrNull()

    private fun parseResultsOrThrow(json: String, kind: F1Kind): F1Results? {
        val race = runCatching { parseJson(json)["MRData"]["RaceTable"]["Races"].children().firstOrNull() }.getOrNull() ?: return null
        val rows = (race["Results"] ?: race["SprintResults"] ?: race["QualifyingResults"]).children().mapNotNull { row ->
            val driver = row["Driver"] ?: return@mapNotNull null
            F1ResultRow(
                position = row["position"].int(),
                code = driver["code"].str()?.takeIf { it.isNotBlank() } ?: driver["familyName"].str().orEmpty().take(3).uppercase(),
                team = row["Constructor"]["name"].str(),
                status = row["status"].str(),
                time = row["Time"]["time"].str() ?: row["Q3"].str() ?: row["Q2"].str() ?: row["Q1"].str(),
                points = row["points"].str(),
            )
        }
        if (rows.isEmpty()) return null
        return F1Results(race["season"].str().orEmpty(), race["round"].str().orEmpty(), race["raceName"].str().orEmpty(), kind, rows)
    }
}
