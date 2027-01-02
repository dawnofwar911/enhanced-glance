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

import dev.dawnofwar911.enhancedglance.SettingsStatus.Height
import dev.dawnofwar911.enhancedglance.SettingsStatus.LayoutLine
import dev.dawnofwar911.enhancedglance.SettingsStatus.LookLine
import dev.dawnofwar911.enhancedglance.SettingsStatus.Plate
import dev.dawnofwar911.enhancedglance.SettingsStatus.Issue
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The settings home's status card: which permissions it asks for, and how it sizes the widgets. */
class SettingsStatusTest {

    private val allGranted = SettingsStatus.Needs(
        notificationsGranted = true,
        notificationsUsed = true,
        calendarGranted = true,
        calendarUsed = true,
        locationGranted = true,
        locationUsed = true,
        contactsGranted = true,
        birthdaysOn = true,
        nearbyGranted = true,
        headphonesOn = true,
    )

    @Test
    fun nothingMissing_noIssues() {
        assertEquals(emptyList<Issue>(), SettingsStatus.issues(allGranted))
    }

    @Test
    fun missingPermissions_listedMostImportantFirst() {
        val needs = allGranted.copy(
            notificationsGranted = false,
            calendarGranted = false,
            locationGranted = false,
            contactsGranted = false,
            nearbyGranted = false,
        )
        assertEquals(
            listOf(Issue.NOTIFICATIONS, Issue.CALENDAR, Issue.LOCATION, Issue.CONTACTS, Issue.NEARBY),
            SettingsStatus.issues(needs),
        )
    }

    @Test
    fun missingPermission_ignoredWhileItsSourcesAreOff() {
        val needs = SettingsStatus.Needs(
            notificationsGranted = false,
            notificationsUsed = false,
            calendarGranted = false,
            calendarUsed = false,
            locationGranted = false,
            locationUsed = false,
            contactsGranted = false,
            birthdaysOn = false,
            nearbyGranted = false,
            headphonesOn = false,
        )
        assertEquals(emptyList<Issue>(), SettingsStatus.issues(needs))
    }

    @Test
    fun contactsAndNearby_onlyForTheirOptInSources() {
        val needs = allGranted.copy(contactsGranted = false, nearbyGranted = false, headphonesOn = false)
        assertEquals(listOf(Issue.CONTACTS), SettingsStatus.issues(needs))
    }

    @Test
    fun height_fromEachWidgetsTallestSize() {
        assertEquals(Height.NONE, SettingsStatus.height(emptyList(), 100f))
        assertEquals(Height.ONE_ROW, SettingsStatus.height(listOf(60f, 99f), 100f))
        assertEquals(Height.TWO_ROW, SettingsStatus.height(listOf(100f, 180f), 100f))
        assertEquals(Height.MIXED, SettingsStatus.height(listOf(60f, 180f), 100f))
    }

    @Test
    fun sourcesOn_countsTheOnes() {
        assertEquals(2 to 3, SettingsStatus.sourcesOn(listOf(true, false, true)))
        assertEquals(0 to 0, SettingsStatus.sourcesOn(emptyList()))
    }

    @Test
    fun listenerDisconnected_onlyWhenAccessIsGrantedAndUsed() {
        assertEquals(listOf(Issue.LISTENER_DISCONNECTED), SettingsStatus.issues(allGranted.copy(listenerConnected = false)))
        // Without access the fix is access itself, not a reconnect
        assertEquals(
            listOf(Issue.NOTIFICATIONS),
            SettingsStatus.issues(allGranted.copy(notificationsGranted = false, listenerConnected = false)),
        )
        assertEquals(emptyList<Issue>(), SettingsStatus.issues(allGranted.copy(notificationsUsed = false, listenerConnected = false)))
    }

    @Test
    fun postNotificationsAndExactAlarms_onlyWhenUsed() {
        val missing = allGranted.copy(postNotificationsGranted = false, exactAlarmsGranted = false)
        assertEquals(emptyList<Issue>(), SettingsStatus.issues(missing))
        assertEquals(
            listOf(Issue.POST_NOTIFICATIONS, Issue.EXACT_ALARMS),
            SettingsStatus.issues(missing.copy(postNotificationsUsed = true, exactAlarmsUsed = true)),
        )
    }

    @Test
    fun batteryRestricted_isAnIssue() {
        assertEquals(listOf(Issue.BATTERY_RESTRICTED), SettingsStatus.issues(allGranted.copy(backgroundRestricted = true)))
    }

    @Test
    fun cardsOnWithoutTheirSetup() {
        val needs = allGranted.copy(
            footballOn = true,
            footballTeamsChosen = false,
            googleHomeTimersOn = true,
            googleHomeSignedIn = false,
            octopusOn = true,
            octopusKeySet = false,
        )
        assertEquals(listOf(Issue.FOOTBALL_TEAMS, Issue.GOOGLE_HOME_SIGN_IN, Issue.OCTOPUS_KEY), SettingsStatus.issues(needs))
        val off = needs.copy(footballOn = false, googleHomeTimersOn = false, octopusOn = false)
        assertEquals(emptyList<Issue>(), SettingsStatus.issues(off))
    }

    @Test
    fun noWidget_unlessTheHomeAppShowsTheCards() {
        assertEquals(listOf(Issue.NO_WIDGET), SettingsStatus.issues(allGranted.copy(widgets = 0)))
        assertEquals(emptyList<Issue>(), SettingsStatus.issues(allGranted.copy(widgets = 0, launcherShowsCards = true)))
    }

    @Test
    fun everyIssue_inPriorityOrder() {
        val all = SettingsStatus.Needs(
            notificationsGranted = false,
            notificationsUsed = true,
            calendarGranted = false,
            calendarUsed = true,
            locationGranted = false,
            locationUsed = true,
            contactsGranted = false,
            birthdaysOn = true,
            nearbyGranted = false,
            headphonesOn = true,
            postNotificationsGranted = false,
            postNotificationsUsed = true,
            exactAlarmsGranted = false,
            exactAlarmsUsed = true,
            backgroundRestricted = true,
            footballOn = true,
            footballTeamsChosen = false,
            googleHomeTimersOn = true,
            googleHomeSignedIn = false,
            octopusOn = true,
            octopusKeySet = false,
            widgets = 0,
        )
        assertEquals(Issue.entries.filter { it != Issue.LISTENER_DISCONNECTED }, SettingsStatus.issues(all))
    }

    @Test
    fun footballTeamsChosen_storedListOrStoredLegacyTeam() {
        assertTrue(SettingsStatus.footballTeamsChosen("""[{"espnId":"1"}]""", legacyTeamIdStored = false))
        assertFalse(SettingsStatus.footballTeamsChosen("[]", legacyTeamIdStored = true))
        assertTrue(SettingsStatus.footballTeamsChosen(null, legacyTeamIdStored = true))
        // The old setting's built-in default is not a choice
        assertFalse(SettingsStatus.footballTeamsChosen("", legacyTeamIdStored = false))
    }

    @Test
    fun lookLine_widgetOnlyWhenNotHosted() {
        // hosted, widget Plate on -> expected
        val cases = listOf(
            Triple(false, true, LookLine(paging = true, plate = Plate.ON)),
            Triple(false, false, LookLine(paging = true, plate = Plate.OFF)),
            // Alex's Fold, 2 Jan 2027: hosted with Origami's plate on, the line said "Swipe · no plate"
            // from the widget's own Plate and paging, which don't reach Origami's Glance.
            Triple(true, false, LookLine(paging = false, plate = null)),
            Triple(true, true, LookLine(paging = false, plate = null)),
        )
        for ((hosted, widgetPlate, expected) in cases) {
            assertEquals("hosted=$hosted plate=$widgetPlate", expected, SettingsStatus.lookLine(hosted, widgetPlate))
        }
    }

    @Test
    fun layoutLine_layoutThenTiles() {
        // stored layout, stored tiles -> expected
        val cases = listOf(
            Triple("tiles", "next", LayoutLine(GlanceWide.LAYOUT_TILES, GlanceWide.TILES_NEXT)),
            Triple("dashboard", "pinned", LayoutLine(GlanceWide.LAYOUT_DASHBOARD, GlanceWide.TILES_PINNED)),
            // Wide card has no tiles
            Triple("card", "pinned", LayoutLine(GlanceWide.LAYOUT_CARD, null)),
            // Nothing stored: the widget's defaults, Card + tiles in order
            Triple(null, null, LayoutLine(GlanceWide.LAYOUT_TILES, GlanceWide.TILES_NEXT)),
            Triple("hexagon", "sideways", LayoutLine(GlanceWide.LAYOUT_TILES, GlanceWide.TILES_NEXT)),
        )
        for ((layout, tiles, expected) in cases) assertEquals("$layout/$tiles", expected, SettingsStatus.layoutLine(layout, tiles))
    }
}
