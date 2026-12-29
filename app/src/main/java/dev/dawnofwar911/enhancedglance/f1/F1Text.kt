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

package dev.dawnofwar911.enhancedglance.f1

import android.content.Context
import android.graphics.Typeface
import android.text.SpannableString
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.StyleSpan
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.f1.core.F1Car
import dev.dawnofwar911.enhancedglance.f1.core.F1Kind
import dev.dawnofwar911.enhancedglance.f1.core.F1Live
import dev.dawnofwar911.enhancedglance.f1.core.F1LiveField
import dev.dawnofwar911.enhancedglance.f1.core.F1Marked
import dev.dawnofwar911.enhancedglance.f1.core.F1Top
import dev.dawnofwar911.enhancedglance.f1.core.F1TopEntry
import dev.dawnofwar911.enhancedglance.f1.core.F1Results

/** The words on the F1 cards and notifications. */
object F1Text {
    const val SEPARATOR = " · "
    private const val MAX_FOLLOWED = 3

    fun sessionName(context: Context, kind: F1Kind): String = context.getString(
        when (kind) {
            F1Kind.PRACTICE_1 -> R.string.smartspace_f1_fp1
            F1Kind.PRACTICE_2 -> R.string.smartspace_f1_fp2
            F1Kind.PRACTICE_3 -> R.string.smartspace_f1_fp3
            F1Kind.SPRINT_QUALIFYING -> R.string.smartspace_f1_sprint_qualifying
            F1Kind.SPRINT -> R.string.smartspace_f1_sprint
            F1Kind.QUALIFYING -> R.string.smartspace_f1_qualifying
            F1Kind.RACE -> R.string.smartspace_f1_race
        },
    )

    /** "Lap 34/58", or "12:34 left" in a timed session, or null. */
    fun lap(context: Context, live: F1Live): String? {
        val lap = live.lap?.takeIf { it > 0 }
        if (lap != null) {
            return live.totalLaps?.let { context.getString(R.string.smartspace_f1_lap_of, lap, it) }
                ?: context.getString(R.string.smartspace_f1_lap, lap)
        }
        val remaining = live.remaining?.takeIf { it.isNotBlank() && it != "00:00:00" } ?: return null
        return context.getString(R.string.f1_field_remaining, remaining.removePrefix("00:").removePrefix("0"))
    }

    /** The safety car / VSC / red flag, when the track is neutralised. */
    fun flag(context: Context, live: F1Live): String? =
        live.track.takeIf { it.isNeutralised }?.let { F1Notifications.trackName(context, it, short = true) }

    /** How the Top 3 field is written: codes only (1-row), with gaps (2-row), or not at all. */
    private enum class Top3 { NONE, CODES, GAPS }

    /**
     * The 1-row live card's line, in the order the fields matter: flags, lap, the top 3 as codes
     * ("VER NOR PIA", followed drivers in bold) or the leader and gap, your drivers outside it
     * (position, gap, places gained, pit stops), fastest lap, the latest race control message.
     * [withLap] false leaves the lap out (the bold card shows it on its track instead).
     */
    fun liveLine(context: Context, live: F1Live, fields: Set<F1LiveField>, withLap: Boolean = true): CharSequence =
        join(parts(context, live, fields, withFlag = true, withLap = withLap, top3 = if (F1LiveField.TOP3 in fields) Top3.CODES else Top3.NONE))

    /** The 2-row live card when Top 3 is on: the top 3 with gaps on its own line, the other fields beside the eyebrow. */
    data class TwoRow(val top3: CharSequence, val extras: CharSequence?, val emphasis: List<String>)

    /**
     * [TwoRow] for the bold card, or null when Top 3 is off or there's no order yet (the card
     * then reads as before). The flag is left out of the extras (the headline carries it).
     */
    fun twoRow(context: Context, live: F1Live, fields: Set<F1LiveField>): TwoRow? {
        if (F1LiveField.TOP3 !in fields) return null
        val marked = F1Top.line(live, withGaps = true).takeUnless { it.isEmpty } ?: return null
        val extras = parts(context, live, fields, withFlag = false, withLap = true, top3 = Top3.NONE, skipTop = true)
        return TwoRow(bold(marked), join(extras).takeIf { it.isNotEmpty() }, marked.marked)
    }

    /** The followed drivers' codes in the top 3, for the launcher API's emphasis key. */
    fun emphasis(live: F1Live, fields: Set<F1LiveField>): List<String> =
        if (F1LiveField.TOP3 in fields) F1Top.line(live, withGaps = false).marked else emptyList()

    private fun parts(
        context: Context,
        live: F1Live,
        fields: Set<F1LiveField>,
        withFlag: Boolean,
        withLap: Boolean,
        top3: Top3,
        skipTop: Boolean = false,
    ): List<CharSequence> {
        val parts = ArrayList<CharSequence>()
        if (withFlag && F1LiveField.FLAGS in fields) flag(context, live)?.let { parts += it }
        if (withLap && F1LiveField.LAP in fields) lap(context, live)?.let { parts += it }
        val top = if (top3 != Top3.NONE || skipTop) live.top3 else emptyList()
        if (top3 != Top3.NONE && top.isNotEmpty()) parts += bold(F1Top.line(top, withGaps = top3 == Top3.GAPS))
        // Top 3 already shows the leader, so the leader field gives way to it.
        val showLeader = F1LiveField.LEADER in fields && top.isEmpty()
        if (showLeader) {
            live.leader?.let { leader ->
                parts += live.leaderGap?.let { context.getString(R.string.f1_field_leader, leader.code, it) }
                    ?: context.getString(R.string.f1_field_leader_alone, leader.code)
            }
        }
        // Your drivers already in the top 3 (or leading, under the leader field) aren't repeated.
        val followed = live.followed.filter { car ->
            when {
                top.isNotEmpty() -> !F1Top.contains(top, car.number)
                showLeader -> car.number != live.leader?.number
                else -> true
            }
        }.take(MAX_FOLLOWED)
        for (car in followed) {
            val bits = ArrayList<String>()
            if (F1LiveField.FOLLOWED in fields) {
                bits += when {
                    car.retired -> context.getString(R.string.f1_field_retired, car.code)
                    car.position == null -> car.code
                    car.position == 1 || car.gapToLeader.isNullOrBlank() || !car.gapToLeader.startsWith("+") ->
                        context.getString(R.string.f1_field_position, car.code, car.position)
                    else -> context.getString(R.string.f1_field_position_gap, car.code, car.position, car.gapToLeader)
                }
            }
            if (F1LiveField.GAINED in fields && live.isRace && !car.retired) {
                car.gained?.takeIf { it != 0 }?.let { g ->
                    val signed = if (g > 0) "+$g" else "\u2212${-g}"
                    bits += if (bits.isEmpty()) context.getString(R.string.f1_field_gained_alone, car.code, signed)
                    else context.getString(R.string.f1_field_gained, signed)
                }
            }
            if (F1LiveField.PITS in fields && !car.retired) {
                if (car.inPit) {
                    bits += context.getString(R.string.f1_field_in_pit, if (bits.isEmpty()) car.code else "").trim()
                } else if (car.pitStops > 0 && live.isRace) {
                    bits += context.resources.getQuantityString(R.plurals.f1_field_stops, car.pitStops, if (bits.isEmpty()) car.code else "", car.pitStops).trim()
                }
            }
            if (bits.isNotEmpty()) parts += bits.joinToString(" ")
        }
        if (F1LiveField.FASTEST_LAP in fields) live.fastestLap?.let { parts += context.getString(R.string.f1_field_fastest_lap, it.code, it.time) }
        if (F1LiveField.RACE_CONTROL in fields) live.latestMessage?.message?.let { parts += it.lowercase().replaceFirstChar { c -> c.uppercase() } }
        return parts
    }

    /** [marked] with its marks in bold (RemoteViews keeps a StyleSpan; the cache and Smartspacer get the plain text). */
    fun bold(marked: F1Marked): CharSequence {
        if (marked.marks.isEmpty()) return marked.text
        val out = SpannableString(marked.text)
        for (r in marked.marks) out.setSpan(StyleSpan(Typeface.BOLD), r.first, r.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return out
    }

    /** The bold substrings of [text] (the followed drivers [bold] marked), in order. */
    fun boldParts(text: CharSequence): List<String> {
        if (text !is Spanned) return emptyList()
        return text.getSpans(0, text.length, StyleSpan::class.java)
            .filter { it.style == Typeface.BOLD }
            .sortedBy { text.getSpanStart(it) }
            .map { text.subSequence(text.getSpanStart(it), text.getSpanEnd(it)).toString() }
    }

    fun join(parts: List<CharSequence>, separator: String = SEPARATOR): CharSequence {
        if (parts.none { it is Spanned }) return parts.joinToString(separator)
        val out = SpannableStringBuilder()
        parts.forEachIndexed { i, p ->
            if (i > 0) out.append(separator)
            out.append(p)
        }
        return out
    }

    /** "1 VER 2 PIA 3 ANT · NOR P5" from a finished live state: the podium always, then your drivers off it. */
    fun resultLine(context: Context, podium: List<F1TopEntry>, followed: List<F1Car>): CharSequence {
        val parts = ArrayList<CharSequence>()
        if (podium.isNotEmpty()) parts += bold(F1Top.podiumLine(podium))
        followed.filter { f -> podium.none { it.number == f.number } }.take(MAX_FOLLOWED).forEach { car ->
            parts += if (car.retired || car.position == null) context.getString(R.string.f1_field_retired, car.code)
            else context.getString(R.string.f1_field_position, car.code, car.position)
        }
        return join(parts)
    }

    fun resultLine(context: Context, live: F1Live): CharSequence = resultLine(context, F1Top.podium(live), live.followed)

    /** The same from Jolpica's results, for when live timing wasn't followed. */
    fun resultLine(context: Context, results: F1Results, followCodes: (code: String, team: String?) -> Boolean): CharSequence {
        val podium = results.rows.filter { (it.position ?: 99) <= 3 }.sortedBy { it.position }
            .map { F1TopEntry(it.position!!, it.code, it.code, null, followCodes(it.code, it.team)) }
        val parts = ArrayList<CharSequence>()
        if (podium.isNotEmpty()) parts += bold(F1Top.podiumLine(podium))
        results.rows.filter { row -> podium.none { it.code == row.code } && followCodes(row.code, row.team) }.take(MAX_FOLLOWED).forEach { row ->
            parts += row.position?.let { context.getString(R.string.f1_field_position, row.code, it) } ?: context.getString(R.string.f1_field_retired, row.code)
        }
        return join(parts)
    }

    /** The live notification: flag, lap, leader, your drivers. */
    fun notificationLine(context: Context, live: F1Live): CharSequence =
        if (live.phase.isOver) {
            resultLine(context, live)
        } else {
            liveLine(context, live, setOf(F1LiveField.FLAGS, F1LiveField.LAP, F1LiveField.LEADER, F1LiveField.FOLLOWED))
        }
}
