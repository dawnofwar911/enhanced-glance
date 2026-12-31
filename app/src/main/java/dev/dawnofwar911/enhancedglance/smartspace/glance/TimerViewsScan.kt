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

/**
 * Reads a Chronometer's settings straight out of a parcelled RemoteViews, without inflating it.
 *
 * Samsung Clock (One UI 9) keeps a running timer's countdown only in a RemoteViews (the Now Bar /
 * status bar chip, `ongoingActivityNoti.chronometerRemoteView`). Inflating that in another app can
 * fail (a layout or view class the app can't build), and then the card could only say "Running".
 * `RemoteViews.setChronometer(id, base, format, started)` and `setChronometerCountDown(id, down)`
 * are stored as reflection actions: an int view id, the method name ("setBase", "setStarted",
 * "setCountDown") as a String8 (Android 12+) or String16 (older), an int type, then the value
 * (a long for setBase, an int 0/1 for a boolean). This finds those by name in the parcel's words.
 *
 * Pure Kotlin over the parcel's 32-bit little-endian words (Android: Parcel.readInt at each
 * 4-byte offset; a word it can't read is 0), unit tested on the JVM (TimerViewsScanTest).
 */
object TimerViewsScan {
    /** What the scan found: [base] in SystemClock.elapsedRealtime() millis; null where not set. */
    data class Chrono(val base: Long, val countDown: Boolean?, val started: Boolean?)

    const val SET_BASE = "setBase"
    const val SET_COUNT_DOWN = "setCountDown"
    const val SET_STARTED = "setStarted"
    const val SET_TEXT = "setText"

    /** The first chronometer base in [words], with the count-down and started flags if present. */
    fun scan(words: IntArray): Chrono? {
        val base = firstValueAfter(words, SET_BASE)?.let { idx -> readLong(words, idx) } ?: return null
        val countDown = firstValueAfter(words, SET_COUNT_DOWN)?.let { words.getOrNull(it)?.let { w -> w != 0 } }
        val started = firstValueAfter(words, SET_STARTED)?.let { words.getOrNull(it)?.let { w -> w != 0 } }
        return Chrono(base, countDown, started)
    }

    /**
     * The end time (epoch ms) a chronometer counts down to, or null when it isn't a timer: a
     * base more than a day away, or a base already passed on a chronometer not known to count
     * down (that is a stopwatch counting up). A base in the future is a countdown whatever the
     * flag says (counting up from the future makes no sense).
     */
    fun endsAt(chrono: Chrono, nowWall: Long, nowElapsed: Long): Long? {
        val delta = chrono.base - nowElapsed
        if (delta > DAY_MS || delta < -DAY_MS) return null
        if (delta <= 0 && chrono.countDown != true) return null
        return nowWall + delta
    }

    /**
     * The texts set on the views' TextViews (`setText` reflection actions: type CHAR_SEQUENCE, then
     * TextUtils' parcel form, a kind word (1 plain, 0 spanned) and a String8, or a String16 before
     * Android 12), in parcel order. Samsung Clock's chip shows a paused timer's time left this way
     * ("12:49") once its chronometer stops. Never logged: callers only count them.
     */
    fun texts(words: IntArray): List<String> = valuesAfter(words, SET_TEXT).mapNotNull { idx ->
        val kind = words.getOrNull(idx) ?: return@mapNotNull null
        (if (kind == 0 || kind == 1) readString(words, idx + 1) else null) ?: readString(words, idx)
    }.toList()

    /** A String8 or String16 whose length word is at [at], or null when the words there aren't one. */
    private fun readString(words: IntArray, at: Int): String? {
        val len = words.getOrNull(at) ?: return null
        if (len <= 0 || len > MAX_TEXT) return null
        // String8: len bytes with no NUL in them, then a NUL.
        val dataWords8 = (len + 1 + 3) / 4
        if (at + dataWords8 < words.size) {
            val bytes = ByteArray(len) { b -> byteAt(words, at + 1, b).toByte() }
            if (byteAt(words, at + 1, len) == 0 && bytes.none { it == 0.toByte() }) {
                val text = String(bytes, Charsets.UTF_8)
                if (!text.contains('\uFFFD')) return text
            }
        }
        // String16: len UTF-16 units, then a NUL unit.
        val dataWords16 = ((len + 1) * 2 + 3) / 4
        if (at + dataWords16 < words.size) {
            val chars = CharArray(len) { c -> (byteAt(words, at + 1, c * 2) or (byteAt(words, at + 1, c * 2 + 1) shl 8)).toChar() }
            val end = byteAt(words, at + 1, len * 2) or byteAt(words, at + 1, len * 2 + 1)
            if (end == 0 && chars.none { it == '\u0000' }) return String(chars)
        }
        return null
    }

    /** Index of the value word after the type word that follows [name], or null. */
    private fun firstValueAfter(words: IntArray, name: String): Int? = valuesAfter(words, name).firstOrNull()

    /** The same for every [name] in the parcel, in order. */
    private fun valuesAfter(words: IntArray, name: String): Sequence<Int> = sequence {
        val utf8 = name.toByteArray(Charsets.UTF_8)
        for (i in words.indices) {
            val len = words[i]
            if (len != utf8.size && len != name.length) continue
            val past = matchString8(words, i, utf8) ?: matchString16(words, i, name) ?: continue
            yield(past + 1)
        }
    }

    /** Word index just past a String8 [bytes] whose length word is at [at] (the type word), or null. */
    private fun matchString8(words: IntArray, at: Int, bytes: ByteArray): Int? {
        if (words[at] != bytes.size) return null
        val dataWords = (bytes.size + 1 + 3) / 4
        if (at + dataWords >= words.size) return null
        for (b in 0..bytes.size) {
            val expected = if (b < bytes.size) bytes[b].toInt() and 0xff else 0
            if (byteAt(words, at + 1, b) != expected) return null
        }
        return at + 1 + dataWords
    }

    /** Word index just past a String16 [s] whose length word is at [at], or null. */
    private fun matchString16(words: IntArray, at: Int, s: String): Int? {
        if (words[at] != s.length) return null
        val dataWords = ((s.length + 1) * 2 + 3) / 4
        if (at + dataWords >= words.size) return null
        for (c in 0..s.length) {
            val expected = if (c < s.length) s[c].code else 0
            val lo = byteAt(words, at + 1, c * 2)
            val hi = byteAt(words, at + 1, c * 2 + 1)
            if ((lo or (hi shl 8)) != expected) return null
        }
        return at + 1 + dataWords
    }

    private fun byteAt(words: IntArray, startWord: Int, byteIndex: Int): Int {
        val w = words[startWord + byteIndex / 4]
        return (w ushr ((byteIndex % 4) * 8)) and 0xff
    }

    private fun readLong(words: IntArray, idx: Int): Long? {
        if (idx + 1 >= words.size) return null
        return (words[idx].toLong() and 0xffffffffL) or (words[idx + 1].toLong() shl 32)
    }

    private const val DAY_MS = 24 * 60 * 60 * 1000L
    private const val MAX_TEXT = 200
}
