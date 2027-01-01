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

package dev.dawnofwar911.enhancedglance.notify

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import dev.dawnofwar911.enhancedglance.smartspace.provider.SmartspaceProvider
import dev.dawnofwar911.enhancedglance.widget.GlanceWidgetProvider
import android.os.Handler
import android.os.Looper
import dev.dawnofwar911.enhancedglance.smartspace.glance.PhoneTimerEvents
import dev.dawnofwar911.enhancedglance.smartspace.glance.TimerSources

/**
 * Enhanced Glance: the app's own notification listener, standing in for the launcher's (the one
 * behind notification dots that Origami's sources read). Not a foreground service: Android binds
 * it while notification access is on, which also keeps the process alive, so the sources that
 * listen for changes (torch, media sessions, Bluetooth) start here and redraw the widget as
 * things change.
 */
class GlanceNotificationListener : NotificationListenerService() {

    private val handler = Handler(Looper.getMainLooper())
    private val redraw = Runnable { GlanceWidgetProvider.requestUpdate(applicationContext) }

    override fun onListenerConnected() {
        instance = this
        val all = runCatching { activeNotifications?.toList() }.getOrNull().orEmpty()
        GlanceNotifications.replaceAll(all)
        GlanceNotifications.connected = true
        runCatching { SmartspaceProvider.get(applicationContext).startLive() }
            .onFailure { Log.w(TAG, "Couldn't start live sources", it) }
        scheduleRedraw()
    }

    override fun onListenerDisconnected() {
        GlanceNotifications.connected = false
        GlanceNotifications.clear()
        if (instance === this) instance = null
        scheduleRedraw()
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        GlanceNotifications.connected = false
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        GlanceNotifications.posted(sbn)
        // Enhanced Glance: clock-app / timer-like events for the debug report (PhoneTimerEvents)
        PhoneTimerEvents.recordPosted(applicationContext, sbn)
        if (relevant(sbn)) scheduleRedraw()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        GlanceNotifications.removed(sbn)
        PhoneTimerEvents.recordRemoved(applicationContext, sbn)
        if (relevant(sbn)) scheduleRedraw()
    }

    /** Only notifications a source might read redraw the widget (chat and email don't). */
    private fun relevant(sbn: StatusBarNotification): Boolean {
        val n = sbn.notification ?: return false
        return n.extras?.containsKey(android.app.Notification.EXTRA_MEDIA_SESSION) == true ||
            sbn.packageName in SmartspaceProvider.NOTIFICATION_PACKAGES ||
            TimerSources.mayAffectTimers(sbn.packageName, n.category) ||
            n.category == android.app.Notification.CATEGORY_ALARM ||
            n.category == android.app.Notification.CATEGORY_PROGRESS ||
            PhoneTimerEvents.loggable(sbn) ||
            n.extras?.getBoolean(android.app.Notification.EXTRA_CHRONOMETER_COUNT_DOWN) == true
    }

    /** Coalesces bursts (a clock app re-posting, several parcels) into one redraw. */
    private fun scheduleRedraw() {
        handler.removeCallbacks(redraw)
        handler.postDelayed(redraw, DEBOUNCE_MS)
    }

    companion object {
        private const val TAG = "GlanceListener"
        private const val DEBOUNCE_MS = 400L

        @Volatile var instance: GlanceNotificationListener? = null
            private set
    }
}
