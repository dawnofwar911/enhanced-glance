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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * glance-wide v1, section 7 (b): this app's real payload ([GlanceWideWire]) serialised to the
 * fixtures' JSON shape: the host space parses, the layouts match the fixtures, every panel encodes
 * back to the fixture's own JSON, and a heavy payload stays within section 4.4's limits.
 */
class GlanceWideWireTest {

    private val tilesNext = GlanceWideWire.Settings(Wire.LAYOUT_TILES, Wire.TILES_NEXT, setOf("WeatherProvider"))

    @Suppress("UNCHECKED_CAST")
    private fun space(name: String) = GlanceWideWire.parseSpace(GlanceWideFixtures.load(name)["space"] as Map<String, Any?>)!!

    @Test fun hostSpaceFixtureParses() {
        val s = GlanceWideWire.parseSpace(GlanceWideFixtures.load("host-space.json").let { it["space"] as? Map<String, Any?> ?: it })
        assertNotNull(s)
        s!!
        assertEquals("dev.dawnofwar911.foldlauncher", s.host)
        assertTrue(s.hosting)
        assertTrue(s.wideAllowed)
        assertEquals(7L, s.generation)
        assertEquals(2, s.surfaces.size)
        val inner = s.surfaces.first { it.surface == Wire.SURFACE_INNER }
        assertTrue(inner.active)
        assertEquals(828f, inner.widthDp)
        assertEquals(236f, inner.heightDp)
        assertEquals(2, inner.rows)
        assertEquals(Wire.POSTURE_UNFOLDED, inner.posture)
        assertEquals(Wire.POSTURE_FOLDED, s.surfaces.first { it.surface == Wire.SURFACE_COVER }.posture)
    }

    @Test fun notASpace() {
        assertNull(GlanceWideWire.parseSpace(emptyMap()))
        assertNull(GlanceWideWire.parseSpace(mapOf(Wire.KEY_VERSION to "1")))
        // A wrong type reads as absent; a surface without a size is skipped.
        val s = GlanceWideWire.parseSpace(
            mapOf(Wire.KEY_VERSION to 1L, Wire.KEY_WIDE_ALLOWED to "yes", Wire.KEY_SURFACES to listOf(mapOf(Wire.KEY_SURFACE to "inner"))),
        )!!
        assertFalse(s.wideAllowed)
        assertTrue(s.surfaces.isEmpty())
    }

    /**
     * Fixture 01's feed-level wide Bundle is what this app sends for its space with B, tiles next,
     * except `room`: the fixture pins the v1 defaults (compact), this app sizes the room to the
     * panel it gets (roomAtFixtureSpace). `room` stays optional for hosts, so both are valid.
     */
    @Test fun layoutsMatchFixture01() {
        val s = space("01-tiles-next.json")
        val wide = GlanceWideWire.feedWide(s, GlanceWideWire.layouts(s, tilesNext))!!
        @Suppress("UNCHECKED_CAST")
        val expected = ((GlanceWideFixtures.load("01-tiles-next.json")["feed"] as Map<String, Any?>)[Wire.KEY_WIDE]) as Map<String, Any?>
        val expectedJson = JSONObject(expected)
        val actualJson = GlanceWideFixtures.toJson(wide)
        fun dropRoom(j: JSONObject) = j.optJSONArray(Wire.KEY_LAYOUTS)?.let { a -> (0 until a.length()).forEach { a.getJSONObject(it).remove(Wire.KEY_ROOM) } }
        dropRoom(expectedJson)
        dropRoom(actualJson)
        assertJsonEquals("01 wide", expectedJson, actualJson)
    }

    /** At fixture 01's 828 x 236 dp, B's panel (~215 x 236 dp) keeps the compact width figures but fills its height. */
    @Test fun roomAtFixtureSpace() {
        val room = GlanceWideWire.roomFor(GlanceWide.Kind.WIDE_TILES, 828f, 236f)
        assertEquals(GlanceWide.ROOM_COMPACT.stats, room.stats)
        assertEquals(GlanceWide.ROOM_COMPACT.hours, room.hours)
        assertEquals(GlanceWide.ROOM_COMPACT.chips, room.chips)
        assertEquals(Wire.MAX_ROWS, room.rows)
        assertEquals(2, room.chartStats)
        // A at the same size: half the width for the panel, so more hours and every figure.
        val card = GlanceWideWire.roomFor(GlanceWide.Kind.WIDE_CARD, 828f, 236f)
        assertEquals(9, card.hours)
        assertEquals(Wire.MAX_STATS, card.stats)
        assertEquals(Wire.MAX_BARS, card.bars)
    }

    /**
     * Size classes (layout selection per size): a 1-row full-width Glance (~830 x 88 dp, an
     * unfolded Fold) keeps B with two stacked tiles and no figures over charts; a 2-row one B with
     * three; a 3-row Dashboard four tiles; unknown sizes fall back to the v1 rooms; a big font
     * scale fits fewer.
     */
    @Test fun sizeClasses() {
        val s = space("01-tiles-next.json")
        fun at(w: Float, h: Float, layout: String = Wire.LAYOUT_TILES, font: Float = 1f) = GlanceWideWire.layouts(
            s.copy(surfaces = listOf(s.surfaces.first { it.surface == Wire.SURFACE_INNER }.copy(widthDp = w, heightDp = h, fontScale = font))),
            tilesNext.copy(layout = layout),
        ).single()
        at(830f, 88f).let {
            assertEquals(Wire.LAYOUT_TILES, it.layout)
            assertEquals(2, it.tileCount)
            assertEquals(0, it.room.chartStats)
            assertEquals(GlanceWide.ROOM_COMPACT.rows, it.room.rows)
        }
        at(830f, 88f, Wire.LAYOUT_CARD).let {
            assertEquals(0, it.tileCount)
            assertEquals(9, it.room.hours)
            assertEquals(Wire.MAX_STATS, it.room.stats)
        }
        assertEquals(3, at(830f, 236f).tileCount)
        at(830f, 350f, Wire.LAYOUT_DASHBOARD).let {
            assertEquals(Wire.LAYOUT_DASHBOARD, it.layout)
            assertEquals(4, it.tileCount)
            assertTrue(it.room.rows > GlanceWide.ROOM_FULL.rows)
        }
        assertTrue(at(830f, 88f, Wire.LAYOUT_CARD, font = 1.5f).room.hours < 9)
        assertEquals(GlanceWide.ROOM_COMPACT, GlanceWideWire.roomFor(GlanceWide.Kind.WIDE_TILES, 0f, 0f))
        assertEquals(GlanceWide.ROOM_FULL, GlanceWideWire.roomFor(GlanceWide.Kind.WIDE_CARD, 0f, 0f))
    }

    /** The forecast's caption goes on a panel with room for it and is left out on a 1-row Glance. */
    @Test fun hourlyCaptionFitsHeight() {
        val hourly = GlanceWide.Detail.Hourly(
            listOf(GlanceWide.Hour("Now", 0, "9°", now = true), GlanceWide.Hour("10:00", 0, "10°")),
            caption = "Cloudy · H 10° L 3°",
        )
        val s = space("01-tiles-next.json")
        val inner = s.surfaces.first { it.surface == Wire.SURFACE_INNER }
        val tall = GlanceWideWire.layouts(s, tilesNext)
        val short = GlanceWideWire.layouts(s.copy(surfaces = listOf(inner.copy(heightDp = 88f))), tilesNext)
        val card = GlanceWideWire.Card("weather", "WeatherProvider", hourly)
        @Suppress("UNCHECKED_CAST")
        fun caption(layouts: List<GlanceWideWire.Layout>) =
            (GlanceWideWire.targetWide(card, tilesNext, layouts = layouts)!![Wire.KEY_DETAIL] as Map<String, Any?>)[Wire.DETAIL_CAPTION]
        assertEquals("Cloudy · H 10° L 3°", caption(tall))
        assertNull(caption(short))
    }

    @Test fun layoutsPerSetting() {
        val s = space("01-tiles-next.json")
        fun only(layout: String, mode: String = Wire.TILES_NEXT) = GlanceWideWire.layouts(s, tilesNext.copy(layout = layout, tileMode = mode)).single()
        // The cover (380 dp) never gets a layout; the inner one always does.
        assertEquals(Wire.SURFACE_INNER, only(Wire.LAYOUT_CARD).surface)
        only(Wire.LAYOUT_CARD).let {
            assertEquals(Wire.LAYOUT_CARD, it.layout)
            assertEquals(0, it.tileCount)
            assertNull(it.heroShare)
            assertEquals(GlanceWideWire.roomFor(GlanceWide.Kind.WIDE_CARD, 828f, 236f), it.room)
        }
        // Dashboard at 236 dp is Card + tiles (fixture 02); at 300 dp a Dashboard with 4 tiles.
        assertEquals(Wire.LAYOUT_TILES, only(Wire.LAYOUT_DASHBOARD).layout)
        val tall = s.copy(surfaces = s.surfaces.map { if (it.surface == Wire.SURFACE_INNER) it.copy(heightDp = 300f) else it })
        GlanceWideWire.layouts(tall, tilesNext.copy(layout = Wire.LAYOUT_DASHBOARD)).single().let {
            assertEquals(Wire.LAYOUT_DASHBOARD, it.layout)
            assertEquals(4, it.tileCount)
            assertEquals(0.625f, it.heroShare!!, 0.0001f)
        }
        assertEquals(Wire.TILES_PINNED, only(Wire.LAYOUT_TILES, Wire.TILES_PINNED).tileMode)
        // Unknown values fall back to the defaults.
        assertEquals(Wire.LAYOUT_TILES, only("mosaic", "random").layout)
        assertEquals(Wire.TILES_NEXT, only("mosaic", "random").tileMode)
    }

    @Test fun noWideWhenNotAllowedOrNarrow() {
        val s = space("01-tiles-next.json")
        assertTrue(GlanceWideWire.layouts(s.copy(wideAllowed = false), tilesNext).isEmpty())
        assertTrue(GlanceWideWire.layouts(null, tilesNext).isEmpty())
        val narrow = s.copy(surfaces = s.surfaces.map { it.copy(widthDp = 560f) })
        assertTrue(GlanceWideWire.layouts(narrow, tilesNext).isEmpty())
        assertNull(GlanceWideWire.feedWide(s, emptyList()))
        // Folded: the inner layout is still sent, ready for the unfold.
        val folded = s.copy(surfaces = s.surfaces.map { it.copy(active = it.surface == Wire.SURFACE_COVER) })
        assertEquals(Wire.SURFACE_INNER, GlanceWideWire.layouts(folded, tilesNext).single().surface)
        // A tablet's single screen.
        val tablet = s.copy(surfaces = listOf(s.surfaces.first().copy(surface = Wire.SURFACE_MAIN, widthDp = 900f)))
        assertEquals(Wire.SURFACE_MAIN, GlanceWideWire.layouts(tablet, tilesNext).single().surface)
    }

    /** Every panel in the fixtures, read as this app's Detail and encoded again, is the fixture's own JSON. */
    @Test fun panelsRoundTrip() {
        var panels = 0
        listOf("01-tiles-next.json", "02-dashboard.json", "03-tiles-pinned.json", "04-card-full.json").forEach { name ->
            @Suppress("UNCHECKED_CAST")
            val targets = (GlanceWideFixtures.load(name)["feed"] as Map<String, Any?>)["targets"] as List<Map<String, Any?>>
            targets.forEach { t ->
                @Suppress("UNCHECKED_CAST")
                val raw = (t[Wire.KEY_WIDE] as? Map<String, Any?>)?.get(Wire.KEY_DETAIL) as? Map<String, Any?> ?: return@forEach
                val detail = GlanceWideFixtures.detail(raw) ?: return@forEach // unknown type ("map"): no panel
                val encoded = GlanceWideWire.encodeDetail(detail, hourIconName = GlanceWideFixtures::iconName)!!
                // The fixture as the contract's limits leave it (04's warning carries 5 chips, over the 4).
                assertJsonEquals("$name ${t["id"]}", limited(JSONObject(raw)), GlanceWideFixtures.toJson(encoded))
                panels++
            }
        }
        assertTrue("panels: $panels", panels >= 14)
    }

    @Test fun targetWide() {
        val rows = GlanceWide.Detail.Rows(listOf(GlanceWide.Row("Lunch", sub = "The Old Bell", lead = "12:30", stripe = -16738680, accent = true)), "Rest of today")
        val cal = GlanceWideWire.targetWide(GlanceWideWire.Card("calendar", "CalendarEventProvider", rows), tilesNext)!!
        assertEquals("agenda", cal[Wire.KEY_PANEL])
        assertNull(cal[Wire.KEY_PINNED])
        // The date card counts as the weather's source, pinned by default; no panel is fine.
        val date = GlanceWideWire.targetWide(GlanceWideWire.Card("date", "WeatherProvider", null), tilesNext)!!
        assertEquals(true, date[Wire.KEY_PINNED])
        assertNull(date[Wire.KEY_DETAIL])
        // Neither: nothing.
        assertNull(GlanceWideWire.targetWide(GlanceWideWire.Card("torch", "TorchProvider", null), tilesNext))
        assertEquals("next_alarm", GlanceWideWire.panelName("NextAlarmProvider", rows))
        assertEquals("rows", GlanceWideWire.panelName("", rows))
    }

    @Test fun targetWideLeavesOutWhatTheCardSays() {
        val warning = GlanceWide.Detail.Stats(
            stats = listOf(GlanceWide.Stat("Fri 3:00 am", label = "From"), GlanceWide.Stat("Fri 3:00 pm", label = "Until", accent = true)),
            chips = listOf("Yellow warning · Snow", "Met Office"),
            caption = "London & South East England",
        )
        val shown = listOf<CharSequence?>("Yellow warning · Snow from Fri 3:00 am", "London & South East England")
        val wide = GlanceWideWire.targetWide(GlanceWideWire.Card("warn", "WeatherWarningProvider", warning, shown), tilesNext)!!
        @Suppress("UNCHECKED_CAST")
        val detail = wide[Wire.KEY_DETAIL] as Map<String, Any?>
        assertEquals("warning", wide[Wire.KEY_PANEL])
        assertNull(detail[Wire.DETAIL_CAPTION])
        assertEquals(listOf("Met Office"), detail[Wire.DETAIL_CHIPS])
        @Suppress("UNCHECKED_CAST")
        val stats = detail[Wire.DETAIL_STATS] as List<Map<String, Any?>>
        assertEquals(listOf("Fri 3:00 pm"), stats.map { it[Wire.STAT_VALUE] })
        // A panel with nothing new is left out; with no pin there is no wide map at all.
        val repeat = GlanceWide.Detail.Rows(listOf(GlanceWide.Row("Pasta")))
        assertNull(GlanceWideWire.targetWide(GlanceWideWire.Card("timer", "TimerProvider", repeat, listOf("Pasta", "4:32 left")), tilesNext))
    }

    /**
     * The tiles keep one order while paging (EG 2 Jan 2027 recording: the list reshuffled on every
     * swipe): every card carries the same tileIds, in page order (pinned first with Pinned), at most
     * 8; none without tiles.
     */
    @Test fun tilesStayInOneOrder() {
        val s = space("01-tiles-next.json")
        val cards = listOf(
            GlanceWideWire.Card("warn", "WeatherWarningProvider", null),
            GlanceWideWire.Card("match", "FootballProvider", null),
            GlanceWideWire.Card("date", "WeatherProvider", null),
            GlanceWideWire.Card("alarm", "NextAlarmProvider", null),
        )
        val ids = GlanceWideWire.tileIds(cards, tilesNext, GlanceWideWire.layouts(s, tilesNext))
        assertEquals(listOf("warn", "match", "date", "alarm"), ids)
        val pinnedMode = tilesNext.copy(tileMode = Wire.TILES_PINNED)
        assertEquals(listOf("date", "warn", "match", "alarm"), GlanceWideWire.tileIds(cards, pinnedMode, GlanceWideWire.layouts(s, pinnedMode)))
        val wideCard = tilesNext.copy(layout = Wire.LAYOUT_CARD)
        assertTrue(GlanceWideWire.tileIds(cards, wideCard, GlanceWideWire.layouts(s, wideCard)).isEmpty())
        val many = (1..10).map { GlanceWideWire.Card("c$it", "S$it", null) }
        assertEquals(Wire.MAX_TILE_IDS, GlanceWideWire.tileIds(many, tilesNext, GlanceWideWire.layouts(s, tilesNext)).size)
        // A card with no panel and no pin still carries the list (otherwise the host's fill rotates).
        val torch = GlanceWideWire.targetWide(GlanceWideWire.Card("torch", "TorchProvider", null), tilesNext, tileIds = ids)!!
        assertEquals(ids, torch[Wire.KEY_TILE_IDS])
    }

    /** Text widths for the fit rules: an average glyph of 0.55 em (0.6 bold). */
    private val estimate = GlanceWideWire.TextWidth { text, sp, bold -> text.length * sp * if (bold) 0.6f else 0.55f }

    /**
     * Nothing in the card's box or the panel's figures is cut (EG 2 Jan 2027 recording: the match
     * card read "Man C…" beside "Ma… 4:3… Sp…"). At 828 x 236 dp, Card + tiles.
     */
    @Test fun panelMakesRoomForTheCard() {
        val layouts = GlanceWideWire.layouts(space("01-tiles-next.json"), tilesNext)
        val match = GlanceWide.Detail.Stats(
            listOf(GlanceWide.Stat("Man City", sub = "Home"), GlanceWide.Stat("4:30 pm", sub = "Sunday"), GlanceWide.Stat("Spurs", sub = "Away")),
        )
        val until = GlanceWide.Detail.Stats(listOf(GlanceWide.Stat("Sun 11 am", label = "Until", accent = true)), caption = "Highland, Moray")
        val agenda = GlanceWide.Detail.Rows(listOf(GlanceWide.Row("Lunch", lead = "12:30")))
        val drive = GlanceWide.Detail.Stats(
            listOf(GlanceWide.Stat("1 h 25 min", label = "Drive"), GlanceWide.Stat("9:35 am", label = "Arrive"), GlanceWide.Stat("Heavy traffic", label = "Roads")),
        )
        fun face(headline: String, eyebrow: String? = null, visuals: Int = 0) = GlanceWideWire.Face(headline, eyebrow, visuals, bold = true)
        // Each row: label, card, panel, whether the panel is kept.
        listOf(
            Triple("crests + teams: the card takes the hero", face("Man City v Spurs", "Premier League", 2) to match, false),
            Triple("warning fits beside its panel", face("Yellow warning", "Weather warning") to until, true),
            Triple("a title too long even alone keeps its panel", face("Quarterly planning review with the whole engineering team") to agenda, true),
            Triple("figures too wide for their columns", face("Leave by 8:10") to drive, false),
        ).forEach { (label, input, kept) ->
            val (f, d) = input
            val out = GlanceWideWire.fitWidth(d, f, layouts, estimate)
            assertEquals(label, if (kept) d else null, out)
        }
        // A chart keeps its bars and loses figures that don't fit beside the ring.
        val ring = GlanceWide.Detail.Chart(
            GlanceWide.ChartData(GlanceWide.ChartKind.RING, listOf(80f)),
            stats = listOf(GlanceWide.Stat("80%", label = "Battery"), GlanceWide.Stat("3 h 20 min", label = "Left")),
        )
        assertEquals(ring.copy(stats = emptyList()), GlanceWideWire.fitWidth(ring, face("Phone"), layouts, estimate))
        // Without a measure or a layout nothing changes.
        assertEquals(match, GlanceWideWire.fitWidth(match, face("Man City v Spurs", visuals = 2), layouts, null))
        assertEquals(match, GlanceWideWire.fitWidth(match, face("Man City v Spurs", visuals = 2), emptyList(), estimate))
    }

    @Test fun hourIcons() {
        val hourly = GlanceWide.Detail.Hourly(listOf(GlanceWide.Hour("Now", 7, "7°", now = true), GlanceWide.Hour("10:00", 8, "8°", "10%")))
        val m = GlanceWideWire.encodeDetail(hourly, hourIcon = { "icon$it" }, hourIconName = { if (it == 7) "partly_cloudy" else null })!!
        @Suppress("UNCHECKED_CAST")
        val hours = m[Wire.DETAIL_HOURS] as List<Map<String, Any?>>
        assertEquals("icon7", hours[0][Wire.HOUR_ICON])
        assertEquals("partly_cloudy", hours[0][Wire.HOUR_ICON_NAME])
        assertNull(hours[1][Wire.HOUR_ICON_NAME])
        assertEquals(true, hours[0][Wire.HOUR_NOW])
        assertEquals("thunder", GlanceWideWire.iconNameForEntry("ic_weather_storm"))
        assertEquals("clear_night", GlanceWideWire.iconNameForEntry("ic_weather_clear_night"))
        assertNull(GlanceWideWire.iconNameForEntry("ic_launcher"))
        // One hour is no forecast.
        assertNull(GlanceWideWire.encodeDetail(GlanceWide.Detail.Hourly(hourly.hours.take(1))))
    }

    /** Section 4.4: a heavy payload (every card at its biggest) is cut to the limits and stays small. */
    @Test fun limits() {
        val long = "x".repeat(200)
        val details = listOf(
            GlanceWide.Detail.Rows(List(20) { GlanceWide.Row("$long $it", sub = long, lead = "1", trailing = long, endsAt = 1L + it) }, long),
            GlanceWide.Detail.Stats(List(9) { GlanceWide.Stat(long, long, long) }, long, List(9) { long }, boxed = true),
            GlanceWide.Detail.Hourly(List(30) { GlanceWide.Hour(long, 0, long, long) }),
            GlanceWide.Detail.Steps(List(10) { long }, 99, long),
            GlanceWide.Detail.Note(long, long, List(9) { long }),
            GlanceWide.Detail.Chart(
                GlanceWide.ChartData(GlanceWide.ChartKind.LEVEL_BARS, List(96) { it.toFloat() }, (0 until 96 step 4).associateWith { long }, 60..90, 70, 10f, 30f),
                long,
                List(9) { GlanceWide.Stat(long) },
            ),
        )
        val s = space("01-tiles-next.json")
        val targets = (0 until 30).map { i ->
            GlanceWideWire.targetWide(GlanceWideWire.Card("card$i", "Source$i", details[i % details.size]), tilesNext)!!
        }
        val feed = GlanceWideWire.feedWide(s, GlanceWideWire.layouts(s, tilesNext))!!
        val json = JSONObject().put("wide", GlanceWideFixtures.toJson(feed)).put("targets", JSONArray(targets.map { GlanceWideFixtures.toJson(it) }))
        val text = json.toString()
        assertTrue("payload ${text.length} chars", text.length < Wire.MAX_PAYLOAD_BYTES)
        walk(json) { key, value ->
            when (value) {
                is String -> assertTrue("$key: ${value.length}", value.length <= Wire.MAX_TEXT)
                is JSONArray -> {
                    val max = when (key) {
                        Wire.DETAIL_ROWS -> Wire.MAX_ROWS
                        Wire.DETAIL_STATS -> Wire.MAX_STATS
                        Wire.DETAIL_CHIPS -> Wire.MAX_CHIPS
                        Wire.DETAIL_HOURS -> Wire.MAX_HOURS
                        Wire.DETAIL_STEPS -> Wire.MAX_STEPS
                        Wire.CHART_VALUES -> Wire.MAX_BARS
                        Wire.CHART_LABEL_INDICES, Wire.CHART_LABEL_TEXTS -> Wire.MAX_LABELS
                        Wire.KEY_LAYOUTS -> Wire.MAX_SURFACES
                        else -> Int.MAX_VALUE
                    }
                    assertTrue("$key: ${value.length()}", value.length() <= max)
                }
            }
        }
        // The chart's highlight and marker stay inside its 48 bars; the steps' current inside its steps.
        val chart = GlanceWideWire.encodeDetail(details[5])!![Wire.DETAIL_CHART] as Map<*, *>
        assertNull(chart[Wire.CHART_HIGHLIGHT_FROM])
        assertNull(chart[Wire.CHART_MARKER])
        assertEquals(5, GlanceWideWire.encodeDetail(details[3])!![Wire.DETAIL_CURRENT])
        assertEquals(80, GlanceWideWire.text(long)!!.length)
        assertTrue(GlanceWideWire.text(long)!!.endsWith("\u2026"))
    }

    private fun limit(key: String): Int = when (key) {
        Wire.DETAIL_ROWS -> Wire.MAX_ROWS
        Wire.DETAIL_STATS -> Wire.MAX_STATS
        Wire.DETAIL_CHIPS -> Wire.MAX_CHIPS
        Wire.DETAIL_HOURS -> Wire.MAX_HOURS
        Wire.DETAIL_STEPS -> Wire.MAX_STEPS
        Wire.CHART_VALUES -> Wire.MAX_BARS
        Wire.CHART_LABEL_INDICES, Wire.CHART_LABEL_TEXTS -> Wire.MAX_LABELS
        Wire.KEY_LAYOUTS -> Wire.MAX_SURFACES
        else -> Int.MAX_VALUE
    }

    private fun limited(o: JSONObject): JSONObject = JSONObject().apply {
        o.keys().asSequence().toSet().forEach { k ->
            when (val v = o.get(k)) {
                is JSONObject -> put(k, limited(v))
                is JSONArray -> put(k, JSONArray().apply { (0 until minOf(v.length(), limit(k))).forEach { i -> v.get(i).let { e -> put(if (e is JSONObject) limited(e) else e) } } })
                else -> put(k, v)
            }
        }
    }

    private fun walk(value: Any?, key: String = "", visit: (String, Any?) -> Unit) {
        visit(key, value)
        when (value) {
            is JSONObject -> value.keys().asSequence().toSet().forEach { walk(value.get(it), it, visit) }
            is JSONArray -> (0 until value.length()).forEach { walk(value.get(it), key, visit) }
        }
    }

    /** Same JSON, numbers compared by value, a false or absent boolean the same, an absent chart min 0. */
    private fun assertJsonEquals(label: String, expected: Any?, actual: Any?) {
        when {
            expected is JSONObject && actual is JSONObject -> {
                (expected.keys().asSequence().toSet() + actual.keys().asSequence().toSet()).forEach { k ->
                    val e = expected.opt(k)
                    val a = actual.opt(k)
                    if ((e == null || e == false) && (a == null || a == false)) return@forEach
                    // A chart's min defaults to 0 (section 4.3).
                    if (k == Wire.CHART_MIN && (e as? Number)?.toDouble() ?: 0.0 == 0.0 && (a as? Number)?.toDouble() ?: 0.0 == 0.0) return@forEach
                    assertJsonEquals("$label.$k", e, a)
                }
            }
            expected is JSONArray && actual is JSONArray -> {
                assertEquals("$label length", expected.length(), actual.length())
                (0 until expected.length()).forEach { assertJsonEquals("$label[$it]", expected.get(it), actual.get(it)) }
            }
            expected is Number && actual is Number -> assertEquals(label, expected.toDouble(), actual.toDouble(), 0.001)
            else -> assertEquals(label, expected, actual)
        }
    }
}
