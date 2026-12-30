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
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Api
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.SportsMotorsports
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.Preferences
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import dev.dawnofwar911.enhancedglance.launcher.GlanceSmartspacer
import dev.dawnofwar911.enhancedglance.notify.GlanceNotifications
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceCardStore
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceFootballTeams
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceLocation
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceWarnings
import dev.dawnofwar911.enhancedglance.smartspace.glance.HomeAssistantCredentials
import dev.dawnofwar911.enhancedglance.smartspace.glance.LauncherVisibility
import dev.dawnofwar911.enhancedglance.smartspace.glance.OctopusCredentials
import dev.dawnofwar911.enhancedglance.smartspace.glance.PermissionRequestActivity
import dev.dawnofwar911.enhancedglance.smartspace.glance.googlehome.GoogleHomeCredentials
import dev.dawnofwar911.enhancedglance.smartspace.provider.SmartspaceProvider
import dev.dawnofwar911.enhancedglance.widget.GlanceRenderer
import dev.dawnofwar911.enhancedglance.widget.GlanceUpdater
import dev.dawnofwar911.enhancedglance.widget.GlanceWidgetProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking

/**
 * The settings (docs/SETTINGS.md), in Origami's design language: a home with a status card (what
 * still needs a permission, whether the widget is placed) over a list of categories, each its own
 * page. On the unfolded Fold the home stays on the left and the page opens on the right, as in
 * Origami. Pages slide with predictive back.
 */
class SettingsActivity : ComponentActivity() {

    /** Bumped on resume so permission rows re-read their state. */
    private val resumed = MutableStateFlow(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Origami's onboarding card goes once the settings have been opened.
        runBlocking { GlancePrefs.get(this@SettingsActivity).set(GlancePrefs.hasOpenedSettings, true) }
        setContent {
            SettingsTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                    val tick by resumed.collectAsState()
                    CompositionLocalProvider(LocalResumeTick provides tick) { SettingsRoot() }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumed.value++
        // Origami's house sources work while the home screen shows; here while the app is open too.
        LauncherVisibility.open(LauncherVisibility.Reason.APP)
        SmartspaceProvider.get(this).startLive()
        // In front, Android always gives the location: keep it for rain and weather in the background.
        runBlocking { runCatching { GlanceLocation.remember(this@SettingsActivity) } }
        GlanceWidgetProvider.requestRefresh(this)
    }

    override fun onPause() {
        LauncherVisibility.close(LauncherVisibility.Reason.APP)
        super.onPause()
    }

    companion object {
        const val EXTRA_PERMISSIONS = "permissions"
    }
}

/** Bumped on every resume, so rows that read permissions or installed apps read them again. */
internal val LocalResumeTick = compositionLocalOf { 0 }

/** The pages, by route. Sub-pages keep their parent's prefix ("api/…") so the home marks the parent. */
internal object SettingsRoutes {
    const val HOME = "home"
    const val CARDS = "cards"
    const val APPEARANCE = "appearance"
    const val F1 = "f1"
    const val FOOTBALL = "football"
    const val CONNECTIONS = "connections"
    const val API = "api"
    const val API_TRUSTED = "api/trusted"
    const val LAUNCHER = "launcher"
    const val ABOUT = "about"

    /** The top-level page a route belongs to. */
    fun topOf(route: String?): String? = route?.substringBefore('/')
}

/**
 * Origami's Preferences(): one nav graph; on a large screen (the unfolded Fold, landscape
 * tablets) two panes with the home on the left, a page always open on the right.
 */
@Composable
private fun SettingsRoot() {
    val nav = rememberNavController()
    val navHost = remember { movableContentOf { SettingsNavHost(nav) } }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val expanded = maxWidth >= 840.dp && maxHeight >= 480.dp
        CompositionLocalProvider(LocalIsExpandedScreen provides expanded) {
            if (expanded) {
                val entry by nav.currentBackStackEntryAsState()
                val current = SettingsRoutes.topOf(entry?.destination?.route)
                LaunchedEffect(current) {
                    if (current == null || current == SettingsRoutes.HOME) runCatching { nav.openTop(SettingsRoutes.CARDS) }
                }
                Row(Modifier.fillMaxSize()) {
                    Box(Modifier.width(420.dp).fillMaxHeight()) {
                        SettingsHome(selected = current) { nav.openTop(it) }
                    }
                    Box(Modifier.weight(1f).fillMaxHeight()) { navHost() }
                }
            } else {
                navHost()
            }
        }
    }
}

/** From the two-pane home: the page replaces whatever was open, so back leaves the settings. */
private fun NavHostController.openTop(route: String) {
    navigate(route) {
        popUpTo(graph.id)
        launchSingleTop = true
    }
}

@Composable
private fun SettingsNavHost(nav: NavHostController) {
    // Origami's shared-axis X: a short slide with a fade, reversed on back (and predictive back).
    NavHost(
        navController = nav,
        startDestination = SettingsRoutes.HOME,
        enterTransition = { slideInHorizontally(initialOffsetX = { it / 10 }) + fadeIn() },
        exitTransition = { slideOutHorizontally(targetOffsetX = { -it / 10 }) + fadeOut() },
        popEnterTransition = { slideInHorizontally(initialOffsetX = { -it / 10 }) + fadeIn() },
        popExitTransition = { slideOutHorizontally(targetOffsetX = { it / 10 }) + fadeOut() },
    ) {
        composable(SettingsRoutes.HOME) { SettingsHome(selected = null) { nav.navigate(it) } }
        composable(SettingsRoutes.CARDS) { TopLevel { CardsPage(onOpen = { nav.navigate(it) }) } }
        composable(SettingsRoutes.APPEARANCE) { TopLevel { AppearancePage() } }
        composable(SettingsRoutes.F1) { TopLevel { F1SettingsScreen() } }
        composable(SettingsRoutes.FOOTBALL) { TopLevel { FootballTeamsScreen() } }
        composable(SettingsRoutes.CONNECTIONS) { TopLevel { ConnectionsPage() } }
        composable(SettingsRoutes.API) { TopLevel { ApiPage(onTrustedApps = { nav.navigate(SettingsRoutes.API_TRUSTED) }) } }
        composable(SettingsRoutes.API_TRUSTED) { TrustedAppsScreen() }
        composable(SettingsRoutes.LAUNCHER) { TopLevel { LauncherPage() } }
        composable(SettingsRoutes.ABOUT) { TopLevel { AboutPage() } }
    }
}

/** A top-level page: in two-pane mode it has no back arrow (the home is beside it). */
@Composable
private fun TopLevel(page: @Composable () -> Unit) {
    CompositionLocalProvider(LocalHideBackArrow provides LocalIsExpandedScreen.current) { page() }
}

@Composable
internal fun prefsState(): Preferences? {
    val context = LocalContext.current
    val flow = remember { GlancePrefs.get(context).data }
    return flow.collectAsState(initial = null).value
}

internal fun <T> setPref(context: Context, pref: GlancePrefs.Pref<T>, value: T) {
    runBlocking { GlancePrefs.get(context).set(pref, value) }
    GlanceWidgetProvider.requestRefresh(context)
}

internal fun granted(context: Context, permission: String) =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

internal fun pinWidget(context: Context) {
    val manager = context.getSystemService(AppWidgetManager::class.java) ?: return
    if (manager.isRequestPinAppWidgetSupported) {
        manager.requestPinAppWidget(ComponentName(context, GlanceWidgetProvider::class.java), null, null)
    }
}

/** The tallest size of each placed Enhanced Glance widget, in dp. */
internal fun widgetHeights(context: Context): List<Float> {
    val manager = context.getSystemService(AppWidgetManager::class.java) ?: return emptyList()
    val ids = runCatching { manager.getAppWidgetIds(ComponentName(context, GlanceWidgetProvider::class.java)) }.getOrNull() ?: IntArray(0)
    return ids.map { id -> runCatching { GlanceUpdater.sizesOf(manager, id) }.getOrNull()?.maxOfOrNull { it.height } ?: 0f }
}

/**
 * The settings home (Origami's PreferencesDashboard): the status card, then the categories with
 * a summary of each. [selected] marks the open page in two-pane mode.
 */
@Composable
private fun SettingsHome(selected: String?, onNavigate: (String) -> Unit) {
    val context = LocalContext.current
    val prefs = prefsState() ?: return
    val tick = LocalResumeTick.current
    SettingsPage(label = stringResource(R.string.app_name), backArrowVisible = false) {
        StatusCard(prefs, tick)

        val sources = remember { SmartspaceProvider.get(context).dataSources }
        val (on, total) = SettingsStatus.sourcesOn(cardSources(sources).map { prefs[it.enabledPref] })
        val teams = GlanceFootballTeams.decode(prefs[GlancePrefs.footballTeams], prefs[GlancePrefs.footballTeamId], prefs[GlancePrefs.footballLeague])
        val ha by remember { HomeAssistantCredentials.get(context) }.config.collectAsState()
        val google by remember { GoogleHomeCredentials.get(context) }.signedIn.collectAsState()
        val octopus by remember { OctopusCredentials.get(context) }.config.collectAsState()
        val smartspacer = remember(tick) { GlanceSmartspacer.isInstalled(context) }

        PreferenceGroup {
            PreferenceCategory(
                label = stringResource(R.string.settings_cards),
                icon = Icons.Rounded.Dashboard,
                description = stringResource(R.string.settings_cards_summary, on, total),
                isSelected = selected == SettingsRoutes.CARDS,
            ) { onNavigate(SettingsRoutes.CARDS) }
            PreferenceCategory(
                label = stringResource(R.string.settings_appearance),
                icon = Icons.Rounded.Palette,
                description = appearanceSummary(prefs),
                isSelected = selected == SettingsRoutes.APPEARANCE,
            ) { onNavigate(SettingsRoutes.APPEARANCE) }
            PreferenceCategory(
                label = stringResource(R.string.settings_f1),
                icon = Icons.Rounded.SportsMotorsports,
                description = f1Summary(prefs),
                isSelected = selected == SettingsRoutes.F1,
            ) { onNavigate(SettingsRoutes.F1) }
            PreferenceCategory(
                label = stringResource(R.string.settings_football),
                icon = Icons.Rounded.SportsSoccer,
                description = when {
                    !prefs[GlancePrefs.football] -> stringResource(R.string.settings_off)
                    teams.isEmpty() -> stringResource(R.string.settings_football_summary_none)
                    else -> teams.joinToString(", ") { it.label }
                },
                isSelected = selected == SettingsRoutes.FOOTBALL,
            ) { onNavigate(SettingsRoutes.FOOTBALL) }
        }
        PreferenceGroup {
            val connected = listOfNotNull(
                stringResource(R.string.settings_connections_ha).takeIf { ha?.complete == true },
                stringResource(R.string.settings_connections_google_home).takeIf { google },
                stringResource(R.string.settings_connections_octopus).takeIf { !octopus?.apiKey.isNullOrEmpty() },
            )
            PreferenceCategory(
                label = stringResource(R.string.settings_connections),
                icon = Icons.Rounded.Hub,
                description = if (connected.isEmpty()) {
                    stringResource(R.string.settings_connections_none)
                } else {
                    stringResource(R.string.settings_connections_connected, connected.joinToString(", "))
                },
                isSelected = selected == SettingsRoutes.CONNECTIONS,
            ) { onNavigate(SettingsRoutes.CONNECTIONS) }
            PreferenceCategory(
                label = stringResource(R.string.settings_cards_api),
                icon = Icons.Rounded.Api,
                description = stringResource(R.string.settings_cards_api_summary),
                isSelected = selected == SettingsRoutes.API,
            ) { onNavigate(SettingsRoutes.API) }
            PreferenceCategory(
                label = stringResource(R.string.settings_launcher),
                icon = Icons.Rounded.Widgets,
                description = stringResource(if (smartspacer) R.string.settings_launcher_installed else R.string.settings_launcher_summary),
                isSelected = selected == SettingsRoutes.LAUNCHER,
            ) { onNavigate(SettingsRoutes.LAUNCHER) }
            PreferenceCategory(
                label = stringResource(R.string.settings_about),
                icon = Icons.Rounded.Info,
                description = BuildConfig.VERSION_NAME,
                isSelected = selected == SettingsRoutes.ABOUT,
            ) { onNavigate(SettingsRoutes.ABOUT) }
        }
    }
}

@Composable
private fun appearanceSummary(prefs: Preferences): String {
    val paging = if (prefs[GlancePrefs.widgetPaging] == GlanceRenderer.PAGING_STACK) {
        stringResource(R.string.settings_paging_stack)
    } else if (prefs[GlancePrefs.autoRotate]) {
        stringResource(R.string.settings_appearance_summary_rotate, prefs[GlancePrefs.rotateSeconds].coerceIn(3, 30))
    } else {
        stringResource(R.string.settings_paging_taps)
    }
    val plate = stringResource(if (prefs[GlancePrefs.boldPlate]) R.string.settings_appearance_summary_plate else R.string.settings_appearance_summary_no_plate)
    return "$paging · $plate"
}

@Composable
private fun f1Summary(prefs: Preferences): String {
    if (!prefs[GlancePrefs.f1]) return stringResource(R.string.settings_off)
    val followed = prefs[GlancePrefs.f1FollowDrivers].sorted() + prefs[GlancePrefs.f1FollowTeams].sorted()
    return if (followed.isEmpty()) stringResource(R.string.settings_f1_summary_on) else followed.joinToString(", ")
}

/**
 * The status card: one row per missing permission that a source which is on needs, each with
 * Allow; then the widget (Add when none is placed, otherwise how many and how tall).
 */
@Composable
private fun StatusCard(prefs: Preferences, tick: Int) {
    val context = LocalContext.current
    val issues = remember(tick, prefs) {
        SettingsStatus.issues(
            SettingsStatus.Needs(
                notificationsGranted = GlanceNotifications.isAccessGranted(context),
                notificationsUsed = prefs[GlancePrefs.nowPlaying] || prefs[GlancePrefs.phoneTimers] ||
                    prefs[GlancePrefs.walletPasses] || prefs[GlancePrefs.parcels] || prefs[GlancePrefs.flights],
                calendarGranted = granted(context, Manifest.permission.READ_CALENDAR),
                calendarUsed = prefs[GlancePrefs.calendarEvents] || prefs[GlancePrefs.leaveBy],
                locationGranted = granted(context, Manifest.permission.ACCESS_COARSE_LOCATION),
                locationUsed = prefs[GlancePrefs.weather] || prefs[GlancePrefs.rain] ||
                    (prefs[GlancePrefs.weatherWarnings] && prefs[GlancePrefs.weatherWarningRegion] == GlanceWarnings.REGION_AUTO),
                contactsGranted = granted(context, Manifest.permission.READ_CONTACTS),
                birthdaysOn = prefs[GlancePrefs.birthdays],
                nearbyGranted = granted(context, Manifest.permission.BLUETOOTH_CONNECT),
                headphonesOn = prefs[GlancePrefs.headphoneBattery],
            ),
        )
    }
    val heights = remember(tick) { widgetHeights(context) }
    val height = SettingsStatus.height(heights, GlanceRenderer.BOLD_MIN_HEIGHT_DP)
    PreferenceGroup(heading = if (issues.isNotEmpty()) stringResource(R.string.settings_status_needs) else null) {
        issues.forEach { issue -> IssueRow(issue) }
        if (height == SettingsStatus.Height.NONE) {
            ClickablePreference(
                label = stringResource(R.string.settings_status_no_widget),
                icon = Icons.Rounded.Widgets,
                subtitle = stringResource(R.string.settings_status_no_widget_description),
                endWidget = {
                    FilledTonalButton(onClick = { pinWidget(context) }) { Text(stringResource(R.string.settings_status_add)) }
                },
            ) { pinWidget(context) }
        } else {
            val size = stringResource(
                when (height) {
                    SettingsStatus.Height.TWO_ROW -> R.string.settings_status_two_row
                    SettingsStatus.Height.MIXED -> R.string.settings_status_mixed
                    else -> R.string.settings_status_one_row
                },
            )
            ClickablePreference(
                label = stringResource(if (issues.isEmpty()) R.string.settings_status_all_set else R.string.widget_name),
                icon = Icons.Rounded.CheckCircle,
                subtitle = pluralStringResource(R.plurals.settings_status_widgets, heights.size, heights.size, size),
                onClick = null,
            )
        }
    }
}

@Composable
private fun IssueRow(issue: SettingsStatus.Issue) {
    val context = LocalContext.current
    val (title, description, icon) = when (issue) {
        SettingsStatus.Issue.NOTIFICATIONS -> Triple(
            stringResource(R.string.title_missing_notification_access),
            stringResource(R.string.settings_status_notifications_description),
            Icons.Rounded.Notifications,
        )
        SettingsStatus.Issue.CALENDAR -> Triple(
            stringResource(R.string.smartspace_calendar_permission_title),
            stringResource(R.string.settings_permission_calendar),
            Icons.Rounded.CalendarToday,
        )
        SettingsStatus.Issue.LOCATION -> Triple(
            stringResource(R.string.settings_permission_location_title),
            stringResource(R.string.settings_permission_location),
            Icons.Rounded.LocationOn,
        )
        SettingsStatus.Issue.CONTACTS -> Triple(
            stringResource(R.string.settings_permission_contacts_title),
            stringResource(R.string.settings_permission_contacts),
            Icons.Rounded.Contacts,
        )
        SettingsStatus.Issue.NEARBY -> Triple(
            stringResource(R.string.settings_permission_nearby_title),
            stringResource(R.string.settings_permission_nearby),
            Icons.Rounded.Headphones,
        )
    }
    val fix = {
        runCatching {
            when (issue) {
                SettingsStatus.Issue.NOTIFICATIONS -> context.startActivity(GlanceNotifications.accessIntent(context))
                SettingsStatus.Issue.CALENDAR -> context.startActivity(PermissionRequestActivity.intent(context, Manifest.permission.READ_CALENDAR))
                SettingsStatus.Issue.LOCATION -> context.startActivity(PermissionRequestActivity.intent(context, Manifest.permission.ACCESS_COARSE_LOCATION))
                SettingsStatus.Issue.CONTACTS -> context.startActivity(PermissionRequestActivity.intent(context, Manifest.permission.READ_CONTACTS))
                SettingsStatus.Issue.NEARBY -> context.startActivity(PermissionRequestActivity.intent(context, Manifest.permission.BLUETOOTH_CONNECT))
            }
        }
        Unit
    }
    ClickablePreference(
        label = title,
        icon = icon,
        subtitle = description,
        endWidget = { FilledTonalButton(onClick = fix) { Text(stringResource(R.string.settings_permission_allow)) } },
        onClick = fix,
    )
}
