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

import java.time.Instant
import java.time.ZoneId

/**
 * Enhanced Glance: the morning commute. On the chosen weekdays, when to leave the current place
 * to reach the saved work address by the chosen time, timed the same free way as leave-by
 * (GlancePlaceLookup + OSRM, see GlanceLeaveBy). Pure Kotlin, unit tested in GlanceCommuteTest.
 */
object GlanceCommute {
    /** Weekdays by ISO number (Monday 1 … Sunday 7), the default commute days. */
    val WEEKDAYS: Set<String> = setOf("1", "2", "3", "4", "5")
    const val DEFAULT_ARRIVE_MINUTES = 9 * 60

    /** Today's arrival time, when today is a commute day and it hasn't passed yet; else null. */
    fun arrivalToday(now: Long, zone: ZoneId, days: Set<String>, arriveMinutes: Int): Long? {
        val local = Instant.ofEpochMilli(now).atZone(zone)
        if (local.dayOfWeek.value.toString() !in days) return null
        val arrival = local.toLocalDate().atStartOfDay(zone).plusMinutes(arriveMinutes.toLong().coerceIn(0, 24 * 60 - 1))
            .toInstant().toEpochMilli()
        return arrival.takeIf { it > now }
    }

    /** "08:45" from minutes after midnight. */
    fun clock(minutes: Int): String = "%02d:%02d".format(minutes / 60 % 24, minutes % 60)

    /** Whether leaving at [leaveAt] means setting off before [sunrise] (a dark commute). */
    fun beforeSunrise(leaveAt: Long, sunrise: Long?): Boolean = sunrise != null && leaveAt < sunrise
}
