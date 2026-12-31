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

import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceWeatherPlan.Point
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceWeatherPlan.Reading
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceWeatherPlan.Shown
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceWeatherPlan.Where
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Weather on the move (31 Dec 2026: driving on mobile data, the date card showed the date only).
 * Synthetic points only: 0.01° of latitude is about 1.1 km.
 */
class GlanceWeatherPlanTest {
    private val min = 60_000L
    private val now = 1_798_700_000_000L
    private val home = Point(10.00, 20.00)
    private val near = Point(10.02, 20.00) // ~2.2 km
    private val far = Point(10.10, 20.00) // ~11 km
    private val body = """{"current":{"temperature_2m":12.0,"weather_code":3,"is_day":1}}"""

    private fun reading(p: Point, ageMin: Long, f: Boolean = false) = Reading(p, now - ageMin * min, f, body)

    @Test fun distance() {
        assertEquals(11.1, GlanceWeatherPlan.distanceKm(home, far), 0.2)
        assertEquals(2.2, GlanceWeatherPlan.distanceKm(home, near), 0.1)
        assertEquals(0.0, GlanceWeatherPlan.distanceKm(home, home), 1e-9)
    }

    @Test fun smallMovesKeepTheReadingsPlace() {
        val q = GlanceWeatherPlan.query(near, home)!!
        assertEquals(home, q.point)
        assertEquals(Where.NEAR, q.where)
    }

    @Test fun movingFurtherThanAFewKmLooksTheNewPlaceUp() {
        val q = GlanceWeatherPlan.query(far, home)!!
        assertEquals(far, q.point)
        assertEquals(Where.HERE, q.where)
        assertTrue(q.movedKm!! > GlanceWeatherPlan.MOVE_KM)
    }

    @Test fun noFixUsesTheKeptPlaceAndNoneAtAllIsNull() {
        assertEquals(Query(home, Where.NO_FIX), GlanceWeatherPlan.query(null, home)?.let { Query(it.point, it.where) })
        assertEquals(Where.HERE, GlanceWeatherPlan.query(home, null)?.where)
        assertNull(GlanceWeatherPlan.query(null, null))
    }

    private data class Query(val p: Point, val w: Where)

    /** The bug: a redraw at a new place has no cached response; the last good reading stays. */
    @Test fun noReadingForTheNewPlaceKeepsTheLastGoodOne() {
        val kept = reading(home, 20)
        val c = GlanceWeatherPlan.choose(fetched = null, kept = kept, now = now, fahrenheit = false)
        assertEquals(Shown.LAST_GOOD, c.shown)
        assertSame(kept, c.reading)
    }

    @Test fun aFreshReadingForThisPlaceWins() {
        val fetched = reading(far, 0)
        val c = GlanceWeatherPlan.choose(fetched, reading(home, 20), now, false)
        assertEquals(Shown.FRESH, c.shown)
        assertSame(fetched, c.reading)
    }

    @Test fun anOldCachedCopyLosesToAMuchNewerKeptReading() {
        val c = GlanceWeatherPlan.choose(reading(far, 150), reading(home, 10), now, false)
        assertEquals(Shown.LAST_GOOD, c.shown)
        assertEquals(home, c.reading?.point)
    }

    @Test fun tooOldOrOtherUnitShowsNothing() {
        assertEquals(Shown.NONE, GlanceWeatherPlan.choose(null, reading(home, 4 * 60), now, false).shown)
        assertEquals(Shown.NONE, GlanceWeatherPlan.choose(null, reading(home, 5, f = true), now, false).shown)
        assertEquals(Shown.NONE, GlanceWeatherPlan.choose(null, null, now, false).shown)
    }

    @Test fun keepsTheNewestReading() {
        assertTrue(GlanceWeatherPlan.shouldKeep(reading(far, 0), reading(home, 20)))
        assertTrue(GlanceWeatherPlan.shouldKeep(reading(home, 0), null))
        assertFalse(GlanceWeatherPlan.shouldKeep(reading(far, 150), reading(home, 10)))
        assertFalse(GlanceWeatherPlan.shouldKeep(null, reading(home, 10)))
    }

    @Test fun asksForAFetchSoonAfterMovingAndBacksOffAfterAFailure() {
        val moved = GlanceWeatherPlan.query(far, home)!!
        assertEquals(now, GlanceWeatherPlan.nextFetch(now, moved, reading(home, 5), retryAt = 0L))
        assertEquals(now, GlanceWeatherPlan.nextFetch(now, moved, null, retryAt = 0L))
        assertEquals(now + 4 * min, GlanceWeatherPlan.nextFetch(now, moved, reading(home, 5), retryAt = now + 4 * min))
        val stay = GlanceWeatherPlan.query(near, home)!!
        assertEquals(now + 25 * min, GlanceWeatherPlan.nextFetch(now, stay, reading(home, 5), retryAt = 0L))
    }

    @Test fun readingRoundTrips() {
        val r = reading(home, 3)
        assertEquals(r, GlanceWeatherPlan.decode(GlanceWeatherPlan.encode(r)))
        assertNull(GlanceWeatherPlan.decode("not json"))
        assertNull(GlanceWeatherPlan.decode(null))
        assertNotNull(GlanceWeather.parse(r.body, false))
    }

    @Test fun logTextHasNoCoordinates() {
        val line = GlanceWeatherPlan.placeLine("system", 3 * min, GlanceWeatherPlan.query(far, home)!!)
        assertEquals("place here (location system, fix age 3 min, moved 11 km)", line)
        assertFalse(line.contains("10.1") || line.contains("20.0"))
        assertEquals("<1 km", GlanceWeatherPlan.km(0.4))
        assertEquals("1 h 5 min", GlanceWeatherPlan.age(65 * min))
        assertEquals("?", GlanceWeatherPlan.age(null))
    }
}
