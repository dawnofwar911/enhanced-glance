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

import dev.dawnofwar911.enhancedglance.launcher.GlanceSettingsRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The settings page tree (docs/SETTINGS.md, "Structure"), and where deep links and fixes land in it. */
class SettingsTreeTest {

    private val all = SettingsRoutes.ALL

    @Test
    fun `every page is listed once, and every page's parent is a page`() {
        assertEquals(all.size, all.toSet().size)
        all.forEach { route ->
            val parent = SettingsRoutes.parentOf(route)
            assertTrue("$route has parent $parent", parent != null && SettingsRoutes.isKnown(parent))
        }
        assertNull(SettingsRoutes.parentOf(SettingsRoutes.HOME))
    }

    @Test
    fun `the home lists the seven categories, and Formula 1 and Football are reached through Cards › Sport`() {
        assertEquals(
            listOf("cards", "layout", "appearance", "connections", "api", "launcher", "about"),
            SettingsRoutes.CATEGORIES,
        )
        SettingsRoutes.CATEGORIES.forEach { assertEquals(SettingsRoutes.HOME, SettingsRoutes.parentOf(it)) }
        assertEquals(listOf(SettingsRoutes.CARDS, SettingsRoutes.SPORT, SettingsRoutes.F1), SettingsRoutes.pathOf(SettingsRoutes.F1))
        assertEquals(listOf(SettingsRoutes.CARDS, SettingsRoutes.SPORT, SettingsRoutes.FOOTBALL), SettingsRoutes.pathOf(SettingsRoutes.FOOTBALL))
        assertEquals(SettingsRoutes.FOOTBALL, SettingsRoutes.parentOf(SettingsRoutes.FOOTBALL_ADD))
    }

    @Test
    fun `the new pages sit where the design puts them`() {
        fun parent(route: String) = SettingsRoutes.parentOf(route)
        assertEquals(SettingsRoutes.CALENDAR, parent(SettingsRoutes.LEAVE_BY))
        assertEquals(SettingsRoutes.CALENDAR, parent(SettingsRoutes.COMMUTE))
        assertEquals(SettingsRoutes.WEATHER, parent(SettingsRoutes.WARNINGS))
        assertEquals(SettingsRoutes.WEATHER, parent(SettingsRoutes.UV))
        assertEquals(SettingsRoutes.WEATHER, parent(SettingsRoutes.POLLEN))
        assertEquals(SettingsRoutes.TIMERS, parent(SettingsRoutes.GOOGLE_HOME_TIMERS))
        assertEquals(SettingsRoutes.TIMERS, parent(SettingsRoutes.NEXT_ALARM))
        assertEquals(SettingsRoutes.F1, parent(SettingsRoutes.F1_SESSIONS))
        assertEquals(SettingsRoutes.F1, parent(SettingsRoutes.F1_LIVE))
        assertEquals(SettingsRoutes.F1, parent(SettingsRoutes.F1_ALERTS))
        assertEquals(SettingsRoutes.CARDS, parent(SettingsRoutes.NOW_PLAYING))
        assertEquals(SettingsRoutes.ENERGY, parent(SettingsRoutes.ENERGY_PRICES))
        assertEquals(SettingsRoutes.DEVICES, parent(SettingsRoutes.EARBUDS))
        // Date & time is part of what the Glance shows: under Layout since the Layout page (Jan 2027).
        assertEquals(SettingsRoutes.LAYOUT, parent(SettingsRoutes.DATE_TIME))
        assertEquals(SettingsRoutes.APPEARANCE, parent(SettingsRoutes.UNITS))
        assertEquals(SettingsRoutes.CONNECTIONS, parent(SettingsRoutes.HOME_ASSISTANT))
        assertEquals(SettingsRoutes.CONNECTIONS, parent(SettingsRoutes.GOOGLE_HOME))
        assertEquals(SettingsRoutes.CONNECTIONS, parent(SettingsRoutes.ENERGY_ACCOUNT))
        assertEquals(SettingsRoutes.API, parent(SettingsRoutes.API_TRUSTED))
        assertEquals(SettingsRoutes.ABOUT, parent(SettingsRoutes.UPDATES))
        assertEquals(SettingsRoutes.ABOUT, parent(SettingsRoutes.DEVELOPER))
        assertEquals(SettingsRoutes.HOME, parent(SettingsRoutes.SEARCH))
    }

    @Test
    fun `the home marks a sub-page's category in two panes`() {
        assertEquals(SettingsRoutes.CARDS, SettingsRoutes.topOf(SettingsRoutes.F1_LIVE))
        assertEquals(SettingsRoutes.CONNECTIONS, SettingsRoutes.topOf(SettingsRoutes.ENERGY_ACCOUNT))
        assertEquals(SettingsRoutes.ABOUT, SettingsRoutes.topOf(SettingsRoutes.DEVELOPER))
    }

    @Test
    fun `every page has a title`() {
        all.forEach { assertTrue("$it has no title", routeTitleRes(it) != null) }
    }

    @Test
    fun `deep links open any page of the tree, but not the home, search or an unknown page`() {
        all.filter { it != SettingsRoutes.SEARCH }.forEach { assertEquals(it, SettingsRoutes.deepLink(it)) }
        assertNull(SettingsRoutes.deepLink(SettingsRoutes.HOME))
        assertNull(SettingsRoutes.deepLink(SettingsRoutes.SEARCH))
        assertNull(SettingsRoutes.deepLink("f1"))
        assertNull(SettingsRoutes.deepLink(null))
        // Origami's OPEN_GLANCE_SETTINGS sections land on pages of the tree (layout: the Layout page).
        assertEquals(SettingsRoutes.LAYOUT, SettingsRoutes.deepLink(GlanceSettingsRules.routeFor(GlanceSettingsRules.SECTION_LAYOUT)))
        listOf("pinned", "header", "units", "cards", "content").forEach {
            assertNotNull(it, SettingsRoutes.deepLink(GlanceSettingsRules.routeFor(it)))
        }
        // The update notification opens About › Updates.
        assertEquals(SettingsRoutes.UPDATES, SettingsRoutes.deepLink(SettingsRoutes.UPDATES))
        assertEquals(
            listOf(SettingsRoutes.HOME, SettingsRoutes.ABOUT, SettingsRoutes.UPDATES),
            SettingsStack.openTop(SettingsStack.INITIAL, SettingsRoutes.UPDATES),
        )
    }

    @Test
    fun `health check fixes open the pages in their new places`() {
        assertEquals(SettingsRoutes.FOOTBALL, SettingsStatus.fixRoute(SettingsStatus.Issue.FOOTBALL_TEAMS))
        assertEquals(SettingsRoutes.GOOGLE_HOME, SettingsStatus.fixRoute(SettingsStatus.Issue.GOOGLE_HOME_SIGN_IN))
        assertEquals(SettingsRoutes.ENERGY_ACCOUNT, SettingsStatus.fixRoute(SettingsStatus.Issue.OCTOPUS_KEY))
        SettingsStatus.Issue.entries.forEach { issue ->
            SettingsStatus.fixRoute(issue)?.let { assertEquals(it, SettingsRoutes.deepLink(it)) }
        }
        assertNull(SettingsStatus.fixRoute(SettingsStatus.Issue.NO_WIDGET))
    }
}
