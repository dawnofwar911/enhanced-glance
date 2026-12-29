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
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Icon
import android.provider.CalendarContract
import android.text.format.DateFormat
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import androidx.datastore.preferences.core.Preferences
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceBold
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceAction
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import java.util.Locale

/**
 * Enhanced Glance: draws the ranked cards as RemoteViews, in place of Origami's live views
 * (BcSmartspaceView / BcSmartspaceCard for the 1-row Glance, GlanceBoldView for the 2-row one).
 * The binding rules are BcSmartspaceCard's and GlanceBold.contentOf's; what a widget can't do
 * (rolling digits, Google Sans Flex axes, swiping) is left out.
 *
 * Responsive layouts let the launcher pick 1-row or bold 2-row as the widget is resized. When
 * more than one card is worth showing, a ViewFlipper rotates the top ones, front card first, and
 * each card carries the page dots with its own dot lit.
 */
object GlanceRenderer {

    const val MAX_PAGES = 4

    /** From this height (dp) the bold 2-row layout is used. */
    const val BOLD_MIN_HEIGHT_DP = 100f
    private const val MIN_WIDTH_DP = 180f
    private const val ONE_ROW_MIN_HEIGHT_DP = 40f

    private class Colors(val primary: Int, val secondary: Int, val accent: Int, val plate: Int, val darkText: Boolean)

    fun build(context: Context, targets: List<SmartspaceTarget>, prefs: Preferences): RemoteViews {
        val rotate = prefs[GlancePrefs.rotateSeconds].coerceIn(0, 60)
        val pages: List<SmartspaceTarget?> = (if (rotate > 0) targets.take(MAX_PAGES) else targets.take(1))
            .ifEmpty { listOf(null) } // nothing at all: the plain date card
        val colors = colors(context, prefs[GlancePrefs.textColor])
        return RemoteViews(
            mapOf(
                SizeF(MIN_WIDTH_DP, ONE_ROW_MIN_HEIGHT_DP) to root(context, pages, bold = false, rotate, colors, prefs),
                SizeF(MIN_WIDTH_DP, BOLD_MIN_HEIGHT_DP) to root(context, pages, bold = true, rotate, colors, prefs),
            ),
        )
    }

    private fun root(
        context: Context,
        pages: List<SmartspaceTarget?>,
        bold: Boolean,
        rotateSeconds: Int,
        colors: Colors,
        prefs: Preferences,
    ): RemoteViews {
        val flip = pages.size > 1
        val root = RemoteViews(context.packageName, if (flip) R.layout.glance_widget_flip else R.layout.glance_widget_static)
        root.removeAllViews(R.id.glance_pages)
        pages.forEachIndexed { index, target ->
            root.addView(R.id.glance_pages, card(context, target, index, pages.size, bold, colors))
        }
        if (flip) root.setInt(R.id.glance_pages, "setFlipInterval", rotateSeconds * 1000)
        // Origami's plate is a 2-row Glance option
        val plate = bold && prefs[GlancePrefs.boldPlate]
        root.setViewVisibility(R.id.glance_plate, if (plate) View.VISIBLE else View.GONE)
        if (plate) {
            root.setInt(R.id.glance_plate, "setColorFilter", colors.plate)
            root.setInt(R.id.glance_plate, "setImageAlpha", prefs[GlancePrefs.plateOpacity].coerceIn(0, 100) * 255 / 100)
        }
        return root
    }

    private fun card(context: Context, target: SmartspaceTarget?, index: Int, count: Int, bold: Boolean, colors: Colors): RemoteViews {
        val isDate = target == null || target.featureType == SmartspaceTarget.FeatureType.FEATURE_WEATHER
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
        bindPips(views, index, count, colors)
        // The card opens its action; the date opens the calendar, like Origami's.
        tapIntent(context, target)?.let { views.setOnClickPendingIntent(R.id.card_root, it) }
        if (isDate) {
            val calendar = PendingIntent.getActivity(
                context,
                REQUEST_CALENDAR,
                openCalendarIntent(),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            views.setOnClickPendingIntent(R.id.date, calendar)
            if (target == null) views.setOnClickPendingIntent(R.id.card_root, calendar)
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
            views.setColorStateList(R.id.visual_tonal, "setBackgroundTintList", ColorStateList.valueOf(withAlpha(colors.accent, 0x33)))
        }
        listOf(R.id.visual_1, R.id.visual_2).forEachIndexed { i, id ->
            val icon = if (!tonal) visuals.getOrNull(i) else null
            views.setViewVisibility(id, if (icon != null) View.VISIBLE else View.GONE)
            if (icon != null) views.setImageViewIcon(id, icon)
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

    private fun bindPips(views: RemoteViews, index: Int, count: Int, colors: Colors) {
        views.setViewVisibility(R.id.pips, if (count > 1) View.VISIBLE else View.GONE)
        PIPS.forEachIndexed { i, id ->
            views.setViewVisibility(id, if (i < count && count > 1) View.VISIBLE else View.GONE)
            views.setInt(id, "setColorFilter", colors.primary)
            views.setInt(id, "setImageAlpha", if (i == index) 255 else 90)
        }
    }

    /** Origami's skeleton "EEEMMMd" ("Tue 29 Dec"), on a TextClock so it ticks over by itself. */
    private fun setDateFormat(views: RemoteViews) {
        val pattern = DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEMMMd")
        views.setCharSequence(R.id.date, "setFormat12Hour", pattern)
        views.setCharSequence(R.id.date, "setFormat24Hour", pattern)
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

    private fun openCalendarIntent(): Intent = Intent(Intent.ACTION_VIEW).setData(
        ContentUris.appendId(
            CalendarContract.CONTENT_URI.buildUpon().appendPath("time"),
            System.currentTimeMillis(),
        ).build(),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)

    /** Light text with shadows by default; dark text where the wallpaper asks for it ("auto"). */
    private fun colors(context: Context, mode: String): Colors {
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

    private fun withAlpha(color: Int, alpha: Int) = (color and 0x00FFFFFF) or (alpha shl 24)

    private val PIPS = intArrayOf(R.id.pip_0, R.id.pip_1, R.id.pip_2, R.id.pip_3)
    private const val REQUEST_CALENDAR = 1
}
