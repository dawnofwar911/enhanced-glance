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

package dev.dawnofwar911.enhancedglance.travel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TravelModeTest {
    // 30 Dec 2026 12:00 UTC: London UTC+0, Madrid UTC+1, New York UTC-5
    private val now = 1_798_632_000_000L

    @Test fun abroadByNetworkCountryElseTimeZone() {
        assertTrue(TravelMode.isAbroad("GB", "es", "Europe/London", "Europe/Madrid", now))
        assertFalse(TravelMode.isAbroad("GB", "gb", "Europe/London", "Europe/London", now))
        // No network country: the offset decides (Dublin has London's offset, so not "abroad")
        assertTrue(TravelMode.isAbroad("GB", "", "Europe/London", "America/New_York", now))
        assertFalse(TravelMode.isAbroad("GB", null, "Europe/London", "Europe/Dublin", now))
        // No home yet: never abroad
        assertFalse(TravelMode.isAbroad("", "es", "Europe/London", "Europe/Madrid", now))
    }

    @Test fun localTimeVsHome() {
        assertTrue(TravelMode.timeDiffers("Europe/London", "Europe/Madrid", now))
        assertFalse(TravelMode.timeDiffers("Europe/London", "Europe/Lisbon", now))
        assertEquals(-1.0, TravelMode.homeOffsetHours("Europe/London", "Europe/Madrid", now), 0.001)
        assertEquals(5.0, TravelMode.homeOffsetHours("Europe/London", "America/New_York", now), 0.001)
        assertEquals("−1 h", TravelMode.offsetLabel(-1.0))
        assertEquals("+5 h 30 min", TravelMode.offsetLabel(5.5))
    }

    @Test fun currenciesAndRates() {
        assertEquals("GBP", TravelMode.currencyOf("GB"))
        assertEquals("EUR", TravelMode.currencyOf("es"))
        assertEquals("JPY", TravelMode.currencyOf("JP"))
        assertNull(TravelMode.currencyOf("??"))
        assertTrue(TravelMode.rateAvailable("GBP", "EUR"))
        assertFalse(TravelMode.rateAvailable("EUR", "EUR")) // Spain from France: no rate
        assertFalse(TravelMode.rateAvailable("GBP", "VND")) // not an ECB reference currency
        assertEquals("https://api.frankfurter.app/latest?from=GBP&to=EUR", TravelMode.rateUrl("GBP", "EUR"))
        assertEquals(1.1984, TravelMode.parseRate("""{"amount":1.0,"base":"GBP","date":"2026-12-30","rates":{"EUR":1.1984}}""", "EUR")!!, 1e-9)
        assertNull(TravelMode.parseRate("""{"rates":{}}""", "EUR"))
        assertNull(TravelMode.parseRate("nope", "EUR"))
        assertEquals("1.20", TravelMode.formatRate(1.1984))
        assertEquals("185", TravelMode.formatRate(185.2))
        assertEquals("24.6", TravelMode.formatRate(24.61))
        assertEquals("0.0061", TravelMode.formatRate(0.00612))
    }
}
