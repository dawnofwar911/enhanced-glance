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
package dev.dawnofwar911.enhancedglance.countdown

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import org.json.JSONArray
import org.json.JSONObject

/**
 * Your own countdowns (Cards › Calendar & travel › Countdowns): named dates, optionally every
 * year, optionally with an emoji. The card shows "12 days to Holiday" once a date is within the
 * lead time ("Show from"), and "Holiday is today" on the day. Stored as one JSON array
 * (`user_countdowns`). Pure Kotlin, unit tested on the JVM (CountdownsTest).
 */
object Countdowns {
    data class Countdown(
        val id: String,
        val name: String,
        /** The date (for a yearly one, any year it fell on; only the month and day count). */
        val date: LocalDate,
        val yearly: Boolean = false,
        val emoji: String = "",
    ) {
        /** "🎄 Christmas", or the name alone. */
        val label: String get() = if (emoji.isBlank()) name else "$emoji $name"
    }

    /** A countdown due within the lead time: how many days until it, and on which date. */
    data class Due(val countdown: Countdown, val on: LocalDate, val days: Long)

    /** "Show from" choices, in days. */
    val LEAD_DAYS = listOf(7, 14, 30, 60, 90, 365)
    const val DEFAULT_LEAD_DAYS = 30
    /** At most this many countdown cards at once (the soonest). */
    const val MAX_CARDS = 3
    const val MAX_NAME = 40
    const val MAX_EMOJI_CHARS = 8

    /** The next date [c] falls on, today included; null when a one-off date has passed. */
    fun nextOccurrence(c: Countdown, today: LocalDate): LocalDate? {
        if (!c.yearly) return c.date.takeIf { !it.isBefore(today) }
        var year = today.year
        while (true) {
            val d = onYear(c.date, year)
            if (!d.isBefore(today)) return d
            year++
        }
    }

    /** [date]'s month and day in [year]; 29 February falls on the 28th in other years. */
    private fun onYear(date: LocalDate, year: Int): LocalDate =
        if (date.monthValue == 2 && date.dayOfMonth == 29 && !java.time.Year.isLeap(year.toLong())) {
            LocalDate.of(year, 2, 28)
        } else {
            LocalDate.of(year, date.monthValue, date.dayOfMonth)
        }

    fun daysUntil(c: Countdown, today: LocalDate): Long? = nextOccurrence(c, today)?.let { ChronoUnit.DAYS.between(today, it) }

    /** The countdowns within [leadDays] (today counts), soonest first, at most [max]. */
    fun due(list: List<Countdown>, today: LocalDate, leadDays: Int, max: Int = MAX_CARDS): List<Due> =
        list.mapNotNull { c ->
            val on = nextOccurrence(c, today) ?: return@mapNotNull null
            val days = ChronoUnit.DAYS.between(today, on)
            if (days <= leadDays) Due(c, on, days) else null
        }.sortedWith(compareBy({ it.days }, { it.countdown.name.lowercase() })).take(max)

    /** Sorted for the settings list: upcoming soonest first, then passed one-offs. */
    fun sortedForList(list: List<Countdown>, today: LocalDate): List<Countdown> =
        list.sortedWith(compareBy({ daysUntil(it, today) ?: Long.MAX_VALUE }, { it.name.lowercase() }))

    /** A name trimmed to fit, or null when blank. */
    fun cleanName(name: String): String? = name.trim().take(MAX_NAME).ifBlank { null }

    /** At most a couple of emoji (by chars); never letters only, so it can't hide a second name. */
    fun cleanEmoji(emoji: String): String = emoji.trim().take(MAX_EMOJI_CHARS)

    fun encode(list: List<Countdown>): String = JSONArray().apply {
        list.forEach { c ->
            put(
                JSONObject()
                    .put("id", c.id)
                    .put("name", c.name)
                    .put("date", c.date.toString())
                    .put("yearly", c.yearly)
                    .put("emoji", c.emoji),
            )
        }
    }.toString()

    fun decode(json: String?): List<Countdown> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val name = cleanName(o.optString("name")) ?: return@mapNotNull null
                val date = runCatching { LocalDate.parse(o.optString("date")) }.getOrNull() ?: return@mapNotNull null
                Countdown(
                    id = o.optString("id").ifBlank { "c$i-${date}" },
                    name = name,
                    date = date,
                    yearly = o.optBoolean("yearly", false),
                    emoji = cleanEmoji(o.optString("emoji")),
                )
            }
        }.getOrDefault(emptyList())
    }

    /** [list] with [c] added, or replacing the one with its id. */
    fun upsert(list: List<Countdown>, c: Countdown): List<Countdown> =
        if (list.any { it.id == c.id }) list.map { if (it.id == c.id) c else it } else list + c

    fun remove(list: List<Countdown>, id: String): List<Countdown> = list.filterNot { it.id == id }

    /** Whether the card should be turned on by adding: the first countdown turns it on. */
    fun turnsOnWhenAdding(before: List<Countdown>): Boolean = before.isEmpty()
}
