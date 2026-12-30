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

package dev.dawnofwar911.enhancedglance.debug

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DebugRedactionTest {
    @Test fun privateSettingNames() {
        listOf(
            "glance_last_location", "energy_postcode", "commute_work_address", "weather_warning_area",
            "ha_token", "octopus_api_key", "energy_account_number", "user_countdowns",
        ).forEach { assertTrue(it, DebugRedaction.isPrivateKey(it)) }
        listOf("enable_smartspace_f1", "smartspace_football_teams", "glance_plate_opacity", "smartspace_weather_warning_region")
            .forEach { assertFalse(it, DebugRedaction.isPrivateKey(it)) }
    }

    @Test fun logLinesAreScrubbed() {
        assertEquals("GET https://api.example.com/x?key=[hidden]&page=2", DebugRedaction.scrub("GET https://api.example.com/x?key=abc123secret&page=2"))
        assertEquals("Authorization: Bearer [hidden]", DebugRedaction.scrub("Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.payload"))
        assertEquals("signed in as [email]", DebugRedaction.scrub("signed in as someone@example.co.uk"))
        assertEquals("rain at [location]", DebugRedaction.scrub("rain at 51.80,-0.81"))
        assertEquals("region for [postcode]", DebugRedaction.scrub("region for HP18 0AB"))
        assertEquals("key [hidden] set", DebugRedaction.scrub("key abcd1234efgh5678ijkl9012mnop3456qrst set"))
        // Ordinary lines are untouched
        val plain = "12-30 18:00:01.123  1234  1300 D GlanceRanker: front card calendar score=3.0 v1.0.0"
        assertEquals(plain, DebugRedaction.scrub(plain))
    }
}
