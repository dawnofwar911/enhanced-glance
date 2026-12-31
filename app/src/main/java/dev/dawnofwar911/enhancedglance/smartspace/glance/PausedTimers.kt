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

import org.json.JSONObject

/**
 * A paused phone timer's time left, for clock apps whose paused notification doesn't carry a
 * countdown (Samsung Clock, One UI 9: the chip's chronometer is reset, the texts hold no time).
 *
 * Pure Kotlin (org.json only), unit tested on the JVM (PausedTimersTest).
 */
object PausedTimers {
    /** Where a paused timer's time left came from, for the debug report (never a text value). */
    enum class Source(val label: String) {
        REMEMBERED("remembered from when it was running"),
        CHIP_TEXT("chip view text"),
        STOPPED_CHRONOMETER("stopped chip chronometer"),
        INFO_DURATION("worded duration in the info text"),
        NONE("none (card says Paused)"),
    }

    data class Result(val remainingMs: Long?, val source: Source)

    /**
     * The time left of a paused timer, in this order: [remembered] (from the running state of the
     * same notification, [Memory]); the first m:ss / h:mm:ss among the chip view's [chipTexts]
     * (a chip shows a countdown, so there a bare "12:49" is the time left, unlike One UI's
     * notification texts, which hold the end clock time); a stopped chronometer's
     * [stoppedChronometerLeft]; a worded duration in [infoTexts]; else no time.
     */
    fun resolve(
        remembered: Long?,
        chipTexts: List<String>,
        stoppedChronometerLeft: Long?,
        infoTexts: List<String>,
    ): Result {
        remembered?.takeIf { it > 0 }?.let { return Result(it, Source.REMEMBERED) }
        chipTexts.firstNotNullOfOrNull { TimerSources.remainingFromText(it) }?.let { return Result(it, Source.CHIP_TEXT) }
        stoppedChronometerLeft?.takeIf { it in 1..DAY_MS }?.let { return Result(it, Source.STOPPED_CHRONOMETER) }
        infoTexts.firstNotNullOfOrNull { TimerSources.durationFromText(it) }?.let { return Result(it, Source.INFO_DURATION) }
        return Result(null, Source.NONE)
    }

    /**
     * What's left on a stopped (paused) countdown chronometer: its [base] less the elapsedRealtime
     * when the notification was posted ([elapsedAtPost]), as a stopped chronometer stands still at
     * what it showed then. Null for a running one, one counting up, or one with nothing left.
     */
    fun stoppedLeft(base: Long, countDown: Boolean?, started: Boolean?, elapsedAtPost: Long): Long? {
        if (started != false || countDown == false) return null
        return (base - elapsedAtPost).takeIf { it in 1..DAY_MS }
    }

    /**
     * Per timer notification (by key): its end while last seen running, and once paused, when that
     * was and the time left then. A paused timer's time left is worked out once (end − when the
     * pause was first seen) and then kept, so it stays still; resuming forgets it. Kept as JSON in
     * the app's private storage so a restart keeps a paused timer's time ([encode] / [decode]).
     * Holds only times, never a title or label.
     */
    class Memory(entries: Map<String, Entry> = emptyMap()) {
        data class Entry(
            /** Epoch ms it was ending at while running; null when it ran without a known end. */
            val endsAt: Long?,
            /** When it was last seen running. */
            val seenAt: Long,
            val pausedAt: Long? = null,
            val pausedRemaining: Long? = null,
            /** Which [Source] first gave [pausedRemaining] (its name). */
            val pausedSource: String? = null,
        )

        private val map = LinkedHashMap(entries)

        val entries: Map<String, Entry> get() = map.toMap()

        /** Seen running, ending at [endsAt] (null: running, end unknown). Returns whether anything changed. */
        fun onRunning(key: String, endsAt: Long?, now: Long): Boolean {
            val old = map[key]
            val same = old != null && old.pausedAt == null &&
                (old.endsAt == endsAt || old.endsAt != null && endsAt != null && kotlin.math.abs(old.endsAt - endsAt) <= SAME_END_MS)
            if (same) return false
            map[key] = Entry(endsAt, now)
            trim()
            return true
        }

        /**
         * Seen paused, its notification posted at [postedAt]: the time left remembered for it, or
         * worked out now from its end while running (posted after it was last seen running means
         * posted when it was paused; else the pause is first seen now). Null when it wasn't seen
         * running with an end, or that end has passed by the time it was paused.
         */
        fun onPaused(key: String, postedAt: Long, now: Long): Long? {
            val old = map[key] ?: return null
            old.pausedRemaining?.let { return it }
            val endsAt = old.endsAt ?: return null
            val pausedAt = if (postedAt > old.seenAt && postedAt <= now) postedAt else now
            val left = endsAt - pausedAt
            if (left <= 0) return null
            map[key] = old.copy(pausedAt = pausedAt, pausedRemaining = left, pausedSource = Source.REMEMBERED.name)
            return left
        }

        /** Keeps a paused timer's time left read another way ([source]), so it stays put while paused. */
        fun rememberPaused(key: String, remaining: Long, source: Source, now: Long) {
            val old = map[key]
            map[key] = (old ?: Entry(endsAt = null, seenAt = now)).copy(
                pausedAt = now,
                pausedRemaining = remaining,
                pausedSource = source.name,
            )
            trim()
        }

        /** Which [Source] first gave [key]'s paused time, if one is kept. */
        fun pausedSource(key: String): Source? =
            map[key]?.pausedSource?.let { name -> Source.values().firstOrNull { it.name == name } }

        /** Forgets timers whose notification is gone and any not seen for [MAX_AGE_MS]. Returns whether anything changed. */
        fun retain(liveKeys: Set<String>, now: Long): Boolean {
            val before = map.size
            map.keys.retainAll { key ->
                val e = map[key]!!
                key in liveKeys && now - maxOf(e.seenAt, e.pausedAt ?: 0L) < MAX_AGE_MS
            }
            return map.size != before
        }

        private fun trim() {
            while (map.size > MAX_ENTRIES) map.remove(map.keys.first())
        }

        fun encode(): String = JSONObject().apply {
            map.forEach { (key, e) ->
                put(key, JSONObject().apply {
                    e.endsAt?.let { put("endsAt", it) }
                    put("seenAt", e.seenAt)
                    e.pausedAt?.let { put("pausedAt", it) }
                    e.pausedRemaining?.let { put("pausedRemaining", it) }
                    e.pausedSource?.let { put("pausedSource", it) }
                })
            }
        }.toString()

        companion object {
            fun decode(json: String?): Memory {
                if (json.isNullOrBlank()) return Memory()
                return runCatching {
                    val o = JSONObject(json)
                    val entries = o.keys().asSequence().mapNotNull { key ->
                        val e = o.optJSONObject(key) ?: return@mapNotNull null
                        key to Entry(
                            endsAt = if (e.has("endsAt")) e.getLong("endsAt") else null,
                            seenAt = e.optLong("seenAt", 0L),
                            pausedAt = if (e.has("pausedAt")) e.getLong("pausedAt") else null,
                            pausedRemaining = if (e.has("pausedRemaining")) e.getLong("pausedRemaining") else null,
                            pausedSource = e.optString("pausedSource").takeIf { it.isNotEmpty() },
                        )
                    }.toMap()
                    Memory(entries)
                }.getOrElse { Memory() }
            }
        }
    }

    const val MAX_AGE_MS = 2 * 24 * 60 * 60 * 1000L
    private const val MAX_ENTRIES = 16
    private const val SAME_END_MS = 1_500L
    private const val DAY_MS = 24 * 60 * 60 * 1000L
}
