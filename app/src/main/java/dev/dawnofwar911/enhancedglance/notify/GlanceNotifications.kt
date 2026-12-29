/*
 * Copyright (c) 2024, Lawnchair (NotificationManager)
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

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Origami's NotificationManager: the notifications the listener sees, for the sources that read
 * them (timers, now playing, Wallet passes, parcels).
 *
 * Enhanced Glance: fed by the app's own [GlanceNotificationListener] instead of the launcher's.
 * Android keeps that listener bound (and so this process alive) while notification access is on,
 * so the list is current whenever a render asks for it.
 */
object GlanceNotifications {

    private val map = LinkedHashMap<String, StatusBarNotification>()

    private val state = MutableStateFlow(emptyList<StatusBarNotification>())
    val notifications: StateFlow<List<StatusBarNotification>> get() = state

    /** Whether the listener has connected in this process (so [notifications] can be trusted). */
    @Volatile var connected = false
        internal set

    @Synchronized
    internal fun posted(sbn: StatusBarNotification) {
        map[sbn.key] = sbn
        state.value = map.values.toList()
    }

    @Synchronized
    internal fun removed(sbn: StatusBarNotification) {
        map.remove(sbn.key)
        state.value = map.values.toList()
    }

    @Synchronized
    internal fun replaceAll(all: List<StatusBarNotification>) {
        map.clear()
        all.forEach { map[it.key] = it }
        state.value = map.values.toList()
    }

    @Synchronized
    internal fun clear() {
        map.clear()
        state.value = emptyList()
    }

    /** The current notifications, read from the listener when this process hasn't heard from it yet. */
    fun current(): List<StatusBarNotification> {
        if (!connected) {
            GlanceNotificationListener.instance?.let { listener ->
                runCatching { listener.activeNotifications?.toList() }.getOrNull()?.let { replaceAll(it) }
            }
        }
        return notifications.value
    }

    /** Origami's isNotificationServiceEnabled, for this app's listener. */
    fun isAccessGranted(context: Context): Boolean {
        val enabled = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
        val mine = ComponentName(context, GlanceNotificationListener::class.java)
        return enabled.split(':').any { ComponentName.unflattenFromString(it) == mine }
    }

    /** The system's notification access screen, on this app's listener where Android supports it. */
    fun accessIntent(context: Context): android.content.Intent {
        val component = ComponentName(context, GlanceNotificationListener::class.java)
        val detail = android.content.Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component.flattenToString())
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        val resolves = context.packageManager.resolveActivity(detail, PackageManager.MATCH_DEFAULT_ONLY) != null
        return if (resolves) {
            detail
        } else {
            android.content.Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
