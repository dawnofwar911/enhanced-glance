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

package dev.dawnofwar911.enhancedglance

import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Settings search: the index covers every option and stored setting, and the filter. */
class SettingsSearchTest {

    private val options = SettingsSearch.OPTIONS

    @Test
    fun `every option has a unique id, a known page and a name`() {
        assertEquals(options.size, options.map { it.id }.toSet().size)
        options.forEach { o ->
            assertTrue("${o.id} is on unknown page ${o.route}", o.route in SettingsRoutes.ALL)
            assertTrue("${o.id} has no name", searchTitleRes(o.id) != null)
        }
    }

    @Test
    fun `every stored setting is found by search`() {
        // Every GlancePrefs setting, read off the class, so a new one fails here until it is indexed.
        val keys = GlancePrefs.Companion::class.java.methods
            .filter { it.parameterCount == 0 && it.returnType == GlancePrefs.Pref::class.java }
            .map { (it.invoke(GlancePrefs.Companion) as GlancePrefs.Pref<*>).key.name }
            .toSet()
        assertTrue("found no settings", keys.size > 40)
        val indexed = options.flatMap { it.keys }.toSet()
        val missing = keys - indexed - NOT_SETTINGS
        assertTrue("not in search: $missing", missing.isEmpty())
        // Nothing indexed under a key that doesn't exist.
        val unknown = indexed - keys
        assertTrue("indexed keys that aren't settings: $unknown", unknown.isEmpty())
    }

    @Test
    fun `every page with options has something to find`() {
        val pages = options.map { it.route }.toSet()
        // Search itself, the trusted apps list (a list, its row is on Cards API) and the pages
        // whose rows are indexed on their cards' own pages (Sport, Connections, F1 Sessions).
        val exempt = setOf(
            SettingsRoutes.SEARCH, SettingsRoutes.API_TRUSTED, SettingsRoutes.SPORT, SettingsRoutes.CONNECTIONS, SettingsRoutes.F1_SESSIONS,
        )
        val empty = SettingsRoutes.ALL - pages - exempt
        assertTrue("pages search never reaches: $empty", empty.isEmpty())
    }

    @Test
    fun `developer options rows are only searchable while the page is shown`() {
        val developerRows = options.filter { it.route == SettingsRoutes.DEVELOPER }.map { it.id }.toSet()
        assertEquals(setOf("motion_log", "f1_replay", "developer_options"), developerRows)
        // Hidden (the default): search lists none of the page's rows, and everything else as before.
        val hidden = options.filter { SettingsSearch.searchable(it, developerShown = false) }
        assertTrue(hidden.none { it.route == SettingsRoutes.DEVELOPER })
        assertEquals(options.size - developerRows.size, hidden.size)
        // Shown (after seven taps on the version): all of them, the Show developer options switch included.
        assertEquals(options, options.filter { SettingsSearch.searchable(it, developerShown = true) })
    }

    private fun entry(id: String, title: String, crumb: String) =
        SettingsSearch.Entry(options.first { it.id == id }, title, crumb)

    @Test
    fun `every word has to match, and names that start with the query come first`() {
        val entries = listOf(
            entry("commute", "Morning commute", "Cards › Calendar & travel"),
            entry("leave_by_buffer", "Extra time before leaving", "Cards › Calendar & travel › Leave by"),
            entry("leave_by", "Leave by", "Cards › Calendar & travel"),
            entry("weather", "Weather", "Cards › Weather & sky"),
        )
        val results = SettingsSearch.filter(entries, "leave")
        assertEquals("Leave by", results.first().title)
        assertTrue(results.any { it.option.id == "leave_by_buffer" })
        // By keyword: the commute is found by "leave" too.
        assertTrue(results.any { it.option.id == "commute" })
        assertTrue(results.none { it.option.id == "weather" })
        assertEquals(listOf("weather"), SettingsSearch.filter(entries, "weather sky").map { it.option.id })
        assertTrue(SettingsSearch.filter(entries, "  ").isEmpty())
    }

    companion object {
        /** Stored values that aren't settings: kept by the app itself. */
        val NOT_SETTINGS = setOf(
            "enable_smartspace_onboarding",
            "pref_hasOpenedSettings",
            "glance_last_location",
            "glance_front_card_id",
        )
    }

    @Test
    fun `rows hidden on their page are left out of search, and come back when they apply`() {
        val all = options.map { it.id }
        val defaults = SettingsSearch.Shown()
        fun hidden(state: SettingsSearch.Shown) = all.filterNot { SettingsSearch.applies(it, state) }.toSet()
        // House: Find with and Devices to ignore only while Include other devices is on.
        assertEquals(setOf("house_cast", "house_ha", "house_ignore"), hidden(defaults.copy(houseInclude = false, boldPlate = true, autoRotate = true, widePinned = true)) - setOf("wide_plate"))
        assertTrue("calendar_system" in hidden(defaults.copy(showDate = false)))
        assertTrue("calendar_system" !in hidden(defaults))
        // Weather warnings: the Met Office region with MeteoAlarm, MeteoAlarm's rows with the Met Office.
        assertEquals(setOf("warnings_region"), hidden(defaults.copy(warningSource = "meteoalarm")).filter { it.startsWith("warnings") }.toSet())
        assertEquals(setOf("warnings_country", "warnings_area"), hidden(defaults.copy(warningSource = "metoffice")).filter { it.startsWith("warnings") }.toSet())
        assertTrue(hidden(defaults).none { it.startsWith("warnings") })
        // Energy price levels need a supplier; Low battery level needs the nudge.
        assertTrue(hidden(defaults.copy(hasSupplier = false, lowBatteryNudge = false)).containsAll(listOf("energy_cheap", "energy_peak", "device_low_level")))
        assertTrue(hidden(defaults).none { it in setOf("energy_cheap", "energy_peak", "device_low_level") })
        // Appearance: rotation only with Taps, its interval only while rotating.
        assertTrue(hidden(defaults.copy(stack = true, autoRotate = true)).containsAll(listOf("rotate", "rotate_interval")))
        assertTrue("rotate_interval" !in hidden(defaults.copy(autoRotate = true)))
    }

    @Test
    fun `every row search can hide is in the index`() {
        val ids = options.map { it.id }.toSet()
        val off = SettingsSearch.Shown(
            houseInclude = false, showDate = false, warningSource = "meteoalarm", hasSupplier = false,
            lowBatteryNudge = false, boldPlate = true, stack = true, autoRotate = false, wideTiles = false,
        )
        val hidden = options.map { it.id }.filterNot { SettingsSearch.applies(it, off) } +
            options.map { it.id }.filterNot { SettingsSearch.applies(it, off.copy(warningSource = "metoffice")) }
        assertTrue(hidden.isNotEmpty())
        assertTrue(ids.containsAll(hidden))
    }

    @Test
    fun `the warning sources search reads match the stored ones`() {
        assertEquals(SettingsSearch.WARNING_SOURCE_AUTO, dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceWarnings.SOURCE_AUTO)
        assertEquals(SettingsSearch.WARNING_SOURCE_MET_OFFICE, dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceWarnings.Source.MET_OFFICE.key)
        assertEquals(SettingsSearch.WARNING_SOURCE_METEOALARM, dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceWarnings.Source.METEOALARM.key)
    }
}
