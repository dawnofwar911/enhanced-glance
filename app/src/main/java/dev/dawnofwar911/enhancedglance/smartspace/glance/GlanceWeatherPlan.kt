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

import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt
import org.json.JSONObject

/**
 * Enhanced Glance: which place the date card's weather is for, and what it shows when a fetch
 * can't be made (pure, for [dev.dawnofwar911.enhancedglance.smartspace.provider.WeatherProvider]).
 *
 * The weather used to be looked up for the exact ~1 km cell the phone was last seen in. On the
 * move every redraw landed in a cell never fetched, a redraw may not use the network, and the
 * card silently lost its temperature (31 Dec 2026, driving on mobile data). Now:
 * - the last good reading is kept with the place it is for ([Reading]);
 * - a new place is only looked up once the phone is more than [MOVE_KM] from that place
 *   ([query]), so small moves keep using the reading (and the cached response) they have;
 * - when there is no reading for the new place yet, or a fetch fails, the last good reading
 *   stays on the card for up to [KEEP_MS] ([choose]) and a fetch is asked for ([nextFetch]).
 */
object GlanceWeatherPlan {
    /** Moving further than this from the reading's place looks the weather up again. */
    const val MOVE_KM = 3.0

    /** How long a reading stays on the card when nothing newer can be had. */
    const val KEEP_MS = GlanceWeather.STALE_MS

    /** A reading for this place is preferred unless the kept one is newer by more than this. */
    const val PREFER_HERE_MS = 60 * 60_000L

    data class Point(val lat: Double, val lon: Double)

    /** One good Open-Meteo response and the place it was asked for. Never logged. */
    data class Reading(val point: Point, val fetchedAt: Long, val fahrenheit: Boolean, val body: String)

    enum class Where {
        /** The phone's place (first reading, or moved further than [MOVE_KM]). */
        HERE,
        /** The kept reading's place: the phone is within [MOVE_KM] of it. */
        NEAR,
        /** The kept reading's place: no location could be had. */
        NO_FIX,
    }

    data class Query(val point: Point, val where: Where, val movedKm: Double?)

    enum class Shown { FRESH, LAST_GOOD, NONE }

    data class Choice(val reading: Reading?, val shown: Shown)

    /** Great-circle distance in km. */
    fun distanceKm(a: Point, b: Point): Double {
        val r = 6371.0
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val h = sin(dLat / 2).let { it * it } +
            cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2).let { it * it }
        return 2 * r * asin(min(1.0, sqrt(h)))
    }

    /** The place to look the weather up for, or null when there is neither a location nor a reading. */
    fun query(here: Point?, kept: Point?, moveKm: Double = MOVE_KM): Query? = when {
        here == null -> kept?.let { Query(it, Where.NO_FIX, null) }
        kept == null -> Query(here, Where.HERE, null)
        else -> distanceKm(here, kept).let { d -> if (d < moveKm) Query(kept, Where.NEAR, d) else Query(here, Where.HERE, d) }
    }

    /**
     * What the card shows: the reading for the place asked ([fetched], fresh or cached) while it is
     * within [keepMs] and in the unit asked, else the [kept] last good reading on the same terms,
     * else nothing. A kept reading much newer than [fetched] (an old cached copy for a place
     * visited earlier) wins.
     */
    fun choose(fetched: Reading?, kept: Reading?, now: Long, fahrenheit: Boolean, keepMs: Long = KEEP_MS): Choice {
        fun usable(r: Reading?) = r != null && r.fahrenheit == fahrenheit && now - r.fetchedAt in 0L..keepMs
        val f = fetched.takeIf { usable(it) }
        val k = kept.takeIf { usable(it) }
        return when {
            f != null && (k == null || k.fetchedAt - f.fetchedAt <= PREFER_HERE_MS) -> Choice(f, Shown.FRESH)
            k != null -> Choice(k, Shown.LAST_GOOD)
            else -> Choice(null, Shown.NONE)
        }
    }

    /** Whether [fetched] should replace [kept] as the last good reading. */
    fun shouldKeep(fetched: Reading?, kept: Reading?): Boolean =
        fetched != null && (kept == null || fetched.fetchedAt > kept.fetchedAt || fetched.point != kept.point && fetched.fetchedAt >= kept.fetchedAt)

    /**
     * When the weather next wants the network: soon when the card shows nothing or a reading for
     * a place the phone has left, never before [retryAt] (a failed fetch's backoff), else when
     * the reading shown is [maxAgeMs] old.
     */
    fun nextFetch(now: Long, query: Query, shown: Reading?, retryAt: Long, maxAgeMs: Long = GlanceWeather.MAX_AGE_MS): Long {
        val wanted = when {
            shown == null -> now
            shown.point != query.point -> now
            else -> shown.fetchedAt + maxAgeMs
        }
        return maxOf(wanted, retryAt)
    }

    fun encode(r: Reading): String = JSONObject()
        .put("lat", r.point.lat)
        .put("lon", r.point.lon)
        .put("at", r.fetchedAt)
        .put("f", r.fahrenheit)
        .put("body", r.body)
        .toString()

    fun decode(text: String?): Reading? = runCatching {
        val o = JSONObject(text ?: return null)
        val body = o.optString("body").takeIf { it.isNotEmpty() } ?: return null
        val lat = o.optDouble("lat").takeIf { !it.isNaN() } ?: return null
        val lon = o.optDouble("lon").takeIf { !it.isNaN() } ?: return null
        Reading(Point(lat, lon), o.optLong("at", 0L), o.optBoolean("f", false), body)
    }.getOrNull()

    // --- Log text: ages and rounded distances only, never a coordinate or a place ---

    /** "45 s", "12 min", "3 h 5 min"; "?" for null. */
    fun age(ms: Long?): String = when {
        ms == null -> "?"
        ms < 60_000L -> "${(ms / 1000).coerceAtLeast(0)} s"
        ms < 3_600_000L -> "${ms / 60_000L} min"
        else -> "${ms / 3_600_000L} h ${(ms % 3_600_000L) / 60_000L} min"
    }

    /** "<1 km", "4 km". */
    fun km(d: Double?): String = when {
        d == null -> "?"
        d < 1.0 -> "<1 km"
        else -> "${d.roundToLong()} km"
    }

    /** One line about the place used: where it came from, how old the fix is, how far from the kept reading. */
    fun placeLine(fixSource: String, fixAgeMs: Long?, query: Query): String =
        "place ${query.where.name.lowercase(Locale.ROOT)} (location $fixSource, fix age ${age(fixAgeMs)}, moved ${km(query.movedKm)})"
}
