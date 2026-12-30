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

package dev.dawnofwar911.enhancedglance.energy

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Enhanced Glance: what the Energy card works out from a supplier's unit rates, whoever the
 * supplier is. Pure Kotlin (no Android), unit tested in EnergyRatesTest. The cheap-now and peak
 * rules are Origami's Octopus ones (fold-launcher GlanceOctopus), moved here unchanged.
 */
object EnergyRates {
    private const val MINUTE = 60_000L
    private const val HOUR = 60 * MINUTE

    /** A "peak" longer than this is just an expensive flat tariff, not something to plan around. */
    const val PEAK_MAX_MS = 8 * HOUR
    const val PEAK_LEAD_MS = 3 * HOUR
    /** The off-peak card shows from this long before the window opens. */
    const val OFF_PEAK_LEAD_MS = 2 * HOUR

    data class Rate(val from: Long, val to: Long?, val pence: Double)
    data class Span(val from: Long, val to: Long, val pence: Double)

    fun currentRate(rates: List<Rate>, now: Long): Rate? = rates.lastOrNull { it.from <= now && (it.to == null || now < it.to) }

    /** The run of rates below [thresholdPence] starting now, or null when power isn't cheap now. */
    fun cheapNow(rates: List<Rate>, thresholdPence: Float, now: Long): Span? {
        val current = currentRate(rates, now) ?: return null
        if (current.pence >= thresholdPence) return null
        val end = runEnd(rates, current) { it.pence < thresholdPence } ?: return null
        return Span(current.from, end, current.pence)
    }

    /** The next run at or above [thresholdPence], if it is under way or starts within 3 h. */
    fun peak(rates: List<Rate>, thresholdPence: Float, now: Long): Span? {
        val first = rates.firstOrNull { it.pence >= thresholdPence && (it.to ?: Long.MAX_VALUE) > now } ?: return null
        if (first.from - now > PEAK_LEAD_MS) return null
        val end = runEnd(rates, first) { it.pence >= thresholdPence } ?: return null
        if (end - first.from > PEAK_MAX_MS) return null
        val highest = rates.filter { it.from >= first.from && it.from < end }.maxOfOrNull { it.pence } ?: first.pence
        return Span(first.from, end, highest)
    }

    /**
     * The cheapest run of whole half hours lasting [hours], starting no earlier than the current
     * slot and ending by [until] (an Agile day's prices run to 23:00 the next day once published).
     * [pence] is the run's average. Null when the rates don't cover that long.
     */
    fun cheapestWindow(rates: List<Rate>, hours: Float, now: Long, until: Long = Long.MAX_VALUE): Span? {
        val slots = contiguousFrom(rates.filter { it.to != null && it.to > now && it.to <= until })
        if (slots.isEmpty()) return null
        val need = hours * HOUR
        var best: Span? = null
        for (i in slots.indices) {
            var total = 0.0
            var j = i
            while (j < slots.size && slots[j].to!! - slots[i].from < need) {
                total += slots[j].pence * (slots[j].to!! - slots[j].from)
                j++
            }
            if (j >= slots.size) break
            total += slots[j].pence * (slots[j].to!! - slots[j].from)
            val span = Span(slots[i].from, slots[j].to!!, total / (slots[j].to!! - slots[i].from))
            if (best == null || span.pence < best.pence - 1e-9) best = span
        }
        return best
    }

    /**
     * The next off-peak window of a time-of-use tariff (Go, Intelligent Go, Cosy): the next run
     * of the cheapest price among the coming 24 h of rates, if it is under way or opens within
     * [OFF_PEAK_LEAD_MS]. A flat tariff (one price) has none.
     */
    fun offPeak(rates: List<Rate>, now: Long): Span? {
        val ahead = rates.filter { (it.to ?: Long.MAX_VALUE) > now && it.from < now + 24 * HOUR }
        if (ahead.isEmpty()) return null
        val low = ahead.minOf { it.pence }
        if (ahead.all { it.pence - low < 0.01 }) return null
        val first = ahead.first { it.pence - low < 0.01 }
        if (first.from - now > OFF_PEAK_LEAD_MS) return null
        val end = runEnd(rates, first) { it.pence - low < 0.01 } ?: return null
        return Span(first.from, end, low)
    }

    /** Tracker's price for the day containing [now], and the next day's once it is published. */
    data class Daily(val today: Double, val tomorrow: Double?)

    fun daily(rates: List<Rate>, now: Long): Daily? {
        val current = currentRate(rates, now) ?: return null
        val next = current.to?.let { end -> rates.firstOrNull { it.from == end } }
        return Daily(current.pence, next?.pence)
    }

    /** End of the contiguous run of rates matching [keep] that contains [start]; null if open-ended. */
    fun runEnd(rates: List<Rate>, start: Rate, keep: (Rate) -> Boolean): Long? {
        var end = start.to ?: return null
        for (r in rates.sortedBy { it.from }) {
            if (r.from < end) continue
            if (r.from != end || !keep(r)) break
            end = r.to ?: return null
        }
        return end
    }

    /** The leading run of back-to-back rates (a gap in the published prices ends it). */
    private fun contiguousFrom(rates: List<Rate>): List<Rate> {
        val sorted = rates.sortedBy { it.from }
        if (sorted.isEmpty()) return sorted
        val out = arrayListOf(sorted[0])
        for (r in sorted.drop(1)) {
            if (r.from != out.last().to) break
            out += r
        }
        return out
    }

    /** "2026-12-30T10:30Z", "...+01:00", a local date-time (read in [zoneForLocal]) or a bare date. */
    fun parseInstant(text: String?, zoneForLocal: ZoneId = ZoneOffset.UTC): Long? {
        val s = text?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        runCatching { return OffsetDateTime.parse(s).toInstant().toEpochMilli() }
        runCatching { return Instant.parse(s).toEpochMilli() }
        runCatching { return LocalDateTime.parse(s).atZone(zoneForLocal).toInstant().toEpochMilli() }
        runCatching { return LocalDate.parse(s).atStartOfDay(zoneForLocal).toInstant().toEpochMilli() }
        return null
    }
}
