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

import android.content.Context
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.datastore.preferences.core.Preferences
import dev.dawnofwar911.enhancedglance.energy.EnergySuppliers
import dev.dawnofwar911.enhancedglance.launcher.GlanceHostRule
import dev.dawnofwar911.enhancedglance.launcher.OrigamiGlanceHost
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import dev.dawnofwar911.enhancedglance.widget.GlanceRenderer
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide

/**
 * Settings › Search (the search button on the home, docs/SETTINGS.md "Search"): every option of
 * every page ([SettingsSearch.OPTIONS]) by its name, the pages above it and keywords. A result
 * shows where the option is ("Cards › Calendar & travel › Leave by") and opens that page with the
 * row highlighted; back returns to the results.
 */
@Composable
internal fun SettingsSearchScreen(onOpen: (route: String, title: String) -> Unit) {
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    // glance-wide v1: while Origami draws the cards, the widget-only options are hidden (no widget
    // placed) or listed under "Enhanced Glance widget" (one placed too), as on Look and units.
    val host by OrigamiGlanceHost.state.collectAsState()
    val tick = LocalResumeTick.current
    val widgets = remember(tick) { AppHealth.widgetCount(context) }
    val mode = GlanceHostRule.widgetOptions(host.hosted, widgets)
    // Developer options' rows are left out while that page is hidden (DeveloperOptions).
    val developer by remember { DeveloperOptions.shown(context) }.collectAsState()
    // Rows hidden on their page because a setting there is off are left out too (DESIGN.md 4.7).
    val prefs = prefsState()
    // Layout › Size and backdrop only while Origami hosts and speaks glance-settings v1.
    val origamiSize = host.hosted && host.hostSettings != null
    val shown = (prefs?.let { searchShown(context, it) } ?: SettingsSearch.Shown()).copy(origamiSize = origamiSize)
    val entries = remember(mode, developer, shown) {
        SettingsSearch.OPTIONS
            .filter { GlanceHostRule.searchable(it.id, mode) && SettingsSearch.searchable(it, developer) && SettingsSearch.applies(it.id, shown) }
            .mapNotNull { option ->
                val title = searchTitleRes(option.id) ?: return@mapNotNull null
                val crumb = breadcrumb(context, option.route).let { b ->
                    if (mode == GlanceHostRule.WidgetOptions.GROUPED && option.id in GlanceHostRule.WIDGET_ONLY_OPTIONS) {
                        b + " \u203A " + context.getString(R.string.glance_host_group_widget)
                    } else {
                        b
                    }
                }
                SettingsSearch.Entry(option, context.getString(title), crumb)
            }
    }
    val results = SettingsSearch.filter(entries, query)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    SettingsPage(label = stringResource(R.string.settings_search)) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it.take(60) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .focusRequester(focus),
            singleLine = true,
            shape = MaterialTheme.shapes.extraLarge,
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            placeholder = { Text(stringResource(R.string.settings_search_hint)) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) {
                        Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.settings_search_clear))
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        )
        if (query.isNotBlank() && results.isEmpty()) {
            PreferenceGroupDescription(stringResource(R.string.settings_search_none))
        }
        if (results.isNotEmpty()) {
            PreferenceGroup(heading = stringResource(R.string.settings_search_results)) {
                results.forEach { entry ->
                    ClickablePreference(label = entry.title, subtitle = entry.breadcrumb) { onOpen(entry.option.route, entry.title) }
                }
            }
        }
        PreferenceGroupDescription(stringResource(R.string.settings_search_note))
    }
}

/** "Cards › Calendar & travel › Leave by": the pages from the category down to [route]. */
private fun breadcrumb(context: android.content.Context, route: String): String =
    SettingsRoutes.pathOf(route).mapNotNull { r -> routeTitleRes(r)?.let { context.getString(it) } }.joinToString(" › ")

/** Each page's title, as its header shows it (tested: every page has one). */
internal fun routeTitleRes(route: String): Int? = when (route) {
    SettingsRoutes.SEARCH -> R.string.settings_search
    SettingsRoutes.CARDS -> R.string.settings_cards
    SettingsRoutes.CALENDAR -> R.string.settings_group_calendar_travel
    SettingsRoutes.LEAVE_BY -> R.string.settings_leave_by
    SettingsRoutes.COMMUTE -> R.string.smartspace_commute
    SettingsRoutes.COUNTDOWNS -> R.string.smartspace_countdowns
    SettingsRoutes.TRAVEL -> R.string.smartspace_travel
    SettingsRoutes.TASKS -> R.string.smartspace_tasks
    SettingsRoutes.WEATHER -> R.string.settings_group_weather
    SettingsRoutes.WARNINGS -> R.string.smartspace_weather_warnings
    SettingsRoutes.UV -> R.string.smartspace_uv
    SettingsRoutes.POLLEN -> R.string.smartspace_pollen
    SettingsRoutes.TIMERS -> R.string.settings_group_timers
    SettingsRoutes.GOOGLE_HOME_TIMERS -> R.string.smartspace_google_home_timers
    SettingsRoutes.NEXT_ALARM -> R.string.smartspace_next_alarm
    SettingsRoutes.SPORT -> R.string.settings_group_sport
    SettingsRoutes.F1 -> R.string.settings_f1
    SettingsRoutes.F1_SESSIONS -> R.string.f1_sessions_heading
    SettingsRoutes.F1_LIVE -> R.string.f1_live_card
    SettingsRoutes.F1_ALERTS -> R.string.f1_alerts_heading
    SettingsRoutes.FOOTBALL -> R.string.settings_football
    SettingsRoutes.FOOTBALL_ADD -> R.string.glance_football_add_heading
    SettingsRoutes.NOW_PLAYING -> R.string.smartspace_now_playing
    SettingsRoutes.ENERGY -> R.string.smartspace_octopus
    SettingsRoutes.ENERGY_PRICES -> R.string.settings_energy_prices
    SettingsRoutes.DEVICES -> R.string.settings_group_phone
    SettingsRoutes.EARBUDS -> R.string.smartspace_headphone_battery
    SettingsRoutes.LAYOUT -> R.string.settings_layout
    SettingsRoutes.DATE_TIME -> R.string.settings_date_time
    SettingsRoutes.APPEARANCE -> R.string.settings_appearance
    SettingsRoutes.UNITS -> R.string.units_title
    SettingsRoutes.CONNECTIONS -> R.string.settings_connections
    SettingsRoutes.HOME_ASSISTANT -> R.string.glance_ha_heading
    SettingsRoutes.GOOGLE_HOME -> R.string.settings_connections_google_home
    SettingsRoutes.ENERGY_ACCOUNT -> R.string.settings_connections_octopus
    SettingsRoutes.API -> R.string.settings_cards_api
    SettingsRoutes.API_TRUSTED -> R.string.glance_api_trusted_screen
    SettingsRoutes.LAUNCHER -> R.string.settings_launcher
    SettingsRoutes.ABOUT -> R.string.settings_about
    SettingsRoutes.UPDATES -> R.string.update_heading
    SettingsRoutes.DEVELOPER -> R.string.developer_options
    SettingsRoutes.BACKUP -> R.string.backup_title
    else -> null
}

/**
 * Each option's name in search: the name of its row on the page (so the result can highlight
 * it), or of the page itself for an option that is a page's main switch (tested: every option has one).
 */
internal fun searchTitleRes(id: String): Int? = when (id) {
    "preview" -> R.string.smartspace_preview_cards
    "app_cards" -> R.string.smartspace_app_cards
    "calendar_events" -> R.string.smartspace_calendar_events
    "birthdays" -> R.string.smartspace_birthdays
    "countdowns" -> R.string.smartspace_countdowns
    "travel" -> R.string.smartspace_travel
    "tasks" -> R.string.smartspace_tasks
    "language" -> R.string.language_title
    "tasks_apps" -> R.string.tasks_group_apps
    "tasks_overdue" -> R.string.tasks_overdue_switch
    "travel_home_country" -> R.string.travel_home_country
    "travel_home_zone" -> R.string.travel_home_zone
    "travel_detect" -> R.string.travel_detect
    "travel_show_time" -> R.string.travel_show_time
    "travel_show_rate" -> R.string.travel_show_rate
    "travel_show_weather" -> R.string.travel_show_weather
    "countdown_list" -> R.string.countdown_list_heading
    "countdown_add" -> R.string.countdown_add
    "countdown_lead" -> R.string.countdown_lead
    "leave_by" -> R.string.settings_leave_by
    "leave_by_buffer" -> R.string.glance_leave_by_buffer
    "commute" -> R.string.smartspace_commute
    "commute_address" -> R.string.commute_address
    "commute_days" -> R.string.commute_days
    "commute_arrive" -> R.string.commute_arrive
    "flights" -> R.string.smartspace_flights
    "wallet_passes" -> R.string.smartspace_wallet_passes
    "parcels" -> R.string.smartspace_parcels
    "weather" -> R.string.smartspace_weather
    "rain" -> R.string.smartspace_rain
    "warnings" -> R.string.smartspace_weather_warnings
    "warnings_source" -> R.string.warnings_source
    "warnings_region" -> R.string.metoffice_region
    "warnings_country" -> R.string.warnings_country
    "warnings_area" -> R.string.warnings_area
    "uv" -> R.string.smartspace_uv
    "uv_threshold" -> R.string.settings_uv_threshold
    "pollen" -> R.string.smartspace_pollen
    "pollen_level" -> R.string.settings_pollen_level
    "golden_hour" -> R.string.smartspace_golden_hour
    "background_location" -> R.string.settings_permission_background_title
    "phone_timers" -> R.string.smartspace_phone_timers
    "google_home_timers" -> R.string.smartspace_google_home_timers
    "google_home_account" -> R.string.settings_connections_google_home
    "timers_nearby" -> R.string.settings_nearby_devices
    "next_alarm" -> R.string.smartspace_next_alarm
    "alarm_app" -> R.string.glance_alarm_app
    "f1" -> R.string.smartspace_f1
    "f1_preview" -> R.string.f1_preview
    "f1_drivers" -> R.string.f1_follow_drivers
    "f1_teams" -> R.string.f1_follow_teams
    "f1_sessions" -> R.string.f1_sessions_heading
    "f1_countdown" -> R.string.f1_countdown
    "f1_live_card" -> R.string.f1_live_card
    "f1_live_fields" -> R.string.f1_live_fields
    "f1_results" -> R.string.f1_results
    "f1_tap" -> R.string.f1_tap_heading
    "f1_alerts" -> R.string.f1_alerts_heading
    "f1_notifications" -> R.string.f1_permission_notifications
    "f1_exact_alarm" -> R.string.f1_permission_exact_alarm
    "football" -> R.string.smartspace_football
    "football_teams" -> R.string.settings_group_your_teams
    "football_add" -> R.string.glance_football_add_heading
    "now_playing" -> R.string.smartspace_now_playing
    "house_include" -> R.string.glance_house_include
    "house_cast" -> R.string.glance_house_source_cast
    "house_ha" -> R.string.glance_house_source_ha
    "house_nearby" -> R.string.settings_nearby_devices
    "house_ignore" -> R.string.glance_house_ignore
    "house_idle" -> R.string.glance_house_idle
    "energy" -> R.string.smartspace_octopus
    "energy_supplier" -> R.string.energy_supplier
    "energy_tariff" -> R.string.energy_tariff
    "energy_account_link" -> R.string.settings_energy_account
    "energy_postcode" -> R.string.energy_postcode
    "energy_carbon" -> R.string.energy_carbon
    "energy_window" -> R.string.energy_window
    "energy_cheap" -> R.string.energy_cheap_threshold
    "energy_peak" -> R.string.energy_peak_threshold
    "energy_usage" -> R.string.energy_usage
    "battery_status" -> R.string.smartspace_battery_status
    "headphone_battery" -> R.string.smartspace_headphone_battery
    "device_watch" -> R.string.device_battery_watches
    "device_low_nudge" -> R.string.device_battery_low_nudge
    "device_low_level" -> R.string.device_battery_low_level
    "torch" -> R.string.smartspace_torch
    "size_backdrop" -> R.string.glance_settings_size_backdrop
    "colours" -> R.string.settings_colours
    "widget_height" -> R.string.settings_widget_height
    "bold_plate" -> R.string.glance_bold_plate
    "plate_opacity" -> R.string.settings_plate_opacity
    "text_colour" -> R.string.settings_text_colour
    "paging" -> R.string.settings_paging
    "rotate" -> R.string.settings_rotate
    "rotate_interval" -> R.string.settings_rotate_interval
    "wide_layout" -> R.string.settings_wide_layout
    "wide_tiles" -> R.string.settings_wide_tiles_show
    "wide_pinned" -> R.string.settings_wide_pinned
    "wide_plate" -> R.string.settings_wide_plate
    "show_date" -> R.string.smartspace_date
    "calendar_system" -> R.string.smartspace_calendar
    "show_time" -> R.string.smartspace_time
    "time_format" -> R.string.smartspace_time_format
    "units_temperature" -> R.string.units_temperature
    "units_distance" -> R.string.units_distance
    "ha_url" -> R.string.glance_ha_url
    "ha_token" -> R.string.glance_ha_token
    "ha_status" -> R.string.glance_ha_status
    "ha_forget" -> R.string.glance_ha_forget
    "google_home_sign_in" -> R.string.google_home_sign_in
    "energy_api_key" -> R.string.energy_api_key
    "energy_account_number" -> R.string.energy_account
    "energy_forget" -> R.string.energy_forget
    "api_main" -> R.string.settings_api_switch
    "api_guide" -> R.string.glance_api_guide
    "api_allow" -> R.string.glance_api_allow
    "api_key" -> R.string.glance_api_key
    "api_new_key" -> R.string.glance_api_new_key
    "api_trusted" -> R.string.glance_api_trusted_screen
    "api_copy_ha" -> R.string.glance_api_copy_ha
    "api_copy_tasker" -> R.string.glance_api_copy_tasker
    "api_test" -> R.string.glance_api_test
    "api_clear" -> R.string.glance_api_clear
    "launcher_smartspacer" -> R.string.launcher_heading
    "version" -> R.string.settings_about_version
    "source" -> R.string.settings_about_source
    "update_channel" -> R.string.update_source
    "update_check" -> R.string.update_check
    "whats_new" -> R.string.whats_new_row
    "latest_release" -> R.string.update_latest_release
    "whats_new_after_update" -> R.string.whats_new_switch
    "update_auto" -> R.string.update_auto
    "backup" -> R.string.backup_title
    "backup_export" -> R.string.backup_export
    "backup_include_secrets" -> R.string.backup_include_secrets
    "backup_import" -> R.string.backup_import
    "run_setup" -> R.string.setup_run_again
    "debug_report" -> R.string.debug_report_share
    "motion_log" -> R.string.settings_motion_log
    "f1_replay" -> R.string.settings_f1_replay
    "developer_options" -> R.string.settings_developer_show
    else -> null
}

/** The stored settings that decide which dependent rows are on their pages ([SettingsSearch.applies]). */
private fun searchShown(context: Context, prefs: Preferences) = SettingsSearch.Shown(
    houseInclude = prefs[GlancePrefs.houseNowPlaying],
    showDate = prefs[GlancePrefs.showDate],
    warningSource = prefs[GlancePrefs.weatherWarningSource],
    hasSupplier = EnergySuppliers.resolve(context, prefs[GlancePrefs.energySupplier]) != null,
    lowBatteryNudge = prefs[GlancePrefs.deviceBatteryLowNudge],
    boldPlate = prefs[GlancePrefs.boldPlate],
    stack = prefs[GlancePrefs.widgetPaging] == GlanceRenderer.PAGING_STACK,
    autoRotate = prefs[GlancePrefs.autoRotate],
    wideTiles = GlanceWide.layoutOf(prefs[GlancePrefs.wideLayout]) != GlanceWide.LAYOUT_CARD,
    widePinned = prefs[GlancePrefs.wideTiles] == GlanceWide.TILES_PINNED,
)
