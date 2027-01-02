/*
 * Copyright (c) 2024, Lawnchair
 * Copyright (c) 2026 dawnofwar911 (Origami / Enhanced Glance changes)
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

import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.PushPin
import dev.dawnofwar911.enhancedglance.smartspace.provider.SmartspaceProvider
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide
import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.BatteryFull
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Brightness4
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Commute
import androidx.compose.material.icons.rounded.CropSquare
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeveloperMode
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.FormatColorText
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Height
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LocalFlorist
import androidx.compose.material.icons.rounded.LocalShipping
import androidx.compose.material.icons.rounded.Luggage
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NoAccounts
import androidx.compose.material.icons.rounded.Opacity
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SettingsBackupRestore
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.SpeakerGroup
import androidx.compose.material.icons.rounded.SportsMotorsports
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Umbrella
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.Preferences
import dev.dawnofwar911.enhancedglance.debug.GlanceDebugReport
import dev.dawnofwar911.enhancedglance.launcher.GlanceSmartspacer
import dev.dawnofwar911.enhancedglance.launcher.GlanceHostRule
import dev.dawnofwar911.enhancedglance.launcher.GlanceSettingsRules
import dev.dawnofwar911.enhancedglance.launcher.OrigamiGlanceHost
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceCast
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceFootballTeams
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceHomeAssistant
import dev.dawnofwar911.enhancedglance.smartspace.glance.NowPlayingIgnore
import dev.dawnofwar911.enhancedglance.smartspace.glance.TvMedia
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlancePreview
import dev.dawnofwar911.enhancedglance.smartspace.glance.HomeAssistantCredentials
import dev.dawnofwar911.enhancedglance.smartspace.glance.PermissionRequestActivity
import dev.dawnofwar911.enhancedglance.smartspace.glance.googlehome.GoogleHomeCredentials
import dev.dawnofwar911.enhancedglance.smartspace.glance.googlehome.GoogleHomeSignInActivity
import dev.dawnofwar911.enhancedglance.smartspace.glance.googlehome.GoogleHomeTimers
import dev.dawnofwar911.enhancedglance.smartspace.provider.GoogleHomeTimerProvider
import dev.dawnofwar911.enhancedglance.smartspace.provider.NextAlarmProvider
import dev.dawnofwar911.enhancedglance.smartspace.provider.NowPlayingProvider
import dev.dawnofwar911.enhancedglance.smartspace.provider.OnboardingProvider
import dev.dawnofwar911.enhancedglance.smartspace.provider.SmartspaceDataSource
import dev.dawnofwar911.enhancedglance.update.UpdateVersion
import dev.dawnofwar911.enhancedglance.widget.GlanceRenderer
import dev.dawnofwar911.enhancedglance.widget.GlanceWidgetProvider
import kotlinx.coroutines.launch

/*
 * The settings pages under the home (docs/SETTINGS.md, "Structure"): the Cards hub and its
 * category and card pages, Layout (and Date & time), Look and units, Connections (and an account each),
 * Launcher mode, About & troubleshooting (and Developer options). Formula 1, Football, Energy,
 * the commute and the weather extras have their own files. Keys, ranges and wording are Origami's
 * (SmartspacePreferences and the Glance*Preferences screens) where it has the setting.
 *
 * Every page that is one card has Origami's main switch at the top; a card with options shows on
 * its category page as a two-target row (the name opens the card's page, the switch toggles it).
 */

/** The sources counted on the home ("n of m on"): every available one but the onboarding card. */
internal fun cardSources(sources: List<SmartspaceDataSource>) = sources.filter { it.isAvailable && it !is OnboardingProvider }

internal fun openUrl(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

internal const val SOURCE_URL = "https://github.com/dawnofwar911/enhanced-glance"

/** A switch row bound to a boolean setting; with [onClick] it is two targets (opens a page, switch toggles). */
@Composable
internal fun PrefSwitch(
    pref: GlancePrefs.Pref<Boolean>,
    prefs: Preferences,
    label: String,
    icon: ImageVector,
    description: String? = null,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    SwitchPreference(
        label = label,
        checked = prefs[pref],
        onCheckedChange = { setPref(context, pref, it) },
        icon = icon,
        description = description,
        enabled = enabled,
        onClick = onClick,
    )
}

/** A card page's main switch, bound to the card's setting; the page's options go in [content]. */
@Composable
internal fun PrefMainSwitch(
    pref: GlancePrefs.Pref<Boolean>,
    prefs: Preferences,
    label: String,
    description: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val context = LocalContext.current
    MainSwitchPreference(
        label = label,
        checked = prefs[pref],
        onCheckedChange = { setPref(context, pref, it) },
        description = description,
        content = content,
    )
}

/** A card on a category page: its setting and name, for the category's "n of m on" summary. */
private class CardRef(val pref: GlancePrefs.Pref<Boolean>, val label: Int)

private val CALENDAR_CARDS = listOf(
    CardRef(GlancePrefs.calendarEvents, R.string.smartspace_calendar_events),
    CardRef(GlancePrefs.birthdays, R.string.smartspace_birthdays),
    CardRef(GlancePrefs.countdowns, R.string.smartspace_countdowns),
    CardRef(GlancePrefs.leaveBy, R.string.settings_leave_by),
    CardRef(GlancePrefs.commute, R.string.smartspace_commute),
    CardRef(GlancePrefs.flights, R.string.smartspace_flights),
    CardRef(GlancePrefs.walletPasses, R.string.smartspace_wallet_passes),
    CardRef(GlancePrefs.parcels, R.string.smartspace_parcels),
    CardRef(GlancePrefs.travel, R.string.smartspace_travel),
    CardRef(GlancePrefs.tasks, R.string.smartspace_tasks),
)
private val WEATHER_CARDS = listOf(
    CardRef(GlancePrefs.weather, R.string.smartspace_weather),
    CardRef(GlancePrefs.rain, R.string.smartspace_rain),
    CardRef(GlancePrefs.weatherWarnings, R.string.smartspace_weather_warnings),
    CardRef(GlancePrefs.uvIndex, R.string.smartspace_uv),
    CardRef(GlancePrefs.pollen, R.string.smartspace_pollen),
    CardRef(GlancePrefs.goldenHour, R.string.smartspace_golden_hour),
)
private val TIMER_CARDS = listOf(
    CardRef(GlancePrefs.phoneTimers, R.string.smartspace_phone_timers),
    CardRef(GlancePrefs.googleHomeTimers, R.string.smartspace_google_home_timers),
    CardRef(GlancePrefs.nextAlarm, R.string.smartspace_next_alarm),
)
private val SPORT_CARDS = listOf(
    CardRef(GlancePrefs.f1, R.string.smartspace_f1),
    CardRef(GlancePrefs.football, R.string.smartspace_football),
)
private val DEVICE_CARDS = listOf(
    CardRef(GlancePrefs.batteryStatus, R.string.smartspace_battery_status),
    CardRef(GlancePrefs.headphoneBattery, R.string.smartspace_headphone_battery),
    CardRef(GlancePrefs.torch, R.string.smartspace_torch),
)

/** "6 of 7 on · Calendar events, Leave by, Flights" (the first three that are on). */
@Composable
private fun categorySummary(prefs: Preferences, cards: List<CardRef>): String {
    val on = cards.filter { prefs[it.pref] }
    val count = stringResource(R.string.settings_cards_summary, on.size, cards.size)
    if (on.isEmpty()) return count
    return count + " · " + on.take(3).map { stringResource(it.label) }.joinToString(", ")
}

// ---------------------------------------------------------------------------------------------
// Cards

/** Cards: Preview, the categories (each its own page) and cards from other apps. */
@Composable
internal fun CardsPage(onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val prefs = prefsState() ?: return
    val scope = rememberCoroutineScope()
    SettingsPage(label = stringResource(R.string.settings_cards)) {
        PreferenceGroup(heading = stringResource(R.string.settings_group_preview)) {
            val active = prefs[GlancePrefs.previewUntil] > System.currentTimeMillis()
            SwitchPreference(
                label = stringResource(R.string.smartspace_preview_cards),
                checked = active,
                onCheckedChange = { on ->
                    scope.launch {
                        if (on) GlancePreview.start(context) else GlancePreview.stop(context)
                        GlanceWidgetProvider.requestUpdate(context)
                    }
                },
                icon = Icons.Rounded.Visibility,
                description = stringResource(R.string.smartspace_preview_cards_description),
            )
        }

        PreferenceGroup(heading = stringResource(R.string.settings_group_categories)) {
            ClickablePreference(
                label = stringResource(R.string.settings_group_calendar_travel),
                icon = Icons.Rounded.Event,
                subtitle = categorySummary(prefs, CALENDAR_CARDS),
            ) { onOpen(SettingsRoutes.CALENDAR) }
            ClickablePreference(
                label = stringResource(R.string.settings_group_weather),
                icon = Icons.Rounded.WbSunny,
                subtitle = categorySummary(prefs, WEATHER_CARDS),
            ) { onOpen(SettingsRoutes.WEATHER) }
            ClickablePreference(
                label = stringResource(R.string.settings_group_timers),
                icon = Icons.Rounded.Timer,
                subtitle = categorySummary(prefs, TIMER_CARDS),
            ) { onOpen(SettingsRoutes.TIMERS) }
            ClickablePreference(
                label = stringResource(R.string.settings_group_sport),
                icon = Icons.Rounded.EmojiEvents,
                subtitle = SPORT_CARDS.filter { prefs[it.pref] }.map { stringResource(it.label) }.joinToString(", ")
                    .ifEmpty { stringResource(R.string.settings_off) },
            ) { onOpen(SettingsRoutes.SPORT) }
            ClickablePreference(
                label = stringResource(R.string.settings_group_media),
                icon = Icons.Rounded.MusicNote,
                subtitle = when {
                    !prefs[GlancePrefs.nowPlaying] -> stringResource(R.string.settings_off)
                    prefs[GlancePrefs.houseNowPlaying] -> stringResource(R.string.settings_media_summary_house)
                    else -> stringResource(R.string.settings_media_summary)
                },
            ) { onOpen(SettingsRoutes.NOW_PLAYING) }
            ClickablePreference(
                label = stringResource(R.string.settings_group_energy),
                icon = Icons.Rounded.Bolt,
                subtitle = energySummary(prefs),
            ) { onOpen(SettingsRoutes.ENERGY) }
            ClickablePreference(
                label = stringResource(R.string.settings_group_phone),
                icon = Icons.Rounded.Smartphone,
                subtitle = categorySummary(prefs, DEVICE_CARDS),
            ) { onOpen(SettingsRoutes.DEVICES) }
        }

        PreferenceGroup(heading = stringResource(R.string.settings_group_from_other_apps)) {
            PrefSwitch(
                GlancePrefs.appCards,
                prefs,
                stringResource(R.string.smartspace_app_cards),
                Icons.Rounded.Widgets,
                description = stringResource(R.string.settings_app_cards_summary),
                onClick = { onOpen(SettingsRoutes.API) },
            )
        }
    }
}

/** Cards › Calendar & travel. */
@Composable
internal fun CalendarPage(onOpen: (String) -> Unit) {
    val prefs = prefsState() ?: return
    SettingsPage(label = stringResource(R.string.settings_group_calendar_travel)) {
        PreferenceGroup(heading = stringResource(R.string.settings_group_calendar)) {
            PrefSwitch(GlancePrefs.calendarEvents, prefs, stringResource(R.string.smartspace_calendar_events), Icons.Rounded.Event)
            PrefSwitch(GlancePrefs.birthdays, prefs, stringResource(R.string.smartspace_birthdays), Icons.Rounded.Cake)
            PrefSwitch(
                GlancePrefs.countdowns,
                prefs,
                stringResource(R.string.smartspace_countdowns),
                Icons.Rounded.HourglassTop,
                description = countdownsSummary(prefs),
                onClick = { onOpen(SettingsRoutes.COUNTDOWNS) },
            )
            PrefSwitch(
                GlancePrefs.tasks,
                prefs,
                stringResource(R.string.smartspace_tasks),
                Icons.Rounded.TaskAlt,
                description = tasksSummary(prefs),
                onClick = { onOpen(SettingsRoutes.TASKS) },
            )
        }
        PreferenceGroup(heading = stringResource(R.string.settings_group_getting_there)) {
            PrefSwitch(
                GlancePrefs.leaveBy,
                prefs,
                stringResource(R.string.settings_leave_by),
                Icons.Rounded.DirectionsCar,
                description = leaveBySummary(prefs),
                onClick = { onOpen(SettingsRoutes.LEAVE_BY) },
            )
            PrefSwitch(
                GlancePrefs.commute,
                prefs,
                stringResource(R.string.smartspace_commute),
                Icons.Rounded.Commute,
                description = commuteSummary(prefs),
                onClick = { onOpen(SettingsRoutes.COMMUTE) },
            )
        }
        PreferenceGroup(heading = stringResource(R.string.settings_group_trips)) {
            PrefSwitch(GlancePrefs.flights, prefs, stringResource(R.string.smartspace_flights), Icons.Rounded.Flight)
            PrefSwitch(GlancePrefs.walletPasses, prefs, stringResource(R.string.smartspace_wallet_passes), Icons.Rounded.AccountBalanceWallet)
            PrefSwitch(GlancePrefs.parcels, prefs, stringResource(R.string.smartspace_parcels), Icons.Rounded.LocalShipping)
            PrefSwitch(
                GlancePrefs.travel,
                prefs,
                stringResource(R.string.smartspace_travel),
                Icons.Rounded.Luggage,
                description = travelSummary(prefs),
                onClick = { onOpen(SettingsRoutes.TRAVEL) },
            )
        }
    }
}

/** Cards › Weather & sky. */
@Composable
internal fun WeatherPage(onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val prefs = prefsState() ?: return
    val tick = LocalResumeTick.current
    SettingsPage(label = stringResource(R.string.settings_group_weather)) {
        PreferenceGroup(heading = stringResource(R.string.settings_group_forecast)) {
            PrefSwitch(GlancePrefs.weather, prefs, stringResource(R.string.smartspace_weather), Icons.Rounded.WbSunny)
            PrefSwitch(GlancePrefs.rain, prefs, stringResource(R.string.smartspace_rain), Icons.Rounded.Umbrella)
        }
        PreferenceGroup(heading = stringResource(R.string.settings_group_warnings)) {
            PrefSwitch(
                GlancePrefs.weatherWarnings,
                prefs,
                stringResource(R.string.smartspace_weather_warnings),
                Icons.Rounded.Warning,
                description = warningsSummary(prefs),
                onClick = { onOpen(SettingsRoutes.WARNINGS) },
            )
        }
        PreferenceGroup(heading = stringResource(R.string.settings_group_sky)) {
            PrefSwitch(
                GlancePrefs.uvIndex,
                prefs,
                stringResource(R.string.smartspace_uv),
                Icons.Rounded.WbSunny,
                description = uvSummary(prefs),
                onClick = { onOpen(SettingsRoutes.UV) },
            )
            PrefSwitch(
                GlancePrefs.pollen,
                prefs,
                stringResource(R.string.smartspace_pollen),
                Icons.Rounded.LocalFlorist,
                description = pollenSummary(prefs),
                onClick = { onOpen(SettingsRoutes.POLLEN) },
            )
            PrefSwitch(
                GlancePrefs.goldenHour,
                prefs,
                stringResource(R.string.smartspace_golden_hour),
                Icons.Rounded.Brightness4,
                description = stringResource(R.string.settings_golden_hour_description),
            )
        }
        // Optional: rain and weather follow you while the app is closed. Offered while missing.
        val location = remember(tick) { granted(context, Manifest.permission.ACCESS_COARSE_LOCATION) }
        val background = remember(tick) { granted(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION) }
        if (location && !background && WEATHER_CARDS.any { it.pref != GlancePrefs.weatherWarnings && prefs[it.pref] }) {
            PreferenceGroup(
                heading = stringResource(R.string.settings_group_location),
                description = stringResource(R.string.settings_location_note),
            ) {
                ClickablePreference(
                    label = stringResource(R.string.settings_permission_background_title),
                    icon = Icons.Rounded.LocationOn,
                    subtitle = stringResource(R.string.settings_permission_background),
                ) {
                    runCatching {
                        context.startActivity(PermissionRequestActivity.intent(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION))
                    }
                }
            }
        }
    }
}

/** Cards › Timers & alarms. */
@Composable
internal fun TimersPage(onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val prefs = prefsState() ?: return
    val googleSignedIn by remember { GoogleHomeCredentials.get(context) }.signedIn.collectAsState()
    SettingsPage(label = stringResource(R.string.settings_group_timers)) {
        PreferenceGroup {
            PrefSwitch(GlancePrefs.phoneTimers, prefs, stringResource(R.string.smartspace_phone_timers), Icons.Rounded.Timer)
            PrefSwitch(
                GlancePrefs.googleHomeTimers,
                prefs,
                stringResource(R.string.smartspace_google_home_timers),
                Icons.Rounded.Speaker,
                description = stringResource(if (googleSignedIn) R.string.settings_google_home_timers_summary else R.string.settings_google_home_needs_sign_in),
                onClick = { onOpen(SettingsRoutes.GOOGLE_HOME_TIMERS) },
            )
            PrefSwitch(
                GlancePrefs.nextAlarm,
                prefs,
                stringResource(R.string.smartspace_next_alarm),
                Icons.Rounded.Alarm,
                description = alarmAppLabel(prefs[GlancePrefs.alarmApp]),
                onClick = { onOpen(SettingsRoutes.NEXT_ALARM) },
            )
        }
    }
}

@Composable
private fun alarmAppLabel(app: String): String =
    stringResource(NextAlarmProvider.APPS.firstOrNull { it.first == app }?.second ?: R.string.glance_alarm_app_any)

/**
 * Android 17 asks for "Nearby devices" before an app can reach the Wi-Fi's devices (Google Home
 * timers, Cast). A row with its state, Allow while missing; nothing before Android 17.
 */
@Composable
private fun NearbyDevicesRow(tick: Int) {
    if (!GoogleHomeTimerProvider.needsLocalNetworkPermission()) return
    val context = LocalContext.current
    val ok = remember(tick) { GoogleHomeTimerProvider.hasLocalNetworkPermission(context) }
    ClickablePreference(
        label = stringResource(R.string.settings_nearby_devices),
        icon = Icons.Rounded.Wifi,
        subtitle = if (ok) stringResource(R.string.settings_permission_allowed) else stringResource(R.string.glance_house_permission_description),
        onClick = if (ok) null else ({
            runCatching {
                context.startActivity(
                    PermissionRequestActivity.intent(context, GoogleHomeTimerProvider.PERMISSION_LOCAL_NETWORK).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }),
    )
}

/** Cards › Timers & alarms › Google Home timers: the account (in Connections) and the permission. */
@Composable
internal fun GoogleHomeTimersPage(onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val prefs = prefsState() ?: return
    val tick = LocalResumeTick.current
    val signedIn by remember { GoogleHomeCredentials.get(context) }.signedIn.collectAsState()
    SettingsPage(label = stringResource(R.string.smartspace_google_home_timers)) {
        PrefMainSwitch(GlancePrefs.googleHomeTimers, prefs, stringResource(R.string.settings_google_home_timers_switch)) {
            PreferenceGroup(heading = stringResource(R.string.settings_group_account)) {
                ClickablePreference(
                    label = stringResource(R.string.settings_connections_google_home),
                    icon = Icons.Rounded.Home,
                    subtitle = stringResource(if (signedIn) R.string.settings_google_home_account_in else R.string.settings_google_home_account_out),
                ) { onOpen(SettingsRoutes.GOOGLE_HOME) }
            }
            if (GoogleHomeTimerProvider.needsLocalNetworkPermission()) {
                PreferenceGroup(heading = stringResource(R.string.settings_group_permission)) { NearbyDevicesRow(tick) }
            }
        }
    }
}

/** Cards › Timers & alarms › Next alarm: which app's alarms, as a radio group on the page. */
@Composable
internal fun NextAlarmPage() {
    val context = LocalContext.current
    val prefs = prefsState() ?: return
    val app = prefs[GlancePrefs.alarmApp]
    SettingsPage(label = stringResource(R.string.smartspace_next_alarm)) {
        PrefMainSwitch(GlancePrefs.nextAlarm, prefs, stringResource(R.string.settings_next_alarm_switch)) {
            PreferenceGroup(
                heading = stringResource(R.string.glance_alarm_app),
                description = stringResource(R.string.settings_alarm_app_note),
            ) {
                val known = NextAlarmProvider.APPS.any { it.first == app }
                NextAlarmProvider.APPS.forEach { (pkg, label) ->
                    RadioPreference(
                        label = stringResource(label),
                        selected = pkg == app || (!known && pkg.isEmpty()),
                    ) { setPref(context, GlancePrefs.alarmApp, pkg) }
                }
            }
        }
    }
}

/** Cards › Sport: Formula 1 and Football, each a switch and a page. */
@Composable
internal fun SportPage(onOpen: (String) -> Unit) {
    val prefs = prefsState() ?: return
    val teams = GlanceFootballTeams.decode(prefs[GlancePrefs.footballTeams], prefs[GlancePrefs.footballTeamId], prefs[GlancePrefs.footballLeague])
    SettingsPage(label = stringResource(R.string.settings_group_sport)) {
        PreferenceGroup(description = stringResource(R.string.settings_sport_note)) {
            PrefSwitch(
                GlancePrefs.f1,
                prefs,
                stringResource(R.string.smartspace_f1),
                Icons.Rounded.SportsMotorsports,
                description = f1Summary(prefs),
                onClick = { onOpen(SettingsRoutes.F1) },
            )
            PrefSwitch(
                GlancePrefs.football,
                prefs,
                stringResource(R.string.smartspace_football),
                Icons.Rounded.SportsSoccer,
                description = if (teams.isEmpty()) stringResource(R.string.settings_football_summary_none) else teams.joinToString(", ") { it.label },
                onClick = { onOpen(SettingsRoutes.FOOTBALL) },
            )
        }
    }
}

/** Cards › Now playing (Origami's HouseNowPlayingPreferences under the Now playing switch). */
@Composable
internal fun NowPlayingPage(onOpen: (String) -> Unit) {
    val prefs = prefsState() ?: return
    val tick = LocalResumeTick.current
    val context = LocalContext.current
    val config by remember { HomeAssistantCredentials.get(context) }.config.collectAsState()
    val haConfigured = config?.complete == true
    val include = prefs[GlancePrefs.houseNowPlaying]
    val cast = prefs[GlancePrefs.houseCast]
    SettingsPage(label = stringResource(R.string.smartspace_now_playing)) {
        PrefMainSwitch(GlancePrefs.nowPlaying, prefs, stringResource(R.string.settings_now_playing_switch)) {
            PreferenceGroup(heading = stringResource(R.string.settings_group_speakers)) {
                PrefSwitch(
                    GlancePrefs.houseNowPlaying,
                    prefs,
                    stringResource(R.string.glance_house_include),
                    Icons.Rounded.SpeakerGroup,
                    description = stringResource(R.string.glance_house_include_description),
                )
            }
            // Only while Include is on: hidden (values kept) when it's off, DESIGN.md 4.7.
            ShownWhen(include) {
                PreferenceGroup(heading = stringResource(R.string.settings_group_find_with)) {
                    PrefSwitch(
                        GlancePrefs.houseCast,
                        prefs,
                        stringResource(R.string.glance_house_source_cast),
                        Icons.Rounded.Cast,
                        description = stringResource(R.string.glance_house_source_cast_description),
                    )
                    // Home Assistant not set up: the row says so and a tap opens its connection.
                    PrefSwitch(
                        GlancePrefs.houseHomeAssistant,
                        prefs,
                        stringResource(R.string.glance_house_source_ha),
                        Icons.Rounded.Home,
                        description = stringResource(if (haConfigured) R.string.glance_house_source_ha_description else R.string.settings_house_needs_ha),
                        onClick = if (haConfigured) null else ({ onOpen(SettingsRoutes.HOME_ASSISTANT) }),
                    )
                    ShownWhen(cast && GoogleHomeTimerProvider.needsLocalNetworkPermission()) { NearbyDevicesRow(tick) }
                }
            }
            PreferenceGroup(heading = stringResource(R.string.settings_group_leave_out)) {
                ShownWhen(include) { HouseIgnoreRow(prefs, scanCast = include && cast) }
                // Enhanced Glance: paused TVs and speakers (and a TV's posted report) clear after this.
                IntSliderPreference(
                    label = stringResource(R.string.glance_house_idle),
                    value = prefs[GlancePrefs.houseIdleMinutes].coerceIn(TvMedia.MIN_IDLE_MINUTES, TvMedia.MAX_IDLE_MINUTES),
                    range = TvMedia.MIN_IDLE_MINUTES..TvMedia.MAX_IDLE_MINUTES,
                    valueText = { context.getString(R.string.glance_house_idle_minutes, it) },
                    icon = Icons.Rounded.Timer,
                ) { setPref(context, GlancePrefs.houseIdleMinutes, it) }
            }
        }
    }
}

/**
 * Which devices at home to leave out (any Yoto is left out unless ticked off). Hidden from every
 * source (NowPlayingIgnore): Cast, Home Assistant and the phone's shared controls, by id and by
 * name; speakers only seen through shared controls are listed too.
 */
@Composable
private fun HouseIgnoreRow(prefs: Preferences, scanCast: Boolean) {
    val context = LocalContext.current
    val ignored = prefs[GlancePrefs.houseIgnored]
    val allowed = prefs[GlancePrefs.houseAllowed]
    val ignoredNames = prefs[GlancePrefs.houseIgnoredNames]
    val haDiscovered by GlanceHomeAssistant.discovered.collectAsState()
    val castDiscovered by GlanceCast.discovered.collectAsState()
    val sharedSeen by NowPlayingProvider.sharedDevices.collectAsState()
    val castLabel = stringResource(R.string.glance_house_source_label_cast)
    val sharedLabel = stringResource(R.string.glance_house_source_label_shared)
    val discovered = remember(haDiscovered, castDiscovered, sharedSeen, ignored, castLabel, sharedLabel) {
        val house = castDiscovered.map { (id, name) -> Triple(id, name, castLabel) } +
            haDiscovered.map { (id, name) -> Triple(id, name, id) }
        // Speakers seen through shared controls, and ones ignored by name, that no entry above lists.
        val byName = sharedSeen + ignored.filter { it.startsWith(NowPlayingIgnore.NAME_PREFIX) }.map { it.removePrefix(NowPlayingIgnore.NAME_PREFIX) }
        house + NowPlayingIgnore.sharedOnly(byName, house.map { it.second }).map { (id, name) -> Triple(id, name, sharedLabel) }
    }
    LaunchedEffect(scanCast) {
        if (scanCast) runCatching { GlanceCast.scan(context) }
    }
    fun isIgnored(id: String, name: String) = id in ignored || (GlanceHomeAssistant.isYoto(id, name) && id !in allowed)
    val shownNames = discovered.filter { (id, name) -> isIgnored(id, name) }.map { it.second }.distinct()
    var open by remember { mutableStateOf(false) }
    val summary = shownNames.joinToString().ifEmpty { stringResource(R.string.glance_house_ignore_none) }
    ClickablePreference(
        label = stringResource(R.string.glance_house_ignore),
        icon = Icons.Rounded.VisibilityOff,
        subtitle = summary + "\n" + stringResource(R.string.glance_house_ignore_description),
    ) { open = true }
    if (open) {
        var selected by remember { mutableStateOf(discovered.filter { (id, name) -> isIgnored(id, name) }.map { it.first }.toSet()) }
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(stringResource(R.string.glance_house_ignore)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        stringResource(R.string.glance_house_ignore_description),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    if (discovered.isEmpty()) Text(stringResource(R.string.glance_house_ignore_empty))
                    discovered.forEach { (id, name, source) ->
                        val checked = id in selected
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { selected = if (checked) selected - id else selected + id }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = checked, onCheckedChange = null)
                            Column(Modifier.padding(start = 8.dp)) {
                                Text(name)
                                Text(source, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val ids = discovered.map { it.first }.toSet()
                    val yoto = discovered.filter { (id, name) -> GlanceHomeAssistant.isYoto(id, name) }.map { it.first }
                    setPref(context, GlancePrefs.houseIgnored, (ignored - ids) + selected)
                    setPref(context, GlancePrefs.houseAllowed, (allowed - ids) + yoto.filter { it !in selected })
                    // The names too, so a speaker is hidden whichever source reports it.
                    setPref(
                        context,
                        GlancePrefs.houseIgnoredNames,
                        NowPlayingIgnore.namesAfterDialog(
                            ignoredNames,
                            discovered.map { it.second },
                            discovered.filter { it.first in selected }.map { it.second },
                        ),
                    )
                    open = false
                }) { Text(stringResource(R.string.glance_house_done)) }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
}

/** Cards › Phone & devices. */
@Composable
internal fun DevicesPage(onOpen: (String) -> Unit) {
    val prefs = prefsState() ?: return
    SettingsPage(label = stringResource(R.string.settings_group_phone)) {
        PreferenceGroup {
            PrefSwitch(GlancePrefs.batteryStatus, prefs, stringResource(R.string.smartspace_battery_status), Icons.Rounded.BatteryFull)
            PrefSwitch(
                GlancePrefs.headphoneBattery,
                prefs,
                stringResource(R.string.smartspace_headphone_battery),
                Icons.Rounded.Headphones,
                description = earbudsSummary(prefs),
                onClick = { onOpen(SettingsRoutes.EARBUDS) },
            )
            PrefSwitch(GlancePrefs.torch, prefs, stringResource(R.string.smartspace_torch), Icons.Rounded.FlashlightOn)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Layout

/**
 * What the Glance shows and how it's laid out (settings map, 2 Jan 2027): the wide layout, what
 * its tiles show, and the header's date and time. While Origami hosts and speaks glance-settings
 * v1, Origami's part is the one "Size and backdrop" link row at the top ([SizeAndBackdropRow]) and
 * the layouts carry grey fit marks and Make bigger ([HostedWideLayoutRows]); an older Origami gets
 * a link to its settings instead. Not hosted, the widget's own size and plate are on Look and units.
 */
@Composable
internal fun LayoutPage(onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val prefs = prefsState() ?: return
    val tick = LocalResumeTick.current
    val host by OrigamiGlanceHost.state.collectAsState()
    val widgets = remember(tick) { AppHealth.widgetCount(context) }
    val mode = GlanceHostRule.widgetOptions(host.hosted, widgets)
    // glance-settings v1: Origami's size and look, only from an Origami that speaks it, while hosted.
    val hostSettings = host.hostSettings.takeIf { host.hosted }
    val stack = prefs[GlancePrefs.widgetPaging] == GlanceRenderer.PAGING_STACK
    SettingsPage(label = stringResource(R.string.settings_layout)) {
        when {
            hostSettings != null -> PreferenceGroup { SizeAndBackdropRow(stringResource(R.string.glance_settings_set_in_origami), icon = null) }
            host.hosted -> OrigamiSizeLinkGroup()
        }

        WideLayoutGroup(
            prefs,
            followsFront = mode == GlanceHostRule.WidgetOptions.SHOWN && (stack || prefs[GlancePrefs.autoRotate]),
            host = host,
            hostSettings = hostSettings,
        )

        PreferenceGroup(heading = stringResource(R.string.settings_group_header)) {
            ClickablePreference(
                label = stringResource(R.string.settings_date_time),
                icon = Icons.Rounded.Schedule,
                subtitle = dateTimeSummary(prefs),
            ) { onOpen(SettingsRoutes.DATE_TIME) }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Look and units

/**
 * Look and units: the settings' colours, the units and the language, and this app's own widget
 * (height, plate, tile plates, text colour, paging, rotation).
 *
 * While Origami draws the cards (glance-wide v1, [OrigamiGlanceHost]) the widget-only options
 * (Origami's contract, section 3.3) are hidden, or grouped under "Enhanced Glance widget" with a
 * note when a widget is placed too ([GlanceHostRule.widgetOptions]). Stored values never change;
 * only what is shown. Origami's own size and background are its Size and backdrop row (the
 * settings home and Layout), not here.
 */
@Composable
internal fun AppearancePage(onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val prefs = prefsState() ?: return
    val tick = LocalResumeTick.current
    val host by OrigamiGlanceHost.state.collectAsState()
    val widgets = remember(tick) { AppHealth.widgetCount(context) }
    val mode = GlanceHostRule.widgetOptions(host.hosted, widgets)
    val stack = prefs[GlancePrefs.widgetPaging] == GlanceRenderer.PAGING_STACK
    val pagingNote = if (stack) stringResource(R.string.settings_paging_stack_note) else stringResource(R.string.settings_rotate_description)
    SettingsPage(label = stringResource(R.string.settings_appearance)) {
        ColoursGroup(prefs[GlancePrefs.colourSource])

        PreferenceGroup(heading = stringResource(R.string.units_group)) {
            ClickablePreference(
                label = stringResource(R.string.units_title),
                icon = Icons.Rounded.Straighten,
                subtitle = unitsSummary(prefs),
            ) { onOpen(SettingsRoutes.UNITS) }
            val language = remember(tick) { appLanguage(context) }
            ClickablePreference(
                label = stringResource(R.string.language_title),
                icon = Icons.Rounded.Translate,
                subtitle = listOf(language ?: stringResource(R.string.language_system), stringResource(R.string.language_description)).joinToString("\n"),
            ) { openAppLanguageSettings(context) }
        }

        when (mode) {
            GlanceHostRule.WidgetOptions.SHOWN -> {
                PreferenceGroup(heading = stringResource(R.string.settings_group_widget)) {
                    WidgetLookItems(prefs, tick)
                }
                PreferenceGroup(heading = stringResource(R.string.settings_group_paging), description = pagingNote) {
                    PagingItems(prefs, stack)
                }
            }
            GlanceHostRule.WidgetOptions.GROUPED -> PreferenceGroup(
                heading = stringResource(R.string.glance_host_group_widget),
                description = listOf(stringResource(R.string.glance_host_widget_note), pagingNote).joinToString("\n\n"),
            ) {
                WidgetLookItems(prefs, tick)
                PagingItems(prefs, stack)
            }
            GlanceHostRule.WidgetOptions.HIDDEN -> Unit
        }
    }
}

/**
 * Look and units › Widget: the placed widgets' height (Add when none), plate, plate opacity, the
 * wide tiles' plates while the plate is off, and text colour.
 */
@Composable
private fun WidgetLookItems(prefs: Preferences, tick: Int) {
    val context = LocalContext.current
    val heights = remember(tick) { widgetHeights(context) }
    val height = SettingsStatus.height(heights, GlanceRenderer.BOLD_MIN_HEIGHT_DP)
    val now = when (height) {
        SettingsStatus.Height.NONE -> null
        SettingsStatus.Height.TWO_ROW -> stringResource(R.string.settings_status_two_row)
        SettingsStatus.Height.MIXED -> stringResource(R.string.settings_status_mixed)
        SettingsStatus.Height.ONE_ROW -> stringResource(R.string.settings_status_one_row)
    }
    ClickablePreference(
        label = stringResource(R.string.settings_widget_height),
        icon = Icons.Rounded.Height,
        subtitle = listOfNotNull(
            now?.let { pluralStringResource(R.plurals.settings_status_widgets, heights.size, heights.size, it) },
            stringResource(R.string.settings_widget_height_description),
        ).joinToString("\n"),
        onClick = if (height == SettingsStatus.Height.NONE) ({ pinWidget(context) }) else null,
    )
    PrefSwitch(
        GlancePrefs.boldPlate,
        prefs,
        stringResource(R.string.glance_bold_plate),
        Icons.Rounded.CropSquare,
        description = stringResource(R.string.glance_bold_plate_description),
    )
    ShownWhen(prefs[GlancePrefs.boldPlate]) {
        IntSliderPreference(
            label = stringResource(R.string.settings_plate_opacity),
            value = prefs[GlancePrefs.plateOpacity].coerceIn(10, 90),
            range = 10..90,
            step = 5,
            valueText = { "$it%" },
            icon = Icons.Rounded.Opacity,
        ) { setPref(context, GlancePrefs.plateOpacity, it) }
    }
    ShownWhen(!prefs[GlancePrefs.boldPlate]) { TilePlatesItem(prefs) }
    ListPreference(
        label = stringResource(R.string.settings_text_colour),
        options = listOf(
            "auto" to stringResource(R.string.settings_text_auto),
            "light" to stringResource(R.string.settings_text_light),
            "dark" to stringResource(R.string.settings_text_dark),
        ),
        selected = prefs[GlancePrefs.textColor],
        icon = Icons.Rounded.FormatColorText,
    ) { setPref(context, GlancePrefs.textColor, it) }
}

/** Look and units › Moving between cards: Taps or Stack swipe, and rotation (Taps only; kept while Stack is on). */
@Composable
private fun PagingItems(prefs: Preferences, stack: Boolean) {
    val context = LocalContext.current
    SegmentedPreference(
        label = stringResource(R.string.settings_paging),
        options = listOf(
            GlanceRenderer.PAGING_TAPS to stringResource(R.string.settings_paging_taps_short),
            GlanceRenderer.PAGING_STACK to stringResource(R.string.settings_paging_stack_short),
        ),
        selected = if (stack) GlanceRenderer.PAGING_STACK else GlanceRenderer.PAGING_TAPS,
    ) { setPref(context, GlancePrefs.widgetPaging, it) }
    ShownWhen(!stack) {
        PrefSwitch(GlancePrefs.autoRotate, prefs, stringResource(R.string.settings_rotate), Icons.Rounded.Autorenew)
        ShownWhen(prefs[GlancePrefs.autoRotate]) {
            IntSliderPreference(
                label = stringResource(R.string.settings_rotate_interval),
                value = prefs[GlancePrefs.rotateSeconds].coerceIn(3, 30),
                range = 3..30,
                valueText = { context.getString(R.string.settings_rotate_seconds, it) },
                icon = Icons.Rounded.Timer,
            ) { setPref(context, GlancePrefs.rotateSeconds, it) }
        }
    }
}

/**
 * Widget › Tile plates: the wide tiles' soft plate while the widget's plate is off (shown under
 * Plate; it only draws with Card + tiles or Dashboard, which are on the Layout page).
 */
@Composable
private fun TilePlatesItem(prefs: Preferences) {
    PrefSwitch(
        GlancePrefs.widePlate,
        prefs,
        stringResource(R.string.settings_wide_plate),
        Icons.Rounded.GridView,
        description = stringResource(R.string.settings_wide_plate_description),
    )
}

/**
 * Layout › Wide layout: how the Glance looks from 600 dp wide (an unfolded Fold's inner screen, a
 * tablet; widget/wide/GlanceWide): Wide card (A), Card + tiles (B, default) or Dashboard (C, from
 * 3 rows tall) as radio rows under the group's heading, then for B and C what the tiles show (in
 * order, or pinned cards first). While Origami hosts, the heading carries a grey "Inner screen"
 * (Origami draws wide layouts only there) and the rows Origami's fit marks ([HostedWideLayoutRows]).
 * With Stack swipe or rotation ([followsFront]) the note says the tiles follow the front card.
 */
@Composable
private fun WideLayoutGroup(
    prefs: Preferences,
    followsFront: Boolean,
    host: OrigamiGlanceHost.State = OrigamiGlanceHost.State(),
    hostSettings: GlanceSettingsRules.HostSettings? = null,
) {
    val context = LocalContext.current
    val layout = GlanceWide.layoutOf(prefs[GlancePrefs.wideLayout])
    val tiles = layout != GlanceWide.LAYOUT_CARD
    val description = listOfNotNull(
        stringResource(R.string.settings_wide_description).takeIf { !host.hosted },
        if (tiles && followsFront) stringResource(R.string.settings_wide_stack_note) else null,
        // Not hosted, Origami on the phone but not home (glance-settings v1 state d): one hint line.
        stringResource(R.string.glance_settings_origami_hint).takeIf { !host.hosted && host.origamiInstalled },
    ).joinToString("\n\n").ifEmpty { null }
    PreferenceGroup(
        heading = stringResource(R.string.settings_wide_layout),
        description = description,
        headingHint = stringResource(R.string.glance_settings_inner_screen).takeIf { host.hosted },
    ) {
        if (hostSettings != null) {
            HostedWideLayoutRows(layout, host, hostSettings)
        } else {
            val searched = isHighlighted(stringResource(R.string.settings_wide_layout))
            listOf(
                GlanceWide.LAYOUT_CARD to R.string.settings_wide_card,
                GlanceWide.LAYOUT_TILES to R.string.settings_wide_tiles,
                GlanceWide.LAYOUT_DASHBOARD to R.string.settings_wide_dashboard,
            ).forEach { (option, name) ->
                val selected = option == layout
                RadioPreference(
                    label = stringResource(name),
                    selected = selected,
                    description = if (selected && option == GlanceWide.LAYOUT_DASHBOARD) stringResource(R.string.settings_wide_dashboard_note) else null,
                    highlighted = searched && option == GlanceWide.LAYOUT_CARD,
                ) { if (!selected) setPref(context, GlancePrefs.wideLayout, option) }
            }
        }
        ShownWhen(tiles) {
            val pinnedMode = prefs[GlancePrefs.wideTiles] == GlanceWide.TILES_PINNED
            SegmentedPreference(
                label = stringResource(R.string.settings_wide_tiles_show),
                options = listOf(
                    GlanceWide.TILES_NEXT to stringResource(R.string.settings_wide_tiles_next),
                    GlanceWide.TILES_PINNED to stringResource(R.string.settings_wide_tiles_pinned),
                ),
                selected = if (pinnedMode) GlanceWide.TILES_PINNED else GlanceWide.TILES_NEXT,
            ) { setPref(context, GlancePrefs.wideTiles, it) }
            ShownWhen(pinnedMode) {
                val sources = remember {
                    SmartspaceProvider.get(context).dataSources
                        .filter { it !is OnboardingProvider }
                        .map { it.javaClass.simpleName to it.providerName }
                }
                MultiChoicePreference(
                    label = stringResource(R.string.settings_wide_pinned),
                    options = sources.map { (key, name) -> key to stringResource(name) },
                    selected = prefs[GlancePrefs.widePinned],
                    none = stringResource(R.string.settings_wide_pinned_none),
                    icon = Icons.Rounded.PushPin,
                ) { setPref(context, GlancePrefs.widePinned, it) }
            }
        }
    }
}

/**
 * Colours of these settings, a radio group: System (the default) or the launcher's. Shown only
 * while Origami is the default home app (re-checked on every resume); otherwise hidden and System
 * is used, with the stored choice kept so it comes back with Origami. When Origami doesn't publish
 * its colours, the launcher choice quietly falls back to System. The widget always follows the
 * system colours.
 */
@Composable
private fun ColoursGroup(pref: String) {
    val context = LocalContext.current
    val state = rememberColourState(pref)
    if (state.choice == ColourChoice.SYSTEM_HIDDEN) return
    val launcher = pref == ColourSource.LAUNCHER
    PreferenceGroup(heading = stringResource(R.string.settings_group_colours)) {
        RadioPreference(
            label = stringResource(R.string.settings_colours_system),
            selected = !launcher,
            description = stringResource(R.string.settings_colours_system_summary),
        ) { setPref(context, GlancePrefs.colourSource, ColourSource.SYSTEM) }
        RadioPreference(
            label = stringResource(R.string.settings_colours_launcher),
            selected = launcher,
        ) { setPref(context, GlancePrefs.colourSource, ColourSource.LAUNCHER) }
    }
}

@Composable
internal fun timeFormatLabel(format: String): String = stringResource(
    when (format) {
        "12_hour_format" -> R.string.smartspace_time_12_hour_format
        "24_hour_format" -> R.string.smartspace_time_24_hour_format
        else -> R.string.smartspace_time_follow_system
    },
)

/** "Date · Time, 24-hour format". */
@Composable
internal fun dateTimeSummary(prefs: Preferences): String = listOfNotNull(
    stringResource(R.string.smartspace_date).takeIf { prefs[GlancePrefs.showDate] },
    (stringResource(R.string.smartspace_time) + ", " + timeFormatLabel(prefs[GlancePrefs.timeFormat]).lowercase())
        .takeIf { prefs[GlancePrefs.showTime] },
).joinToString(" · ")

/**
 * Layout › Date & time (Origami's SmartspaceDateAndTimePreferences): date, calendar, time.
 * The 12 / 24-hour choice is on Units & formats since it applies to every card (same key).
 */
@Composable
internal fun DateTimePage(onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val prefs = prefsState() ?: return
    val showDate = prefs[GlancePrefs.showDate]
    val showTime = prefs[GlancePrefs.showTime]
    // At least one of the two stays on.
    val minimum = !showDate || !showTime
    SettingsPage(label = stringResource(R.string.settings_date_time)) {
        PreferenceGroup(heading = stringResource(R.string.smartspace_date)) {
            SwitchPreference(
                label = stringResource(R.string.smartspace_date),
                checked = showDate,
                onCheckedChange = { if (it || !minimum) setPref(context, GlancePrefs.showDate, it) },
                icon = Icons.Rounded.CalendarToday,
            )
            ShownWhen(showDate) {
                ListPreference(
                    label = stringResource(R.string.smartspace_calendar),
                    options = listOf(
                        "gregorian" to stringResource(R.string.smartspace_calendar_gregorian),
                        "persian" to stringResource(R.string.smartspace_calendar_persian),
                        "lunar" to stringResource(R.string.smartspace_calendar_lunar),
                    ),
                    selected = prefs[GlancePrefs.calendar],
                    icon = Icons.Rounded.CalendarMonth,
                ) { setPref(context, GlancePrefs.calendar, it) }
            }
        }
        PreferenceGroup(
            heading = stringResource(R.string.smartspace_time),
            description = stringResource(R.string.settings_date_time_note),
        ) {
            SwitchPreference(
                label = stringResource(R.string.smartspace_time),
                checked = showTime,
                onCheckedChange = { if (it || !minimum) setPref(context, GlancePrefs.showTime, it) },
                icon = Icons.Rounded.Schedule,
            )
            ClickablePreference(
                label = stringResource(R.string.smartspace_time_format),
                icon = Icons.Rounded.AccessTime,
                subtitle = timeFormatLabel(prefs[GlancePrefs.timeFormat]) + "\n" + stringResource(R.string.units_time_format_moved),
            ) { onOpen(SettingsRoutes.UNITS) }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Connections

/** The accounts the cards read: Home Assistant, Google Home and the Energy supplier's, a page each. */
@Composable
internal fun ConnectionsPage(onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val prefs = prefsState() ?: return
    val ha by remember { HomeAssistantCredentials.get(context) }.config.collectAsState()
    val google by remember { GoogleHomeCredentials.get(context) }.signedIn.collectAsState()
    val energy = accountSupplier(prefs)
    SettingsPage(label = stringResource(R.string.settings_connections)) {
        PreferenceGroup(description = stringResource(R.string.settings_connections_description)) {
            ClickablePreference(
                label = stringResource(R.string.settings_connections_ha),
                icon = Icons.Rounded.Home,
                subtitle = stringResource(if (ha?.complete == true) R.string.settings_ha_summary_set else R.string.settings_ha_summary_unset),
            ) { onOpen(SettingsRoutes.HOME_ASSISTANT) }
            ClickablePreference(
                label = stringResource(R.string.settings_connections_google_home),
                icon = Icons.Rounded.Speaker,
                subtitle = stringResource(if (google) R.string.settings_google_home_summary_in else R.string.settings_google_home_summary_out),
            ) { onOpen(SettingsRoutes.GOOGLE_HOME) }
            if (energy != null) {
                val config by energy.second.config.collectAsState()
                ClickablePreference(
                    label = stringResource(energy.first.nameRes),
                    icon = Icons.Rounded.Bolt,
                    subtitle = stringResource(
                        if (!config?.apiKey.isNullOrEmpty()) R.string.settings_energy_connection_set else R.string.settings_energy_connection_unset,
                    ),
                ) { onOpen(SettingsRoutes.ENERGY_ACCOUNT) }
            }
        }
    }
}

/** Connections › Home Assistant (Origami's GlanceHomeAssistantPreferences): URL, token, status, forget. */
@Composable
internal fun HomeAssistantPage() {
    val context = LocalContext.current
    val credentials = remember { HomeAssistantCredentials.get(context) }
    val config by credentials.config.collectAsState()
    val reachable by GlanceHomeAssistant.reachable.collectAsState()
    val discovered by GlanceHomeAssistant.discovered.collectAsState()
    val scope = rememberCoroutineScope()
    val configured = config?.complete == true
    LaunchedEffect(config) {
        if (configured) runCatching { GlanceHomeAssistant.check(context) }
    }
    SettingsPage(label = stringResource(R.string.glance_ha_heading)) {
        PreferenceGroup(heading = stringResource(R.string.settings_group_server)) {
            TextFieldPreference(
                label = stringResource(R.string.glance_ha_url),
                summary = config?.baseUrl.orEmpty().ifBlank { stringResource(R.string.glance_ha_url_hint) },
                initial = config?.baseUrl.orEmpty(),
                icon = Icons.Rounded.Link,
            ) { credentials.save(baseUrl = it, token = null) }
            // The token is never put back in the field or shown whole.
            TextFieldPreference(
                label = stringResource(R.string.glance_ha_token),
                summary = config?.token?.takeIf { it.isNotEmpty() }?.let { credentials.maskedToken() } ?: stringResource(R.string.glance_ha_token_description),
                initial = "",
                icon = Icons.Rounded.Key,
            ) { credentials.save(baseUrl = null, token = it) }
            if (configured) {
                ClickablePreference(
                    label = stringResource(R.string.glance_ha_status),
                    icon = if (reachable == false) Icons.Rounded.Error else Icons.Rounded.CheckCircle,
                    subtitle = when (reachable) {
                        true -> stringResource(R.string.glance_ha_status_connected, discovered.size)
                        false -> stringResource(R.string.glance_ha_status_failed)
                        null -> stringResource(R.string.glance_ha_status_checking)
                    },
                ) { scope.launch { runCatching { GlanceHomeAssistant.check(context) } } }
            }
        }
        if (config != null) {
            var confirm by remember { mutableStateOf(false) }
            PreferenceGroup {
                ClickablePreference(label = stringResource(R.string.glance_ha_forget), icon = Icons.Rounded.Delete) { confirm = true }
            }
            if (confirm) ConfirmDialog(stringResource(R.string.glance_ha_forget_confirm), { confirm = false }) { credentials.clear() }
        }
    }
}

/** Connections › Google Home (Origami's GoogleHomeSpeakerPreferences): sign in to read the speakers' timers, or sign out. */
@Composable
internal fun GoogleHomePage() {
    val context = LocalContext.current
    val credentials = remember { GoogleHomeCredentials.get(context) }
    val signedIn by credentials.signedIn.collectAsState()
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf(false) }
    SettingsPage(label = stringResource(R.string.settings_connections_google_home)) {
        PreferenceGroup(heading = stringResource(R.string.settings_group_account)) {
            if (signedIn) {
                ClickablePreference(
                    label = stringResource(R.string.settings_google_home_signed_in),
                    icon = Icons.Rounded.Person,
                    subtitle = stringResource(R.string.settings_google_home_signed_in_description),
                    onClick = null,
                )
            } else {
                ClickablePreference(
                    label = stringResource(R.string.google_home_sign_in),
                    icon = Icons.Rounded.AccountCircle,
                    subtitle = stringResource(R.string.google_home_sign_in_description),
                ) {
                    context.startActivity(Intent(context, GoogleHomeSignInActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
        }
        if (signedIn) {
            PreferenceGroup {
                ClickablePreference(
                    label = stringResource(R.string.google_home_sign_out),
                    icon = Icons.Rounded.NoAccounts,
                    subtitle = stringResource(R.string.google_home_sign_out_description),
                ) { confirm = true }
            }
        }
    }
    if (confirm) {
        ConfirmDialog(stringResource(R.string.google_home_sign_out_confirm), { confirm = false }) {
            scope.launch {
                GlancePrefs.get(context).set(GlancePrefs.googleHomeTimers, false)
                GoogleHomeTimers.get(context).reset()
                credentials.signOut()
                GlanceWidgetProvider.requestUpdate(context)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Launcher mode

/** Launcher mode: Smartspacer setup, and a note on launchers that read the native API. */
@Composable
internal fun LauncherPage() {
    val context = LocalContext.current
    val tick = LocalResumeTick.current
    val installed = remember(tick) { GlanceSmartspacer.isInstalled(context) }
    SettingsPage(label = stringResource(R.string.settings_launcher)) {
        PreferenceGroupDescription(stringResource(R.string.launcher_intro))
        PreferenceGroup(
            heading = stringResource(R.string.launcher_heading),
            description = stringResource(R.string.launcher_native_note),
        ) {
            if (installed) {
                ClickablePreference(
                    label = stringResource(R.string.launcher_step_open),
                    icon = Icons.Rounded.CheckCircle,
                    subtitle = stringResource(R.string.launcher_step_open_description),
                ) { openSmartspacer(context) }
            } else {
                ClickablePreference(
                    label = stringResource(R.string.launcher_step_install),
                    icon = Icons.Rounded.Download,
                    subtitle = stringResource(R.string.launcher_step_install_description),
                ) { openUrl(context, GlanceSmartspacer.RELEASES_URL) }
            }
            ClickablePreference(
                label = stringResource(R.string.launcher_step_target),
                icon = Icons.Rounded.Widgets,
                subtitle = stringResource(R.string.launcher_step_target_description),
                onClick = if (installed) ({ openSmartspacer(context) }) else null,
            )
            ClickablePreference(
                label = stringResource(R.string.launcher_step_launcher),
                icon = Icons.Rounded.Home,
                subtitle = stringResource(R.string.launcher_step_launcher_description),
                onClick = null,
            )
        }
    }
}

private fun openSmartspacer(context: Context) {
    GlanceSmartspacer.launchIntent(context)?.let { runCatching { context.startActivity(it) } }
}

// ---------------------------------------------------------------------------------------------
// About & troubleshooting

/**
 * The version and source code, Updates (a page: channel, check, What's new, latest release), Run
 * setup again, and Troubleshooting: only what anyone may need (Share debug log) plus Developer
 * options, a page listed once the version has been tapped seven times (DeveloperOptions) that holds
 * every developer-only tool (motion log, F1 replays and live status).
 */
@Composable
internal fun AboutPage(onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val developer by remember { DeveloperOptions.shown(context) }.collectAsState()
    // A fresh count each time Developer options is hidden again, so it takes seven new taps.
    val versionTaps = remember(developer) { VersionTaps() }
    SettingsPage(label = stringResource(R.string.settings_about)) {
        PreferenceGroup(heading = stringResource(R.string.app_name)) {
            ClickablePreference(
                label = stringResource(R.string.settings_about_version),
                icon = Icons.Rounded.Info,
                // "1.1.0" for a stable release; "1.1.0-abc1234 (151)" for a nightly (appVersion-sha)
                subtitle = UpdateVersion.versionText(BuildConfig.VERSION_CODE, BuildConfig.VERSION_NAME),
                // Tapping the version seven times shows Developer options (Troubleshooting).
                onClick = { DeveloperOptions.versionTapped(context, versionTaps) },
            )
            ClickablePreference(
                label = stringResource(R.string.settings_about_source),
                icon = Icons.Rounded.Code,
                subtitle = stringResource(R.string.settings_about_source_description),
            ) { openUrl(context, SOURCE_URL) }
        }
        PreferenceGroup {
            ClickablePreference(
                label = stringResource(R.string.update_heading),
                icon = Icons.Rounded.SystemUpdate,
                subtitle = updatesSummary(),
            ) { onOpen(SettingsRoutes.UPDATES) }
        }
        PreferenceGroup(heading = stringResource(R.string.settings_group_help)) {
            ClickablePreference(
                label = stringResource(R.string.backup_title),
                icon = Icons.Rounded.SettingsBackupRestore,
                subtitle = stringResource(R.string.backup_summary),
            ) { onOpen(SettingsRoutes.BACKUP) }
            val runSetup = LocalRunSetup.current
            ClickablePreference(
                label = stringResource(R.string.setup_run_again),
                icon = Icons.Rounded.RestartAlt,
                subtitle = stringResource(R.string.setup_run_again_description),
            ) { runSetup() }
        }
        PreferenceGroup(heading = stringResource(R.string.debug_heading)) {
            ClickablePreference(
                label = stringResource(R.string.debug_report_share),
                icon = Icons.Rounded.BugReport,
                subtitle = stringResource(R.string.debug_report_share_description),
            ) { scope.launch { GlanceDebugReport.share(context) } }
            // Hidden until the version is tapped seven times (DeveloperOptions).
            if (developer) {
                ClickablePreference(
                    label = stringResource(R.string.developer_options),
                    icon = Icons.Rounded.DeveloperMode,
                    subtitle = stringResource(R.string.settings_developer_summary),
                ) { onOpen(SettingsRoutes.DEVELOPER) }
            }
        }
    }
}

/**
 * About & troubleshooting › Developer options: the Show developer options switch first (turn it off
 * to hide the page again and go back; tap the version seven times to bring it back), then the
 * developer-only tools that aren't in Troubleshooting: the motion log and the F1 testing tools.
 */
@Composable
internal fun DeveloperPage() {
    val context = LocalContext.current
    val shown by remember { DeveloperOptions.shown(context) }.collectAsState()
    val dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val back: () -> Unit = LocalSettingsBackButton.current ?: { dispatcher?.onBackPressed() }
    SettingsPage(label = stringResource(R.string.developer_options)) {
        PreferenceGroup {
            SwitchPreference(
                label = stringResource(R.string.settings_developer_show),
                checked = shown,
                onCheckedChange = { on ->
                    // Turned off: hidden again (and out of search), and back to About & troubleshooting.
                    if (!on) {
                        DeveloperOptions.set(context, false)
                        back()
                    }
                },
                description = stringResource(R.string.settings_developer_show_description),
            )
        }
        PreferenceGroup(heading = stringResource(R.string.settings_group_motion)) {
            SwitchPreference(
                label = stringResource(R.string.settings_motion_log),
                checked = SettingsMotionDebug.enabled,
                onCheckedChange = { SettingsMotionDebug.set(context, it) },
                description = stringResource(R.string.settings_motion_log_description),
            )
        }
        PreferenceGroup(heading = stringResource(R.string.settings_f1)) {
            F1DeveloperRows()
        }
    }
}
