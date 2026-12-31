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

import dev.dawnofwar911.core.protocol.GlanceHost
import dev.dawnofwar911.core.protocol.Packages
import dev.dawnofwar911.enhancedglance.launcher.GlanceSettingsContract as C
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide

/**
 * glance-settings v1 (Origami docs/contracts/glance-settings-v1.md), the pure rules of this app's
 * side, JVM-tested against origami-core's fixtures (GlanceSettingsRulesTest):
 *
 * - [schema]: the typed schema of the options that decide the wide layout, which Origami draws on
 *   its Glance & Feed page while it hosts this app (section 2.1), and [call] for the provider's
 *   getSettings / setSetting (2.2) behind the caller check ([callerIsOrigami]).
 * - [hostSettings] / [measuredInner]: Origami's size and look from getHost (section 3), present
 *   only on an Origami that speaks glance-settings v1 (feature-detected; older Origami: null).
 * - [fit] / [grow] / [shownNow]: whether a layout fits the Glance Origami draws, and the smallest
 *   bigger size that would (section 5), the same rule as Origami's GlanceSettingsModel.
 *
 * EG still decides WHAT (the layout), Origami WHERE and HOW BIG; nothing here resizes anything.
 */
object GlanceSettingsRules {

    // ---- schema keys (this app's pref keys) and sections ----

    const val KEY_LAYOUT = "glance_wide_layout"
    const val KEY_TILES = "glance_wide_tiles"
    const val KEY_PINNED = "glance_wide_pinned"
    const val KEY_CARDS = "cards"
    const val KEY_HEADER = "header"

    const val SECTION_LAYOUT = "layout"
    const val SECTION_CONTENT = "content"

    /** Link targets and deep-link sections (OPEN_GLANCE_SETTINGS `section`). */
    const val TARGET_PINNED = "pinned"
    const val TARGET_CARDS = "cards"
    const val TARGET_HEADER = "header"
    const val TARGET_UNITS = "units"

    private val LAYOUTS = listOf(GlanceWide.LAYOUT_CARD, GlanceWide.LAYOUT_TILES, GlanceWide.LAYOUT_DASHBOARD)
    private val TILE_MODES = listOf(GlanceWide.TILES_NEXT, GlanceWide.TILES_PINNED)

    /** The schema's values: the wide layout and what the tiles show (Appearance › Wide screens). */
    data class Values(val layout: String, val tiles: String)

    fun values(layout: String?, tiles: String?): Values = Values(
        GlanceWide.layoutOf(layout),
        if (tiles == GlanceWide.TILES_PINNED) GlanceWide.TILES_PINNED else GlanceWide.TILES_NEXT,
    )

    /** What [revision][GlanceSettingsContract.KEY_REVISION] follows: it is bumped whenever this changes. */
    fun signature(v: Values): String = "${v.layout}|${v.tiles}"

    /** The next revision: bumped when the values' [signature] differs from the one last recorded. */
    fun nextRevision(lastSignature: String?, lastRevision: Long, values: Values): Long =
        if (lastSignature == null || lastSignature == signature(values)) lastRevision else lastRevision + 1

    /** The schema's texts, in the user's language (the provider reads them from resources). */
    data class Texts(
        val layoutSection: String,
        val layoutTitle: String,
        val layoutSummary: String,
        val card: String,
        val cardSummary: String,
        val tiles: String,
        val tilesSummary: String,
        val dashboard: String,
        val dashboardSummary: String,
        val tilesShow: String,
        val tilesNext: String,
        val tilesPinned: String,
        val pinned: String,
        val pinnedSummary: String,
        val contentSection: String,
        val cards: String,
        val cardsSummary: String,
        val header: String,
    )

    /** What [layout] needs (min width, min height in dp): exactly [GlanceWide.kindFor]'s thresholds. */
    fun requires(layout: String): Pair<Float, Float?> = when (layout) {
        GlanceWide.LAYOUT_DASHBOARD -> GlanceWide.WIDE_MIN_WIDTH_DP to GlanceWide.DASHBOARD_MIN_HEIGHT_DP
        else -> GlanceWide.WIDE_MIN_WIDTH_DP to null
    }

    /** The option drawn while [layout]'s requirement isn't met (Dashboard is drawn as Card + tiles). */
    fun fallback(layout: String): String? = if (layout == GlanceWide.LAYOUT_DASHBOARD) GlanceWide.LAYOUT_TILES else null

    private fun requiresMap(layout: String): Map<String, Any?> {
        val (w, h) = requires(layout)
        return linkedMapOf<String, Any?>(C.KEY_MIN_WIDTH_DP to w).apply { if (h != null) put(C.KEY_MIN_HEIGHT_DP, h) }
    }

    private fun option(value: String, title: String, summary: String?, layout: Boolean): Map<String, Any?> =
        linkedMapOf<String, Any?>(C.KEY_VALUE to value, C.KEY_TITLE to cut(title)).apply {
            if (summary != null) put(C.KEY_SUMMARY, cut(summary, MAX_SUMMARY))
            if (layout) {
                fallback(value)?.let { put(C.KEY_FALLBACK, it) }
                put(C.KEY_REQUIRES, requiresMap(value))
            }
        }

    private fun link(key: String, title: String, summary: String?, target: String): Map<String, Any?> =
        linkedMapOf<String, Any?>(C.KEY_KEY to key, C.KEY_TYPE to C.TYPE_LINK, C.KEY_TITLE to cut(title)).apply {
            if (summary != null) put(C.KEY_SUMMARY, cut(summary, MAX_SUMMARY))
            put(C.KEY_TARGET, target)
        }

    const val MAX_TEXT = 80
    const val MAX_SUMMARY = 160

    private fun cut(s: String, max: Int = MAX_TEXT): String = if (s.length > max) s.take(max - 1) + "\u2026" else s

    /** getSettings' reply (section 2.1) as the plain tree the provider turns into a Bundle. */
    fun schema(v: Values, revision: Long, t: Texts): Map<String, Any?> = linkedMapOf(
        C.KEY_VERSION to C.VERSION,
        C.KEY_CONTRACT to C.CONTRACT,
        C.KEY_CONTRACT_VERSION to C.VERSION,
        C.KEY_REVISION to revision,
        C.KEY_SECTIONS to listOf(
            linkedMapOf(
                C.KEY_ID to SECTION_LAYOUT,
                C.KEY_TITLE to cut(t.layoutSection),
                C.KEY_ITEMS to listOf(
                    linkedMapOf(
                        C.KEY_KEY to KEY_LAYOUT,
                        C.KEY_TYPE to C.TYPE_CHOICE,
                        C.KEY_TITLE to cut(t.layoutTitle),
                        C.KEY_SUMMARY to cut(t.layoutSummary, MAX_SUMMARY),
                        C.KEY_SCREEN to C.SCREEN_INNER,
                        C.KEY_VALUE to v.layout,
                        C.KEY_OPTIONS to listOf(
                            option(GlanceWide.LAYOUT_CARD, t.card, t.cardSummary, layout = true),
                            option(GlanceWide.LAYOUT_TILES, t.tiles, t.tilesSummary, layout = true),
                            option(GlanceWide.LAYOUT_DASHBOARD, t.dashboard, t.dashboardSummary, layout = true),
                        ),
                    ),
                    linkedMapOf(
                        C.KEY_KEY to KEY_TILES,
                        C.KEY_TYPE to C.TYPE_CHOICE,
                        C.KEY_TITLE to cut(t.tilesShow),
                        C.KEY_SCREEN to C.SCREEN_INNER,
                        C.KEY_VALUE to v.tiles,
                        C.KEY_OPTIONS to listOf(
                            option(GlanceWide.TILES_NEXT, t.tilesNext, null, layout = false),
                            option(GlanceWide.TILES_PINNED, t.tilesPinned, null, layout = false),
                        ),
                    ),
                    link(KEY_PINNED, t.pinned, t.pinnedSummary, TARGET_PINNED),
                ),
            ),
            linkedMapOf(
                C.KEY_ID to SECTION_CONTENT,
                C.KEY_TITLE to cut(t.contentSection),
                C.KEY_ITEMS to listOf(
                    link(KEY_CARDS, t.cards, t.cardsSummary, TARGET_CARDS),
                    link(KEY_HEADER, t.header, null, TARGET_HEADER),
                ),
            ),
        ),
    )

    // ---- setSetting ----

    sealed interface SetOutcome {
        data class Write(val values: Values) : SetOutcome
        data class Refused(val error: String) : SetOutcome
    }

    /**
     * setSetting's decision (section 2.2): a known choice with one of its options is written (the
     * same pref this app's own screen writes); a link is [C.ERROR_NOT_ALLOWED]; a value that isn't
     * an option (or not a String) [C.ERROR_BAD_VALUE]; anything else [C.ERROR_UNKNOWN_KEY].
     */
    fun decide(current: Values, key: String?, value: Any?): SetOutcome = when (key) {
        KEY_LAYOUT -> (value as? String)?.takeIf { it in LAYOUTS }
            ?.let { SetOutcome.Write(current.copy(layout = it)) } ?: SetOutcome.Refused(C.ERROR_BAD_VALUE)
        KEY_TILES -> (value as? String)?.takeIf { it in TILE_MODES }
            ?.let { SetOutcome.Write(current.copy(tiles = it)) } ?: SetOutcome.Refused(C.ERROR_BAD_VALUE)
        KEY_PINNED, KEY_CARDS, KEY_HEADER -> SetOutcome.Refused(C.ERROR_NOT_ALLOWED)
        else -> SetOutcome.Refused(C.ERROR_UNKNOWN_KEY)
    }

    /** Where the provider reads and writes (Android: GlancePrefs and the revision file). */
    interface Backend {
        fun values(): Values
        fun revision(): Long

        /** Stores [values] and answers the revision after it (bumped). */
        fun write(values: Values): Long
        fun texts(): Texts
    }

    /**
     * The provider's call(): null for a caller that isn't Origami ([callerAllowed] false, from
     * [callerIsOrigami]) or an unknown method; otherwise getSettings' schema, or setSetting's
     * `ok` / `error` plus the whole refreshed schema. A stale `revision` isn't an error.
     */
    fun call(method: String?, extras: Map<String, Any?>?, callerAllowed: Boolean, backend: Backend): Map<String, Any?>? {
        if (!callerAllowed) return null
        return when (method) {
            C.METHOD_GET_SETTINGS -> schema(backend.values(), backend.revision(), backend.texts())
            C.METHOD_SET_SETTING -> {
                val current = backend.values()
                when (val o = decide(current, extras?.get(C.KEY_KEY) as? String, extras?.get(C.KEY_VALUE))) {
                    is SetOutcome.Write -> {
                        val revision = if (o.values != current) backend.write(o.values) else backend.revision()
                        linkedMapOf<String, Any?>(C.KEY_OK to true) + schema(o.values, revision, backend.texts())
                    }
                    is SetOutcome.Refused ->
                        linkedMapOf<String, Any?>(C.KEY_OK to false, C.KEY_ERROR to o.error) +
                            schema(current, backend.revision(), backend.texts())
                }
            }
            else -> null
        }
    }

    /**
     * The caller check (section 2): one of the calling uid's [packages] is Origami's and is signed
     * by an Origami release pin ([signedByOrigami]). `readPermission` doesn't cover call(), so this
     * is the only gate; anything else gets null.
     */
    fun callerIsOrigami(packages: Array<String>?, signedByOrigami: (String) -> Boolean): Boolean =
        packages?.any { it == Packages.ORIGAMI && runCatching { signedByOrigami(it) }.getOrDefault(false) } == true

    /** This app's settings route for an OPEN_GLANCE_SETTINGS [section]; null (the settings home) when unknown. */
    fun routeFor(section: String?): String? = when (section) {
        SECTION_LAYOUT, KEY_LAYOUT, KEY_TILES, TARGET_PINNED, KEY_PINNED -> "appearance"
        TARGET_CARDS, SECTION_CONTENT -> "cards"
        TARGET_HEADER -> "appearance/date_time"
        TARGET_UNITS -> "appearance/units"
        else -> null
    }

    // ---- Origami's host settings (section 3), feature-detected ----

    const val MAX_ROWS = 3
    const val PLACEMENT_PINNED = "pinned"
    const val PLACEMENT_EVERY_PAGE = "everyPage"
    const val PLACEMENT_FREE = "free"

    /** The Glance's size settings: [rows] 1-3 (both screens), [width] normal / full (inner), [placement]. */
    data class HostSize(val rows: Int, val width: String, val placement: String) {
        /** "Move anywhere" is sized with its widget handles, not these settings. */
        val canResize: Boolean get() = placement != PLACEMENT_FREE
    }

    /** Origami's hostSettings Bundle (section 3), as this app shows it read-only. */
    data class HostSettings(
        val rows: Int,
        val maxRows: Int,
        val width: String,
        val placement: String,
        val plate: Boolean,
        val plateFrosted: Boolean,
        val wideAllowed: Boolean,
        val canResize: Boolean,
        val isDefaultHome: Boolean,
    ) {
        val size: HostSize get() = HostSize(rows, width, placement)
    }

    /**
     * Origami's host settings from its getHost [reply], or null when that Origami doesn't speak
     * glance-settings v1 (no `settingsVersion` >= 1, no `hostSettings`, another hostSettings
     * version): the app then keeps glance-wide v1 behaviour. Never throws.
     */
    fun hostSettings(reply: Map<String, Any?>?): HostSettings? = runCatching {
        if (reply == null) return null
        val sv = (reply[C.KEY_SETTINGS_VERSION] as? Number)?.toInt() ?: return null
        if (sv < C.VERSION) return null
        @Suppress("UNCHECKED_CAST")
        val m = reply[C.KEY_HOST_SETTINGS] as? Map<String, Any?> ?: return null
        val version = (m[C.KEY_VERSION] as? Number)?.toInt() ?: C.VERSION
        if (version != C.VERSION) return null
        val rows = (m[C.KEY_ROWS] as? Number)?.toInt() ?: return null
        val placement = (m[C.KEY_PLACEMENT] as? String) ?: PLACEMENT_PINNED
        HostSettings(
            rows = rows.coerceIn(1, MAX_ROWS),
            maxRows = (m[C.KEY_MAX_ROWS] as? Number)?.toInt() ?: MAX_ROWS,
            width = if (m[C.KEY_WIDTH] == C.WIDTH_FULL) C.WIDTH_FULL else C.WIDTH_NORMAL,
            placement = placement,
            plate = m[C.KEY_PLATE] as? Boolean ?: false,
            plateFrosted = m[C.KEY_PLATE_FROSTED] as? Boolean ?: false,
            wideAllowed = m[C.KEY_WIDE_ALLOWED] as? Boolean ?: (reply[GlanceHost.KEY_WIDE_ALLOWED] == true),
            canResize = m[C.KEY_CAN_RESIZE] as? Boolean ?: (placement != PLACEMENT_FREE),
            isDefaultHome = m[C.KEY_IS_HOME] as? Boolean ?: true,
        )
    }.getOrNull()

    /** The inner screen's Glance as last measured (glance-wide 2.2 surface). */
    data class Measured(val widthDp: Float, val heightDp: Float, val rows: Int, val cellHeightDp: Float, val width: String)

    /** A measured inner surface; [width] is read from the size, as Origami does (a Fold's two panels are over 600 dp). */
    fun measured(widthDp: Float, heightDp: Float, rows: Int, cellHeightDp: Float): Measured? {
        if (widthDp <= 0f || heightDp <= 0f) return null
        return Measured(widthDp, heightDp, rows, cellHeightDp, if (widthDp >= 600f) C.WIDTH_FULL else C.WIDTH_NORMAL)
    }

    /** The `inner` surface in getHost's `surfaces`, or null before Origami has drawn it. */
    fun measuredInner(reply: Map<String, Any?>?): Measured? = runCatching {
        val s = (reply?.get("surfaces") as? List<*>)?.firstOrNull { (it as? Map<*, *>)?.get("surface") == C.SCREEN_INNER } as? Map<*, *>
            ?: return null
        measured(
            (s["widthDp"] as? Number)?.toFloat() ?: 0f,
            (s["heightDp"] as? Number)?.toFloat() ?: 0f,
            (s["rows"] as? Number)?.toInt() ?: 0,
            (s["cellHeightDp"] as? Number)?.toFloat() ?: 0f,
        )
    }.getOrNull()

    // ---- fit (section 5; the same rule as Origami's GlanceSettingsModel) ----

    /** Height of one Glance row before the Glance has been measured (Dashboard's 250 dp = 3 rows, as on a Fold). */
    const val UNMEASURED_ROW_DP = 100f

    sealed interface Fit {
        data object Fits : Fit

        /** Fits once the Glance is [to] ("Make Glance bigger"); [from] is now. */
        data class NeedsBigger(val from: HostSize, val to: HostSize) : Fit {
            val rowsChange: Boolean get() = to.rows != from.rows
            val widthChange: Boolean get() = to.width != from.width
        }

        /** Origami's "Wide layouts on the inner screen" is off. */
        data object WideOff : Fit

        /** Even 3 rows at full width is too small ([WHY_TOO_BIG]), or it's a Move anywhere Glance ([WHY_FREE]). */
        data class CantFit(val why: String) : Fit
    }

    const val WHY_TOO_BIG = "too_big"
    const val WHY_FREE = "free_placement"

    fun widthDp(size: HostSize, m: Measured?): Float = when {
        m == null -> if (size.width == C.WIDTH_FULL) 820f else 400f
        m.width == size.width -> m.widthDp
        size.width == C.WIDTH_FULL -> m.widthDp * 2f
        else -> m.widthDp / 2f
    }

    fun heightDp(size: HostSize, m: Measured?): Float = when {
        m == null || m.rows <= 0 -> size.rows * UNMEASURED_ROW_DP
        else -> m.heightDp + (size.rows - m.rows) * m.cellHeightDp
    }

    fun meets(size: HostSize, m: Measured?, minW: Float?, minH: Float?): Boolean =
        (minW == null || widthDp(size, m) >= minW - 0.5f) && (minH == null || heightDp(size, m) >= minH - 0.5f)

    /** The smallest size from [size] up (more rows first, then full width) meeting [minW] x [minH], or null. */
    fun grow(size: HostSize, m: Measured?, minW: Float?, minH: Float?): HostSize? {
        val widths = if (size.width == C.WIDTH_FULL) listOf(C.WIDTH_FULL) else listOf(size.width, C.WIDTH_FULL)
        for (w in widths) {
            for (r in size.rows.coerceIn(1, MAX_ROWS)..MAX_ROWS) {
                val s = size.copy(rows = r, width = w)
                if (meets(s, m, minW, minH)) return s
            }
        }
        return null
    }

    /** Whether a layout needing [minW] x [minH] fits the Glance at [size] (inner screen, [wideAllowed]). */
    fun fit(minW: Float?, minH: Float?, size: HostSize, m: Measured?, wideAllowed: Boolean): Fit {
        if (minW == null && minH == null) return Fit.Fits
        if (!wideAllowed) return Fit.WideOff
        if (meets(size, m, minW, minH)) return Fit.Fits
        if (!size.canResize) return Fit.CantFit(WHY_FREE)
        val to = grow(size, m, minW, minH) ?: return Fit.CantFit(WHY_TOO_BIG)
        return Fit.NeedsBigger(size, to)
    }

    /** [fit] for one of the wide layouts. */
    fun fitLayout(layout: String, size: HostSize, m: Measured?, wideAllowed: Boolean): Fit {
        val (w, h) = requires(layout)
        return fit(w, h, size, m, wideAllowed)
    }

    /** What a REQUEST_GLANCE_SIZE would get (Origami's own rule, contract 3.2): null when nothing to do or it can't fit. */
    fun requested(size: HostSize, m: Measured?, minW: Float?, minH: Float?, rows: Int?, width: String?): HostSize? {
        if (!size.canResize) return null
        val target = if (minW != null || minH != null) {
            if (meets(size, m, minW, minH)) return null
            grow(size, m, minW, minH) ?: return null
        } else {
            val r = (rows ?: size.rows).coerceIn(1, MAX_ROWS).coerceAtLeast(size.rows)
            val w = if (width == C.WIDTH_FULL || size.width == C.WIDTH_FULL) C.WIDTH_FULL else size.width
            size.copy(rows = r, width = w)
        }
        return target.takeIf { it != size }
    }

    /**
     * The layout drawn now for the chosen [layout]: itself when it fits, else its fallback when that
     * fits (Dashboard -> Card + tiles), else null (the usual card).
     */
    fun shownNow(layout: String, size: HostSize, m: Measured?, wideAllowed: Boolean): String? {
        if (fitLayout(layout, size, m, wideAllowed) == Fit.Fits) return layout
        val fb = fallback(layout) ?: return null
        return fb.takeIf { fitLayout(it, size, m, wideAllowed) == Fit.Fits }
    }
}
