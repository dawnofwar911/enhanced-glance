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

import android.Manifest
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.AlarmManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.Preferences
import dev.dawnofwar911.enhancedglance.notify.GlanceNotificationListener
import dev.dawnofwar911.enhancedglance.notify.GlanceNotifications
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceWarnings
import dev.dawnofwar911.enhancedglance.smartspace.glance.OctopusCredentials
import dev.dawnofwar911.enhancedglance.smartspace.glance.PermissionRequestActivity
import dev.dawnofwar911.enhancedglance.smartspace.glance.googlehome.GoogleHomeCredentials
import dev.dawnofwar911.enhancedglance.widget.GlanceRenderer
import dev.dawnofwar911.enhancedglance.widget.GlanceWidgetProvider
import dev.dawnofwar911.enhancedglance.launcher.OrigamiGlanceHost
import kotlinx.coroutines.delay

/** The permissions the first-run setup offers, each with its live state and its grant action. */
internal enum class AppPermission { NOTIFICATION_ACCESS, CALENDAR, LOCATION, BACKGROUND_LOCATION, EXACT_ALARMS, POST_NOTIFICATIONS, BATTERY }

/** The home app (the default launcher), and whether it shows the cards through the launcher API. */
internal data class HomeApp(val packageName: String, val label: String, val supportsApi: Boolean, val connected: Boolean)

/**
 * Reading and fixing what the health check and the setup look at: permissions, the notification
 * listener, battery restrictions, placed widgets and the home app.
 */
internal object AppHealth {

    private fun isGranted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun granted(context: Context, permission: AppPermission): Boolean = when (permission) {
        AppPermission.NOTIFICATION_ACCESS -> GlanceNotifications.isAccessGranted(context)
        AppPermission.CALENDAR -> isGranted(context, Manifest.permission.READ_CALENDAR)
        AppPermission.LOCATION -> isGranted(context, Manifest.permission.ACCESS_COARSE_LOCATION)
        AppPermission.BACKGROUND_LOCATION -> isGranted(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        AppPermission.EXACT_ALARMS -> context.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == true
        AppPermission.POST_NOTIFICATIONS -> NotificationManagerCompat.from(context).areNotificationsEnabled()
        AppPermission.BATTERY -> context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == true
    }

    /** Opens Android's dialog or page for [permission]; the screen re-reads the state on resume. */
    @SuppressLint("BatteryLife")
    fun request(context: Context, permission: AppPermission) {
        val pkg = Uri.fromParts("package", context.packageName, null)
        runCatching {
            when (permission) {
                AppPermission.NOTIFICATION_ACCESS -> context.startActivity(GlanceNotifications.accessIntent(context))
                AppPermission.CALENDAR -> context.startActivity(PermissionRequestActivity.intent(context, Manifest.permission.READ_CALENDAR))
                AppPermission.LOCATION -> context.startActivity(PermissionRequestActivity.intent(context, Manifest.permission.ACCESS_COARSE_LOCATION))
                AppPermission.BACKGROUND_LOCATION ->
                    context.startActivity(PermissionRequestActivity.intent(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION))
                AppPermission.EXACT_ALARMS -> context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg))
                AppPermission.POST_NOTIFICATIONS -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    context.startActivity(PermissionRequestActivity.intent(context, Manifest.permission.POST_NOTIFICATIONS))
                } else {
                    context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                }
                AppPermission.BATTERY -> {
                    val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg)
                    if (context.packageManager.resolveActivity(direct, PackageManager.MATCH_DEFAULT_ONLY) != null) {
                        context.startActivity(direct)
                    } else {
                        context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    }
                }
            }
        }
    }

    /** This app's page in Android's settings (battery restrictions are changed there). */
    fun openAppDetails(context: Context) {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        }
    }

    fun backgroundRestricted(context: Context): Boolean =
        context.getSystemService(ActivityManager::class.java)?.isBackgroundRestricted == true

    /**
     * Whether the notification listener is connected. Right after the process starts Android may
     * not have bound it yet, so it counts as connected for the first 15 seconds.
     */
    fun listenerConnected(): Boolean =
        GlanceNotifications.connected || SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime() < 15_000L

    /** Asks Android to bind the notification listener again (it was disconnected). */
    fun rebindListener(context: Context) {
        runCatching { NotificationListenerService.requestRebind(ComponentName(context, GlanceNotificationListener::class.java)) }
            .onFailure { runCatching { context.startActivity(GlanceNotifications.accessIntent(context)) } }
        GlanceWidgetProvider.requestRefresh(context)
    }

    fun widgetCount(context: Context): Int {
        val manager = context.getSystemService(AppWidgetManager::class.java) ?: return 0
        return runCatching { manager.getAppWidgetIds(ComponentName(context, GlanceWidgetProvider::class.java)).size }.getOrDefault(0)
    }

    fun canPinWidget(context: Context): Boolean =
        context.getSystemService(AppWidgetManager::class.java)?.isRequestPinAppWidgetSupported == true

    /** The default home app, or null when none is set (the chooser would show). */
    @Suppress("DEPRECATION")
    fun home(context: Context): HomeApp? {
        val pm = context.packageManager
        val resolved = runCatching {
            pm.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)
        }.getOrNull() ?: return null
        val pkg = resolved.activityInfo?.packageName ?: return null
        if (pkg == "android" || pkg == context.packageName) return null
        val label = runCatching { resolved.loadLabel(pm).toString() }.getOrDefault(pkg)
        val requested = runCatching { pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS).requestedPermissions?.toList() }.getOrNull()
        val readGlance = "${context.packageName}.permission.READ_GLANCE"
        val supports = FirstRun.homeSupportsLauncherApi(requested, readGlance)
        val connected = supports && pm.checkPermission(readGlance, pkg) == PackageManager.PERMISSION_GRANTED
        return HomeApp(pkg, label, supports, connected)
    }

    /** Opens the home app's own settings (where its At a Glance provider is chosen), or the app. */
    fun openHomeSettings(context: Context, home: HomeApp) {
        val pm = context.packageManager
        val prefs = Intent(Intent.ACTION_APPLICATION_PREFERENCES).setPackage(home.packageName)
        val intent = if (pm.resolveActivity(prefs, 0) != null) prefs else pm.getLaunchIntentForPackage(home.packageName)
        intent?.let { runCatching { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
    }

    /** Everything the health check needs, read now. */
    fun needs(context: Context, prefs: Preferences, googleSignedIn: Boolean, octopusKeySet: Boolean): SettingsStatus.Needs {
        val home = home(context)
        return SettingsStatus.Needs(
            notificationsGranted = GlanceNotifications.isAccessGranted(context),
            notificationsUsed = prefs[GlancePrefs.nowPlaying] || prefs[GlancePrefs.phoneTimers] ||
                prefs[GlancePrefs.walletPasses] || prefs[GlancePrefs.parcels] || prefs[GlancePrefs.flights],
            calendarGranted = isGranted(context, Manifest.permission.READ_CALENDAR),
            calendarUsed = prefs[GlancePrefs.calendarEvents] || prefs[GlancePrefs.leaveBy],
            locationGranted = isGranted(context, Manifest.permission.ACCESS_COARSE_LOCATION),
            locationUsed = prefs[GlancePrefs.weather] || prefs[GlancePrefs.rain] ||
                (prefs[GlancePrefs.weatherWarnings] && prefs[GlancePrefs.weatherWarningRegion] == GlanceWarnings.REGION_AUTO) ||
                prefs[GlancePrefs.uvIndex] || prefs[GlancePrefs.pollen] || prefs[GlancePrefs.goldenHour] ||
                prefs[GlancePrefs.commute],
            contactsGranted = isGranted(context, Manifest.permission.READ_CONTACTS),
            birthdaysOn = prefs[GlancePrefs.birthdays],
            nearbyGranted = isGranted(context, Manifest.permission.BLUETOOTH_CONNECT),
            headphonesOn = prefs[GlancePrefs.headphoneBattery],
            listenerConnected = listenerConnected(),
            postNotificationsGranted = granted(context, AppPermission.POST_NOTIFICATIONS),
            postNotificationsUsed = prefs[GlancePrefs.f1] && prefs[GlancePrefs.f1Alerts].isNotEmpty(),
            exactAlarmsGranted = granted(context, AppPermission.EXACT_ALARMS),
            exactAlarmsUsed = prefs[GlancePrefs.football] ||
                (prefs[GlancePrefs.f1] && (prefs[GlancePrefs.f1LiveCard] || prefs[GlancePrefs.f1Alerts].isNotEmpty())),
            backgroundRestricted = backgroundRestricted(context),
            footballOn = prefs[GlancePrefs.football],
            footballTeamsChosen = SettingsStatus.footballTeamsChosen(
                prefs[GlancePrefs.footballTeams.key],
                prefs.contains(GlancePrefs.footballTeamId.key),
            ),
            googleHomeTimersOn = prefs[GlancePrefs.googleHomeTimers],
            googleHomeSignedIn = googleSignedIn,
            // Energy card with Octopus chosen as the supplier (grid carbon alone needs no key)
            octopusOn = prefs[GlancePrefs.energy] && prefs[GlancePrefs.energySupplier] == dev.dawnofwar911.enhancedglance.energy.OctopusEnergy.id,
            octopusKeySet = octopusKeySet,
            widgets = widgetCount(context),
            // glance-wide v1: Origami draws the cards itself (its getHost says hosting).
            launcherShowsCards = home?.connected == true || OrigamiGlanceHost.state.value.hosted,
        )
    }
}

/**
 * The health check at the top of the settings home: one row per problem with a one-tap fix, then
 * the widget (Add when none is placed, otherwise how many and how tall). Re-read on every resume
 * and every few seconds while shown, so a fix shows at once.
 */
@Composable
internal fun HealthCard(prefs: Preferences, tick: Int, onNavigate: (String) -> Unit) {
    val context = LocalContext.current
    val google by remember { GoogleHomeCredentials.get(context) }.signedIn.collectAsState()
    val octopus by remember { OctopusCredentials.get(context) }.config.collectAsState()
    var clock by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(5_000)
            clock++
        }
    }
    val host by OrigamiGlanceHost.state.collectAsState()
    val needs = remember(tick, prefs, clock, google, octopus, host) {
        AppHealth.needs(context, prefs, google, !octopus?.apiKey.isNullOrEmpty())
    }
    val issues = SettingsStatus.issues(needs)
    val heights = remember(tick, clock) { widgetHeights(context) }
    val height = SettingsStatus.height(heights, GlanceRenderer.BOLD_MIN_HEIGHT_DP)
    PreferenceGroup(heading = if (issues.isNotEmpty()) stringResource(R.string.settings_status_needs) else null) {
        issues.forEach { issue -> HealthIssueRow(issue, onNavigate) }
        when {
            Issue.NO_WIDGET in issues -> Unit
            // Named when it is Origami (it hosts through glance-wide v1), else "your home app".
            height == SettingsStatus.Height.NONE -> ClickablePreference(
                label = stringResource(if (host.hosted) R.string.health_origami_shows else R.string.health_launcher_shows),
                icon = Icons.Rounded.Home,
                subtitle = stringResource(if (host.hosted) R.string.health_origami_shows_description else R.string.health_launcher_shows_description),
                onClick = null,
            )
            else -> {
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
}

private typealias Issue = SettingsStatus.Issue

@Composable
private fun HealthIssueRow(issue: Issue, onNavigate: (String) -> Unit) {
    val context = LocalContext.current
    data class IssueUi(val title: String, val description: String, val icon: ImageVector, val button: String, val fix: () -> Unit)
    val allow = stringResource(R.string.settings_permission_allow)
    val fixLabel = stringResource(R.string.health_fix)
    val open = stringResource(R.string.health_open)
    fun ask(permission: String): () -> Unit = { runCatching { context.startActivity(PermissionRequestActivity.intent(context, permission)) } }
    val row = when (issue) {
        Issue.NOTIFICATIONS -> IssueUi(
            stringResource(R.string.title_missing_notification_access),
            stringResource(R.string.settings_status_notifications_description),
            Icons.Rounded.Notifications,
            allow,
        ) { AppHealth.request(context, AppPermission.NOTIFICATION_ACCESS) }
        Issue.LISTENER_DISCONNECTED -> IssueUi(
            stringResource(R.string.health_listener_title),
            stringResource(R.string.health_listener_description),
            Icons.Rounded.LinkOff,
            stringResource(R.string.health_reconnect),
        ) { AppHealth.rebindListener(context) }
        Issue.CALENDAR -> IssueUi(
            stringResource(R.string.smartspace_calendar_permission_title),
            stringResource(R.string.settings_permission_calendar),
            Icons.Rounded.CalendarToday,
            allow,
            ask(Manifest.permission.READ_CALENDAR),
        )
        Issue.LOCATION -> IssueUi(
            stringResource(R.string.settings_permission_location_title),
            stringResource(R.string.settings_permission_location),
            Icons.Rounded.LocationOn,
            allow,
            ask(Manifest.permission.ACCESS_COARSE_LOCATION),
        )
        Issue.CONTACTS -> IssueUi(
            stringResource(R.string.settings_permission_contacts_title),
            stringResource(R.string.settings_permission_contacts),
            Icons.Rounded.Contacts,
            allow,
            ask(Manifest.permission.READ_CONTACTS),
        )
        Issue.NEARBY -> IssueUi(
            stringResource(R.string.settings_permission_nearby_title),
            stringResource(R.string.settings_permission_nearby),
            Icons.Rounded.Headphones,
            allow,
            ask(Manifest.permission.BLUETOOTH_CONNECT),
        )
        Issue.POST_NOTIFICATIONS -> IssueUi(
            stringResource(R.string.setup_permission_post_notifications),
            stringResource(R.string.health_post_notifications_description),
            Icons.Rounded.NotificationsActive,
            allow,
        ) { AppHealth.request(context, AppPermission.POST_NOTIFICATIONS) }
        Issue.EXACT_ALARMS -> IssueUi(
            stringResource(R.string.setup_permission_exact_alarms),
            stringResource(R.string.health_exact_alarms_description),
            Icons.Rounded.Alarm,
            allow,
        ) { AppHealth.request(context, AppPermission.EXACT_ALARMS) }
        Issue.BATTERY_RESTRICTED -> IssueUi(
            stringResource(R.string.health_battery_title),
            stringResource(R.string.health_battery_description),
            Icons.Rounded.BatteryAlert,
            fixLabel,
        ) { AppHealth.openAppDetails(context) }
        Issue.FOOTBALL_TEAMS -> IssueUi(
            stringResource(R.string.health_football_title),
            stringResource(R.string.health_football_description),
            Icons.Rounded.SportsSoccer,
            open,
        ) { SettingsStatus.fixRoute(issue)?.let(onNavigate) }
        Issue.GOOGLE_HOME_SIGN_IN -> IssueUi(
            stringResource(R.string.health_google_home_title),
            stringResource(R.string.health_google_home_description),
            Icons.Rounded.Speaker,
            open,
        ) { SettingsStatus.fixRoute(issue)?.let(onNavigate) }
        Issue.OCTOPUS_KEY -> IssueUi(
            stringResource(R.string.health_octopus_title),
            stringResource(R.string.health_octopus_description),
            Icons.Rounded.Bolt,
            open,
        ) { SettingsStatus.fixRoute(issue)?.let(onNavigate) }
        Issue.NO_WIDGET -> IssueUi(
            stringResource(R.string.settings_status_no_widget),
            stringResource(
                if (AppHealth.canPinWidget(context)) R.string.settings_status_no_widget_description else R.string.setup_widget_manual_steps,
            ),
            Icons.Rounded.Widgets,
            stringResource(R.string.settings_status_add),
        ) { pinWidget(context) }
    }
    ClickablePreference(
        label = row.title,
        icon = row.icon,
        subtitle = row.description,
        endWidget = { FilledTonalButton(onClick = row.fix) { Text(row.button) } },
        onClick = row.fix,
    )
}
