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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Origami docs/contracts/glance-wide-v1.md section 7 (a): every case of origami-core's shared
 * fixtures (core/fixtures/glance-wide-v1/01-07), decided with this app's own rules
 * ([GlanceWideWire.hostKind] = GlanceWide.kindFor, [GlanceWide.tiles], [GlanceWide.capped]) plus the
 * host's documented fallbacks (section 5.1), must give the fixture's `expect`.
 */
class GlanceWideFixturesTest {

    private val files = listOf(
        "01-tiles-next.json",
        "02-dashboard.json",
        "03-tiles-pinned.json",
        "04-card-full.json",
        "05-no-wide.json",
        "06-mismatch-narrow.json",
        "07-limits.json",
    )

    @Test fun everyFixtureCase() {
        var cases = 0
        files.forEach { name ->
            val fixture = GlanceWideFixtures.load(name)
            @Suppress("UNCHECKED_CAST")
            (fixture["cases"] as List<Map<String, Any?>>).forEach { case ->
                check(name, fixture, case)
                cases++
            }
        }
        assertTrue("cases run: $cases", cases >= 14)
    }

    @Suppress("UNCHECKED_CAST")
    private fun check(file: String, fixture: Map<String, Any?>, case: Map<String, Any?>) {
        val label = "$file / ${case["name"]}"
        val expect = case["expect"] as Map<String, Any?>
        val space = GlanceWideWire.parseSpace(fixture["space"] as Map<String, Any?>)!!
        val feed = fixture["feed"] as Map<String, Any?>
        val surface = surfaceFor(space, case)
        val wide = feed[Wire.KEY_WIDE] as? Map<String, Any?>
        val layout = (wide?.get(Wire.KEY_LAYOUTS) as? List<Map<String, Any?>>)?.firstOrNull { it[Wire.KEY_SURFACE] == surface?.surface }

        val none = case["settingOn"] != true ||
            (case["providerVersion"] as Number).toInt() < 2 ||
            surface == null || surface.surface == Wire.SURFACE_COVER ||
            surface.widthDp < Wire.MIN_WIDTH_DP || layout == null
        if (none) {
            assertEquals(label, "none", expect["kind"])
            return
        }
        surface!!
        layout!!
        val setting = layout[Wire.KEY_LAYOUT] as String
        // This app's decision for the space the host has now.
        val kind = GlanceWideWire.hostKind(surface.widthDp, surface.heightDp, setting)!!
        assertEquals(label, expect["kind"], GlanceWideWire.layoutName(kind))
        val downgraded = setting == Wire.LAYOUT_DASHBOARD && kind != GlanceWide.Kind.DASHBOARD

        // Tile count: the layout's (clamped), or the kind's when the host drew C as B.
        val sent = layout[Wire.KEY_TILE_COUNT] as? Number
        val tileCount = when (kind) {
            GlanceWide.Kind.WIDE_CARD -> 0
            GlanceWide.Kind.WIDE_TILES -> if (downgraded) 3 else (sent?.toInt() ?: 3).coerceIn(1, 3)
            else -> (sent?.toInt() ?: 4).coerceIn(1, 4)
        }
        assertEquals(label, (expect["tileCount"] as Number).toInt(), tileCount)
        assertEquals(label, kind.tiles, tileCount)

        (expect["heroShare"] as? Number)?.let { share ->
            val hero = when (kind) {
                GlanceWide.Kind.WIDE_CARD -> 1f
                GlanceWide.Kind.WIDE_TILES -> if (downgraded) GlanceWide.TILES_HERO_SHARE else ((layout[Wire.KEY_HERO_SHARE] as? Number)?.toFloat() ?: 0.6f).coerceIn(0.4f, 0.8f)
                else -> ((layout[Wire.KEY_HERO_SHARE] as? Number)?.toFloat() ?: 0.625f).coerceIn(0.4f, 0.8f)
            }
            assertEquals(label, share.toFloat(), hero, 0.001f)
        }

        (expect["sizeMismatch"] as? Boolean)?.let { mismatch ->
            val fw = (layout[Wire.KEY_FOR_WIDTH_DP] as Number).toFloat()
            val fh = (layout[Wire.KEY_FOR_HEIGHT_DP] as Number).toFloat()
            val off = Math.abs(fw - surface.widthDp) / surface.widthDp > Wire.SIZE_TOLERANCE ||
                Math.abs(fh - surface.heightDp) / surface.heightDp > Wire.SIZE_TOLERANCE
            assertEquals(label, mismatch, off)
        }

        val targets = feed["targets"] as List<Map<String, Any?>>
        val ids = targets.map { it["id"] as String }
        val wides = targets.map { it[Wire.KEY_WIDE] as? Map<String, Any?> }
        val pinned = ids.filterIndexed { i, _ -> wides[i]?.get(Wire.KEY_PINNED) == true }.toSet()
        val mode = if (layout[Wire.KEY_TILE_MODE] == Wire.TILES_PINNED) Wire.TILES_PINNED else Wire.TILES_NEXT

        (expect["tiles"] as? Map<String, Any?>)?.forEach { (front, want) ->
            val f = ids.indexOf(front)
            val own = ((wides[f]?.get(Wire.KEY_TILE_IDS) as? List<*>)?.filterIsInstance<String>() ?: emptyList())
                .take(Wire.MAX_TILE_IDS).filter { it in ids && it != front }.distinct()
            val usual = GlanceWide.tiles(ids, f, ids.size, mode, pinned).map { ids[it] }
            val got = (own + usual.filter { it !in own }).take(tileCount)
            assertEquals("$label tiles for $front", want, got)
        }

        val room = if (downgraded) {
            GlanceWide.ROOM_COMPACT
        } else {
            GlanceWideFixtures.room(layout[Wire.KEY_ROOM] as? Map<String, Any?>, GlanceWideWire.roomFor(kind))
        }
        (expect["panels"] as? Map<String, Map<String, Any?>>)?.forEach { (id, want) ->
            val i = ids.indexOf(id)
            val detail = GlanceWide.capped(GlanceWideFixtures.detail(wides[i]?.get(Wire.KEY_DETAIL) as? Map<String, Any?>), room)
            panel("$label panel $id", want, detail)
        }
    }

    private fun panel(label: String, want: Map<String, Any?>, d: GlanceWide.Detail?) {
        if (want["type"] == "none") {
            assertNull(label, d)
            return
        }
        d!!
        assertEquals(label, want["type"], GlanceWideWire.typeOf(d))
        (want["count"] as? Number)?.let { n ->
            val count = when (d) {
                is GlanceWide.Detail.Rows -> d.rows.size
                is GlanceWide.Detail.Stats -> d.stats.size
                is GlanceWide.Detail.Hourly -> d.hours.size
                is GlanceWide.Detail.Steps -> d.steps.size
                is GlanceWide.Detail.Chart -> d.chart.values.size
                is GlanceWide.Detail.Note -> d.chips.size
            }
            assertEquals("$label count", n.toInt(), count)
        }
        (want["chips"] as? Number)?.let { n ->
            val chips = when (d) {
                is GlanceWide.Detail.Stats -> d.chips.size
                is GlanceWide.Detail.Note -> d.chips.size
                else -> 0
            }
            assertEquals("$label chips", n.toInt(), chips)
        }
        (want["boxed"] as? Boolean)?.let { assertEquals("$label boxed", it, (d as GlanceWide.Detail.Stats).boxed) }
        (want["firstTitleLength"] as? Number)?.let { assertEquals("$label title", it.toInt(), (d as GlanceWide.Detail.Rows).rows.first().title.length) }
        if (d is GlanceWide.Detail.Chart) {
            (want["labels"] as? Number)?.let { assertEquals("$label labels", it.toInt(), d.chart.labels.size) }
            (want["stats"] as? Number)?.let { assertEquals("$label stats", it.toInt(), d.stats.size) }
            if (want.containsKey("highlight")) {
                val h = want["highlight"] as? List<*>
                assertEquals("$label highlight", h?.let { (it[0] as Number).toInt()..(it[1] as Number).toInt() }, d.chart.highlight)
            }
            if (want.containsKey("marker")) assertEquals("$label marker", (want["marker"] as? Number)?.toInt(), d.chart.marker)
        }
    }

    /** The surface a case looks at: its own space override, its activeSurface, else the active one. */
    @Suppress("UNCHECKED_CAST")
    private fun surfaceFor(space: GlanceWideWire.HostSpace, case: Map<String, Any?>): GlanceWideWire.Surface? {
        (case["space"] as? Map<String, Any?>)?.let { s ->
            return GlanceWideWire.parseSpace(mapOf(Wire.KEY_VERSION to 1, Wire.KEY_SURFACES to listOf(s)))!!.surfaces.first()
        }
        val name = case["activeSurface"] as? String
        return if (name != null) space.surfaces.firstOrNull { it.surface == name } else space.surfaces.firstOrNull { it.active }
    }
}
