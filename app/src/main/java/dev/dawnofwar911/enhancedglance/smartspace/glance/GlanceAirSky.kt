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
import org.json.JSONArray
import org.json.JSONObject

/**
 * Enhanced Glance: UV index and pollen from Open-Meteo's air-quality API, sunrise and sunset from
 * its forecast API (both free, no key; the same service as weather and rain). Pollen is the
 * CAMS European forecast, so it is empty outside Europe; the cards then simply don't show.
 * Pure Kotlin, unit tested in GlanceAirSkyTest.
 */
object GlanceAirSky {
    const val MAX_AGE_MS = 60 * 60_000L
    private const val HOUR = 60 * 60_000L

    enum class Pollen(val key: String, val group: Group) {
        ALDER("alder_pollen", Group.TREE),
        BIRCH("birch_pollen", Group.TREE),
        OLIVE("olive_pollen", Group.TREE),
        GRASS("grass_pollen", Group.GRASS),
        MUGWORT("mugwort_pollen", Group.WEED),
        RAGWEED("ragweed_pollen", Group.WEED),
    }

    /**
     * Grains per m³ where each level starts, by plant group: the US National Allergy Bureau's
     * scale (trees 15 / 90 / 1500, grass 5 / 20 / 200, weeds 10 / 50 / 500).
     */
    enum class Group(val moderate: Double, val high: Double, val veryHigh: Double) {
        TREE(15.0, 90.0, 1500.0),
        GRASS(5.0, 20.0, 200.0),
        WEED(10.0, 50.0, 500.0),
    }

    enum class Level(val key: String) { LOW("low"), MODERATE("moderate"), HIGH("high"), VERY_HIGH("very_high");
        companion object {
            fun fromKey(key: String?): Level = entries.firstOrNull { it.key == key } ?: HIGH
        }
    }

    fun level(pollen: Pollen, grains: Double): Level = when {
        grains >= pollen.group.veryHigh -> Level.VERY_HIGH
        grains >= pollen.group.high -> Level.HIGH
        grains >= pollen.group.moderate -> Level.MODERATE
        else -> Level.LOW
    }

    /** WHO UV bands: low 0-2, moderate 3-5, high 6-7, very high 8-10, extreme 11+. */
    enum class UvBand { LOW, MODERATE, HIGH, VERY_HIGH, EXTREME }

    fun uvBand(uv: Double): UvBand = when {
        uv >= 10.5 -> UvBand.EXTREME
        uv >= 7.5 -> UvBand.VERY_HIGH
        uv >= 5.5 -> UvBand.HIGH
        uv >= 2.5 -> UvBand.MODERATE
        else -> UvBand.LOW
    }

    private fun f(v: Double) = "%.2f".format(Locale.ROOT, v)

    fun airUrl(lat: Double, lon: Double): String =
        "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=${f(lat)}&longitude=${f(lon)}" +
            "&hourly=uv_index,${Pollen.entries.joinToString(",") { it.key }}&timezone=auto&forecast_days=2&timeformat=unixtime"

    fun skyUrl(lat: Double, lon: Double): String =
        "https://api.open-meteo.com/v1/forecast?latitude=${f(lat)}&longitude=${f(lon)}" +
            "&daily=sunrise,sunset&timezone=auto&forecast_days=2&timeformat=unixtime"

    data class Hour(val at: Long, val uv: Double?, val pollen: Map<Pollen, Double>)

    fun parseAir(json: String): List<Hour> {
        val hourly = JSONObject(json).optJSONObject("hourly") ?: return emptyList()
        val times = hourly.optJSONArray("time") ?: return emptyList()
        val uv = hourly.optJSONArray("uv_index")
        val pollen = Pollen.entries.associateWith { hourly.optJSONArray(it.key) }
        return (0 until times.length()).map { i ->
            Hour(
                at = times.optLong(i) * 1000L,
                uv = uv.number(i),
                pollen = pollen.mapNotNull { (p, values) -> values.number(i)?.let { p to it } }.toMap(),
            )
        }
    }

    private fun JSONArray?.number(i: Int): Double? =
        if (this == null || i >= length() || isNull(i)) null else optDouble(i, Double.NaN).takeIf { !it.isNaN() }

    /** Today's UV above the threshold: the highest value, when it peaks, and the hours it stays at or above it. */
    data class Uv(val max: Double, val peakAt: Long, val from: Long, val until: Long)

    fun uvToday(hours: List<Hour>, threshold: Double, startOfDay: Long, endOfDay: Long): Uv? {
        val today = hours.filter { it.at in startOfDay until endOfDay && it.uv != null }
        val peak = today.maxByOrNull { it.uv!! } ?: return null
        if (peak.uv!! < threshold) return null
        val above = today.filter { it.uv!! >= threshold }
        return Uv(peak.uv, peak.at, above.first().at, above.last().at + HOUR)
    }

    data class PollenDay(val pollen: Pollen, val level: Level, val grains: Double)

    /** Each pollen reaching [atLeast] today, worst first. */
    fun pollenToday(hours: List<Hour>, atLeast: Level, startOfDay: Long, endOfDay: Long): List<PollenDay> {
        val today = hours.filter { it.at in startOfDay until endOfDay }
        return Pollen.entries.mapNotNull { p ->
            val max = today.mapNotNull { it.pollen[p] }.maxOrNull() ?: return@mapNotNull null
            PollenDay(p, level(p, max), max).takeIf { it.level >= atLeast }
        }.sortedWith(compareByDescending<PollenDay> { it.level }.thenByDescending { it.grains / it.pollen.group.high })
    }

    data class Sun(val sunrise: Long, val sunset: Long)

    fun parseSun(json: String): List<Sun> {
        val daily = JSONObject(json).optJSONObject("daily") ?: return emptyList()
        val rise = daily.optJSONArray("sunrise") ?: return emptyList()
        val set = daily.optJSONArray("sunset") ?: return emptyList()
        return (0 until minOf(rise.length(), set.length())).mapNotNull { i ->
            if (rise.isNull(i) || set.isNull(i)) null else Sun(rise.optLong(i) * 1000L, set.optLong(i) * 1000L)
        }
    }

    /** The sun's day containing [now] or still to come today (by sunset). */
    fun sunFor(suns: List<Sun>, now: Long): Sun? = suns.firstOrNull { it.sunset > now - 12 * HOUR && it.sunrise < now + 12 * HOUR }

    /** Golden hour: the last hour before sunset (a photographer's rule of thumb). */
    const val GOLDEN_MS = HOUR
    /** The card shows from this long before golden hour starts. */
    const val GOLDEN_LEAD_MS = 30 * 60_000L

    fun goldenShowing(sun: Sun, now: Long): Boolean = now >= sun.sunset - GOLDEN_MS - GOLDEN_LEAD_MS && now < sun.sunset
}
