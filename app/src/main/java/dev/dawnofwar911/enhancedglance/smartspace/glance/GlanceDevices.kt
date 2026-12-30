/*
 * Copyright (c) 2026 dawnofwar911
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

/**
 * Enhanced Glance: connected Bluetooth devices and their battery, for the earbuds & watch card.
 * Origami's earbuds card showed one pair for a minute after they connected; this keeps every
 * connected earbud and watch and adds a low-battery nudge that stays while the level is at or
 * under the threshold. Pure Kotlin (Bluetooth classes as plain ints), unit tested in
 * GlanceDevicesTest.
 */
object GlanceDevices {
    /** How long the "just connected" card shows (Origami's minute). */
    const val CONNECTED_MS = 60_000L
    const val DEFAULT_LOW = 20

    // android.bluetooth.BluetoothClass values, spelled out so this stays plain Kotlin.
    private const val MAJOR_AUDIO_VIDEO = 0x0400
    private const val MAJOR_WEARABLE = 0x0700
    private const val WEARABLE_WRIST_WATCH = 0x0704

    enum class Kind { EARBUDS, WATCH, OTHER }

    /** From BluetoothClass.majorDeviceClass / deviceClass; an audio profile connecting means earbuds whatever the class. */
    fun kindOf(majorClass: Int?, deviceClass: Int?, audioProfile: Boolean): Kind = when {
        audioProfile -> Kind.EARBUDS
        deviceClass == WEARABLE_WRIST_WATCH || majorClass == MAJOR_WEARABLE -> Kind.WATCH
        majorClass == MAJOR_AUDIO_VIDEO -> Kind.EARBUDS
        else -> Kind.OTHER
    }

    data class Device(
        val address: String,
        val name: String,
        val kind: Kind,
        /** When it connected; 0 when it was already connected when first seen (no "connected" card). */
        val connectedAt: Long,
        /** 0-100, or -1 while unknown. */
        val level: Int,
    )

    /** A device connected (again). Keeps the first connection time when two profiles report the same device. */
    fun connected(devices: Map<String, Device>, device: Device): Map<String, Device> {
        val old = devices[device.address]
        val merged = if (old != null) {
            old.copy(
                kind = if (old.kind == Kind.OTHER) device.kind else old.kind,
                level = device.level.takeIf { it in 0..100 } ?: old.level,
            )
        } else {
            device
        }
        return devices + (device.address to merged)
    }

    fun level(devices: Map<String, Device>, address: String, level: Int): Map<String, Device> {
        val old = devices[address] ?: return devices
        if (level !in 0..100) return devices
        return devices + (address to old.copy(level = level))
    }

    fun disconnected(devices: Map<String, Device>, address: String): Map<String, Device> = devices - address

    enum class Reason { CONNECTED, LOW }

    data class Card(val device: Device, val reason: Reason)

    /**
     * What to show: a device that connected in the last minute (earbuds and watches), and any
     * device at or under [lowThreshold] (0 turns the nudge off). Watches only when [watches].
     * Low battery first, then the newest connection.
     */
    fun cards(devices: Collection<Device>, now: Long, lowThreshold: Int, watches: Boolean): List<Card> =
        devices.filter { it.kind == Kind.EARBUDS || (it.kind == Kind.WATCH && watches) }
            .mapNotNull { d ->
                when {
                    lowThreshold > 0 && d.level in 0..lowThreshold -> Card(d, Reason.LOW)
                    d.connectedAt > 0 && now - d.connectedAt in 0 until CONNECTED_MS -> Card(d, Reason.CONNECTED)
                    else -> null
                }
            }
            .sortedWith(compareByDescending<Card> { it.reason == Reason.LOW }.thenByDescending { it.device.connectedAt })

    /** When the next "connected" card times out, for a redraw. */
    fun nextChange(devices: Collection<Device>, now: Long): Long? =
        devices.map { it.connectedAt + CONNECTED_MS }.filter { it > now }.minOrNull()
}
