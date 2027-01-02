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
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The wide layouts: which layout each size gets, the responsive sizes sent, and the tiles. */
class GlanceWideTest {

    @Test
    fun `narrow widgets keep the 1-row and 2-row cards whatever the setting`() {
        for (layout in listOf(GlanceWide.LAYOUT_CARD, GlanceWide.LAYOUT_TILES, GlanceWide.LAYOUT_DASHBOARD)) {
            assertEquals(Kind.ONE_ROW, GlanceWide.kindFor(411f, 60f, layout)) // Fold cover, 1 row
            assertEquals(Kind.BOLD, GlanceWide.kindFor(411f, 200f, layout)) // Fold cover, 2 rows
            assertEquals(Kind.BOLD, GlanceWide.kindFor(599f, 380f, layout))
            // Wide but only one row tall: still the 1-row card.
            assertEquals(Kind.ONE_ROW, GlanceWide.kindFor(827f, 90f, layout))
        }
    }

    @Test
    fun `wide widgets get the chosen layout, Dashboard only when tall enough`() {
        assertEquals(Kind.WIDE_CARD, GlanceWide.kindFor(827f, 200f, GlanceWide.LAYOUT_CARD))
        assertEquals(Kind.WIDE_TILES, GlanceWide.kindFor(827f, 200f, GlanceWide.LAYOUT_TILES))
        assertEquals(Kind.WIDE_TILES, GlanceWide.kindFor(600f, 100f, GlanceWide.LAYOUT_TILES))
        assertEquals(Kind.WIDE_TILES, GlanceWide.kindFor(827f, 200f, GlanceWide.LAYOUT_DASHBOARD))
        assertEquals(Kind.DASHBOARD, GlanceWide.kindFor(827f, 320f, GlanceWide.LAYOUT_DASHBOARD))
        // A tall wide card stays a wide card, and tiles stay tiles.
        assertEquals(Kind.WIDE_CARD, GlanceWide.kindFor(827f, 320f, GlanceWide.LAYOUT_CARD))
        assertEquals(Kind.WIDE_TILES, GlanceWide.kindFor(827f, 320f, GlanceWide.LAYOUT_TILES))
        // Unknown values fall back to Card + tiles.
        assertEquals(GlanceWide.LAYOUT_TILES, GlanceWide.layoutOf("nonsense"))
        assertEquals(GlanceWide.LAYOUT_TILES, GlanceWide.layoutOf(null))
    }

    @Test
    fun `the wide sizes are sent only for a widget that is wide somewhere`() {
        val cover = listOf(411f to 200f)
        assertEquals(listOf(Kind.ONE_ROW, Kind.BOLD), GlanceWide.breakpoints(GlanceWide.LAYOUT_TILES, cover).map { it.kind })
        // Mirrored widget: cover and inner sizes both reported.
        val both = listOf(411f to 200f, 827f to 200f)
        val tiles = GlanceWide.breakpoints(GlanceWide.LAYOUT_TILES, both)
        assertEquals(listOf(Kind.ONE_ROW, Kind.BOLD, Kind.WIDE_TILES), tiles.map { it.kind })
        assertEquals(GlanceWide.WIDE_MIN_WIDTH_DP, tiles.last().width)
        // No size known yet: send the wide one too, so unfolding never shows a stretched card.
        assertEquals(3, GlanceWide.breakpoints(GlanceWide.LAYOUT_CARD, emptyList()).size)
        val dash = GlanceWide.breakpoints(GlanceWide.LAYOUT_DASHBOARD, both)
        assertEquals(listOf(Kind.ONE_ROW, Kind.BOLD, Kind.WIDE_TILES, Kind.DASHBOARD), dash.map { it.kind })
        assertEquals(GlanceWide.DASHBOARD_MIN_HEIGHT_DP, dash.last().height)
        // Every breakpoint's own size is drawn as its kind (what the launcher will pick).
        dash.forEach { assertEquals(it.kind, GlanceWide.kindFor(it.width, it.height, GlanceWide.LAYOUT_DASHBOARD)) }
    }

    @Test
    fun `tiles keep one order whichever card is in front`() {
        val sources = listOf("Weather", "Calendar", "Energy", "Parcel", "F1")
        // Each row: the card in front, tile count, tiles. The others in page order, never rotated
        // (EG 2 Jan 2027 recording: the list reshuffled on every swipe).
        listOf(
            Triple(0, 3, listOf(1, 2, 3)),
            Triple(3, 3, listOf(0, 1, 2)),
            Triple(3, 4, listOf(0, 1, 2, 4)),
            Triple(4, 3, listOf(0, 1, 2)),
        ).forEach { (front, count, want) ->
            assertEquals("front $front", want, GlanceWide.tiles(sources, front, count, GlanceWide.TILES_NEXT, emptySet()))
        }
        // Fewer cards than tiles: each other card once, never the one in front.
        assertEquals(listOf(0), GlanceWide.tiles(listOf("A", "B"), 1, 3, GlanceWide.TILES_NEXT, emptySet()))
        assertTrue(GlanceWide.tiles(listOf("A"), 0, 3, GlanceWide.TILES_NEXT, emptySet()).isEmpty())
        // An out-of-range page is held to the cards there are.
        assertEquals(listOf(0, 1), GlanceWide.tiles(listOf("A", "B", "C"), 9, 3, GlanceWide.TILES_NEXT, emptySet()))
    }

    @Test
    fun `pinned tiles come first in page order, then the rest in page order`() {
        val sources = listOf("Weather", "Calendar", "Energy", "Parcel", "F1")
        val pinned = setOf("Weather", "F1")
        assertEquals(listOf(0, 4, 1, 2, 3), GlanceWide.tileOrder(sources, GlanceWide.TILES_PINNED, pinned))
        assertEquals(listOf(0, 4, 2), GlanceWide.tiles(sources, 1, 3, GlanceWide.TILES_PINNED, pinned))
        // The pinned card in front isn't a tile too.
        assertEquals(listOf(4, 1, 2), GlanceWide.tiles(sources, 0, 3, GlanceWide.TILES_PINNED, pinned))
        // Nothing pinned is the same as in order.
        assertEquals(
            GlanceWide.tiles(sources, 2, 3, GlanceWide.TILES_NEXT, emptySet()),
            GlanceWide.tiles(sources, 2, 3, GlanceWide.TILES_PINNED, emptySet()),
        )
        // Two cards from one pinned source both count.
        assertEquals(listOf(1, 2, 3), GlanceWide.tiles(listOf("T", "Timer", "Timer", "X"), 0, 3, GlanceWide.TILES_PINNED, setOf("Timer")))
    }

    @Test
    fun `the card side matches the layouts' weights`() {
        val (w, h) = GlanceWide.heroSize(Kind.WIDE_TILES, 808f, 200f, 8f)
        assertEquals(480f, w, 0.01f)
        assertEquals(200f, h, 0.01f)
        val (dw, dh) = GlanceWide.heroSize(Kind.DASHBOARD, 827f, 328f, 8f)
        assertEquals(827f, dw, 0.01f)
        assertEquals(200f, dh, 0.01f)
        assertEquals(827f to 200f, GlanceWide.heroSize(Kind.WIDE_CARD, 827f, 200f, 8f))
    }

    @Test
    fun `panels are cut to the room they have, and empty ones show nothing`() {
        val rows = GlanceWide.Detail.Rows((1..6).map { GlanceWide.Row(title = "Row $it") })
        assertEquals(5, (GlanceWide.capped(rows, GlanceWide.ROOM_FULL) as GlanceWide.Detail.Rows).rows.size)
        assertEquals(4, (GlanceWide.capped(rows, GlanceWide.ROOM_COMPACT) as GlanceWide.Detail.Rows).rows.size)
        // Rows with a second line are twice as tall: three at most.
        val twoLine = GlanceWide.Detail.Rows((1..6).map { GlanceWide.Row(title = "Row $it", sub = if (it == 2) "Room 3" else null) })
        assertEquals(3, (GlanceWide.capped(twoLine, GlanceWide.ROOM_FULL) as GlanceWide.Detail.Rows).rows.size)
        assertNull(GlanceWide.capped(GlanceWide.Detail.Rows(emptyList()), GlanceWide.ROOM_FULL))
        val hours = GlanceWide.Detail.Hourly((0..8).map { GlanceWide.Hour("$it", 0, "8°") })
        assertEquals(7, (GlanceWide.capped(hours, GlanceWide.ROOM_FULL) as GlanceWide.Detail.Hourly).hours.size)
        assertEquals(4, (GlanceWide.capped(hours, GlanceWide.ROOM_COMPACT) as GlanceWide.Detail.Hourly).hours.size)
        assertNull(GlanceWide.capped(GlanceWide.Detail.Hourly(listOf(GlanceWide.Hour("Now", 0, "8°"))), GlanceWide.ROOM_FULL))
        assertNull(GlanceWide.capped(GlanceWide.Detail.Note(null, " "), GlanceWide.ROOM_FULL))
        val stats = GlanceWide.Detail.Stats((1..5).map { GlanceWide.Stat("$it") }, chips = listOf("a", "b", "c", "d"))
        val full = GlanceWide.capped(stats, GlanceWide.ROOM_FULL) as GlanceWide.Detail.Stats
        assertEquals(4, full.stats.size)
        assertEquals(3, full.chips.size)
        assertNull(GlanceWide.capped(null, GlanceWide.ROOM_FULL))
    }
}
