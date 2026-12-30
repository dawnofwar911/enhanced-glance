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

import java.time.OffsetDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GlanceMeteoAlarmTest {
    private fun t(s: String) = OffsetDateTime.parse(s).toInstant().toEpochMilli()

    private fun entry(area: String, title: String, severity: String, onset: String, expires: String, id: String) = """
        <entry>
          <cap:geocode><valueName>EMMA_ID</valueName><value>$id</value></cap:geocode>
          <link title="$area" href="https://meteoalarm.org?geocode=EMMA_ID:$id" hreflang="en"/>
          <cap:areaDesc>$area</cap:areaDesc>
          <cap:event>moderate wind warning</cap:event>
          <cap:expires>$expires</cap:expires>
          <cap:onset>$onset</cap:onset>
          <cap:severity>$severity</cap:severity>
          <link type="application/cap+xml" href="https://feeds.meteoalarm.org/api/v1/warnings/x"/>
          <title>$title</title>
        </entry>
    """.trimIndent()

    // Shaped like a MeteoAlarm legacy Atom country feed (Dec 2026)
    private val feed = """
        <?xml version="1.0" encoding="UTF-8"?>
        <feed xmlns="http://www.w3.org/2005/Atom" xmlns:cap="urn:oasis:names:tc:emergency:cap:1.2">
        ${entry("Haute-Savoie", "Yellow Snow-ice Warning issued for France - Haute-Savoie", "Moderate", "2026-12-30T23:00:00+00:00", "2026-12-31T23:00:00+00:00", "FR035")}
        ${entry("Kreis Oberallgäu", "Orange Wind Warning issued for Germany - Kreis Oberallgäu", "Minor", "2026-12-31T05:00:00+00:00", "2026-12-31T17:00:00+00:00", "DE330")}
        ${entry("Ain", "Green Rain Warning issued for France - Ain", "Minor", "2026-12-31T05:00:00+00:00", "2026-12-31T17:00:00+00:00", "FR001")}
        ${entry("Maine-et-Loire", "Red Flooding Warning issued for France - Maine-et-Loire", "Extreme", "2026-12-31T05:00:00+00:00", "2026-12-31T17:00:00+00:00", "FR049")}
        </feed>
    """.trimIndent()

    @Test fun parsesEntriesAndDropsGreen() {
        val entries = GlanceMeteoAlarm.parse(feed)
        assertEquals(3, entries.size)
        val savoie = entries[0].warning
        assertEquals(GlanceWarnings.Level.YELLOW, savoie.level)
        assertEquals("Snow-ice", savoie.type)
        assertEquals(t("2026-12-30T23:00:00Z"), savoie.from)
        assertEquals(t("2026-12-31T23:00:00Z"), savoie.until)
        assertEquals("https://meteoalarm.org?geocode=EMMA_ID:FR035", savoie.link)
        // colour in the title wins over a "Minor" severity
        assertEquals(GlanceWarnings.Level.AMBER, entries[1].warning.level)
        assertEquals(GlanceWarnings.Level.RED, entries[2].warning.level)
    }

    @Test fun matchesTheUsersArea() {
        val entries = GlanceMeteoAlarm.parse(feed)
        assertEquals(listOf("Wind"), GlanceMeteoAlarm.forArea(entries, listOf("Oberallgau", "Bayern")).map { it.type })
        assertEquals(listOf("Snow-ice"), GlanceMeteoAlarm.forArea(entries, listOf("haute savoie")).map { it.type })
        // "Ain" must not match "Maine-et-Loire"
        assertTrue(GlanceMeteoAlarm.forArea(entries, listOf("Ain")).isEmpty())
        assertTrue(GlanceMeteoAlarm.forArea(entries, emptyList()).isEmpty())
    }

    @Test fun countryFeeds() {
        assertEquals("https://feeds.meteoalarm.org/feeds/meteoalarm-legacy-atom-germany", GlanceMeteoAlarm.feedUrl("de"))
        assertEquals("https://feeds.meteoalarm.org/feeds/meteoalarm-legacy-atom-republic-of-north-macedonia", GlanceMeteoAlarm.feedUrl("MK"))
        assertNull(GlanceMeteoAlarm.feedUrl("US"))
    }
}
