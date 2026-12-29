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

package dev.dawnofwar911.enhancedglance.smartspace.glance

import android.content.Context
import android.util.Log
import dev.dawnofwar911.enhancedglance.smartspace.provider.FootballProvider
import dev.dawnofwar911.enhancedglance.smartspace.provider.SmartspaceProvider
import dev.dawnofwar911.enhancedglance.widget.FootballLiveService
import dev.dawnofwar911.enhancedglance.widget.GlanceUpdater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Enhanced Glance: keeps a followed match live while someone can see it.
 *
 * Origami's built-in football ran in the launcher, which is alive whenever the home screen shows.
 * Enhanced Glance is a separate app with no process of its own between renders, and its old
 * one-off 60 s job was both pushed back by every redraw and capped by JobScheduler's standby
 * quotas (10 sessions per window in the working-set bucket), so a live card could sit minutes
 * behind. Instead, from 5 min before kick-off until 5 min after full time:
 *
 * - While a launcher has the native API bound (Origami's At a Glance is on screen,
 *   [LauncherVisibility.Reason.LAUNCHER]) the binding keeps this process alive, and this loop
 *   fetches the live match every [GlanceFootball.LIVE_POLL_MS] (25 s) and redraws when the minute
 *   ticks over. A launcher's requestUpdate (home comes back into view) fetches at once ([kick]).
 *   No job, alarm or notification is needed for that, and nothing runs once home is out of view.
 * - With a widget placed, [FootballLiveService] (a quiet specialUse foreground service) gives
 *   the same loop a process while the screen is on; it pauses while the screen is off.
 * - The one-off job stays as the floor under both.
 *
 * Each fetch publishes at once: GlanceUpdater draws the widgets and hands the cards to
 * LauncherFeed, which tells the launcher's listener in the same call.
 */
object FootballLive {
    private const val TAG = "FootballLive"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _active = MutableStateFlow(false)

    /** A followed match is in its live window (5 min before kick-off to 5 min after full time). */
    val active: StateFlow<Boolean> = _active.asStateFlow()

    private val serviceRunning = MutableStateFlow(false)
    private val screenOn = MutableStateFlow(true)
    private val kicks = Channel<Unit>(Channel.CONFLATED)

    @Volatile private var lastLiveFetch = 0L
    @Volatile private var forceFetch = false
    @Volatile private var loop: Job? = null

    /** The live card's title ("Spurs 1–0 Brighton · 18'"), for the service's notification. */
    @Volatile var summary: String? = null
        private set

    /**
     * After each football render: whether a match is in its live window, its card's title, and the
     * next followed kick-off (for the widget service's alarm).
     */
    fun onPass(context: Context, live: Boolean, summary: String?, nextKickOff: Long? = null) {
        val app = context.applicationContext
        this.summary = summary
        FootballLiveService.armKickOff(app, nextKickOff)
        val was = _active.value
        _active.value = live
        if (live) {
            ensureLoop(app)
            FootballLiveService.onLive(app, summary)
        } else if (was) {
            Log.i(TAG, "live window over")
            FootballLiveService.stop(app)
        }
    }

    /** A launcher asked for fresh cards (home came into view): fetch now if a match is live. */
    fun kick() {
        if (!_active.value) return
        forceFetch = true
        kicks.trySend(Unit)
    }

    fun setServiceRunning(running: Boolean) {
        serviceRunning.value = running
        if (running) kick()
    }

    fun setScreenOn(on: Boolean) {
        val was = screenOn.value
        screenOn.value = on
        if (on && !was) kick()
    }

    private fun ensureLoop(app: Context) = synchronized(this) {
        if (loop?.isActive == true) return@synchronized
        loop = scope.launch { run(app) }
    }

    private suspend fun run(app: Context) {
        val canSee = combine(LauncherVisibility.visible, serviceRunning, screenOn) { bound, service, on ->
            bound || (service && on)
        }
        Log.i(TAG, "live loop started")
        try {
            while (_active.value) {
                if (!canSee.first()) {
                    // Nobody can see the cards: wait (no polling) until they can, or the match ends.
                    combine(canSee, _active) { see, live -> see || !live }.first { it }
                    forceFetch = true
                    continue
                }
                val now = System.currentTimeMillis()
                val due = now - lastLiveFetch >= GlanceFootball.LIVE_POLL_MS - 500L ||
                    (forceFetch && now - lastLiveFetch >= GlanceFootball.LIVE_MAX_AGE_MS)
                forceFetch = false
                if (due) {
                    lastLiveFetch = now
                    GlanceUpdater.update(app, network = false, liveNetwork = true)
                } else {
                    // The minute ticked over: redraw from what was fetched.
                    GlanceUpdater.update(app, network = false)
                }
                val after = System.currentTimeMillis()
                val tick = SmartspaceProvider.get(app).source<FootballProvider>()?.nextTick(after)
                val wakeAt = minOf(lastLiveFetch + GlanceFootball.LIVE_POLL_MS, tick ?: Long.MAX_VALUE)
                withTimeoutOrNull((wakeAt - after).coerceIn(1_000L, GlanceFootball.LIVE_POLL_MS)) { kicks.receive() }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "live loop failed", e)
        } finally {
            Log.i(TAG, "live loop stopped")
        }
    }
}
