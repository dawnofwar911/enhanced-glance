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

package dev.dawnofwar911.enhancedglance.widget

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.annotation.SuppressLint
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.core.content.ContextCompat
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.smartspace.glance.FootballLive
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceFootball

/**
 * Enhanced Glance: a quiet foreground service that keeps a followed match live on a placed widget.
 *
 * A widget host doesn't tell Enhanced Glance when it is on screen, and JobScheduler won't run a
 * one-off job every 25 s for an app the user rarely opens (standby-bucket quotas), so while a
 * followed match is in its live window and a widget is placed, this service gives
 * [FootballLive]'s loop a process. Type specialUse (live sports score on the home screen; not a
 * data transfer, so not dataSync, which also has a daily cap since Android 15). It:
 *
 * - pauses the loop while the screen is off and fetches again the moment it comes on;
 * - stops itself when the live window ends (full time + 5 min), and after [GlanceFootball.MAX_MATCH_MS]
 *   whatever the feed says;
 * - posts a minimum-importance, silent notification with the score (Android requires one; it
 *   shows in the drawer only if Enhanced Glance may post notifications).
 *
 * Starting a foreground service from the background is allowed only with an exemption, so it is
 * started from an exact alarm 5 min before kick-off ([armKickOff], an exact alarm carries a
 * temporary allowance to start one), or directly when allowed (app open, unrestricted battery).
 * If neither works the widget falls back to the one-off job; Origami's app mode never needs this
 * service (its binding keeps the loop going while its At a Glance is on screen).
 */
class FootballLiveService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var receiverRegistered = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> FootballLive.setScreenOn(true)
                Intent.ACTION_SCREEN_OFF -> FootballLive.setScreenOn(false)
            }
        }
    }

    private val giveUp = Runnable {
        Log.i(TAG, "match ran too long, stopping")
        stopSelf()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            val notification = notification(this, FootballLive.summary)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                // specialUse is Android 14+; before it a typeless foreground service is allowed.
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: RuntimeException) {
            // Not allowed to run in the foreground now: the one-off job keeps the widget going.
            Log.w(TAG, "couldn't go foreground: ${e.javaClass.simpleName}")
            stopSelf()
            return START_NOT_STICKY
        }
        running = true
        if (!receiverRegistered) {
            ContextCompat.registerReceiver(
                this,
                screenReceiver,
                IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_ON)
                    addAction(Intent.ACTION_SCREEN_OFF)
                    addAction(Intent.ACTION_USER_PRESENT)
                },
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            receiverRegistered = true
        }
        FootballLive.setScreenOn(getSystemService(PowerManager::class.java)?.isInteractive != false)
        FootballLive.setServiceRunning(true)
        handler.removeCallbacks(giveUp)
        handler.postDelayed(giveUp, GlanceFootball.MAX_MATCH_MS)
        // A render decides whether a match is live; it starts the loop or stops this service.
        GlanceWidgetProvider.requestUpdate(this)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        handler.removeCallbacks(giveUp)
        if (receiverRegistered) {
            runCatching { unregisterReceiver(screenReceiver) }
            receiverRegistered = false
        }
        FootballLive.setServiceRunning(false)
        FootballLive.setScreenOn(true)
        super.onDestroy()
    }

    companion object {
        private const val TAG = "FootballLiveService"
        private const val CHANNEL_ID = "football_live"
        private const val NOTIFICATION_ID = 2201
        private const val KICK_OFF_LEAD_MS = 5 * 60_000L

        @Volatile
        var running = false
            private set

        @Volatile
        private var shown: String? = null

        /** The kick-off the alarm is booked for, so a render doesn't re-book it every time. */
        @Volatile
        private var armed: String? = null

        /** Whether a widget is placed (the only surface that needs the service). */
        private fun hasWidget(context: Context): Boolean = runCatching {
            AppWidgetManager.getInstance(context)
                .getAppWidgetIds(ComponentName(context, GlanceWidgetProvider::class.java)).isNotEmpty()
        }.getOrDefault(false)

        private fun intent(context: Context) = Intent(context, FootballLiveService::class.java)

        /** A match is in its live window: start the service for a widget, or refresh its notification. */
        fun onLive(context: Context, summary: String?) {
            if (running) {
                if (summary != shown) {
                    shown = summary
                    context.getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, notification(context, summary))
                }
                return
            }
            if (!hasWidget(context)) return
            try {
                context.startForegroundService(intent(context))
            } catch (e: IllegalStateException) {
                // ForegroundServiceStartNotAllowedException: no exemption right now.
                Log.d(TAG, "not allowed to start from the background; the kick-off alarm or the job covers it")
            } catch (e: SecurityException) {
                Log.d(TAG, "couldn't start: ${e.javaClass.simpleName}")
            }
        }

        fun stop(context: Context) {
            if (running) context.stopService(intent(context))
        }

        /**
         * Books (or, with null, cancels) the exact, non-waking alarm that starts the service 5 min
         * before [kickOff]. Only with a widget placed and exact alarms allowed (USE_EXACT_ALARM,
         * granted at install). An exact alarm's PendingIntent may start a foreground service.
         */
        // USE_EXACT_ALARM (granted at install) is declared and canScheduleExactAlarms() is checked;
        // lint only knows SCHEDULE_EXACT_ALARM.
        @SuppressLint("MissingPermission")
        fun armKickOff(context: Context, kickOff: Long?) {
            val widget = hasWidget(context)
            val key = "$kickOff/$widget"
            if (key == armed) return
            armed = key
            val alarms = context.getSystemService(AlarmManager::class.java) ?: return
            val pending = PendingIntent.getForegroundService(
                context,
                0,
                intent(context),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val at = kickOff?.minus(KICK_OFF_LEAD_MS)
            if (at == null || at <= System.currentTimeMillis() || !widget || !alarms.canScheduleExactAlarms()) {
                alarms.cancel(pending)
                return
            }
            try {
                alarms.setExact(AlarmManager.RTC, at, pending)
            } catch (e: SecurityException) {
                Log.d(TAG, "exact alarm refused")
            }
        }

        private fun notification(context: Context, summary: String?): Notification {
            val manager = context.getSystemService(NotificationManager::class.java)
            if (manager?.getNotificationChannel(CHANNEL_ID) == null) {
                manager?.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, context.getString(R.string.football_live_channel), NotificationManager.IMPORTANCE_MIN).apply {
                        description = context.getString(R.string.football_live_channel_description)
                        setShowBadge(false)
                        setSound(null, null)
                        enableVibration(false)
                    },
                )
            }
            return Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_smartspace_football)
                .setContentTitle(summary ?: context.getString(R.string.football_live_title))
                .setContentText(context.getString(R.string.football_live_text))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_STATUS)
                .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_DEFERRED)
                .build()
        }
    }
}
