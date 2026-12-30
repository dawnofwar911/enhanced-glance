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

package dev.dawnofwar911.enhancedglance.energy

import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * Enhanced Glance: Great Britain's grid carbon intensity from the National Energy System
 * Operator's Carbon Intensity API (https://carbonintensity.org.uk, free, no key). Regional by
 * postcode outward code ("HP18"), else the national forecast. Half-hour slots for the next 24 h.
 * Pure Kotlin, unit tested in GridCarbonTest.
 */
object GridCarbon {
    const val BASE = "https://api.carbonintensity.org.uk"
    const val PAGE = "https://carbonintensity.org.uk/"
    const val REFRESH_MS = 30 * 60_000L
    private const val HOUR = 60 * 60_000L

    /** The API's index bands; HIGH and VERY_HIGH are worth a warning. */
    enum class Index { VERY_LOW, LOW, MODERATE, HIGH, VERY_HIGH }

    data class Slot(val from: Long, val to: Long, val gramsPerKwh: Int, val index: Index?)

    data class Forecast(val region: String?, val slots: List<Slot>)

    private val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm'Z'", Locale.ROOT).withZone(ZoneOffset.UTC)

    /** The 24 h forward forecast from the current half hour, regional when [outward] is a GB outward code. */
    fun url(outward: String?, now: Long): String {
        val from = Instant.ofEpochMilli(now).truncatedTo(ChronoUnit.HOURS)
            .plus(if (Instant.ofEpochMilli(now).atZone(ZoneOffset.UTC).minute >= 30) 30 else 0, ChronoUnit.MINUTES)
        val at = stamp.format(from)
        return if (outward.isNullOrBlank()) "$BASE/intensity/$at/fw24h" else "$BASE/regional/intensity/$at/fw24h/postcode/$outward"
    }

    /**
     * The outward code of a GB postcode ("hp18 0ng" → "HP18", "HP18" → "HP18"); null when it
     * doesn't look like one, so nothing odd reaches the URL.
     */
    fun outwardCode(postcode: String?): String? {
        val compact = postcode?.uppercase(Locale.ROOT)?.filter { it.isLetterOrDigit() }?.takeIf { it.isNotEmpty() } ?: return null
        val outward = if (compact.length >= 5 && compact.takeLast(3).let { it[0].isDigit() && it[1].isLetter() && it[2].isLetter() }) {
            compact.dropLast(3)
        } else {
            compact
        }
        return outward.takeIf { Regex("^[A-Z]{1,2}[0-9][A-Z0-9]?$").matches(it) }
    }

    /** Roughly Great Britain (the API doesn't cover Northern Ireland). */
    fun inGreatBritain(lat: Double, lon: Double): Boolean =
        lat in 49.8..60.95 && lon in -8.2..1.9 && !(lat in 54.0..55.35 && lon < -5.4)

    /** Both the regional and the national answers. */
    fun parse(json: String): Forecast {
        val root = JSONObject(json)
        val data = root.opt("data")
        return when (data) {
            is JSONObject -> Forecast(data.optString("shortname").ifBlank { null }, slots(data.optJSONArray("data")))
            is JSONArray -> {
                // National: data[] of {from, to, intensity}; or regional by id: data[0].data[]
                val first = data.optJSONObject(0)
                if (first?.has("intensity") == true) {
                    Forecast(null, slots(data))
                } else {
                    Forecast(first?.optString("shortname")?.ifBlank { null }, slots(first?.optJSONArray("data")))
                }
            }
            else -> Forecast(null, emptyList())
        }
    }

    private fun slots(array: JSONArray?): List<Slot> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val from = EnergyRates.parseInstant(o.optString("from")) ?: return@mapNotNull null
            val to = EnergyRates.parseInstant(o.optString("to")) ?: return@mapNotNull null
            val intensity = o.optJSONObject("intensity") ?: return@mapNotNull null
            val grams = intensity.optInt("forecast", -1).takeIf { it >= 0 }
                ?: intensity.optInt("actual", -1).takeIf { it >= 0 } ?: return@mapNotNull null
            Slot(from, to, grams, indexOf(intensity.optString("index")))
        }.sortedBy { it.from }
    }

    fun indexOf(text: String?): Index? = when (text?.lowercase(Locale.ROOT)?.trim()) {
        "very low" -> Index.VERY_LOW
        "low" -> Index.LOW
        "moderate" -> Index.MODERATE
        "high" -> Index.HIGH
        "very high" -> Index.VERY_HIGH
        else -> null
    }

    data class Window(val from: Long, val to: Long, val averageGrams: Int)

    /**
     * The greenest run of [hours] (whole half hours) from the current slot up to [until], by
     * average forecast intensity. Ties go to the earliest.
     */
    fun greenest(slots: List<Slot>, hours: Float, now: Long, until: Long): Window? {
        val rates = slots.filter { it.to > now && it.to <= until }
            .map { EnergyRates.Rate(it.from, it.to, it.gramsPerKwh.toDouble()) }
        val span = EnergyRates.cheapestWindow(rates, hours, now, until) ?: return null
        return Window(span.from, span.to, Math.round(span.pence).toInt())
    }

    fun current(slots: List<Slot>, now: Long): Slot? = slots.lastOrNull { it.from <= now && now < it.to }

    /** Whether the grid is dirty enough now to say so: the API's own "high" or "very high" band. */
    fun isHigh(slot: Slot?): Boolean = slot?.index == Index.HIGH || slot?.index == Index.VERY_HIGH

    /** When the grid next drops below "high" after [now], for "greener from 15:00". */
    fun greenerFrom(slots: List<Slot>, now: Long): Long? =
        slots.firstOrNull { it.from > now && !isHigh(it) }?.from

    /** How far to look for "greenest time today": to midnight, or 24 h ahead late in the day. */
    fun horizon(now: Long, endOfToday: Long): Long = if (endOfToday - now < 6 * HOUR) now + 24 * HOUR else endOfToday
}
