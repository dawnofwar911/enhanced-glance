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

import android.Manifest
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.widget.GlanceWidgetProvider
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceBold
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceAction
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import dev.dawnofwar911.enhancedglance.R

/**
 * Fold Launcher: earbud / headphone battery on At a Glance for a minute after they connect.
 * "Pixel Buds · 80%" (or "· Connected" until the buds report a level).
 *
 * Listens for Bluetooth audio (A2DP, headset, LE Audio) connections and the system's
 * battery-level broadcast. Needs the Nearby devices permission (BLUETOOTH_CONNECT) on Android 12+,
 * so it is off until turned on, and then asks for it through the usual setup card.
 *
 * Enhanced Glance: the broadcasts are received while the process lives (the notification listener
 * keeps it alive) and by a manifest receiver ([HeadphoneReceiver]); the widget redraws as they come
 * and again when the minute is up.
 */
class HeadphoneBatteryProvider(context: Context) :
    SmartspaceDataSource(
        context,
        R.string.smartspace_headphone_battery,
        GlancePrefs.headphoneBattery,
    ) {

    private val icon = Icon.createWithResource(context, R.drawable.ic_smartspace_headphones)

    private data class Connected(
        val address: String,
        val name: String,
        val connectedAt: Long,
        /** 0-100, or -1 while unknown. */
        val level: Int,
    )

    private val filter = IntentFilter().apply {
        addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
        addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
        addAction(ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED)
        addAction(ACTION_BATTERY_LEVEL_CHANGED)
    }

    @Volatile private var connected: Connected? = null

    @Volatile private var registered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = onBroadcast(intent)
    }

    /** A Bluetooth broadcast, from the registered receiver or the manifest one. */
    fun onBroadcast(intent: Intent) {
        if (!hasPermission()) return
        val (before, next) = synchronized(this) {
            val before = connected
            before to reduce(before, intent).also { connected = it }
        }
        if (next != before) GlanceWidgetProvider.requestUpdate(context)
    }

    @Synchronized
    private fun register() {
        if (registered || !hasPermission()) return
        runCatching {
            context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            registered = true
        }.onFailure { Log.w(TAG, "Couldn't listen for earbuds", it) }
    }

    override fun startLive() = register()

    override suspend fun snapshot(env: Env): Snapshot {
        register()
        val c = connected ?: return Snapshot(emptyList())
        val until = c.connectedAt + SHOWN_MS
        if (until <= env.now) return Snapshot(emptyList())
        return Snapshot(listOf(buildTarget(c)), redrawAt = until + 50)
    }

    private fun reduce(current: Connected?, intent: Intent): Connected? {
        @Suppress("DEPRECATION")
        val device = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return current
        val address = runCatching { device.address }.getOrNull() ?: return current
        return when (intent.action) {
            ACTION_BATTERY_LEVEL_CHANGED -> {
                val level = intent.getIntExtra(EXTRA_BATTERY_LEVEL, -1)
                if (current != null && current.address == address && level in 0..100) current.copy(level = level) else current
            }
            else -> when (intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)) {
                BluetoothProfile.STATE_CONNECTED ->
                    // A2DP and headset both report the same buds; keep the first connection time.
                    if (current != null && current.address == address) {
                        current.copy(level = current.level.takeIf { it >= 0 } ?: batteryLevelOf(device))
                    } else {
                        Connected(address, nameOf(device), System.currentTimeMillis(), batteryLevelOf(device))
                    }
                BluetoothProfile.STATE_DISCONNECTED -> if (current?.address == address) null else current
                else -> current
            }
        }
    }

    private fun buildTarget(connected: Connected): SmartspaceTarget {
        val state = if (connected.level >= 0) {
            context.getString(R.string.n_percent, connected.level)
        } else {
            context.getString(R.string.smartspace_headphones_connected)
        }
        return SmartspaceTarget(
            id = "headphones-${connected.address}",
            headerAction = SmartspaceAction(
                id = "headphonesAction-${connected.address}",
                icon = icon,
                title = context.getString(R.string.smartspace_headphones_battery, connected.name, state),
                intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            ),
            score = SCORE,
            featureType = SmartspaceTarget.FeatureType.FEATURE_PAIRED_DEVICE_STATE,
            // Fold: 2-row Glance: the earbuds above, the charge in big numerals with its level as a track
            bold = GlanceBold.Info(
                eyebrow = connected.name,
                headline = state,
                support = null,
                progress = connected.level.takeIf { it >= 0 }?.let { it / 100f },
                numeric = connected.level >= 0,
            ),
        )
    }

    override fun sample(now: Long): List<SmartspaceTarget> =
        listOf(buildTarget(Connected("sample", context.getString(R.string.smartspace_sample_buds), now, 80)))

    private fun nameOf(device: BluetoothDevice): String = try {
        val alias = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) device.alias else null
        (alias ?: device.name)?.takeIf { it.isNotBlank() } ?: context.getString(R.string.smartspace_headphones)
    } catch (e: SecurityException) {
        context.getString(R.string.smartspace_headphones)
    }

    /** BluetoothDevice.getBatteryLevel() is hidden; read it reflectively and fall back to the broadcast. */
    private fun batteryLevelOf(device: BluetoothDevice): Int = runCatching {
        val level = BluetoothDevice::class.java.getMethod("getBatteryLevel").invoke(device) as Int
        level.takeIf { it in 0..100 } ?: -1
    }.onFailure { Log.d(TAG, "getBatteryLevel unavailable: ${it.javaClass.simpleName}") }
        .getOrDefault(-1)

    private fun hasPermission(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    override fun requiresSetup(): Boolean = !hasPermission()

    // Enhanced Glance: asked for on the permissions screen, with the system dialog (Origami's way)
    override val setupPermission: String = Manifest.permission.BLUETOOTH_CONNECT

    companion object {
        private const val TAG = "HeadphoneBattery"

        /** Above calendar events, below a flight about to leave (9.8). */
        const val SCORE = 8f
        const val SHOWN_MS = 60_000L

        // Hidden/newer constants, spelled out so they compile on every SDK level we support.
        const val ACTION_BATTERY_LEVEL_CHANGED = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"
        const val EXTRA_BATTERY_LEVEL = "android.bluetooth.device.extra.BATTERY_LEVEL"
        const val ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED = "android.bluetooth.action.LE_AUDIO_CONNECTION_STATE_CHANGED"
    }
}

/** Enhanced Glance: earbud broadcasts Android still delivers to a manifest receiver. */
class HeadphoneReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        SmartspaceProvider.get(context.applicationContext).source<HeadphoneBatteryProvider>()?.onBroadcast(intent)
    }
}
