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

import kotlin.math.abs

/**
 * A running timer's end read from a notification's extras where One UI's Live Notifications /
 * Now Bar and Android 16 Live Updates keep it, and the debug report's dump of those extras.
 *
 * Works on the extras as a plain tree (TimerProvider converts the Bundle): a nested Bundle is a
 * Map, a list or array is a List, a CharSequence is a String, a RemoteViews is [Views] (what a
 * parcel scan of it found, [TimerViewsScan]) and anything else (Icon, PendingIntent) is [Opaque].
 * That keeps it pure Kotlin, unit tested on the JVM (LiveTimerExtrasTest).
 *
 * Where One UI keeps it (Samsung's framework `Notification`: keys are all under `android.`):
 * - `android.ongoingActivityChronometerBase` (long, a Chronometer base: elapsedRealtime), with
 *   `android.ongoingActivityChronometerCountdown` and `android.ongoingActivityChronometerStart`
 *   (Notification.OngoingActivityStyle);
 * - a RemoteViews with a Chronometer: `android.ongoingActivityNoti.chronometerRemoteView`, the
 *   chip / Now Bar / expanded views (`...chipExpandedView`, `...nowbarRemoteView`,
 *   `...expandedRemoteView`, `android.ongoingActivityExpandedChipView`, ...), anywhere in the extras;
 * - the chip text (`android.ongoingActivityNoti.chipExpandedText`, `android.ongoingActivityExpandedChipText`);
 * - Android 16's `android.shortCriticalText` (the status bar chip text of a promoted notification).
 * Which of these Samsung Clock fills on a given One UI version isn't documented, so every one is
 * tried, in that order, and the debug report lists what a notification really carries.
 */
object LiveTimerExtras {
    /** A RemoteViews in the extras: its parcel size and the chronometer a scan found in it. */
    data class Views(val bytes: Int, val chrono: TimerViewsScan.Chrono?)

    /** A value that isn't read (Icon, PendingIntent, ...), by its class's simple name. */
    data class Opaque(val type: String)

    /**
     * What was found: an end time (epoch ms) for a running timer, or the time left of a stopped
     * (paused) one; [source] names the key it came from, for the debug report.
     */
    data class Found(val endsAt: Long?, val remaining: Long?, val stopped: Boolean, val source: String)

    const val EXTRA_SHORT_CRITICAL_TEXT = "android.shortCriticalText"
    const val EXTRA_REQUEST_PROMOTED = "android.requestPromotedOngoing"

    /** Chip texts: a chip shows a countdown, never a clock time, so an "m:ss" there is the time left. */
    private val CHIP_TEXT_KEYS = listOf(
        EXTRA_SHORT_CRITICAL_TEXT,
        "android.ongoingActivityNoti.chipExpandedText",
        "android.ongoingActivityExpandedChipText",
    )

    /** One UI info texts: these may hold the end clock time, so only a worded duration counts. */
    private val INFO_TEXT_KEYS = listOf(
        "android.ongoingActivityNoti.nowbarPrimaryInfo",
        "android.ongoingActivityNoti.nowbarSecondaryInfo",
        "android.ongoingActivityNoti.primaryInfo",
        "android.ongoingActivityNoti.tertiaryInfo",
        "android.ongoingActivityPrimaryInfo",
        "android.ongoingActivitySecondaryInfo",
        "android.ongoingActivityMoreInfo",
    )

    private val END_WORDS = listOf("endtime", "end_time", "finishtime", "expiretime", "targettime", "deadline")
    private val REMAINING_WORDS = listOf("remain", "timeleft", "lefttime", "time_left")

    /** Keys the debug dump calls out (the One UI live-notification and Android 16 families). */
    private val NOTABLE_WORDS = listOf("chronometer", "nowbar", "ongoing", "remain", "end", "time", "promot", "critical", "progress", "capsule", "sem")

    /**
     * The end of a running timer (or what's left of a stopped one) in [extras], or null.
     * [postedWall] is when the notification was posted: a text time is as of then.
     */
    fun find(extras: Map<String, Any?>, nowWall: Long, nowElapsed: Long, postedWall: Long): Found? {
        val entries = flatten(extras)

        // 1. A Chronometer base key (Samsung's OngoingActivityStyle, or a key named like one).
        for ((path, map, key, value) in entries) {
            val k = key.lowercase()
            if (!k.contains("chronometer") || !k.endsWith("base")) continue
            val base = (value as? Number)?.toLong() ?: continue
            val countDown = siblingBool(map, key, "countdown")
            val started = siblingBool(map, key, "start")
            chronoFound(base, countDown, started, nowWall, nowElapsed, path)?.let { return it }
        }

        // 2. A RemoteViews anywhere in the extras with a Chronometer in it (the chip's own view).
        for ((path, _, _, value) in entries) {
            val chrono = (value as? Views)?.chrono ?: continue
            chronoFound(chrono.base, chrono.countDown, chrono.started, nowWall, nowElapsed, path, viewsOnly = true)
                ?.let { return it }
        }

        // 3. A number under a key that names an end time or the time left.
        for ((path, _, key, value) in entries) {
            val n = (value as? Number)?.toLong() ?: continue
            val k = key.lowercase()
            if (END_WORDS.any { k.contains(it) } && n > nowWall && n < nowWall + DAY_MS) {
                return Found(n, null, false, path)
            }
            if (REMAINING_WORDS.any { k.contains(it) } && n in 1_000L..DAY_MS) {
                return Found(postedWall + n, null, false, path)
            }
        }

        // 4. A chip text: "4:32", "1:02:03" or "5 min".
        for (key in CHIP_TEXT_KEYS) {
            val text = extras[key] as? String ?: continue
            val left = TimerSources.remainingFromText(text) ?: TimerSources.durationFromText(text) ?: continue
            return Found(postedWall + left, null, false, key)
        }

        // 5. A One UI info text with a worded duration ("4 min left"), never a bare "19:58".
        for (key in INFO_TEXT_KEYS) {
            val text = extras[key] as? String ?: continue
            val left = TimerSources.durationFromText(text) ?: continue
            return Found(postedWall + left, null, false, key)
        }
        return null
    }

    /**
     * A chronometer [base] as a timer: a base within a day of elapsedRealtime (the Chronometer clock)
     * or of the wall clock. A base in the future counts down to it; a passed base only counts when
     * the chronometer is known to count down (a stopwatch counts up from a passed base). A stopped
     * chronometer with time left is a paused timer.
     */
    private fun chronoFound(
        base: Long,
        countDown: Boolean?,
        started: Boolean?,
        nowWall: Long,
        nowElapsed: Long,
        path: String,
        viewsOnly: Boolean = false,
    ): Found? {
        val delta = when {
            abs(base - nowElapsed) < DAY_MS -> base - nowElapsed
            !viewsOnly && abs(base - nowWall) < DAY_MS -> base - nowWall
            else -> return null
        }
        if (started == false) {
            return if (delta > 0) Found(null, delta, true, path) else null
        }
        if (delta <= 0 && countDown != true) return null
        return Found(nowWall + delta, null, false, path)
    }

    /** A boolean beside [baseKey] in the same bundle whose name has [word] ("...Countdown", "...Start"). */
    private fun siblingBool(map: Map<String, Any?>, baseKey: String, word: String): Boolean? {
        val stem = baseKey.dropLast(4).lowercase() // without "Base"
        return map.entries.firstOrNull { (k, v) ->
            v is Boolean && k.lowercase().let { it.startsWith(stem) && it.removePrefix(stem).startsWith(word) }
        }?.value as? Boolean
    }

    private data class Entry(val path: String, val map: Map<String, Any?>, val key: String, val value: Any?)

    /** Every key in [extras] and its nested bundles (and bundles in lists), with a "a/b[0]/c" path. */
    private fun flatten(extras: Map<String, Any?>, prefix: String = "", depth: Int = 0, out: MutableList<Entry> = mutableListOf()): List<Entry> {
        if (depth > MAX_DEPTH) return out
        for (key in extras.keys.sorted()) {
            val value = extras[key]
            val path = prefix + key
            out += Entry(path, extras, key, value)
            @Suppress("UNCHECKED_CAST")
            when (value) {
                is Map<*, *> -> flatten(value as Map<String, Any?>, "$path/", depth + 1, out)
                is List<*> -> value.forEachIndexed { i, item ->
                    if (item is Map<*, *>) flatten(item as Map<String, Any?>, "$path[$i]/", depth + 1, out)
                }
            }
        }
        return out
    }

    /**
     * The debug report's dump of [extras]: one line per key (nested bundles indented under theirs),
     * the key's name and the value's type, never a text: a text shows only whether it holds an
     * "m:ss" time or a worded duration and its length; a number that looks like a time (epoch ms or
     * elapsedRealtime within a week) shows as seconds from now, a small one as itself; a RemoteViews
     * shows its size and what a chronometer scan found. Keys of the live-notification families are
     * marked with a "*".
     */
    fun dump(extras: Map<String, Any?>, nowWall: Long, nowElapsed: Long, indent: String = "   "): List<String> =
        buildList { dumpInto(this, extras, nowWall, nowElapsed, indent, 0) }

    @Suppress("UNCHECKED_CAST")
    private fun dumpInto(out: MutableList<String>, extras: Map<String, Any?>, nowWall: Long, nowElapsed: Long, indent: String, depth: Int) {
        if (depth > MAX_DEPTH) {
            out += "$indent(deeper bundles not shown)"
            return
        }
        for (key in extras.keys.sorted()) {
            val value = extras[key]
            val mark = if (NOTABLE_WORDS.any { key.lowercase().contains(it) }) "*" else ""
            out += "$indent$mark$key: ${describe(value, nowWall, nowElapsed)}"
            when (value) {
                is Map<*, *> -> dumpInto(out, value as Map<String, Any?>, nowWall, nowElapsed, "$indent  ", depth + 1)
                is List<*> -> value.take(MAX_LIST).forEachIndexed { i, item ->
                    if (item is Map<*, *>) {
                        out += "$indent  [$i]: Bundle(${item.size} keys)"
                        dumpInto(out, item as Map<String, Any?>, nowWall, nowElapsed, "$indent    ", depth + 1)
                    }
                }
            }
        }
    }

    /** One value's type and safe facts (see [dump]). */
    fun describe(value: Any?, nowWall: Long, nowElapsed: Long): String = when (value) {
        null -> "null"
        is Boolean -> "bool $value"
        is String -> {
            val numeric = value.trim().toLongOrNull()
            when {
                numeric != null -> "text number ${number(numeric, nowWall, nowElapsed)}"
                else -> {
                    val facts = listOfNotNull(
                        "time".takeIf { TimerSources.hasTime(value) },
                        "duration".takeIf { TimerSources.durationFromText(value) != null },
                    ).ifEmpty { listOf("no-time") }
                    "text(${value.length}) ${facts.joinToString("+")}"
                }
            }
        }
        is Int -> "int ${number(value.toLong(), nowWall, nowElapsed)}"
        is Long -> "long ${number(value, nowWall, nowElapsed)}"
        is Float, is Double -> "${value.javaClass.simpleName.lowercase()} ${(value as Number).toDouble().let { if (abs(it) <= 1e6) it.toString() else "(large)" }}"
        is Number -> "${value.javaClass.simpleName} ${number(value.toLong(), nowWall, nowElapsed)}"
        is Map<*, *> -> "Bundle(${value.size} keys)"
        is List<*> -> "list(${value.size}${value.firstOrNull()?.let { " of ${typeName(it)}" } ?: ""})"
        is Views -> "RemoteViews(${value.bytes} B, " + (value.chrono?.let { c ->
            val base = number(c.base, nowWall, nowElapsed)
            "chronometer base=$base countDown=${c.countDown} started=${c.started}"
        } ?: "no chronometer") + ")"
        is Opaque -> value.type
        else -> value.javaClass.simpleName
    }

    private fun typeName(v: Any): String = when (v) {
        is Map<*, *> -> "Bundle"
        is Views -> "RemoteViews"
        is Opaque -> v.type
        is String -> "text"
        else -> v.javaClass.simpleName
    }

    /** A number as seconds from now when it looks like a wall-clock or elapsedRealtime time; else itself if small. */
    fun number(v: Long, nowWall: Long, nowElapsed: Long): String = when {
        abs(v - nowWall) < WEEK_MS -> "wall ${rel(v - nowWall)}"
        abs(v - nowElapsed) < DAY_MS -> "uptime ${rel(v - nowElapsed)}" + if (abs(v) <= SMALL) " or $v" else ""
        abs(v) <= SMALL -> "$v"
        else -> "(large)"
    }

    private fun rel(deltaMs: Long): String = (if (deltaMs >= 0) "+" else "") + "${deltaMs / 1000}s"

    private const val DAY_MS = 24 * 60 * 60 * 1000L
    private const val WEEK_MS = 7 * DAY_MS
    private const val SMALL = 100_000_000L // ~27 h in ms; colours and ids are larger or negative
    private const val MAX_DEPTH = 4
    private const val MAX_LIST = 8
}
