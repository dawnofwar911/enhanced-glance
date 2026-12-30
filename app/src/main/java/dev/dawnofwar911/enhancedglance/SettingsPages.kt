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

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.BatteryFull
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.CropSquare
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeveloperMode
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.FormatColorText
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Height
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LocalShipping
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NoAccounts
import androidx.compose.material.icons.rounded.Opacity
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.SpeakerGroup
import androidx.compose.material.icons.rounded.SportsMotorsports
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material.icons.rounded.SwipeVertical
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.Preferences
import dev.dawnofwar911.enhancedglance.debug.GlanceDebugReport
import dev.dawnofwar911.enhancedglance.launcher.GlanceSmartspacer
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceCast
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceHomeAssistant
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlancePreview
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceWarnings
import dev.dawnofwar911.enhancedglance.smartspace.glance.HomeAssistantCredentials
import dev.dawnofwar911.enhancedglance.smartspace.glance.OctopusCredentials
import dev.dawnofwar911.enhancedglance.smartspace.glance.PermissionRequestActivity
import dev.dawnofwar911.enhancedglance.smartspace.glance.googlehome.GoogleHomeCredentials
import dev.dawnofwar911.enhancedglance.smartspace.glance.googlehome.GoogleHomeSignInActivity
import dev.dawnofwar911.enhancedglance.smartspace.glance.googlehome.GoogleHomeTimers
import dev.dawnofwar911.enhancedglance.smartspace.provider.GoogleHomeTimerProvider
import dev.dawnofwar911.enhancedglance.smartspace.provider.NextAlarmProvider
import dev.dawnofwar911.enhancedglance.smartspace.provider.OnboardingProvider
import dev.dawnofwar911.enhancedglance.smartspace.provider.SmartspaceDataSource
import dev.dawnofwar911.enhancedglance.smartspace.provider.WeatherWarningProvider
import dev.dawnofwar911.enhancedglance.widget.GlanceRenderer
import dev.dawnofwar911.enhancedglance.widget.GlanceWidgetProvider
import kotlinx.coroutines.launch

/*
 * The settings pages under the home (docs/SETTINGS.md): Cards & sources, Appearance,
 * Connections, Launcher mode, About & troubleshooting. Keys, ranges and wording are Origami's
 * (SmartspacePreferences and the Glance*Preferences screens) where it has the setting.
 */

/** The sources counted on the home ("n of m on"): every available one but the onboarding card. */
internal fun cardSources(sources: List<SmartspaceDataSource>) = sources.filter { it.isAvailable && it !is OnboardingProvider }

internal fun openUrl(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

private const val SOURCE_URL = "https://github.com/dawnofwar911/enhanced-glance"
private const val NIGHTLY_URL = "https://github.com/dawnofwar911/enhanced-glance/releases/tag/glance-nightly"

/** A switch row bound to a boolean setting. */
@Composable
private fun PrefSwitch(
    pref: GlancePrefs.Pref<Boolean>,
    prefs: Preferences,
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    SwitchPreference(
        label = label,
        checked = prefs[pref],
        onCheckedChange = { setPref(context, pref, it) },
        icon = icon,
        description = description,
        onClick = onClick,
    )
}

// ---------------------------------------------------------------------------------------------
// Cards & sources

/** Every source's switch, grouped by what it is about, with each one's own settings under it. */
@Composable
internal fun CardsPage(onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val prefs = prefsState() ?: return
    val tick = LocalResumeTick.current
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

        PreferenceGroup(heading = stringResource(R.string.settings_group_calendar_travel)) {
            PrefSwitch(GlancePrefs.calendarEvents, prefs, stringResource(R.string.smartspace_calendar_events), Icons.Rounded.Event)
            PrefSwitch(GlancePrefs.leaveBy, prefs, stringResource(R.string.smartspace_leave_by), Icons.Rounded.DirectionsCar)
            if (prefs[GlancePrefs.leaveBy]) {
                val unit = stringResource(R.string.glance_leave_by_minutes_unit)
                IntSliderPreference(
                    label = stringResource(R.string.glance_leave_by_buffer),
                    value = prefs[GlancePrefs.leaveByBufferMinutes].coerceIn(0, 45),
                    range = 0..45,
                    step = 5,
                    valueText = { "$it $unit" },
                ) { setPref(context, GlancePrefs.leaveByBufferMinutes, it) }
            }
            PrefSwitch(GlancePrefs.flights, prefs, stringResource(R.string.smartspace_flights), Icons.Rounded.Flight)
            PrefSwitch(GlancePrefs.walletPasses, prefs, stringResource(R.string.smartspace_wallet_passes), Icons.Rounded.AccountBalanceWallet)
            PrefSwitch(GlancePrefs.parcels, prefs, stringResource(R.string.smartspace_parcels), Icons.Rounded.LocalShipping)
            PrefSwitch(GlancePrefs.birthdays, prefs, stringResource(R.string.smartspace_birthdays), Icons.Rounded.Cake)
        }

        PreferenceGroup(heading = stringResource(R.string.settings_group_timers)) {
            PrefSwitch(GlancePrefs.phoneTimers, prefs, stringResource(R.string.smartspace_phone_timers), Icons.Rounded.Timer)
            val googleSignedIn by remember { GoogleHomeCredentials.get(context) }.signedIn.collectAsState()
            PrefSwitch(
                GlancePrefs.googleHomeTimers,
                prefs,
                stringResource(R.string.smartspace_google_home_timers),
                Icons.Rounded.Speaker,
                description = if (googleSignedIn) null else stringResource(R.string.settings_google_home_needs_sign_in),
            )
            if (prefs[GlancePrefs.googleHomeTimers]) LocalNetworkPermissionRow(tick)
            PrefSwitch(GlancePrefs.nextAlarm, prefs, stringResource(R.string.smartspace_next_alarm), Icons.Rounded.Alarm)
            if (prefs[GlancePrefs.nextAlarm]) {
                ListPreference(
                    label = stringResource(R.string.glance_alarm_app),
                    options = NextAlarmProvider.APPS.map { it.first to stringResource(it.second) },
                    selected = prefs[GlancePrefs.alarmApp],
                    icon = Icons.Rounded.Apps,
                ) { setPref(context, GlancePrefs.alarmApp, it) }
            }
        }

        PreferenceGroup(heading = stringResource(R.string.settings_group_sport)) {
            PrefSwitch(
                GlancePrefs.f1,
                prefs,
                stringResource(R.string.smartspace_f1),
                Icons.Rounded.SportsMotorsports,
                description = stringResource(R.string.f1_settings_description),
                onClick = { onOpen(SettingsRoutes.F1) },
            )
            PrefSwitch(
                GlancePrefs.football,
                prefs,
                stringResource(R.string.smartspace_football),
                Icons.Rounded.SportsSoccer,
                description = stringResource(R.string.glance_football_teams),
                onClick = { onOpen(SettingsRoutes.FOOTBALL) },
            )
        }

        PreferenceGroup(heading = stringResource(R.string.settings_group_media)) {
            PrefSwitch(GlancePrefs.nowPlaying, prefs, stringResource(R.string.smartspace_now_playing), Icons.Rounded.MusicNote)
            if (prefs[GlancePrefs.nowPlaying]) HouseNowPlayingRows(prefs, tick)
        }

        PreferenceGroup(heading = stringResource(R.string.settings_group_home)) {
            val octopusConfig by remember { OctopusCredentials.get(context) }.config.collectAsState()
            PrefSwitch(
                GlancePrefs.octopus,
                prefs,
                stringResource(R.string.smartspace_octopus),
                Icons.Rounded.Bolt,
                description = if (octopusConfig?.apiKey.isNullOrEmpty()) stringResource(R.string.settings_octopus_needs_key) else null,
            )
            if (prefs[GlancePrefs.octopus]) {
                SliderPreference(
                    label = stringResource(R.string.glance_octopus_cheap_threshold),
                    value = prefs[GlancePrefs.octopusCheapPence],
                    valueRange = 0f..30f,
                    step = 0.5f,
                    valueText = { "${"%.1f".format(it).removeSuffix(".0")}p" },
                    icon = Icons.Rounded.ArrowDownward,
                ) { setPref(context, GlancePrefs.octopusCheapPence, it) }
                SliderPreference(
                    label = stringResource(R.string.glance_octopus_peak_threshold),
                    value = prefs[GlancePrefs.octopusPeakPence],
                    valueRange = 15f..60f,
                    step = 1f,
                    valueText = { "${"%.0f".format(it)}p" },
                    icon = Icons.Rounded.ArrowUpward,
                ) { setPref(context, GlancePrefs.octopusPeakPence, it) }
            }
        }

        PreferenceGroup(heading = stringResource(R.string.settings_group_weather)) {
            PrefSwitch(GlancePrefs.weather, prefs, stringResource(R.string.smartspace_weather), Icons.Rounded.WbSunny)
            PrefSwitch(GlancePrefs.rain, prefs, stringResource(R.string.smartspace_rain), Icons.Rounded.Umbrella)
            PrefSwitch(GlancePrefs.weatherWarnings, prefs, stringResource(R.string.smartspace_weather_warnings), Icons.Rounded.Warning)
            if (prefs[GlancePrefs.weatherWarnings]) {
                ListPreference(
                    label = stringResource(R.string.metoffice_region),
                    options = listOf(GlanceWarnings.REGION_AUTO to stringResource(R.string.metoffice_region_auto)) +
                        GlanceWarnings.Region.values().map { it.code to stringResource(WeatherWarningProvider.regionName(it)) },
                    selected = prefs[GlancePrefs.weatherWarningRegion],
                    icon = Icons.Rounded.Map,
                ) { setPref(context, GlancePrefs.weatherWarningRegion, it) }
            }
            // Optional: rain and weather follow you while the app is closed.
            val location = remember(tick) { granted(context, Manifest.permission.ACCESS_COARSE_LOCATION) }
            val background = remember(tick) { granted(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION) }
            if (location && !background && (prefs[GlancePrefs.weather] || prefs[GlancePrefs.rain])) {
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

        PreferenceGroup(heading = stringResource(R.string.settings_group_phone)) {
            PrefSwitch(GlancePrefs.batteryStatus, prefs, stringResource(R.string.smartspace_battery_status), Icons.Rounded.BatteryFull)
            PrefSwitch(GlancePrefs.headphoneBattery, prefs, stringResource(R.string.smartspace_headphone_battery), Icons.Rounded.Headphones)
            PrefSwitch(GlancePrefs.torch, prefs, stringResource(R.string.smartspace_torch), Icons.Rounded.FlashlightOn)
            PrefSwitch(GlancePrefs.appCards, prefs, stringResource(R.string.smartspace_app_cards), Icons.Rounded.Widgets)
        }
    }
}

/** Origami's HouseNowPlayingPreferences: under the Now Playing switch. */
@Composable
private fun HouseNowPlayingRows(prefs: Preferences, tick: Int) {
    val context = LocalContext.current
    val config by remember { HomeAssistantCredentials.get(context) }.config.collectAsState()
    val haConfigured = config?.complete == true
    val include = prefs[GlancePrefs.houseNowPlaying]
    val cast = prefs[GlancePrefs.houseCast]
    PrefSwitch(
        GlancePrefs.houseNowPlaying,
        prefs,
        stringResource(R.string.glance_house_include),
        Icons.Rounded.SpeakerGroup,
        description = stringResource(R.string.glance_house_include_description),
    )
    if (!include) return
    PrefSwitch(
        GlancePrefs.houseCast,
        prefs,
        stringResource(R.string.glance_house_source_cast),
        Icons.Rounded.Cast,
        description = stringResource(R.string.glance_house_source_cast_description),
    )
    if (cast) LocalNetworkPermissionRow(tick)
    PrefSwitch(
        GlancePrefs.houseHomeAssistant,
        prefs,
        stringResource(R.string.glance_house_source_ha),
        Icons.Rounded.Home,
        description = stringResource(if (haConfigured) R.string.glance_house_source_ha_description else R.string.settings_house_needs_ha),
    )
    HouseIgnoreRow(prefs, scanCast = cast)
}

/** Android 17 asks for "Nearby devices" before an app can reach the Wi-Fi's devices; offered when missing. */
@Composable
private fun LocalNetworkPermissionRow(tick: Int) {
    if (!GoogleHomeTimerProvider.needsLocalNetworkPermission()) return
    val context = LocalContext.current
    val ok = remember(tick) { GoogleHomeTimerProvider.hasLocalNetworkPermission(context) }
    if (ok) return
    ClickablePreference(
        label = stringResource(R.string.glance_house_permission),
        icon = Icons.Rounded.Wifi,
        subtitle = stringResource(R.string.glance_house_permission_description),
    ) {
        runCatching {
            context.startActivity(
                PermissionRequestActivity.intent(context, GoogleHomeTimerProvider.PERMISSION_LOCAL_NETWORK).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}

/** Which devices at home to leave out (any Yoto is left out unless ticked off). */
@Composable
private fun HouseIgnoreRow(prefs: Preferences, scanCast: Boolean) {
    val context = LocalContext.current
    val ignored = prefs[GlancePrefs.houseIgnored]
    val allowed = prefs[GlancePrefs.houseAllowed]
    val haDiscovered by GlanceHomeAssistant.discovered.collectAsState()
    val castDiscovered by GlanceCast.discovered.collectAsState()
    val castLabel = stringResource(R.string.glance_house_source_label_cast)
    val discovered = remember(haDiscovered, castDiscovered, castLabel) {
        castDiscovered.map { (id, name) -> Triple(id, name, castLabel) } +
            haDiscovered.map { (id, name) -> Triple(id, name, id) }
    }
    LaunchedEffect(scanCast) {
        if (scanCast) runCatching { GlanceCast.scan(context) }
    }
    fun isIgnored(id: String, name: String) = id in ignored || (GlanceHomeAssistant.isYoto(id, name) && id !in allowed)
    val ignoredNames = discovered.filter { (id, name) -> isIgnored(id, name) }.map { it.second }.distinct()
    var open by remember { mutableStateOf(false) }
    ClickablePreference(
        label = stringResource(R.string.glance_house_ignore),
        icon = Icons.Rounded.VisibilityOff,
        subtitle = ignoredNames.joinToString().ifEmpty { stringResource(R.string.glance_house_ignore_none) },
    ) { open = true }
    if (open) {
        var selected by remember { mutableStateOf(discovered.filter { (id, name) -> isIgnored(id, name) }.map { it.first }.toSet()) }
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(stringResource(R.string.glance_house_ignore)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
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
                    open = false
                }) { Text(stringResource(R.string.glance_house_done)) }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Appearance

/** How the widget looks and moves, and the date and time in its header. */
@Composable
internal fun AppearancePage() {
    val context = LocalContext.current
    val prefs = prefsState() ?: return
    val tick = LocalResumeTick.current
    SettingsPage(label = stringResource(R.string.settings_appearance)) {
        PreferenceGroup(heading = stringResource(R.string.settings_group_widget)) {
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
            if (prefs[GlancePrefs.boldPlate]) {
                IntSliderPreference(
                    label = stringResource(R.string.settings_plate_opacity),
                    value = prefs[GlancePrefs.plateOpacity].coerceIn(10, 90),
                    range = 10..90,
                    step = 5,
                    valueText = { "$it%" },
                    icon = Icons.Rounded.Opacity,
                ) { setPref(context, GlancePrefs.plateOpacity, it) }
            }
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

        val stack = prefs[GlancePrefs.widgetPaging] == GlanceRenderer.PAGING_STACK
        PreferenceGroup(
            heading = stringResource(R.string.settings_group_paging),
            description = if (stack) stringResource(R.string.settings_paging_stack_note) else stringResource(R.string.settings_rotate_description),
        ) {
            ListPreference(
                label = stringResource(R.string.settings_widget_paging),
                options = listOf(
                    GlanceRenderer.PAGING_TAPS to stringResource(R.string.settings_paging_taps),
                    GlanceRenderer.PAGING_STACK to stringResource(R.string.settings_paging_stack),
                ),
                selected = prefs[GlancePrefs.widgetPaging],
                icon = Icons.Rounded.SwipeVertical,
            ) { setPref(context, GlancePrefs.widgetPaging, it) }
            // Rotation only applies to Taps paging; the setting is kept while Stack swipe is on.
            if (!stack) {
                PrefSwitch(GlancePrefs.autoRotate, prefs, stringResource(R.string.settings_rotate), Icons.Rounded.Autorenew)
                if (prefs[GlancePrefs.autoRotate]) {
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

        DateAndTimeGroup(prefs)
    }
}

/** Origami's SmartspaceDateAndTimePreferences: date, calendar, time and its format. */
@Composable
private fun DateAndTimeGroup(prefs: Preferences) {
    val context = LocalContext.current
    val showDate = prefs[GlancePrefs.showDate]
    val showTime = prefs[GlancePrefs.showTime]
    // At least one of the two stays on.
    val minimum = !showDate || !showTime
    PreferenceGroup(heading = stringResource(R.string.smartspace_date_and_time)) {
        SwitchPreference(
            label = stringResource(R.string.smartspace_date),
            checked = showDate,
            onCheckedChange = { if (it || !minimum) setPref(context, GlancePrefs.showDate, it) },
            icon = Icons.Rounded.CalendarToday,
        )
        if (showDate) {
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
        SwitchPreference(
            label = stringResource(R.string.smartspace_time),
            checked = showTime,
            onCheckedChange = { if (it || !minimum) setPref(context, GlancePrefs.showTime, it) },
            icon = Icons.Rounded.Schedule,
        )
        if (showTime) {
            ListPreference(
                label = stringResource(R.string.smartspace_time_format),
                options = listOf(
                    "system" to stringResource(R.string.smartspace_time_follow_system),
                    "12_hour_format" to stringResource(R.string.smartspace_time_12_hour_format),
                    "24_hour_format" to stringResource(R.string.smartspace_time_24_hour_format),
                ),
                selected = prefs[GlancePrefs.timeFormat],
                icon = Icons.Rounded.AccessTime,
            ) { setPref(context, GlancePrefs.timeFormat, it) }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Connections

/** The accounts the cards read: Home Assistant, Google Home and Octopus Energy. */
@Composable
internal fun ConnectionsPage() {
    SettingsPage(label = stringResource(R.string.settings_connections)) {
        PreferenceGroupDescription(stringResource(R.string.settings_connections_description))
        HomeAssistantGroup()
        GoogleHomeGroup()
        OctopusGroup()
    }
}

/** Origami's GlanceHomeAssistantPreferences: URL, token, status, forget. */
@Composable
private fun HomeAssistantGroup() {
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
    PreferenceGroup(heading = stringResource(R.string.glance_ha_heading)) {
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
        if (config != null) {
            var confirm by remember { mutableStateOf(false) }
            ClickablePreference(label = stringResource(R.string.glance_ha_forget), icon = Icons.Rounded.Delete) { confirm = true }
            if (confirm) ConfirmDialog(stringResource(R.string.glance_ha_forget_confirm), { confirm = false }) { credentials.clear() }
        }
    }
}

/** Origami's GoogleHomeSpeakerPreferences: sign in to read the speakers' timers, or sign out. */
@Composable
private fun GoogleHomeGroup() {
    val context = LocalContext.current
    val credentials = remember { GoogleHomeCredentials.get(context) }
    val signedIn by credentials.signedIn.collectAsState()
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf(false) }
    PreferenceGroup(heading = stringResource(R.string.google_home_speakers)) {
        if (signedIn) {
            ClickablePreference(
                label = stringResource(R.string.google_home_sign_out),
                icon = Icons.Rounded.NoAccounts,
                subtitle = stringResource(R.string.google_home_sign_out_description),
            ) { confirm = true }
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

/** Origami's GlanceSources2Preferences, Octopus part: API key and account (thresholds are on the Cards page). */
@Composable
private fun OctopusGroup() {
    val context = LocalContext.current
    val credentials = remember { OctopusCredentials.get(context) }
    val config by credentials.config.collectAsState()
    val notSet = stringResource(R.string.glance_octopus_not_set)
    PreferenceGroup(heading = stringResource(R.string.settings_connections_octopus)) {
        // The key is never put back in the field or shown whole.
        TextFieldPreference(
            label = stringResource(R.string.glance_octopus_api_key),
            summary = config?.apiKey?.takeIf { it.isNotEmpty() }?.let { credentials.maskedKey() } ?: notSet,
            initial = "",
            icon = Icons.Rounded.Key,
        ) {
            credentials.save(apiKey = it, account = null)
            GlanceWidgetProvider.requestRefresh(context)
        }
        TextFieldPreference(
            label = stringResource(R.string.glance_octopus_account),
            summary = config?.account.orEmpty().ifBlank { notSet },
            initial = config?.account.orEmpty(),
            icon = Icons.Rounded.Person,
        ) {
            credentials.save(apiKey = null, account = it)
            GlanceWidgetProvider.requestRefresh(context)
        }
        if (config != null) {
            var confirm by remember { mutableStateOf(false) }
            ClickablePreference(label = stringResource(R.string.glance_octopus_forget), icon = Icons.Rounded.Delete) { confirm = true }
            if (confirm) ConfirmDialog(stringResource(R.string.glance_octopus_forget_confirm), { confirm = false }) { credentials.clear() }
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
 * The version and links, the shareable debug report (logs and state), and Developer options,
 * collapsed until tapped, which hold the testing tools (the F1 replay at a chosen speed, raw status).
 */
@Composable
internal fun AboutPage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var developer by rememberSaveable { mutableStateOf(false) }
    SettingsPage(label = stringResource(R.string.settings_about)) {
        PreferenceGroup {
            ClickablePreference(
                label = stringResource(R.string.settings_about_version),
                icon = Icons.Rounded.Info,
                subtitle = BuildConfig.VERSION_NAME,
                onClick = null,
            )
            val runSetup = LocalRunSetup.current
            ClickablePreference(
                label = stringResource(R.string.setup_run_again),
                icon = Icons.Rounded.RestartAlt,
                subtitle = stringResource(R.string.setup_run_again_description),
            ) { runSetup() }
            ClickablePreference(
                label = stringResource(R.string.settings_about_source),
                icon = Icons.Rounded.Code,
                subtitle = stringResource(R.string.settings_about_source_description),
            ) { openUrl(context, SOURCE_URL) }
            ClickablePreference(
                label = stringResource(R.string.settings_about_nightly),
                icon = Icons.Rounded.Download,
                subtitle = stringResource(R.string.settings_about_nightly_description),
            ) { openUrl(context, NIGHTLY_URL) }
        }
        UpdatesGroup()
        PreferenceGroup(heading = stringResource(R.string.debug_heading)) {
            ClickablePreference(
                label = stringResource(R.string.debug_report_share),
                icon = Icons.Rounded.BugReport,
                subtitle = stringResource(R.string.debug_report_share_description),
            ) { scope.launch { GlanceDebugReport.share(context) } }
            ClickablePreference(
                label = stringResource(R.string.developer_options),
                icon = Icons.Rounded.DeveloperMode,
                subtitle = stringResource(if (developer) R.string.developer_options_hide else R.string.developer_options_show),
            ) { developer = !developer }
            if (developer) F1DeveloperRows()
        }
    }
}
