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
@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package dev.dawnofwar911.enhancedglance

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.BatteryFull
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LocalShipping
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.SportsMotorsports
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Umbrella
import androidx.compose.material.icons.rounded.VolunteerActivism
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.Preferences
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceFootballTeams
import dev.dawnofwar911.enhancedglance.smartspace.provider.SmartspaceProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The first-run setup (docs/SETTINGS.md): swipeable steps in the settings' own style. Welcome;
 * permissions, each with why, Allow and its live state; which cards to show (the same switches
 * as Cards); the follow-ups (football teams, F1 drivers) while those cards are on; and
 * adding the widget, or connecting the home app when it supports the launcher API. Skip works
 * on every step; [onFinish] runs for Done, Skip and back from the first step.
 */
@Composable
internal fun FirstRunSetup(onFinish: () -> Unit) {
    val prefs = prefsState() ?: return
    val steps = FirstRun.steps(footballOn = prefs[GlancePrefs.football], f1On = prefs[GlancePrefs.f1])
    val pager = rememberPagerState { steps.size }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    var footballPicker by rememberSaveable { mutableStateOf(false) }

    // A light tick each time a swipe lands on another step.
    var lastPage by remember { mutableIntStateOf(pager.settledPage) }
    LaunchedEffect(pager.settledPage) {
        if (pager.settledPage != lastPage) {
            lastPage = pager.settledPage
            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        }
    }

    var footballAdd by rememberSaveable { mutableStateOf(false) }
    if (footballPicker) {
        // The full football page, over the setup; its back arrow and back return here. Its Add a
        // team page opens over it the same way, and back from there returns to the football page.
        if (footballAdd) {
            BackHandler { footballAdd = false }
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { FootballAddTeamScreen() }
        } else {
            BackHandler { footballPicker = false }
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                FootballTeamsScreen(onAddTeam = { footballAdd = true })
            }
        }
        return
    }

    BackHandler {
        if (pager.currentPage > 0) scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } else onFinish()
    }

    val last = pager.currentPage >= steps.size - 1
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        bottomBar = {
            Row(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (!last) TextButton(onClick = onFinish) { Text(stringResource(R.string.setup_skip)) }
                }
                PageDots(count = steps.size, current = pager.currentPage)
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    Button(onClick = {
                        if (last) onFinish() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
                    }) { Text(stringResource(if (last) R.string.setup_done else R.string.setup_next)) }
                }
            }
        },
    ) { padding ->
        HorizontalPager(
            state = pager,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) { index ->
            when (steps.getOrNull(index)) {
                FirstRun.Step.WELCOME -> WelcomeStep()
                FirstRun.Step.PERMISSIONS -> PermissionsStep()
                FirstRun.Step.CARDS -> CardsStep(prefs)
                FirstRun.Step.FOLLOW -> FollowStep(prefs) { footballPicker = true }
                FirstRun.Step.WIDGET -> WidgetStep()
                null -> Unit
            }
        }
    }
}

/** Origami-style page dots: the current step is a wider pill. Read out as "Step n of m". */
@Composable
private fun PageDots(count: Int, current: Int) {
    val description = stringResource(R.string.setup_page, current + 1, count)
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = description },
    ) {
        repeat(count) { i ->
            val width by animateDpAsState(if (i == current) 20.dp else 8.dp, label = "dot")
            Box(
                Modifier
                    .height(8.dp)
                    .width(width)
                    .clip(CircleShape)
                    .background(if (i == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
            )
        }
    }
}

/** One step: a large title (a heading for TalkBack), a line under it, then the groups. */
@Composable
private fun StepPage(title: String, body: String, top: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Spacer(Modifier.height(24.dp))
        if (top != null) Box(Modifier.padding(horizontal = 24.dp)) { top() }
        Text(
            title,
            style = MaterialTheme.typography.displaySmall,
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .semantics { heading() },
        )
        Text(
            body,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
        )
        content()
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun WelcomeStep() {
    StepPage(
        title = stringResource(R.string.setup_welcome_title),
        body = stringResource(R.string.setup_welcome_body),
        top = {
            // The launcher icon as Android masks it: the layers' middle 72 of 108 dp.
            Box(
                Modifier
                    .padding(bottom = 16.dp)
                    .size(96.dp)
                    .clip(MaterialTheme.shapes.extraLarge)
                    .background(colorResource(R.color.ic_launcher_background)),
                contentAlignment = Alignment.Center,
            ) {
                Image(painterResource(R.drawable.ic_launcher_foreground), contentDescription = null, modifier = Modifier.requiredSize(144.dp))
            }
        },
    ) {
        PreferenceGroup {
            ClickablePreference(
                label = stringResource(R.string.setup_welcome_cards),
                icon = Icons.Rounded.Dashboard,
                subtitle = stringResource(R.string.setup_welcome_cards_description),
                onClick = null,
            )
            ClickablePreference(
                label = stringResource(R.string.setup_welcome_widget),
                icon = Icons.Rounded.Widgets,
                subtitle = stringResource(R.string.setup_welcome_widget_description),
                onClick = null,
            )
            ClickablePreference(
                label = stringResource(R.string.setup_welcome_free),
                icon = Icons.Rounded.VolunteerActivism,
                subtitle = stringResource(R.string.setup_welcome_free_description),
                onClick = null,
            )
        }
    }
}

/** Re-read every couple of seconds while a step is shown, as well as on resume. */
@Composable
private fun pollTick(): Int {
    val tick = LocalResumeTick.current
    var clock by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(2_000)
            clock++
        }
    }
    return tick * 100_000 + clock
}

@Composable
private fun PermissionsStep() {
    val context = LocalContext.current
    val poll = pollTick()
    val state = remember(poll) { AppPermission.entries.associateWith { AppHealth.granted(context, it) } }
    StepPage(
        title = stringResource(R.string.setup_permissions_title),
        body = stringResource(R.string.setup_permissions_body),
    ) {
        PreferenceGroup {
            PermissionRow(AppPermission.NOTIFICATION_ACCESS, state, R.string.setup_permission_notifications, R.string.setup_permission_notifications_why, Icons.Rounded.Notifications)
            PermissionRow(AppPermission.CALENDAR, state, R.string.smartspace_calendar_permission_title, R.string.setup_permission_calendar_why, Icons.Rounded.CalendarToday)
            PermissionRow(AppPermission.LOCATION, state, R.string.settings_permission_location_title, R.string.setup_permission_location_why, Icons.Rounded.LocationOn)
            // Android only offers "all the time" once approximate location is allowed.
            if (state[AppPermission.LOCATION] == true) {
                PermissionRow(
                    AppPermission.BACKGROUND_LOCATION,
                    state,
                    R.string.settings_permission_background_title,
                    R.string.setup_permission_background_why,
                    Icons.Rounded.MyLocation,
                )
            }
            PermissionRow(AppPermission.EXACT_ALARMS, state, R.string.setup_permission_exact_alarms, R.string.setup_permission_exact_alarms_why, Icons.Rounded.Alarm)
            PermissionRow(
                AppPermission.POST_NOTIFICATIONS,
                state,
                R.string.setup_permission_post_notifications,
                R.string.setup_permission_post_notifications_why,
                Icons.Rounded.NotificationsActive,
            )
            PermissionRow(AppPermission.BATTERY, state, R.string.setup_permission_battery, R.string.setup_permission_battery_why, Icons.Rounded.BatteryStd)
        }
    }
}

@Composable
private fun PermissionRow(permission: AppPermission, state: Map<AppPermission, Boolean>, @StringRes title: Int, @StringRes why: Int, icon: ImageVector) {
    val context = LocalContext.current
    val granted = state[permission] == true
    val request = { AppHealth.request(context, permission) }
    ClickablePreference(
        label = stringResource(title),
        icon = icon,
        subtitle = stringResource(why),
        endWidget = {
            if (granted) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Text(
                        stringResource(R.string.setup_allowed),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
            } else {
                FilledTonalButton(onClick = request) { Text(stringResource(R.string.settings_permission_allow)) }
            }
        },
        onClick = if (granted) null else request,
    )
}

/** A card's switch in the setup: its setting, name and icon, as in Cards. */
private class CardSwitch(val pref: GlancePrefs.Pref<Boolean>, @StringRes val label: Int, val icon: ImageVector)

private val CARD_GROUPS: List<Pair<Int, List<CardSwitch>>> = listOf(
    R.string.settings_group_calendar_travel to listOf(
        CardSwitch(GlancePrefs.calendarEvents, R.string.smartspace_calendar_events, Icons.Rounded.Event),
        CardSwitch(GlancePrefs.leaveBy, R.string.smartspace_leave_by, Icons.Rounded.DirectionsCar),
        CardSwitch(GlancePrefs.flights, R.string.smartspace_flights, Icons.Rounded.Flight),
        CardSwitch(GlancePrefs.walletPasses, R.string.smartspace_wallet_passes, Icons.Rounded.AccountBalanceWallet),
        CardSwitch(GlancePrefs.parcels, R.string.smartspace_parcels, Icons.Rounded.LocalShipping),
        CardSwitch(GlancePrefs.birthdays, R.string.smartspace_birthdays, Icons.Rounded.Cake),
        CardSwitch(GlancePrefs.countdowns, R.string.smartspace_countdowns, Icons.Rounded.Event),
    ),
    R.string.settings_group_timers to listOf(
        CardSwitch(GlancePrefs.phoneTimers, R.string.smartspace_phone_timers, Icons.Rounded.Timer),
        CardSwitch(GlancePrefs.googleHomeTimers, R.string.smartspace_google_home_timers, Icons.Rounded.Speaker),
        CardSwitch(GlancePrefs.nextAlarm, R.string.smartspace_next_alarm, Icons.Rounded.Alarm),
    ),
    R.string.settings_group_sport to listOf(
        CardSwitch(GlancePrefs.f1, R.string.smartspace_f1, Icons.Rounded.SportsMotorsports),
        CardSwitch(GlancePrefs.football, R.string.smartspace_football, Icons.Rounded.SportsSoccer),
    ),
    R.string.settings_group_media to listOf(
        CardSwitch(GlancePrefs.nowPlaying, R.string.smartspace_now_playing, Icons.Rounded.MusicNote),
    ),
    R.string.settings_group_home to listOf(
        CardSwitch(GlancePrefs.octopus, R.string.smartspace_octopus, Icons.Rounded.Bolt),
    ),
    R.string.settings_group_weather to listOf(
        CardSwitch(GlancePrefs.weather, R.string.smartspace_weather, Icons.Rounded.WbSunny),
        CardSwitch(GlancePrefs.rain, R.string.smartspace_rain, Icons.Rounded.Umbrella),
        CardSwitch(GlancePrefs.weatherWarnings, R.string.smartspace_weather_warnings, Icons.Rounded.Warning),
    ),
    R.string.settings_group_phone to listOf(
        CardSwitch(GlancePrefs.batteryStatus, R.string.smartspace_battery_status, Icons.Rounded.BatteryFull),
        CardSwitch(GlancePrefs.headphoneBattery, R.string.smartspace_headphone_battery, Icons.Rounded.Headphones),
        CardSwitch(GlancePrefs.torch, R.string.smartspace_torch, Icons.Rounded.FlashlightOn),
        CardSwitch(GlancePrefs.appCards, R.string.smartspace_app_cards, Icons.Rounded.Widgets),
    ),
)

@Composable
private fun CardsStep(prefs: Preferences) {
    val context = LocalContext.current
    val sources = remember { cardSources(SmartspaceProvider.get(context).dataSources) }
    val listed = remember { CARD_GROUPS.flatMap { (_, cards) -> cards.map { it.pref.key.name } }.toSet() }
    // A source added later that this list doesn't know yet still gets its switch, under More.
    val others = sources.filter { it.enabledPref.key.name !in listed }
    StepPage(
        title = stringResource(R.string.setup_cards_title),
        body = stringResource(R.string.setup_cards_body),
    ) {
        CARD_GROUPS.forEach { (heading, cards) ->
            PreferenceGroup(heading = stringResource(heading)) {
                cards.forEach { card ->
                    SwitchPreference(
                        label = stringResource(card.label),
                        checked = prefs[card.pref],
                        onCheckedChange = { setPref(context, card.pref, it) },
                        icon = card.icon,
                    )
                }
            }
        }
        if (others.isNotEmpty()) {
            PreferenceGroup(heading = stringResource(R.string.setup_cards_other)) {
                others.forEach { source ->
                    SwitchPreference(
                        label = stringResource(source.providerName),
                        checked = prefs[source.enabledPref],
                        onCheckedChange = { setPref(context, source.enabledPref, it) },
                        icon = Icons.Rounded.Dashboard,
                    )
                }
            }
        }
    }
}

@Composable
private fun FollowStep(prefs: Preferences, onPickTeams: () -> Unit) {
    StepPage(
        title = stringResource(R.string.setup_follow_title),
        body = stringResource(R.string.setup_follow_body),
    ) {
        if (prefs[GlancePrefs.football]) {
            val chosen = SettingsStatus.footballTeamsChosen(prefs[GlancePrefs.footballTeams.key], prefs.contains(GlancePrefs.footballTeamId.key))
            val teams = if (chosen) {
                GlanceFootballTeams.decode(prefs[GlancePrefs.footballTeams], prefs[GlancePrefs.footballTeamId], prefs[GlancePrefs.footballLeague])
            } else {
                emptyList()
            }
            PreferenceGroup(heading = stringResource(R.string.smartspace_football)) {
                ClickablePreference(
                    label = stringResource(R.string.setup_follow_football),
                    icon = Icons.Rounded.SportsSoccer,
                    subtitle = if (teams.isEmpty()) stringResource(R.string.setup_follow_football_none) else teams.joinToString(", ") { it.label },
                    endWidget = { FilledTonalButton(onClick = onPickTeams) { Text(stringResource(R.string.setup_follow_pick)) } },
                    onClick = onPickTeams,
                )
            }
        }
        if (prefs[GlancePrefs.f1]) F1FollowGroup(prefs)
    }
}

@Composable
private fun WidgetStep() {
    val context = LocalContext.current
    val poll = pollTick()
    val home = remember(poll) { AppHealth.home(context) }
    val widgets = remember(poll) { AppHealth.widgetCount(context) }
    val canPin = remember { AppHealth.canPinWidget(context) }
    StepPage(
        title = stringResource(R.string.setup_widget_title),
        body = stringResource(R.string.setup_widget_body),
    ) {
        if (home?.supportsApi == true) {
            PreferenceGroup(heading = stringResource(R.string.setup_launcher_heading)) {
                if (home.connected) {
                    ClickablePreference(
                        label = stringResource(R.string.setup_launcher_connected, home.label),
                        icon = Icons.Rounded.CheckCircle,
                        subtitle = stringResource(R.string.setup_launcher_connected_description),
                        onClick = null,
                    )
                } else {
                    ClickablePreference(
                        label = stringResource(R.string.setup_launcher_supported, home.label),
                        icon = Icons.Rounded.Home,
                        subtitle = stringResource(R.string.setup_launcher_supported_description),
                        onClick = null,
                    )
                    ClickablePreference(
                        label = stringResource(R.string.setup_launcher_connect),
                        icon = Icons.Rounded.Link,
                        subtitle = stringResource(R.string.setup_launcher_connect_description, home.label),
                        endWidget = {
                            FilledTonalButton(onClick = { AppHealth.openHomeSettings(context, home) }) { Text(stringResource(R.string.health_open)) }
                        },
                    ) { AppHealth.openHomeSettings(context, home) }
                }
            }
        }
        PreferenceGroup(heading = stringResource(R.string.widget_name)) {
            if (widgets > 0) {
                ClickablePreference(
                    label = stringResource(R.string.setup_widget_placed),
                    icon = Icons.Rounded.CheckCircle,
                    subtitle = pluralStringResource(R.plurals.setup_widget_placed_description, widgets, widgets),
                    onClick = null,
                )
            }
            if (canPin) {
                ClickablePreference(
                    label = stringResource(R.string.setup_widget_add),
                    icon = Icons.Rounded.Widgets,
                    subtitle = stringResource(R.string.setup_widget_add_description),
                    endWidget = { FilledTonalButton(onClick = { pinWidget(context) }) { Text(stringResource(R.string.settings_status_add)) } },
                ) { pinWidget(context) }
            }
        }
        val samsung = Build.MANUFACTURER.equals("samsung", ignoreCase = true)
        Column {
            PreferenceGroupHeading(stringResource(R.string.setup_widget_manual))
            PreferenceGroupDescription(stringResource(if (samsung) R.string.setup_widget_manual_steps_oneui else R.string.setup_widget_manual_steps))
        }
    }
}
