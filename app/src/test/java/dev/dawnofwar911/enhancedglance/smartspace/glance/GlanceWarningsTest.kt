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

class GlanceWarningsTest {
    private fun t(s: String) = OffsetDateTime.parse(s).toInstant().toEpochMilli()

    private val now = t("2026-12-30T12:00:00Z")

    // Shaped like the Met Office region RSS feed
    private val metOffice = """
        <rss><channel><title>Met Office warnings</title>
        <item><title>Yellow warning of wind affecting London &amp; South East England</title>
          <link>http://www.metoffice.gov.uk/weather/warnings-and-advice/uk-warnings#?date=2026-12-30</link>
          <description>Yellow warning of wind affecting London &amp; South East England: Kent valid from 0600 Wed 30 Dec to 2100 Wed 30 Dec</description></item>
        <item><title>Amber warning of snow, ice affecting London &amp; South East England</title>
          <link>https://www.metoffice.gov.uk/weather/warnings-and-advice/uk-warnings</link>
          <description>Amber warning of snow, ice valid from 1800 Thu 31 Dec to 1200 Fri 1 Jan</description></item>
        </channel></rss>
    """.trimIndent()

    @Test fun parsesMetOfficeAndRanksWorstFirst() {
        val warnings = GlanceWarnings.parse(metOffice, now)
        assertEquals(2, warnings.size)
        assertEquals("Kent", warnings[0].areas)
        assertNull(warnings[1].areas)
        assertEquals("Met Office", warnings[0].issuer)
        assertEquals("Wind", warnings[0].type)
        assertEquals(t("2026-12-30T06:00:00Z"), warnings[0].from)
        assertEquals(t("2026-12-30T21:00:00Z"), warnings[0].until)
        assertTrue(warnings[0].link!!.startsWith("https://"))
        // runs over new year: until is in the next year
        assertEquals(t("2027-01-01T12:00:00Z"), warnings[1].until)
        val relevant = GlanceWarnings.relevant(warnings, now)
        assertEquals(GlanceWarnings.Level.AMBER, relevant[0].level)
        assertEquals("Snow, ice", relevant[0].type)
    }

    @Test fun regionsCoverTheUkOnly() {
        assertEquals(GlanceWarnings.Region.LONDON_SOUTH_EAST, GlanceWarnings.Region.nearest(51.5, -0.12))
        assertEquals(GlanceWarnings.Region.NORTHERN_IRELAND, GlanceWarnings.Region.nearest(54.6, -5.9))
        assertNull(GlanceWarnings.Region.nearest(48.85, 2.35))
    }

    @Test fun chooseSource() {
        assertEquals(GlanceWarnings.Source.MET_OFFICE, GlanceWarnings.chooseSource("auto", "auto", null, 51.5, -0.12))
        assertEquals(GlanceWarnings.Source.METEOALARM, GlanceWarnings.chooseSource("auto", "auto", null, 48.85, 2.35))
        // Dublin is inside the UK's rough box; the geocoder's country decides
        assertEquals(GlanceWarnings.Source.METEOALARM, GlanceWarnings.chooseSource("auto", "auto", "IE", 53.35, -6.26))
        assertEquals(GlanceWarnings.Source.MET_OFFICE, GlanceWarnings.chooseSource("auto", "auto", "gb", 53.35, -6.26))
        assertEquals(GlanceWarnings.Source.MET_OFFICE, GlanceWarnings.chooseSource("auto", "se", null, null, null))
        assertEquals(GlanceWarnings.Source.METEOALARM, GlanceWarnings.chooseSource("meteoalarm", "se", null, 51.5, -0.12))
        assertNull(GlanceWarnings.chooseSource("auto", "auto", null, null, null))
    }

    @Test fun areasOfTheMetOfficeDescription() {
        assertEquals(
            "Bracknell Forest, Buckinghamshire, Greater London, Windsor and Maidenhead, Wokingham",
            GlanceWarnings.areasOf(
                "Yellow warning of snow affecting London & South East England: Bracknell Forest, Buckinghamshire, " +
                    "Greater London, Windsor and Maidenhead, Wokingham valid from 0300 Fri 01 Jan to 1500 Fri 01 Jan",
            ),
        )
        assertEquals(
            "Dumfries and Galloway, East Lothian",
            GlanceWarnings.areasOf("Yellow warning of snow, ice affecting Dumfries, Galloway, Lothian & Borders: Dumfries and Galloway, East Lothian valid from 0000 Thu 31 Dec to 1200 Thu 31 Dec"),
        )
        assertNull(GlanceWarnings.areasOf("Amber warning of snow, ice valid from 1800 Thu 31 Dec to 1200 Fri 1 Jan"))
        assertNull(GlanceWarnings.areasOf(""))
    }
}
