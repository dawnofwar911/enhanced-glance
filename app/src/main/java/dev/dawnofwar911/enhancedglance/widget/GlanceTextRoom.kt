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

package dev.dawnofwar911.enhancedglance.widget

import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide

/**
 * Enhanced Glance: how wide (in dp) a card's subtitle or support line is in the widget, so the
 * renderer can fit it whole ([dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceSubtitle]).
 * RemoteViews can't measure at draw time, so the width comes from the sizes the launcher shows
 * the widget at (OPTION_APPWIDGET_SIZES) and the layouts' own paddings (glance_card.xml,
 * glance_bold_card.xml, glance_wide_card*.xml). Pure, JVM-tested.
 */
object GlanceTextRoom {

    /** glance_card.xml: paddingHorizontal 16dp. */
    const val ONE_ROW_PADDING_DP = 32f

    /** glance_card.xml: the subtitle icon (18dp) and its 4dp gap. */
    const val ROW_ICON_DP = 22f

    /** glance_bold_card.xml: glance_bold_plate_padding_horizontal (20dp) each side. */
    const val BOLD_PADDING_DP = 40f

    /** glance_bold_card.xml: the support icon (glance_bold_support_icon, 20sp) and its 6dp gap. */
    const val SUPPORT_ICON_DP = 26f

    /** glance_bold_dimens.xml: a pair visual (52dp), the gap before the first (16dp) and between two (8dp). */
    const val VISUAL_PAIR_DP = 52f
    const val VISUAL_GAP_DP = 16f
    const val VISUAL_PAIR_GAP_DP = 8f

    /** glance_bold_dimens.xml: a tonal visual (64dp) and its 16dp gap. */
    const val VISUAL_TONAL_DP = 80f

    /**
     * glance_wide_card.xml / glance_wide_card_compact.xml: the panel's weight beside the card's 1,
     * so the card takes Origami's share of its side (GlanceWideModel.cardShare: half, 55% in B).
     */
    const val WIDE_PANEL_WEIGHT = 1f
    const val WIDE_COMPACT_PANEL_WEIGHT = 0.818f

    /** glance_wide_tile.xml: glance_wide_tile_padding (14dp) each side. */
    const val TILE_PADDING_DP = 28f

    /** glance_wide_tile.xml: the tile's icon (glance_wide_tile_icon, 20dp) and its 10dp gap. */
    const val TILE_ICON_DP = 30f

    /** Glance text is never fitted narrower than this (a tiny or unknown widget still gets a line). */
    const val MIN_ROOM_DP = 48f

    /**
     * The widget's width while drawn as [kind]: the narrowest of its known [sizes] (width to height
     * in dp) the launcher would draw as [kind] (so the text fits on every screen it shows on), else
     * [fallbackWidthDp] (the screen less the usual margins).
     */
    fun widgetWidthDp(kind: GlanceWide.Kind, sizes: List<Pair<Float, Float>>, layout: String, fallbackWidthDp: Float): Float =
        sizes.filter { it.first >= 1f && it.second >= 1f && GlanceWide.kindFor(it.first, it.second, layout) == kind }
            .minOfOrNull { it.first }
            ?: fallbackWidthDp

    /**
     * The 2-row / 1-row card's own width inside a widget [widgetWidthDp] wide drawn as [kind]:
     * Layout B's hero share, and the wide card's left side when it has a [panel] beside it.
     */
    fun cardWidthDp(kind: GlanceWide.Kind, widgetWidthDp: Float, gapDp: Float, panel: Boolean): Float {
        val hero = GlanceWide.heroSize(kind, widgetWidthDp, 1f, gapDp).first
        val weight = when (kind) {
            GlanceWide.Kind.WIDE_TILES -> WIDE_COMPACT_PANEL_WEIGHT
            GlanceWide.Kind.WIDE_CARD, GlanceWide.Kind.DASHBOARD -> WIDE_PANEL_WEIGHT
            else -> return hero
        }
        return if (panel) hero / (1f + weight) else hero
    }

    /** The 1-row subtitle's width: the card less its padding, the icon when shown and the buttons beside it. */
    fun subtitleRoomDp(cardWidthDp: Float, icon: Boolean, buttonsDp: Float): Float =
        (cardWidthDp - ONE_ROW_PADDING_DP - (if (icon) ROW_ICON_DP else 0f) - buttonsDp).coerceAtLeast(MIN_ROOM_DP)

    /** The 2-row support line's width: the card less its padding, the support icon and the visuals at the end. */
    fun supportRoomDp(cardWidthDp: Float, icon: Boolean, visuals: Int, tonal: Boolean): Float {
        val end = when {
            visuals <= 0 -> 0f
            tonal -> VISUAL_TONAL_DP
            else -> VISUAL_GAP_DP + VISUAL_PAIR_DP * visuals.coerceAtMost(2) + if (visuals >= 2) VISUAL_PAIR_GAP_DP else 0f
        }
        return (cardWidthDp - BOLD_PADDING_DP - (if (icon) SUPPORT_ICON_DP else 0f) - end).coerceAtLeast(MIN_ROOM_DP)
    }

    /**
     * One tile's width in a widget [widgetWidthDp] wide drawn as [kind], with [gapDp] between the
     * boxes: Layout B's column beside the card (its share of the width less the card's), Layout C's
     * quarter of the row under the card; 0 for layouts without tiles.
     */
    fun tileWidthDp(kind: GlanceWide.Kind, widgetWidthDp: Float, gapDp: Float): Float = when (kind) {
        GlanceWide.Kind.WIDE_TILES -> (widgetWidthDp - gapDp) * (1f - GlanceWide.TILES_HERO_SHARE)
        GlanceWide.Kind.DASHBOARD -> (widgetWidthDp - gapDp * (kind.tiles - 1)) / kind.tiles
        else -> 0f
    }

    /** A tile's text width: the tile less its padding and the icon when shown. */
    fun tileTextRoomDp(tileWidthDp: Float, icon: Boolean): Float =
        (tileWidthDp - TILE_PADDING_DP - (if (icon) TILE_ICON_DP else 0f)).coerceAtLeast(MIN_ROOM_DP)
}
