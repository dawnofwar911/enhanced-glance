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
package dev.dawnofwar911.enhancedglance.energy

import dev.dawnofwar911.enhancedglance.energy.EnergyRates.Rate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class EnergyRatesTest {
    private val h = 60 * 60_000L
    private val half = 30 * 60_000L
    private val t0 = EnergyRates.parseInstant("2026-12-30T00:00Z")!!

    /** Half-hourly rates from [t0] with the given prices. */
    private fun halfHourly(vararg pence: Double) = pence.mapIndexed { i, p -> Rate(t0 + i * half, t0 + (i + 1) * half, p) }

    @Test fun cheapestWindowFindsLowestAverage() {
        val rates = halfHourly(20.0, 18.0, 5.0, 4.0, 6.0, 30.0, 3.0, 25.0)
        val w = EnergyRates.cheapestWindow(rates, 1.5f, t0)!!
        // 5+4+6 = 15 over 3 slots is the lowest 90-minute run
        assertEquals(t0 + 2 * half, w.from)
        assertEquals(t0 + 5 * half, w.to)
        assertEquals(5.0, w.pence, 1e-9)
    }

    @Test fun cheapestWindowStartsFromCurrentSlotOnly() {
        val rates = halfHourly(1.0, 1.0, 9.0, 9.0, 8.0, 8.0)
        val w = EnergyRates.cheapestWindow(rates, 1f, t0 + h + 5 * 60_000L)!!
        assertEquals(t0 + 2 * half + 2 * half, w.from) // the two 8p slots
    }

    @Test fun cheapestWindowNeedsEnoughRates() {
        assertNull(EnergyRates.cheapestWindow(halfHourly(5.0, 6.0), 2f, t0))
    }

    @Test fun cheapestWindowStopsAtGap() {
        val rates = halfHourly(9.0, 9.0) + Rate(t0 + 3 * half, t0 + 4 * half, 1.0) + Rate(t0 + 4 * half, t0 + 5 * half, 1.0)
        val w = EnergyRates.cheapestWindow(rates, 1f, t0)!!
        assertEquals(t0, w.from)
    }

    @Test fun offPeakFindsGoWindow() {
        // 21:00..07:00 in half hours: day 25p, off-peak 00:30-05:30 at 8.5p
        val start = t0 - 3 * h
        val rates = (0 until 20).map { i ->
            val from = start + i * half
            val off = from >= t0 + half && from < t0 + 5 * h + half
            Rate(from, from + half, if (off) 8.5 else 25.0)
        }
        val before = EnergyRates.offPeak(rates, t0 - h)!!
        assertEquals(t0 + half, before.from)
        assertEquals(t0 + 5 * h + half, before.to)
        assertEquals(8.5, before.pence, 1e-9)
        // more than 2 h before it opens: not yet
        assertNull(EnergyRates.offPeak(rates, t0 - 3 * h))
    }

    @Test fun offPeakNoneOnFlatTariff() {
        assertNull(EnergyRates.offPeak(halfHourly(24.5, 24.5, 24.5), t0))
    }

    @Test fun dailyTodayAndTomorrow() {
        val day = 24 * h
        val rates = listOf(Rate(t0, t0 + day, 23.4), Rate(t0 + day, t0 + 2 * day, 21.9))
        assertEquals(EnergyRates.Daily(23.4, 21.9), EnergyRates.daily(rates, t0 + 3 * h))
        assertEquals(EnergyRates.Daily(23.4, null), EnergyRates.daily(rates.take(1), t0 + 3 * h))
    }

    @Test fun cheapNowAndPeak() {
        val rates = halfHourly(7.0, 7.0, 15.0, 35.0, 40.0, 12.0)
        val cheap = EnergyRates.cheapNow(rates, 10f, t0 + 60_000L)!!
        assertEquals(t0 + 2 * half, cheap.to)
        val peak = EnergyRates.peak(rates, 30f, t0)!!
        assertEquals(t0 + 3 * half, peak.from)
        assertEquals(t0 + 5 * half, peak.to)
        assertEquals(40.0, peak.pence, 1e-9)
        assertNotNull(EnergyRates.currentRate(rates, t0))
    }

    @Test fun parsesApiTimestamps() {
        assertEquals(t0 + 10 * h + half, EnergyRates.parseInstant("2026-12-30T10:30Z"))
        assertEquals(t0 + 10 * h, EnergyRates.parseInstant("2026-12-30T11:00:00+01:00"))
    }
}
