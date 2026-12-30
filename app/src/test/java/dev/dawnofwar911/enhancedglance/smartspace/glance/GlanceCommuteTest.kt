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

import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GlanceCommuteTest {
    private val zone = ZoneId.of("Europe/London")
    private fun at(s: String) = ZonedDateTime.of(java.time.LocalDateTime.parse(s), zone).toInstant().toEpochMilli()

    @Test fun arrivalOnCommuteDaysOnly() {
        // 2026-12-30 is a Wednesday
        assertEquals(at("2026-12-30T09:00"), GlanceCommute.arrivalToday(at("2026-12-30T07:30"), zone, GlanceCommute.WEEKDAYS, 540))
        // already past
        assertNull(GlanceCommute.arrivalToday(at("2026-12-30T09:30"), zone, GlanceCommute.WEEKDAYS, 540))
        // Saturday 2027-01-02
        assertNull(GlanceCommute.arrivalToday(at("2027-01-02T07:30"), zone, GlanceCommute.WEEKDAYS, 540))
        assertEquals(at("2027-01-02T10:15"), GlanceCommute.arrivalToday(at("2027-01-02T07:30"), zone, setOf("6"), 615))
    }

    @Test fun clockAndSunrise() {
        assertEquals("08:45", GlanceCommute.clock(525))
        assertTrue(GlanceCommute.beforeSunrise(at("2026-12-30T07:30"), at("2026-12-30T08:05")))
        assertFalse(GlanceCommute.beforeSunrise(at("2026-12-30T08:30"), at("2026-12-30T08:05")))
        assertFalse(GlanceCommute.beforeSunrise(at("2026-12-30T07:30"), null))
    }
}
