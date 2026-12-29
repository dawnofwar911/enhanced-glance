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

package dev.dawnofwar911.enhancedglance.f1

import android.content.Context
import android.os.PowerManager
import android.util.Log
import dev.dawnofwar911.enhancedglance.f1.core.F1Alerts
import dev.dawnofwar911.enhancedglance.f1.core.F1Follow
import dev.dawnofwar911.enhancedglance.f1.core.F1Live
import dev.dawnofwar911.enhancedglance.f1.core.F1Replay
import dev.dawnofwar911.enhancedglance.f1.core.F1State
import dev.dawnofwar911.enhancedglance.f1.core.FeedUpdate
import dev.dawnofwar911.enhancedglance.widget.GlanceWidgetProvider
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/**
 * The one live F1 state in the process, whoever feeds it: the live service's socket, OpenF1
 * polls, a job-mode snapshot, or a replay (Preview a race, Developer options). Each change re-derives [F1Live], posts the
 * alerts it brings (each id once, remembered across processes), and redraws the widget, at
 * most every 10 s (1.5 s in a replay) and not while the screen is off (the screen coming on
 * redraws).
 * The state is saved now and then, so a redraw in a fresh process still has it.
 */
object F1LiveHub {
    private const val TAG = "F1LiveHub"
    private const val REDRAW_MS = 10_000L
    private const val REPLAY_REDRAW_MS = 1_500L
    private const val PERSIST_MS = 60_000L
    /** A saved state older than this is a past session's, not live. */
    private const val SAVED_MAX_AGE_MS = 18 * 60 * 60_000L
    private const val POSTED_PREFS = "f1_alerts_posted"
    private const val POSTED_KEY = "ids"
    private const val POSTED_MAX = 300

    enum class Source { NONE, SIGNALR, OPENF1, SNAPSHOT, REPLAY }

    /**
     * A replay playing through the hub: [preview] for "Preview a race" in F1 settings, false for
     * the developer replay. Both are labelled "Replay" on the card and in notifications.
     */
    data class ReplayRun(
        val replay: F1Replay,
        val startedAt: Long,
        val speed: Int,
        val finishedAt: Long? = null,
        val preview: Boolean = false,
    ) {
        /** How long the results card stays once the race is over, before the replay ends. */
        fun resultsMs(settingsResultsMs: Long): Long =
            if (preview) F1Replay.PREVIEW_RESULTS_MS else (settingsResultsMs / speed).coerceAtLeast(60_000L)

        /** The meeting as the card and notifications name it ("Abu Dhabi GP"). */
        fun meetingName(live: F1Live?): String = F1Replay.shortMeeting(live?.meeting, replay.name)
    }

    private val lock = Any()
    private var state: F1State? = null
    private var loaded = false
    private var previous: F1Live? = null
    private var lastRedraw = 0L
    private var lastPersist = 0L
    private var pendingRedraw: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile var source: Source = Source.NONE
        private set

    @Volatile var replay: ReplayRun? = null
        private set

    /** Why the last replay couldn't start (its data missing or unreadable); null once one starts. */
    @Volatile var replayError: String? = null
        private set

    private val versionFlow = MutableStateFlow(0L)

    /** Bumped on every change: the live notification and the standings screen follow it. */
    val version: StateFlow<Long> get() = versionFlow

    /** The current state: in memory, else the saved one when recent. Null when nothing is known. */
    fun state(context: Context): F1State? = synchronized(lock) {
        if (state == null && !loaded) {
            loaded = true
            state = load(context)
            state?.let { s -> previous = runCatching { F1Live.from(s) }.getOrNull() }
        }
        state
    }

    fun live(context: Context, follow: F1Follow): F1Live? = state(context)?.let { F1Live.from(it, follow) }

    /** A new feed starts: the live service connecting (the Subscribe answer replaces everything anyway). */
    fun begin(source: Source) {
        this.source = source
    }

    suspend fun applyFull(context: Context, result: JsonObject, source: Source) {
        synchronized(lock) {
            val s = state ?: F1State().also { state = it }
            s.applyFull(result, System.currentTimeMillis())
            loaded = true
            this.source = source
        }
        changed(context)
    }

    suspend fun apply(context: Context, updates: List<FeedUpdate>, source: Source) {
        if (updates.isEmpty()) return
        synchronized(lock) {
            if (state == null && !loaded) {
                loaded = true
                state = load(context)
            }
            val s = state ?: F1State().also { state = it }
            s.applyAll(updates, System.currentTimeMillis())
            this.source = source
        }
        changed(context)
    }

    /** A replay takes over the state (the saved live state is left alone). */
    fun startReplay(context: Context, replay: F1Replay, speed: Int, preview: Boolean) {
        replayError = null
        synchronized(lock) {
            this.replay = ReplayRun(replay, System.currentTimeMillis(), speed, preview = preview)
            state = F1State(replay.initial)
            loaded = true
            previous = F1Live.from(state!!)
            source = Source.REPLAY
        }
        GlanceWidgetProvider.requestUpdate(context)
    }

    /** The replay couldn't start: settings show [message] on the preview row and in Developer options. */
    fun replayFailed(message: String) {
        replayError = message
        versionFlow.value++
    }

    fun replayFinished(at: Long) {
        replay = replay?.copy(finishedAt = replay?.finishedAt ?: at)
    }

    fun stopReplay(context: Context) {
        synchronized(lock) {
            if (replay == null) return
            replay = null
            state = null
            loaded = false
            previous = null
            source = Source.NONE
        }
        versionFlow.value++
        GlanceWidgetProvider.requestUpdate(context)
    }

    /** The live service stopped: keep the state for the results card, saved for later processes. */
    fun end(context: Context) {
        synchronized(lock) { state?.let { save(context, it) } }
        source = Source.NONE
        versionFlow.value++
    }

    private suspend fun changed(context: Context) {
        val settings = F1Config.read(context)
        val run = replay
        val (current, prev) = synchronized(lock) {
            val s = state ?: return
            val c = F1Live.from(s, settings.follow)
            val p = previous
            previous = c
            c to p
        }
        val alerts = F1Alerts.diff(prev, current, settings.alerts)
        if (alerts.isNotEmpty()) {
            val prefs = context.getSharedPreferences(POSTED_PREFS, Context.MODE_PRIVATE)
            val posted = LinkedHashSet(prefs.getStringSet(POSTED_KEY, emptySet()).orEmpty())
            for (alert in alerts) {
                // A replay may be watched again: its alerts are remembered for that run only.
                val id = if (run != null) "replay-${run.startedAt}-${alert.id}" else alert.id
                if (!posted.add(id)) continue
                F1Notifications.alert(context, alert, current, id, replay = run != null)
            }
            if (run == null) prefs.edit().putStringSet(POSTED_KEY, posted.toList().takeLast(POSTED_MAX).toSet()).apply()
        }
        val now = System.currentTimeMillis()
        if (run == null && now - lastPersist >= PERSIST_MS) {
            lastPersist = now
            synchronized(lock) { state?.let { save(context, it) } }
        }
        versionFlow.value++
        redrawSoon(context, if (run != null) REPLAY_REDRAW_MS else REDRAW_MS)
    }

    /** Redraws now, or once the interval since the last redraw is up; nothing while the screen is off. */
    private fun redrawSoon(context: Context, interval: Long) {
        if (!screenOn(context)) return
        val now = System.currentTimeMillis()
        val wait = lastRedraw + interval - now
        if (wait <= 0) {
            lastRedraw = now
            GlanceWidgetProvider.requestUpdate(context)
        } else if (pendingRedraw?.isActive != true) {
            pendingRedraw = scope.launch {
                delay(wait)
                lastRedraw = System.currentTimeMillis()
                GlanceWidgetProvider.requestUpdate(context)
            }
        }
    }

    fun screenOn(context: Context): Boolean = context.getSystemService(PowerManager::class.java)?.isInteractive != false

    private fun file(context: Context) = File(context.filesDir, "f1_live_state.json")

    private fun save(context: Context, s: F1State) {
        runCatching { file(context).writeText(s.toJson()) }.onFailure { Log.d(TAG, "Couldn't save the live state", it) }
    }

    private fun load(context: Context): F1State? {
        val f = file(context)
        if (!f.exists() || System.currentTimeMillis() - f.lastModified() > SAVED_MAX_AGE_MS) return null
        return runCatching { F1State.fromJson(f.readText()) }.getOrNull()
    }
}
