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

import dev.dawnofwar911.enhancedglance.units.GlanceUnits
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.Icon
import android.os.BatteryManager
import android.util.Log
import androidx.core.content.getSystemService
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceAction
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceScores
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import dev.dawnofwar911.enhancedglance.util.formatShortElapsedTimeRoundingUpToMinutes
import kotlin.math.abs

// pE-TODO(JimfXJ91): Allow customising on/off behaviour for fast/slow charging
class BatteryStatusProvider(context: Context) :
    SmartspaceDataSource(
        context,
        R.string.smartspace_battery_status,
        GlancePrefs.batteryStatus,
    ) {
    /** Feature Flag:
     *
     * Reports battery charging speed (slow/fast) in title.
     *
     * */
    private val showBatteryChargingSpeedsFlag = false
    private val batteryManager = context.getSystemService<BatteryManager>()

    // Enhanced Glance: Origami follows ACTION_BATTERY_CHANGED; the widget reads the sticky broadcast
    // at each render, redraws on plug/unplug (GlanceScheduler) and every few minutes while charging.
    override suspend fun snapshot(env: Env): Snapshot {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return Snapshot(emptyList())
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val target = targetFor(intent)
        val redrawAt = when {
            status == BatteryManager.BATTERY_STATUS_CHARGING -> env.now + CHARGING_REDRAW_MS
            target != null -> env.now + LOW_REDRAW_MS
            else -> null
        }
        return Snapshot(listOfNotNull(target), redrawAt = redrawAt)
    }

    private fun targetFor(intent: Intent): SmartspaceTarget? {
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING
            val full = status == BatteryManager.BATTERY_STATUS_FULL
            val level = (
                100f *
                    intent.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) /
                    intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                ).toInt()
            val wattage = if (showBatteryChargingSpeedsFlag && charging) getChargingWattage(intent) else 0f
            return getSmartspaceTarget(charging, full, level, wattage)?.let { it.copy(wide = wideInfo(intent, charging, level)) }
    }

    /**
     * Enhanced Glance: the wide card's panel: the level, when it'll be full (charging), what it's
     * charging from and the battery's temperature.
     */
    private fun wideInfo(intent: Intent, charging: Boolean, level: Int): GlanceWide.Detail {
        val remaining = if (charging) computeChargeTimeRemaining() else -1L
        val plugged = when (intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)) {
            BatteryManager.BATTERY_PLUGGED_AC -> R.string.wide_battery_mains
            BatteryManager.BATTERY_PLUGGED_USB -> R.string.wide_battery_usb
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> R.string.wide_battery_wireless
            BatteryManager.BATTERY_PLUGGED_DOCK -> R.string.wide_battery_dock
            else -> null
        }
        val tenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        // Enhanced Glance: the level as a ring (GlanceWideCharts), the other figures beside it.
        return GlanceWide.Detail.Chart(
            chart = GlanceWide.ChartData(kind = GlanceWide.ChartKind.RING, values = listOf(level.toFloat()), low = LOW_LEVEL.toFloat(), min = 0f, max = 100f),
            stats = listOfNotNull(
                if (remaining > 0) {
                    GlanceWide.Stat(
                        value = GlanceUnits.timeFormat(context).format(java.util.Date(System.currentTimeMillis() + remaining)),
                        label = context.getString(R.string.wide_battery_full_at),
                    )
                } else {
                    null
                },
                plugged?.let { GlanceWide.Stat(value = context.getString(it), label = context.getString(R.string.wide_battery_charger)) },
                if (tenths != Int.MIN_VALUE) {
                    GlanceWide.Stat(value = GlanceUnits.temperature(tenths / 10.0), label = context.getString(R.string.wide_battery_temperature))
                } else {
                    null
                },
            ),
        )
    }

    private fun getSmartspaceTarget(charging: Boolean, full: Boolean, level: Int, wattage: Float): SmartspaceTarget? {
        val title = when {
            full || level == 100 -> return null
            showBatteryChargingSpeedsFlag && charging && (wattage >= ChargingPower.FAST) -> context.getString(R.string.smartspace_battery_fast_charging)
            showBatteryChargingSpeedsFlag && charging && (wattage > 0f && wattage <= ChargingPower.SLOW) -> context.getString(R.string.smartspace_battery_slow_charging)
            charging -> context.getString(R.string.smartspace_battery_charging)
            level <= 15 -> context.getString(R.string.smartspace_battery_low)
            else -> return null
        }
        val score = if (level <= 15) {
            SmartspaceScores.SCORE_LOW_BATTERY
        } else {
            SmartspaceScores.SCORE_BATTERY
        }
        val chargingTimeRemaining = computeChargeTimeRemaining()
        val subtitle = if (charging && chargingTimeRemaining > 0) {
            val chargingTime = formatShortElapsedTimeRoundingUpToMinutes(context, chargingTimeRemaining)
            context.getString(
                R.string.battery_charging_percentage_charging_time,
                level,
                chargingTime,
            )
        } else {
            context.getString(R.string.n_percent, level)
        }
        val iconResId = if (charging) R.drawable.ic_charging else R.drawable.ic_battery_low
        return SmartspaceTarget(
            id = "batteryStatus",
            headerAction = SmartspaceAction(
                id = "batteryStatusAction",
                icon = Icon.createWithResource(context, iconResId),
                title = title,
                subtitle = subtitle,
            ),
            score = score,
            featureType = SmartspaceTarget.FeatureType.FEATURE_CALENDAR,
        )
    }

    private fun computeChargeTimeRemaining(): Long {
        return runCatching { batteryManager?.computeChargeTimeRemaining() ?: -1 }.getOrDefault(-1)
    }

    private fun getChargingWattage(intent: Intent): Float {
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        if (!charging) return 0f

        return runCatching {
            val voltageMilliVolts = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)
            val currentMicroAmps = batteryManager?.getLongProperty(
                BatteryManager.BATTERY_PROPERTY_CURRENT_NOW,
            ) ?: Long.MIN_VALUE

            if (voltageMilliVolts <= 0 || currentMicroAmps == Long.MIN_VALUE) return 0f

            // Some devices report negative current when charging
            val currentAmps = abs(currentMicroAmps).toFloat() / 1_000_000f
            val voltageVolts = voltageMilliVolts.toFloat() / 1000f

            val powerWatts = currentAmps * voltageVolts

            Log.d("BatteryStatusProvider", "Power: ${"%.2f".format(powerWatts)}W, Voltage:${voltageVolts}V, Amp: ${currentAmps}A")

            return powerWatts
        }.getOrDefault(0f)
    }

    private companion object {
        const val CHARGING_REDRAW_MS = 5 * 60_000L
        const val LOW_REDRAW_MS = 15 * 60_000L

        /** Enhanced Glance: at or under this level (percent) the wide panel's ring turns red, as the card says the battery is low. */
        const val LOW_LEVEL = 15
    }

    object ChargingPower {

        /* Formula:
              Power (W) = Variation Headroom (%) / 100 * Current (A) * Voltage (V)
           Variation Headroom should be at 90% to compensate for electrical fluctuations or user interferences.
         */

        // 4.5 W = 90% of 5V @ 1A (this is the standard "slow" charging for AOSP)
        const val SLOW = 4.5f

        // 6.75 W = 90% of 5V @ 1.5A (this is the old standard for "fast" charging in AOSP)
        // const val OLD_FAST = 6.75f
        // 18 W = 90% of 9V @ 2.22A (this is the new standard for "fast" charging in AOSP)
        const val FAST = 18f

        // 32.4 W = 90% of 12V @ 3A
        const val VERY_FAST = 32.4f

        // 40.5 W = 90% of 20V @ 3.25A
        const val SUPER_FAST = 40.5f

        // 90 W = 90% of 20V @ 5A
        const val EXTREMELY_FAST = 90f
    }
}
