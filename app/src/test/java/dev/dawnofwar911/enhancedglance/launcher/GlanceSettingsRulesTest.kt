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

import dev.dawnofwar911.core.protocol.GlanceSettings
import dev.dawnofwar911.core.protocol.Packages
import dev.dawnofwar911.enhancedglance.launcher.GlanceSettingsRules.Fit
import dev.dawnofwar911.enhancedglance.launcher.GlanceSettingsRules.HostSize
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

/**
 * glance-settings v1 (Origami docs/contracts/glance-settings-v1.md) against origami-core's fixtures
 * (fixtures/glance-settings-v1): A1 the getSettings schema, A2 setSetting, A3 the fit rule, A4 the
 * caller check; plus feature detection of Origami's hostSettings and the deep-link sections.
 */
class GlanceSettingsRulesTest {

    /** The fixture's English texts (this app's English strings are the same). */
    private val texts = GlanceSettingsRules.Texts(
        layoutSection = "Layout",
        layoutTitle = "Wide layout",
        layoutSummary = "On the unfolded inner screen",
        card = "Wide card",
        cardSummary = "The card with its detail beside it",
        tiles = "Card + tiles",
        tilesSummary = "The card, its detail and three small cards",
        dashboard = "Dashboard",
        dashboardSummary = "The card on top, four small cards below",
        tilesShow = "Tiles show",
        tilesNext = "Next cards",
        tilesPinned = "Pinned cards first",
        pinned = "Pinned cards",
        pinnedSummary = "Choose which cards stay on the tiles",
        contentSection = "Cards",
        cards = "Cards and order",
        cardsSummary = "What shows, and in which order",
        header = "Date and time",
    )

    /** An in-memory backend: the prefs and the revision file. */
    private class FakeBackend(var v: GlanceSettingsRules.Values, var rev: Long, val t: GlanceSettingsRules.Texts) : GlanceSettingsRules.Backend {
        var writes = 0
        override fun values() = v
        override fun revision() = rev
        override fun write(values: GlanceSettingsRules.Values): Long {
            writes++
            rev = GlanceSettingsRules.nextRevision(GlanceSettingsRules.signature(v), rev, values)
            v = values
            return rev
        }
        override fun texts() = t
    }

    // ---- A1 ----

    @Test fun a1_getSettingsMatchesTheFixture() {
        val fixture = GlanceSettingsFixtures.json("get-settings.json")
        val ours = GlanceWideFixtures.toJson(GlanceSettingsRules.schema(GlanceSettingsRules.Values("dashboard", "next"), 4, texts))
        assertSameJson("", fixture, ours)
    }

    @Test fun a1_schemaThroughTheProviderCall() {
        val backend = FakeBackend(GlanceSettingsRules.Values("dashboard", "next"), 4, texts)
        val reply = GlanceSettingsRules.call(GlanceSettings.METHOD_GET_SETTINGS, mapOf("version" to 1, "host" to Packages.ORIGAMI), true, backend)
        assertSameJson("", GlanceSettingsFixtures.json("get-settings.json"), GlanceWideFixtures.toJson(reply!!))
        // Limits: <= 6 sections, <= 12 items, <= 6 options, titles <= 80, summaries <= 160.
        @Suppress("UNCHECKED_CAST")
        val sections = reply["sections"] as List<Map<String, Any?>>
        assertTrue(sections.size <= 6)
        sections.forEach { s ->
            @Suppress("UNCHECKED_CAST")
            val items = s["items"] as List<Map<String, Any?>>
            assertTrue(items.size <= 12)
            items.forEach { i ->
                assertTrue((i["title"] as String).length <= 80)
                ((i["summary"] as? String)?.length ?: 0).let { assertTrue(it <= 160) }
                ((i["options"] as? List<*>)?.size ?: 0).let { assertTrue(it <= 6) }
            }
        }
    }

    @Test fun a1_schemaThresholdsAreTheWidgetsOwn() {
        assertEquals(600f to null, GlanceSettingsRules.requires("card"))
        assertEquals(600f to null, GlanceSettingsRules.requires("tiles"))
        assertEquals(600f to 250f, GlanceSettingsRules.requires("dashboard"))
        assertEquals("tiles", GlanceSettingsRules.fallback("dashboard"))
    }

    // ---- A2 ----

    @Test fun a2_setSettingWritesAndBumpsTheRevision() {
        val f = GlanceSettingsFixtures.load("set-setting.json")
        @Suppress("UNCHECKED_CAST")
        val request = f["request"] as Map<String, Any?>
        val backend = FakeBackend(GlanceSettingsRules.Values("dashboard", "next"), 4, texts)
        val reply = GlanceSettingsRules.call(GlanceSettings.METHOD_SET_SETTING, request, true, backend)!!
        assertEquals(true, reply["ok"])
        assertEquals(5L, reply["revision"])
        assertEquals("tiles", backend.v.layout)
        assertEquals(1, backend.writes)
        assertSameJson("", GlanceSettingsFixtures.json("set-setting.json").getJSONObject("reply"), GlanceWideFixtures.toJson(reply))
    }

    @Test fun a2_badValueWritesNothing() {
        val f = GlanceSettingsFixtures.load("set-setting.json")
        @Suppress("UNCHECKED_CAST")
        val refused = f["refused"] as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val request = refused["request"] as Map<String, Any?>
        val backend = FakeBackend(GlanceSettingsRules.Values("dashboard", "next"), 4, texts)
        val reply = GlanceSettingsRules.call(GlanceSettings.METHOD_SET_SETTING, request, true, backend)!!
        assertEquals(false, reply["ok"])
        assertEquals("bad_value", reply["error"])
        assertEquals(4L, reply["revision"])
        assertEquals(0, backend.writes)
        assertEquals("dashboard", backend.v.layout)
        assertSameJson("", GlanceSettingsFixtures.json("set-setting.json").getJSONObject("refused").getJSONObject("reply"), GlanceWideFixtures.toJson(reply))
    }

    @Test fun a2_otherErrors() {
        val backend = FakeBackend(GlanceSettingsRules.Values("tiles", "next"), 7, texts)
        fun set(key: String?, value: Any?) = GlanceSettingsRules.call(GlanceSettings.METHOD_SET_SETTING, mapOf("key" to key, "value" to value), true, backend)!!
        assertEquals("unknown_key", set("glance_wide_hexagon", "x")["error"])
        assertEquals("not_allowed", set("glance_wide_pinned", "x")["error"])
        assertEquals("not_allowed", set("cards", "x")["error"])
        assertEquals("bad_value", set("glance_wide_layout", true)["error"])
        assertEquals("bad_value", set("glance_wide_tiles", "dashboard")["error"])
        assertEquals(0, backend.writes)
        // The same value again: ok, nothing written, the revision stays.
        val same = set("glance_wide_layout", "tiles")
        assertEquals(true, same["ok"])
        assertEquals(7L, same["revision"])
        assertEquals(0, backend.writes)
        // Tiles show: pinned, revision bumped, a stale revision isn't an error.
        val pinned = GlanceSettingsRules.call(
            GlanceSettings.METHOD_SET_SETTING,
            mapOf("key" to "glance_wide_tiles", "value" to "pinned", "revision" to 1L),
            true,
            backend,
        )!!
        assertEquals(true, pinned["ok"])
        assertEquals(8L, pinned["revision"])
        assertEquals("pinned", backend.v.tiles)
        assertNull(GlanceSettingsRules.call("deleteEverything", emptyMap(), true, backend))
    }

    @Test fun revisionFollowsTheValues() {
        val a = GlanceSettingsRules.Values("tiles", "next")
        assertEquals(1L, GlanceSettingsRules.nextRevision(null, 1L, a))
        assertEquals(3L, GlanceSettingsRules.nextRevision(GlanceSettingsRules.signature(a), 3L, a))
        assertEquals(4L, GlanceSettingsRules.nextRevision(GlanceSettingsRules.signature(a), 3L, a.copy(layout = "card")))
        assertEquals(GlanceSettingsRules.Values("tiles", "next"), GlanceSettingsRules.values("hexagon", null))
    }

    // ---- A3 ----

    @Test fun a3_fitCases() {
        val f = GlanceSettingsFixtures.load("fit-cases.json")
        @Suppress("UNCHECKED_CAST")
        val cases = f["cases"] as List<Map<String, Any?>>
        assertEquals(7, cases.size)
        cases.forEach { c ->
            val name = c["name"] as String
            val size = size(c)
            val m = measured(c)
            val wide = c["wideAllowed"] as Boolean
            val option = (c["option"] as String).substringBefore(' ')
            // "next (glance_wide_tiles)": an option with no requirement.
            val fit = if (option in setOf("card", "tiles", "dashboard")) {
                GlanceSettingsRules.fitLayout(option, size, m, wide)
            } else {
                GlanceSettingsRules.fit(null, null, size, m, wide)
            }
            @Suppress("UNCHECKED_CAST")
            val expect = c["expect"] as Map<String, Any?>
            when (expect["fit"]) {
                "fits" -> assertEquals(name, Fit.Fits, fit)
                "wideOff" -> assertEquals(name, Fit.WideOff, fit)
                "cantFit" -> assertEquals(name, Fit.CantFit(expect["why"] as String), fit)
                "needsBigger" -> {
                    assertTrue(name, fit is Fit.NeedsBigger)
                    @Suppress("UNCHECKED_CAST")
                    val to = expect["to"] as Map<String, Any?>
                    assertEquals(name, (to["rows"] as Number).toInt(), (fit as Fit.NeedsBigger).to.rows)
                    assertEquals(name, to["width"], fit.to.width)
                }
                else -> fail("$name: unknown fit ${expect["fit"]}")
            }
            if (expect.containsKey("shownNow") && option in setOf("card", "tiles", "dashboard")) {
                assertEquals(name, expect["shownNow"], GlanceSettingsRules.shownNow(option, size, m, wide))
            }
        }
    }

    @Test fun a3_requests() {
        val f = GlanceSettingsFixtures.load("fit-cases.json")
        @Suppress("UNCHECKED_CAST")
        val requests = f["requests"] as List<Map<String, Any?>>
        assertEquals(5, requests.size)
        requests.forEach { r ->
            val name = r["name"] as String
            @Suppress("UNCHECKED_CAST")
            val x = r["extras"] as Map<String, Any?>
            val got = GlanceSettingsRules.requested(
                size(r),
                measured(r),
                (x["minWidthDp"] as? Number)?.toFloat(),
                (x["minHeightDp"] as? Number)?.toFloat(),
                (x["rows"] as? Number)?.toInt(),
                x["width"] as? String,
            )
            @Suppress("UNCHECKED_CAST")
            val expect = r["expect"] as? Map<String, Any?>
            if (expect == null) {
                assertNull(name, got)
            } else {
                assertEquals(name, (expect["rows"] as Number).toInt(), got?.rows)
                assertEquals(name, expect["width"], got?.width)
            }
        }
    }

    @Test fun a3_alexsCase() {
        // Build 313: Dashboard at 2 rows, full width -> needs 3 rows, Card + tiles until then.
        val size = HostSize(2, "full", "pinned")
        val m = GlanceSettingsRules.measured(828f, 195f, 2, 118f)
        val fit = GlanceSettingsRules.fitLayout("dashboard", size, m, true) as Fit.NeedsBigger
        assertTrue(fit.rowsChange)
        assertFalse(fit.widthChange)
        assertEquals(3, fit.to.rows)
        assertEquals("tiles", GlanceSettingsRules.shownNow("dashboard", size, m, true))
    }

    // ---- A4 ----

    @Test fun a4_onlyOrigamiSignedByItsPinGetsAnAnswer() {
        val backend = FakeBackend(GlanceSettingsRules.Values("tiles", "next"), 1, texts)
        val origami = arrayOf(Packages.ORIGAMI)
        assertTrue(GlanceSettingsRules.callerIsOrigami(origami) { true })
        // Wrong signature, another package, a shared uid without Origami, no package, a failing check.
        assertFalse(GlanceSettingsRules.callerIsOrigami(origami) { false })
        assertFalse(GlanceSettingsRules.callerIsOrigami(arrayOf("com.example.launcher")) { true })
        assertFalse(GlanceSettingsRules.callerIsOrigami(arrayOf("com.example.a", "com.example.b")) { true })
        assertFalse(GlanceSettingsRules.callerIsOrigami(null) { true })
        assertFalse(GlanceSettingsRules.callerIsOrigami(origami) { error("no package") })
        listOf(GlanceSettings.METHOD_GET_SETTINGS, GlanceSettings.METHOD_SET_SETTING).forEach { method ->
            val allowed = GlanceSettingsRules.callerIsOrigami(arrayOf("com.example.launcher")) { true }
            assertNull(method, GlanceSettingsRules.call(method, mapOf("key" to "glance_wide_layout", "value" to "card"), allowed, backend))
        }
        assertEquals(0, backend.writes)
        assertEquals("tiles", backend.v.layout)
    }

    // ---- host settings (feature detection) ----

    @Test fun hostSettingsFromTheFixture() {
        val reply = GlanceSettingsFixtures.load("host-info.json")
        val hs = GlanceSettingsRules.hostSettings(reply)!!
        assertEquals(2, hs.rows)
        assertEquals(3, hs.maxRows)
        assertEquals("full", hs.width)
        assertEquals("pinned", hs.placement)
        assertTrue(hs.plate && hs.plateFrosted && hs.wideAllowed && hs.canResize && hs.isDefaultHome)
        // Its getHost is still a hosted glance-wide v1 reply.
        assertTrue(GlanceHostRule.hosted(true, reply))
    }

    @Test fun olderOrigamiHasNoHostSettings() {
        // glance-wide v1 only (no settingsVersion): keep today's behaviour.
        @Suppress("UNCHECKED_CAST")
        val v1 = GlanceWideFixtures.load("host-info.json")["host"] as Map<String, Any?>
        assertNull(GlanceSettingsRules.hostSettings(v1))
        assertTrue(GlanceHostRule.hosted(true, v1))
        val reply = GlanceSettingsFixtures.load("host-info.json")
        assertNull(GlanceSettingsRules.hostSettings(reply - "settingsVersion"))
        assertNull(GlanceSettingsRules.hostSettings(reply + ("settingsVersion" to 0)))
        assertNull(GlanceSettingsRules.hostSettings(reply - "hostSettings"))
        assertNull(GlanceSettingsRules.hostSettings(reply + ("hostSettings" to "nope")))
        @Suppress("UNCHECKED_CAST")
        val hs = reply["hostSettings"] as Map<String, Any?>
        assertNull(GlanceSettingsRules.hostSettings(reply + ("hostSettings" to hs + ("version" to 2))))
        assertNull(GlanceSettingsRules.hostSettings(null))
        // A newer settingsVersion that still sends a v1 hostSettings is read.
        assertEquals(2, GlanceSettingsRules.hostSettings(reply + ("settingsVersion" to 2))?.rows)
    }

    @Test fun measuredInnerSurface() {
        @Suppress("UNCHECKED_CAST")
        val v1 = GlanceWideFixtures.load("host-info.json")["host"] as Map<String, Any?>
        val m = GlanceSettingsRules.measuredInner(v1)!!
        assertEquals(828f, m.widthDp)
        assertEquals(236f, m.heightDp)
        assertEquals(2, m.rows)
        assertEquals(118f, m.cellHeightDp)
        assertEquals("full", m.width)
        assertNull(GlanceSettingsRules.measuredInner(GlanceSettingsFixtures.load("host-info.json")))
        assertNull(GlanceSettingsRules.measuredInner(null))
    }

    @Test fun deepLinkSections() {
        // Origami's "Content and layout" link (section layout) opens the Layout page.
        assertEquals("layout", GlanceSettingsRules.routeFor("layout"))
        assertEquals("layout", GlanceSettingsRules.routeFor("pinned"))
        assertEquals("cards", GlanceSettingsRules.routeFor("cards"))
        assertEquals("layout/date_time", GlanceSettingsRules.routeFor("header"))
        assertEquals("appearance/units", GlanceSettingsRules.routeFor("units"))
        assertNull(GlanceSettingsRules.routeFor("hexagon"))
        assertNull(GlanceSettingsRules.routeFor(null))
    }

    // ---- helpers ----

    private fun size(c: Map<String, Any?>): HostSize {
        @Suppress("UNCHECKED_CAST")
        val s = c["size"] as Map<String, Any?>
        return HostSize((s["rows"] as Number).toInt(), s["width"] as String, s["placement"] as String)
    }

    private fun measured(c: Map<String, Any?>): GlanceSettingsRules.Measured? {
        @Suppress("UNCHECKED_CAST")
        val m = c["measured"] as? Map<String, Any?> ?: return null
        return GlanceSettingsRules.measured(
            (m["widthDp"] as Number).toFloat(),
            (m["heightDp"] as Number).toFloat(),
            (m["rows"] as Number).toInt(),
            (m["cellHeightDp"] as Number).toFloat(),
        )
    }

    /** Same keys, same JSON types, same values (numbers compared as numbers). */
    private fun assertSameJson(path: String, expected: Any?, actual: Any?) {
        when (expected) {
            is JSONObject -> {
                assertTrue("$path: not an object: $actual", actual is JSONObject)
                actual as JSONObject
                val keys = expected.keys().asSequence().toSet()
                assertEquals("$path keys", keys, actual.keys().asSequence().toSet())
                keys.forEach { assertSameJson("$path.$it", expected.get(it), actual.get(it)) }
            }
            is JSONArray -> {
                assertTrue("$path: not an array: $actual", actual is JSONArray)
                actual as JSONArray
                assertEquals("$path length", expected.length(), actual.length())
                for (i in 0 until expected.length()) assertSameJson("$path[$i]", expected.get(i), actual.get(i))
            }
            is Number -> {
                assertTrue("$path: not a number: $actual", actual is Number)
                assertEquals(path, expected.toDouble(), (actual as Number).toDouble(), 0.001)
            }
            else -> assertEquals(path, expected, actual)
        }
    }
}

/** origami-core's glance-settings v1 fixtures, read from the submodule: core/fixtures/glance-settings-v1. */
internal object GlanceSettingsFixtures {
    val dir: File by lazy {
        var d: File? = File(System.getProperty("user.dir")).absoluteFile
        while (d != null) {
            val f = File(d, "core/fixtures/glance-settings-v1")
            if (f.isDirectory) return@lazy f
            d = d.parentFile
        }
        error("glance-settings-v1 fixtures not found (init the core submodule: git submodule update --init)")
    }

    fun json(name: String): JSONObject = JSONObject(File(dir, name).readText())

    fun load(name: String): Map<String, Any?> = GlanceWideFixtures.toMap(json(name))
}
