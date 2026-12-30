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

import dev.dawnofwar911.enhancedglance.SettingsRoutes.API
import dev.dawnofwar911.enhancedglance.SettingsRoutes.API_TRUSTED
import dev.dawnofwar911.enhancedglance.SettingsRoutes.CARDS
import dev.dawnofwar911.enhancedglance.SettingsRoutes.CONNECTIONS
import dev.dawnofwar911.enhancedglance.SettingsRoutes.F1
import dev.dawnofwar911.enhancedglance.SettingsRoutes.FOOTBALL
import dev.dawnofwar911.enhancedglance.SettingsRoutes.GOOGLE_HOME
import dev.dawnofwar911.enhancedglance.SettingsRoutes.HOME
import dev.dawnofwar911.enhancedglance.SettingsRoutes.LEAVE_BY
import dev.dawnofwar911.enhancedglance.SettingsRoutes.SEARCH
import dev.dawnofwar911.enhancedglance.SettingsRoutes.SPORT
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The settings back stack: phone (one pane) and unfolded (two panes). */
class SettingsStackTest {

    @Test
    fun `phone walks back up through every page to the home, then leaves`() {
        var s = SettingsStack.openTop(SettingsStack.INITIAL, CARDS)
        s = SettingsStack.push(s, SPORT)
        s = SettingsStack.push(s, FOOTBALL)
        assertEquals(listOf(HOME, CARDS, SPORT, FOOTBALL), s)
        s = SettingsStack.pop(s, twoPane = false)!!
        assertEquals(listOf(HOME, CARDS, SPORT), s)
        s = SettingsStack.pop(s, twoPane = false)!!
        s = SettingsStack.pop(s, twoPane = false)!!
        assertEquals(listOf(HOME), s)
        assertNull(SettingsStack.pop(s, twoPane = false))
    }

    @Test
    fun `a category from the home replaces what was open`() {
        val s = listOf(HOME, CARDS, SPORT, F1)
        assertEquals(listOf(HOME, API), SettingsStack.openTop(s, API))
        assertEquals(listOf(HOME, CARDS), SettingsStack.openTop(listOf(HOME, CARDS), CARDS))
    }

    @Test
    fun `a page opened from outside its category gets the pages above it, so back walks up`() {
        // The health check's fixes and deep links.
        assertEquals(listOf(HOME, CARDS, SPORT, FOOTBALL), SettingsStack.openTop(SettingsStack.INITIAL, FOOTBALL))
        assertEquals(listOf(HOME, CONNECTIONS, GOOGLE_HOME), SettingsStack.openTop(listOf(HOME, CARDS), GOOGLE_HOME))
        assertEquals(listOf(HOME, CONNECTIONS), SettingsStack.pop(listOf(HOME, CONNECTIONS, GOOGLE_HOME), twoPane = true))
    }

    @Test
    fun `a search result goes on top of search, and back returns to the results`() {
        val s = SettingsStack.push(SettingsStack.openTop(SettingsStack.INITIAL, SEARCH), LEAVE_BY)
        assertEquals(listOf(HOME, SEARCH, LEAVE_BY), s)
        assertEquals(listOf(HOME, SEARCH), SettingsStack.pop(s, twoPane = false))
        assertEquals(listOf(HOME, SEARCH), SettingsStack.pop(s, twoPane = true))
    }

    @Test
    fun `opening the page already on top changes nothing`() {
        val s = listOf(HOME, API, API_TRUSTED)
        assertEquals(s, SettingsStack.push(s, API_TRUSTED))
    }

    @Test
    fun `two panes leave from a category but go back from a sub-page`() {
        assertNull(SettingsStack.pop(listOf(HOME, CARDS), twoPane = true))
        assertEquals(listOf(HOME, CARDS, SPORT), SettingsStack.pop(listOf(HOME, CARDS, SPORT, FOOTBALL), twoPane = true))
    }

    @Test
    fun `the second pane shows Cards while only the home is open`() {
        assertEquals(CARDS, SettingsStack.detail(listOf(HOME)))
        assertEquals(FOOTBALL, SettingsStack.detail(listOf(HOME, CARDS, SPORT, FOOTBALL)))
    }

    @Test
    fun `the stack survives saving, and a bad saved value falls back to the home`() {
        val s = listOf(HOME, CARDS, SPORT, F1)
        assertEquals(s, SettingsStack.restore(SettingsStack.save(s)))
        assertEquals(listOf(HOME), SettingsStack.restore(""))
        assertEquals(listOf(HOME, CARDS), SettingsStack.restore(CARDS))
    }
}
