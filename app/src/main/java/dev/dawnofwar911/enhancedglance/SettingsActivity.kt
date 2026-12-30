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
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.Preferences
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
import dev.dawnofwar911.enhancedglance.update.AppUpdater
import dev.dawnofwar911.enhancedglance.update.UpdateLinks
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking

/**
 * The settings (docs/SETTINGS.md), in Origami's design language: a home with a status card (what
 * still needs a permission, whether the widget is placed) over a list of categories, each its own
 * page. On the unfolded Fold the home stays on the left and the page opens on the right, as in
 * Origami. Pages move with Material's shared axis X and follow predictive back, as in Enhanced Feed.
 */
class SettingsActivity : ComponentActivity() {

    /** Bumped on resume so permission rows re-read their state. */
    private val resumed = MutableStateFlow(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Origami's onboarding card goes once the settings have been opened.
        runBlocking { GlancePrefs.get(this@SettingsActivity).set(GlancePrefs.hasOpenedSettings, true) }
        // The update notification opens About and downloads and installs the new build.
        val startRoute = intent?.getStringExtra(EXTRA_ROUTE)?.takeIf { it == SettingsRoutes.ABOUT }
        if (savedInstanceState == null && intent?.getBooleanExtra(UpdateLinks.EXTRA_INSTALL_UPDATE, false) == true) {
            AppUpdater.get(this).downloadAndInstall()
        }
        setContent {
            SettingsTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                    val tick by resumed.collectAsState()
                    CompositionLocalProvider(LocalResumeTick provides tick) { SettingsRoot(onExit = ::finish, initialRoute = startRoute) }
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

        /** Opens this page instead of the home (only About, for the update notification). */
        const val EXTRA_ROUTE = "route"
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
 * Origami's Preferences(), navigated the way Enhanced Feed's settings are (so both apps feel the
 * same): an own back stack shown through AnimatedContent with Material's shared-axis X, and
 * in-app predictive back (the page shrinks to 90% with rounded corners and moves toward the
 * swipe edge while you drag; letting go goes back, cancelling springs back). On a large screen
 * (the unfolded Fold, landscape tablets) two panes, the home on the left and a page always open
 * on the right; predictive back then moves only the right pane.
 */
@Composable
private fun SettingsRoot(onExit: () -> Unit, initialRoute: String? = null) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val twoPane = maxWidth >= 840.dp && maxHeight >= 480.dp
        var stack by rememberSaveable(stateSaver = stackSaver) {
            mutableStateOf(initialRoute?.let { SettingsStack.openTop(SettingsStack.INITIAL, it) } ?: SettingsStack.INITIAL)
        }
        // Two panes always show the home on the left, so the right shows a page from the start.
        LaunchedEffect(twoPane, stack) {
            if (twoPane && stack == SettingsStack.INITIAL) stack = SettingsStack.openTop(stack, SettingsRoutes.CARDS)
        }
        var forward by remember { mutableStateOf(true) }
        val scope = rememberCoroutineScope()
        val backProgress = remember { Animatable(0f) }
        var swipeEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }
        // Each page keeps its scroll and collapsed title while a page is open on top of it (as the
        // NavHost did); a page that is left behind starts at the top next time.
        val pageStates = rememberSaveableStateHolder()

        fun go(next: List<String>, isForward: Boolean) {
            (stack - next.toSet()).forEach { pageStates.removeState(it) }
            forward = isForward
            stack = next
        }
        val nav = remember {
            SettingsNav(
                open = { go(SettingsStack.push(stack, it), true) },
                openTop = { go(SettingsStack.openTop(stack, it), true) },
            )
        }
        val canGoBack = SettingsStack.pop(stack, twoPane) != null

        PredictiveBackHandler(enabled = canGoBack) { events ->
            try {
                events.collect { e ->
                    swipeEdge = e.swipeEdge
                    backProgress.snapTo(e.progress)
                }
                SettingsStack.pop(stack, twoPane)?.let { go(it, false) } ?: onExit()
                backProgress.snapTo(0f)
            } catch (e: CancellationException) {
                scope.launch { backProgress.animateTo(0f, spring()) }
                throw e
            }
        }

        CompositionLocalProvider(LocalIsExpandedScreen provides twoPane) {
            // An opaque floor under the pages: nothing ever shows through a page mid-transition.
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainer) {
                if (twoPane) {
                    val shown = SettingsStack.detail(stack)
                    Row(Modifier.fillMaxSize()) {
                        Box(Modifier.width(420.dp).fillMaxHeight()) {
                            SettingsHome(selected = SettingsRoutes.topOf(shown)) { nav.openTop(it) }
                        }
                        Box(Modifier.weight(1f).fillMaxHeight()) {
                            Pages(shown, forward, backProgress.value, swipeEdge, nav, pageStates)
                        }
                    }
                } else {
                    Pages(stack.last(), forward, backProgress.value, swipeEdge, nav, pageStates)
                }
            }
        }
    }
}

/** Moves between pages: [open] from inside a page, [openTop] for a category on the home. */
private class SettingsNav(val open: (String) -> Unit, val openTop: (String) -> Unit)

private val stackSaver = Saver<List<String>, String>(
    save = { SettingsStack.save(it) },
    restore = { SettingsStack.restore(it) },
)

/** Enhanced Feed's Pages(): the shared-axis switch, plus the predictive-back shrink of the open page. */
@Composable
private fun Pages(
    route: String,
    forward: Boolean,
    progress: Float,
    edge: Int,
    nav: SettingsNav,
    states: SaveableStateHolder,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val slide = with(LocalDensity.current) { 30.dp.roundToPx() }
    val shift = with(LocalDensity.current) { 24.dp.toPx() }
    AnimatedContent(
        targetState = route,
        transitionSpec = { sharedAxisX(forward = forward != rtl, slide) },
        label = "settings page",
    ) { page ->
        // Predictive back: the page shrinks to 90% and slides toward the edge the swipe started from.
        val p = if (page == route) progress else 0f
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val scale = 1f - 0.1f * p
                    scaleX = scale
                    scaleY = scale
                    translationX = (if (edge == BackEventCompat.EDGE_LEFT) 1f else -1f) * shift * p
                }
                .clip(RoundedCornerShape((28 * p).dp)),
        ) {
            // Every page is drawn on an opaque surface, so two pages never show through each other.
            Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                states.SaveableStateProvider(page) { SettingsPageFor(page, nav) }
            }
        }
    }
}

/**
 * Material's shared axis X (Origami's materialSharedAxisXIn/Out, as in Enhanced Feed): slide 30 dp
 * over 300 ms while fading through, the old page gone in the first 90 ms before the new one fades
 * in, so the two pages' text never overlaps.
 */
private fun sharedAxisX(forward: Boolean, slide: Int): ContentTransform {
    val sign = if (forward) 1 else -1
    return (slideInHorizontally(tween(300)) { sign * slide } + fadeIn(tween(210, delayMillis = 90)))
        .togetherWith(slideOutHorizontally(tween(300)) { -sign * slide } + fadeOut(tween(90)))
}

@Composable
private fun SettingsPageFor(route: String, nav: SettingsNav) {
    when (route) {
        SettingsRoutes.HOME -> SettingsHome(selected = null) { nav.openTop(it) }
        SettingsRoutes.CARDS -> TopLevel { CardsPage(onOpen = { nav.open(it) }) }
        SettingsRoutes.APPEARANCE -> TopLevel { AppearancePage() }
        SettingsRoutes.F1 -> TopLevel { F1SettingsScreen() }
        SettingsRoutes.FOOTBALL -> TopLevel { FootballTeamsScreen() }
        SettingsRoutes.CONNECTIONS -> TopLevel { ConnectionsPage() }
        SettingsRoutes.API -> TopLevel { ApiPage(onTrustedApps = { nav.open(SettingsRoutes.API_TRUSTED) }) }
        SettingsRoutes.API_TRUSTED -> TrustedAppsScreen()
        SettingsRoutes.LAUNCHER -> TopLevel { LauncherPage() }
        SettingsRoutes.ABOUT -> TopLevel { AboutPage() }
        else -> SettingsHome(selected = null) { nav.openTop(it) }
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
