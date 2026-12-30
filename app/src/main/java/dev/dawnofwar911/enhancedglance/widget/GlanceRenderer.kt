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
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceTimers
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceAction
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import java.util.Locale

/**
 * Enhanced Glance: draws the ranked cards as RemoteViews, in place of Origami's live views
 * (BcSmartspaceView / BcSmartspaceCard for the 1-row Glance, GlanceBoldView for the 2-row one).
 * The binding rules are BcSmartspaceCard's and GlanceBold.contentOf's; what a widget can't do
 * (rolling digits, Google Sans Flex axes, sideways paging) is left out.
 *
 * Responsive layouts let the launcher pick 1-row or bold 2-row as the widget is resized. When more
 * than one card is worth showing, the cards are pages, front card first, in Origami's pager order
 * (the ranker's front card, then by score), and each card carries the page dots with its own lit:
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
        if (pages.size == 1) return responsive { bold -> single(context, pages[0], bold, colors, prefs) }
        if (prefs[GlancePrefs.widgetPaging] == PAGING_STACK) {
            return RemoteViews(stackSizes(context, sizes).associateWith { size -> stack(context, pages, size, colors, prefs) })
        }
        if (prefs[GlancePrefs.autoRotate]) {
            val seconds = prefs[GlancePrefs.rotateSeconds].coerceIn(3, 30)
            return responsive { bold -> flipper(context, pages, bold, seconds, colors, prefs) }
        }
        val ids = pages.map { it?.id ?: DATE_ID }
        val now = System.currentTimeMillis()
        val current = GlancePager.current(context, widgetId, ids, now)
        val moved = scroll?.let { s ->
            val page = s.page ?: Math.floorMod(current + s.delta, pages.size)
            page.coerceIn(0, pages.size - 1).also { GlancePager.set(context, widgetId, ids[it], now) }
        }
        return responsive { bold -> paged(context, pages, bold, widgetId, moved ?: current, moved != null, colors, prefs) }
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
            append(progress).append('#')
            append(prefs.asMap().entries.map { "${it.key.name}=${it.value}" }.sorted()).append('#')
            append(sizes.map { "${Math.round(it.width)}x${Math.round(it.height)}" }).append('#')
            append(colors(context, prefs[GlancePrefs.textColor]).darkText).append('#')
            append(dateFormats(context, prefs, now)).append('#')
            append(config.locales).append(config.uiMode).append(config.densityDpi).append(config.fontScale)
            append(DateFormat.is24HourFormat(context))
        }
    }

    /** The classic two buckets: the launcher picks 1-row or bold 2-row as the widget is resized. */
    private fun responsive(make: (bold: Boolean) -> RemoteViews) = RemoteViews(
        mapOf(
            SizeF(MIN_WIDTH_DP, ONE_ROW_MIN_HEIGHT_DP) to make(false),
            SizeF(MIN_WIDTH_DP, BOLD_MIN_HEIGHT_DP) to make(true),
        ),
    )

    private fun single(context: Context, target: SmartspaceTarget?, bold: Boolean, colors: Colors, prefs: Preferences): RemoteViews {
        val root = RemoteViews(context.packageName, R.layout.glance_widget_static)
        root.removeAllViews(R.id.glance_pages)
        root.addView(R.id.glance_pages, card(context, target, 0, 1, bold, colors, Taps.DIRECT))
        plate(root, bold, colors, prefs)
        return root
    }

    private fun flipper(
        context: Context,
        pages: List<SmartspaceTarget?>,
        bold: Boolean,
        seconds: Int,
        colors: Colors,
        prefs: Preferences,
    ): RemoteViews {
        val root = RemoteViews(context.packageName, R.layout.glance_widget_flip)
        root.removeAllViews(R.id.glance_pages)
        pages.forEachIndexed { index, target ->
            root.addView(R.id.glance_pages, card(context, target, index, pages.size, bold, colors, Taps.DIRECT))
        }
        root.setInt(R.id.glance_pages, "setFlipInterval", seconds * 1000)
        plate(root, bold, colors, prefs)
        return root
    }

    /**
     * The paged widget: every card in its own slot of a ViewFlipper that never flips by itself,
     * only [page] visible. A plain render sets the slots' visibility (no animation, so a refresh
     * never blinks); a page tap ([animate]) calls setDisplayedChild, which fades the old card out
     * and then the new one in (glance_page_out / glance_page_in), one card per tap.
     */
    private fun paged(
        context: Context,
        pages: List<SmartspaceTarget?>,
        bold: Boolean,
        widgetId: Int,
        page: Int,
        animate: Boolean,
        colors: Colors,
        prefs: Preferences,
    ): RemoteViews {
        val root = RemoteViews(context.packageName, R.layout.glance_widget_pager)
        SLOTS.forEachIndexed { i, slot ->
            root.removeAllViews(slot)
            val target = pages.getOrNull(i)
            if (i < pages.size) {
                root.addView(slot, card(context, target, i, pages.size, bold, colors, Taps.PAGED, widgetId))
            }
            if (!animate) root.setViewVisibility(slot, if (i == page) View.VISIBLE else View.GONE)
        }
        if (animate) root.setDisplayedChild(R.id.glance_pages, page)
        root.setOnClickPendingIntent(R.id.zone_prev, scrollIntent(context, widgetId, delta = -1))
        root.setOnClickPendingIntent(R.id.zone_next, scrollIntent(context, widgetId, delta = 1))
        // The middle opens the card in view (the date: the calendar); a card with nothing to open pages on.
        val shown = pages[page]
        val open = tapIntent(context, shown)
            ?: if (isDateCard(shown)) calendarIntent(context) else scrollIntent(context, widgetId, delta = 1)
        root.setOnClickPendingIntent(R.id.zone_open, open)
        plate(root, bold, colors, prefs)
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
        val metrics = context.resources.displayMetrics
        val width = (metrics.widthPixels / metrics.density - 32f).coerceAtLeast(MIN_WIDTH_DP)
        return listOf(SizeF(width, ONE_ROW_MIN_HEIGHT_DP), SizeF(width, BOLD_MIN_HEIGHT_DP))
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
        size: SizeF,
        colors: Colors,
        prefs: Preferences,
    ): RemoteViews {
        val bold = size.height >= BOLD_MIN_HEIGHT_DP
        val root = RemoteViews(context.packageName, R.layout.glance_widget_stack)
        plate(root, bold, colors, prefs)
        // The stack is a nested RemoteViews added afresh on every apply (no stable id, so never
        // recycled): a launcher re-applying this render on returning home gets a new StackView
        // (setAdapter -> showOnly(0)) instead of a data change on the old one, which left the
        // front card undrawn until the next swipe (glance_stack_body.xml).
        val body = RemoteViews(context.packageName, R.layout.glance_stack_body)
        body.removeAllViews(R.id.stack_empty)
        body.addView(R.id.stack_empty, card(context, pages[0], 0, pages.size, bold, colors, Taps.DIRECT))
        val items = RemoteViews.RemoteCollectionItems.Builder().setHasStableIds(true).setViewTypeCount(1)
        val used = HashSet<Long>()
        pages.forEachIndexed { index, target ->
            val id = target?.id ?: DATE_ID
            val item = RemoteViews(context.packageName, R.layout.glance_stack_item)
            item.setViewLayoutWidth(R.id.stack_item_root, size.width, TypedValue.COMPLEX_UNIT_DIP)
            item.setViewLayoutHeight(R.id.stack_item_root, size.height, TypedValue.COMPLEX_UNIT_DIP)
            item.removeAllViews(R.id.stack_card)
            item.addView(R.id.stack_card, card(context, target, index, pages.size, bold, colors, Taps.STACK))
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

    // Origami's plate is a 2-row Glance option
    private fun plate(root: RemoteViews, bold: Boolean, colors: Colors, prefs: Preferences) {
        val plate = bold && prefs[GlancePrefs.boldPlate]
        root.setViewVisibility(R.id.glance_plate, if (plate) View.VISIBLE else View.GONE)
        if (plate) {
            root.setInt(R.id.glance_plate, "setColorFilter", colors.plate)
            root.setInt(R.id.glance_plate, "setImageAlpha", prefs[GlancePrefs.plateOpacity].coerceIn(0, 100) * 255 / 100)
        }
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

    internal fun isDateCard(target: SmartspaceTarget?) =
        target == null || target.featureType == SmartspaceTarget.FeatureType.FEATURE_WEATHER

    private fun card(
        context: Context,
        target: SmartspaceTarget?,
        index: Int,
        count: Int,
        bold: Boolean,
        colors: Colors,
        taps: Taps,
        widgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID,
    ): RemoteViews {
        val isDate = isDateCard(target)
        val layout = when {
            bold && isDate -> R.layout.glance_bold_date
            bold -> R.layout.glance_bold_card
            isDate -> R.layout.glance_card_date
            else -> R.layout.glance_card
        }
        val views = RemoteViews(context.packageName, layout)
        when {
            bold && isDate -> bindBoldDate(context, views, target, colors)
            bold -> bindBold(context, views, target!!, colors)
            isDate -> bindDate(context, views, target, colors)
            else -> bindCard(views, target!!, colors)
        }
        bindPips(context, views, index, count, colors)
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
            Taps.PAGED -> if (count > 1) {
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
    private fun bindCard(views: RemoteViews, target: SmartspaceTarget, colors: Colors) {
        val header = target.headerAction
        var title: CharSequence? = header?.title
        var subtitle = header?.subtitle
        val hasTitle = !title.isNullOrEmpty()
        val hasSubtitle = !subtitle.isNullOrEmpty()
        if (!hasTitle) title = subtitle
        // The icon goes before the title when there is only one line, else before the subtitle.
        val iconOnTitle = hasTitle != hasSubtitle
        if (!hasTitle || !hasSubtitle) subtitle = null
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
    private fun bindBold(context: Context, views: RemoteViews, target: SmartspaceTarget, colors: Colors) {
        val content = GlanceBold.contentOf(context, target)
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

        views.setTextViewText(R.id.support, content.support)
        views.setTextColor(R.id.support, colors.secondary)
        views.setViewVisibility(R.id.support_row, if (content.support.isNullOrEmpty()) View.GONE else View.VISIBLE)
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
            views.setTextViewText(id, button.label)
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
                plate = Color.WHITE,
                darkText = true,
            )
        } else {
            Colors(
                primary = Color.WHITE,
                secondary = 0xEEFFFFFF.toInt(),
                accent = context.getColor(android.R.color.system_accent1_100),
                plate = Color.BLACK,
                darkText = false,
            )
        }
    }

    /** A Chronometer's base (elapsed-realtime clock) for a countdown ending at wall-clock [endsAt]. */
    private fun chronometerBase(endsAt: Long): Long =
        SystemClock.elapsedRealtime() + (endsAt - System.currentTimeMillis())

    private fun withAlpha(color: Int, alpha: Int) = (color and 0x00FFFFFF) or (alpha shl 24)

    private val BUTTONS = intArrayOf(R.id.button_1, R.id.button_2)
    private val SLOTS = intArrayOf(
        R.id.page_0, R.id.page_1, R.id.page_2, R.id.page_3, R.id.page_4, R.id.page_5, R.id.page_6, R.id.page_7,
    )
    private val PIPS = intArrayOf(R.id.pip_0, R.id.pip_1, R.id.pip_2, R.id.pip_3, R.id.pip_4, R.id.pip_5, R.id.pip_6, R.id.pip_7)
    private const val REQUEST_CALENDAR = 1
}
