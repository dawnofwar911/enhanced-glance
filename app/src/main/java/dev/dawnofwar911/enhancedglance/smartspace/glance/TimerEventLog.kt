/*
 * Copyright (C) 2027 dawnofwar911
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
 * Enhanced Glance: the last [MAX] clock-app / timer-like notification events (posted, updated,
 * removed), for the debug report's Phone timers section, so one test of a ringing timer shows
 * exactly what the clock app posted and how Enhanced Glance read it. In memory only; every field
 * is a package name, id, flag, time from now, a button's own word or a generic description of a
 * text ("times-up", "timer words", "time", "text"), never a title, label or message text.
 * Pure Kotlin, unit tested (TimerEventLogTest).
 */
object TimerEventLog {
    const val MAX = 20

    enum class Kind { POSTED, UPDATED, REMOVED }

    data class Event(
        val at: Long,
        val kind: Kind,
        val packageName: String,
        val id: Int,
        /** The notification key, to attach the timers card's verdict ([verdict]); not printed. */
        val key: String,
        val postTime: Long,
        val channelId: String?,
        val category: String?,
        val flags: Int,
        val fullScreen: Boolean,
        val deleteIntent: Boolean,
        val contentIntent: Boolean,
        val whenMs: Long,
        val showChronometer: Boolean,
        val countDown: Boolean,
        /** "0:'Dismiss' sem=0 role=stop", one per Notification.action. */
        val actions: List<String>,
        /** Roles of buttons drawn in its views ("stop", "restart"), or null when not read. */
        val viewButtons: List<String>?,
        /** "title:times-up", "text:time", one per standard text present. */
        val texts: List<String>,
        /** [TimerRinging.classify] at the time of the event. */
        val ringing: TimerRinging.Verdict?,
        /** What the timers card made of it (running / paused / ringing / not a timer, and why). */
        var eg: String? = null,
    )

    private val events = ArrayDeque<Event>()
    private val live = HashSet<String>()

    /** Whether a post of [key] is an update of a notification already showing. */
    fun kindOfPost(key: String): Kind = synchronized(this) { if (key in live) Kind.UPDATED else Kind.POSTED }

    fun record(event: Event) {
        synchronized(this) {
            if (event.kind == Kind.REMOVED) live.remove(event.key) else live.add(event.key)
            events.addLast(event)
            while (events.size > MAX) events.removeFirst()
        }
    }

    /** The timers card read [key] (posted at [postTime]) as [text]: attached to that event. */
    fun verdict(key: String, postTime: Long, text: String) {
        synchronized(this) {
            val event = events.lastOrNull { it.key == key && it.postTime == postTime && it.kind != Kind.REMOVED }
            if (event != null) event.eg = text
        }
    }

    fun clear() {
        synchronized(this) {
            events.clear()
            live.clear()
        }
    }

    fun snapshot(): List<Event> = synchronized(this) { events.map { it.copy() } }

    /** The debug report's lines, oldest first, times relative to [now]. */
    fun lines(now: Long): List<String> {
        val list = snapshot()
        if (list.isEmpty()) return listOf("recent timer notification events: none since Enhanced Glance started")
        return buildList {
            add("recent timer notification events (last ${list.size} of up to $MAX, oldest first):")
            list.forEach { e ->
                val flagsText = buildList {
                    if (e.flags and FLAG_ONGOING_EVENT != 0) add("ongoing")
                    if (e.flags and FLAG_INSISTENT != 0) add("insistent")
                    if (e.flags and FLAG_NO_CLEAR != 0) add("noClear")
                    if (e.flags and FLAG_FOREGROUND_SERVICE != 0) add("fgs")
                }.joinToString("+").ifEmpty { "-" }
                add(
                    "~ ${rel(e.at - now)} ${e.kind.name.lowercase()} ${e.packageName} id=${e.id} " +
                        "ch=${e.channelId ?: "none"} cat=${e.category ?: "none"} flags=0x${Integer.toHexString(e.flags)}($flagsText) " +
                        "fullScreen=${e.fullScreen} delete=${e.deleteIntent} content=${e.contentIntent}",
                )
                if (e.kind == Kind.REMOVED) return@forEach
                add(
                    "    when=${rel(e.whenMs - now)} posted=${rel(e.postTime - now)} chrono=${e.showChronometer}" +
                        "${if (e.countDown) "(down)" else ""} texts=${e.texts.joinToString(",").ifEmpty { "none" }}",
                )
                add(
                    "    actions: ${e.actions.joinToString(", ").ifEmpty { "none" }}" +
                        " | view buttons: ${e.viewButtons?.joinToString(",")?.ifEmpty { "none" } ?: "not read"}",
                )
                add(
                    "    ringing? ${e.ringing?.let { "${if (it.ringing) "yes" else "no"} (${it.reason})" } ?: "n/a"}" +
                        " | EG: ${e.eg ?: "not read yet"}",
                )
            }
        }
    }

    private fun rel(deltaMs: Long): String = (if (deltaMs >= 0) "+" else "") + "${deltaMs / 1000}s"

    // Notification.FLAG_* (stable framework values).
    const val FLAG_ONGOING_EVENT = 0x2
    const val FLAG_INSISTENT = 0x4
    const val FLAG_NO_CLEAR = 0x20
    const val FLAG_FOREGROUND_SERVICE = 0x40
}
