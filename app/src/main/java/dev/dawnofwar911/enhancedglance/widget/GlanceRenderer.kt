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

package dev.dawnofwar911.enhancedglance.widget

import android.app.PendingIntent
import android.app.WallpaperColors
import android.app.WallpaperManager
import android.appwidget.AppWidgetManager
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.SystemClock
import android.provider.CalendarContract
import android.text.format.DateFormat
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.datastore.preferences.core.Preferences
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.launcher.GlanceBundles
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceBold
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceCrestContrast
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceSubtitle
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceTimers
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceAction
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import dev.dawnofwar911.enhancedglance.smartspace.model.fittableSubtitle
import dev.dawnofwar911.enhancedglance.smartspace.model.shownSubtitle
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWideViews
import java.util.Locale

/**
 * Enhanced Glance: draws the ranked cards as RemoteViews, in place of Origami's live views
 * (BcSmartspaceView / BcSmartspaceCard for the 1-row Glance, GlanceBoldView for the 2-row one).
 * The binding rules are BcSmartspaceCard's and GlanceBold.contentOf's; what a widget can't do
 * (rolling digits, Google Sans Flex axes, sideways paging) is left out.
 *
 * Responsive layouts let the launcher pick 1-row or bold 2-row as the widget is resized. When more
 * than one card is worth showing, the cards are pages, front card first, in Origami's pager order
 * (the ranker's front card, then by score). A page ([pageViews], glance_page*.xml) is everything that
 * changes with the card in front: the card with its detail panel, the tiles of wide layouts B and C,
 * and the page dots with its own lit (inside the plate at its bottom-left, in line with the text, as
 * Origami's; the 1-row card keeps its dots beside its text). So in every mode the panel, the tiles
 * and the dots move with the card, and the one plate (with its frost) stays behind all of them:
 * - paged (default): one card at a time, exactly. Tap the left third for the previous card, the
 *   right third for the next, a dot for that card; the middle opens the card. RemoteViews can't
 *   page by a swipe without either flinging past cards (ListView) or StackView's shrunken,
 *   see-through stack (docs/PLAN.md, Rendering), so paging is by tap.
 * - auto-rotate (a setting): a ViewFlipper taking turns every few seconds.
 * - stack swipe (Settings > Look > Widget paging): a StackView of full cards, one card per vertical
 *   swipe, oversized and clipped so its front card is exactly the widget, the cards behind sit
 *   out of view and a swipe shows one card at a time (glance_widget_stack.xml,
 *   [GlanceStackGeometry]), so it looks like one normal card with the plate setting. Taps go through the collection's fill-in template to [GlanceButtonActivity]; the dots
 *   only show where you are. Its empty view is the front card, drawn directly.
 */
object GlanceRenderer {

    /** Origami's pager has no limit; a widget keeps it to this many cards. */
    const val MAX_PAGES = 8

    /** From this height (dp) the bold 2-row layout is used. */
    const val BOLD_MIN_HEIGHT_DP = 100f
    private const val MIN_WIDTH_DP = 180f
    private const val ONE_ROW_MIN_HEIGHT_DP = 40f

    /** Stack swipe: at most this many widget sizes (each one repeats every card). */
    private const val MAX_STACK_SIZES = 4

    /** A tap that moves one widget's cards: to [page], or by [delta]. */
    class Scroll(val widgetId: Int, val page: Int? = null, val delta: Int = 0)

    internal class Colors(val primary: Int, val secondary: Int, val accent: Int, val plate: Int, val darkText: Boolean)

    /**
     * How a card's taps are wired: the card takes its own taps (one card, auto-rotate), or, paged,
     * only its dots and buttons do and the rest falls through to the tap zones under the cards.
     */
    private enum class Taps { DIRECT, PAGED, STACK }

    /** Widget paging setting values ([GlancePrefs.widgetPaging]). */
    const val PAGING_TAPS = "taps"
    const val PAGING_STACK = "stack"

    /** The id the date card goes by when there is no weather card (page ids, fill-in intents). */
    const val DATE_ID = "date"

    /**
     * The main widget. [sizes] are the sizes the launcher shows this widget at
     * (OPTION_APPWIDGET_SIZES); the paged and rotating layouts fill whatever size they get, so
     * only the 1-row / 2-row choice depends on size and the launcher makes it. A [scroll] (a page
     * tap) moves this widget to another card, with the fade; any other render redraws the card
     * already in view ([GlancePager]).
     */
    fun build(
        context: Context,
        targets: List<SmartspaceTarget>,
        prefs: Preferences,
        widgetId: Int,
        sizes: List<SizeF>,
        scroll: Scroll? = null,
    ): RemoteViews {
        dateFormats = dateFormats(context, prefs, System.currentTimeMillis())
        val pages: List<SmartspaceTarget?> = targets.take(MAX_PAGES).ifEmpty { listOf(null) } // nothing: the date
        val colors = colors(context, prefs[GlancePrefs.textColor])
        // Enhanced Glance: the wide layouts (GlanceWide) join the 1-row and 2-row sizes when the widget is wide.
        val layout = GlanceWide.layoutOf(prefs[GlancePrefs.wideLayout])
        val points = GlanceWide.breakpoints(layout, sizes.map { it.width to it.height })
        // Enhanced Glance: each layout's subtitles are fitted whole to the narrowest size the launcher
        // shows it at (RemoteViews can't measure when drawn; GlanceTextRoom).
        val known = sizes.map { it.width to it.height }
        val fallback = fallbackWidthDp(context)
        fun responsive(make: (GlanceWide.Kind, Float) -> RemoteViews) =
            RemoteViews(
                points.associate {
                    SizeF(it.width, it.height) to make(it.kind, GlanceTextRoom.widgetWidthDp(it.kind, known, prefs[GlancePrefs.wideLayout], fallback))
                },
            )
        if (pages.size == 1) return responsive { kind, w -> single(context, pages[0], kind, w, colors, prefs) }
        if (prefs[GlancePrefs.widgetPaging] == PAGING_STACK) {
            return RemoteViews(
                stackSizes(context, sizes).associateWith { size ->
                    stack(context, pages, size, GlanceWide.kindFor(size.width, size.height, layout), colors, prefs)
                },
            )
        }
        if (prefs[GlancePrefs.autoRotate]) {
            val seconds = prefs[GlancePrefs.rotateSeconds].coerceIn(3, 30)
            return responsive { kind, w -> flipper(context, pages, kind, w, seconds, colors, prefs) }
        }
        val ids = pages.map { it?.id ?: DATE_ID }
        val now = System.currentTimeMillis()
        val current = GlancePager.current(context, widgetId, ids, now)
        val moved = scroll?.let { s ->
            val page = s.page ?: Math.floorMod(current + s.delta, pages.size)
            page.coerceIn(0, pages.size - 1).also { GlancePager.set(context, widgetId, ids[it], now) }
        }
        return responsive { kind, w -> paged(context, pages, kind, w, widgetId, moved ?: current, moved != null, colors, prefs) }
    }

    /**
     * Stack swipe: what a render of this widget depends on, or null in the other modes. Every
     * Stack render builds a new StackView (glance_stack_body.xml), which ends a swipe in progress
     * and goes back to the first card, so [GlanceUpdater] sends a Stack render only when this
     * changes: the cards as a launcher would draw them (LauncherFeed.signature), a running progress
     * bar to the nearest 5%, the settings, the sizes, the text colours, the date formats and the
     * configuration. The many redraw triggers that change nothing (a notification, a media event,
     * a scheduled redraw) then leave the stack, and the card swiped to, alone.
     */
    fun stackKey(context: Context, targets: List<SmartspaceTarget>, prefs: Preferences, sizes: List<SizeF>): String? {
        if (prefs[GlancePrefs.widgetPaging] != PAGING_STACK) return null
        val pages = targets.take(MAX_PAGES)
        val now = System.currentTimeMillis()
        val progress = pages.joinToString(",") { t ->
            val p = if (t.bold?.progressStartAt != null) runCatching { GlanceBold.contentOf(context, t).progress }.getOrNull() else null
            p?.let { Math.round(it.coerceIn(0f, 1f) * 20) }?.toString() ?: "-"
        }
        val config = context.resources.configuration
        return buildString {
            append(dev.dawnofwar911.enhancedglance.launcher.LauncherFeed.signature(context, pages)).append('#')
            append(pages.map { it.wide }).append('#')
            append(progress).append('#')
            append(prefs.asMap().entries.map { "${it.key.name}=${it.value}" }.sorted()).append('#')
            append(sizes.map { "${Math.round(it.width)}x${Math.round(it.height)}" }).append('#')
            append(colors(context, prefs[GlancePrefs.textColor]).darkText).append('#')
            append(dateFormats(context, prefs, now)).append('#')
            append(config.locales).append(config.uiMode).append(config.densityDpi).append(config.fontScale)
            append(DateFormat.is24HourFormat(context))
        }
    }

    private fun single(context: Context, target: SmartspaceTarget?, kind: GlanceWide.Kind, widthDp: Float, colors: Colors, prefs: Preferences): RemoteViews {
        val root = RemoteViews(context.packageName, R.layout.glance_widget_static)
        root.removeAllViews(R.id.glance_pages)
        // One card has no tiles to show: every wide layout draws it as the wide card.
        val shown = if (kind.wide) GlanceWide.Kind.WIDE_CARD else kind
        root.addView(R.id.glance_pages, pageViews(context, listOf(target), 0, shown, widthDp, colors, prefs, Taps.DIRECT))
        plate(root, kind != GlanceWide.Kind.ONE_ROW, colors, prefs)
        return root
    }

    private fun flipper(
        context: Context,
        pages: List<SmartspaceTarget?>,
        kind: GlanceWide.Kind,
        widthDp: Float,
        seconds: Int,
        colors: Colors,
        prefs: Preferences,
    ): RemoteViews {
        val root = RemoteViews(context.packageName, R.layout.glance_widget_flip)
        root.removeAllViews(R.id.glance_pages)
        // The app isn't told which card the flipper shows, so each page carries its own tiles and dots.
        pages.indices.forEach { index ->
            root.addView(R.id.glance_pages, pageViews(context, pages, index, kind, widthDp, colors, prefs, Taps.DIRECT))
        }
        root.setInt(R.id.glance_pages, "setFlipInterval", seconds * 1000)
        plate(root, kind != GlanceWide.Kind.ONE_ROW, colors, prefs)
        return root
    }

    /**
     * The paged widget: every page ([pageViews]: the card, its panel, tiles, dots and tap zones) in its
     * own slot of a ViewFlipper that never flips by itself, only [page] visible. A plain render sets
     * the slots' visibility (no animation, so a refresh never blinks); a page tap ([animate]) calls
     * setDisplayedChild, which fades the old page out and then the new one in (glance_page_out /
     * glance_page_in), one card per tap, its tiles and dots with it.
     */
    private fun paged(
        context: Context,
        pages: List<SmartspaceTarget?>,
        kind: GlanceWide.Kind,
        widthDp: Float,
        widgetId: Int,
        page: Int,
        animate: Boolean,
        colors: Colors,
        prefs: Preferences,
    ): RemoteViews {
        val root = RemoteViews(context.packageName, R.layout.glance_widget_pager)
        SLOTS.forEachIndexed { i, slot ->
            root.removeAllViews(slot)
            if (i < pages.size) {
                root.addView(slot, pageViews(context, pages, i, kind, widthDp, colors, prefs, Taps.PAGED, widgetId))
            }
            if (!animate) root.setViewVisibility(slot, if (i == page) View.VISIBLE else View.GONE)
        }
        if (animate) root.setDisplayedChild(R.id.glance_pages, page)
        plate(root, kind != GlanceWide.Kind.ONE_ROW, colors, prefs)
        return root
    }

    /**
     * Stack swipe: the sizes to draw the stack at. Each card is given the widget's width and
     * height (glance_stack_item.xml), so the stack needs the widget's real sizes: the ones the launcher
     * shows it at (OPTION_APPWIDGET_SIZES, one per screen / orientation; the launcher then picks
     * the closest), or, when none are known, the screen's width less the usual home-screen margins
     * at the 1-row and 2-row heights.
     */
    private fun stackSizes(context: Context, sizes: List<SizeF>): List<SizeF> {
        val known = sizes
            .filter { it.width >= 1f && it.height >= 1f }
            .distinctBy { Math.round(it.width) to Math.round(it.height) }
            .take(MAX_STACK_SIZES)
        if (known.isNotEmpty()) return known
        val width = fallbackWidthDp(context)
        return listOf(SizeF(width, ONE_ROW_MIN_HEIGHT_DP), SizeF(width, BOLD_MIN_HEIGHT_DP))
    }

    /** The screen's width less the usual home-screen margins, for a widget whose sizes aren't known. */
    private fun fallbackWidthDp(context: Context): Float {
        val metrics = context.resources.displayMetrics
        return (metrics.widthPixels / metrics.density - 32f).coerceAtLeast(MIN_WIDTH_DP)
    }

    /**
     * Stack swipe: the cards as items of a StackView (RemoteCollectionItems, no RemoteViewsService),
     * at the widget's [size]. The stack is oversized and clipped (glance_widget_stack.xml,
     * [GlanceStackGeometry]) so its front card is exactly the widget, the cards behind are far
     * above it out of view, and a swipe moves the outgoing card out of the widget before the next
     * one comes in: one card's text at a time, with the normal look (no plates of their own, the
     * plate setting's plate behind the whole widget, as in Taps mode). Each item gets the widget's
     * width and height: being much smaller than the stack is what makes StackView spread the
     * cards behind out of view.
     * The stack's empty view is the front card drawn directly ([Taps.DIRECT]), so the widget is
     * never blank when the stack has nothing to show (no adapter when a launcher draws the widget
     * outside an AppWidgetHostView, such as a long-press preview). AdapterView shows it only
     * while the stack is empty and hides the stack meanwhile, so the two never show together.
     * A card's tap and its buttons are fill-in intents on the stack's template
     * ([GlanceButtonActivity.template]), the only way a collection item can take taps.
     */
    @Suppress("DEPRECATION") // setRemoteAdapter(RemoteCollectionItems): still the way on API 31-34
    private fun stack(
        context: Context,
        pages: List<SmartspaceTarget?>,
        widgetSize: SizeF,
        kind: GlanceWide.Kind,
        colors: Colors,
        prefs: Preferences,
    ): RemoteViews {
        val bold = kind != GlanceWide.Kind.ONE_ROW
        // Every item is a whole page (wide B and C: the card and its tiles), the widget's size, so a
        // swipe moves the tiles and dots with the card: StackView never tells the app which card it shows.
        val size = widgetSize
        val root = RemoteViews(context.packageName, R.layout.glance_widget_stack)
        plate(root, bold, colors, prefs)
        // The stack is a nested RemoteViews added afresh on every apply (no stable id, so never
        // recycled): a launcher re-applying this render on returning home gets a new StackView
        // (setAdapter -> showOnly(0)) instead of a data change on the old one, which left the
        // front card undrawn until the next swipe (glance_stack_body.xml).
        val body = RemoteViews(context.packageName, R.layout.glance_stack_body)
        body.removeAllViews(R.id.stack_empty)
        body.addView(R.id.stack_empty, pageViews(context, pages, 0, kind, widgetSize.width, colors, prefs, Taps.DIRECT))
        val items = RemoteViews.RemoteCollectionItems.Builder().setHasStableIds(true).setViewTypeCount(1)
        val used = HashSet<Long>()
        pages.forEachIndexed { index, target ->
            val id = target?.id ?: DATE_ID
            val item = RemoteViews(context.packageName, R.layout.glance_stack_item)
            item.setViewLayoutWidth(R.id.stack_item_root, size.width, TypedValue.COMPLEX_UNIT_DIP)
            item.setViewLayoutHeight(R.id.stack_item_root, size.height, TypedValue.COMPLEX_UNIT_DIP)
            item.removeAllViews(R.id.stack_card)
            item.addView(R.id.stack_card, pageViews(context, pages, index, kind, widgetSize.width, colors, prefs, Taps.STACK))
            item.setOnClickFillInIntent(R.id.stack_item_root, GlanceButtonActivity.openFillIn(id))
            val hash = id.hashCode().toLong()
            val stableId = if (used.add(hash)) hash else (1L shl 40) + index // same id twice: keep both
            items.addItem(stableId, item)
        }
        root.removeAllViews(R.id.stack_host)
        root.addView(R.id.stack_host, body)
        // The collection actions go on the root, after the addView, never on the nested body:
        // a launcher applies the views asynchronously (Launcher3 / Origami set an executor on
        // the host view), and a nested RemoteViews' actions are then applied with the view it
        // is added into as their root parent, not the AppWidgetHostView. setRemoteAdapter
        // refuses anything else ("setRemoteAdapter can only be used for AppWidgets",
        // RemoteViews.SetRemoteCollectionItemListAdapterAction.apply), so the StackView got no
        // adapter, the empty view (the front card) showed, and nothing swiped (84f6d10, 29 Dec).
        // On the root they run with the host as root parent once the new body is in place; a
        // reapply inserts the new body before the old one (removed at the end of the apply),
        // so findViewById reaches the new StackView and its empty view.
        root.setRemoteAdapter(R.id.glance_stack, items.build())
        root.setPendingIntentTemplate(R.id.glance_stack, GlanceButtonActivity.template(context))
        root.setEmptyView(R.id.glance_stack, R.id.stack_empty)
        return root
    }

    /**
     * Origami's plate is a 2-row Glance option: one plate behind the whole widget (every page, and
     * in wide layouts B and C the card and the tiles alike), in the system neutral tone that backs
     * the text, as Origami's frosted plate (GlanceBoldView.plateDrawable). A widget can't blur what
     * is behind it (RemoteViews has no render effects), so the frost is a tinted plate at the
     * plate opacity setting with a sheen and a hairline light edge over it (glance_plate_frost).
     */
    private fun plate(root: RemoteViews, bold: Boolean, colors: Colors, prefs: Preferences) {
        val plate = bold && prefs[GlancePrefs.boldPlate]
        root.setViewVisibility(R.id.glance_plate, if (plate) View.VISIBLE else View.GONE)
        root.setViewVisibility(R.id.glance_frost, if (plate) View.VISIBLE else View.GONE)
        if (plate) {
            root.setInt(R.id.glance_plate, "setColorFilter", colors.plate)
            root.setInt(R.id.glance_plate, "setImageAlpha", prefs[GlancePrefs.plateOpacity].coerceIn(0, 100) * 255 / 100)
            // The frost reads on a dark plate; over a light one (dark text) it is fainter.
            root.setInt(R.id.glance_frost, "setImageAlpha", if (colors.darkText) FROST_ALPHA_LIGHT_PLATE else 255)
        }
    }

    /**
     * One page: the card at [index] of [pages] drawn as [kind], its dots, and in wide layouts B and C
     * its tiles; with Taps paging the tap zones under the card too. Everything that changes with the
     * card in front is on its page, so every paging mode moves them together.
     */
    private fun pageViews(
        context: Context,
        pages: List<SmartspaceTarget?>,
        index: Int,
        kind: GlanceWide.Kind,
        widthDp: Float,
        colors: Colors,
        prefs: Preferences,
        taps: Taps,
        widgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID,
    ): RemoteViews {
        val layout = when (kind) {
            GlanceWide.Kind.WIDE_TILES -> R.layout.glance_page_tiles
            GlanceWide.Kind.DASHBOARD -> R.layout.glance_page_dash
            else -> R.layout.glance_page
        }
        val target = pages[index]
        val views = RemoteViews(context.packageName, layout)
        views.removeAllViews(R.id.page_card)
        views.addView(R.id.page_card, cardFor(context, target, index, pages.size, kind, widthDp, colors, taps, widgetId))
        // The 1-row card keeps its dots beside its text (glance_card.xml); the others' are the page's.
        dots(context, views, index, if (kind == GlanceWide.Kind.ONE_ROW) 1 else pages.size, colors, taps, widgetId)
        views.setViewVisibility(R.id.page_zones, if (taps == Taps.PAGED) View.VISIBLE else View.GONE)
        if (taps == Taps.PAGED) {
            views.setOnClickPendingIntent(R.id.zone_prev, scrollIntent(context, widgetId, delta = -1))
            views.setOnClickPendingIntent(R.id.zone_next, scrollIntent(context, widgetId, delta = 1))
            // The middle opens the card (the date: the calendar); a card with nothing to open pages on.
            val open = tapIntent(context, target)
                ?: if (isDateCard(target)) calendarIntent(context) else scrollIntent(context, widgetId, delta = 1)
            views.setOnClickPendingIntent(R.id.zone_open, open)
        }
        tiles(context, views, pages, index, kind, widthDp, colors, prefs, taps)
        return views
    }

    /**
     * The page dots (glance_page*.xml): inside the plate at its bottom-left, in line with the card's
     * text, as Origami's (build 349); one lit for the page's own card. With Taps paging a dot jumps to
     * its card; otherwise they only show where you are.
     */
    private fun dots(context: Context, views: RemoteViews, index: Int, count: Int, colors: Colors, taps: Taps, widgetId: Int) {
        val shown = count > 1
        views.setViewVisibility(R.id.page_dots, if (shown) View.VISIBLE else View.GONE)
        if (!shown) return
        DOTS.forEachIndexed { i, id ->
            views.setViewVisibility(id, if (i < count) View.VISIBLE else View.GONE)
            if (i >= count) return@forEachIndexed
            views.setInt(id, "setColorFilter", colors.primary)
            views.setInt(id, "setImageAlpha", if (i == index) 255 else 90)
            if (taps == Taps.PAGED && i != index) views.setOnClickPendingIntent(id, scrollIntent(context, widgetId, page = i))
        }
        views.setContentDescription(R.id.page_dots, context.getString(R.string.glance_card_position, index + 1, count))
    }

    /** The wide layouts' gap between the card and the tiles, in dp. */
    private fun gapDp(context: Context): Float =
        context.resources.getDimension(R.dimen.glance_wide_gap) / context.resources.displayMetrics.density

    /**
     * Wide B and C: the tiles of the page whose card is [current] ([GlanceWide.tiles]): the other
     * cards in one order that paging never changes, the pinned sources first with Pinned. A tile
     * opens its card. With the plate setting on, the tiles
     * sit on the widget's one plate as a light tint only (Origami's tint-only small cards on its
     * frosted plate, never a second plate); while it is off each gets a soft plate of its own
     * ("Tile plates", on by default). Each tile's line is fitted whole to the tile's width.
     */
    private fun tiles(
        context: Context,
        root: RemoteViews,
        pages: List<SmartspaceTarget?>,
        current: Int,
        kind: GlanceWide.Kind,
        widgetWidthDp: Float,
        colors: Colors,
        prefs: Preferences,
        taps: Taps,
    ) {
        if (kind.tiles == 0) return
        val sources = pages.map { sourceOf(it) }
        val picked = GlanceWide.tiles(sources, current, kind.tiles, prefs[GlancePrefs.wideTiles], prefs[GlancePrefs.widePinned])
        val opacity = prefs[GlancePrefs.plateOpacity].coerceIn(10, 90)
        val plateAlpha = when {
            prefs[GlancePrefs.boldPlate] -> TILE_TINT_ALPHA
            prefs[GlancePrefs.widePlate] -> opacity * 255 * GlanceWide.SOFT_PLATE_SHARE_PERCENT / 10_000
            else -> null
        }
        val tileWidth = GlanceTextRoom.tileWidthDp(kind, widgetWidthDp, gapDp(context))
        TILES.take(kind.tiles).forEachIndexed { i, slot ->
            root.removeAllViews(slot)
            val index = picked.getOrNull(i)
            // An empty tile keeps its place, so the others keep their size.
            root.setViewVisibility(slot, if (index != null) View.VISIBLE else View.INVISIBLE)
            if (index == null) return@forEachIndexed
            val target = pages[index]
            root.addView(
                slot,
                GlanceWideViews.tile(
                    context,
                    target,
                    colors = colors,
                    plateAlpha = plateAlpha,
                    // A Stack swipe item takes taps only through fill-ins on the stack's template.
                    open = if (taps == Taps.STACK) null else openIntent(context, target),
                    openFillIn = if (taps == Taps.STACK) GlanceButtonActivity.openFillIn(target?.id ?: DATE_ID) else null,
                    widthDp = tileWidth,
                    dateFormats = dateFormats,
                ),
            )
        }
    }

    /**
     * What a card itself says, which its wide panel leaves out ([GlanceWide.dedupe]): the header's
     * title and subtitle, and the 2-row headline and support line when its source sets them.
     */
    fun shownTexts(target: SmartspaceTarget): List<CharSequence?> =
        listOf(
            target.headerAction?.title,
            // Enhanced Glance: a subtitle's low parts may be dropped to fit, so the panel keeps them.
            target.headerAction?.shownSubtitle,
            target.bold?.headline,
            target.bold?.let { b -> GlanceSubtitle.partsFor(b.support, b.supportParts)?.let { GlanceSubtitle.shown(it) } ?: b.support },
        )

    /** The source a page's card came from, for pinned tiles; the plain date card counts as the weather's. */
    private fun sourceOf(target: SmartspaceTarget?): String =
        target?.source?.ifEmpty { null } ?: if (isDateCard(target)) WEATHER_SOURCE else ""

    /** The weather's source name ([GlancePrefs.widePinned] holds it by default). */
    const val WEATHER_SOURCE = "WeatherProvider"

    /** A card drawn as [kind] wants: 1-row, 2-row, or the wide card (compact beside B's tiles). */
    private fun cardFor(
        context: Context,
        target: SmartspaceTarget?,
        index: Int,
        count: Int,
        kind: GlanceWide.Kind,
        widgetWidthDp: Float,
        colors: Colors,
        taps: Taps,
        widgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID,
    ): RemoteViews = when (kind) {
        GlanceWide.Kind.ONE_ROW -> card(context, target, index, count, false, widgetWidthDp, colors, taps, widgetId)
        GlanceWide.Kind.BOLD -> card(context, target, index, count, true, widgetWidthDp, colors, taps, widgetId)
        GlanceWide.Kind.WIDE_TILES, GlanceWide.Kind.WIDE_CARD, GlanceWide.Kind.DASHBOARD ->
            wideCard(context, target, index, count, kind, widgetWidthDp, colors, taps, widgetId)
    }

    /**
     * The wide card: the 2-row card on the left (its pips and buttons as ever) and the card's
     * detail panel on the right ([SmartspaceTarget.wide], [GlanceWideViews.panel]); a card with no
     * panel is the 2-row card at full width.
     */
    private fun wideCard(
        context: Context,
        target: SmartspaceTarget?,
        index: Int,
        count: Int,
        kind: GlanceWide.Kind,
        widgetWidthDp: Float,
        colors: Colors,
        taps: Taps,
        widgetId: Int,
    ): RemoteViews {
        val compact = kind == GlanceWide.Kind.WIDE_TILES
        val root = RemoteViews(context.packageName, if (compact) R.layout.glance_wide_card_compact else R.layout.glance_wide_card)
        val room = if (compact) GlanceWide.ROOM_COMPACT else GlanceWide.ROOM_FULL
        // The panel shows more than the card beside it: what the card's title or subtitle says is left out.
        val detail = target?.let { GlanceWide.dedupe(it.wide, shownTexts(it)) }
        val panel = runCatching { GlanceWideViews.panel(context, detail, colors, room) }.getOrNull()
        val cardWidth = GlanceTextRoom.cardWidthDp(kind, widgetWidthDp, gapDp(context), panel = panel != null)
        root.removeAllViews(R.id.wide_left)
        root.addView(R.id.wide_left, card(context, target, index, count, true, cardWidth, colors, taps, widgetId, wideLeft = true))
        root.removeAllViews(R.id.wide_panel)
        root.setViewVisibility(R.id.wide_panel, if (panel != null) View.VISIBLE else View.GONE)
        panel?.let { root.addView(R.id.wide_panel, it) }
        // One card or auto-rotate: the panel's side opens the card too.
        if (taps == Taps.DIRECT) openIntent(context, target)?.let { root.setOnClickPendingIntent(R.id.wide_card_root, it) }
        return root
    }

    /** A page tap: by [delta] (a zone), or to [page] (a dot). */
    private fun scrollIntent(context: Context, widgetId: Int, delta: Int = 0, page: Int? = null): PendingIntent {
        val intent = Intent(context, GlanceWidgetProvider::class.java)
            .setAction(GlanceWidgetProvider.ACTION_SCROLL)
            .setData(Uri.parse(if (page != null) "enhancedglance://scroll/$widgetId/page/$page" else "enhancedglance://scroll/$widgetId/$delta"))
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
        if (page != null) intent.putExtra(GlanceWidgetProvider.EXTRA_PAGE, page) else intent.putExtra(GlanceWidgetProvider.EXTRA_DELTA, delta)
        return PendingIntent.getBroadcast(context, widgetId, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun calendarIntent(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        REQUEST_CALENDAR,
        openCalendarIntent(),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    // The weather's date card has no title; golden hour shares its feature type but is a card of its own.
    internal fun isDateCard(target: SmartspaceTarget?) =
        target == null ||
            (target.featureType == SmartspaceTarget.FeatureType.FEATURE_WEATHER && target.headerAction?.title.isNullOrEmpty())

    private fun card(
        context: Context,
        target: SmartspaceTarget?,
        index: Int,
        count: Int,
        bold: Boolean,
        widthDp: Float,
        colors: Colors,
        taps: Taps,
        widgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID,
        wideLeft: Boolean = false,
    ): RemoteViews {
        val isDate = isDateCard(target)
        // The card's own width: the widget's, or the wide card's left side ([wideCard] works it out).
        val cardWidth = if (wideLeft) widthDp else GlanceTextRoom.cardWidthDp(if (bold) GlanceWide.Kind.BOLD else GlanceWide.Kind.ONE_ROW, widthDp, 0f, false)
        val layout = when {
            bold && isDate -> R.layout.glance_bold_date
            bold -> R.layout.glance_bold_card
            isDate -> R.layout.glance_card_date
            else -> R.layout.glance_card
        }
        val views = RemoteViews(context.packageName, layout)
        when {
            bold && isDate -> bindBoldDate(context, views, target, colors)
            bold -> bindBold(context, views, target!!, cardWidth, colors)
            isDate -> bindDate(context, views, target, colors)
            else -> bindCard(context, views, target!!, cardWidth, colors)
        }
        // The 1-row card's dots are its own; the 2-row card's are its page's ([dots]).
        if (!bold) bindPips(context, views, index, count, colors)
        if (!isDate) bindButtons(context, views, target!!, colors, taps)
        // The card opens its action; the date opens the calendar, like Origami's.
        when (taps) {
            Taps.DIRECT -> {
                tapIntent(context, target)?.let { views.setOnClickPendingIntent(R.id.card_root, it) }
                if (isDate) {
                    val calendar = calendarIntent(context)
                    views.setOnClickPendingIntent(R.id.date, calendar)
                    if (target == null) views.setOnClickPendingIntent(R.id.card_root, calendar)
                }
            }
            // Paged: the zone under the card opens it; a dot jumps to its card.
            Taps.PAGED -> if (count > 1 && !bold) {
                PIPS.take(count).forEachIndexed { i, id ->
                    if (i != index) views.setOnClickPendingIntent(id, scrollIntent(context, widgetId, page = i))
                }
            }
            // Stack: the item's fill-in intent opens the card ([stack]); the dots only show the place.
            Taps.STACK -> Unit
        }
        return views
    }

    /** BcSmartspaceCard.setSmartspaceTarget for the 1-row Glance. */
    private fun bindCard(context: Context, views: RemoteViews, target: SmartspaceTarget, cardWidthDp: Float, colors: Colors) {
        val header = target.headerAction
        var title: CharSequence? = header?.title
        var subtitle = header?.subtitle
        val hasTitle = !title.isNullOrEmpty()
        val hasSubtitle = !subtitle.isNullOrEmpty()
        if (!hasTitle) title = subtitle
        // The icon goes before the title when there is only one line, else before the subtitle.
        val iconOnTitle = hasTitle != hasSubtitle
        if (!hasTitle || !hasSubtitle) subtitle = null
        // Enhanced Glance: a subtitle in parts is fitted whole to the row's width (no "…" mid-word).
        val parts = header?.fittableSubtitle
        if (subtitle != null && parts != null) {
            val room = GlanceTextRoom.subtitleRoomDp(cardWidthDp, icon = !iconOnTitle && header?.icon != null, buttonsDp = buttonsWidthDp(context, target))
            subtitle = fit(context, parts, room, TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, SUBTITLE_SP, context.resources.displayMetrics))
        }
        views.setTextViewText(R.id.title, title)
        views.setTextColor(R.id.title, colors.primary)
        // A running countdown ("Timer · 4:32 left") is a Chronometer the system ticks.
        val format = header?.extras?.getString(GlanceTimers.EXTRA_TITLE_FORMAT)
        val endsAt = target.bold?.countdownEndsAt
        val counting = hasTitle && format != null && endsAt != null && endsAt > System.currentTimeMillis()
        views.setViewVisibility(R.id.title, if (counting) View.GONE else View.VISIBLE)
        views.setViewVisibility(R.id.title_chrono, if (counting) View.VISIBLE else View.GONE)
        if (counting) {
            views.setChronometer(R.id.title_chrono, chronometerBase(endsAt!!), format, true)
            views.setChronometerCountDown(R.id.title_chrono, true)
            views.setTextColor(R.id.title_chrono, colors.primary)
        }
        header?.contentDescription?.let { views.setContentDescription(R.id.title, it) }
        setIcon(views, R.id.title_icon, if (iconOnTitle) header?.icon else null, colors.primary, target)
        views.setTextViewText(R.id.subtitle, subtitle)
        views.setTextColor(R.id.subtitle, colors.secondary)
        views.setViewVisibility(R.id.subtitle_row, if (subtitle.isNullOrEmpty()) View.GONE else View.VISIBLE)
        setIcon(views, R.id.subtitle_icon, if (!iconOnTitle && !subtitle.isNullOrEmpty()) header?.icon else null, colors.primary, target)
    }

    /** The date card: the date, the weather icon and temperature under it. */
    private fun bindDate(context: Context, views: RemoteViews, target: SmartspaceTarget?, colors: Colors) {
        setDateFormat(views)
        views.setTextColor(R.id.date, colors.primary)
        val header = target?.headerAction
        val temp = header?.subtitle?.takeIf { it.isNotEmpty() }
        views.setTextViewText(R.id.subtitle, temp)
        views.setTextColor(R.id.subtitle, colors.primary)
        header?.contentDescription?.let { views.setContentDescription(R.id.subtitle, it) }
        views.setViewVisibility(R.id.subtitle_row, if (temp == null) View.GONE else View.VISIBLE)
        setIcon(views, R.id.subtitle_icon, if (temp != null) header?.icon else null, null, target)
    }

    /** GlanceBoldView.bind for a card. */
    private fun bindBold(context: Context, views: RemoteViews, target: SmartspaceTarget, cardWidthDp: Float, colors: Colors) {
        val content = GlanceBold.contentOf(context, target)
        // Enhanced Glance: a support line in parts is fitted whole to its width (no "…" mid-word).
        val support: CharSequence? = content.supportParts?.let { parts ->
            val room = GlanceTextRoom.supportRoomDp(
                cardWidthDp,
                icon = content.supportIcon != null,
                visuals = content.visuals.size,
                tonal = content.visualStyle == GlanceBold.VisualStyle.TONAL,
            )
            fit(context, parts, room, context.resources.getDimension(R.dimen.glance_bold_support_size))
        } ?: content.support
        val eyebrow = listOfNotNull(content.eyebrow, content.sample).joinToString(GlanceBold.SEPARATOR).ifEmpty { null }
        views.setViewVisibility(R.id.eyebrow_row, if (eyebrow != null) View.VISIBLE else View.GONE)
        views.setTextViewText(R.id.eyebrow, eyebrow)
        views.setTextColor(R.id.eyebrow, colors.accent)
        setIcon(views, R.id.eyebrow_icon, if (eyebrow != null) content.eyebrowIcon else null, colors.accent, target)

        views.setTextViewText(R.id.headline, content.headline)
        views.setTextColor(R.id.headline, colors.primary)
        // Origami's view counts a running countdown down by itself; here a Chronometer does.
        val endsAt = content.countdownEndsAt
        val counting = endsAt != null && endsAt > System.currentTimeMillis()
        views.setViewVisibility(R.id.headline, if (counting) View.GONE else View.VISIBLE)
        views.setViewVisibility(R.id.headline_chrono, if (counting) View.VISIBLE else View.GONE)
        if (counting) {
            views.setChronometer(R.id.headline_chrono, chronometerBase(endsAt!!), null, true)
            views.setChronometerCountDown(R.id.headline_chrono, true)
            views.setTextColor(R.id.headline_chrono, colors.primary)
        }

        val progress = content.progress
        views.setViewVisibility(R.id.progress, if (progress != null) View.VISIBLE else View.GONE)
        if (progress != null) {
            views.setProgressBar(R.id.progress, 1000, (progress.coerceIn(0f, 1f) * 1000).toInt(), false)
            views.setColorStateList(R.id.progress, "setProgressTintList", ColorStateList.valueOf(colors.accent))
            views.setColorStateList(
                R.id.progress,
                "setProgressBackgroundTintList",
                ColorStateList.valueOf(withAlpha(colors.accent, 0x55)),
            )
        }

        views.setTextViewText(R.id.support, support)
        views.setTextColor(R.id.support, colors.secondary)
        views.setViewVisibility(R.id.support_row, if (support.isNullOrEmpty()) View.GONE else View.VISIBLE)
        setIcon(views, R.id.support_icon, content.supportIcon, null, target)

        val visuals = content.visuals.take(2)
        val tonal = content.visualStyle == GlanceBold.VisualStyle.TONAL
        views.setViewVisibility(R.id.visual_tonal, if (tonal && visuals.isNotEmpty()) View.VISIBLE else View.GONE)
        if (tonal && visuals.isNotEmpty()) {
            views.setImageViewIcon(R.id.visual_tonal, visuals[0])
            views.setInt(R.id.visual_tonal, "setColorFilter", colors.accent)
        }
        val plain = content.visualStyle == GlanceBold.VisualStyle.PLAIN
        listOf(R.id.visual_1, R.id.visual_2).forEachIndexed { i, id ->
            val icon = if (!tonal) visuals.getOrNull(i) else null
            views.setViewVisibility(id, if (icon != null) View.VISIBLE else View.GONE)
            if (icon == null) return@forEachIndexed
            views.setImageViewIcon(id, icon)
            // Origami's GlanceBoldView.styleVisual (PLAIN): a crest that barely shows over the
            // wallpaper (a navy crest on a dark one) gets a soft light disc behind it (a dark disc
            // over light wallpapers), the crest inset 13% of the visual's size inside it.
            val darkBackdrop = !colors.darkText
            if (plain && GlanceCrestContrast.needsBacking(context, icon, darkBackdrop)) {
                views.setInt(id, "setBackgroundResource", if (darkBackdrop) R.drawable.glance_crest_disc_light else R.drawable.glance_crest_disc_dark)
                val size = context.resources.getDimensionPixelSize(R.dimen.glance_bold_visual_pair_size)
                val pad = Math.round(size * GlanceCrestContrast.PAD_FRACTION)
                views.setViewPadding(id, pad, pad, pad, pad)
            } else {
                views.setInt(id, "setBackgroundResource", 0)
                views.setViewPadding(id, 0, 0, 0, 0)
            }
        }
    }

    /** GlanceBold's date card: a huge date, the weather icon and temperature under it. */
    private fun bindBoldDate(context: Context, views: RemoteViews, target: SmartspaceTarget?, colors: Colors) {
        setDateFormat(views)
        views.setTextColor(R.id.date, colors.primary)
        val header = target?.headerAction
        val temp = header?.subtitle?.takeIf { it.isNotEmpty() }
        views.setTextViewText(R.id.support, temp)
        views.setTextColor(R.id.support, colors.primary)
        header?.contentDescription?.let { views.setContentDescription(R.id.support, it) }
        views.setViewVisibility(R.id.support_row, if (temp == null) View.GONE else View.VISIBLE)
        setIcon(views, R.id.support_icon, if (temp != null) header?.icon else null, null, target)
    }

    /** GlanceSubtitle (styles_glance.xml): the 1-row subtitle's size. */
    private const val SUBTITLE_SP = 14f

    /** glance_card.xml / styles_glance.xml GlanceButton: 13sp medium, 12dp padding each side, 6dp apart. */
    private const val BUTTON_SP = 13f
    private const val BUTTON_PADDING_DP = 24f
    private const val BUTTON_GAP_DP = 6f

    /** A little slack for the launcher's own font metrics and the text's shadow. */
    private const val FIT_SLACK = 0.97f

    /** [parts] fitted whole into [roomDp] at [textSizePx] in the platform's sans-serif (GlanceText), [bold] for a tile's title. */
    internal fun fit(context: Context, parts: List<GlanceSubtitle.Part>, roomDp: Float, textSizePx: Float, bold: Boolean = false): String {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = textSizePx
            typeface = Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
        }
        val room = roomDp * context.resources.displayMetrics.density * FIT_SLACK
        return GlanceSubtitle.fit(parts, room, { paint.measureText(it) })
    }

    /** The 1-row card's buttons beside its subtitle (glance_card.xml), in dp. */
    private fun buttonsWidthDp(context: Context, target: SmartspaceTarget): Float {
        val buttons = target.glanceButtons.take(2)
        if (buttons.isEmpty()) return 0f
        val metrics = context.resources.displayMetrics
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, BUTTON_SP, metrics)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        return buttons.sumOf { (paint.measureText(it.label) / metrics.density + BUTTON_PADDING_DP + BUTTON_GAP_DP).toDouble() }.toFloat()
    }

    /**
     * Origami's tonal pill buttons (posted cards, Now Playing): a tap is a broadcast to
     * GlanceActionReceiver, or GlanceButtonActivity when the button asks first (and in the stack).
     */
    private fun bindButtons(context: Context, views: RemoteViews, target: SmartspaceTarget, colors: Colors, taps: Taps) {
        val buttons = target.glanceButtons.take(2)
        val buttonIds = GlanceBundles.buttonIds(target.glanceButtons)
        views.setViewVisibility(R.id.buttons, if (buttons.isNotEmpty()) View.VISIBLE else View.GONE)
        BUTTONS.forEachIndexed { i, id ->
            val button = buttons.getOrNull(i)
            views.setViewVisibility(id, if (button != null) View.VISIBLE else View.GONE)
            if (button == null) return@forEachIndexed
            // A ringing timer's Stop is the one to press: set in bold (a widget's text takes only framework spans)
            views.setTextViewText(
                id,
                if (button.primary) {
                    android.text.SpannableString(button.label).apply {
                        setSpan(android.text.style.StyleSpan(Typeface.BOLD), 0, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                } else {
                    button.label
                },
            )
            views.setTextColor(id, colors.primary)
            views.setInt(id, "setBackgroundResource", if (colors.darkText) R.drawable.glance_button_pill_dark else R.drawable.glance_button_pill)
            if (taps == Taps.STACK) {
                views.setOnClickFillInIntent(id, GlanceButtonActivity.buttonFillIn(target.id, buttonIds[i]))
            } else {
                views.setOnClickPendingIntent(id, GlanceActionReceiver.buttonPending(context, target, i))
            }
        }
    }

    private fun bindPips(context: Context, views: RemoteViews, index: Int, count: Int, colors: Colors) {
        views.setViewVisibility(R.id.pips, if (count > 1) View.VISIBLE else View.GONE)
        PIPS.forEachIndexed { i, id ->
            views.setViewVisibility(id, if (i < count && count > 1) View.VISIBLE else View.GONE)
            views.setInt(id, "setColorFilter", colors.primary)
            views.setInt(id, "setImageAlpha", if (i == index) 255 else 90)
        }
        // TalkBack reads the dots once, as where this card is ("Card 2 of 5"); the dots themselves are
        // hidden from it, and the previous / next / open zones are its actions.
        if (count > 1) views.setContentDescription(R.id.pips, context.getString(R.string.glance_card_position, index + 1, count))
    }

    /** The date's TextClock formats for this render: (12-hour, 24-hour). Set by [build]. */
    private var dateFormats: Pair<String, String> = "EEE d MMM" to "EEE d MMM"

    /**
     * Origami's IcuDateTextView patterns, on a TextClock so it ticks over by itself: "EEEMMMd"
     * ("Tue 29 Dec"), or with "Show time" the time ("HH:mm" / "hh:mm aa", by the time format
     * setting) and with "Show date" the date after it (" dd MMMM"). TextClock only knows the
     * Gregorian calendar, so for Persian and Lunar the text is formatted here (android.icu) as a
     * quoted literal and the widget redraws when it changes ([nextDateChange]).
     */
    fun dateFormats(context: Context, prefs: Preferences, now: Long): Pair<String, String> {
        val showTime = prefs[GlancePrefs.showTime]
        val showDate = prefs[GlancePrefs.showDate]
        val calendar = prefs[GlancePrefs.calendar]
        val format = prefs[GlancePrefs.timeFormat]
        fun skeleton(h24: Boolean): String = if (showTime) {
            (if (h24) "HH:mm" else "hh:mm aa") + if (showDate) " dd MMMM" else ""
        } else {
            "EEEMMMd"
        }
        val (s12, s24) = when (format) {
            "12_hour_format" -> skeleton(false) to skeleton(false)
            "24_hour_format" -> skeleton(true) to skeleton(true)
            else -> skeleton(false) to skeleton(true)
        }
        if (calendar == "persian" || calendar == "lunar") {
            val h24 = when (format) {
                "12_hour_format" -> false
                "24_hour_format" -> true
                else -> DateFormat.is24HourFormat(context)
            }
            val locale = if (calendar == "persian") {
                android.icu.util.ULocale("fa_IR@calendar=persian")
            } else {
                android.icu.util.ULocale("zh@calendar=chinese")
            }
            val text = runCatching {
                android.icu.text.DateFormat.getInstanceForSkeleton(letters(if (h24) s24 else s12), locale).format(java.util.Date(now))
            }.getOrNull()
            if (text != null) {
                val literal = "'" + text.replace("'", "''") + "'"
                return literal to literal
            }
        }
        val locale = Locale.getDefault()
        return DateFormat.getBestDateTimePattern(locale, letters(s12)) to DateFormat.getBestDateTimePattern(locale, letters(s24))
    }

    /** When a Persian or Lunar date formatted by [dateFormats] next changes; null for a ticking TextClock. */
    fun nextDateChange(prefs: Preferences, now: Long): Long? {
        val calendar = prefs[GlancePrefs.calendar]
        if (calendar != "persian" && calendar != "lunar") return null
        if (prefs[GlancePrefs.showTime]) return now - now % 60_000L + 60_000L + 50
        val midnight = java.util.Calendar.getInstance().apply {
            timeInMillis = now
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
            add(java.util.Calendar.DAY_OF_MONTH, 1)
        }
        return midnight.timeInMillis + 50
    }

    /** A skeleton holds pattern letters only. */
    private fun letters(skeleton: String) = skeleton.filter { it.isLetter() }

    private fun setDateFormat(views: RemoteViews) {
        views.setCharSequence(R.id.date, "setFormat12Hour", dateFormats.first)
        views.setCharSequence(R.id.date, "setFormat24Hour", dateFormats.second)
    }

    /** Resource icons are tinted (weather icons and pictures are not), as BcSmartspaceCard does. */
    private fun setIcon(views: RemoteViews, id: Int, icon: Icon?, tint: Int?, target: SmartspaceTarget?) {
        views.setViewVisibility(id, if (icon != null) View.VISIBLE else View.GONE)
        if (icon == null) return
        views.setImageViewIcon(id, icon)
        val weather = target?.featureType == SmartspaceTarget.FeatureType.FEATURE_WEATHER
        val tintable = icon.type == Icon.TYPE_RESOURCE && !weather
        views.setInt(id, "setColorFilter", if (tintable && tint != null) tint else Color.TRANSPARENT)
    }

    /** What a tap on [target] opens: its own action, else the calendar for the date card. */
    internal fun openIntent(context: Context, target: SmartspaceTarget?): PendingIntent? =
        tapIntent(context, target) ?: if (isDateCard(target)) calendarIntent(context) else null

    private fun tapIntent(context: Context, target: SmartspaceTarget?): PendingIntent? {
        target ?: return null
        val action = listOfNotNull(target.headerAction, target.baseAction).firstOrNull { it.pendingIntent != null || it.intent != null }
            ?: return null
        return pendingFor(context, action, target.id)
    }

    private fun pendingFor(context: Context, action: SmartspaceAction, key: String): PendingIntent? {
        action.pendingIntent?.let { return it }
        val intent = action.intent ?: return null
        return PendingIntent.getActivity(
            context,
            key.hashCode() and 0x7fffffff,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    internal fun openCalendarIntent(): Intent = Intent(Intent.ACTION_VIEW).setData(
        ContentUris.appendId(
            CalendarContract.CONTENT_URI.buildUpon().appendPath("time"),
            System.currentTimeMillis(),
        ).build(),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)

    /** Light text with shadows by default; dark text where the wallpaper asks for it ("auto"). */
    internal fun colors(context: Context, mode: String): Colors {
        val dark = when (mode) {
            "dark" -> true
            "light" -> false
            else -> runCatching {
                val hints = WallpaperManager.getInstance(context).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)?.colorHints ?: 0
                hints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0
            }.getOrDefault(false)
        }
        return if (dark) {
            Colors(
                primary = 0xFF1F1F1F.toInt(),
                secondary = 0xDD1F1F1F.toInt(),
                accent = context.getColor(android.R.color.system_accent1_700),
                // Origami's plate tone: the system neutral that backs the text (GlanceBoldView.plateDrawable)
                plate = context.getColor(android.R.color.system_neutral1_50),
                darkText = true,
            )
        } else {
            Colors(
                primary = Color.WHITE,
                secondary = 0xEEFFFFFF.toInt(),
                accent = context.getColor(android.R.color.system_accent1_100),
                plate = context.getColor(android.R.color.system_neutral1_900),
                darkText = false,
            )
        }
    }

    /** A Chronometer's base (elapsed-realtime clock) for a countdown ending at wall-clock [endsAt]. */
    private fun chronometerBase(endsAt: Long): Long =
        GlanceTimers.chronometerBaseFor(endsAt, GlanceTimers.Clocks(System.currentTimeMillis(), SystemClock.elapsedRealtime()))

    private fun withAlpha(color: Int, alpha: Int) = (color and 0x00FFFFFF) or (alpha shl 24)

    private val BUTTONS = intArrayOf(R.id.button_1, R.id.button_2)
    private val TILES = intArrayOf(R.id.tile_0, R.id.tile_1, R.id.tile_2, R.id.tile_3)
    private val SLOTS = intArrayOf(
        R.id.page_0, R.id.page_1, R.id.page_2, R.id.page_3, R.id.page_4, R.id.page_5, R.id.page_6, R.id.page_7,
    )
    private val PIPS = intArrayOf(R.id.pip_0, R.id.pip_1, R.id.pip_2, R.id.pip_3, R.id.pip_4, R.id.pip_5, R.id.pip_6, R.id.pip_7)
    private val DOTS = intArrayOf(
        R.id.page_dot_0, R.id.page_dot_1, R.id.page_dot_2, R.id.page_dot_3,
        R.id.page_dot_4, R.id.page_dot_5, R.id.page_dot_6, R.id.page_dot_7,
    )

    /**
     * A tile on the widget's plate: a light tint of the plate's tone (Origami's tint-only small
     * cards, GlanceWideStyle.plate: 0x5C under its 0x33 frosted plate; a little less here, where the
     * plate itself is the plate opacity setting, 35% by default).
     */
    private const val TILE_TINT_ALPHA = 0x4D

    /** The frost over a light plate (dark text), where its white sheen would wash the text out. */
    private const val FROST_ALPHA_LIGHT_PLATE = 120
    private const val REQUEST_CALENDAR = 1
}
