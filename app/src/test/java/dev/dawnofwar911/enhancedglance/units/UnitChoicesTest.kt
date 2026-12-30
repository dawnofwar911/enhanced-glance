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

package dev.dawnofwar911.enhancedglance.units

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UnitChoicesTest {
    private val uk = Locale.UK
    private val us = Locale.US
    private val de = Locale.GERMANY

    @Test fun temperatureFollowsPhoneThenRegion() {
        assertFalse(UnitChoices.fahrenheit("system", "", uk))
        assertTrue(UnitChoices.fahrenheit("system", "", us))
        assertTrue(UnitChoices.fahrenheit("system", "fahrenhe", uk)) // phone set to °F wins
        assertFalse(UnitChoices.fahrenheit("system", "celsius", us))
        assertFalse(UnitChoices.fahrenheit("system", "kelvin", de))
        assertTrue(UnitChoices.fahrenheit("f", "celsius", uk))
        assertFalse(UnitChoices.fahrenheit("c", "fahrenhe", us))
    }

    @Test fun distanceByRegionOrChoice() {
        assertTrue(UnitChoices.miles("system", uk))
        assertTrue(UnitChoices.miles("system", us))
        assertFalse(UnitChoices.miles("system", de))
        assertFalse(UnitChoices.miles("km", uk))
        assertTrue(UnitChoices.miles("mi", de))
    }

    @Test fun clock() {
        assertTrue(UnitChoices.is24Hour("system", true))
        assertFalse(UnitChoices.is24Hour("system", false))
        assertFalse(UnitChoices.is24Hour("12_hour_format", true))
        assertTrue(UnitChoices.is24Hour("24_hour_format", false))
        assertEquals("Hm", UnitChoices.timeSkeleton(true))
        assertEquals("hma", UnitChoices.timeSkeleton(false))
    }

    @Test fun formatting() {
        assertEquals("9°C", UnitChoices.temperature(9.4, false))
        assertEquals("48°F", UnitChoices.temperature(48.2, true))
        assertEquals(50.0, UnitChoices.toFahrenheit(10.0), 0.001)
        assertEquals("12 km", UnitChoices.distance(12_300.0, false))
        assertEquals("7.6 mi", UnitChoices.distance(12_300.0, true))
        assertEquals("2 km", UnitChoices.distance(2_000.0, false))
    }
}
