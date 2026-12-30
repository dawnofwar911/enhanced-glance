/*
 * Copyright (c) 2024, Lawnchair
 * Copyright (c) 2026 dawnofwar911 (Origami / Enhanced Glance changes)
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

import java.util.Locale
import kotlin.math.asin
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/**
 * Fold Launcher: "Leave by 08:20 for Dentist". When to set off for the next calendar event that
 * has a place, from a driving time (OSRM, no traffic) plus 15% and the user's buffer.
 *
 * The timing part is pure Kotlin so it can be unit tested; the JSON helper reads OSRM
 * responses; places come from [GlancePlaceLookup].
 */
object GlanceLeaveBy {
    /** Events starting within this window are considered. */
    const val LOOKAHEAD_MS = 3 * 60 * 60_000L
    /** The card appears this long before the leave time. */
    const val SHOW_BEFORE_MS = 90 * 60_000L
    /** ...and climbs to [MAX_SCORE] over the last this-long before it. */
    const val RAMP_MS = 10 * 60_000L
    const val MIN_SCORE = 4f
    const val MAX_SCORE = 9.6f
    /** OSRM has no traffic, so pad its time by this much. */
    const val TRAFFIC_FACTOR = 1.15
    /** Places closer than this are walking distance (or where you already are). */
    const val NEAR_METRES = 1_000.0
    const val ROUTE_REFRESH_MS = 10 * 60_000L

    private const val MINUTE = 60_000L

    private val ONLINE = Regex(
        """(https?://|www\.|\bteams\b|\bzoom\b|google meet|meet\.google|\bwebex\b|\bskype\b|\bonline\b|\bvirtual\b)""",
        RegexOption.IGNORE_CASE,
    )

    /** Online meetings, links and dial-ins aren't somewhere to drive to. */
    fun isOnline(location: String): Boolean = ONLINE.containsMatchIn(location)

    data class Plan(
        val eventId: Long,
        val begin: Long,
        val title: String,
        val place: String,
        val lat: Double,
        val lon: Double,
        val driveMinutes: Long,
        val leaveAt: Long,
        /**
         * Only an area matched the location ([place] is the area): no drive time or leave time;
         * the card says "Near <area>" and opens Maps with the raw location text.
         */
        val vague: Boolean = false,
        /** Only a small area matched ([place] is the area): the leave time and drive are marked "~". */
        val approximate: Boolean = false,
        /** The calendar location text, for Maps when [vague] or [approximate]. */
        val location: String = "",
    ) {
        val key get() = key(eventId, begin)
    }

    fun key(eventId: Long, begin: Long) = "$eventId-$begin"

    /** Drive time in whole minutes: OSRM seconds plus [TRAFFIC_FACTOR]. */
    fun driveMinutes(osrmSeconds: Double): Long = ceil(osrmSeconds * TRAFFIC_FACTOR / 60.0).toLong().coerceAtLeast(1)

    fun leaveAt(begin: Long, driveMinutes: Long, bufferMinutes: Int): Long =
        begin - (driveMinutes + bufferMinutes.coerceAtLeast(0)) * MINUTE

    /** A vague plan (no drive time) shows this long before the event. */
    const val VAGUE_SHOW_BEFORE_MS = 2 * 60 * 60_000L

    /**
     * Whether the card is due: from [SHOW_BEFORE_MS] before the leave time until the event starts
     * ([VAGUE_SHOW_BEFORE_MS] before the event for a vague plan).
     */
    fun showing(plan: Plan, now: Long): Boolean =
        if (plan.vague) {
            now >= plan.begin - VAGUE_SHOW_BEFORE_MS && now < plan.begin
        } else {
            now >= plan.leaveAt - SHOW_BEFORE_MS && now < plan.begin
        }

    /** A vague plan, whose drive isn't known: the event and roughly where. */
    fun vaguePlan(eventId: Long, begin: Long, title: String, area: String?, location: String): Plan =
        Plan(eventId, begin, title, area ?: GlancePlaceLookup.label(location, null), Double.NaN, Double.NaN, 0, begin, vague = true, location = location)

    fun leaveNow(plan: Plan, now: Long): Boolean = !plan.vague && now >= plan.leaveAt

    fun score(plan: Plan, now: Long): Float {
        if (plan.vague) return MIN_SCORE
        val untilLeave = plan.leaveAt - now
        return when {
            untilLeave <= 0 -> MAX_SCORE
            untilLeave >= RAMP_MS -> MIN_SCORE
            else -> MIN_SCORE + (MAX_SCORE - MIN_SCORE) * (1f - untilLeave.toFloat() / RAMP_MS)
        }
    }

    /** Great-circle distance in metres. */
    fun distanceMetres(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        return 2 * r * asin(sqrt(a))
    }

    private fun fmt(v: Double) = "%.5f".format(Locale.ROOT, v)

    /** Public OSRM demo server, driving profile. Origin rounded to ~100 m so a still phone reuses the cache. */
    fun routeUrl(fromLat: Double, fromLon: Double, toLat: Double, toLon: Double): String =
        "https://router.project-osrm.org/route/v1/driving/" +
            "${"%.3f".format(Locale.ROOT, fromLon)},${"%.3f".format(Locale.ROOT, fromLat)};${fmt(toLon)},${fmt(toLat)}" +
            "?overview=false&alternatives=false&steps=false"

    /** Seconds of driving from an OSRM route response, or null when there is no route. */
    fun parseRouteSeconds(json: String): Double? {
        val root = JSONObject(json)
        if (root.optString("code") != "Ok") return null
        val route = root.optJSONArray("routes")?.optJSONObject(0) ?: return null
        return route.optDouble("duration").takeIf { !it.isNaN() && it > 0 }
    }

    private val _shown = MutableStateFlow<Set<String>>(emptySet())

    /** Events the leave-by card is covering, by [key], so the plain calendar card stays out of the way. */
    val shown: StateFlow<Set<String>> = _shown.asStateFlow()

    fun setShown(keys: Set<String>) {
        _shown.value = keys
    }
}
