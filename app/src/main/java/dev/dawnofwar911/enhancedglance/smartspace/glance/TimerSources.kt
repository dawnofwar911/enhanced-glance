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
 * Which notifications the phone timers card reads (1.0.1: wider than the three built-in clock
 * apps). Pure Kotlin, unit tested on the JVM (TimerSourcesTest).
 *
 * - A counting-down chronometer (`EXTRA_SHOW_CHRONOMETER` + `EXTRA_CHRONOMETER_COUNT_DOWN`) is read
 *   from any app, as before.
 * - A chronometer the app draws in its own views (Google Clock, Samsung Clock's Now Bar chip) is
 *   looked for in a clock app (a known one, or any package whose name says clock / timer / alarm,
 *   such as Fossify Clock or OnePlus Clock) and in any app's ongoing notification whose category
 *   is alarm or stopwatch, or a progress / status one that mentions a timer. Only a chronometer
 *   that counts down is a timer, so a stopwatch counting up is never shown as one.
 * - A remaining time in the text ("4:32") only from a clock app's ongoing notification that
 *   mentions a timer and not an alarm, so an alarm's "7:00" never reads as a timer.
 */
object TimerSources {
    const val SAMSUNG_CLOCK = "com.sec.android.app.clockpackage"
    const val GOOGLE_CLOCK = "com.google.android.deskclock"
    const val AOSP_CLOCK = "com.android.deskclock"

    /** The clock apps whose notifications are parsed in detail (Samsung's chip and text formats). */
    val KNOWN_CLOCKS = setOf(SAMSUNG_CLOCK, GOOGLE_CLOCK, AOSP_CLOCK)

    // Notification.CATEGORY_* values (stable strings; CATEGORY_STOPWATCH is API 36).
    const val CATEGORY_ALARM = "alarm"
    const val CATEGORY_STOPWATCH = "stopwatch"
    const val CATEGORY_PROGRESS = "progress"
    const val CATEGORY_STATUS = "status"

    private val CLOCK_WORDS = listOf("clock", "timer", "alarm")

    /** A known clock app, or a package named like one (`org.fossify.clock`, `com.oneplus.deskclock`). */
    fun isClockApp(packageName: String): Boolean {
        if (packageName in KNOWN_CLOCKS) return true
        val segments = packageName.lowercase().split('.')
        return segments.drop(1).any { seg -> CLOCK_WORDS.any { seg.contains(it) } }
    }

    /** Whether to look for a chronometer drawn in the notification's own views. */
    fun mayDrawTimer(packageName: String, category: String?, ongoing: Boolean, mentionsTimer: Boolean): Boolean = when {
        isClockApp(packageName) -> true
        category == CATEGORY_ALARM || category == CATEGORY_STOPWATCH -> true
        ongoing && mentionsTimer && (category == CATEGORY_PROGRESS || category == CATEGORY_STATUS || category == null) -> true
        else -> false
    }

    /** Whether a "4:32" in the text may be read as the time left. */
    fun mayWriteTimer(packageName: String, category: String?, ongoing: Boolean, mentionsTimer: Boolean): Boolean =
        isClockApp(packageName) && category != CATEGORY_STOPWATCH && ongoing && mentionsTimer

    /** Whether a change to this notification may change the timers card (the listener redraws for it). */
    fun mayAffectTimers(packageName: String, category: String?): Boolean =
        isClockApp(packageName) || category == CATEGORY_ALARM || category == CATEGORY_STOPWATCH || category == CATEGORY_PROGRESS

    /**
     * Extras Samsung's One UI live notifications (Now Bar, status bar chip) keep their own text and
     * views under. The keys are `android.ongoingActivityNoti.*` (and `android.ongoingActivity*`):
     * up to build 213 this was matched without the `android.` and so never found anything.
     */
    const val SAMSUNG_EXTRAS_PREFIX = "android.ongoingActivityNoti."

    /** Whether [key] is one of One UI's live-notification extras (with or without the `android.`). */
    fun isSamsungLiveKey(key: String): Boolean =
        key.startsWith("android.ongoingActivity") || key.startsWith("ongoingActivity")

    private val TIME_PATTERN = Regex("""\b(?:\d{1,2}:)?\d{1,2}:\d{2}\b""")

    /** Whether a text holds a "4:32" / "1:04:32" shaped time (the debug report says yes/no, never the text). */
    fun hasTime(text: String): Boolean = TIME_PATTERN.containsMatchIn(text)

    /** Milliseconds in the first "4:32" / "1:04:32" of [text], or null when there is none (or it is 0:00). */
    fun remainingFromText(text: String): Long? {
        val match = TIME_PATTERN.find(text) ?: return null
        val seconds = match.value.split(":").map { it.toLong() }.fold(0L) { acc, part -> acc * 60 + part }
        return if (seconds > 0) seconds * 1000 else null
    }

    private val DURATION_PART = Regex(
        """(?<![\d:])(\d{1,3})\s*(hours?|hrs?|h|minutes?|mins?|m|seconds?|secs?|s)\b""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Milliseconds in a worded duration ("5 min", "1 h 30 m", "90 seconds", "10-minute"), or null.
     * Not "4:32" ([remainingFromText]) and not "7:58 am" (an "am" isn't minutes).
     */
    fun durationFromText(text: String): Long? {
        var total = 0L
        var found = false
        for (m in DURATION_PART.findAll(text.replace('-', ' '))) {
            val n = m.groupValues[1].toLong()
            val unit = m.groupValues[2].lowercase()
            total += n * when {
                unit.startsWith("h") -> 3_600_000L
                unit.startsWith("m") -> 60_000L
                else -> 1_000L
            }
            found = true
        }
        return total.takeIf { found && it in 1_000L..DAY_MS }
    }

    /**
     * A clock app's timer notification whose `when` is in the next day is the time it ends (One UI
     * sets it so its status bar chip can count down). Null for a `when` in the past (when posted)
     * or more than a day away. Only asked for a clock app's ongoing timer ([mayWriteTimer]).
     */
    fun endFromWhen(whenMs: Long, now: Long): Long? =
        whenMs.takeIf { it > now + 1_000 && it < now + DAY_MS }

    private const val DAY_MS = 24 * 60 * 60 * 1000L

    /** "Timer" mentioned, and not "alarm" (an alarm's "7:00" isn't a time left). */
    fun mentionsTimer(text: String): Boolean {
        val t = text.lowercase()
        return t.contains("timer") && !t.contains("alarm")
    }
}
