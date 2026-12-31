/*
 * Copyright (c) 2026 dawnofwar911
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

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Enhanced Glance: the weather and location lines of the debug report ("== Weather and location
 * =="), kept in a small ring that survives the process (logcat on a phone often holds only the
 * last few seconds). Lines name what happened (where the place came from, fix age, distance
 * moved, fetched / cached / failed, what the card shows) and never a coordinate, a place name or
 * a URL. A line with the same [add] key as the one before (redraws repeat themselves, only the
 * ages in them change) replaces it and bumps a count instead.
 */
object GlanceWeatherLog {
    const val TAG = "GlanceWeather"
    const val MAX_LINES = 60

    private val lock = Any()
    private val lines = ArrayDeque<String>()
    private var lastKey: String? = null
    private var repeats = 0

    /** Logcat (Android: Log.i with [TAG]); a no-op in tests. */
    @Volatile var sink: (String) -> Unit = {}

    /** Stores the ring (Android: a private file, written off the caller's thread); a no-op in tests. */
    @Volatile var persist: (List<String>) -> Unit = {}

    @Volatile var clock: () -> Long = { System.currentTimeMillis() }

    fun lines(): List<String> = synchronized(lock) { lines.toList() }

    fun restore(stored: List<String>) = synchronized(lock) {
        val own = lines.toList()
        lines.clear()
        (stored.filter { it.isNotBlank() } + own).takeLast(MAX_LINES).forEach { lines.addLast(it) }
    }

    fun clear() = synchronized(lock) {
        lines.clear()
        lastKey = null
        repeats = 0
    }

    fun add(text: String, key: String = text) {
        val stamp = stamp(clock())
        var repeat = false
        val snapshot = synchronized(lock) {
            if (key == lastKey && lines.isNotEmpty()) {
                repeat = true
                repeats++
                lines.removeLast()
                lines.addLast("$stamp $text (x${repeats + 1})")
            } else {
                lastKey = key
                repeats = 0
                lines.addLast("$stamp $text")
                while (lines.size > MAX_LINES) lines.removeFirst()
            }
            lines.toList()
        }
        if (!repeat) runCatching { sink(text) }
        runCatching { persist(snapshot) }
    }

    private fun stamp(ms: Long): String = SimpleDateFormat("MM-dd HH:mm:ss", Locale.ROOT).format(Date(ms))
}
