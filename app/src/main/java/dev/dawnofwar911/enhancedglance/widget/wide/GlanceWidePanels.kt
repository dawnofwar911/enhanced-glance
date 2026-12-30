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

package dev.dawnofwar911.enhancedglance.widget.wide

/**
 * Enhanced Glance: the pure parts of the detail panels' data (what goes in which row and how a
 * figure is written), shared by the sources and JVM-tested (GlanceWidePanelsTest). The sources
 * pass in their localised words, so nothing here reads resources.
 */
object GlanceWidePanels {

    /**
     * The rest of today after the card's own event (id [heroId] starting at [heroBegin]): the
     * events that start after it, or at the same time but are another event, before [dayEnd], in
     * time order. [key] gives an event's (begin, id).
     */
    fun <T> restOfDay(events: List<T>, heroId: Long, heroBegin: Long, dayEnd: Long, key: (T) -> Pair<Long, Long>): List<T> =
        events.filter { e ->
            val (begin, id) = key(e)
            begin < dayEnd && (begin > heroBegin || (begin == heroBegin && id != heroId))
        }.sortedBy { key(it).first }

    /** "45 min", "1 h 30 min", "2 h", with the given unit words ([hour] "h", [min] "min"). */
    fun minutesText(minutes: Int, hour: String, min: String): String {
        val m = minutes.coerceAtLeast(0)
        val h = m / 60
        val rest = m % 60
        return when {
            h == 0 -> "$rest $min"
            rest == 0 -> "$h $hour"
            else -> "$h $hour $rest $min"
        }
    }

    /** A signed difference in the figure's own units: "+4", "−2.7", "0" (a true minus sign). */
    fun signed(value: Double, decimals: Int = 0): String {
        val text = if (decimals == 0) Math.round(Math.abs(value)).toString() else "%.${decimals}f".format(java.util.Locale.ROOT, Math.abs(value))
        val zero = text.all { it == '0' || it == '.' }
        return when {
            zero -> text
            value > 0 -> "+$text"
            else -> "\u2212$text"
        }
    }

    /** Rows of figures for each device level ("80%" over its name), lowest level marked when at or under [low]. */
    fun levelStats(levels: List<Pair<String, Int>>, low: Int): List<GlanceWide.Stat> =
        levels.map { (name, level) -> GlanceWide.Stat(value = "$level%", sub = name, accent = level <= low) }

    /**
     * The soonest [count] of [items] (label to days away), as boxed figures: the days, "days" (or
     * "day") beside it and the label under it. [dayWord] picks the word for a count.
     */
    fun countdownStats(items: List<Pair<String, Int>>, count: Int, dayWord: (Int) -> String): List<GlanceWide.Stat> =
        items.filter { it.second >= 0 }.sortedBy { it.second }.take(count)
            .map { (label, days) -> GlanceWide.Stat(value = "$days ${dayWord(days)}", sub = label) }

    const val PASS_GATE = "gate"
    const val PASS_SEAT = "seat"
    const val PASS_BOARDS = "boards"

    private val GATE = Regex("""(?i)\bgate\s*:?\s*([A-Z]?\d{1,3}[A-Z]?)\b""")
    private val SEAT = Regex("""(?i)\bseat\s*:?\s*(\d{1,2}[A-K])\b""")
    private val BOARDS = Regex("""(?i)\bboard(?:ing|s)?(?:\s+(?:at|time|from))?\s*:?\s*(\d{1,2}[:.]\d{2}(?:\s?[ap]m)?)""")

    /** The gate, seat and boarding time a pass's notification mentions, in that order (English wording). */
    fun passFields(text: String): List<Pair<String, String>> = listOfNotNull(
        GATE.find(text)?.let { PASS_GATE to it.groupValues[1].uppercase() },
        SEAT.find(text)?.let { PASS_SEAT to it.groupValues[1].uppercase() },
        BOARDS.find(text)?.let { PASS_BOARDS to it.groupValues[1].replace('.', ':') },
    )

    /**
     * Cards that each bring their own rows (one timer each) and should each list them all: for every
     * group, all the rows, soonest to end first (those not counting down last), the group's own
     * rows marked.
     */
    fun mergeRows(groups: List<List<GlanceWide.Row>>): List<List<GlanceWide.Row>> {
        val all = groups.flatten().sortedWith(compareBy({ it.endsAt == null }, { it.endsAt ?: 0L }))
        return groups.map { own -> all.map { row -> if (own.any { it === row }) row.copy(accent = true) else row } }
    }

    /** One slot of a series (a half hour's price, carbon intensity): [from] to [to] (epoch millis), its [value]. */
    data class Point(val from: Long, val to: Long, val value: Float)

    /** The slots from the one [now] is in on, in time order, at most [max]. */
    fun upcoming(points: List<Point>, now: Long, max: Int): List<Point> =
        points.filter { it.to > now }.sortedBy { it.from }.take(max)

    /** The indices of [points] that start in [from] until [to] (a highlighted window), or null. */
    fun rangeOf(points: List<Point>, from: Long, to: Long): IntRange? {
        val inside = points.indices.filter { points[it].from >= from && points[it].from < to }
        return if (inside.isEmpty()) null else inside.first()..inside.last()
    }

    /** A label (the slot's start, through [format]) under every [every]th slot from the first. */
    fun labels(points: List<Point>, every: Int, format: (Long) -> String): Map<Int, String> =
        points.indices.filter { it % every.coerceAtLeast(1) == 0 }.associateWith { format(points[it].from) }

    /** A colour from "FF8000" or "#FF8000" (F1 team colours), opaque; null when it isn't one. */
    fun hexColour(hex: String?): Int? {
        val h = hex?.trim()?.removePrefix("#") ?: return null
        if (h.length != 6 || !h.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) return null
        return (0xFF000000L or h.toLong(16)).toInt()
    }

    /** A birthday coming up: on [date], [days] from today, turning [turns] when the year is known. */
    data class NextBirthday(val name: String, val date: java.time.LocalDate, val days: Long, val turns: Int?)

    /**
     * The next [count] birthdays from [today] on (name, day, birth year or null), soonest first;
     * 29 February counts as the 28th in other years.
     */
    fun nextBirthdays(birthdays: List<Triple<String, java.time.MonthDay, Int?>>, today: java.time.LocalDate, count: Int): List<NextBirthday> =
        birthdays.map { (name, day, year) ->
            fun on(y: Int): java.time.LocalDate =
                if (day.monthValue == 2 && day.dayOfMonth == 29 && !java.time.Year.isLeap(y.toLong())) java.time.LocalDate.of(y, 2, 28) else day.atYear(y)
            val date = on(today.year).let { if (it.isBefore(today)) on(today.year + 1) else it }
            val turns = year?.let { date.year - it }?.takeIf { it in 1..129 }
            NextBirthday(name, date, java.time.temporal.ChronoUnit.DAYS.between(today, date), turns)
        }.sortedWith(compareBy({ it.days }, { it.name })).take(count)

    /** An amount of money to two decimals ("12.00"), or whole from 1000 ("1234"). */
    fun money(amount: Double): String =
        if (amount >= 1000) Math.round(amount).toString() else "%.2f".format(java.util.Locale.getDefault(), amount)
}
