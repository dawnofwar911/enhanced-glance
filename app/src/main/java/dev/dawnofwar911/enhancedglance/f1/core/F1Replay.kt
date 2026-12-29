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

import java.util.zip.GZIPInputStream
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * A recorded session played back through the same state, card and alerts as live timing.
 *
 * File format `eg-f1-replay/1`, one JSON value per line:
 * 1. header: `{"format":"eg-f1-replay/1","name":"…","t0":<epoch ms of offset 0>}`
 * 2. `{"initial": {<topic>: <state>, …}}`: the state at offset 0
 * 3. then `[offsetMs, "Topic", patch]`, in time order.
 */
class F1Replay(
    val name: String,
    /** Epoch millis of offset 0 in the original session. */
    val t0: Long,
    val initial: Map<String, JsonElement>,
    val events: List<Event>,
) {
    data class Event(val offsetMs: Long, val topic: String, val patch: JsonElement)

    val durationMs: Long get() = events.lastOrNull()?.offsetMs ?: 0L

    /** Plays [replay] forward; [advanceTo] applies every event up to an offset (never backwards). */
    class Cursor(private val replay: F1Replay) {
        val state = F1State(replay.initial)
        private var index = 0
        var offsetMs = 0L
            private set

        val finished: Boolean get() = index >= replay.events.size

        /** Applies the events up to [offsetMs]; returns how many were applied. */
        fun advanceTo(offsetMs: Long): Int = next(offsetMs).size

        /** Applies the events up to [offsetMs] and returns them as updates (to feed another state too). */
        fun next(offsetMs: Long): List<FeedUpdate> {
            val out = ArrayList<FeedUpdate>()
            while (index < replay.events.size && replay.events[index].offsetMs <= offsetMs) {
                val e = replay.events[index++]
                val update = FeedUpdate(e.topic, e.patch, replay.t0 + e.offsetMs)
                state.apply(update)
                out += update
            }
            this.offsetMs = maxOf(this.offsetMs, offsetMs)
            return out
        }
    }

    /** The state [offsetMs] into the replay. */
    fun stateAt(offsetMs: Long): F1State = Cursor(this).also { it.advanceTo(offsetMs) }.state

    /** The replay's position at wall time [now] when started at [startedAt] at [speed]x. */
    fun offsetAt(startedAt: Long, speed: Int, now: Long): Long = ((now - startedAt).coerceAtLeast(0) * speed).coerceAtMost(durationMs)

    fun encode(): String = buildString {
        append(jsonOf("format" to FORMAT, "name" to name, "t0" to t0)).append('\n')
        append(jsonOf("initial" to JsonObject(initial))).append('\n')
        for (e in events) {
            append(JsonArray(listOf(JsonPrimitive(e.offsetMs), JsonPrimitive(e.topic), e.patch))).append('\n')
        }
    }

    companion object {
        const val FORMAT = "eg-f1-replay/1"

        /**
         * The bundled replay, plain text in app/src/main/assets. Never name an asset `*.gz`: the
         * Android Gradle plugin packages `x.gz` as `x`, decompressed, so opening `x.gz` on the
         * device fails with FileNotFoundException (the main-44 replay bug). The APK deflates it.
         */
        const val ASSET = "f1/replay_abu_dhabi_2026_race.jsonl"

        /** A replay file's bytes: plain text, or gzipped (a file made by tools/f1replay). */
        fun decode(bytes: ByteArray): F1Replay {
            val gzipped = bytes.size >= 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()
            val text = if (gzipped) GZIPInputStream(bytes.inputStream()).bufferedReader().readText() else bytes.decodeToString()
            return parse(text)
        }
        /** Developer options: the replay speeds offered. */
        val SPEEDS = listOf(10, 30, 60)

        /** "Preview a race" in F1 settings: the race in about a minute and a half. */
        const val PREVIEW_SPEED = 60

        /** How long the preview's results card stays before the preview ends by itself. */
        const val PREVIEW_RESULTS_MS = 45_000L

        /**
         * The meeting's short name for the card and notifications: live timing's meeting when
         * known, else the replay's own name ("2026 Abu Dhabi Grand Prix · Race"), as "Abu Dhabi GP".
         */
        fun shortMeeting(meeting: String?, replayName: String): String {
            val name = meeting?.takeIf { it.isNotBlank() } ?: replayName.substringBefore(" · ").replace(Regex("^\\d{4}\\s+"), "")
            return name.replace("Grand Prix", "GP").trim()
        }

        fun parse(text: String): F1Replay {
            val lines = text.lineSequence().filter { it.isNotBlank() }.iterator()
            require(lines.hasNext()) { "empty replay" }
            val header = parseJson(lines.next())
            require(header["format"].str() == FORMAT) { "not an $FORMAT file" }
            val initial = if (lines.hasNext()) parseJson(lines.next())["initial"].obj().orEmpty() else emptyMap()
            val events = ArrayList<Event>()
            while (lines.hasNext()) {
                val a = parseJson(lines.next()).arr() ?: continue
                val offset = a.getOrNull(0).long() ?: continue
                val topic = a.getOrNull(1).str() ?: continue
                val patch = a.getOrNull(2) ?: continue
                events += Event(offset, topic, patch)
            }
            events.sortBy { it.offsetMs }
            return F1Replay(header["name"].str().orEmpty(), header["t0"].long() ?: 0L, initial, events)
        }

        /**
         * Builds a replay from timed updates: those before [t0] become the initial state; the rest
         * are coalesced per topic into [bucketMs] buckets (patches merged in order), except the
         * topics in [exact], which keep every update.
         */
        fun build(
            name: String,
            t0: Long,
            updates: List<FeedUpdate>,
            base: Map<String, JsonElement> = emptyMap(),
            bucketMs: Long = 10_000L,
            exact: Set<String> = setOf("TrackStatus", "SessionStatus", "RaceControlMessages"),
        ): F1Replay {
            val sorted = updates.filter { it.utc != null }.sortedBy { it.utc }
            val start = F1State(base)
            sorted.filter { it.utc!! < t0 }.forEach { start.apply(it) }
            val buckets = LinkedHashMap<Pair<String, Long>, Pair<Long, JsonElement>>()
            val events = ArrayList<Event>()
            for (u in sorted) {
                val offset = u.utc!! - t0
                if (offset < 0) continue
                if (u.topic in exact) {
                    events += Event(offset, u.topic, u.patch)
                    continue
                }
                val key = u.topic to offset / bucketMs
                val prev = buckets[key]
                buckets[key] = offset to (prev?.let { F1Merge.merge(it.second, u.patch) } ?: u.patch)
            }
            buckets.forEach { (key, value) -> events += Event(value.first, key.first, value.second) }
            events.sortBy { it.offsetMs }
            return F1Replay(name, t0, start.topics, events)
        }
    }
}
