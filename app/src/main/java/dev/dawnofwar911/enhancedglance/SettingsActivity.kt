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
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SportsMotorsports
import androidx.compose.material.icons.rounded.SpaceDashboard
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.Preferences
import dev.dawnofwar911.core.protocol.GlanceSettings
import dev.dawnofwar911.enhancedglance.launcher.GlanceSettingsRules
import dev.dawnofwar911.enhancedglance.launcher.GlanceSmartspacer
import dev.dawnofwar911.enhancedglance.launcher.OrigamiGlanceHost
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
import dev.dawnofwar911.enhancedglance.units.GlanceUnits
import dev.dawnofwar911.enhancedglance.widget.GlanceRenderer
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide
import dev.dawnofwar911.enhancedglance.widget.GlanceUpdater
import dev.dawnofwar911.enhancedglance.widget.GlanceWidgetProvider
import dev.dawnofwar911.enhancedglance.update.AppUpdater
import dev.dawnofwar911.enhancedglance.update.UpdateLinks
import dev.dawnofwar911.enhancedglance.update.UpdateVersion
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

    /** The first-run setup is showing (first launch, or Settings › About › Run setup again). */
    private val setupVisible = MutableStateFlow(false)

    /**
     * The sheet showing once after an update: the Updates sheet on a nightly, the release notes on a
     * stable release whose notes are new, or none (FirstRun.afterUpdate). Never both.
     */
    private val afterUpdate = MutableStateFlow(FirstRun.AfterUpdate.NONE)

    /** The versionCode and versionName seen before this build (the Updates sheet's range starts there). */
    private var updatedFromBuild = 0
    private var updatedFromVersion: String? = null
    private val updatedFrom: UpdateVersion.BuildId get() = FirstRun.lastSeen(updatedFromBuild, updatedFromVersion)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // The first-run setup and What's new read the install's state before this launch marks it.
        val glancePrefs = GlancePrefs.get(this)
        val snapshot = runBlocking { glancePrefs.snapshot() }
        val install = FirstRun.Install(
            setupDone = FirstRunPrefs.setupDone(this),
            openedBefore = snapshot[GlancePrefs.hasOpenedSettings],
            cardSwitchStored = snapshot.asMap().keys.any { FirstRun.isCardSwitchKey(it.name) },
        )
        // An install from before the setup existed never gets it by itself (Run setup again does).
        if (install.existing && !install.setupDone) FirstRunPrefs.setSetupDone(this)
        // Origami's onboarding card goes once the settings have been opened.
        runBlocking { glancePrefs.set(GlancePrefs.hasOpenedSettings, true) }
        // A deep link into a page (the update notification opens About › Updates and downloads and
        // installs the new build); any page of the tree but the home and search.
        // glance-settings v1: Origami's "open Enhanced Glance at this section" (layout, cards, ...);
        // an unknown section opens the home.
        // Developer options isn't opened by a link while it is hidden (DeveloperOptions).
        val linkedRoute = if (intent?.action == GlanceSettings.ACTION_OPEN_EG_SETTINGS) {
            SettingsRoutes.deepLink(GlanceSettingsRules.routeFor(intent?.getStringExtra(GlanceSettings.EXTRA_SECTION)))
        } else {
            SettingsRoutes.deepLink(intent?.getStringExtra(EXTRA_ROUTE))
        }
        val startRoute = linkedRoute.takeUnless { it == SettingsRoutes.DEVELOPER && !DeveloperOptions.shown(this).value }
        if (savedInstanceState == null && intent?.getBooleanExtra(UpdateLinks.EXTRA_INSTALL_UPDATE, false) == true) {
            AppUpdater.get(this).downloadAndInstall()
        }
        if (savedInstanceState != null) {
            setupVisible.value = savedInstanceState.getBoolean(STATE_SETUP, false)
            afterUpdate.value = FirstRun.AfterUpdate.entries.getOrNull(savedInstanceState.getInt(STATE_AFTER_UPDATE, 0))
                ?: FirstRun.AfterUpdate.NONE
            updatedFromBuild = savedInstanceState.getInt(STATE_UPDATED_FROM_BUILD, 0)
            updatedFromVersion = savedInstanceState.getString(STATE_UPDATED_FROM_VERSION)
        } else {
            setupVisible.value = startRoute == null && FirstRun.shouldShowSetup(install)
            val lastSeenBuild = FirstRunPrefs.lastSeenBuild(this)
            val lastSeenVersion = FirstRunPrefs.lastSeenVersion(this)
            val current = installedBuild()
            val notesKey = FirstRun.notesKey(ReleaseNotes.read(this))
            afterUpdate.value = if (setupVisible.value) {
                FirstRun.AfterUpdate.NONE
            } else {
                FirstRun.afterUpdate(
                    lastSeenBuild = lastSeenBuild,
                    lastSeenVersion = lastSeenVersion,
                    lastSeenNotesKey = FirstRunPrefs.lastSeenNotes(this),
                    current = current,
                    currentCode = BuildConfig.VERSION_CODE,
                    currentVersion = BuildConfig.VERSION_NAME,
                    currentNotesKey = notesKey,
                    existing = install.existing,
                    enabled = FirstRunPrefs.whatsNewEnabled(this),
                )
            }
            updatedFromBuild = lastSeenBuild
            updatedFromVersion = lastSeenVersion
            // Seen now, whichever sheet (if any) shows, so neither opens again for this build.
            FirstRunPrefs.markSeen(this, BuildConfig.VERSION_CODE, BuildConfig.VERSION_NAME, notesKey.takeIf { current.isStable })
        }
        setContent {
            SettingsTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                    val tick by resumed.collectAsState()
                    val setup by setupVisible.collectAsState()
                    val sheet by afterUpdate.collectAsState()
                    CompositionLocalProvider(
                        LocalResumeTick provides tick,
                        LocalRunSetup provides { setupVisible.value = true },
                    ) {
                        // Setup <-> settings: the arriving screen, opaque, fades in on top while the
                        // one it replaces stays opaque under it (a crossfade of both let each show
                        // through the other, and dimmed both halfway through).
                        AnimatedContent(
                            targetState = setup,
                            transitionSpec = {
                                fadeIn(tween(SettingsFrames.SCREEN_FADE_MS, easing = LinearEasing)) togetherWith
                                    fadeOut(tween(SettingsFrames.SCREEN_FADE_MS), targetAlpha = 1f)
                            },
                            label = "setup",
                        ) { inSetup ->
                            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                                if (inSetup) {
                                    FirstRunSetup(onFinish = {
                                        FirstRunPrefs.setSetupDone(this@SettingsActivity)
                                        setupVisible.value = false
                                    })
                                } else {
                                    SettingsRoot(onExit = ::finish, initialRoute = startRoute)
                                }
                            }
                        }
                        if (!setup) {
                            when (sheet) {
                                // Both open the Updates sheet: pull requests after a nightly, the
                                // GitHub release notes since the last build after a stable release.
                                FirstRun.AfterUpdate.UPDATES, FirstRun.AfterUpdate.RELEASE_NOTES -> UpdatedSheet(
                                    from = updatedFrom,
                                    fromVersion = updatedFromVersion,
                                    onDismiss = { afterUpdate.value = FirstRun.AfterUpdate.NONE },
                                )
                                FirstRun.AfterUpdate.NONE -> Unit
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Re-applies the window's attributes once the window is attached, so the system sends the back
     * gesture's progress to the settings' predictive back. On Android 15+ enableEdgeToEdge() changes
     * the window's layout attributes in place before the window is attached and never re-applies
     * them; on some Android 17 builds the system then sends only the start and the end of a back
     * gesture, with no progress in between (the page didn't shrink, it only faded once you let go).
     */
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        window.decorView.post {
            if (!isDestroyed && window.decorView.isAttachedToWindow) {
                runCatching { windowManager.updateViewLayout(window.decorView, window.attributes) }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_SETUP, setupVisible.value)
        outState.putInt(STATE_AFTER_UPDATE, afterUpdate.value.ordinal)
        outState.putInt(STATE_UPDATED_FROM_BUILD, updatedFromBuild)
        outState.putString(STATE_UPDATED_FROM_VERSION, updatedFromVersion)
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

        /** Opens this page (a route from [SettingsRoutes]) instead of the home, with the pages above it to go back through. */
        const val EXTRA_ROUTE = "route"

        private const val STATE_SETUP = "setup_visible"
        private const val STATE_AFTER_UPDATE = "after_update_sheet"
        private const val STATE_UPDATED_FROM_BUILD = "updated_from_build"
        private const val STATE_UPDATED_FROM_VERSION = "updated_from_version"
    }
}

/** Bumped on every resume, so rows that read permissions or installed apps read them again. */
internal val LocalResumeTick = compositionLocalOf { 0 }

/** Opens the first-run setup again (Settings › About › Run setup again). */
internal val LocalRunSetup = compositionLocalOf<() -> Unit> { {} }

/**
 * Origami's Preferences(), navigated the way Enhanced Feed's settings are (so both apps feel the
 * same): an own back stack shown through [Pages] with Material's shared-axis X, and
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
        val motion = remember { BackMotion() }
        // Each page keeps its scroll and collapsed title while a page is open on top of it (as the
        // NavHost did); a page that is left behind starts at the top next time.
        val pageStates = rememberSaveableStateHolder()
        // The settings, read once here for every page: a page composed during navigation (the page
        // drawn behind the back gesture) then has them in its first frame instead of drawing empty
        // until its own read of the store arrives.
        val context = LocalContext.current
        val prefs = remember { GlancePrefs.get(context).data }.collectAsState(initial = null)
        val density = LocalDensity.current
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        // The finger's travel that counts as full progress when the system sends none.
        val touchRange = minOf(constraints.maxWidth * 0.5f, with(density) { SettingsMotion.TOUCH_RANGE.toPx() })
        val touchSlop = with(density) { SettingsMotion.TOUCH_SLOP.toPx() }
        // The motion log (About › Developer options): a frame counter over the pages, every frame in logcat.
        // It is only switched on there, so while that page is hidden (the default) it stays off.
        remember {
            SettingsMotionDebug.load(context)
            if (SettingsMotionDebug.enabled && !DeveloperOptions.shown(context).value) SettingsMotionDebug.set(context, false)
        }

        // The row a search result opened, highlighted on its page until the next page change.
        var highlight by remember { mutableStateOf<String?>(null) }
        fun go(next: List<String>, isForward: Boolean, animate: Boolean = true, highlighted: String? = null) {
            (stack - next.toSet()).forEach { pageStates.removeState(it) }
            forward = isForward
            motion.instant = !animate
            highlight = highlighted
            stack = next
        }
        val nav = remember {
            SettingsNav(
                open = { go(SettingsStack.push(stack, it), true) },
                openTop = { go(SettingsStack.openTop(stack, it), true) },
                openResult = { route, title -> go(SettingsStack.push(stack, route), true, highlighted = title) },
            )
        }
        val popped = SettingsStack.pop(stack, twoPane)
        val canGoBack = popped != null
        // The page that back returns to, drawn behind the shrinking page while a gesture runs.
        val behind = if (motion.active) popped?.let { if (twoPane) SettingsStack.detail(it) else it.last() } else null

        PredictiveBackHandler(enabled = canGoBack) { events ->
            val progress = SettingsBackProgress(touchRange, touchSlop)
            SettingsMotionDebug.event("back start shown=${stack.last()}")
            try {
                events.collect { e ->
                    motion.edge = e.swipeEdge
                    motion.active = true
                    motion.progress = progress.onEvent(e.progress, e.touchX)
                    SettingsMotionDebug.event(
                        "back event p=${e.progress} x=${e.touchX} y=${e.touchY} edge=${e.swipeEdge} " +
                            "-> shown=${motion.progress} system=${progress.followingSystem}",
                    )
                }
                val next = SettingsStack.pop(stack, twoPane)
                if (next == null) {
                    onExit()
                } else {
                    if (!motion.active) {
                        // The back key, or no events at all: compose the page behind first (a frame;
                        // it isn't drawn yet), so the commit's first frame has nothing new to compose.
                        motion.edge = if (rtl) BackEventCompat.EDGE_RIGHT else BackEventCompat.EDGE_LEFT
                        motion.active = true
                        withFrameNanos { }
                    }
                    // The commit, one timeline from where the gesture left the page
                    // (SettingsFrames.committing / behind): the open page shrinks on to 90% while it
                    // fades out, then the page behind fades in, sliding in like a shared-axis back.
                    // With no usable progress it starts from the still page: the played shrink.
                    motion.commitFrom = motion.progress
                    motion.commitMs = 0f
                    motion.committing = true
                    SettingsMotionDebug.event("back commit from=${motion.commitFrom} tracked=${progress.tracked}")
                    playSettingsTimeline(SettingsFrames.COMMIT_MS) { ms ->
                        motion.commitMs = ms
                        SettingsMotionDebug.frame("commit", ms, "from=${motion.commitFrom}")
                    }
                    // Then the stack pops with no second transition. Everything after the animation is
                    // plain state written in one go, so the first frame without the gesture already
                    // shows the popped stack, and the page shown is the one that arrived behind.
                    go(next, isForward = false, animate = false)
                    SettingsMotionDebug.event("back done shown=${next.last()}")
                }
                motion.reset()
            } catch (e: CancellationException) {
                SettingsMotionDebug.event("back cancelled at p=${motion.progress}")
                scope.launch {
                    animate(motion.progress, 0f, animationSpec = spring()) { v, _ -> motion.progress = v }
                    motion.reset()
                }
                throw e
            }
        }

        // The header's back button: the shared-axis slide back (system back plays the shrink).
        val backButton: () -> Unit = { SettingsStack.pop(stack, twoPane)?.let { go(it, isForward = false) } ?: onExit() }
        CompositionLocalProvider(
            LocalIsExpandedScreen provides twoPane,
            LocalSettingsPrefs provides prefs,
            LocalSettingsBackButton provides backButton,
            LocalSearchHighlight provides highlight,
        ) {
            // An opaque floor under the pages, the pages' own colour: nothing ever shows through a
            // page mid-transition, and the strip a sliding page uncovers matches the page.
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                if (twoPane) {
                    val shown = SettingsStack.detail(stack)
                    Row(Modifier.fillMaxSize()) {
                        Box(Modifier.width(420.dp).fillMaxHeight()) {
                            SettingsHome(selected = SettingsRoutes.topOf(shown)) { nav.openTop(it) }
                        }
                        Box(Modifier.weight(1f).fillMaxHeight()) {
                            Pages(shown, behind, forward, motion, nav, pageStates)
                        }
                    }
                } else {
                    Pages(stack.last(), behind, forward, motion, nav, pageStates)
                }
                SettingsMotionDebug.Overlay()
            }
        }
    }
}

/** The settings, read once by [SettingsRoot] for all its pages ([prefsState]). */
private val LocalSettingsPrefs = staticCompositionLocalOf<State<Preferences?>?> { null }

/** Predictive back's state, shared by the back handler and the pages; plain state, written in one go. */
@Stable
private class BackMotion {
    /** The gesture's progress, 0..1. */
    var progress by mutableFloatStateOf(0f)

    /** A back gesture is running (or finishing): the previous page is composed behind. */
    var active by mutableStateOf(false)
    var edge by mutableIntStateOf(BackEventCompat.EDGE_LEFT)

    /** The back was let go (or is the back key): the commit is playing. */
    var committing by mutableStateOf(false)

    /** The commit's time, ms since it started (SettingsFrames.COMMIT_MS at the end). */
    var commitMs by mutableFloatStateOf(0f)

    /** The progress the commit started from: where the finger left the page, 0 for the played shrink. */
    var commitFrom by mutableFloatStateOf(0f)

    /** The last page change was a committed back gesture: it shows with no shared-axis switch. */
    var instant by mutableStateOf(false)

    fun reset() {
        active = false
        committing = false
        progress = 0f
        commitMs = 0f
        commitFrom = 0f
    }
}

/**
 * Moves between pages: [open] from inside a page, [openTop] for a category on the home (or a page
 * reached from outside its category), [openResult] for a search result, whose row is highlighted.
 */
private class SettingsNav(val open: (String) -> Unit, val openTop: (String) -> Unit, val openResult: (String, String) -> Unit)

private val stackSaver = Saver<List<String>, String>(
    save = { SettingsStack.save(it) },
    restore = { SettingsStack.restore(it) },
)

private class RouteRef(var value: String) {
    /** How far the page's own shared-axis arrival had got, in ms. */
    var ms: Float = SettingsFrames.SHARED_AXIS_MS.toFloat()
}

/**
 * The pages on screen, as in Enhanced Feed's settings: each drawn under its own [key] while it
 * moves between roles ([SettingsPageLayers]), so the page composed behind the back gesture is the
 * very page shown when the gesture commits (same composition, scroll and collapsed title; nothing
 * is composed afresh). Every page and the floor are the same colour, and two pages' content never
 * shows at once (docs/SETTINGS.md, "Motion"):
 * - page changes are Material's shared axis X: the page being left fades out over the first 105 ms
 *   while its content slides 30 dp away, then the arriving page fades in while its content slides
 *   in from 30 dp, both slides 300 ms; the page being left stops being drawn when its alpha is 0;
 * - while a back gesture runs the open page shrinks toward 90% (corners 28 dp, 24 dp toward the
 *   swipe edge); the page behind is composed but not drawn, so only the page colour shows around;
 * - on commit the open page shrinks on to 90% while it fades out (105 ms), then the page behind
 *   arrives as in a shared-axis back; the stack then pops with no change on screen.
 * Every frame comes from [SettingsFrames] and each timeline from one clock ([playSettingsTimeline]).
 */
@Composable
private fun Pages(
    route: String,
    behind: String?,
    forward: Boolean,
    motion: BackMotion,
    nav: SettingsNav,
    states: SaveableStateHolder,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val density = LocalDensity.current
    val slide = with(density) { SettingsMotion.SLIDE.toPx() }
    val shift = with(density) { SettingsMotion.GESTURE_SHIFT.toPx() }

    // The page shown before [route], read during composition so a change is seen in its own frame,
    // with how far its own arrival had got (a change in the middle of a switch leaves from there).
    val last = remember { RouteRef(route) }
    val instant = motion.instant || route == last.value
    val from = remember(route) { if (instant) null else last.value }
    val fromAlpha = remember(route) { SettingsFrames.incomingAlpha(last.ms) }
    val total = SettingsFrames.SHARED_AXIS_MS.toFloat()
    val transition = remember(route) { mutableFloatStateOf(if (from == null) total else 0f) }
    val sign = if (forward != rtl) 1f else -1f
    SideEffect { last.value = route }
    LaunchedEffect(route) {
        if (transition.floatValue < total) {
            SettingsMotionDebug.event("axis start ${if (forward) "forward" else "back"} $from > $route")
            playSettingsTimeline(SettingsFrames.SHARED_AXIS_MS) { ms ->
                transition.floatValue = ms
                SettingsMotionDebug.frame("axis", ms, "$from>$route")
            }
        }
    }

    val ms = transition.floatValue
    last.ms = ms
    // The page being left is drawn only until it has faded out.
    val outgoing = from?.takeIf { SettingsFrames.outgoingDrawn(ms) }
    val toward = if (motion.edge == BackEventCompat.EDGE_LEFT) 1f else -1f
    // Clipped to the pages' own area: in two panes nothing slides over the home on the left.
    Box(Modifier.fillMaxSize().clipToBounds()) {
        SettingsPageLayers.layers(route, behind, outgoing).forEach { (page, role) ->
            key(page) {
                // Every frame of every page comes from SettingsFrames (tested frame by frame).
                val frame = {
                    when (role) {
                        // The page back returns to: composed while the gesture runs, arriving on commit.
                        SettingsPageLayers.Role.BEHIND ->
                            SettingsFrames.behind(if (motion.committing) motion.commitMs else null, toward, slide)
                        // The page being left: fading out, its content sliding away.
                        SettingsPageLayers.Role.OUTGOING -> SettingsFrames.outgoing(ms, sign, slide, fromAlpha)
                        SettingsPageLayers.Role.CURRENT -> if (motion.committing) {
                            SettingsFrames.committing(motion.commitMs, motion.commitFrom, toward, shift, slide, SettingsFrames.incomingAlpha(ms))
                        } else {
                            SettingsFrames.current(ms, sign, slide, motion.progress, toward, shift)
                        }
                    }
                }
                Box(
                    Modifier.fillMaxSize().graphicsLayer {
                        val f = frame()
                        translationX = f.backgroundX
                        scaleX = f.scale
                        scaleY = f.scale
                        alpha = f.alpha
                        val corner = f.cornerDp.dp.toPx()
                        shape = RoundedCornerShape(corner)
                        clip = corner > 0f
                    },
                ) {
                    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                        Box(Modifier.fillMaxSize().graphicsLayer { translationX = frame().slideX }) {
                            states.SaveableStateProvider(page) { SettingsPageFor(page, nav) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsPageFor(route: String, nav: SettingsNav) {
    val open: (String) -> Unit = { nav.open(it) }
    when (route) {
        SettingsRoutes.HOME -> SettingsHome(selected = null) { nav.openTop(it) }
        SettingsRoutes.SEARCH -> TopLevel { SettingsSearchScreen(onOpen = nav.openResult) }
        SettingsRoutes.CARDS -> TopLevel { CardsPage(onOpen = open) }
        SettingsRoutes.CALENDAR -> CalendarPage(onOpen = open)
        SettingsRoutes.LEAVE_BY -> LeaveByPage()
        SettingsRoutes.COMMUTE -> CommutePage()
        SettingsRoutes.COUNTDOWNS -> CountdownsPage()
        SettingsRoutes.TRAVEL -> TravelPage()
        SettingsRoutes.TASKS -> TasksPage()
        SettingsRoutes.WEATHER -> WeatherPage(onOpen = open)
        SettingsRoutes.WARNINGS -> WarningsPage()
        SettingsRoutes.UV -> UvPage()
        SettingsRoutes.POLLEN -> PollenPage()
        SettingsRoutes.TIMERS -> TimersPage(onOpen = open)
        SettingsRoutes.GOOGLE_HOME_TIMERS -> GoogleHomeTimersPage(onOpen = open)
        SettingsRoutes.NEXT_ALARM -> NextAlarmPage()
        SettingsRoutes.SPORT -> SportPage(onOpen = open)
        SettingsRoutes.F1 -> F1SettingsScreen(onOpen = open)
        SettingsRoutes.F1_SESSIONS -> F1SessionsPage()
        SettingsRoutes.F1_LIVE -> F1LiveCardPage()
        SettingsRoutes.F1_ALERTS -> F1AlertsPage()
        SettingsRoutes.FOOTBALL -> FootballTeamsScreen(onAddTeam = { nav.open(SettingsRoutes.FOOTBALL_ADD) })
        SettingsRoutes.FOOTBALL_ADD -> FootballAddTeamScreen()
        SettingsRoutes.NOW_PLAYING -> NowPlayingPage(onOpen = open)
        SettingsRoutes.ENERGY -> EnergyPage(onOpen = open)
        SettingsRoutes.ENERGY_PRICES -> EnergyPricesPage()
        SettingsRoutes.DEVICES -> DevicesPage(onOpen = open)
        SettingsRoutes.EARBUDS -> EarbudsPage()
        SettingsRoutes.LAYOUT -> TopLevel { LayoutPage(onOpen = open) }
        SettingsRoutes.DATE_TIME -> DateTimePage(onOpen = open)
        SettingsRoutes.APPEARANCE -> TopLevel { AppearancePage(onOpen = open) }
        SettingsRoutes.UNITS -> UnitsPage()
        SettingsRoutes.CONNECTIONS -> TopLevel { ConnectionsPage(onOpen = open) }
        SettingsRoutes.HOME_ASSISTANT -> HomeAssistantPage()
        SettingsRoutes.GOOGLE_HOME -> GoogleHomePage()
        SettingsRoutes.ENERGY_ACCOUNT -> EnergyAccountPage()
        SettingsRoutes.API -> TopLevel { ApiPage(onTrustedApps = { nav.open(SettingsRoutes.API_TRUSTED) }) }
        SettingsRoutes.API_TRUSTED -> TrustedAppsScreen()
        SettingsRoutes.LAUNCHER -> TopLevel { LauncherPage() }
        SettingsRoutes.ABOUT -> TopLevel { AboutPage(onOpen = open) }
        SettingsRoutes.UPDATES -> UpdatesPage()
        SettingsRoutes.DEVELOPER -> DeveloperPage()
        SettingsRoutes.BACKUP -> BackupPage()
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
    // Inside the settings pages, the one read [SettingsRoot] keeps (no empty first frame).
    LocalSettingsPrefs.current?.let { return it.value }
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
    SettingsPage(
        label = stringResource(R.string.app_name),
        backArrowVisible = false,
        actions = {
            // Search every option (docs/SETTINGS.md, "Search"); in two panes it opens on the right.
            FilledTonalIconButton(
                onClick = { onNavigate(SettingsRoutes.SEARCH) },
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = if (selected == SettingsRoutes.SEARCH) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    },
                ),
            ) {
                Icon(Icons.Rounded.Search, contentDescription = stringResource(R.string.settings_search_open))
            }
        },
    ) {
        HealthCard(prefs, tick, onNavigate)

        val sources = remember { SmartspaceProvider.get(context).dataSources }
        val (on, total) = SettingsStatus.sourcesOn(cardSources(sources).map { prefs[it.enabledPref] })
        val ha by remember { HomeAssistantCredentials.get(context) }.config.collectAsState()
        val google by remember { GoogleHomeCredentials.get(context) }.signedIn.collectAsState()
        val octopus by remember { OctopusCredentials.get(context) }.config.collectAsState()
        val smartspacer = remember(tick) { GlanceSmartspacer.isInstalled(context) }
        // While Origami hosts, its size and background are one link row, and Look and units' line
        // leaves out the widget's own paging and plate.
        val host by OrigamiGlanceHost.state.collectAsState()

        PreferenceGroup {
            PreferenceCategory(
                label = stringResource(R.string.settings_cards),
                icon = Icons.Rounded.Dashboard,
                description = stringResource(R.string.settings_cards_summary, on, total),
                isSelected = selected == SettingsRoutes.CARDS,
            ) { onNavigate(SettingsRoutes.CARDS) }
            PreferenceCategory(
                label = stringResource(R.string.settings_layout),
                icon = Icons.Rounded.SpaceDashboard,
                description = layoutSummary(prefs),
                isSelected = selected == SettingsRoutes.LAYOUT,
            ) { onNavigate(SettingsRoutes.LAYOUT) }
            // Origami's part (glance-settings v1, while it hosts): opens its Size and position page.
            if (host.hosted && host.hostSettings != null) {
                SizeAndBackdropRow(stringResource(R.string.glance_settings_size_backdrop_summary))
            }
        }
        PreferenceGroup {
            PreferenceCategory(
                label = stringResource(R.string.settings_appearance),
                icon = Icons.Rounded.Palette,
                description = lookSummary(prefs, host),
                isSelected = selected == SettingsRoutes.APPEARANCE,
            ) { onNavigate(SettingsRoutes.APPEARANCE) }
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
        }
        PreferenceGroup {
            PreferenceCategory(
                label = stringResource(R.string.settings_about),
                icon = Icons.Rounded.Info,
                description = stringResource(R.string.settings_about_summary, BuildConfig.VERSION_NAME),
                isSelected = selected == SettingsRoutes.ABOUT,
            ) { onNavigate(SettingsRoutes.ABOUT) }
        }
    }
}

/**
 * Look and units' line on the settings home, "System colours · °C · 24-hour": the colours (only
 * while the Colours choice is shown, i.e. Origami is home), then this app's widget paging and plate
 * when Origami doesn't host (SettingsStatus.lookLine), then the temperature unit and the clock.
 */
@Composable
private fun lookSummary(prefs: Preferences, host: OrigamiGlanceHost.State): String {
    val context = LocalContext.current
    val choice = rememberColourState(prefs[GlancePrefs.colourSource]).choice
    val colours = when (choice) {
        ColourChoice.SYSTEM_HIDDEN -> null
        ColourChoice.LAUNCHER -> stringResource(R.string.settings_appearance_summary_launcher)
        else -> stringResource(R.string.settings_appearance_summary_system)
    }
    val line = SettingsStatus.lookLine(host.hosted, prefs[GlancePrefs.boldPlate])
    val paging = when {
        !line.paging -> null
        prefs[GlancePrefs.widgetPaging] == GlanceRenderer.PAGING_STACK -> stringResource(R.string.settings_paging_stack_short)
        prefs[GlancePrefs.autoRotate] -> stringResource(R.string.settings_appearance_summary_rotate, prefs[GlancePrefs.rotateSeconds].coerceIn(3, 30))
        else -> stringResource(R.string.settings_paging_taps_short)
    }
    val plate = line.plate?.let { plateSummary(it) }
    GlanceUnits.update(prefs)
    val temperature = if (GlanceUnits.fahrenheit()) "\u00b0F" else "\u00b0C"
    val clock = stringResource(if (GlanceUnits.is24Hour(context)) R.string.units_clock_24_short else R.string.units_clock_12_short)
    return listOfNotNull(colours, paging, plate, temperature, clock).joinToString(" \u00b7 ")
}

/** Layout's line on the settings home, "Card + tiles · In order" (SettingsStatus.layoutLine). */
@Composable
private fun layoutSummary(prefs: Preferences): String {
    val line = SettingsStatus.layoutLine(prefs[GlancePrefs.wideLayout], prefs[GlancePrefs.wideTiles])
    val layout = stringResource(
        when (line.layout) {
            GlanceWide.LAYOUT_CARD -> R.string.settings_wide_card
            GlanceWide.LAYOUT_DASHBOARD -> R.string.settings_wide_dashboard
            else -> R.string.settings_wide_tiles
        },
    )
    val tiles = line.tiles?.let {
        stringResource(if (it == GlanceWide.TILES_PINNED) R.string.settings_wide_tiles_pinned else R.string.settings_wide_tiles_next)
    }
    return listOfNotNull(layout, tiles).joinToString(" \u00b7 ")
}

@Composable
internal fun f1Summary(prefs: Preferences): String {
    if (!prefs[GlancePrefs.f1]) return stringResource(R.string.settings_off)
    val followed = prefs[GlancePrefs.f1FollowDrivers].sorted() + prefs[GlancePrefs.f1FollowTeams].sorted()
    return if (followed.isEmpty()) stringResource(R.string.settings_f1_summary_on) else followed.joinToString(", ")
}
