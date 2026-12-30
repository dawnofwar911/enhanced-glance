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

import android.app.PendingIntent
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Icon
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceBold
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceTimers
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import dev.dawnofwar911.enhancedglance.widget.GlanceRenderer

/**
 * Enhanced Glance: draws the wide layouts' parts as RemoteViews: a card's detail panel
 * ([GlanceWide.Detail], on the right of the wide card) and the tiles of layouts B and C. The
 * panels are text and small framework views only (rows, figures, hours, steps); charts are drawn
 * with framework views too ([GlanceWideCharts]). Nothing here takes taps: the card's tap zones lie under it.
 */
internal object GlanceWideViews {

    /** The panel for [detail], cut to [room]; null when there is nothing to show. */
    fun panel(context: Context, detail: GlanceWide.Detail?, colors: GlanceRenderer.Colors, room: GlanceWide.Room): RemoteViews? {
        return when (val d = GlanceWide.capped(detail, room) ?: return null) {
            is GlanceWide.Detail.Rows -> rows(context, d, colors)
            is GlanceWide.Detail.Stats -> stats(context, d, colors)
            is GlanceWide.Detail.Hourly -> hourly(context, d, colors)
            is GlanceWide.Detail.Steps -> steps(context, d, colors)
            is GlanceWide.Detail.Note -> note(context, d, colors)
            is GlanceWide.Detail.Chart -> GlanceWideCharts.panel(context, d, colors, room)
        }
    }

    private fun rows(context: Context, d: GlanceWide.Detail.Rows, colors: GlanceRenderer.Colors): RemoteViews {
        val root = RemoteViews(context.packageName, R.layout.glance_wide_rows)
        root.removeAllViews(R.id.wide_items)
        d.rows.forEach { root.addView(R.id.wide_items, row(context, it, colors)) }
        caption(root, d.caption, colors)
        return root
    }

    private fun row(context: Context, r: GlanceWide.Row, colors: GlanceRenderer.Colors): RemoteViews {
        val v = RemoteViews(context.packageName, R.layout.glance_wide_row)
        v.setViewVisibility(R.id.row_stripe, if (r.stripe != null) View.VISIBLE else View.GONE)
        r.stripe?.let { v.setInt(R.id.row_stripe, "setColorFilter", it) }
        text(v, R.id.row_lead, r.lead, if (r.accent) colors.accent else colors.primary)
        v.setViewVisibility(R.id.row_check, if (r.check) View.VISIBLE else View.GONE)
        if (r.check) v.setInt(R.id.row_check, "setColorFilter", if (r.trailingAccent) colors.accent else colors.secondary)
        v.setTextViewText(R.id.row_title, r.title)
        v.setTextColor(R.id.row_title, if (r.accent) colors.accent else colors.primary)
        text(v, R.id.row_sub, r.sub, colors.secondary)
        val fraction = r.fraction
        v.setViewVisibility(R.id.row_bar, if (fraction != null) View.VISIBLE else View.GONE)
        if (fraction != null) {
            v.setProgressBar(R.id.row_bar, 1000, (fraction.coerceIn(0f, 1f) * 1000).toInt(), false)
            v.setColorStateList(R.id.row_bar, "setProgressTintList", ColorStateList.valueOf(colors.accent))
            v.setColorStateList(R.id.row_bar, "setProgressBackgroundTintList", ColorStateList.valueOf(withAlpha(colors.primary, 0x40)))
        }
        val endsAt = r.endsAt
        val counting = endsAt != null && endsAt > System.currentTimeMillis()
        v.setViewVisibility(R.id.row_chrono, if (counting) View.VISIBLE else View.GONE)
        if (counting) {
            v.setChronometer(R.id.row_chrono, SystemClock.elapsedRealtime() + (endsAt!! - System.currentTimeMillis()), null, true)
            v.setChronometerCountDown(R.id.row_chrono, true)
            v.setTextColor(R.id.row_chrono, colors.primary)
        }
        text(v, R.id.row_trailing, if (counting) null else r.trailing, if (r.trailingAccent) colors.accent else colors.primary)
        return v
    }

    private fun stats(context: Context, d: GlanceWide.Detail.Stats, colors: GlanceRenderer.Colors): RemoteViews {
        val root = RemoteViews(context.packageName, R.layout.glance_wide_strip)
        root.removeAllViews(R.id.wide_items)
        d.stats.forEach { s -> root.addView(R.id.wide_items, stat(context, s, colors, d.boxed)) }
        chips(root, d.chips, colors)
        caption(root, d.caption, colors)
        return root
    }

    /** One figure (glance_wide_stat): its label, value and line under it; [boxed] on a tonal box. */
    internal fun stat(context: Context, s: GlanceWide.Stat, colors: GlanceRenderer.Colors, boxed: Boolean = false): RemoteViews {
        val v = RemoteViews(context.packageName, R.layout.glance_wide_stat)
        text(v, R.id.stat_label, s.label, colors.secondary)
        v.setTextViewText(R.id.stat_value, s.value)
        v.setTextColor(R.id.stat_value, if (s.accent) colors.accent else colors.primary)
        text(v, R.id.stat_sub, s.sub, colors.secondary)
        if (boxed) {
            v.setInt(R.id.stat_root, "setBackgroundResource", if (colors.darkText) R.drawable.glance_wide_box_dark else R.drawable.glance_wide_box)
            val pad = dp(context, 12)
            v.setViewPadding(R.id.stat_root, pad, pad, pad, pad)
        }
        return v
    }

    private fun hourly(context: Context, d: GlanceWide.Detail.Hourly, colors: GlanceRenderer.Colors): RemoteViews {
        val root = RemoteViews(context.packageName, R.layout.glance_wide_strip)
        root.removeAllViews(R.id.wide_items)
        d.hours.forEach { h ->
            val v = RemoteViews(context.packageName, R.layout.glance_wide_hour)
            v.setTextViewText(R.id.hour_label, h.label)
            v.setTextColor(R.id.hour_label, if (h.now) colors.primary else colors.secondary)
            v.setImageViewIcon(R.id.hour_icon, Icon.createWithResource(context, h.icon))
            v.setTextViewText(R.id.hour_temp, h.temp)
            v.setTextColor(R.id.hour_temp, colors.primary)
            // Invisible rather than gone when there is no chance of rain, so the hours line up.
            v.setViewVisibility(R.id.hour_extra, if (h.extra.isNullOrEmpty()) View.INVISIBLE else View.VISIBLE)
            v.setTextViewText(R.id.hour_extra, h.extra)
            v.setTextColor(R.id.hour_extra, colors.accent)
            root.addView(R.id.wide_items, v)
        }
        chips(root, emptyList(), colors)
        caption(root, null, colors)
        return root
    }

    private fun steps(context: Context, d: GlanceWide.Detail.Steps, colors: GlanceRenderer.Colors): RemoteViews {
        val root = RemoteViews(context.packageName, R.layout.glance_wide_strip)
        root.removeAllViews(R.id.wide_items)
        val dim = withAlpha(colors.primary, 0x55)
        d.steps.forEachIndexed { i, label ->
            val v = RemoteViews(context.packageName, R.layout.glance_wide_step)
            val reached = i <= d.current
            v.setInt(R.id.step_dot, "setColorFilter", if (i == d.current) colors.accent else if (reached) colors.primary else dim)
            // The line runs between the dots: none before the first or after the last.
            v.setViewVisibility(R.id.step_line_before, if (i == 0) View.INVISIBLE else View.VISIBLE)
            v.setViewVisibility(R.id.step_line_after, if (i == d.steps.lastIndex) View.INVISIBLE else View.VISIBLE)
            v.setInt(R.id.step_line_before, "setColorFilter", if (reached) colors.accent else dim)
            v.setInt(R.id.step_line_after, "setColorFilter", if (i < d.current) colors.accent else dim)
            v.setTextViewText(R.id.step_label, label)
            v.setTextColor(R.id.step_label, if (i == d.current) colors.primary else colors.secondary)
            root.addView(R.id.wide_items, v)
        }
        chips(root, emptyList(), colors)
        caption(root, d.caption, colors)
        return root
    }

    private fun note(context: Context, d: GlanceWide.Detail.Note, colors: GlanceRenderer.Colors): RemoteViews {
        val root = RemoteViews(context.packageName, R.layout.glance_wide_note)
        text(root, R.id.note_title, d.title, colors.primary)
        text(root, R.id.note_body, d.body, colors.secondary)
        chips(root, d.chips, colors)
        return root
    }

    internal fun caption(root: RemoteViews, caption: String?, colors: GlanceRenderer.Colors) =
        text(root, R.id.wide_caption, caption, colors.secondary)

    private fun chips(root: RemoteViews, chips: List<String>, colors: GlanceRenderer.Colors) {
        root.setViewVisibility(R.id.wide_chips, if (chips.isNotEmpty()) View.VISIBLE else View.GONE)
        CHIPS.forEachIndexed { i, id ->
            val chip = chips.getOrNull(i)
            root.setViewVisibility(id, if (chip != null) View.VISIBLE else View.GONE)
            if (chip == null) return@forEachIndexed
            root.setTextViewText(id, chip)
            root.setTextColor(id, colors.primary)
            root.setInt(id, "setBackgroundResource", if (colors.darkText) R.drawable.glance_button_pill_dark else R.drawable.glance_button_pill)
        }
    }

    internal fun text(v: RemoteViews, id: Int, text: CharSequence?, color: Int) {
        v.setViewVisibility(id, if (text.isNullOrEmpty()) View.GONE else View.VISIBLE)
        if (text.isNullOrEmpty()) return
        v.setTextViewText(id, text)
        v.setTextColor(id, color)
    }

    // -----------------------------------------------------------------------------------------
    // Tiles

    /**
     * One tile: the card's icon and its 1-row title and subtitle (layout B), or its eyebrow over the
     * 2-row headline and supporting line ([dashboard], layout C). The date card shows the live date
     * and the weather. [plateAlpha] (0..255) draws the tile's plate; [open] is what a tap opens.
     */
    fun tile(
        context: Context,
        target: SmartspaceTarget?,
        dashboard: Boolean,
        colors: GlanceRenderer.Colors,
        plateAlpha: Int?,
        open: PendingIntent?,
        dateFormats: Pair<String, String>,
    ): RemoteViews {
        val v = RemoteViews(context.packageName, R.layout.glance_wide_tile)
        v.setViewVisibility(R.id.tile_plate, if (plateAlpha != null) View.VISIBLE else View.GONE)
        if (plateAlpha != null) {
            v.setInt(R.id.tile_plate, "setColorFilter", colors.plate)
            v.setInt(R.id.tile_plate, "setImageAlpha", plateAlpha)
        }
        open?.let { v.setOnClickPendingIntent(R.id.tile_root, it) }
        val header = target?.headerAction
        val isDate = GlanceRenderer.isDateCard(target)
        val weather = target?.featureType == SmartspaceTarget.FeatureType.FEATURE_WEATHER
        val icon = header?.icon
        val tint = if (icon != null && icon.type == Icon.TYPE_RESOURCE && !weather) colors.accent else Color.TRANSPARENT

        var title: CharSequence?
        var sub: CharSequence?
        var eyebrow: CharSequence? = null
        var endsAt: Long? = null
        var chronoFormat: String? = null
        if (isDate) {
            title = null
            sub = header?.subtitle?.takeIf { it.isNotEmpty() }
            if (dashboard) eyebrow = context.getString(R.string.wide_tile_date)
        } else if (dashboard) {
            val content = GlanceBold.contentOf(context, target!!)
            eyebrow = content.eyebrow
            title = content.headline.takeIf { it.isNotEmpty() } ?: header?.title
            sub = content.support
            endsAt = content.countdownEndsAt
        } else {
            title = header?.title?.takeIf { it.isNotEmpty() }
            sub = header?.subtitle?.takeIf { it.isNotEmpty() }
            if (title == null) {
                title = sub
                sub = null
            }
            chronoFormat = header?.extras?.getString(GlanceTimers.EXTRA_TITLE_FORMAT)
            if (chronoFormat != null) endsAt = target?.bold?.countdownEndsAt
        }

        // B: the icon on the left; C: the icon in the eyebrow.
        val leftIcon = if (!dashboard) icon else null
        v.setViewVisibility(R.id.tile_icon, if (leftIcon != null) View.VISIBLE else View.GONE)
        if (leftIcon != null) {
            v.setImageViewIcon(R.id.tile_icon, leftIcon)
            v.setInt(R.id.tile_icon, "setColorFilter", tint)
        }
        v.setViewVisibility(R.id.tile_eyebrow_row, if (eyebrow.isNullOrEmpty()) View.GONE else View.VISIBLE)
        if (!eyebrow.isNullOrEmpty()) {
            v.setTextViewText(R.id.tile_eyebrow, eyebrow)
            v.setTextColor(R.id.tile_eyebrow, colors.accent)
            v.setViewVisibility(R.id.tile_eyebrow_icon, if (icon != null) View.VISIBLE else View.GONE)
            if (icon != null) {
                v.setImageViewIcon(R.id.tile_eyebrow_icon, icon)
                v.setInt(R.id.tile_eyebrow_icon, "setColorFilter", if (weather) Color.TRANSPARENT else colors.accent)
            }
        }

        val counting = endsAt != null && endsAt > System.currentTimeMillis()
        v.setViewVisibility(R.id.tile_date, if (isDate) View.VISIBLE else View.GONE)
        v.setViewVisibility(R.id.tile_chrono, if (counting && !isDate) View.VISIBLE else View.GONE)
        v.setViewVisibility(R.id.tile_title, if (!isDate && !counting) View.VISIBLE else View.GONE)
        if (isDate) {
            v.setCharSequence(R.id.tile_date, "setFormat12Hour", dateFormats.first)
            v.setCharSequence(R.id.tile_date, "setFormat24Hour", dateFormats.second)
            v.setTextColor(R.id.tile_date, colors.primary)
        } else if (counting) {
            v.setChronometer(R.id.tile_chrono, SystemClock.elapsedRealtime() + (endsAt!! - System.currentTimeMillis()), chronoFormat, true)
            v.setChronometerCountDown(R.id.tile_chrono, true)
            v.setTextColor(R.id.tile_chrono, colors.primary)
        } else {
            v.setTextViewText(R.id.tile_title, title)
            v.setTextColor(R.id.tile_title, colors.primary)
        }
        text(v, R.id.tile_sub, sub, colors.secondary)
        header?.contentDescription?.let { v.setContentDescription(R.id.tile_root, it) }
        return v
    }

    internal fun dp(context: Context, value: Int): Int = Math.round(value * context.resources.displayMetrics.density)

    internal fun withAlpha(color: Int, alpha: Int) = (color and 0x00FFFFFF) or (alpha shl 24)

    private val CHIPS = intArrayOf(R.id.chip_0, R.id.chip_1, R.id.chip_2)
}
