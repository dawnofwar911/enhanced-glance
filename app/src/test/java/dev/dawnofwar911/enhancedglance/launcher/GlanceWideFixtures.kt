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
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Test helpers for origami-core's glance-wide v1 fixtures (core/fixtures/glance-wide-v1, the
 * submodule): reading them as plain maps, turning a fixture's detail panel into this app's
 * [GlanceWide.Detail] the way a host reads it (section 4.4: wrong types absent, lists cut to the
 * limits, long text cut to 80 characters), and back to JSON.
 */
internal object GlanceWideFixtures {

    val dir: File by lazy {
        var d: File? = File(System.getProperty("user.dir")).absoluteFile
        while (d != null) {
            val f = File(d, "core/fixtures/glance-wide-v1")
            if (f.isDirectory) return@lazy f
            d = d.parentFile
        }
        error("core/fixtures/glance-wide-v1 not found (git submodule update --init)")
    }

    fun load(name: String): Map<String, Any?> = toMap(JSONObject(File(dir, name).readText()))

    fun toMap(o: JSONObject): Map<String, Any?> = o.keys().asSequence().toSet().associateWith { k -> toValue(o.get(k)) }

    private fun toValue(v: Any?): Any? = when (v) {
        is JSONObject -> toMap(v)
        is JSONArray -> (0 until v.length()).map { toValue(v.get(it)) }
        JSONObject.NULL -> null
        else -> v
    }

    /** The wire's map as JSON (FloatArray / IntArray as arrays; anything else not JSON, e.g. an Icon, left out). */
    fun toJson(map: Map<String, Any?>): JSONObject = JSONObject().apply {
        map.forEach { (k, v) -> json(v)?.let { put(k, it) } }
    }

    private fun json(v: Any?): Any? = when (v) {
        null -> null
        is Map<*, *> -> {
            @Suppress("UNCHECKED_CAST")
            toJson(v as Map<String, Any?>)
        }
        is FloatArray -> JSONArray().apply { v.forEach { put(it.toDouble()) } }
        is IntArray -> JSONArray().apply { v.forEach { put(it) } }
        is List<*> -> JSONArray().apply { v.forEach { e -> json(e)?.let { put(it) } } }
        is Float -> v.toDouble()
        is String, is Number, is Boolean -> v
        else -> null
    }

    // -----------------------------------------------------------------------------------------
    // Reading a fixture's detail as a host does (lenient)

    @Suppress("UNCHECKED_CAST")
    private fun maps(v: Any?): List<Map<String, Any?>> = (v as? List<*>)?.mapNotNull { it as? Map<String, Any?> } ?: emptyList()
    private fun str(v: Any?): String? = (v as? String)?.takeIf { it.isNotEmpty() }?.let { cut(it) }
    private fun num(v: Any?): Number? = v as? Number
    private fun bool(v: Any?): Boolean = v as? Boolean ?: false
    fun cut(s: String): String = if (s.length > Wire.MAX_TEXT) s.take(Wire.MAX_TEXT - 1) + "\u2026" else s
    private fun strings(v: Any?): List<String> = (v as? List<*>)?.mapNotNull { str(it) } ?: emptyList()

    /** Section 4.3's symbolic forecast icons. */
    val ICON_NAMES = listOf(
        "clear_day", "clear_night", "partly_cloudy", "cloudy", "fog", "drizzle", "rain", "heavy_rain", "snow", "sleet", "thunder", "wind",
    )

    /** The name of a stand-in icon id from [detail]. */
    fun iconName(id: Int): String? = ICON_NAMES.getOrNull(id - 1)

    fun detail(m: Map<String, Any?>?): GlanceWide.Detail? {
        if (m == null) return null
        val caption = str(m[Wire.DETAIL_CAPTION])
        return when (m[Wire.DETAIL_TYPE]) {
            Wire.TYPE_ROWS -> GlanceWide.Detail.Rows(
                maps(m[Wire.DETAIL_ROWS]).mapNotNull { r ->
                    GlanceWide.Row(
                        title = str(r[Wire.ROW_TITLE]) ?: return@mapNotNull null,
                        sub = str(r[Wire.ROW_SUB]),
                        lead = str(r[Wire.ROW_LEAD]),
                        trailing = str(r[Wire.ROW_TRAILING]),
                        stripe = num(r[Wire.ROW_STRIPE])?.toInt(),
                        accent = bool(r[Wire.ROW_ACCENT]),
                        trailingAccent = bool(r[Wire.ROW_TRAILING_ACCENT]),
                        endsAt = num(r[Wire.ROW_ENDS_AT])?.toLong(),
                        fraction = num(r[Wire.ROW_FRACTION])?.toFloat(),
                        check = bool(r[Wire.ROW_CHECK]),
                    )
                }.take(Wire.MAX_ROWS),
                caption,
            )
            Wire.TYPE_STATS -> GlanceWide.Detail.Stats(stats(m[Wire.DETAIL_STATS]), caption, strings(m[Wire.DETAIL_CHIPS]).take(Wire.MAX_CHIPS), bool(m[Wire.DETAIL_BOXED]))
            Wire.TYPE_HOURLY -> GlanceWide.Detail.Hourly(
                maps(m[Wire.DETAIL_HOURS]).mapNotNull { h ->
                    GlanceWide.Hour(
                        label = str(h[Wire.HOUR_LABEL]) ?: return@mapNotNull null,
                        // A stand-in drawable id per symbolic name, so a round trip keeps it ([iconName]).
                        icon = ICON_NAMES.indexOf(h[Wire.HOUR_ICON_NAME] as? String) + 1,
                        temp = str(h[Wire.HOUR_TEMP]) ?: return@mapNotNull null,
                        extra = str(h[Wire.HOUR_EXTRA]),
                        now = bool(h[Wire.HOUR_NOW]),
                    )
                }.take(Wire.MAX_HOURS),
            )
            Wire.TYPE_STEPS -> GlanceWide.Detail.Steps(strings(m[Wire.DETAIL_STEPS]).take(Wire.MAX_STEPS), num(m[Wire.DETAIL_CURRENT])?.toInt() ?: 0, caption)
            Wire.TYPE_NOTE -> GlanceWide.Detail.Note(str(m[Wire.DETAIL_TITLE]), str(m[Wire.DETAIL_BODY]), strings(m[Wire.DETAIL_CHIPS]).take(Wire.MAX_CHIPS))
            Wire.TYPE_CHART -> {
                @Suppress("UNCHECKED_CAST")
                val c = m[Wire.DETAIL_CHART] as? Map<String, Any?> ?: return null
                val kind = when (c[Wire.CHART_KIND]) {
                    Wire.CHART_LEVEL_BARS -> GlanceWide.ChartKind.LEVEL_BARS
                    Wire.CHART_BARS -> GlanceWide.ChartKind.BARS
                    Wire.CHART_SCALE -> GlanceWide.ChartKind.SCALE
                    Wire.CHART_ARC -> GlanceWide.ChartKind.ARC
                    Wire.CHART_RING -> GlanceWide.ChartKind.RING
                    else -> return null
                }
                val values = (c[Wire.CHART_VALUES] as? List<*>)?.mapNotNull { num(it)?.toFloat() }?.take(Wire.MAX_BARS) ?: emptyList()
                val n = values.size
                val idx = (c[Wire.CHART_LABEL_INDICES] as? List<*>)?.map { num(it)?.toInt() } ?: emptyList()
                val texts = (c[Wire.CHART_LABEL_TEXTS] as? List<*>) ?: emptyList<Any?>()
                val labels = idx.indices.mapNotNull { i ->
                    val at = idx[i]?.takeIf { it in 0 until n } ?: return@mapNotNull null
                    val t = texts.getOrNull(i) as? String ?: return@mapNotNull null
                    at to t
                }.take(Wire.MAX_LABELS).toMap()
                val from = num(c[Wire.CHART_HIGHLIGHT_FROM])?.toInt()
                val to = num(c[Wire.CHART_HIGHLIGHT_TO])?.toInt()
                val highlight = if (from != null && to != null && from in 0 until n && to in from until n) from..to else null
                GlanceWide.Detail.Chart(
                    GlanceWide.ChartData(
                        kind = kind,
                        values = values,
                        labels = labels,
                        highlight = highlight,
                        marker = num(c[Wire.CHART_MARKER])?.toInt()?.takeIf { it in 0 until n },
                        low = num(c[Wire.CHART_LOW])?.toFloat(),
                        high = num(c[Wire.CHART_HIGH])?.toFloat(),
                        min = num(c[Wire.CHART_MIN])?.toFloat() ?: 0f,
                        max = num(c[Wire.CHART_MAX])?.toFloat(),
                    ),
                    caption,
                    stats(m[Wire.DETAIL_STATS]),
                )
            }
            else -> null
        }
    }

    private fun stats(v: Any?): List<GlanceWide.Stat> = maps(v).mapNotNull { s ->
        GlanceWide.Stat(
            value = str(s[Wire.STAT_VALUE]) ?: return@mapNotNull null,
            label = str(s[Wire.STAT_LABEL]),
            sub = str(s[Wire.STAT_SUB]),
            accent = bool(s[Wire.STAT_ACCENT]),
        )
    }.take(Wire.MAX_STATS)

    /** A layout's room as a host reads it: each value clamped to the limits, missing ones from [fallback]. */
    fun room(m: Map<String, Any?>?, fallback: GlanceWide.Room): GlanceWide.Room {
        if (m == null) return fallback
        fun v(key: String, def: Int, max: Int) = (num(m[key])?.toInt() ?: def).coerceIn(0, max)
        return GlanceWide.Room(
            rows = v(Wire.ROOM_ROWS, fallback.rows, Wire.MAX_ROWS),
            stats = v(Wire.ROOM_STATS, fallback.stats, Wire.MAX_STATS),
            hours = v(Wire.ROOM_HOURS, fallback.hours, Wire.MAX_HOURS),
            chips = v(Wire.ROOM_CHIPS, fallback.chips, Wire.MAX_CHIPS),
            bars = v(Wire.ROOM_BARS, fallback.bars, Wire.MAX_BARS),
            chartStats = v(Wire.ROOM_CHART_STATS, fallback.chartStats, Wire.MAX_STATS),
        )
    }
}
