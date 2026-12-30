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

/**
 * What the status card at the top of the settings home asks for (docs/SETTINGS.md): each missing
 * permission that a source which is on needs, and how the placed widgets are sized. Pure, so the
 * rules are unit tested (SettingsStatusTest).
 */
internal object SettingsStatus {

    enum class Issue { NOTIFICATIONS, CALENDAR, LOCATION, CONTACTS, NEARBY }

    /** Which permissions are granted, and which sources that need them are on. */
    data class Needs(
        val notificationsGranted: Boolean,
        /** Now playing, phone timers, Wallet passes, parcels or flights is on. */
        val notificationsUsed: Boolean,
        val calendarGranted: Boolean,
        /** Calendar events or leave-by is on. */
        val calendarUsed: Boolean,
        val locationGranted: Boolean,
        /** Weather, rain soon, or Met Office warnings with the region found automatically, is on. */
        val locationUsed: Boolean,
        val contactsGranted: Boolean,
        val birthdaysOn: Boolean,
        val nearbyGranted: Boolean,
        val headphonesOn: Boolean,
    )

    /** The missing permissions, most important first; empty when nothing is missing. */
    fun issues(needs: Needs): List<Issue> = buildList {
        if (needs.notificationsUsed && !needs.notificationsGranted) add(Issue.NOTIFICATIONS)
        if (needs.calendarUsed && !needs.calendarGranted) add(Issue.CALENDAR)
        if (needs.locationUsed && !needs.locationGranted) add(Issue.LOCATION)
        if (needs.birthdaysOn && !needs.contactsGranted) add(Issue.CONTACTS)
        if (needs.headphonesOn && !needs.nearbyGranted) add(Issue.NEARBY)
    }

    enum class Height { NONE, ONE_ROW, TWO_ROW, MIXED }

    /**
     * How the placed widgets are drawn, from each one's tallest size in dp: two-row (bold) at
     * [boldMinDp] and up, as the renderer decides.
     */
    fun height(heightsDp: List<Float>, boldMinDp: Float): Height {
        if (heightsDp.isEmpty()) return Height.NONE
        val bold = heightsDp.count { it >= boldMinDp }
        return when (bold) {
            heightsDp.size -> Height.TWO_ROW
            0 -> Height.ONE_ROW
            else -> Height.MIXED
        }
    }

    /** "n of m on": how many of the [enabled] sources are on, and how many there are. */
    fun sourcesOn(enabled: List<Boolean>): Pair<Int, Int> = enabled.count { it } to enabled.size
}
