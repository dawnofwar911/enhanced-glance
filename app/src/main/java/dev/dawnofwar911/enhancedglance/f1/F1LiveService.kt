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

import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import android.widget.Toast
import androidx.core.content.ContextCompat
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.f1.core.F1Plan
import dev.dawnofwar911.enhancedglance.f1.core.F1Replay
import dev.dawnofwar911.enhancedglance.f1.core.FeedUpdate
import dev.dawnofwar911.enhancedglance.widget.GlanceWidgetProvider
import java.io.FileNotFoundException
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject

/**
 * Follows a live session for the widget and the alerts: a short-lived foreground service
 * (type specialUse) that runs only from five minutes before a shown session until live timing
 * says it's over, then stops itself. Battery care:
 * - one WebSocket to F1 live timing, no polling and no wake lock; SignalR's 15 s ping is the only
 *   traffic of ours;
 * - with the screen off and no alerts turned on, nothing is looking, so the socket closes until
 *   the screen comes back on (then one Subscribe brings the whole state back);
 * - widget redraws at most every 5 s, none while the screen is off;
 * - reconnects back off (2 s, 5 s, 15 s, 30 s, 60 s); after three failures in a row it polls
 *   OpenF1 every 20 s for five minutes, then tries the socket again;
 * - capped at [MAX_RUN_MS] whatever happens.
 * When Android won't let it start (from the background without an exemption), the widget's
 * refresh job takes over at a slower pace with one-shot snapshots (see F1Provider).
 * Also plays the bundled replay ([ACTION_REPLAY]) through the same state, card and alerts: "Preview
 * a race" in F1 settings at [F1Replay.PREVIEW_SPEED], or Developer options at a chosen speed.
 */
class F1LiveService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var work: Job? = null
    private val screenOn = MutableStateFlow(true)
    private var viaOpenF1 = false
    private var lastNotified = 0L

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val on = intent.action == Intent.ACTION_SCREEN_ON
            screenOn.value = on
            if (on) GlanceWidgetProvider.requestUpdate(context)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        screenOn.value = F1LiveHub.screenOn(this)
        ContextCompat.registerReceiver(
            this,
            screenReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        scope.launch {
            F1LiveHub.version.collect { notifyThrottled() }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val startingReplay = intent?.action == ACTION_REPLAY
        val notification = F1Notifications.live(this, null, F1LiveHub.replay, viaOpenF1 = false, startingReplay = startingReplay)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(F1Notifications.LIVE_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(F1Notifications.LIVE_ID, notification)
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "Couldn't go foreground", e)
            stopSelf()
            return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_STOP -> {
                F1LiveHub.stopReplay(this)
                stopSelf()
            }
            ACTION_REPLAY -> {
                val preview = intent.getBooleanExtra(EXTRA_PREVIEW, false)
                val speed = if (preview) F1Replay.PREVIEW_SPEED else intent.getIntExtra(EXTRA_SPEED, 30).takeIf { it in F1Replay.SPEEDS } ?: 30
                restart { replay(speed, preview) }
            }
            else -> if (work?.isActive != true || F1LiveHub.replay != null) restart { live() }
        }
        return START_NOT_STICKY
    }

    private fun restart(block: suspend () -> Unit) {
        work?.cancel()
        work = scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "F1 live stopped", e)
            }
            stopSelf()
        }
    }

    override fun onDestroy() {
        running = false
        runCatching { unregisterReceiver(screenReceiver) }
        scope.cancel()
        F1LiveHub.end(this)
        GlanceWidgetProvider.requestUpdate(this)
        super.onDestroy()
    }

    /** Whether a shown session is live or about to start, and anything wants it. */
    private suspend fun wanted(): Boolean {
        if (!F1Config.enabled(this)) return false
        val settings = F1Config.read(this)
        val now = System.currentTimeMillis()
        val weekends = F1Repository.weekends(this, network = true, now)
        val info = F1LiveHub.live(this, settings.follow)?.liveInfo()
        return F1Plan.liveWindow(weekends, now, settings, info) != null
    }

    private sealed interface Event {
        data class Full(val result: JsonObject) : Event
        data class Updates(val updates: List<FeedUpdate>) : Event
    }

    private suspend fun live() {
        F1LiveHub.stopReplay(this)
        val started = System.currentTimeMillis()
        val client = F1SignalRClient()
        val events = Channel<Event>(Channel.UNLIMITED)
        // One consumer, so updates apply in the order they arrived.
        scope.launch {
            for (e in events) {
                when (e) {
                    is Event.Full -> F1LiveHub.applyFull(this@F1LiveService, e.result, F1LiveHub.Source.SIGNALR)
                    is Event.Updates -> F1LiveHub.apply(this@F1LiveService, e.updates, F1LiveHub.Source.SIGNALR)
                }
            }
        }
        var connection: F1SignalRClient.Connection? = null
        var closed = CompletableDeferred<Throwable?>()
        var failures = 0
        var openF1Until = 0L
        val poller = F1OpenF1Poller()
        try {
            while (scope.isActive) {
                val now = System.currentTimeMillis()
                if (now - started > MAX_RUN_MS || !wanted()) break
                // Nothing looking and nothing to alert: close until the screen is back on.
                if (!screenOn.value && F1Config.read(this).alerts.isEmpty()) {
                    connection?.close()
                    connection = null
                    withTimeoutOrNull(CHECK_MS) { screenOn.first { it } }
                    continue
                }
                if (now < openF1Until) {
                    viaOpenF1 = true
                    try {
                        F1LiveHub.apply(this, poller.poll(), F1LiveHub.Source.OPENF1)
                    } catch (e: IOException) {
                        Log.d(TAG, "OpenF1 poll failed: ${e.javaClass.simpleName}")
                    }
                    delay(OPENF1_POLL_MS)
                    continue
                }
                viaOpenF1 = false
                if (connection == null || connection.closed) {
                    closed = CompletableDeferred()
                    val signal = closed
                    connection = try {
                        client.connect(
                            object : F1SignalRClient.Listener {
                                override fun onFull(full: JsonObject) {
                                    events.trySend(Event.Full(full))
                                }
                                override fun onUpdates(updates: List<FeedUpdate>) {
                                    events.trySend(Event.Updates(updates))
                                }
                                override fun onClosed(error: Throwable?) {
                                    signal.complete(error ?: IOException("closed"))
                                }
                            },
                        ).also { F1LiveHub.begin(F1LiveHub.Source.SIGNALR) }
                    } catch (e: IOException) {
                        signal.complete(e)
                        null
                    }
                }
                val error = withTimeoutOrNull(CHECK_MS) { closed.await() }
                if (error == null) {
                    failures = 0 // still open after a check period: healthy
                    continue
                }
                connection = null
                failures++
                Log.d(TAG, "Live timing closed (${error.javaClass.simpleName}), failure $failures")
                if (failures >= FAILURES_BEFORE_OPENF1) {
                    failures = 0
                    openF1Until = System.currentTimeMillis() + OPENF1_SPELL_MS
                } else {
                    delay(BACKOFF_MS[(failures - 1).coerceIn(0, BACKOFF_MS.lastIndex)])
                }
            }
        } finally {
            connection?.close()
            events.close()
        }
    }

    private suspend fun replay(speed: Int, preview: Boolean) {
        val replay = try {
            assets.open(REPLAY_ASSET).use { F1Replay.decode(it.readBytes()) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Say so in settings and on screen, not only in the log (main-44 failed silently).
            Log.w(TAG, "Replay data unreadable", e)
            val message = getString(if (e is FileNotFoundException) R.string.f1_replay_missing else R.string.f1_replay_unreadable)
            F1LiveHub.replayFailed(message)
            Handler(Looper.getMainLooper()).post {
                runCatching { Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show() }
            }
            return
        }
        F1LiveHub.startReplay(this, replay, speed, preview)
        val run = F1LiveHub.replay ?: return
        val cursor = F1Replay.Cursor(replay)
        var finishedAt: Long? = null
        while (scope.isActive && F1LiveHub.replay?.startedAt == run.startedAt) {
            val now = System.currentTimeMillis()
            F1LiveHub.apply(this, cursor.next(replay.offsetAt(run.startedAt, speed, now)), F1LiveHub.Source.REPLAY)
            if (cursor.finished && finishedAt == null) {
                finishedAt = now
                F1LiveHub.replayFinished(now)
                GlanceWidgetProvider.requestUpdate(this)
            }
            // The results card stays for a while (the preview: a short fixed time; the developer
            // replay: its hours, sped up like the race, at least a minute), then the replay ends.
            val resultsMs = run.resultsMs(F1Config.read(this).resultsMs)
            if (finishedAt != null && now - finishedAt > resultsMs) break
            delay(REPLAY_TICK_MS)
        }
        F1LiveHub.stopReplay(this)
    }

    private suspend fun notifyThrottled() {
        val now = System.currentTimeMillis()
        if (now - lastNotified < NOTIFY_MS) return
        lastNotified = now
        val settings = F1Config.read(this)
        val live = F1LiveHub.live(this, settings.follow)
        runCatching {
            getSystemService(NotificationManager::class.java)
                ?.notify(F1Notifications.LIVE_ID, F1Notifications.live(this, live, F1LiveHub.replay, viaOpenF1))
        }
    }

    companion object {
        private const val TAG = "F1LiveService"
        const val ACTION_START = "dev.dawnofwar911.enhancedglance.action.F1_LIVE_START"
        const val ACTION_STOP = "dev.dawnofwar911.enhancedglance.action.F1_LIVE_STOP"
        const val ACTION_REPLAY = "dev.dawnofwar911.enhancedglance.action.F1_REPLAY"
        const val EXTRA_SPEED = "speed"
        const val EXTRA_PREVIEW = "preview"
        const val REPLAY_ASSET = F1Replay.ASSET

        private const val MAX_RUN_MS = 4 * 60 * 60_000L
        private const val CHECK_MS = 30_000L
        private const val OPENF1_POLL_MS = 20_000L
        private const val OPENF1_SPELL_MS = 5 * 60_000L
        private const val FAILURES_BEFORE_OPENF1 = 3
        private val BACKOFF_MS = longArrayOf(2_000L, 5_000L, 15_000L, 30_000L, 60_000L)
        private const val NOTIFY_MS = 10_000L
        private const val REPLAY_TICK_MS = 250L

        /** Whether the service runs in this process now. */
        @Volatile var running = false
            private set

        /**
         * Starts following live timing. Android allows it from the foreground, an exact alarm,
         * a notification or widget tap, or with battery optimisation off; otherwise it refuses
         * and this returns false (the refresh job then keeps the card current instead).
         */
        fun tryStart(context: Context): Boolean {
            if (running && F1LiveHub.replay == null) return true
            return try {
                context.startForegroundService(Intent(context, F1LiveService::class.java).setAction(ACTION_START))
                true
            } catch (e: IllegalStateException) {
                Log.d(TAG, "Not allowed to start now: ${e.javaClass.simpleName}")
                false
            } catch (e: SecurityException) {
                Log.d(TAG, "Not allowed to start: ${e.javaClass.simpleName}")
                false
            }
        }

        /** "Preview a race", from F1 settings (the app is in front, so Android lets it start). */
        fun startPreview(context: Context) = start(context, Intent(context, F1LiveService::class.java).setAction(ACTION_REPLAY).putExtra(EXTRA_PREVIEW, true))

        /** The developer replay at [speed], from Developer options. */
        fun startReplay(context: Context, speed: Int) = start(context, Intent(context, F1LiveService::class.java).setAction(ACTION_REPLAY).putExtra(EXTRA_SPEED, speed))

        private fun start(context: Context, intent: Intent) {
            runCatching { context.startForegroundService(intent) }.onFailure { Log.w(TAG, "Couldn't start the replay", it) }
        }

        fun stop(context: Context) {
            if (!running) {
                F1LiveHub.stopReplay(context)
                return
            }
            runCatching { context.startService(Intent(context, F1LiveService::class.java).setAction(ACTION_STOP)) }
        }
    }
}
