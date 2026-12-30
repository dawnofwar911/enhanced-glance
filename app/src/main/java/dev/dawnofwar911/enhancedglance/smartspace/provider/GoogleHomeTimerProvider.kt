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

package dev.dawnofwar911.enhancedglance.smartspace.provider

import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceBold
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceTimers
import dev.dawnofwar911.enhancedglance.smartspace.glance.LauncherVisibility
import dev.dawnofwar911.enhancedglance.smartspace.glance.googlehome.GoogleHomeCredentials
import dev.dawnofwar911.enhancedglance.smartspace.glance.googlehome.GoogleHomeTimers
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceAction
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import dev.dawnofwar911.enhancedglance.widget.GlanceWidgetProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Fold Launcher: Google Home / Nest speaker timers on At a Glance, read straight from the
 * speakers on the home Wi-Fi (no Home Assistant). "Kitchen timer · 4:32", ticking every second.
 *
 * Polls every 60 s while the home screen is in front, every 5 s once a timer is under 2 minutes,
 * and not at all off Wi-Fi, signed out, or while another app is open.
 *
 * Enhanced Glance: "while the home screen is in front" is the poll window ([LauncherVisibility]):
 * a minute every 15 min, while the app is open, and while a launcher has the Glance API bound.
 * The last timers polled stay on the widget between windows (a running one counts down with a
 * Chronometer); a ringing one goes after GlanceTimers.RINGING_GRACE_MS.
 */
class GoogleHomeTimerProvider(context: Context) :
    SmartspaceDataSource(
        context,
        R.string.smartspace_google_home_timers,
        GlancePrefs.googleHomeTimers,
    ) {

    private val icon = Icon.createWithResource(context, R.drawable.ic_smartspace_timer)
    private val credentials = GoogleHomeCredentials.get(context)
    private val repository = GoogleHomeTimers.get(context)

    private val onWifi: Flow<Boolean> = callbackFlow {
        val cm = context.getSystemService<ConnectivityManager>()
        if (cm == null) {
            trySend(false)
            awaitClose {}
            return@callbackFlow
        }
        fun isLan(caps: NetworkCapabilities?) = caps != null &&
            (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                trySend(isLan(networkCapabilities))
            }

            override fun onLost(network: Network) {
                trySend(false)
            }
        }
        trySend(runCatching { isLan(cm.getNetworkCapabilities(cm.activeNetwork)) }.getOrDefault(false))
        runCatching { cm.registerDefaultNetworkCallback(callback) }
        awaitClose { runCatching { cm.unregisterNetworkCallback(callback) } }
    }.distinctUntilChanged()

    /** The timers from the last poll, as (speaker timer, Glance timer). */
    @Volatile private var timers: List<Pair<GoogleHomeTimers.Timer, GlanceTimers.Timer>> = emptyList()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var live: Job? = null

    @OptIn(ExperimentalCoroutinesApi::class)
    @Synchronized
    override fun startLive() {
        if (live?.isActive == true) return
        live = scope.launch {
            combine(credentials.signedIn, LauncherVisibility.visible, onWifi, GlancePrefs.get(context).flow(GlancePrefs.googleHomeTimers)) {
                    signedIn, visible, wifi, enabled ->
                signedIn && visible && wifi && enabled
            }
                .distinctUntilChanged()
                .collectLatest { active -> if (active) polling() }
        }
    }

    /** Origami's polling loop; the widget counts down between polls, so it only stores and redraws. */
    private suspend fun polling() {
        while (true) {
            val next = try {
                val speakerTimers = repository.poll()
                val polledAt = System.currentTimeMillis()
                val polled = speakerTimers.mapNotNull { toGlance(it, polledAt) }
                if (polled.map { it.second } != timers.map { it.second }) {
                    timers = polled
                    GlanceWidgetProvider.requestUpdate(context)
                }
                pollInterval(polled, polledAt)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.d(TAG, "Speaker poll failed: ${e.javaClass.simpleName}")
                SLOW_POLL_MS
            }
            delay(next)
        }
    }

    override suspend fun snapshot(env: Env): Snapshot {
        startLive()
        val now = System.currentTimeMillis()
        val all = timers
        val urgent = GlanceTimers.mostUrgent(all.map { it.second }, now)
        val entry = all.firstOrNull { it.second == urgent }
        val target = entry?.let { buildTarget(it.first, it.second, now) }
        val endsAt = entry?.second?.endsAt
        val redrawAt = when {
            endsAt == null -> null
            endsAt > now -> minOf(endsAt + 50, now + 60_000L)
            else -> endsAt + GlanceTimers.RINGING_GRACE_MS
        }
        return Snapshot(listOfNotNull(target), redrawAt = redrawAt)
    }

    private fun pollInterval(timers: List<Pair<GoogleHomeTimers.Timer, GlanceTimers.Timer>>, now: Long): Long {
        val soon = timers.any { (_, t) ->
            when (val state = GlanceTimers.stateOf(t, now)) {
                is GlanceTimers.State.Running -> state.remainingMs < GlanceTimers.FAST_POLL_BELOW_MS
                GlanceTimers.State.Ringing -> true
                else -> false
            }
        }
        return if (soon) FAST_POLL_MS else SLOW_POLL_MS
    }

    private fun toGlance(t: GoogleHomeTimers.Timer, now: Long): Pair<GoogleHomeTimers.Timer, GlanceTimers.Timer>? {
        val key = "${t.speakerId}:${t.timer.id}"
        val timer = when {
            t.timer.isRunning -> GlanceTimers.Timer(key, t.timer.label, endsAt = t.timer.fireTime ?: return null)
            t.timer.isPaused -> GlanceTimers.Timer(key, t.timer.label, endsAt = null, pausedRemaining = t.timer.remainingMs)
            t.timer.isRinging -> GlanceTimers.Timer(key, t.timer.label, endsAt = t.timer.fireTime ?: (now - 1))
            else -> return null
        }
        return t to timer
    }

    private fun buildTarget(speaker: GoogleHomeTimers.Timer, timer: GlanceTimers.Timer, now: Long): SmartspaceTarget? {
        val state = GlanceTimers.stateOf(timer, now) ?: return null
        val name = timer.label?.let {
            context.getString(R.string.smartspace_speaker_timer_labelled, speaker.speakerName, it)
        } ?: context.getString(R.string.smartspace_speaker_timer, speaker.speakerName)
        val title = when (state) {
            is GlanceTimers.State.Running -> context.getString(
                R.string.smartspace_speaker_timer_running,
                name,
                GlanceTimers.formatRemaining(state.remainingMs),
            )
            is GlanceTimers.State.Paused -> context.getString(
                R.string.smartspace_timer_paused,
                name,
                GlanceTimers.formatRemaining(state.remainingMs),
            )
            GlanceTimers.State.Ringing -> context.getString(R.string.smartspace_timer_done, name)
        }
        return SmartspaceTarget(
            id = "speakerTimer-${timer.key}",
            headerAction = SmartspaceAction(
                id = "speakerTimerAction-${timer.key}",
                icon = icon,
                title = title,
                intent = homeAppIntent(),
                extras = Bundle().apply {
                    putLong(GlanceTimers.EXTRA_ENDS_AT, timer.endsAt ?: -1L)
                    putBoolean(GlanceTimers.EXTRA_FROM_SPEAKER, true)
                    // Enhanced Glance: the 1-row widget counts the time left down with a Chronometer
                    if (state is GlanceTimers.State.Running) {
                        putString(
                            GlanceTimers.EXTRA_TITLE_FORMAT,
                            GlanceTimers.chronometerFormat { context.getString(R.string.smartspace_speaker_timer_running, name, it) },
                        )
                    }
                },
            ),
            score = GlanceTimers.SCORE,
            featureType = SmartspaceTarget.FeatureType.FEATURE_TIMER,
            bold = GlanceBold.timerInfo(context, timer, state, speaker.speakerName, now), // Fold
            wide = GlanceWide.Detail.Rows(listOf(GlanceBold.timerRow(context, timer, state, speaker.speakerName))),
        )
    }

    private fun homeAppIntent(): Intent? = context.packageManager
        .getLaunchIntentForPackage(GOOGLE_HOME_PACKAGE)
        ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    override fun requiresSetup(): Boolean =
        !credentials.signedIn.value || !hasLocalNetworkPermission(context)

    companion object {
        private const val TAG = "GoogleHomeTimers"
        private const val FAST_POLL_MS = 5_000L
        private const val SLOW_POLL_MS = 60_000L
        private const val GOOGLE_HOME_PACKAGE = "com.google.android.apps.chromecast.app"
        const val PERMISSION_LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

        /** Android 17 asks apps targeting it for "Nearby devices" before they can reach the LAN. */
        fun needsLocalNetworkPermission() = Build.VERSION.SDK_INT >= 37

        fun hasLocalNetworkPermission(context: Context) = !needsLocalNetworkPermission() ||
            ContextCompat.checkSelfPermission(context, PERMISSION_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED
    }
}
