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
 * Enhanced Glance: the wide layouts, used when the widget is at least [WIDE_MIN_WIDTH_DP] wide
 * (the unfolded inner screen of a Fold, a tablet). Narrow widgets (the cover screen) keep the
 * 1-row and 2-row cards exactly as they were. Pure Kotlin, so the choices are JVM-tested
 * (GlanceWideTest); GlanceWideViews draws them and GlanceRenderer wires them in.
 *
 * Three layouts, a setting (Appearance › Wide layout, [GlancePrefs.wideLayout]):
 * - [LAYOUT_CARD] "Wide card" (A): one card at a time, full width, its detail panel on the right;
 * - [LAYOUT_TILES] "Card + tiles" (B, the default): the card with a compact panel (60%) and the
 *   other cards as one-line tiles beside it (40%), always in one order ([tileOrder]);
 * - [LAYOUT_DASHBOARD] "Dashboard" (C): the wide card on top and 4 tiles under it, from
 *   [DASHBOARD_MIN_HEIGHT_DP] tall (3 rows); shorter, it is drawn as B.
 *
 * The launcher picks among the sized layouts by itself ([breakpoints]; RemoteViews with a
 * Map<SizeF, RemoteViews>, Android 12+), so folding and unfolding switches layout without an update,
 * and every size shows the same card in front (one GlancePager entry per widget).
 */
object GlanceWide {

    /** From this width (dp) the widget is drawn wide. A Fold's cover screen is ~410 dp, its inner screen ~860 dp. */
    const val WIDE_MIN_WIDTH_DP = 600f

    /** From this height (dp) the Dashboard layout has room for its row of tiles (about 3 home-screen rows). */
    const val DASHBOARD_MIN_HEIGHT_DP = 250f

    /** As GlanceRenderer.BOLD_MIN_HEIGHT_DP: the 2-row card from this height. */
    const val BOLD_MIN_HEIGHT_DP = 100f
    const val MIN_WIDTH_DP = 180f
    const val ONE_ROW_MIN_HEIGHT_DP = 40f

    const val LAYOUT_CARD = "card"
    const val LAYOUT_TILES = "tiles"
    const val LAYOUT_DASHBOARD = "dashboard"

    const val TILES_NEXT = "next"
    const val TILES_PINNED = "pinned"

    /** What one size of the widget is drawn as. */
    enum class Kind(val tiles: Int) {
        ONE_ROW(0),
        BOLD(0),
        WIDE_CARD(0),
        WIDE_TILES(3),
        DASHBOARD(4),
        ;

        val wide: Boolean get() = this == WIDE_CARD || this == WIDE_TILES || this == DASHBOARD
    }

    /** A known layout value, else the default. */
    fun layoutOf(value: String?): String = when (value) {
        LAYOUT_CARD, LAYOUT_TILES, LAYOUT_DASHBOARD -> value
        else -> LAYOUT_TILES
    }

    /** What a widget [width] x [height] dp is drawn as with the wide layout setting [layout]. */
    fun kindFor(width: Float, height: Float, layout: String): Kind = when {
        height < BOLD_MIN_HEIGHT_DP -> Kind.ONE_ROW
        width < WIDE_MIN_WIDTH_DP -> Kind.BOLD
        else -> when (layoutOf(layout)) {
            LAYOUT_CARD -> Kind.WIDE_CARD
            LAYOUT_DASHBOARD -> if (height >= DASHBOARD_MIN_HEIGHT_DP) Kind.DASHBOARD else Kind.WIDE_TILES
            else -> Kind.WIDE_TILES
        }
    }

    /** One entry of the widget's responsive layouts: from [width] x [height] dp it is drawn as [kind]. */
    data class Breakpoint(val width: Float, val height: Float, val kind: Kind)

    /**
     * The responsive layouts a widget's update carries. The launcher uses the largest one that fits
     * (AppWidgetHostView picks it without waking the app). The 1-row and 2-row cards are always
     * there; the wide ones only when one of the widget's [sizes] (OPTION_APPWIDGET_SIZES, width to
     * height in dp) is wide, or no size is known yet, since every layout in the map is sent on every
     * update. The Dashboard's taller entry only with that layout chosen.
     */
    fun breakpoints(layout: String, sizes: List<Pair<Float, Float>>): List<Breakpoint> {
        val list = mutableListOf(
            Breakpoint(MIN_WIDTH_DP, ONE_ROW_MIN_HEIGHT_DP, Kind.ONE_ROW),
            Breakpoint(MIN_WIDTH_DP, BOLD_MIN_HEIGHT_DP, Kind.BOLD),
        )
        val known = sizes.filter { it.first >= 1f && it.second >= 1f }
        val wide = known.isEmpty() || known.any { it.first >= WIDE_MIN_WIDTH_DP }
        if (!wide) return list
        val chosen = layoutOf(layout)
        list += Breakpoint(WIDE_MIN_WIDTH_DP, BOLD_MIN_HEIGHT_DP, kindFor(WIDE_MIN_WIDTH_DP, BOLD_MIN_HEIGHT_DP, chosen))
        if (chosen == LAYOUT_DASHBOARD) list += Breakpoint(WIDE_MIN_WIDTH_DP, DASHBOARD_MIN_HEIGHT_DP, Kind.DASHBOARD)
        return list
    }

    /** Layout B: the card's share of the width (layout weights 3 : 2, glance_page_tiles.xml; Origami's DEFAULT_TILES_SHARE). */
    const val TILES_HERO_SHARE = 3f / 5f

    /** Layout C: the card's share of the height (layout weights 5 : 3, glance_page_dash.xml; Origami's DEFAULT_DASHBOARD_SHARE). */
    const val DASHBOARD_HERO_SHARE = 5f / 8f

    /** "Tile plates" with the plate setting off: the tiles' plate at this share (percent) of the plate opacity. */
    const val SOFT_PLATE_SHARE_PERCENT = 60

    /**
     * The size of the card's side of a widget [width] x [height] dp drawn as [kind], with [gap] dp
     * between the card and the tiles (Stack swipe sizes its cards to it).
     */
    fun heroSize(kind: Kind, width: Float, height: Float, gap: Float): Pair<Float, Float> = when (kind) {
        Kind.WIDE_TILES -> (width - gap) * TILES_HERO_SHARE to height
        Kind.DASHBOARD -> width to (height - gap) * DASHBOARD_HERO_SHARE
        else -> width to height
    }

    /**
     * The one order the tiles list the cards in, as indices into the pages: page order, or with
     * [TILES_PINNED] the cards whose source ([sources], one per page) is in [pinned] first (in page
     * order), then the rest in page order. It doesn't depend on the card in front, so paging never
     * reshuffles the tiles; it changes only when the cards do (2 Jan 2027 recording: the wide Glance
     * felt like two widgets when the list rotated with every swipe).
     */
    fun tileOrder(sources: List<String>, mode: String, pinned: Set<String>): List<Int> {
        val all = sources.indices.toList()
        if (mode != TILES_PINNED || pinned.isEmpty()) return all
        return all.filter { sources[it] in pinned } + all.filter { sources[it] !in pinned }
    }

    /**
     * Which cards fill the tiles, as indices into the pages, for the card at [current] in front:
     * [tileOrder] without the card in front, the first [count]. No card shows twice.
     */
    fun tiles(sources: List<String>, current: Int, count: Int, mode: String, pinned: Set<String>): List<Int> {
        val n = sources.size
        if (n <= 1 || count <= 0) return emptyList()
        val front = current.coerceIn(0, n - 1)
        return tileOrder(sources, mode, pinned).filter { it != front }.take(count)
    }

    // -----------------------------------------------------------------------------------------
    // Detail panels: what a card shows on the right of the wide card. A source attaches one to
    // its card (SmartspaceTarget.wide); the panel is plain data, drawn by GlanceWideViews.

    /** A card's detail panel. [capped] keeps it to what fits. */
    sealed class Detail {
        /** A list: agenda, timers, tasks, standings, birthdays… */
        data class Rows(val rows: List<Row>, val caption: String? = null) : Detail()

        /** Side-by-side figures: drive / arrive, money / time / weather, countdown days… */
        data class Stats(
            val stats: List<Stat>,
            val caption: String? = null,
            /** Small pills under the figures (terminal, gate, belt). */
            val chips: List<String> = emptyList(),
            /** Figures on tonal boxes (countdowns) rather than plain columns. */
            val boxed: Boolean = false,
        ) : Detail()

        /**
         * The next hours' forecast. [caption]: a line above the hours (today's conditions and
         * range), left out on a wide Glance too short for it (GlanceWideWire.targetWide).
         */
        data class Hourly(val hours: List<Hour>, val caption: String? = null) : Detail()

        /** A row of steps with the current one marked (a parcel's progress). */
        data class Steps(val steps: List<String>, val current: Int, val caption: String? = null) : Detail()

        /** A few lines of text (a warning's area, who posted a card, a notice). */
        data class Note(val title: String?, val body: String?, val chips: List<String> = emptyList()) : Detail()

        /** A chart (prices, carbon, rain, UV, golden hour, the battery's ring): see GlanceWideCharts. */
        data class Chart(
            val chart: ChartData,
            val caption: String? = null,
            /** Figures beside or under the chart. */
            val stats: List<Stat> = emptyList(),
        ) : Detail()
    }

    /**
     * One list row. [lead] is a time or a position ("10:00", "1"); [stripe] a colour bar before the
     * text (a calendar's or a team's colour, ARGB); [trailing] the value at the end ("4:32", "Today",
     * "+1.2"), or a countdown ticking to [endsAt] (wall-clock millis) when that is set; [fraction]
     * (0..1) a small level bar (pollen); [accent] marks the row (the next event, your driver).
     */
    data class Row(
        val title: String,
        val sub: String? = null,
        val lead: String? = null,
        val trailing: String? = null,
        val stripe: Int? = null,
        val accent: Boolean = false,
        val trailingAccent: Boolean = false,
        val endsAt: Long? = null,
        val fraction: Float? = null,
        /** A checkbox before the text (tasks). */
        val check: Boolean = false,
    )

    /** One figure: a small [label] over a big [value], a [sub] line under it. */
    data class Stat(val value: String, val label: String? = null, val sub: String? = null, val accent: Boolean = false)

    /** One hour of the forecast: "10:00", a weather icon (a drawable resource), "8°", "60%" (rain, optional). */
    data class Hour(val label: String, val icon: Int, val temp: String, val extra: String? = null, val now: Boolean = false)

    /**
     * A chart's data, drawn by GlanceWideCharts with framework views (bars, a scale, a timeline);
     * only [ChartKind.RING] is a small bitmap, cached by [key] (which changes when the data does).
     * [values] are the bars in order; [highlight] marks a range of them (the cheapest window);
     * [marker] is "now"; [labels] go under the chart at those indices (evenly spaced from 0, see
     * GlanceWideChartModel.groups). [kind] picks how it is drawn.
     */
    data class ChartData(
        val kind: ChartKind,
        val values: List<Float>,
        val labels: Map<Int, String> = emptyMap(),
        val highlight: IntRange? = null,
        val marker: Int? = null,
        /** Colour levels for bars ([ChartKind.LEVEL_BARS]): at or under [low] green, from [high] red. */
        val low: Float? = null,
        val high: Float? = null,
        /** The range drawn: the bars' baseline and top (top: a little over the highest when null), the scale's ends. */
        val min: Float = 0f,
        val max: Float? = null,
    ) {
        val key: String get() = "$kind|$values|$labels|$highlight|$marker|$low|$high|$min|$max"
    }

    /**
     * How a chart is drawn. [LEVEL_BARS]: bars coloured by [ChartData.low] / [ChartData.high]
     * (prices, carbon); [BARS]: bars, coloured when above zero (rain); [SCALE]: a banded scale with
     * the value marked (UV); [ARC]: the day from sunrise to sunset with golden hour and now marked
     * (values: golden hour's start and now, as fractions of the day); [RING]: a ring filled to
     * values[0] percent (the battery), its figures beside it.
     */
    enum class ChartKind { LEVEL_BARS, BARS, SCALE, ARC, RING }

    /** The most rows / figures / hours a panel shows in each layout (rows with a second line: at most [ROWS_WITH_SUB]). */
    data class Room(val rows: Int, val stats: Int, val hours: Int, val chips: Int, val bars: Int, val chartStats: Int)

    /** Full: 48 bars (a day of half hours) with two figures above them; compact: 24 bars, no figures. */
    val ROOM_FULL = Room(rows = 5, stats = 4, hours = 7, chips = 3, bars = 48, chartStats = 2)
    val ROOM_COMPACT = Room(rows = 4, stats = 3, hours = 4, chips = 2, bars = 24, chartStats = 0)

    /**
     * The most rows a source puts in a panel (the contract's limit, glance-wide v1 section 4.4):
     * each layout then shows as many as its room holds, so a tall Glance isn't left half empty.
     */
    const val MAX_PANEL_ROWS = 8

    /** Two-line rows take twice the height: a 2-row widget (~200 dp) has room for three. */
    const val ROWS_WITH_SUB = 3

    // -----------------------------------------------------------------------------------------
    // The panel is for more than the card says: anything the card's own title or subtitle
    // already shows is left out of it (the wide widget and Origami's wide Glance alike).

    /**
     * Text as compared for repeats: accents, case and punctuation dropped, words kept, so
     * "Yellow warning · Snow" and "yellow warning snow" are the same.
     */
    fun normalised(text: CharSequence?): String =
        java.text.Normalizer.normalize(text?.toString().orEmpty(), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .lowercase(java.util.Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()

    /**
     * True when [line] says nothing the card doesn't: equal to, or inside (whole words), one of the
     * card's own texts in [shown] (its title, subtitle, headline, support line) or all of them in a row.
     */
    fun repeats(line: CharSequence?, shown: List<CharSequence?>): Boolean {
        val needle = normalised(line)
        if (needle.isEmpty()) return false
        val hay = shown.map { normalised(it) }.filter { it.isNotEmpty() }
        if (hay.isEmpty()) return false
        return (hay + hay.joinToString(" ")).any { " $it ".contains(" $needle ") }
    }

    /** Below this many characters (normalised), a figure only counts as a repeat when its label does too ("3" could be anything). */
    private const val SHORT_VALUE = 3

    /**
     * [detail] without the lines that repeat what the card itself shows ([shown]: its title and
     * subtitle, and its 2-row headline and support line when a source sets them; see [repeats]): a
     * caption, a row whose every text does, a figure whose value (and line under it) does, a chip,
     * a note's title or body. Forecast hours, steps and a chart's bars are series and are kept.
     * Null when nothing new is left, so the panel is left out and the card fills its space.
     */
    fun dedupe(detail: Detail?, shown: List<CharSequence?>): Detail? {
        if (detail == null) return null
        if (shown.all { normalised(it).isEmpty() }) return detail
        fun rep(s: CharSequence?) = repeats(s, shown)
        fun nothingNew(s: CharSequence?) = s.isNullOrBlank() || rep(s)
        fun caption(c: String?) = c?.takeUnless { rep(it) }
        fun stats(list: List<Stat>) = list.filterNot { st ->
            val valueRepeats = rep(st.value) && (normalised(st.value).length >= SHORT_VALUE || nothingNew(st.label))
            valueRepeats && nothingNew(st.sub)
        }
        fun chips(list: List<String>) = list.filterNot { rep(it) }
        return when (detail) {
            is Detail.Rows -> detail.copy(
                rows = detail.rows.filterNot { r -> rep(r.title) && nothingNew(r.sub) && nothingNew(r.lead) && nothingNew(r.trailing) },
                caption = caption(detail.caption),
            ).takeIf { it.rows.isNotEmpty() }
            is Detail.Stats -> detail.copy(stats = stats(detail.stats), chips = chips(detail.chips), caption = caption(detail.caption))
                .takeIf { it.stats.isNotEmpty() }
            // The hours are a series and stay; a caption the card already says goes.
            is Detail.Hourly -> if (detail.caption != null && rep(detail.caption)) detail.copy(caption = null) else detail
            is Detail.Steps -> detail.copy(caption = caption(detail.caption))
            is Detail.Note -> detail.copy(
                title = detail.title?.takeUnless { rep(it) },
                body = detail.body?.takeUnless { rep(it) },
                chips = chips(detail.chips),
            ).takeIf { !it.title.isNullOrBlank() || !it.body.isNullOrBlank() }
            is Detail.Chart -> detail.copy(stats = stats(detail.stats), caption = caption(detail.caption))
        }
    }

    /** [dedupe] for a card that shows only a [title] and a [subtitle]. */
    fun dedupe(detail: Detail?, title: CharSequence?, subtitle: CharSequence?): Detail? = dedupe(detail, listOf(title, subtitle))

    /** [detail] cut down to what [room] holds; null when nothing is left to show. */
    fun capped(detail: Detail?, room: Room): Detail? = when (detail) {
        null -> null
        is Detail.Rows -> {
            val max = if (detail.rows.any { !it.sub.isNullOrEmpty() }) minOf(room.rows, ROWS_WITH_SUB) else room.rows
            detail.copy(rows = detail.rows.take(max)).takeIf { it.rows.isNotEmpty() }
        }
        is Detail.Stats -> detail.copy(stats = detail.stats.take(room.stats), chips = detail.chips.take(room.chips))
            .takeIf { it.stats.isNotEmpty() }
        is Detail.Hourly -> detail.copy(hours = detail.hours.take(room.hours)).takeIf { it.hours.size >= 2 }
        is Detail.Steps -> detail.takeIf { it.steps.size >= 2 }
        is Detail.Note -> detail.copy(chips = detail.chips.take(room.chips))
            .takeIf { !it.title.isNullOrBlank() || !it.body.isNullOrBlank() }
        is Detail.Chart -> when (detail.chart.kind) {
            // The ring's figures sit beside it, as many as a row of figures holds less the ring.
            ChartKind.RING -> detail.copy(stats = detail.stats.take(room.stats - 1)).takeIf { it.chart.values.isNotEmpty() }
            ChartKind.SCALE -> detail.copy(stats = detail.stats.take(room.chartStats)).takeIf { it.chart.values.isNotEmpty() }
            else -> detail.copy(chart = GlanceWideChartModel.capped(detail.chart, room.bars), stats = detail.stats.take(room.chartStats))
                .takeIf { it.chart.values.size >= 2 }
        }
    }
}
