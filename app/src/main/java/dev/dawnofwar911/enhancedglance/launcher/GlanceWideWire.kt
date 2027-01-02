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

package dev.dawnofwar911.enhancedglance.launcher

import dev.dawnofwar911.core.protocol.GlanceWide as Wire
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWideChartModel

/**
 * glance-wide v1 (Origami docs/contracts/glance-wide-v1.md; keys in origami-core
 * [dev.dawnofwar911.core.protocol.GlanceWide]): the launcher tells this app the space it draws the
 * cards in (setHostSpace, launcher API v2) and this app answers, in getTargets, with WHAT to show
 * there: the wide layout per surface (the widget's own A / B / C setting and tiles choice) and each
 * card's detail panel. The launcher decides WHERE and HOW BIG and draws it with its own views.
 *
 * Pure Kotlin: the wire is plain maps (String keys; Int / Long / Float / Boolean / String values,
 * FloatArray / IntArray, lists and nested maps), turned into Bundles by [GlanceWideBundles] and into
 * JSON by the tests, which check it against origami-core's shared fixtures (GlanceWideFixturesTest).
 */
object GlanceWideWire {

    /** One screen the launcher has seen (section 2.2's surface Bundle; only what this app uses). */
    data class Surface(
        val surface: String,
        val active: Boolean,
        val widthDp: Float,
        val heightDp: Float,
        val rows: Int,
        val columns: Int,
        val posture: String,
        val fontScale: Float,
    )

    /** The last setHostSpace of a launcher. */
    data class HostSpace(
        val version: Int,
        val host: String?,
        val hosting: Boolean,
        val wideAllowed: Boolean,
        val generation: Long,
        val surfaces: List<Surface>,
    )

    /** The wide settings this app decides WHAT with (Appearance › Wide screens). */
    data class Settings(val layout: String, val tileMode: String, val pinned: Set<String>)

    /** The layout this app wants on one surface (section 4.1's layout Bundle). */
    data class Layout(
        val surface: String,
        val layout: String,
        val forWidthDp: Float,
        val forHeightDp: Float,
        val tileCount: Int,
        val tileMode: String,
        val heroShare: Float?,
        val room: GlanceWide.Room,
        /** The surface's font scale (not sent: [fitWidth] measures with it). */
        val fontScale: Float = 1f,
    )

    /**
     * A card as the payload needs it. [shown] is what the card itself says (its header's title and
     * subtitle, its 2-row headline and support when set), which its panel leaves out ([GlanceWide.dedupe]).
     * [face] is what the host draws of the card beside its panel ([fitWidth]).
     */
    data class Card(
        val id: String,
        val source: String,
        val detail: GlanceWide.Detail?,
        val shown: List<CharSequence?> = emptyList(),
        val face: Face? = null,
    )

    /**
     * What the host draws in the card's box: its [headline] (the 2-row headline, else the header's
     * title), the [eyebrow] over it, and the [visuals] at its end (team crests, art; [bold]: the card
     * has a 2-row look, so the host draws the bold block on a tall enough Glance).
     */
    data class Face(val headline: CharSequence?, val eyebrow: CharSequence?, val visuals: Int, val bold: Boolean)

    /** The width (dp) [text] takes at [sp] (font scale included), [bold] or not. */
    fun interface TextWidth {
        fun dp(text: CharSequence, sp: Float, bold: Boolean): Float
    }

    // -----------------------------------------------------------------------------------------
    // Host space

    /** A number of any type (the host may send int, long, float or double); anything else is absent. */
    private fun num(value: Any?): Number? = value as? Number

    private fun bool(value: Any?): Boolean = value as? Boolean ?: false

    /**
     * The space a launcher sent (section 2.2), or null when it isn't one: no version, or no surfaces
     * list. A later contract version keeps the v1 keys' meaning, so it is read the same way. A
     * surface without a name or a size is skipped; at most [Wire.MAX_SURFACES].
     */
    fun parseSpace(map: Map<String, Any?>): HostSpace? {
        val version = num(map[Wire.KEY_VERSION])?.toInt() ?: return null
        if (version < Wire.VERSION) return null
        val surfaces = (map[Wire.KEY_SURFACES] as? List<*>)?.mapNotNull { s ->
            @Suppress("UNCHECKED_CAST")
            val m = s as? Map<String, Any?> ?: return@mapNotNull null
            val name = m[Wire.KEY_SURFACE] as? String ?: return@mapNotNull null
            val w = num(m[Wire.KEY_WIDTH_DP])?.toFloat() ?: return@mapNotNull null
            val h = num(m[Wire.KEY_HEIGHT_DP])?.toFloat() ?: return@mapNotNull null
            Surface(
                surface = name,
                active = bool(m[Wire.KEY_ACTIVE]),
                widthDp = w,
                heightDp = h,
                rows = num(m[Wire.KEY_ROWS])?.toInt() ?: 0,
                columns = num(m[Wire.KEY_COLUMNS])?.toInt() ?: 0,
                posture = m[Wire.KEY_POSTURE] as? String ?: Wire.POSTURE_UNKNOWN,
                fontScale = num(m[Wire.KEY_FONT_SCALE])?.toFloat() ?: 1f,
            )
        }?.take(Wire.MAX_SURFACES) ?: emptyList()
        return HostSpace(
            version = version,
            host = map[Wire.KEY_HOST] as? String,
            hosting = bool(map[Wire.KEY_HOSTING]),
            wideAllowed = bool(map[Wire.KEY_WIDE_ALLOWED]),
            generation = num(map[Wire.KEY_SPACE_GENERATION])?.toLong() ?: 0L,
            surfaces = surfaces,
        )
    }

    // -----------------------------------------------------------------------------------------
    // Layouts (WHAT, per surface)

    /**
     * What a surface [width] x [height] dp is drawn as with the wide layout setting [layout], or
     * null when it is too narrow to be wide ([GlanceWide.WIDE_MIN_WIDTH_DP]). The widget's own
     * [GlanceWide.kindFor], except that a launcher's 1-row Glance (under the widget's 2-row
     * height) is still wide: the launcher sized it, and Origami's fixtures draw A on a 1-row Glance.
     */
    fun hostKind(width: Float, height: Float, layout: String): GlanceWide.Kind? {
        if (width < Wire.MIN_WIDTH_DP) return null
        return GlanceWide.kindFor(width, maxOf(height, GlanceWide.BOLD_MIN_HEIGHT_DP), layout).takeIf { it.wide }
    }

    /** The wire name of a wide kind. */
    fun layoutName(kind: GlanceWide.Kind): String = when (kind) {
        GlanceWide.Kind.WIDE_CARD -> Wire.LAYOUT_CARD
        GlanceWide.Kind.DASHBOARD -> Wire.LAYOUT_DASHBOARD
        else -> Wire.LAYOUT_TILES
    }

    /** The detail panel's room in each layout when the size isn't known: B is compact beside its tiles, A and C full. */
    fun roomFor(kind: GlanceWide.Kind): GlanceWide.Room =
        if (kind == GlanceWide.Kind.WIDE_TILES) GlanceWide.ROOM_COMPACT else GlanceWide.ROOM_FULL

    /** The gap the host keeps between the card, its panel and the tiles (section 5.3). */
    const val HOST_GAP_DP = 12f

    /** The card's share of the hero in A and C, and in B's hero (section 5.3: card 50 % | panel; B 55 % | 45 %). */
    private const val PANEL_SHARE_CARD = 0.5f
    private const val PANEL_SHARE_TILES = 0.45f

    /** What one panel item takes on the host (Origami's sizes at font scale 1), for [roomFor]. */
    const val ROW_DP = 26f
    const val CAPTION_DP = 18f
    const val HOUR_DP = 44f
    const val STAT_DP = 68f
    const val CHIP_DP = 80f
    const val BAR_DP = 4f

    /** A panel needs this much height for figures above its chart, or a caption above the hours. */
    const val TALL_PANEL_DP = 120f

    /** B's tiles are stacked beside the hero: one tile needs about this much height (two lines on a plate). */
    const val TILE_DP = 40f

    /**
     * The size of the detail panel (width to height, dp) of a [kind] layout drawn [width] x
     * [height] dp, as the host lays it out (section 5.3): A the card's half of the width; B 45 % of
     * the hero's [GlanceWide.TILES_HERO_SHARE] of the width; C half the width of the hero's
     * [GlanceWide.DASHBOARD_HERO_SHARE] of the height.
     */
    fun panelSize(kind: GlanceWide.Kind, width: Float, height: Float): Pair<Float, Float> = when (kind) {
        GlanceWide.Kind.WIDE_TILES -> {
            val hero = (width - HOST_GAP_DP) * GlanceWide.TILES_HERO_SHARE
            (hero - HOST_GAP_DP) * PANEL_SHARE_TILES to height
        }
        GlanceWide.Kind.DASHBOARD -> (width - HOST_GAP_DP) * PANEL_SHARE_CARD to (height - HOST_GAP_DP) * GlanceWide.DASHBOARD_HERO_SHARE
        else -> (width - HOST_GAP_DP) * PANEL_SHARE_CARD to height
    }

    /**
     * The detail panel's room for a [kind] layout on a surface [width] x [height] dp at
     * [fontScale]: as many hours, figures, chips and bars as the panel's width holds, and as many
     * rows as its height holds (never fewer than [roomFor]'s: the host shows only the rows that
     * fit, whole). Figures above a chart only on a panel [TALL_PANEL_DP] tall. So a full-width
     * Glance fills its width (9 forecast hours in A at 830 dp rather than 7) and a tall one its
     * height (8 rows rather than 4 or 5).
     */
    fun roomFor(kind: GlanceWide.Kind, width: Float, height: Float, fontScale: Float = 1f): GlanceWide.Room {
        val base = roomFor(kind)
        if (width <= 0f || height <= 0f) return base
        val scale = fontScale.takeIf { it > 0f } ?: 1f
        val (w, h) = panelSize(kind, width, height)
        fun fit(space: Float, each: Float) = (space / (each * scale)).toInt()
        val stats = fit(w, STAT_DP).coerceIn(1, Wire.MAX_STATS)
        return GlanceWide.Room(
            rows = fit(h - CAPTION_DP * scale, ROW_DP).coerceIn(base.rows, Wire.MAX_ROWS),
            stats = stats,
            hours = fit(w, HOUR_DP).coerceIn(2, Wire.MAX_HOURS),
            chips = fit(w, CHIP_DP).coerceIn(1, Wire.MAX_CHIPS),
            bars = (w / BAR_DP).toInt().coerceIn(12, Wire.MAX_BARS),
            chartStats = if (h >= TALL_PANEL_DP * scale) minOf(2, stats) else 0,
        )
    }

    /**
     * The tiles a [kind] layout [height] dp tall shows: B stacks them beside the hero, so a short
     * (1-row) Glance gets as many as fit ([TILE_DP] each, at least 1, at most 3) rather than three
     * slivers; A none; C its row of 4.
     */
    fun tileCountFor(kind: GlanceWide.Kind, height: Float, fontScale: Float = 1f): Int {
        if (kind != GlanceWide.Kind.WIDE_TILES || height <= 0f) return kind.tiles
        val scale = fontScale.takeIf { it > 0f } ?: 1f
        val each = TILE_DP * scale + HOST_GAP_DP / 2
        return ((height + HOST_GAP_DP / 2) / each).toInt().coerceIn(1, kind.tiles)
    }

    /**
     * The layouts this app wants for [space] (empty: no wide payload): only while the launcher
     * allows wide, for each inner or main surface at least [Wire.MIN_WIDTH_DP] wide, active or not
     * (the inner screen's layout is ready before an unfold; the cover is never wide).
     */
    fun layouts(space: HostSpace?, settings: Settings): List<Layout> {
        if (space == null || !space.wideAllowed) return emptyList()
        val tileMode = if (settings.tileMode == Wire.TILES_PINNED) Wire.TILES_PINNED else Wire.TILES_NEXT
        return space.surfaces
            .filter { it.surface == Wire.SURFACE_INNER || it.surface == Wire.SURFACE_MAIN }
            .distinctBy { it.surface }
            .mapNotNull { s ->
                val kind = hostKind(s.widthDp, s.heightDp, settings.layout) ?: return@mapNotNull null
                Layout(
                    surface = s.surface,
                    layout = layoutName(kind),
                    forWidthDp = s.widthDp,
                    forHeightDp = s.heightDp,
                    tileCount = tileCountFor(kind, s.heightDp, s.fontScale),
                    tileMode = tileMode,
                    heroShare = when (kind) {
                        GlanceWide.Kind.WIDE_TILES -> GlanceWide.TILES_HERO_SHARE
                        GlanceWide.Kind.DASHBOARD -> GlanceWide.DASHBOARD_HERO_SHARE
                        else -> null
                    },
                    room = roomFor(kind, s.widthDp, s.heightDp, s.fontScale),
                    fontScale = s.fontScale.takeIf { it > 0f } ?: 1f,
                )
            }
            .take(Wire.MAX_SURFACES)
    }

    /** The feed-level wide map (section 4.1) for [layouts], or null when there are none. */
    fun feedWide(space: HostSpace, layouts: List<Layout>): Map<String, Any>? {
        if (layouts.isEmpty()) return null
        return mapOf(
            Wire.KEY_VERSION to Wire.VERSION,
            Wire.KEY_SPACE_GENERATION to space.generation,
            Wire.KEY_LAYOUTS to layouts.map { layoutMap(it) },
        )
    }

    fun layoutMap(l: Layout): Map<String, Any> = buildMap {
        put(Wire.KEY_SURFACE, l.surface)
        put(Wire.KEY_LAYOUT, l.layout)
        put(Wire.KEY_FOR_WIDTH_DP, l.forWidthDp)
        put(Wire.KEY_FOR_HEIGHT_DP, l.forHeightDp)
        put(Wire.KEY_TILE_COUNT, l.tileCount)
        put(Wire.KEY_TILE_MODE, l.tileMode)
        l.heroShare?.let { put(Wire.KEY_HERO_SHARE, it) }
        put(
            Wire.KEY_ROOM,
            mapOf(
                Wire.ROOM_ROWS to l.room.rows,
                Wire.ROOM_STATS to l.room.stats,
                Wire.ROOM_HOURS to l.room.hours,
                Wire.ROOM_CHIPS to l.room.chips,
                Wire.ROOM_BARS to l.room.bars,
                Wire.ROOM_CHART_STATS to l.room.chartStats,
            ),
        )
    }

    // -----------------------------------------------------------------------------------------
    // Per card (section 4.2)

    /**
     * A card's wide map: its panel (informational), its detail panel, pinned when its source is
     * pinned, and the [tileIds] the tiles show while it is in front (the same list on every card,
     * [tileIds]). Null when it has none of them (the host then draws the card alone).
     * [hourIcon] turns a forecast hour's drawable into an Icon (or null); [hourIconName] gives the
     * drawable's symbolic name. With [measure], a panel that would squeeze the card or its own
     * figures is left out or cut down ([fitWidth]).
     */
    fun targetWide(
        card: Card,
        settings: Settings,
        hourIcon: (Int) -> Any? = { null },
        hourIconName: (Int) -> String? = { null },
        layouts: List<Layout> = emptyList(),
        tileIds: List<String> = emptyList(),
        measure: TextWidth? = null,
    ): Map<String, Any>? {
        // The panel is for more than the card says: what its title or subtitle shows is left out.
        val shown = fitWidth(fitHeight(GlanceWide.dedupe(card.detail, card.shown), layouts), card.face, layouts, measure)
        val detail = shown?.let { encodeDetail(it, hourIcon, hourIconName) }
        val pinned = card.source.isNotEmpty() && card.source in settings.pinned
        if (detail == null && !pinned && tileIds.isEmpty()) return null
        return buildMap {
            if (detail != null) {
                put(Wire.KEY_DETAIL, detail)
                put(Wire.KEY_PANEL, panelName(card.source, shown!!))
            }
            if (pinned) put(Wire.KEY_PINNED, true)
            if (tileIds.isNotEmpty()) put(Wire.KEY_TILE_IDS, tileIds)
        }
    }

    /**
     * The tiles' one list for every card (section 4.2 `tileIds`, which wins over `tileMode`): the
     * cards' ids in [GlanceWide.tileOrder], at most [Wire.MAX_TILE_IDS]. The host skips the card in
     * front, so the other cards keep one order while paging instead of rotating with the card in
     * front (the `next` fill). Empty when no layout has tiles.
     */
    fun tileIds(cards: List<Card>, settings: Settings, layouts: List<Layout>): List<String> {
        if (layouts.none { it.tileCount > 0 } || cards.size <= 1) return emptyList()
        return GlanceWide.tileOrder(cards.map { it.source }, settings.tileMode, settings.pinned)
            .map { cards[it].id }
            .distinct()
            .take(Wire.MAX_TILE_IDS)
    }

    /**
     * [detail] with what a short panel has no height for left out: the forecast's caption when
     * any of [layouts] has a panel under [TALL_PANEL_DP] (a 1-row Glance: the hours alone fill it).
     */
    fun fitHeight(detail: GlanceWide.Detail?, layouts: List<Layout>): GlanceWide.Detail? {
        if (detail !is GlanceWide.Detail.Hourly || detail.caption == null || layouts.isEmpty()) return detail
        val short = layouts.any { l -> panelSize(kindOf(l.layout), l.forWidthDp, l.forHeightDp).second < TALL_PANEL_DP }
        return if (short) detail.copy(caption = null) else detail
    }

    // -----------------------------------------------------------------------------------------
    // Nothing in the card's box or the panel's figures is cut (origami-core DESIGN.md: labels never
    // truncate). The host's sizes at font scale 1 (Origami GlanceWideModel.geometry, GlanceWideSpace,
    // GlanceWideViews, fold_glance_bold_dimens.xml):

    /** The card's share of the hero beside a panel: B 55 %, A and C half. */
    private const val CARD_SHARE_TILES = 0.55f
    private const val CARD_SHARE = 0.5f

    /** The card's text inset, both sides together (the bold plate's 20 dp each side). */
    const val CARD_PADDING_DP = 40f

    /** A visual at the card's end (64 dp), the gap before the first (16 dp) and between two (8 dp). */
    const val VISUAL_DP = 64f
    const val VISUAL_GAP_DP = 16f
    const val VISUAL_PAIR_GAP_DP = 8f

    /** The card's headline at its smallest: the bold block's 24 sp, the 1-row title's 16 sp. */
    const val HEADLINE_MIN_SP = 24f
    const val TITLE_MIN_SP = 16f

    /** The eyebrow (14 sp) and its icon with its gap (16 + 6 dp). */
    const val EYEBROW_SP = 14f
    const val EYEBROW_ICON_DP = 22f

    /** The host draws the bold block from this hero height (GlanceWideSpace.BOLD_MIN_HERO_DP). */
    const val BOLD_MIN_HERO_DP = 80f

    /** A figure's value (22 sp bold) and its label and line under it (12 sp), x the panel's text scale; 8 dp between figures. */
    const val STAT_VALUE_SP = 22f
    const val STAT_LINE_SP = 12f
    const val STAT_GAP_DP = 8f

    /** A boxed figure's plate insets, both sides together. */
    const val STAT_BOX_PADDING_DP = 24f

    /** The panel's text scale: 1.0 up to 88 dp tall, 1.4 from 236 dp (GlanceWideSpace.panelScale). */
    fun panelScale(heightDp: Float): Float {
        if (heightDp.isNaN() || heightDp <= 88f) return 1f
        val t = ((heightDp - 88f) / (236f - 88f)).coerceIn(0f, 1f)
        return (Math.round((1f + t * 0.4f) / 0.05f) * 0.05f).coerceIn(1f, 1.4f)
    }

    /** Text is measured with this much to spare (the host's font can run a little wider). */
    const val FIT_SLACK = 1.05f

    /** The hero of a [kind] layout [width] x [height] dp, as the host lays it out (width to height). */
    fun heroSize(kind: GlanceWide.Kind, width: Float, height: Float): Pair<Float, Float> = when (kind) {
        GlanceWide.Kind.WIDE_TILES -> (width - HOST_GAP_DP) * GlanceWide.TILES_HERO_SHARE to height
        GlanceWide.Kind.DASHBOARD -> width to (height - HOST_GAP_DP) * GlanceWide.DASHBOARD_HERO_SHARE
        else -> width to height
    }

    /** The card's box width in a [kind] layout [width] dp wide: its share of the hero beside a [panel], else the whole hero. */
    fun cardWidth(kind: GlanceWide.Kind, width: Float, height: Float, panel: Boolean): Float {
        val hero = heroSize(kind, width, height).first
        if (!panel) return hero
        return hero * if (kind == GlanceWide.Kind.WIDE_TILES) CARD_SHARE_TILES else CARD_SHARE
    }

    /**
     * Whether the card's [face] fits whole in a box [cardWidth] dp wide and [heroHeight] tall: its
     * headline on one line at its smallest size (the bold block's on a hero [BOLD_MIN_HERO_DP] tall,
     * else the 1-row title's) and its eyebrow, each beside the visuals at its end.
     */
    fun cardFits(face: Face, cardWidth: Float, heroHeight: Float, fontScale: Float, measure: TextWidth): Boolean {
        val v = face.visuals.coerceIn(0, 2)
        val visuals = if (v == 0) 0f else VISUAL_GAP_DP + VISUAL_DP * v + if (v == 2) VISUAL_PAIR_GAP_DP else 0f
        val room = cardWidth - CARD_PADDING_DP - visuals
        val bold = face.bold && heroHeight >= BOLD_MIN_HERO_DP
        fun fits(text: CharSequence?, sp: Float, extra: Float = 0f) =
            text.isNullOrBlank() || measure.dp(text, sp * fontScale, false) * FIT_SLACK + extra <= room
        return fits(face.headline, if (bold) HEADLINE_MIN_SP else TITLE_MIN_SP) &&
            (!bold || fits(face.eyebrow, EYEBROW_SP, EYEBROW_ICON_DP))
    }

    /**
     * Whether a row of [stats] fits whole, side by side, across a panel [panelWidth] x [panelHeight]
     * dp ([boxed]: each on its plate): every value, label and line under it in its column at the
     * panel's text scale.
     */
    fun statsFit(stats: List<GlanceWide.Stat>, boxed: Boolean, panelWidth: Float, panelHeight: Float, fontScale: Float, measure: TextWidth): Boolean {
        if (stats.isEmpty()) return true
        val scale = panelScale(panelHeight)
        val n = stats.size
        val column = (panelWidth - STAT_GAP_DP * scale * (n - 1)) / n - if (boxed) STAT_BOX_PADDING_DP else 0f
        fun fits(text: String?, sp: Float, bold: Boolean) =
            text.isNullOrBlank() || measure.dp(text, sp * scale * fontScale, bold) * FIT_SLACK <= column
        return stats.all { fits(it.value, STAT_VALUE_SP, true) && fits(it.label, STAT_LINE_SP, false) && fits(it.sub, STAT_LINE_SP, false) }
    }

    /**
     * [detail] as it fits beside the card in every one of [layouts] (the card and its panel are one
     * page: neither may be cut). Left out (null, so the card takes the whole hero) when the card's
     * [face] fits the hero alone but not beside the panel (the football card: two crests, the teams
     * and the kick-off), or when the panel's figures don't fit its width whole; a chart keeps its
     * bars and loses the figures that don't fit. Unchanged without [measure] or layouts.
     */
    fun fitWidth(detail: GlanceWide.Detail?, face: Face?, layouts: List<Layout>, measure: TextWidth?): GlanceWide.Detail? {
        if (detail == null || measure == null || layouts.isEmpty()) return detail
        var out: GlanceWide.Detail = detail
        for (l in layouts) {
            val kind = kindOf(l.layout)
            val w = l.forWidthDp
            val h = l.forHeightDp
            val heroHeight = heroSize(kind, w, h).second
            if (face != null &&
                !cardFits(face, cardWidth(kind, w, h, panel = true), heroHeight, l.fontScale, measure) &&
                cardFits(face, cardWidth(kind, w, h, panel = false), heroHeight, l.fontScale, measure)
            ) {
                return null
            }
            val (pw, ph) = panelSize(kind, w, h)
            out = when (val d = out) {
                is GlanceWide.Detail.Stats ->
                    if (statsFit(d.stats.take(l.room.stats), d.boxed, pw, ph, l.fontScale, measure)) d else return null
                is GlanceWide.Detail.Chart -> {
                    val shown = d.stats.take((if (d.chart.kind == GlanceWide.ChartKind.RING) l.room.stats - 1 else l.room.chartStats).coerceAtLeast(0))
                    // The ring's figures sit beside it: about half the panel.
                    val room = if (d.chart.kind == GlanceWide.ChartKind.RING) pw / 2f else pw
                    if (statsFit(shown, false, room, ph, l.fontScale, measure)) d else d.copy(stats = emptyList())
                }
                else -> d
            }
        }
        return out
    }

    private fun kindOf(layout: String): GlanceWide.Kind = when (layout) {
        Wire.LAYOUT_CARD -> GlanceWide.Kind.WIDE_CARD
        Wire.LAYOUT_DASHBOARD -> GlanceWide.Kind.DASHBOARD
        else -> GlanceWide.Kind.WIDE_TILES
    }

    /** What the panel is (informational): "agenda", "hourly", "f1_standings", "timers"… */
    fun panelName(source: String, detail: GlanceWide.Detail): String = PANELS[source] ?: when {
        source.isNotEmpty() -> snake(source.removeSuffix("Provider"))
        else -> typeOf(detail)
    }

    private val PANELS = mapOf(
        "CalendarEventProvider" to "agenda",
        "WeatherProvider" to "hourly",
        "EnergyCardProvider" to "energy_prices",
        "F1Provider" to "f1_standings",
        "TimerProvider" to "timers",
        "GoogleHomeTimerProvider" to "timers",
        "TasksProvider" to "tasks",
        "TravelProvider" to "travel",
        "ParcelProvider" to "parcel",
        "FootballProvider" to "football",
        "BirthdayProvider" to "birthdays",
        "CountdownProvider" to "countdowns",
        "BatteryStatusProvider" to "battery",
        "HeadphoneBatteryProvider" to "devices",
        "LeaveByProvider" to "leave_by",
        "WeatherWarningProvider" to "warning",
        "GlanceApiProvider" to "posted",
    )

    private fun snake(name: String): String =
        name.replace(Regex("([a-z0-9])([A-Z])"), "$1_$2").lowercase(java.util.Locale.ROOT).ifEmpty { "card" }

    fun typeOf(detail: GlanceWide.Detail): String = when (detail) {
        is GlanceWide.Detail.Rows -> Wire.TYPE_ROWS
        is GlanceWide.Detail.Stats -> Wire.TYPE_STATS
        is GlanceWide.Detail.Hourly -> Wire.TYPE_HOURLY
        is GlanceWide.Detail.Steps -> Wire.TYPE_STEPS
        is GlanceWide.Detail.Note -> Wire.TYPE_NOTE
        is GlanceWide.Detail.Chart -> Wire.TYPE_CHART
    }

    /** Text cut to [Wire.MAX_TEXT] characters (79 and an ellipsis); null when empty. */
    fun text(value: CharSequence?): String? {
        val s = value?.toString()?.takeIf { it.isNotEmpty() } ?: return null
        return if (s.length > Wire.MAX_TEXT) s.take(Wire.MAX_TEXT - 1) + "\u2026" else s
    }

    private fun MutableMap<String, Any>.text(key: String, value: CharSequence?) {
        text(value)?.let { put(key, it) }
    }

    /**
     * A detail panel as the wire's map (section 4.3), cut to the contract's limits (section 4.4),
     * not to a layout's room: the host caps each layout to its own room. Null when nothing is left
     * to show (no rows, no figures, fewer than two hours or steps, an empty note, a chart without
     * values).
     */
    fun encodeDetail(
        detail: GlanceWide.Detail,
        hourIcon: (Int) -> Any? = { null },
        hourIconName: (Int) -> String? = { null },
    ): Map<String, Any>? {
        val m = mutableMapOf<String, Any>(Wire.DETAIL_TYPE to typeOf(detail))
        when (detail) {
            is GlanceWide.Detail.Rows -> {
                val rows = detail.rows.mapNotNull { rowMap(it) }.take(Wire.MAX_ROWS)
                if (rows.isEmpty()) return null
                m.text(Wire.DETAIL_CAPTION, detail.caption)
                m[Wire.DETAIL_ROWS] = rows
            }
            is GlanceWide.Detail.Stats -> {
                val stats = stats(detail.stats)
                if (stats.isEmpty()) return null
                m.text(Wire.DETAIL_CAPTION, detail.caption)
                m[Wire.DETAIL_STATS] = stats
                chips(detail.chips)?.let { m[Wire.DETAIL_CHIPS] = it }
                if (detail.boxed) m[Wire.DETAIL_BOXED] = true
            }
            is GlanceWide.Detail.Hourly -> {
                val hours = detail.hours.mapNotNull { h ->
                    val label = text(h.label) ?: return@mapNotNull null
                    val temp = text(h.temp) ?: return@mapNotNull null
                    buildMap<String, Any> {
                        put(Wire.HOUR_LABEL, label)
                        put(Wire.HOUR_TEMP, temp)
                        if (h.icon != 0) {
                            hourIcon(h.icon)?.let { put(Wire.HOUR_ICON, it) }
                            hourIconName(h.icon)?.let { put(Wire.HOUR_ICON_NAME, it) }
                        }
                        text(h.extra)?.let { put(Wire.HOUR_EXTRA, it) }
                        put(Wire.HOUR_NOW, h.now)
                    }
                }.take(Wire.MAX_HOURS)
                if (hours.size < 2) return null
                m.text(Wire.DETAIL_CAPTION, detail.caption)
                m[Wire.DETAIL_HOURS] = hours
            }
            is GlanceWide.Detail.Steps -> {
                val steps = detail.steps.mapNotNull { text(it) }.take(Wire.MAX_STEPS)
                if (steps.size < 2) return null
                m[Wire.DETAIL_STEPS] = steps
                m[Wire.DETAIL_CURRENT] = detail.current.coerceIn(0, steps.size - 1)
                m.text(Wire.DETAIL_CAPTION, detail.caption)
            }
            is GlanceWide.Detail.Note -> {
                val title = text(detail.title)
                val body = text(detail.body)
                if (title == null && body == null) return null
                title?.let { m[Wire.DETAIL_TITLE] = it }
                body?.let { m[Wire.DETAIL_BODY] = it }
                chips(detail.chips)?.let { m[Wire.DETAIL_CHIPS] = it }
            }
            is GlanceWide.Detail.Chart -> {
                val chart = chartMap(detail.chart) ?: return null
                m.text(Wire.DETAIL_CAPTION, detail.caption)
                m[Wire.DETAIL_CHART] = chart
                stats(detail.stats).takeIf { it.isNotEmpty() }?.let { m[Wire.DETAIL_STATS] = it }
            }
        }
        return m
    }

    private fun rowMap(r: GlanceWide.Row): Map<String, Any>? {
        val title = text(r.title) ?: return null
        return buildMap {
            put(Wire.ROW_TITLE, title)
            text(r.sub)?.let { put(Wire.ROW_SUB, it) }
            text(r.lead)?.let { put(Wire.ROW_LEAD, it) }
            text(r.trailing)?.let { put(Wire.ROW_TRAILING, it) }
            r.stripe?.let { put(Wire.ROW_STRIPE, it) }
            if (r.accent) put(Wire.ROW_ACCENT, true)
            if (r.trailingAccent) put(Wire.ROW_TRAILING_ACCENT, true)
            if (r.check) put(Wire.ROW_CHECK, true)
            r.endsAt?.takeIf { it > 0 }?.let { put(Wire.ROW_ENDS_AT, it) }
            r.fraction?.let { put(Wire.ROW_FRACTION, it.coerceIn(0f, 1f)) }
        }
    }

    private fun stats(list: List<GlanceWide.Stat>): List<Map<String, Any>> = list.mapNotNull { s ->
        val value = text(s.value) ?: return@mapNotNull null
        buildMap<String, Any> {
            put(Wire.STAT_VALUE, value)
            text(s.label)?.let { put(Wire.STAT_LABEL, it) }
            text(s.sub)?.let { put(Wire.STAT_SUB, it) }
            if (s.accent) put(Wire.STAT_ACCENT, true)
        }
    }.take(Wire.MAX_STATS)

    private fun chips(list: List<String>): List<String>? =
        list.mapNotNull { text(it) }.take(Wire.MAX_CHIPS).takeIf { it.isNotEmpty() }

    fun kindName(kind: GlanceWide.ChartKind): String = when (kind) {
        GlanceWide.ChartKind.LEVEL_BARS -> Wire.CHART_LEVEL_BARS
        GlanceWide.ChartKind.BARS -> Wire.CHART_BARS
        GlanceWide.ChartKind.SCALE -> Wire.CHART_SCALE
        GlanceWide.ChartKind.ARC -> Wire.CHART_ARC
        GlanceWide.ChartKind.RING -> Wire.CHART_RING
    }

    private fun chartMap(chart: GlanceWide.ChartData): Map<String, Any>? {
        val c = GlanceWideChartModel.capped(chart, Wire.MAX_BARS)
        val values = c.values.take(Wire.MAX_BARS)
        if (values.isEmpty()) return null
        val n = values.size
        val labels = c.labels.filterKeys { it in 0 until n }.toSortedMap().entries.take(Wire.MAX_LABELS)
        return buildMap {
            put(Wire.CHART_KIND, kindName(c.kind))
            put(Wire.CHART_VALUES, values.toFloatArray())
            if (labels.isNotEmpty()) {
                put(Wire.CHART_LABEL_INDICES, labels.map { it.key }.toIntArray())
                put(Wire.CHART_LABEL_TEXTS, labels.map { text(it.value) ?: "" })
            }
            c.highlight?.takeIf { it.first in 0 until n }?.let { r ->
                put(Wire.CHART_HIGHLIGHT_FROM, r.first)
                put(Wire.CHART_HIGHLIGHT_TO, minOf(r.last, n - 1))
            }
            c.marker?.takeIf { it in 0 until n }?.let { put(Wire.CHART_MARKER, it) }
            c.low?.let { put(Wire.CHART_LOW, it) }
            c.high?.let { put(Wire.CHART_HIGH, it) }
            put(Wire.CHART_MIN, c.min)
            c.max?.let { put(Wire.CHART_MAX, it) }
        }
    }

    /**
     * The symbolic name for a forecast icon (section 4.3's iconName), by the drawable's entry name
     * (ic_weather_clear, …), for hosts that draw their own icons.
     */
    fun iconNameForEntry(entry: String?): String? = when (entry) {
        "ic_weather_clear" -> "clear_day"
        "ic_weather_clear_night" -> "clear_night"
        "ic_weather_partly_cloudy" -> "partly_cloudy"
        "ic_weather_cloudy" -> "cloudy"
        "ic_weather_fog" -> "fog"
        "ic_weather_rain" -> "rain"
        "ic_weather_snow" -> "snow"
        "ic_weather_storm" -> "thunder"
        else -> null
    }
}
