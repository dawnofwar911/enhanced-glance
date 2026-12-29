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
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.dawnofwar911.enhancedglance.launcher.GlanceHostTrust
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.Preferences
import dev.dawnofwar911.enhancedglance.launcher.GlanceSmartspacer
import dev.dawnofwar911.enhancedglance.notify.GlanceNotifications
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceApi
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceCardStore
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceFootballTeams
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceLocation
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceNet
import dev.dawnofwar911.enhancedglance.smartspace.glance.LauncherVisibility
import dev.dawnofwar911.enhancedglance.smartspace.glance.PermissionRequestActivity
import dev.dawnofwar911.enhancedglance.smartspace.provider.NextAlarmProvider
import dev.dawnofwar911.enhancedglance.smartspace.provider.NowPlayingProvider
import dev.dawnofwar911.enhancedglance.smartspace.provider.SmartspaceProvider
import dev.dawnofwar911.enhancedglance.widget.GlanceRenderer
import dev.dawnofwar911.enhancedglance.widget.GlanceSwipeRenderer
import dev.dawnofwar911.enhancedglance.widget.GlanceSwipeWidgetProvider
import dev.dawnofwar911.enhancedglance.widget.GlanceUpdater
import dev.dawnofwar911.enhancedglance.widget.GlanceWidgetProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * At a Glance settings, mirroring Origami's (SmartspacePreferences / LawnchairSmartspaceSettings)
 * for the sources ported so far, plus what a widget needs: permissions, rotation, text colour.
 */
class SettingsActivity : ComponentActivity() {

    /** Bumped on resume so permission rows re-read their state. */
    private val resumed = MutableStateFlow(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Origami's onboarding card goes once the settings have been opened.
        runBlocking { GlancePrefs.get(this@SettingsActivity).set(GlancePrefs.hasOpenedSettings, true) }
        setContent {
            val ctx = LocalContext.current
            val scheme = if (isSystemInDarkTheme()) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
            MaterialTheme(colorScheme = scheme) {
                Surface(Modifier.fillMaxSize()) {
                    val tick by resumed.collectAsState()
                    var page by remember { mutableStateOf(Page.MAIN) }
                    BackHandler(enabled = page != Page.MAIN) { page = Page.MAIN }
                    HostKeyRequestDialog()
                    when (page) {
                        Page.MAIN -> MainScreen(tick, onPinWidget = ::pinWidget, onFootballTeams = { page = Page.FOOTBALL })
                        Page.FOOTBALL -> FootballTeamsScreen()
                    }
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

    private fun pinWidget() {
        val manager = getSystemService(AppWidgetManager::class.java) ?: return
        if (manager.isRequestPinAppWidgetSupported) {
            manager.requestPinAppWidget(ComponentName(this, GlanceWidgetProvider::class.java), null, null)
        }
    }

    private enum class Page { MAIN, FOOTBALL }

    companion object {
        const val EXTRA_PERMISSIONS = "permissions"
    }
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

@Composable
private fun MainScreen(tick: Int, onPinWidget: () -> Unit, onFootballTeams: () -> Unit) {
    val context = LocalContext.current
    val prefs = prefsState() ?: return
    val sources = remember { SmartspaceProvider.get(context).dataSources }
    Column(
        Modifier
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 16.dp),
    ) {
        Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
            Text(stringResource(R.string.settings_intro))
            Button(onClick = onPinWidget) { Text(stringResource(R.string.settings_add_widget)) }
        }

        PermissionsSection(tick, headphones = prefs[GlancePrefs.headphoneBattery], birthdays = prefs[GlancePrefs.birthdays])

        Heading(stringResource(R.string.what_to_show))
        sources.filter { it.isAvailable }.forEach { source ->
            SwitchRow(stringResource(source.providerName), checked = prefs[source.enabledPref]) {
                setPref(context, source.enabledPref, it)
            }
            if (source is NextAlarmProvider && prefs[GlancePrefs.nextAlarm]) AlarmAppRow(prefs)
            if (source is NowPlayingProvider && prefs[GlancePrefs.nowPlaying]) HouseNowPlayingSection(prefs, tick)
            if (source.enabledPref === GlancePrefs.football && prefs[GlancePrefs.football]) {
                val teams = GlanceFootballTeams.decode(
                    prefs[GlancePrefs.footballTeams],
                    prefs[GlancePrefs.footballTeamId],
                    prefs[GlancePrefs.footballLeague],
                )
                ClickRow(
                    stringResource(R.string.glance_football_teams),
                    teams.joinToString(", ") { it.label }.ifEmpty { stringResource(R.string.glance_football_teams_none) },
                    onClick = onFootballTeams,
                )
            }
        }
        SwitchRow(
            stringResource(R.string.smartspace_single_line),
            stringResource(R.string.smartspace_single_line_description),
            checked = prefs[GlancePrefs.singleLine],
        ) { setPref(context, GlancePrefs.singleLine, it) }

        GoogleHomeSection()
        HomeAssistantSection() // Fold: Home Assistant URL + token (house Now Playing)
        PreviewSection(prefs) // Fold: sample of every source for two minutes
        Sources2Section(prefs) // Fold: Octopus Energy key, Met Office region
        LeaveBySection(prefs) // Fold: leave-by buffer and travel mode
        DateAndTimeSection(prefs)
        LookSection(prefs, tick)
        LauncherSection(tick)
        ApiSection()
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun PermissionsSection(@Suppress("UNUSED_PARAMETER") tick: Int, headphones: Boolean, birthdays: Boolean) {
    val context = LocalContext.current
    fun granted(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    val calendar = granted(Manifest.permission.READ_CALENDAR)
    val location = granted(Manifest.permission.ACCESS_COARSE_LOCATION)
    val background = granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
    val notifications = GlanceNotifications.isAccessGranted(context)
    Heading(stringResource(R.string.settings_permissions))
    // Origami reads the launcher's notification listener; here the app has its own.
    ListItem(
        headlineContent = { Text(stringResource(R.string.title_missing_notification_access)) },
        supportingContent = {
            Text(
                if (notifications) {
                    stringResource(R.string.settings_permission_granted)
                } else {
                    stringResource(R.string.settings_permission_notifications)
                },
            )
        },
        trailingContent = {
            if (!notifications) {
                FilledTonalButton(onClick = { runCatching { context.startActivity(GlanceNotifications.accessIntent(context)) } }) {
                    Text(stringResource(R.string.settings_permission_allow))
                }
            }
        },
    )
    PermissionRow(
        stringResource(R.string.smartspace_calendar_permission_title),
        stringResource(R.string.settings_permission_calendar),
        calendar,
        Manifest.permission.READ_CALENDAR,
    )
    PermissionRow(
        stringResource(R.string.settings_permission_location_title),
        stringResource(R.string.settings_permission_location),
        location,
        Manifest.permission.ACCESS_COARSE_LOCATION,
    )
    if (birthdays) {
        PermissionRow(
            stringResource(R.string.settings_permission_contacts_title),
            stringResource(R.string.settings_permission_contacts),
            granted(Manifest.permission.READ_CONTACTS),
            Manifest.permission.READ_CONTACTS,
        )
    }
    if (headphones) {
        PermissionRow(
            stringResource(R.string.settings_permission_nearby_title),
            stringResource(R.string.settings_permission_nearby),
            granted(Manifest.permission.BLUETOOTH_CONNECT),
            Manifest.permission.BLUETOOTH_CONNECT,
        )
    }
    if (location) {
        PermissionRow(
            stringResource(R.string.settings_permission_background_title),
            stringResource(R.string.settings_permission_background),
            background,
            Manifest.permission.ACCESS_BACKGROUND_LOCATION,
        )
    }
}

@Composable
private fun PermissionRow(title: String, description: String, granted: Boolean, permission: String) {
    val context = LocalContext.current
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(if (granted) stringResource(R.string.settings_permission_granted) else description) },
        trailingContent = {
            if (!granted) {
                FilledTonalButton(onClick = { context.startActivity(PermissionRequestActivity.intent(context, permission)) }) {
                    Text(stringResource(R.string.settings_permission_allow))
                }
            }
        },
    )
}

@Composable
private fun AlarmAppRow(prefs: Preferences) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    val current = prefs[GlancePrefs.alarmApp]
    val label = NextAlarmProvider.APPS.firstOrNull { it.first == current }?.second ?: R.string.glance_alarm_app_any
    ClickRow(stringResource(R.string.glance_alarm_app), stringResource(label), indent = true) { open = true }
    if (open) {
        ChoiceDialog(
            title = stringResource(R.string.glance_alarm_app),
            options = NextAlarmProvider.APPS.map { it.first to stringResource(it.second) },
            selected = current,
            onDismiss = { open = false },
        ) {
            setPref(context, GlancePrefs.alarmApp, it)
            open = false
        }
    }
}

@Composable
private fun LookSection(prefs: Preferences, tick: Int) {
    val context = LocalContext.current
    Heading(stringResource(R.string.settings_look))
    SwitchRow(
        stringResource(R.string.glance_bold_plate),
        stringResource(R.string.glance_bold_plate_description),
        checked = prefs[GlancePrefs.boldPlate],
    ) { setPref(context, GlancePrefs.boldPlate, it) }
    // The plate (2-row) is the same in every paging mode, Stack swipe included.
    if (prefs[GlancePrefs.boldPlate]) {
        SliderRow(
            stringResource(R.string.settings_plate_opacity),
            prefs[GlancePrefs.plateOpacity],
            10..90,
            { "$it%" },
        ) { setPref(context, GlancePrefs.plateOpacity, it) }
    }
    SwitchRow(
        stringResource(R.string.settings_rotate),
        stringResource(R.string.settings_rotate_description),
        checked = prefs[GlancePrefs.autoRotate],
    ) { setPref(context, GlancePrefs.autoRotate, it) }
    if (prefs[GlancePrefs.autoRotate]) {
        SliderRow(
            stringResource(R.string.settings_rotate_interval),
            prefs[GlancePrefs.rotateSeconds].coerceIn(3, 30),
            3..30,
            { context.getString(R.string.settings_rotate_seconds, it) },
        ) { setPref(context, GlancePrefs.rotateSeconds, it) }
    }
    WidgetPagingRows(prefs)
    HomeWidgetsRow(prefs, tick)
    var colourOpen by remember { mutableStateOf(false) }
    val colours = listOf(
        "auto" to stringResource(R.string.settings_text_auto),
        "light" to stringResource(R.string.settings_text_light),
        "dark" to stringResource(R.string.settings_text_dark),
    )
    val colour = prefs[GlancePrefs.textColor]
    ClickRow(stringResource(R.string.settings_text_colour), colours.firstOrNull { it.first == colour }?.second ?: colours[0].second) {
        colourOpen = true
    }
    if (colourOpen) {
        ChoiceDialog(stringResource(R.string.settings_text_colour), colours, colour, { colourOpen = false }) {
            setPref(context, GlancePrefs.textColor, it)
            colourOpen = false
        }
    }
}

/** Origami's GlanceApiPreferences, without the setup guide and copied examples. */
/** Launcher mode: Smartspacer setup, and a note on launchers that read the native API. */
/**
 * Widget paging (Taps, the default, or Stack swipe) and the swipe test widget with its engine
 * diagnostic (docs/PLAN.md, Rendering).
 */
@Composable
private fun WidgetPagingRows(prefs: Preferences) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    val options = listOf(
        GlanceRenderer.PAGING_TAPS to stringResource(R.string.settings_paging_taps),
        GlanceRenderer.PAGING_STACK to stringResource(R.string.settings_paging_stack),
    )
    val paging = prefs[GlancePrefs.widgetPaging]
    ClickRow(
        stringResource(R.string.settings_widget_paging),
        options.firstOrNull { it.first == paging }?.second ?: options[0].second,
    ) { open = true }
    if (open) {
        ChoiceDialog(stringResource(R.string.settings_widget_paging), options, paging, { open = false }) {
            setPref(context, GlancePrefs.widgetPaging, it)
            open = false
        }
    }
    if (paging == GlanceRenderer.PAGING_STACK) {
        Text(
            stringResource(R.string.settings_paging_stack_note),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
    }
    // Swipe test: which engine this device gets, and why (support() is cheap: an SDK check and one parcel).
    val support = remember { GlanceSwipeRenderer.support() }
    val engine = if (support.engine == GlanceSwipeRenderer.Engine.REMOTE_COMPOSE) {
        stringResource(R.string.settings_swipe_engine_rc)
    } else {
        stringResource(R.string.settings_swipe_engine_fallback)
    }
    val detail = listOfNotNull(support.detail, GlanceSwipeRenderer.lastError?.let { "last render: $it" }).joinToString("\n")
    ClickRow(stringResource(R.string.settings_swipe_test_add), stringResource(R.string.settings_swipe_engine, engine) + "\n" + detail) {
        val manager = context.getSystemService(AppWidgetManager::class.java)
        if (manager?.isRequestPinAppWidgetSupported == true) {
            manager.requestPinAppWidget(ComponentName(context, GlanceSwipeWidgetProvider::class.java), null, null)
        }
    }
    // Swipe test: which way it pages. Up-down by default, as the home screen takes sideways drags.
    var directionOpen by remember { mutableStateOf(false) }
    val directions = listOf(
        GlanceSwipeRenderer.DIRECTION_VERTICAL to stringResource(R.string.settings_swipe_direction_vertical),
        GlanceSwipeRenderer.DIRECTION_HORIZONTAL to stringResource(R.string.settings_swipe_direction_horizontal),
    )
    val direction = prefs[GlancePrefs.swipeDirection]
    ClickRow(
        stringResource(R.string.settings_swipe_direction),
        directions.firstOrNull { it.first == direction }?.second ?: directions[0].second,
    ) { directionOpen = true }
    if (directionOpen) {
        ChoiceDialog(stringResource(R.string.settings_swipe_direction), directions, direction, { directionOpen = false }) {
            setPref(context, GlancePrefs.swipeDirection, it)
            directionOpen = false
        }
    }
    if (direction == GlanceSwipeRenderer.DIRECTION_HORIZONTAL) {
        Text(
            stringResource(R.string.settings_swipe_direction_horizontal_note),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
    }
}

/**
 * "Widgets on your home screen": every Enhanced Glance widget the launcher has, by id, with the
 * mode it is drawn in, so the normal widget and the swipe test can be told apart (they look the
 * same at rest). Read again on every resume ([tick]) and when a setting changes.
 */
@Composable
private fun HomeWidgetsRow(prefs: Preferences, tick: Int) {
    val context = LocalContext.current
    val lines = remember(tick, prefs) { homeWidgetLines(context, prefs) }
    ClickRow(
        stringResource(R.string.settings_home_widgets),
        if (lines.isEmpty()) stringResource(R.string.settings_home_widgets_none) else lines.joinToString("\n"),
    ) {}
}

private fun homeWidgetLines(context: Context, prefs: Preferences): List<String> {
    val manager = context.getSystemService(AppWidgetManager::class.java) ?: return emptyList()
    fun ids(provider: Class<*>): IntArray = runCatching {
        manager.getAppWidgetIds(ComponentName(context, provider))
    }.getOrNull() ?: IntArray(0)
    fun rows(id: Int): String {
        val height = runCatching { GlanceUpdater.sizesOf(manager, id) }.getOrNull()?.maxOfOrNull { it.height } ?: 0f
        return context.getString(
            if (height >= GlanceRenderer.BOLD_MIN_HEIGHT_DP) R.string.settings_home_widgets_two_row else R.string.settings_home_widgets_one_row,
        )
    }
    val mainMode = when {
        prefs[GlancePrefs.widgetPaging] == GlanceRenderer.PAGING_STACK -> context.getString(R.string.settings_paging_stack)
        prefs[GlancePrefs.autoRotate] -> context.getString(R.string.settings_home_widgets_rotate, prefs[GlancePrefs.rotateSeconds].coerceIn(3, 30))
        else -> context.getString(R.string.settings_paging_taps)
    }
    val swipeMode = if (GlanceSwipeRenderer.support().engine == GlanceSwipeRenderer.Engine.REMOTE_COMPOSE) {
        context.getString(
            if (prefs[GlancePrefs.swipeDirection] == GlanceSwipeRenderer.DIRECTION_HORIZONTAL) {
                R.string.settings_home_widgets_swipe_sideways
            } else {
                R.string.settings_home_widgets_swipe_updown
            },
        )
    } else {
        context.getString(R.string.settings_home_widgets_swipe_fallback, mainMode)
    }
    val main = ids(GlanceWidgetProvider::class.java).sorted().map { id ->
        context.getString(R.string.settings_home_widgets_line, id, context.getString(R.string.widget_name), mainMode, rows(id))
    }
    val swipe = ids(GlanceSwipeWidgetProvider::class.java).sorted().map { id ->
        context.getString(R.string.settings_home_widgets_line, id, context.getString(R.string.widget_swipe_name), swipeMode, rows(id))
    }
    return main + swipe
}

@Composable
private fun LauncherSection(tick: Int) {
    val context = LocalContext.current
    val installed = remember(tick) { GlanceSmartspacer.isInstalled(context) }
    Heading(stringResource(R.string.launcher_heading))
    Text(
        stringResource(R.string.launcher_intro),
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
    )
    if (installed) {
        ClickRow(stringResource(R.string.launcher_step_open), stringResource(R.string.launcher_step_open_description)) {
            GlanceSmartspacer.launchIntent(context)?.let { runCatching { context.startActivity(it) } }
        }
    } else {
        ClickRow(stringResource(R.string.launcher_step_install), stringResource(R.string.launcher_step_install_description)) {
            runCatching {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse(GlanceSmartspacer.RELEASES_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
    }
    ClickRow(stringResource(R.string.launcher_step_target), stringResource(R.string.launcher_step_target_description)) {
        if (installed) GlanceSmartspacer.launchIntent(context)?.let { runCatching { context.startActivity(it) } }
    }
    ListItem(
        headlineContent = { Text(stringResource(R.string.launcher_step_launcher)) },
        supportingContent = { Text(stringResource(R.string.launcher_step_launcher_description)) },
    )
    Text(
        stringResource(R.string.launcher_native_note),
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun ApiSection() {
    val context = LocalContext.current
    val store = remember { GlanceCardStore.get(context) }
    val allow by store.allowOpen.collectAsState()
    val key by store.key.collectAsState()
    val hostKey by store.hostKey.collectAsState()
    val hostNameSaved by store.hostName.collectAsState()
    val useHostKey by store.useHostKey.collectAsState()
    val cards by store.cards.collectAsState()
    var confirmNewKey by remember { mutableStateOf(false) }
    val copied = stringResource(R.string.glance_api_key_copied)
    // As Origami: tap a key to copy it; Android 13+ shows its own clipboard confirmation.
    val copy = { label: String, value: String ->
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(label, value))
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) Toast.makeText(context, copied, Toast.LENGTH_SHORT).show()
    }
    Heading(stringResource(R.string.glance_api_heading))
    SwitchRow(stringResource(R.string.glance_api_allow), stringResource(R.string.glance_api_allow_description), allow) {
        store.setAllowOpen(it)
    }
    // The launcher's key (set_host_key): while in use, that key works too, so one key posts to both.
    if (hostKey.isNotEmpty()) {
        val hostName = hostNameSaved.ifEmpty { stringResource(R.string.glance_api_host_fallback_name) }
        if (useHostKey) {
            val title = stringResource(R.string.glance_api_host_using, hostName)
            ClickRow(title, stringResource(R.string.glance_api_host_using_description, hostKey)) { copy(title, hostKey) }
        }
        SwitchRow(
            stringResource(R.string.glance_api_host_use, hostName),
            stringResource(R.string.glance_api_host_use_description, hostName),
            useHostKey,
        ) { store.setUseHostKey(it) }
    }
    val ownTitle = stringResource(if (hostKey.isNotEmpty() && useHostKey) R.string.glance_api_own_key else R.string.glance_api_key)
    ClickRow(ownTitle, stringResource(R.string.glance_api_key_description, key)) { copy(ownTitle, key) }
    ClickRow(stringResource(R.string.glance_api_new_key), stringResource(R.string.glance_api_new_key_description)) {
        confirmNewKey = true
    }
    ClickRow(stringResource(R.string.glance_api_test), stringResource(R.string.glance_api_test_description)) {
        val now = System.currentTimeMillis()
        store.post(
            GlanceApi.Card(
                id = "test",
                title = context.getString(R.string.glance_api_test_title),
                subtitle = context.getString(R.string.glance_api_test_subtitle),
                icon = "info",
                score = GlanceApi.SCORE_HIGH,
                expiresAt = now + 60_000L,
                tapUri = null,
                postedAt = now,
            ),
        )
        GlanceWidgetProvider.requestUpdate(context)
    }
    ClickRow(
        stringResource(R.string.glance_api_clear),
        context.resources.getQuantityString(R.plurals.glance_api_clear_description, cards.size, cards.size),
    ) {
        store.clear()
        GlanceWidgetProvider.requestUpdate(context)
    }
    Text(
        stringResource(R.string.settings_api_actions),
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
    if (confirmNewKey) {
        AlertDialog(
            onDismissRequest = { confirmNewKey = false },
            text = { Text(stringResource(R.string.glance_api_new_key_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    store.regenerateKey()
                    confirmNewKey = false
                }) { Text(stringResource(R.string.glance_api_new_key)) }
            },
            dismissButton = { TextButton(onClick = { confirmNewKey = false }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
}

/**
 * set_host_key from a launcher that isn't on the trusted list (docs/LAUNCHER_API.md, section 11):
 * asked once, on the next settings open. Allow stores its key and remembers the app (by package
 * and signing certificate); Don't allow remembers the no.
 */
@Composable
private fun HostKeyRequestDialog() {
    val context = LocalContext.current
    val trust = remember { GlanceHostTrust.get(context) }
    val request by trust.pending.collectAsState()
    val r = request ?: return
    AlertDialog(
        onDismissRequest = {},
        title = { Text(stringResource(R.string.glance_api_host_request_title, r.label)) },
        text = { Text(stringResource(R.string.glance_api_host_request_text, r.label, r.packageName)) },
        confirmButton = { TextButton(onClick = { trust.answer(allow = true) }) { Text(stringResource(R.string.glance_api_host_request_allow)) } },
        dismissButton = { TextButton(onClick = { trust.answer(allow = false) }) { Text(stringResource(R.string.glance_api_host_request_deny)) } },
    )
}

/** Origami's football teams picker, simplified: your teams in order, and ESPN search to add more. */
@Composable
private fun FootballTeamsScreen() {
    val context = LocalContext.current
    val prefs = prefsState() ?: return
    val teams = GlanceFootballTeams.decode(
        prefs[GlancePrefs.footballTeams],
        prefs[GlancePrefs.footballTeamId],
        prefs[GlancePrefs.footballLeague],
    )
    fun save(list: List<GlanceFootballTeams.Team>) = setPref(context, GlancePrefs.footballTeams, GlanceFootballTeams.encode(list))
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<GlanceFootballTeams.Team>>(emptyList()) }
    var error by remember { mutableStateOf(false) }
    var searched by remember { mutableIntStateOf(0) }
    Column(
        Modifier
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 16.dp),
    ) {
        Text(
            stringResource(R.string.glance_football_teams),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(horizontal = 24.dp),
        )
        Heading(stringResource(R.string.glance_football_your_teams))
        if (teams.isEmpty()) {
            Text(stringResource(R.string.glance_football_no_teams), modifier = Modifier.padding(horizontal = 16.dp))
        }
        teams.forEachIndexed { index, team ->
            ListItem(
                headlineContent = { Text(team.label) },
                supportingContent = {
                    Text(
                        stringResource(
                            R.string.glance_football_card_name,
                            team.name,
                            stringResource(if (team.national) R.string.glance_football_national else R.string.glance_football_club),
                        ),
                    )
                },
                trailingContent = {
                    Row {
                        TextButton(enabled = index > 0, onClick = {
                            save(teams.toMutableList().apply { add(index - 1, removeAt(index)) })
                        }) { Text("↑") }
                        TextButton(enabled = index < teams.size - 1, onClick = {
                            save(teams.toMutableList().apply { add(index + 1, removeAt(index)) })
                        }) { Text("↓") }
                        TextButton(onClick = { save(teams.filterIndexed { i, _ -> i != index }) }) {
                            Text(stringResource(R.string.glance_football_remove))
                        }
                    }
                },
            )
        }
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text(stringResource(R.string.glance_football_search)) },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            TextButton(enabled = query.isNotBlank(), onClick = {
                val q = query
                scope.launch {
                    error = false
                    results = try {
                        searchTeams(context, q)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        error = true
                        emptyList()
                    }
                    searched++
                }
            }) { Text(stringResource(R.string.settings_search)) }
        }
        if (error) Text(stringResource(R.string.glance_football_error), modifier = Modifier.padding(16.dp))
        if (!error && searched > 0 && results.isEmpty()) {
            Text(stringResource(R.string.glance_football_no_results), modifier = Modifier.padding(16.dp))
        }
        results.forEach { team ->
            val following = teams.any { it.espnId == team.espnId }
            ListItem(
                headlineContent = { Text(team.name) },
                supportingContent = {
                    Text(team.subtitle ?: stringResource(if (team.national) R.string.glance_football_national else R.string.glance_football_club))
                },
                trailingContent = {
                    TextButton(enabled = !following && teams.size < GlanceFootballTeams.MAX_TEAMS, onClick = {
                        save(teams + team.copy(subtitle = null))
                    }) {
                        Text(stringResource(if (following) R.string.glance_football_added else R.string.glance_football_add))
                    }
                },
            )
        }
    }
}

/** ESPN's v2 search, then v3 when v2 finds nothing or fails (as Origami's picker does). */
private suspend fun searchTeams(context: Context, query: String): List<GlanceFootballTeams.Team> {
    val v2 = runCatching {
        GlanceFootballTeams.parseSearchV2(GlanceNet.get(context, GlanceFootballTeams.searchUrlV2(query), 10 * 60_000L, diskCache = false, staleOk = false))
    }.getOrNull()
    if (!v2.isNullOrEmpty()) return v2
    return GlanceFootballTeams.parseSearchV3(
        GlanceNet.get(context, GlanceFootballTeams.searchUrlV3(query), 10 * 60_000L, diskCache = false, staleOk = false),
    )
}

@Composable
internal fun Heading(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 4.dp),
    )
}

@Composable
internal fun SwitchRow(title: String, description: String? = null, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = if (description != null) { { Text(description) } } else null,
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange) },
        modifier = Modifier.clickable { onChange(!checked) },
    )
}

@Composable
internal fun ClickRow(title: String, description: String? = null, indent: Boolean = false, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = if (description != null) { { Text(description) } } else null,
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(start = if (indent) 16.dp else 0.dp),
    )
}

@Composable
internal fun SliderRow(title: String, value: Int, range: IntRange, label: (Int) -> String, onChange: (Int) -> Unit) {
    var current by remember(value) { mutableStateOf(value.toFloat()) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(label(current.toInt()), style = MaterialTheme.typography.bodyMedium)
        Slider(
            value = current,
            onValueChange = { current = it },
            onValueChangeFinished = { onChange(current.toInt()) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = (range.last - range.first - 1).coerceAtLeast(0),
        )
    }
}

@Composable
internal fun ChoiceDialog(
    title: String,
    options: List<Pair<String, String>>,
    selected: String,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEach { (value, label) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected = value == selected, onClick = { onSelect(value) })
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = value == selected, onClick = { onSelect(value) })
                        Text(label)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}
