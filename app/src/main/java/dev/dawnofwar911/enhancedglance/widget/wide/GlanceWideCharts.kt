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

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.LruCache
import android.view.View
import android.widget.RemoteViews
import androidx.core.graphics.createBitmap
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.widget.GlanceRenderer
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWideChartModel.Tone
import java.util.Locale

/**
 * Enhanced Glance: chart panels ([GlanceWide.Detail.Chart]), drawn with framework views so an
 * update stays light (well under the 1 MB a widget update may carry, with every sized layout in
 * it): bars are vertical ProgressBars (prices, carbon, rain), the UV scale is a row of tinted
 * shapes, golden hour is two stacked horizontal ProgressBars. Only the battery's ring is a bitmap:
 * a small alpha-only one, tinted by its ImageView and cached by size and percent, so the same
 * Bitmap is shared by every sized layout (RemoteViews sends a shared bitmap once).
 * The sizes and bands come from GlanceWideChartModel (JVM-tested).
 */
internal object GlanceWideCharts {

    fun panel(context: Context, detail: GlanceWide.Detail.Chart, colors: GlanceRenderer.Colors, room: GlanceWide.Room): RemoteViews? {
        val chart = detail.chart
        if (chart.kind == GlanceWide.ChartKind.RING) return ring(context, detail, colors)
        val body = when (chart.kind) {
            GlanceWide.ChartKind.LEVEL_BARS, GlanceWide.ChartKind.BARS -> bars(context, chart, colors)
            GlanceWide.ChartKind.SCALE -> scale(context, chart, colors)
            GlanceWide.ChartKind.ARC -> timeline(context, chart, colors)
            GlanceWide.ChartKind.RING -> null
        } ?: return fallback(context, detail, colors, room)
        val root = RemoteViews(context.packageName, R.layout.glance_wide_chart)
        root.removeAllViews(R.id.wide_items)
        root.setViewVisibility(R.id.wide_items, if (detail.stats.isNotEmpty()) View.VISIBLE else View.GONE)
        detail.stats.forEach { root.addView(R.id.wide_items, GlanceWideViews.stat(context, it, colors)) }
        root.removeAllViews(R.id.chart_area)
        root.addView(R.id.chart_area, body)
        describe(context, chart)?.let { root.setContentDescription(R.id.chart_area, it) }
        GlanceWideViews.caption(root, detail.caption, colors)
        return root
    }

    /** A chart that can't be drawn: its figures and caption as text. */
    private fun fallback(context: Context, detail: GlanceWide.Detail.Chart, colors: GlanceRenderer.Colors, room: GlanceWide.Room): RemoteViews? {
        if (detail.stats.isEmpty()) return null
        return GlanceWideViews.panel(context, GlanceWide.Detail.Stats(detail.stats, detail.caption), colors, room)
    }

    // -----------------------------------------------------------------------------------------
    // Bars

    private fun bars(context: Context, chart: GlanceWide.ChartData, colors: GlanceRenderer.Colors): RemoteViews? {
        val values = chart.values
        if (values.size < 2) return null
        val top = GlanceWideChartModel.top(chart)
        val groups = GlanceWideChartModel.groups(values.size, chart.labels)
        val labelled = groups.any { it.label != null }
        val root = RemoteViews(context.packageName, R.layout.glance_wide_bars)
        root.removeAllViews(R.id.chart_groups)
        for (g in groups) {
            val group = RemoteViews(context.packageName, R.layout.glance_wide_bar_group)
            group.removeAllViews(R.id.group_bars)
            for (k in 0 until g.size) {
                val i = g.start + k
                group.addView(R.id.group_bars, bar(context, chart, values.getOrNull(i), i, top, colors))
            }
            if (!labelled) {
                group.setViewVisibility(R.id.group_label, View.GONE)
            } else if (g.label != null) {
                group.setViewVisibility(R.id.group_label, View.VISIBLE)
                group.setTextViewText(R.id.group_label, g.label)
                group.setTextColor(R.id.group_label, colors.secondary)
            }
            root.addView(R.id.chart_groups, group)
        }
        return root
    }

    /** One bar; [value] null pads the last group (an empty, invisible bar). */
    private fun bar(context: Context, chart: GlanceWide.ChartData, value: Float?, i: Int, top: Float, colors: GlanceRenderer.Colors): RemoteViews {
        val v = RemoteViews(context.packageName, R.layout.glance_wide_bar)
        if (value == null) {
            v.setViewVisibility(R.id.bar, View.INVISIBLE)
            return v
        }
        v.setProgressBar(R.id.bar, GlanceWideChartModel.LEVELS, GlanceWideChartModel.barLevel(value, chart.min, top), false)
        val tone = GlanceWideChartModel.barTone(chart.kind, value, chart.low, chart.high)
        v.setColorStateList(R.id.bar, "setProgressTintList", ColorStateList.valueOf(GlanceWideChartModel.colour(tone, colors.darkText, colors.primary)))
        if (chart.marker == i) {
            v.setViewVisibility(R.id.bar_dot, View.VISIBLE)
            v.setInt(R.id.bar_dot, "setColorFilter", colors.primary)
        }
        if (chart.highlight?.contains(i) == true) {
            v.setViewVisibility(R.id.bar_mark, View.VISIBLE)
            v.setInt(R.id.bar_mark, "setColorFilter", colors.accent)
        }
        return v
    }

    // -----------------------------------------------------------------------------------------
    // Scale (UV)

    private fun scale(context: Context, chart: GlanceWide.ChartData, colors: GlanceRenderer.Colors): RemoteViews? {
        val value = chart.values.firstOrNull() ?: return null
        val cells = GlanceWideChartModel.scaleCells(chart)
        if (cells < 2) return null
        val at = GlanceWideChartModel.scaleIndex(chart, value)
        val root = RemoteViews(context.packageName, R.layout.glance_wide_scale)
        root.removeAllViews(R.id.scale_cells)
        for (i in 0 until cells) {
            val v = RemoteViews(context.packageName, R.layout.glance_wide_scale_cell)
            val colour = GlanceWideChartModel.colour(GlanceWideChartModel.scaleTone(i, chart), colors.darkText, colors.primary)
            // The steps above today's value are faded, so the filled part reads as how high it goes.
            v.setInt(R.id.cell_seg, "setColorFilter", colour)
            if (i > at) v.setInt(R.id.cell_seg, "setImageAlpha", 0x55)
            if (i == at) {
                v.setViewVisibility(R.id.cell_pointer, View.VISIBLE)
                v.setInt(R.id.cell_pointer, "setColorFilter", colors.primary)
            }
            chart.labels[i]?.let {
                v.setViewVisibility(R.id.cell_label, View.VISIBLE)
                v.setTextViewText(R.id.cell_label, it)
                v.setTextColor(R.id.cell_label, colors.secondary)
            }
            root.addView(R.id.scale_cells, v)
        }
        return root
    }

    // -----------------------------------------------------------------------------------------
    // Timeline (golden hour)

    private fun timeline(context: Context, chart: GlanceWide.ChartData, colors: GlanceRenderer.Colors): RemoteViews? {
        val (golden, now) = GlanceWideChartModel.timeline(chart) ?: return null
        val v = RemoteViews(context.packageName, R.layout.glance_wide_timeline)
        val gold = GlanceWideChartModel.colour(Tone.ORANGE, colors.darkText, colors.primary)
        val day = GlanceWideChartModel.colour(Tone.DIM, colors.darkText, colors.primary)
        // The day's track: golden hour's colour under, the day before it filled over it in dim.
        v.setProgressBar(R.id.timeline_day, GlanceWideChartModel.LEVELS, golden, false)
        v.setColorStateList(R.id.timeline_day, "setProgressTintList", ColorStateList.valueOf(day))
        v.setColorStateList(R.id.timeline_day, "setProgressBackgroundTintList", ColorStateList.valueOf(gold))
        // The part of the day gone, a thin line over it.
        v.setProgressBar(R.id.timeline_now, GlanceWideChartModel.LEVELS, now, false)
        v.setColorStateList(R.id.timeline_now, "setProgressTintList", ColorStateList.valueOf(colors.primary))
        v.setColorStateList(R.id.timeline_now, "setProgressBackgroundTintList", ColorStateList.valueOf(Color.TRANSPARENT))
        v.setTextViewText(R.id.timeline_start, chart.labels[0].orEmpty())
        v.setTextColor(R.id.timeline_start, colors.secondary)
        v.setTextViewText(R.id.timeline_end, chart.labels[1].orEmpty())
        v.setTextColor(R.id.timeline_end, colors.secondary)
        return v
    }

    // -----------------------------------------------------------------------------------------
    // Ring (battery)

    private fun ring(context: Context, detail: GlanceWide.Detail.Chart, colors: GlanceRenderer.Colors): RemoteViews? {
        if (detail.chart.values.isEmpty()) return null
        val percent = GlanceWideChartModel.ringPercent(detail.chart)
        val v = RemoteViews(context.packageName, R.layout.glance_wide_ring)
        val low = detail.chart.low?.let { percent <= it } ?: false
        val fill = GlanceWideChartModel.colour(if (low) Tone.RED else Tone.GREEN, colors.darkText, colors.primary)
        v.setInt(R.id.ring_track, "setColorFilter", GlanceWideChartModel.colour(Tone.DIM, colors.darkText, colors.primary))
        v.setImageViewBitmap(R.id.ring_fill, ringBitmap(context, percent))
        v.setInt(R.id.ring_fill, "setColorFilter", fill)
        val text = context.getString(R.string.n_percent, percent)
        v.setTextViewText(R.id.ring_text, text)
        v.setTextColor(R.id.ring_text, if (low) fill else colors.primary)
        v.setContentDescription(R.id.ring_box, context.getString(R.string.wide_chart_ring_desc, text))
        v.removeAllViews(R.id.wide_items)
        detail.stats.forEach { v.addView(R.id.wide_items, GlanceWideViews.stat(context, it, colors)) }
        GlanceWideViews.caption(v, detail.caption, colors)
        return v
    }

    /** The most pixels a side of the ring's bitmap takes (alpha only: under 40 KB). */
    private const val RING_MAX_PX = 192

    private val ringCache = LruCache<String, Bitmap>(6)

    /**
     * The ring's fill to [percent]: an ALPHA_8 arc from twelve o'clock, as thick as the track
     * (glance_wide_ring_track.xml: a ninth of the width), tinted by its ImageView.
     */
    private fun ringBitmap(context: Context, percent: Int): Bitmap {
        val size = GlanceWideViews.dp(context, 72).coerceIn(32, RING_MAX_PX)
        val key = "$size|$percent"
        ringCache.get(key)?.let { return it }
        val bitmap = createBitmap(size, size, Bitmap.Config.ALPHA_8)
        val stroke = size / 9f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = stroke
            strokeCap = Paint.Cap.ROUND
            color = Color.BLACK
        }
        val inset = stroke / 2f
        if (percent > 0) {
            Canvas(bitmap).drawArc(RectF(inset, inset, size - inset, size - inset), -90f, 360f * percent / 100f, false, paint)
        }
        ringCache.put(key, bitmap)
        return bitmap
    }

    // -----------------------------------------------------------------------------------------

    /** What a screen reader says for the chart. */
    private fun describe(context: Context, chart: GlanceWide.ChartData): String? = when (chart.kind) {
        GlanceWide.ChartKind.LEVEL_BARS, GlanceWide.ChartKind.BARS -> {
            val low = chart.values.minOrNull()
            val high = chart.values.maxOrNull()
            if (low == null || high == null) null else context.getString(R.string.wide_chart_bars_desc, number(low), number(high))
        }
        GlanceWide.ChartKind.SCALE -> chart.values.firstOrNull()?.let {
            context.getString(R.string.wide_chart_scale_desc, number(it), number(chart.min), number(chart.max ?: chart.min))
        }
        GlanceWide.ChartKind.ARC -> context.getString(R.string.wide_chart_timeline_desc, chart.labels[0].orEmpty(), chart.labels[1].orEmpty())
        GlanceWide.ChartKind.RING -> null
    }

    private fun number(value: Float): String =
        if (value == Math.round(value).toFloat()) Math.round(value).toString() else String.format(Locale.getDefault(), "%.1f", value)
}
