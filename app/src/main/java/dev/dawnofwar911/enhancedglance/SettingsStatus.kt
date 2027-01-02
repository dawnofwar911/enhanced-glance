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

import dev.dawnofwar911.core.protocol.GlanceSettings
import dev.dawnofwar911.enhancedglance.launcher.GlanceSettingsRules

/**
 * The health check, the status card at the top of the settings home (docs/SETTINGS.md): each
 * missing or revoked permission that a source which is on needs, a notification listener Android
 * has disconnected, background restrictions, a card that is on but not set up, and no widget
 * placed (unless the home app shows the cards itself); then how the placed widgets are sized.
 * Each problem has a one-tap fix in the card. Pure, so the rules are unit tested (SettingsStatusTest).
 */
internal object SettingsStatus {

    enum class Issue {
        NOTIFICATIONS,
        /** Notification access is on but Android has not connected (or has dropped) the listener. */
        LISTENER_DISCONNECTED,
        CALENDAR,
        LOCATION,
        CONTACTS,
        NEARBY,
        /** F1 alerts are on but Android may not post notifications. */
        POST_NOTIFICATIONS,
        /** F1 or football live tracking is on but exact alarms are not allowed (Android 12). */
        EXACT_ALARMS,
        /** Android restricts the app in the background (battery "Restricted"). */
        BATTERY_RESTRICTED,
        /** Football is on with no team picked. */
        FOOTBALL_TEAMS,
        /** Google Home timers are on while signed out of Google Home. */
        GOOGLE_HOME_SIGN_IN,
        /** Octopus Energy is on without an API key. */
        OCTOPUS_KEY,
        /** No widget on the home screen, and the home app doesn't show the cards itself. */
        NO_WIDGET,
    }

    /**
     * The settings page an issue's fix opens, or null when the fix is outside the settings (a
     * permission dialog, Android's app info, pinning the widget). Pages in their new places
     * (docs/SETTINGS.md, "Structure"); tested against the page tree.
     */
    fun fixRoute(issue: Issue): String? = when (issue) {
        Issue.FOOTBALL_TEAMS -> SettingsRoutes.FOOTBALL
        Issue.GOOGLE_HOME_SIGN_IN -> SettingsRoutes.GOOGLE_HOME
        Issue.OCTOPUS_KEY -> SettingsRoutes.ENERGY_ACCOUNT
        else -> null
    }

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
        /** The notification listener is connected (only read while notification access is granted). */
        val listenerConnected: Boolean = true,
        val postNotificationsGranted: Boolean = true,
        /** F1 alerts are on. */
        val postNotificationsUsed: Boolean = false,
        val exactAlarmsGranted: Boolean = true,
        /** F1 (live card or alerts) or football is on. */
        val exactAlarmsUsed: Boolean = false,
        val backgroundRestricted: Boolean = false,
        val footballOn: Boolean = false,
        val footballTeamsChosen: Boolean = true,
        val googleHomeTimersOn: Boolean = false,
        val googleHomeSignedIn: Boolean = true,
        val octopusOn: Boolean = false,
        val octopusKeySet: Boolean = true,
        /** Enhanced Glance widgets on the home screen. */
        val widgets: Int = 1,
        /** The home app holds the launcher API permission, so it shows the cards without a widget. */
        val launcherShowsCards: Boolean = false,
    )

    /** The problems, most important first; empty when nothing needs fixing. */
    fun issues(needs: Needs): List<Issue> = buildList {
        if (needs.notificationsUsed && !needs.notificationsGranted) add(Issue.NOTIFICATIONS)
        if (needs.notificationsUsed && needs.notificationsGranted && !needs.listenerConnected) add(Issue.LISTENER_DISCONNECTED)
        if (needs.calendarUsed && !needs.calendarGranted) add(Issue.CALENDAR)
        if (needs.locationUsed && !needs.locationGranted) add(Issue.LOCATION)
        if (needs.birthdaysOn && !needs.contactsGranted) add(Issue.CONTACTS)
        if (needs.headphonesOn && !needs.nearbyGranted) add(Issue.NEARBY)
        if (needs.postNotificationsUsed && !needs.postNotificationsGranted) add(Issue.POST_NOTIFICATIONS)
        if (needs.exactAlarmsUsed && !needs.exactAlarmsGranted) add(Issue.EXACT_ALARMS)
        if (needs.backgroundRestricted) add(Issue.BATTERY_RESTRICTED)
        if (needs.footballOn && !needs.footballTeamsChosen) add(Issue.FOOTBALL_TEAMS)
        if (needs.googleHomeTimersOn && !needs.googleHomeSignedIn) add(Issue.GOOGLE_HOME_SIGN_IN)
        if (needs.octopusOn && !needs.octopusKeySet) add(Issue.OCTOPUS_KEY)
        if (needs.widgets == 0 && !needs.launcherShowsCards) add(Issue.NO_WIDGET)
    }

    /**
     * Whether the football teams were picked: a stored team list, or the old single-team setting
     * stored by a user (its unstored default doesn't count as a choice).
     */
    fun footballTeamsChosen(teamsJson: String?, legacyTeamIdStored: Boolean): Boolean {
        val json = teamsJson?.trim().orEmpty()
        if (json.isNotEmpty()) return json != "[]"
        return legacyTeamIdStored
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

    /** The Glance's backing as a summary names it: "no plate", "plate", "frosted plate". */
    enum class Plate { OFF, ON, FROSTED }

    /**
     * What Appearance's line on the settings home says after the colours: the paging (Taps, Swipe
     * or rotation) and the plate of this app's widget when Origami doesn't host; while it hosts,
     * the Glance Origami draws (its rows and its plate from glance-settings v1 hostSettings),
     * because the widget's Plate and paging don't reach that Glance (`GlanceHostRule.Backing`).
     * An older Origami (no hostSettings) says nothing about its size or plate.
     */
    data class AppearanceLine(val paging: Boolean, val rows: Int?, val plate: Plate?)

    fun appearanceLine(hosted: Boolean, host: GlanceSettingsRules.HostSettings?, widgetPlate: Boolean): AppearanceLine = when {
        !hosted -> AppearanceLine(paging = true, rows = null, plate = if (widgetPlate) Plate.ON else Plate.OFF)
        host == null -> AppearanceLine(paging = false, rows = null, plate = null)
        else -> AppearanceLine(paging = false, rows = host.rows, plate = plate(host))
    }

    /**
     * Appearance › Size and position while Origami hosts: one row for Origami's part, "Set in
     * Origami · 2 rows · full width on the inner screen · plate". Full width is named only when on
     * (it is also what turns Origami's wide layouts on); Placement isn't part of the line.
     */
    data class HostLook(val rows: Int, val fullWidth: Boolean, val plate: Plate)

    fun hostLook(host: GlanceSettingsRules.HostSettings): HostLook =
        HostLook(host.rows, host.width == GlanceSettings.WIDTH_FULL, plate(host))

    private fun plate(host: GlanceSettingsRules.HostSettings): Plate = when {
        !host.plate -> Plate.OFF
        host.plateFrosted -> Plate.FROSTED
        else -> Plate.ON
    }
}
