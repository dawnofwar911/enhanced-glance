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

/**
 * What the shared debug log leaves out (1.0.1): settings whose name says they hold a secret, a
 * key, a token, a place or an address are written as "(set, hidden)", and every log line is
 * scrubbed of things that look like them (emails, bearer tokens, long keys, key= / token= query
 * values, coordinates, UK postcodes). Pure Kotlin, unit tested on the JVM (DebugRedactionTest).
 */
object DebugRedaction {
    const val HIDDEN = "(set, hidden)"

    /** Settings never written, by exact name (where the phone was or goes). */
    val PRIVATE_KEYS = setOf(
        "glance_last_location", "energy_postcode", "commute_work_address", "weather_warning_area",
        "travel_home_country", "travel_home_zone",
    )

    /** Words in a setting's name that mark it private. */
    private val PRIVATE_WORDS = listOf(
        "token", "secret", "password", "passwd", "api_key", "apikey", "credential", "cookie",
        "address", "location", "postcode", "postal", "latitude", "longitude", "lat_lon", "account", "email",
        "countdown",
    )

    fun isPrivateKey(key: String): Boolean {
        val k = key.lowercase()
        return k in PRIVATE_KEYS || PRIVATE_WORDS.any { k.contains(it) }
    }

    private val EMAIL = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")
    private val BEARER = Regex("""(?i)\b(bearer|token|authorization)\b(\s*[:=]\s*|\s+)[A-Za-z0-9._~+/=-]{8,}""")
    private val QUERY_SECRET = Regex("""(?i)([?&](?:key|api_key|apikey|token|access_token|auth|password|sig|signature)=)[^&\s"']+""")
    private val COORDINATES = Regex("""-?\d{1,3}\.\d{2,}\s*,\s*-?\d{1,3}\.\d{2,}""")
    private val UK_POSTCODE = Regex("""\b[A-Z]{1,2}\d[A-Z\d]?\s*\d[A-Z]{2}\b""")
    private val LONG_SECRET = Regex("""\b(?=[A-Za-z0-9_-]*\d)(?=[A-Za-z0-9_-]*[A-Za-z])[A-Za-z0-9_-]{32,}\b""")

    /** One log line with anything that looks private replaced by a placeholder. */
    fun scrub(line: String): String {
        var s = line
        s = QUERY_SECRET.replace(s) { it.groupValues[1] + "[hidden]" }
        s = BEARER.replace(s) { it.groupValues[1] + it.groupValues[2] + "[hidden]" }
        s = EMAIL.replace(s, "[email]")
        s = COORDINATES.replace(s, "[location]")
        s = UK_POSTCODE.replace(s, "[postcode]")
        s = LONG_SECRET.replace(s, "[hidden]")
        return s
    }

    /** Every line of [text] scrubbed. */
    fun scrubAll(text: String): String = text.lineSequence().joinToString("\n") { scrub(it) }
}
