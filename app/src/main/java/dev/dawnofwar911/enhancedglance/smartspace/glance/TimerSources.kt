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

    /** "Timer" mentioned, and not "alarm" (an alarm's "7:00" isn't a time left). */
    fun mentionsTimer(text: String): Boolean {
        val t = text.lowercase()
        return t.contains("timer") && !t.contains("alarm")
    }
}
