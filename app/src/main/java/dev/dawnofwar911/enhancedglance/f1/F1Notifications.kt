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

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import androidx.core.content.ContextCompat
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.f1.core.F1Alert
import dev.dawnofwar911.enhancedglance.f1.core.F1Live
import dev.dawnofwar911.enhancedglance.f1.core.F1Tap
import dev.dawnofwar911.enhancedglance.f1.core.F1TopEntry
import dev.dawnofwar911.enhancedglance.f1.core.TrackStatus

/** The F1 alert notifications and the live service's ongoing one. */
object F1Notifications {
    const val CHANNEL_ALERTS = "f1_alerts"
    const val CHANNEL_LIVE = "f1_live"
    const val LIVE_ID = 0xF1
    private const val GROUP = "dev.dawnofwar911.enhancedglance.F1"

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ALERTS, context.getString(R.string.f1_channel_alerts), NotificationManager.IMPORTANCE_HIGH)
                .apply { description = context.getString(R.string.f1_channel_alerts_description) },
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_LIVE, context.getString(R.string.f1_channel_live), NotificationManager.IMPORTANCE_MIN)
                .apply {
                    description = context.getString(R.string.f1_channel_live_description)
                    setShowBadge(false)
                },
        )
    }

    /** Android 13 asks for the notification permission; Android 12 lets apps notify by default. */
    fun canNotify(context: Context): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /**
     * Posts one alert; [id] (stable per event) also keys the notification, so a repeat replaces it.
     * An alert from a [replay] is labelled "Replay" in its header, so it's never taken for live.
     */
    suspend fun alert(context: Context, alert: F1Alert, live: F1Live, id: String, replay: Boolean = false) {
        if (!canNotify(context)) return
        ensureChannels(context)
        val tap = F1Config.read(context).tap
        val session = live.sessionName ?: context.getString(R.string.smartspace_f1)
        val meeting = live.meeting?.replace("Grand Prix", "GP")?.trim()
        val (title, text) = when (alert) {
            is F1Alert.SessionStarted -> context.getString(R.string.f1_alert_started, alert.session ?: session) to meeting
            is F1Alert.TrackNeutralised -> {
                val name = trackName(context, alert.status, short = false)
                (alert.lap?.let { context.getString(R.string.f1_alert_track_lap, name, it) } ?: name) to listOfNotNull(session, meeting).joinToString(" · ")
            }
            is F1Alert.PositionChange -> context.getString(if (alert.gained) R.string.f1_alert_up else R.string.f1_alert_down, alert.code, alert.to) to
                listOfNotNull(alert.lap?.let { context.getString(R.string.smartspace_f1_lap, it) }, meeting).joinToString(" · ")
            is F1Alert.Retired -> context.getString(R.string.f1_alert_retired, alert.code) to
                listOfNotNull(alert.lap?.let { context.getString(R.string.smartspace_f1_lap, it) }, meeting).joinToString(" · ")
            is F1Alert.FinalResult -> context.getString(R.string.f1_card_result, alert.session ?: session, meeting ?: "") to
                F1Text.resultLine(
                    context,
                    alert.podium.mapNotNull { car -> car.position?.let { F1TopEntry(it, car.code, car.number, null, car.followed) } },
                    alert.followed,
                )
        }
        val notification = Notification.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_smartspace_flag)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setCategory(Notification.CATEGORY_EVENT)
            .setGroup(GROUP)
            .setAutoCancel(true)
            .setContentIntent(F1Intents.pending(context, tap, requestCode = id.hashCode()))
            .apply { if (replay) setSubText(context.getString(R.string.f1_replay_label)) }
            .build()
        runCatching { context.getSystemService(NotificationManager::class.java)?.notify(id, 1, notification) }
    }

    /**
     * The live service's notification: the session and its lap, with Stop. While a replay plays
     * (or is [startingReplay]) it reads "Previewing Abu Dhabi GP", labelled "Replay", with Stop.
     */
    fun live(context: Context, live: F1Live?, replay: F1LiveHub.ReplayRun?, viaOpenF1: Boolean, startingReplay: Boolean = false): Notification {
        ensureChannels(context)
        val replaying = replay != null || startingReplay
        val title = when {
            replay != null -> context.getString(R.string.f1_preview_title, replay.meetingName(live))
            startingReplay -> context.getString(R.string.f1_preview_starting)
            live?.sessionName != null -> context.getString(R.string.f1_live_title, live.sessionName)
            else -> context.getString(R.string.smartspace_f1)
        }
        val text = live?.let { F1Text.notificationLine(context, it) }?.takeIf { it.isNotBlank() }
            ?: if (replaying) null else context.getString(R.string.f1_live_connecting)
        val stop = PendingIntent.getService(
            context,
            1,
            Intent(context, F1LiveService::class.java).setAction(F1LiveService.ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Builder(context, CHANNEL_LIVE)
            .setSmallIcon(R.drawable.ic_smartspace_flag)
            .setContentTitle(title)
            .setContentText(if (viaOpenF1 && !replaying && text != null) "$text · ${context.getString(R.string.f1_source_openf1)}" else text)
            .apply { if (replaying) setSubText(context.getString(R.string.f1_replay_label)) }
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setGroup(GROUP)
            .setContentIntent(F1Intents.pending(context, F1Tap.STANDINGS, requestCode = 2))
            .addAction(Notification.Action.Builder(Icon.createWithResource(context, R.drawable.ic_smartspace_flag), context.getString(R.string.f1_live_stop), stop).build())
            .build()
    }

    fun trackName(context: Context, status: TrackStatus, short: Boolean): String = context.getString(
        when (status) {
            TrackStatus.SAFETY_CAR -> R.string.f1_track_safety_car
            TrackStatus.VSC -> if (short) R.string.f1_track_vsc_short else R.string.f1_track_vsc
            TrackStatus.VSC_ENDING -> R.string.f1_track_vsc_ending
            TrackStatus.RED_FLAG -> R.string.f1_track_red_flag
            else -> R.string.f1_track_safety_car
        },
    )
}
