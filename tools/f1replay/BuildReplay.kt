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


import dev.dawnofwar911.enhancedglance.f1.core.*
import java.io.File
import kotlinx.serialization.json.*

// Builds the bundled replay from OpenF1 rows (work/f1data/*.json) with the app's own converter.
fun main(args: Array<String>) {
    val dir = File(args[0]); val out = File(args[1])
    val bucket = args.getOrNull(2)?.toLong() ?: 10_000L
    val minGapStep = args.getOrNull(3)?.toDouble() ?: 0.1
    fun rows(n: String) = OpenF1.rows(File(dir, "$n.json").readText())
    val conv = OpenF1.Converter()
    val session = OpenF1.parseSession(File(dir, "sessions.json").readText())!!
    val updates = ArrayList<FeedUpdate>()
    updates += conv.session(session, "Abu Dhabi Grand Prix").map { it.copy(utc = 0L) }
    updates += conv.convert("drivers", rows("drivers")).map { it.copy(utc = 0L) }
    updates += FeedUpdate("LapCount", buildJsonObject { put("CurrentLap", 0); put("TotalLaps", 58) }, 0L)
    updates += FeedUpdate("TrackStatus", buildJsonObject { put("Status", "1"); put("Message", "AllClear") }, 0L)
    updates += FeedUpdate("SessionStatus", buildJsonObject { put("Status", "Inactive") }, 0L)
    for (e in listOf("position", "laps", "pit", "race_control")) updates += conv.convert(e, rows(e))
    // Intervals: gap to the leader only (P2's is the leader's gap), and only when it moved by minGapStep.
    val last = HashMap<String, Double>()
    for (r in rows("intervals")) {
        val n = r.jsonObject["driver_number"]?.jsonPrimitive?.content ?: continue
        val g = r.jsonObject["gap_to_leader"]?.jsonPrimitive ?: continue
        if (g is JsonNull) continue
        val v = g.doubleOrNull
        val text = if (v == null) g.content else if (v <= 0) "" else "+" + String.format(java.util.Locale.US, "%.1f", v)
        val key = v ?: -1.0
        if (v != null && last[n]?.let { Math.abs(it - v) < minGapStep } == true) continue
        last[n] = key
        val at = F1Time.parse(r.jsonObject["date"]?.jsonPrimitive?.content) ?: continue
        updates += FeedUpdate("TimingData", buildJsonObject { putJsonObject("Lines") { putJsonObject(n) { put("GapToLeader", text) } } }, at)
    }
    // Final classification right after the chequered flag (retirements, final gaps).
    val chequer = F1Time.parse("2026-12-06T14:31:08.306Z")!!
    updates += conv.convert("session_result", rows("session_result")).map { it.copy(utc = chequer + 30_000) }
    // DNFs: retired once their last lap is done.
    val laps = rows("laps")
    for (r in rows("session_result")) {
        val o = r.jsonObject
        if (o["dnf"]?.jsonPrimitive?.booleanOrNull != true) continue
        val n = o["driver_number"]!!.jsonPrimitive.content
        val lastLap = laps.filter { it.jsonObject["driver_number"]?.jsonPrimitive?.content == n }
            .mapNotNull { F1Time.parse(it.jsonObject["date_start"]?.jsonPrimitive?.content) }.maxOrNull()
        val at = (lastLap ?: F1Time.parse("2026-12-06T13:04:00Z")!!) + 100_000
        updates += FeedUpdate("TimingData", buildJsonObject { putJsonObject("Lines") { putJsonObject(n) { put("Retired", true) } } }, at)
    }
    val t0 = F1Time.parse("2026-12-06T13:01:00Z")!!
    val end = F1Time.parse("2026-12-06T14:39:00Z")!!
    val replay = F1Replay.build("2026 Abu Dhabi Grand Prix · Race", t0, updates.filter { (it.utc ?: 0) <= end }, bucketMs = bucket)
    out.writeText(replay.encode())
    println("events=${replay.events.size} duration=${replay.durationMs / 60000.0} min bytes=${out.length()}")
    val byTopic = replay.events.groupingBy { it.topic }.eachCount(); println(byTopic)
    val live = F1Live.from(replay.stateAt(replay.durationMs), F1Follow(setOf("NOR")))
    println("final: ${live.phase} lap ${live.lap}/${live.totalLaps} leader ${live.leader?.code} gap ${live.leaderGap} fl ${live.fastestLap} followed ${live.followed}")
}
