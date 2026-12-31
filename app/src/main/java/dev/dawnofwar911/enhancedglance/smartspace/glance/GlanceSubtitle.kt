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

package dev.dawnofwar911.enhancedglance.smartspace.glance

/**
 * Enhanced Glance: a card's subtitle (or 2-row support line) as an ordered list of [Part]s, each
 * with a priority and an optional short form, so it can be fitted to the room it is drawn in by
 * dropping or shortening whole pieces ("1 h 6 min to work · dark till 8:05" → "1 h 6 min to
 * work"), never by cutting a word with "…".
 *
 * Pure Kotlin: the width of a text is measured by a function the caller passes in (a Paint's
 * measureText in the widget, a fixed width per character in tests). The wire form is
 * docs/LAUNCHER_API.md's `subtitleParts` / `supportParts`.
 */
object GlanceSubtitle {

    /** Between the parts: "1 h 6 min to work · dark till 8:05" (the same as [GlanceBold.SEPARATOR]). */
    const val SEPARATOR = " · "

    /** Kept whenever anything is: the point of the card ("1 h 6 min to work", "Snow from Fri 3 am"). */
    const val HIGH = 3

    /** Worth showing; dropped only after every [LOW] part. */
    const val MEDIUM = 2

    /** A detail that goes first when room is short ("dark till 8:05", an area). The wide panel usually repeats it. */
    const val LOW = 1

    /** A [GlancePreview] "Sample" label or a 2-row title's rest put in front: never dropped. */
    const val LEAD = 100

    /**
     * One piece of a subtitle. [short] is a shorter way to say the same ("1 h 6 min" for "1 h 6 min
     * to work"); null when there is none. A higher [priority] is kept longer.
     */
    data class Part(val text: String, val short: String? = null, val priority: Int = MEDIUM)

    /** A part, or null for a blank [text]; a [short] that is blank or no shorter is left out. */
    fun part(text: CharSequence?, short: CharSequence? = null, priority: Int = MEDIUM): Part? {
        val t = text?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val s = short?.toString()?.trim()?.takeIf { it.isNotEmpty() && it.length < t.length }
        return Part(t, s, priority)
    }

    /** The whole subtitle, every part in full: what `subtitle` carries when nothing needs fitting. */
    fun join(parts: List<Part>): String = parts.joinToString(SEPARATOR) { it.text }

    /**
     * What the card can be counted on to say, for the wide panel's dedupe ([GlanceWide.dedupe]):
     * the parts above [LOW] in full. A [LOW] part may be dropped from the card, so the panel keeps it.
     */
    fun shown(parts: List<Part>): String = parts.filter { it.priority > LOW }.joinToString(SEPARATOR) { it.text }

    /**
     * [parts] when they still describe [text] (their [join] is exactly it), else null. A source
     * that changes a card's subtitle after building it (NowPlaying adding the album, a preview's
     * "Sample") without updating its parts then just gets its plain subtitle.
     */
    fun partsFor(text: CharSequence?, parts: List<Part>?): List<Part>? {
        if (parts.isNullOrEmpty() || text == null) return null
        return parts.takeIf { join(it) == text.toString() }
    }

    /**
     * The subtitle that fits [maxWidth] (in the units [measure] returns), built only from whole
     * parts. [lead] is put in front of the parts and always kept (a 2-row card's title rest).
     *
     * The lowest-priority part goes first (the later one of equal priority): it is shortened when
     * it has a short form, else dropped. Then, with what is left fitting, parts dropped on the way
     * are tried again (highest priority first, short form when there is one) and shortened parts
     * are given their full text back where it still fits. The last part is never dropped when there
     * is no [lead]: if even its short form is too wide it is returned as it is (and the view's own
     * end-ellipsis is the last resort).
     */
    fun fit(parts: List<Part>, maxWidth: Float, measure: (String) -> Float, lead: String? = null): String =
        fitWith(parts, maxWidth, measure, lead, withLead = true)

    /**
     * [fit] with [lead] measured in front but left out of the result: the parts that fit after it.
     * For a launcher that puts the lead in front itself (a 2-row card's title rest before the subtitle).
     */
    fun fitAfter(parts: List<Part>, maxWidth: Float, measure: (String) -> Float, lead: String?): String =
        fitWith(parts, maxWidth, measure, lead, withLead = false)

    private fun fitWith(parts: List<Part>, maxWidth: Float, measure: (String) -> Float, lead: String?, withLead: Boolean): String {
        val head = lead?.trim()?.takeIf { it.isNotEmpty() }
        if (parts.isEmpty()) return if (withLead) head.orEmpty() else ""
        fun result(text: String): String =
            if (withLead || head == null) text else text.removePrefix(head).removePrefix(SEPARATOR)
        val n = parts.size
        val kept = BooleanArray(n) { true }
        val short = BooleanArray(n) { false }
        fun render(): String = buildList {
            head?.let { add(it) }
            for (i in 0 until n) if (kept[i]) add(if (short[i]) parts[i].short ?: parts[i].text else parts[i].text)
        }.joinToString(SEPARATOR)
        fun fits() = measure(render()) <= maxWidth
        // Lowest priority first; of equal priority, the later part first.
        val dropOrder = (0 until n).sortedWith(compareBy<Int>({ parts[it].priority }, { -it }))
        var dropped = false
        while (!fits()) {
            val i = dropOrder.firstOrNull { kept[it] } ?: break
            if (!short[i] && parts[i].short != null) {
                short[i] = true
                continue
            }
            if (head == null && kept.count { it } <= 1) break
            kept[i] = false
            dropped = true
        }
        if (!fits()) return result(render())
        // Put back what still fits: dropped parts (short form first), highest priority first ...
        if (dropped) {
            for (i in dropOrder.reversed()) {
                if (kept[i]) continue
                kept[i] = true
                short[i] = parts[i].short != null
                if (!fits()) {
                    kept[i] = false
                    short[i] = false
                }
            }
        }
        // ... and full text for shortened parts, highest priority first.
        for (i in dropOrder.reversed()) {
            if (!kept[i] || !short[i]) continue
            short[i] = false
            if (!fits()) short[i] = true
        }
        return result(render())
    }

    /**
     * A time without ":00" on the hour in the 12-hour clock ("3:00 am" → "3 am", "3:00 PM" →
     * "3 PM"); [text] as it is otherwise (24-hour "03:00" keeps its minutes, so it still reads as a time).
     */
    fun compactTime(text: String, minute: Int, h24: Boolean): String {
        if (h24 || minute != 0) return text
        return ZERO_MINUTES.replaceFirst(text, "")
    }

    /**
     * [text] without its am / pm marker (one of [markers], such as DateFormatSymbols.amPmStrings),
     * for a time whose half of the day is plain from the card ("dark till 8:05"); as it is when it
     * has none or nothing would be left.
     */
    fun withoutMarker(text: String, markers: List<String>): String {
        for (m in markers.filter { it.isNotBlank() }.sortedByDescending { it.length }) {
            val i = text.indexOf(m, ignoreCase = true)
            if (i < 0) continue
            val out = (text.substring(0, i) + text.substring(i + m.length)).trim { it.isWhitespace() || it == '\u202F' || it == '\u00A0' }
            return out.ifEmpty { text }
        }
        return text
    }

    // ":00" / ".00" (some locales) followed by a space, a narrow no-break space or the end.
    private val ZERO_MINUTES = Regex("[:.]00(?=[\\s\\u00A0\\u202F]|$)")
}
