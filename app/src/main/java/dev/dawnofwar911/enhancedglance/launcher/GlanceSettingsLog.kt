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

package dev.dawnofwar911.enhancedglance.launcher

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The `GlanceSettings` lines of the debug report (glance-settings v1): one line per provider call
 * (method, caller uid and package, duration, result, revision), per refused caller (with the
 * reason), per change broadcast, and per change of the hosted state and Origami's plate. Kept in a
 * small ring (the last [MAX_LINES]) that survives the process (the Android side persists it off the
 * binder thread), so a report shared later still has them; each line also goes to logcat under the
 * `GlanceSettings` tag. No personal data: package names, uids, setting values and revisions only.
 * Pure Kotlin: [sink] and [persist] are set by the app (logcat, a private file).
 */
object GlanceSettingsLog {
    const val TAG = "GlanceSettings"
    const val MAX_LINES = 80

    private val lock = Any()
    private val lines = ArrayDeque<String>()

    /** Logcat (Android: Log.i with [TAG]); a no-op in tests. */
    @Volatile var sink: (String) -> Unit = {}

    /** Stores the ring (Android: posts a write of a private file to a worker); a no-op in tests. */
    @Volatile var persist: (List<String>) -> Unit = {}

    /** The wall clock, for the line stamps. */
    @Volatile var clock: () -> Long = { System.currentTimeMillis() }

    /** The lines, oldest first. */
    fun lines(): List<String> = synchronized(lock) { lines.toList() }

    /** Puts back lines stored by an earlier process (before this process's own). */
    fun restore(stored: List<String>) = synchronized(lock) {
        val own = lines.toList()
        lines.clear()
        (stored + own).takeLast(MAX_LINES).forEach { lines.addLast(it) }
    }

    fun clear() = synchronized(lock) { lines.clear() }

    /** A provider call that was answered (or failed after the caller check). */
    fun call(method: String?, uid: Int, caller: String?, durationMs: Long, result: String, revision: Long?) =
        add("call $method uid=$uid pkg=${caller ?: "?"} ${durationMs}ms result=$result rev=${revision ?: "-"}")

    /** A caller that got null without an answer, and why. */
    fun refused(method: String?, uid: Int, packages: Array<String>?, reason: String, durationMs: Long) =
        add("refused $method uid=$uid pkgs=${packages?.joinToString(",")?.ifEmpty { "none" } ?: "none"} reason=$reason ${durationMs}ms")

    /** setSetting's work deferred off the binder thread (the store write, the widget / feed refresh). */
    fun deferred(what: String) = add("deferred $what")

    /** The change broadcast to Origami. */
    fun broadcast(revision: Long, sent: Boolean) = add("broadcast GLANCE_SETTINGS_CHANGED rev=$revision ${if (sent) "sent" else "failed"}")

    /** The hosted state and Origami's plate, whenever either changes. */
    fun hosted(hosted: Boolean, plate: Boolean?, plateFrosted: Boolean?, backing: GlanceHostRule.Backing, detail: String = "") =
        add("hosted=$hosted plate=${plate ?: "?"} frosted=${plateFrosted ?: "?"} backing=${backing.name.lowercase(Locale.ROOT)}" +
            if (detail.isEmpty()) "" else " $detail")

    /** Anything else worth a line (a slow read, a failed write). */
    fun note(text: String) = add(text)

    /** The result word for a provider reply: `ok`, `ok=false error=…`, or `null`. */
    fun resultOf(reply: Map<String, Any?>?, okKey: String, errorKey: String): String = when {
        reply == null -> "null"
        reply[okKey] == false -> "ok=false error=${reply[errorKey] ?: "?"}"
        else -> "ok"
    }

    private fun add(text: String) {
        val line = "${stamp(clock())} $text"
        val snapshot = synchronized(lock) {
            lines.addLast(line)
            while (lines.size > MAX_LINES) lines.removeFirst()
            lines.toList()
        }
        runCatching { sink(text) }
        runCatching { persist(snapshot) }
    }

    private fun stamp(ms: Long): String = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.ROOT).format(Date(ms))
}
