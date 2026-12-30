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
import android.graphics.drawable.Icon
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.getSystemService
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceAction
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceScores
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import dev.dawnofwar911.enhancedglance.widget.GlanceActionReceiver
import dev.dawnofwar911.enhancedglance.widget.GlanceWidgetProvider
import kotlinx.coroutines.delay

/**
 * Origami's TorchProvider: "Torch is on · Tap to turn off".
 *
 * Enhanced Glance: the torch callback is registered once per process (the notification listener
 * keeps the process alive) and redraws the widget when the torch changes; a render reads the
 * last state. The tap runs through [GlanceActionReceiver].
 */
class TorchProvider(context: Context) :
    SmartspaceDataSource(
        context,
        R.string.smartspace_torch,
        GlancePrefs.torch,
    ) {
    private val cameraManager = context.getSystemService<CameraManager>()

    private val flashCameraIds: Set<String> by lazy {
        val manager = cameraManager ?: return@lazy emptySet()
        runCatching {
            manager.cameraIdList.filter { id ->
                manager.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }.toSet()
        }.getOrDefault(emptySet())
    }

    private val enabledCameraIds = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    @Volatile private var registered = false

    private val callback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(id: String, enabled: Boolean) {
            if (id !in flashCameraIds) return
            val before = enabledCameraIds.isNotEmpty()
            if (enabled) enabledCameraIds.add(id) else enabledCameraIds.remove(id)
            if (!before && enabledCameraIds.isNotEmpty()) onSince = System.currentTimeMillis()
            if (before != enabledCameraIds.isNotEmpty()) GlanceWidgetProvider.requestUpdate(context)
        }

        override fun onTorchModeUnavailable(id: String) {
            if (id !in flashCameraIds) return
            val before = enabledCameraIds.isNotEmpty()
            enabledCameraIds.remove(id)
            if (before != enabledCameraIds.isNotEmpty()) GlanceWidgetProvider.requestUpdate(context)
        }
    }

    /** Registers the torch callback; true when it was registered just now. */
    @Synchronized
    private fun register(): Boolean {
        if (registered) return false
        val manager = cameraManager ?: return false
        if (flashCameraIds.isEmpty()) return false
        return runCatching {
            manager.registerTorchCallback(callback, Handler(Looper.getMainLooper()))
            registered = true
            true
        }.onFailure { Log.w(TAG, "Couldn't listen to the torch", it) }.getOrDefault(false)
    }

    override fun startLive() {
        register()
    }

    override suspend fun snapshot(env: Env): Snapshot {
        // Android reports the current torch state straight after registering.
        if (register()) delay(FIRST_STATE_MS)
        return Snapshot(listOfNotNull(if (enabledCameraIds.isNotEmpty()) getSmartspaceTarget() else null))
    }

    /** Enhanced Glance: when the torch came on (for the wide card's panel), 0 when not seen. */
    @Volatile private var onSince = 0L

    private fun getSmartspaceTarget(): SmartspaceTarget {
        return SmartspaceTarget(
            id = "torchStatus",
            headerAction = SmartspaceAction(
                id = "torchStatusAction",
                icon = Icon.createWithResource(context, R.drawable.ic_flashlight_off),
                title = context.getString(R.string.torch_status_on),
                subtitle = context.getString(R.string.torch_action_off),
                pendingIntent = GlanceActionReceiver.pending(context, GlanceActionReceiver.CODE_TORCH_OFF),
            ),
            score = SmartspaceScores.SCORE_FLASHLIGHT,
            featureType = SmartspaceTarget.FeatureType.FEATURE_FLASHLIGHT,
            // Enhanced Glance: the wide card's panel: since when, and that a tap turns it off
            wide = GlanceWide.Detail.Note(
                title = onSince.takeIf { it > 0 }?.let {
                    context.getString(R.string.wide_torch_on_since, GlanceUnits.timeFormat(context).format(java.util.Date(it)))
                },
                body = context.getString(R.string.wide_torch_tap),
            ),
        )
    }

    /** Origami's onClick: every flash-capable camera's torch off. */
    fun turnOff() {
        val cameraManager = cameraManager ?: return
        try {
            cameraManager.cameraIdList.forEach { cameraId ->
                try {
                    val hasFlash = cameraManager
                        .getCameraCharacteristics(cameraId)
                        .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                    if (hasFlash) {
                        cameraManager.setTorchMode(cameraId, false)
                    }
                } catch (e: CameraAccessException) {
                    Log.e(TAG, "Failed to turn off torch for camera $cameraId: ${e.message}", e)
                }
            }
        } catch (e: CameraAccessException) {
            Log.e(TAG, "Failed to access camera list", e)
        }
    }

    companion object {
        private const val TAG = "TorchProvider"
        private const val FIRST_STATE_MS = 300L
    }
}
