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
 * Enhanced Glance: the pure parts of the chart panels ([GlanceWide.Detail.Chart]): how tall each
 * bar is, which colour band a value is in, how the bars group under their labels, where today's
 * UV sits on the scale and where golden hour starts on the day's timeline. GlanceWideCharts draws
 * them with framework views (vertical ProgressBars, tinted shapes), so a chart costs a few small
 * view actions rather than a bitmap; JVM-tested (GlanceWideChartModelTest).
 */
object GlanceWideChartModel {

    /** A ProgressBar's range for a bar, a scale or a timeline. */
    const val LEVELS = 1000

    /** The shortest bar drawn, so a zero or the lowest price still shows as a stub. */
    const val MIN_BAR = 30

    /** How a value is coloured (GlanceWideCharts picks the shade for light or dark text). */
    enum class Tone { GREEN, YELLOW, ORANGE, RED, VIOLET, BLUE, DIM }

    /**
     * A tone's colour (ARGB): soft shades over a dark wallpaper (light text), deeper ones over a
     * light wallpaper ([darkText]) so the bars keep their contrast. [Tone.DIM] is [primary] faded.
     */
    fun colour(tone: Tone, darkText: Boolean, primary: Int): Int = when (tone) {
        Tone.GREEN -> if (darkText) 0xFF2E7D32 else 0xFF96D8A0
        Tone.YELLOW -> if (darkText) 0xFFB28704 else 0xFFFFD666
        Tone.ORANGE -> if (darkText) 0xFFD84315 else 0xFFF7B986
        Tone.RED -> if (darkText) 0xFFC62828 else 0xFFFF8074
        Tone.VIOLET -> if (darkText) 0xFF6A1B9A else 0xFFBE8CFF
        Tone.BLUE -> if (darkText) 0xFF3949AB else 0xFFB4C0FF
        Tone.DIM -> ((primary.toLong() and 0x00FFFFFFL) or 0x46000000L)
    }.toInt()

    /** The top of the bars' scale: [ChartData.max] when set, else a little over the highest value. */
    fun top(chart: GlanceWide.ChartData): Float {
        val highest = chart.values.maxOrNull() ?: 0f
        return chart.max ?: if (highest > chart.min) chart.min + (highest - chart.min) * 1.05f else chart.min + 1f
    }

    /** A bar's height for [value] on [min]..[max], as 0..[LEVELS], at least [MIN_BAR]. */
    fun barLevel(value: Float, min: Float, max: Float): Int {
        if (max <= min) return MIN_BAR
        val f = ((value - min) / (max - min)).coerceIn(0f, 1f)
        return (f * LEVELS).toInt().coerceIn(MIN_BAR, LEVELS)
    }

    /**
     * A bar's colour band. [GlanceWide.ChartKind.LEVEL_BARS] (prices, carbon): below zero blue
     * (paid to use), at or under [low] green, from [high] red, orange between.
     * [GlanceWide.ChartKind.BARS] (rain): blue when there is any, else dim.
     */
    fun barTone(kind: GlanceWide.ChartKind, value: Float, low: Float?, high: Float?): Tone = when (kind) {
        GlanceWide.ChartKind.LEVEL_BARS -> when {
            value < 0f -> Tone.BLUE
            low != null && value <= low -> Tone.GREEN
            high != null && value >= high -> Tone.RED
            else -> Tone.ORANGE
        }
        else -> if (value > 0.01f) Tone.BLUE else Tone.DIM
    }

    /**
     * The bars cut into equal groups, one per label, so each label sits under the first bar of its
     * group: [count] bars from [start]; [size] is the same for every group (the last is padded with
     * empty bars so the bars stay evenly spaced). Labels must start at 0 and be evenly spaced;
     * otherwise (or with none) there is one unlabelled group of all the bars.
     */
    data class Group(val start: Int, val count: Int, val size: Int, val label: String?)

    fun groups(n: Int, labels: Map<Int, String>): List<Group> {
        if (n <= 0) return emptyList()
        val keys = labels.keys.filter { it in 0 until n }.sorted()
        val step = if (keys.size >= 2) keys[1] - keys[0] else 0
        val even = keys.size >= 2 && keys[0] == 0 && step > 0 && keys.zipWithNext().all { (a, b) -> b - a == step }
        if (!even) return listOf(Group(0, n, n, labels[0]))
        return (0 until n step step).map { start -> Group(start, minOf(step, n - start), step, labels[start]) }
    }

    /** The chart cut to what [bars] bars hold: values, labels, highlight and marker kept inside. */
    fun capped(chart: GlanceWide.ChartData, bars: Int): GlanceWide.ChartData {
        if (chart.kind != GlanceWide.ChartKind.BARS && chart.kind != GlanceWide.ChartKind.LEVEL_BARS) return chart
        if (chart.values.size <= bars) return chart
        val n = bars.coerceAtLeast(0)
        val highlight = chart.highlight?.let { r -> if (r.first >= n) null else r.first..minOf(r.last, n - 1) }
        return chart.copy(
            values = chart.values.take(n),
            labels = chart.labels.filterKeys { it < n },
            highlight = highlight,
            marker = chart.marker?.takeIf { it < n },
        )
    }

    /** The UV scale's cells: one per whole step from [min] to [max] ("11+" is the last). */
    fun scaleCells(chart: GlanceWide.ChartData): Int =
        ((chart.max ?: chart.min) - chart.min).toInt().coerceAtLeast(0) + 1

    /** The cell [value] falls in, clamped to the scale. */
    fun scaleIndex(chart: GlanceWide.ChartData, value: Float): Int =
        (value - chart.min).toInt().coerceIn(0, scaleCells(chart) - 1)

    /**
     * A UV scale cell's band (the WHO bands with low 3, high 8, top 11): under [low] green, then
     * yellow up to the middle, orange up to [high], red up to the top, violet at it.
     */
    fun scaleTone(i: Int, chart: GlanceWide.ChartData): Tone {
        val v = chart.min + i
        val low = chart.low ?: Float.MAX_VALUE
        val high = chart.high ?: Float.MAX_VALUE
        val top = chart.max ?: Float.MAX_VALUE
        val middle = (low + high) / 2f
        return when {
            v < low -> Tone.GREEN
            v < middle -> Tone.YELLOW
            v < high -> Tone.ORANGE
            v < top -> Tone.RED
            else -> Tone.VIOLET
        }
    }

    /**
     * The day's timeline ([GlanceWide.ChartKind.ARC]: values are golden hour's start and now, as
     * fractions of sunrise to sunset): where golden hour starts and how much of the day is gone,
     * each 0..[LEVELS].
     */
    fun timeline(chart: GlanceWide.ChartData): Pair<Int, Int>? {
        if (chart.values.size < 2) return null
        fun level(f: Float) = (f.coerceIn(0f, 1f) * LEVELS).toInt()
        return level(chart.values[0]) to level(chart.values[1])
    }

    /** A ring's fill (battery level, 0..100) to a whole percent, the key its bitmap is cached by. */
    fun ringPercent(chart: GlanceWide.ChartData): Int =
        (chart.values.firstOrNull() ?: 0f).toInt().coerceIn(0, 100)
}
