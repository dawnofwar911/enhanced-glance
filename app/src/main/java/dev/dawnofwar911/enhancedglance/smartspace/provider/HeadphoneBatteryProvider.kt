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

import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWidePanels
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide
import android.Manifest
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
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
import androidx.core.content.getSystemService
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceBold
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceDevices
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceAction
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import dev.dawnofwar911.enhancedglance.widget.GlanceWidgetProvider

/**
 * Fold Launcher: earbud / headphone battery on At a Glance for a minute after they connect.
 * "Pixel Buds · 80%" (or "· Connected" until the buds report a level).
 *
 * Listens for Bluetooth audio (A2DP, headset, LE Audio) connections and the system's
 * battery-level broadcast. Needs the Nearby devices permission (BLUETOOTH_CONNECT) on Android 12+,
 * so it is off until turned on, and then asks for it through the usual setup card.
 *
 * Enhanced Glance: earbuds and watches ([GlanceDevices]). Every connected earbud and watch is
 * tracked (audio profiles, plus ACL connections for watches and other non-audio devices, plus the
 * bonded devices already connected when the app starts), and a low-battery nudge ("Watch · 15% ·
 * low") stays while one is at or under the threshold in settings. A level is only known when
 * Android's Bluetooth stack reports one (HFP / LE Audio battery, the GATT Battery Service); many
 * Wear OS watches report theirs only to their companion app, so they show no level here. The
 * broadcasts are received while the process lives (the notification listener keeps it alive) and
 * by a manifest receiver ([HeadphoneReceiver]); the widget redraws as they come.
 */
class HeadphoneBatteryProvider(context: Context) :
    SmartspaceDataSource(
        context,
        R.string.smartspace_headphone_battery,
        GlancePrefs.headphoneBattery,
    ) {

    private val budsIcon = Icon.createWithResource(context, R.drawable.ic_smartspace_headphones)
    private val watchIcon = Icon.createWithResource(context, R.drawable.ic_smartspace_watch)

    private val filter = IntentFilter().apply {
        addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
        addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
        addAction(ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED)
        addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
        addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
        addAction(ACTION_BATTERY_LEVEL_CHANGED)
    }

    @Volatile private var devices: Map<String, GlanceDevices.Device> = emptyMap()

    @Volatile private var registered = false

    @Volatile private var scanned = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = onBroadcast(intent)
    }

    /** A Bluetooth broadcast, from the registered receiver or the manifest one. */
    fun onBroadcast(intent: Intent) {
        if (!hasPermission()) return
        val changed = synchronized(this) {
            val before = devices
            devices = reduce(before, intent)
            devices != before
        }
        if (changed) GlanceWidgetProvider.requestUpdate(context)
    }

    @Synchronized
    private fun register() {
        if (registered || !hasPermission()) return
        runCatching {
            context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            registered = true
        }.onFailure { Log.w(TAG, "Couldn't listen for earbuds", it) }
    }

    /** Once per process: bonded earbuds and watches that are already connected (no "connected" card for them). */
    @Synchronized
    private fun scanConnected() {
        if (scanned || !hasPermission()) return
        scanned = true
        runCatching {
            val adapter = context.getSystemService<BluetoothManager>()?.adapter ?: return
            adapter.bondedDevices.orEmpty().filter { isConnected(it) }.forEach { device ->
                val kind = kindOf(device, audioProfile = false)
                if (kind != GlanceDevices.Kind.OTHER) {
                    devices = GlanceDevices.connected(devices, deviceOf(device, kind, connectedAt = 0L))
                }
            }
        }.onFailure { Log.d(TAG, "Couldn't list connected devices: ${it.javaClass.simpleName}") }
    }

    override fun startLive() {
        register()
        scanConnected()
    }

    override suspend fun snapshot(env: Env): Snapshot {
        register()
        scanConnected()
        val now = env.now
        val all = devices.values
        val cards = GlanceDevices.cards(all, now, lowThreshold(env), watches = env.prefs[GlancePrefs.deviceBatteryWatch])
        // Enhanced Glance: each card's wide panel shows every connected device's level.
        val levels = all.filter { it.level >= 0 }.sortedBy { it.connectedAt }.map { it.name to it.level }
        val low = lowThreshold(env)
        return Snapshot(cards.map { buildTarget(it, levels, low) }, redrawAt = GlanceDevices.nextChange(all, now)?.plus(50))
    }

    private fun lowThreshold(env: Env): Int =
        if (env.prefs[GlancePrefs.deviceBatteryLowNudge]) env.prefs[GlancePrefs.deviceBatteryLow] else 0

    private fun reduce(current: Map<String, GlanceDevices.Device>, intent: Intent): Map<String, GlanceDevices.Device> {
        val device = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return current
        val address = runCatching { device.address }.getOrNull() ?: return current
        return when (intent.action) {
            ACTION_BATTERY_LEVEL_CHANGED -> GlanceDevices.level(current, address, intent.getIntExtra(EXTRA_BATTERY_LEVEL, -1))
            BluetoothDevice.ACTION_ACL_CONNECTED -> {
                val kind = kindOf(device, audioProfile = false)
                if (kind == GlanceDevices.Kind.OTHER) current else GlanceDevices.connected(current, deviceOf(device, kind, System.currentTimeMillis()))
            }
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> GlanceDevices.disconnected(current, address)
            else -> when (intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)) {
                BluetoothProfile.STATE_CONNECTED ->
                    // A2DP and headset both report the same buds; GlanceDevices keeps the first connection time.
                    GlanceDevices.connected(current, deviceOf(device, GlanceDevices.Kind.EARBUDS, System.currentTimeMillis()))
                BluetoothProfile.STATE_DISCONNECTED -> GlanceDevices.disconnected(current, address)
                else -> current
            }
        }
    }

    private fun deviceOf(device: BluetoothDevice, kind: GlanceDevices.Kind, connectedAt: Long) =
        GlanceDevices.Device(device.address, nameOf(device, kind), kind, connectedAt, batteryLevelOf(device))

    private fun kindOf(device: BluetoothDevice, audioProfile: Boolean): GlanceDevices.Kind = try {
        val cls = device.bluetoothClass
        GlanceDevices.kindOf(cls?.majorDeviceClass, cls?.deviceClass, audioProfile)
    } catch (e: SecurityException) {
        GlanceDevices.kindOf(null, null, audioProfile)
    }

    private fun buildTarget(card: GlanceDevices.Card, levels: List<Pair<String, Int>> = emptyList(), lowAt: Int = 0): SmartspaceTarget {
        val d = card.device
        val low = card.reason == GlanceDevices.Reason.LOW
        val percent = if (d.level >= 0) context.getString(R.string.n_percent, d.level) else null
        val state = when {
            percent == null -> context.getString(R.string.smartspace_headphones_connected)
            low -> context.getString(R.string.device_battery_low_state, percent)
            else -> percent
        }
        val watch = d.kind == GlanceDevices.Kind.WATCH
        return SmartspaceTarget(
            id = "headphones-${d.address}",
            headerAction = SmartspaceAction(
                id = "headphonesAction-${d.address}-${card.reason}",
                icon = if (watch) watchIcon else budsIcon,
                title = context.getString(R.string.smartspace_headphones_battery, d.name, state),
                subtitle = if (low) context.getString(R.string.device_battery_charge) else null,
                intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            ),
            score = if (low) SCORE_LOW else SCORE,
            featureType = SmartspaceTarget.FeatureType.FEATURE_PAIRED_DEVICE_STATE,
            // Fold: 2-row Glance: the device above, the charge in big numerals with its level as a track
            bold = GlanceBold.Info(
                eyebrow = if (low) context.getString(R.string.device_battery_low_eyebrow, d.name) else d.name,
                headline = percent ?: state,
                support = if (low) context.getString(R.string.device_battery_charge) else null,
                progress = d.level.takeIf { it >= 0 }?.let { it / 100f },
                numeric = d.level >= 0,
            ),
            wide = levels.takeIf { it.size >= 2 }?.let { GlanceWide.Detail.Stats(GlanceWidePanels.levelStats(it, lowAt)) },
        )
    }

    override fun sample(now: Long): List<SmartspaceTarget> = listOf(
        buildTarget(
            GlanceDevices.Card(GlanceDevices.Device("sample", context.getString(R.string.smartspace_sample_buds), GlanceDevices.Kind.EARBUDS, now, 80), GlanceDevices.Reason.CONNECTED),
            listOf(context.getString(R.string.smartspace_sample_buds) to 80, context.getString(R.string.device_sample_watch) to 15),
            20,
        ),
        buildTarget(
            GlanceDevices.Card(GlanceDevices.Device("sample-watch", context.getString(R.string.device_sample_watch), GlanceDevices.Kind.WATCH, 0, 15), GlanceDevices.Reason.LOW),
            listOf(context.getString(R.string.smartspace_sample_buds) to 80, context.getString(R.string.device_sample_watch) to 15),
            20,
        ),
    )

    private fun nameOf(device: BluetoothDevice, kind: GlanceDevices.Kind): String {
        val fallback = context.getString(if (kind == GlanceDevices.Kind.WATCH) R.string.device_watch else R.string.smartspace_headphones)
        return try {
            val alias = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) device.alias else null
            (alias ?: device.name)?.takeIf { it.isNotBlank() } ?: fallback
        } catch (e: SecurityException) {
            fallback
        }
    }

    /** BluetoothDevice.getBatteryLevel() is hidden; read it reflectively and fall back to the broadcast. */
    private fun batteryLevelOf(device: BluetoothDevice): Int = runCatching {
        val level = BluetoothDevice::class.java.getMethod("getBatteryLevel").invoke(device) as Int
        level.takeIf { it in 0..100 } ?: -1
    }.onFailure { Log.d(TAG, "getBatteryLevel unavailable: ${it.javaClass.simpleName}") }
        .getOrDefault(-1)

    /** BluetoothDevice.isConnected() is hidden too. */
    private fun isConnected(device: BluetoothDevice): Boolean = runCatching {
        BluetoothDevice::class.java.getMethod("isConnected").invoke(device) as Boolean
    }.getOrDefault(false)

    private fun hasPermission(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    override fun requiresSetup(): Boolean = !hasPermission()

    // Enhanced Glance: asked for on the permissions screen, with the system dialog (Origami's way)
    override val setupPermission: String = Manifest.permission.BLUETOOTH_CONNECT

    companion object {
        private const val TAG = "HeadphoneBattery"

        /** Above calendar events, below a flight about to leave (9.8). */
        const val SCORE = 8f
        /** Enhanced Glance: a low battery, for as long as it lasts: above most cards, below a just-connected pair. */
        const val SCORE_LOW = 6f
        const val SHOWN_MS = GlanceDevices.CONNECTED_MS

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
