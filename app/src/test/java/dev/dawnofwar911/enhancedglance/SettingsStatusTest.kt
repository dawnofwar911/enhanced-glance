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
import dev.dawnofwar911.enhancedglance.SettingsStatus.Issue
import org.junit.Assert.assertEquals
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
}
