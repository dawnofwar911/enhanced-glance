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

import java.net.URLEncoder
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * Leave-by's free place lookup (no Google or paid APIs), the pure part (GlancePlaceLookupTest).
 *
 * A calendar location ("Funivity, Unit 3, Woburn Road, Bedford MK45 2XX") is looked up with the
 * full text first, then the UK postcode in it, by OpenStreetMap Nominatim and komoot Photon, each
 * biased towards the phone's location. A hit is **precise** (a building, POI, address, street or
 * full postcode), **approximate** (a small area: village, town, suburb, neighbourhood, postcode
 * district, or any area whose bounding box is under [SMALL_AREA_METRES] across) or **vague** (a large
 * area: county, district, council area, region, or a box of 10 km or more). Precise gets a leave-by;
 * approximate a leave-by marked "~" driving to the area; vague only "Near <area>", no leave time.
 */
object GlancePlaceLookup {
    /** One geocoder result. [name] is what to call it on the card (the POI or street, or the area when vague). */
    data class Hit(val lat: Double, val lon: Double, val name: String?, val locality: String?, val kind: Kind) {
        val precise: Boolean get() = kind == Kind.PRECISE
    }

    enum class Kind { PRECISE, APPROXIMATE, VAGUE }

    /** An area narrower than this (its bounding box's longer side) is close enough for a rough leave-by. */
    const val SMALL_AREA_METRES = 10_000.0

    /** The lookup's answer for a location text. */
    sealed interface Result {
        /** A precise or approximate hit to drive to. */
        data class Found(val hit: Hit) : Result
        /** Only large areas matched: [area] is the best area's name ("Central Bedfordshire"). */
        data class Vague(val area: String?) : Result
    }

    private val UK_POSTCODE = Regex("""\b([A-Z]{1,2}\d[A-Z\d]?)\s*(\d[A-Z]{2})\b""", RegexOption.IGNORE_CASE)

    /** The UK postcode in [location], normalised ("mk452xx" -> "MK45 2XX"), or null. */
    fun postcode(location: String): String? =
        UK_POSTCODE.findAll(location).lastOrNull()?.let { "${it.groupValues[1]} ${it.groupValues[2]}".uppercase(Locale.ROOT) }

    /** The full location on one line ("name, address lines"), as the first query. */
    fun fullQuery(location: String): String =
        location.split('\n', '\r').map { it.trim().trimEnd(',') }.filter { it.isNotEmpty() }.joinToString(", ")

    /** Queries in order: the full text, then the postcode alone when there is one. */
    fun queries(location: String): List<String> = listOfNotNull(fullQuery(location), postcode(location)).distinct()

    // ---- Nominatim ----

    /** Large areas: no leave-by unless their box is small. */
    private val LARGE_TYPES = setOf(
        "country", "state", "region", "province", "state_district", "county", "municipality",
        "city", "city_district", "district", "borough", "administrative", "island", "archipelago",
    )

    /** Small areas: a rough leave-by is close enough. */
    private val SMALL_TYPES = setOf(
        "town", "village", "hamlet", "suburb", "neighbourhood", "quarter", "locality", "isolated_dwelling",
        "croft", "allotments", "square", "residential",
    )

    private val FULL_POSTCODE = Regex("""^[A-Z]{1,2}\d[A-Z\d]?\s*\d[A-Z]{2}$""", RegexOption.IGNORE_CASE)

    /** The longer side, in metres, of a box given as its south, north, west and east edges. */
    fun boxMetres(south: Double, north: Double, west: Double, east: Double): Double {
        val midLat = (south + north) / 2
        val ns = GlanceLeaveBy.distanceMetres(south, west, north, west)
        val ew = GlanceLeaveBy.distanceMetres(midLat, west, midLat, east)
        return maxOf(ns, ew)
    }

    /**
     * How exact an area-or-place result is from its type and, when known, its box size: large
     * types are vague unless their box is under [SMALL_AREA_METRES]; small types approximate unless
     * their box is that big; a full postcode is precise and a postcode district approximate;
     * anything else (a building, POI, address, street) precise.
     */
    fun kindOf(isBoundary: Boolean, type: String?, name: String?, boxMetres: Double?): Kind {
        val small = boxMetres != null && boxMetres < SMALL_AREA_METRES
        val large = boxMetres != null && boxMetres >= SMALL_AREA_METRES
        return when {
            type == "postcode" -> if (name != null && FULL_POSTCODE.matches(name.trim())) Kind.PRECISE else Kind.APPROXIMATE
            isBoundary || type in LARGE_TYPES -> if (small) Kind.APPROXIMATE else Kind.VAGUE
            type in SMALL_TYPES -> if (large) Kind.VAGUE else Kind.APPROXIMATE
            else -> Kind.PRECISE
        }
    }

    private fun viewbox(nearLat: Double, nearLon: Double): String =
        listOf(nearLon - 0.6, nearLat + 0.4, nearLon + 0.6, nearLat - 0.4).joinToString(",") { "%.4f".format(Locale.ROOT, it) }

    /** Nominatim search, several hits, biased (not bounded) to ~50 km around [near]. */
    fun nominatimUrl(query: String, nearLat: Double?, nearLon: Double?): String {
        val bias = if (nearLat != null && nearLon != null) "&viewbox=${viewbox(nearLat, nearLon)}&bounded=0" else ""
        return "https://nominatim.openstreetmap.org/search?format=jsonv2&limit=5&addressdetails=1$bias&q=" +
            URLEncoder.encode(query, "UTF-8")
    }

    /** jsonv2 "boundingbox": [south, north, west, east] as strings. */
    private fun nominatimBox(o: JSONObject): Double? {
        val b = o.optJSONArray("boundingbox") ?: return null
        if (b.length() < 4) return null
        val v = (0 until 4).map { b.optString(it).toDoubleOrNull() ?: return null }
        return boxMetres(v[0], v[1], v[2], v[3])
    }

    fun parseNominatim(json: String): List<Hit> {
        val array = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val lat = o.optString("lat").toDoubleOrNull() ?: return@mapNotNull null
            val lon = o.optString("lon").toDoubleOrNull() ?: return@mapNotNull null
            val category = o.optString("category").ifEmpty { o.optString("class") }.ifEmpty { null }
            val type = o.optString("type").ifEmpty { null }
            val addressType = o.optString("addresstype").ifEmpty { null }
            val address = o.optJSONObject("address")
            val name = o.optString("name").ifBlank { null }
                ?: address?.let { a -> listOf("road", "postcode").firstNotNullOfOrNull { a.optString(it).ifBlank { null } } }
                ?: o.optString("display_name").substringBefore(',').ifBlank { null }
            val areaType = addressType ?: type.takeIf { category == "place" || category == "boundary" }
            val kind = kindOf(category == "boundary" || type == "administrative", areaType, name, nominatimBox(o))
            Hit(lat, lon, name, locality(address), kind)
        }
    }

    private fun locality(address: JSONObject?): String? = address?.let { a ->
        listOf("town", "city", "village", "suburb", "hamlet").firstNotNullOfOrNull { k -> a.optString(k).ifBlank { null } }
    }

    // ---- Photon (komoot) ----

    /** Photon search (OSM data, free), with a location bias towards [near]. */
    fun photonUrl(query: String, nearLat: Double?, nearLon: Double?): String {
        val bias = if (nearLat != null && nearLon != null) {
            "&lat=${"%.4f".format(Locale.ROOT, nearLat)}&lon=${"%.4f".format(Locale.ROOT, nearLon)}"
        } else {
            ""
        }
        return "https://photon.komoot.io/api/?limit=5$bias&q=" + URLEncoder.encode(query, "UTF-8")
    }

    /** Photon "extent": [west, north, east, south]. */
    private fun photonBox(p: JSONObject): Double? {
        val e = p.optJSONArray("extent") ?: return null
        if (e.length() < 4) return null
        val v = (0 until 4).map { e.optDouble(it).takeIf { d -> !d.isNaN() } ?: return null }
        return boxMetres(south = v[3], north = v[1], west = v[0], east = v[2])
    }

    /** Photon's own "type" (house, street, locality, district, city, county, state, country, other) to an area type. */
    private fun photonAreaType(osmKey: String?, osmValue: String?, type: String?): String? = when {
        osmKey == "place" -> osmValue
        type in setOf("district", "city", "county", "state", "country") -> type
        type == "locality" -> "locality"
        osmKey == "boundary" -> "administrative"
        else -> null
    }

    fun parsePhoton(json: String): List<Hit> {
        val features = runCatching { JSONObject(json).optJSONArray("features") }.getOrNull() ?: return emptyList()
        return (0 until features.length()).mapNotNull { i ->
            val f = features.optJSONObject(i) ?: return@mapNotNull null
            val coords = f.optJSONObject("geometry")?.optJSONArray("coordinates") ?: return@mapNotNull null
            val lon = coords.optDouble(0).takeIf { !it.isNaN() } ?: return@mapNotNull null
            val lat = coords.optDouble(1).takeIf { !it.isNaN() } ?: return@mapNotNull null
            val p = f.optJSONObject("properties") ?: JSONObject()
            val name = p.optString("name").ifBlank { null } ?: p.optString("street").ifBlank { null } ?: p.optString("postcode").ifBlank { null }
            val locality = listOf("city", "town", "village", "district").firstNotNullOfOrNull { k -> p.optString(k).ifBlank { null } }
            val osmKey = p.optString("osm_key").ifEmpty { null }
            val areaType = photonAreaType(osmKey, p.optString("osm_value").ifEmpty { null }, p.optString("type").ifEmpty { null })
            Hit(lat, lon, name, locality, kindOf(osmKey == "boundary", areaType, name, photonBox(p)))
        }
    }

    // ---- Android Geocoder ----

    /**
     * How exact an android.location.Address is: a street, premises or a named feature is precise;
     * an address that is only its town, suburb or postcode approximate; only its district, county,
     * region or country vague.
     */
    fun kindAndroid(
        featureName: String?,
        thoroughfare: String?,
        premises: String?,
        smallAreas: List<String?>,
        largeAreas: List<String?>,
    ): Kind {
        if (!thoroughfare.isNullOrBlank() || !premises.isNullOrBlank()) return Kind.PRECISE
        val feature = featureName?.trim().orEmpty()
        fun matches(list: List<String?>) = list.any { it != null && it.trim().equals(feature, ignoreCase = true) }
        return when {
            feature.isEmpty() -> Kind.VAGUE
            matches(largeAreas) -> Kind.VAGUE
            matches(smallAreas) -> Kind.APPROXIMATE
            else -> Kind.PRECISE
        }
    }

    // ---- Choosing ----

    /** Hits further than this from the phone are ignored when a nearer one exists. */
    const val FAR_METRES = 150_000.0

    /**
     * The hit of [kind] to drive to (nearest to [near] when known, else the geocoder's first), or
     * null when there is none.
     */
    fun best(hits: List<Hit>, kind: Kind, nearLat: Double?, nearLon: Double?): Hit? {
        val precise = hits.filter { it.kind == kind }
        if (precise.isEmpty()) return null
        if (nearLat == null || nearLon == null) return precise.first()
        val withDistance = precise.map { it to GlanceLeaveBy.distanceMetres(nearLat, nearLon, it.lat, it.lon) }
        val near = withDistance.filter { it.second <= FAR_METRES }
        return (near.ifEmpty { withDistance }).minBy { it.second }.first
    }

    /**
     * The answer from every source's hits, in the order tried: the best precise hit, else the best
     * approximate one, else the first vague area's name, else null.
     */
    fun choose(hits: List<Hit>, nearLat: Double?, nearLon: Double?): Result? {
        best(hits, Kind.PRECISE, nearLat, nearLon)?.let { return Result.Found(it) }
        best(hits, Kind.APPROXIMATE, nearLat, nearLon)?.let { return Result.Found(it) }
        return hits.firstOrNull { it.kind == Kind.VAGUE }?.let { Result.Vague(it.name) }
    }

    /** What the card calls the place: the matched name, else the location's first part. */
    fun label(location: String, hit: Hit?): String =
        hit?.name?.takeIf { it.isNotBlank() } ?: location.split(',', '\n').map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: location
}
