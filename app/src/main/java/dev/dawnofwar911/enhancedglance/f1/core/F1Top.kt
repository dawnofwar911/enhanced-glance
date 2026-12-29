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

package dev.dawnofwar911.enhancedglance.f1.core

import java.util.Locale

/** One of the leading cars: its place, code and short gap to the leader. */
data class F1TopEntry(
    val position: Int,
    val code: String,
    val number: String,
    /** "+1.2", "+1L" (lapped), or null for the leader or when the gap isn't known. */
    val gap: String?,
    val followed: Boolean,
)

/**
 * A line of text and the parts of it to emphasise (the followed drivers' codes), as character
 * ranges, so each platform can bold them its own way (a span on Android, a mark in an API).
 */
data class F1Marked(val text: String, val marks: List<IntRange> = emptyList()) {
    /** The emphasised substrings, in order ("NOR"). */
    val marked: List<String> get() = marks.map { text.substring(it) }

    val isEmpty: Boolean get() = text.isEmpty()
}

/**
 * The live card's "Top 3" (F1LiveField.TOP3) and the results card's podium, derived from
 * [F1Live] with no Android: "VER · NOR +1.2 · PIA +3.4" on the 2-row Glance, "VER NOR PIA" on
 * the 1-row one, "1 VER 2 NOR 3 PIA" when it's over.
 */
object F1Top {
    const val SIZE = 3
    const val SEPARATOR = " · "

    /** The first [n] cars still running, in order, with their gaps to the leader. */
    fun top(live: F1Live, n: Int = SIZE): List<F1TopEntry> =
        live.order.filter { !it.retired && it.position != null }.take(n).mapIndexed { i, car ->
            F1TopEntry(
                position = car.position!!,
                code = car.code,
                number = car.number,
                gap = if (i == 0) null else shortGap(car.gapToLeader),
                followed = car.followed,
            )
        }

    /**
     * The feed's gap to the leader, short: "+8.790" → "+8.8", "+1 LAP" / "+2 LAPS" → "+1L" /
     * "+2L", "+1:02.345" → "+62.3". The leader's "LAP 58", a blank and anything unreadable are
     * null (no gap shown), as with the OpenF1 fallback's missing gaps.
     */
    fun shortGap(raw: String?): String? {
        val t = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        LAPPED.matchEntire(t)?.let { m -> return "+${m.groupValues[1].toInt()}L" }
        if (!t.startsWith("+") && !t.first().isDigit()) return null
        val seconds = F1Time.lapSeconds(t)?.takeIf { it > 0.0 && it.isFinite() } ?: return null
        return "+" + String.format(Locale.US, "%.1f", seconds)
    }

    /**
     * The top cars as one line. [withGaps]: "VER · NOR +1.2 · PIA +3.4" (the 2-row Glance);
     * else codes only, "VER NOR PIA" (the 1-row one). Followed drivers' codes are marked.
     */
    fun line(entries: List<F1TopEntry>, withGaps: Boolean): F1Marked {
        val sb = StringBuilder()
        val marks = ArrayList<IntRange>()
        entries.forEachIndexed { i, e ->
            if (i > 0) sb.append(if (withGaps) SEPARATOR else " ")
            val start = sb.length
            sb.append(e.code)
            if (e.followed) marks += start until sb.length
            if (withGaps && e.gap != null) sb.append(' ').append(e.gap)
        }
        return F1Marked(sb.toString(), marks)
    }

    fun line(live: F1Live, withGaps: Boolean): F1Marked = line(top(live), withGaps)

    /** The podium of a finished (or stopped) session from live timing. */
    fun podium(live: F1Live): List<F1TopEntry> = top(live)

    /** "1 VER 2 NOR 3 PIA", followed drivers' codes marked. */
    fun podiumLine(entries: List<F1TopEntry>): F1Marked {
        val sb = StringBuilder()
        val marks = ArrayList<IntRange>()
        entries.forEachIndexed { i, e ->
            if (i > 0) sb.append(' ')
            sb.append(e.position).append(' ')
            val start = sb.length
            sb.append(e.code)
            if (e.followed) marks += start until sb.length
        }
        return F1Marked(sb.toString(), marks)
    }

    /** Whether car [number] is among [entries] (so its own field needn't repeat it). */
    fun contains(entries: List<F1TopEntry>, number: String): Boolean = entries.any { it.number == number }

    private val LAPPED = Regex("""^\+?\s*(\d+)\s*(?:L|LAP|LAPS)$""", RegexOption.IGNORE_CASE)
}
