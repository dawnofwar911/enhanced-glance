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

import dev.dawnofwar911.enhancedglance.smartspace.glance.GlancePlaceLookup.Kind
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlancePlaceLookup.Result
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GlancePlaceLookupTest {
    // Near Ampthill, Bedfordshire
    private val lat = 52.03
    private val lon = -0.49

    private val nominatimCouncilOnly = """
        [{"place_id":1,"lat":"52.0","lon":"-0.45","category":"boundary","type":"administrative",
          "addresstype":"county","name":"Central Bedfordshire","display_name":"Central Bedfordshire, England, United Kingdom",
          "boundingbox":["51.80","52.32","-0.70","-0.14"],"address":{"county":"Central Bedfordshire"}}]
    """.trimIndent()

    private val nominatimVillage = """
        [{"place_id":2,"lat":"52.0034","lon":"-0.4960","category":"place","type":"village",
          "addresstype":"village","name":"Flitwick","display_name":"Flitwick, Central Bedfordshire, England",
          "boundingbox":["51.99","52.02","-0.52","-0.47"],"address":{"village":"Flitwick"}}]
    """.trimIndent()

    private val nominatimPoi = """
        [{"place_id":3,"lat":"52.0","lon":"-0.45","category":"boundary","type":"administrative","addresstype":"county",
          "name":"Central Bedfordshire","boundingbox":["51.80","52.32","-0.70","-0.14"]},
         {"place_id":4,"lat":"52.0251","lon":"-0.5003","category":"leisure","type":"sports_centre","addresstype":"leisure",
          "name":"Funivity","display_name":"Funivity, Station Road, Ampthill","boundingbox":["52.0250","52.0252","-0.5004","-0.5002"],
          "address":{"road":"Station Road","town":"Ampthill"}}]
    """.trimIndent()

    private val photonPoi = """
        {"type":"FeatureCollection","features":[
          {"type":"Feature","geometry":{"type":"Point","coordinates":[-0.5003,52.0251]},
           "properties":{"osm_key":"leisure","osm_value":"sports_centre","type":"house","name":"Funivity","city":"Ampthill"}},
          {"type":"Feature","geometry":{"type":"Point","coordinates":[-0.45,52.0]},
           "properties":{"osm_key":"boundary","osm_value":"administrative","type":"county","name":"Central Bedfordshire",
            "extent":[-0.70,52.32,-0.14,51.80]}}]}
    """.trimIndent()

    @Test
    fun postcodeAndQueries() {
        assertEquals("MK45 2XX", GlancePlaceLookup.postcode("Funivity, Woburn Rd, Ampthill mk452xx"))
        assertEquals("OX1 1AA", GlancePlaceLookup.postcode("Dentist, 12 High St, Oxford OX1 1AA"))
        assertNull(GlancePlaceLookup.postcode("Funivity"))
        assertEquals(
            listOf("Funivity, Unit 3, Ampthill MK45 2XX", "MK45 2XX"),
            GlancePlaceLookup.queries("Funivity\nUnit 3,\nAmpthill MK45 2XX"),
        )
        assertEquals(listOf("Funivity"), GlancePlaceLookup.queries("Funivity"))
    }

    @Test
    fun councilAreaIsVague() {
        val hits = GlancePlaceLookup.parseNominatim(nominatimCouncilOnly)
        assertEquals(Kind.VAGUE, hits.single().kind)
        assertEquals(Result.Vague("Central Bedfordshire"), GlancePlaceLookup.choose(hits, lat, lon))
    }

    @Test
    fun smallAreaIsApproximate() {
        val hits = GlancePlaceLookup.parseNominatim(nominatimVillage)
        assertEquals(Kind.APPROXIMATE, hits.single().kind)
        val found = GlancePlaceLookup.choose(hits, lat, lon) as Result.Found
        assertEquals("Flitwick", found.hit.name)
        assertEquals(Kind.APPROXIMATE, found.hit.kind)
    }

    @Test
    fun boxSizeDecidesForAreas() {
        // a district with a small box is close enough; a "town" with a huge box isn't
        assertEquals(Kind.APPROXIMATE, GlancePlaceLookup.kindOf(true, "district", "X", 4_000.0))
        assertEquals(Kind.VAGUE, GlancePlaceLookup.kindOf(true, "county", "X", 50_000.0))
        assertEquals(Kind.VAGUE, GlancePlaceLookup.kindOf(false, "county", "X", null))
        assertEquals(Kind.VAGUE, GlancePlaceLookup.kindOf(false, "town", "X", 25_000.0))
        assertEquals(Kind.APPROXIMATE, GlancePlaceLookup.kindOf(false, "suburb", "X", null))
        assertEquals(Kind.PRECISE, GlancePlaceLookup.kindOf(false, "postcode", "MK45 2XX", null))
        assertEquals(Kind.APPROXIMATE, GlancePlaceLookup.kindOf(false, "postcode", "MK45", null))
        assertEquals(Kind.PRECISE, GlancePlaceLookup.kindOf(false, "leisure", "Funivity", null))
        assertTrue(GlancePlaceLookup.boxMetres(51.80, 52.32, -0.70, -0.14) > 10_000)
        assertTrue(GlancePlaceLookup.boxMetres(52.0250, 52.0252, -0.5004, -0.5002) < 100)
    }

    @Test
    fun poiBeatsTheArea() {
        val hits = GlancePlaceLookup.parseNominatim(nominatimPoi)
        val found = GlancePlaceLookup.choose(hits, lat, lon) as Result.Found
        assertEquals("Funivity", found.hit.name)
        assertEquals(Kind.PRECISE, found.hit.kind)
        assertEquals("Funivity", GlancePlaceLookup.label("Funivity, Station Rd", found.hit))
    }

    @Test
    fun photonPoiAndArea() {
        val hits = GlancePlaceLookup.parsePhoton(photonPoi)
        assertEquals(listOf(Kind.PRECISE, Kind.VAGUE), hits.map { it.kind })
        assertEquals(52.0251, hits[0].lat, 1e-9)
        assertEquals(-0.5003, hits[0].lon, 1e-9)
        assertEquals("Ampthill", hits[0].locality)
    }

    @Test
    fun nearestPreciseHitWins() {
        val near = GlancePlaceLookup.Hit(52.02, -0.50, "Near", null, Kind.PRECISE)
        val far = GlancePlaceLookup.Hit(55.95, -3.19, "Far", null, Kind.PRECISE)
        assertEquals(near, GlancePlaceLookup.best(listOf(far, near), Kind.PRECISE, lat, lon))
        assertEquals(far, GlancePlaceLookup.best(listOf(far, near), Kind.PRECISE, null, null))
        assertNull(GlancePlaceLookup.best(listOf(far), Kind.APPROXIMATE, lat, lon))
    }

    @Test
    fun androidAddressKinds() {
        val small = listOf("Ampthill", null, "MK45 2XX")
        val large = listOf("Central Bedfordshire", "England", "United Kingdom")
        assertEquals(Kind.PRECISE, GlancePlaceLookup.kindAndroid("3", "Station Road", null, small, large))
        assertEquals(Kind.PRECISE, GlancePlaceLookup.kindAndroid("Funivity", null, null, small, large))
        assertEquals(Kind.APPROXIMATE, GlancePlaceLookup.kindAndroid("Ampthill", null, null, small, large))
        assertEquals(Kind.VAGUE, GlancePlaceLookup.kindAndroid("Central Bedfordshire", null, null, small, large))
        assertEquals(Kind.VAGUE, GlancePlaceLookup.kindAndroid(null, null, null, small, large))
    }

    @Test
    fun vagueAndApproximatePlans() {
        val begin = 1_000_000_000L
        val vague = GlanceLeaveBy.vaguePlan(1, begin, "Funivity", "Central Bedfordshire", "Funivity")
        assertTrue(vague.vague)
        assertEquals("Central Bedfordshire", vague.place)
        assertTrue(GlanceLeaveBy.showing(vague, begin - 60 * 60_000L))
        assertTrue(!GlanceLeaveBy.showing(vague, begin - 3 * 60 * 60_000L))
        assertTrue(!GlanceLeaveBy.leaveNow(vague, begin - 1))
        assertEquals(GlanceLeaveBy.MIN_SCORE, GlanceLeaveBy.score(vague, begin - 1))
        assertEquals("Funivity", GlanceLeaveBy.vaguePlan(1, begin, "Funivity", null, "Funivity, Ampthill").place)
    }
}
