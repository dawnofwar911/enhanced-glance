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

package dev.dawnofwar911.enhancedglance.smartspace.glance

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Fold Launcher: whether the home screen is in front, so At a Glance sources that cost network or
 * battery only work while someone can see them.
 *
 * Enhanced Glance: a widget can't tell when the home screen is in front, so the same sources
 * (Google Home speaker timers, Cast and Home Assistant now playing) work inside a "poll window"
 * instead, open while any of these holds it:
 * - [Reason.JOB]: the 15-minute poll-window job (GlanceScheduler.JOB_POLL_WINDOW), for a minute;
 * - [Reason.APP]: the app's settings are open;
 * - [Reason.LAUNCHER]: a launcher has the native Glance API bound (its At a Glance is showing).
 */
object LauncherVisibility {
    enum class Reason { JOB, APP, LAUNCHER }

    private val holders = mutableSetOf<Reason>()
    private val _visible = MutableStateFlow(false)
    val visible: StateFlow<Boolean> = _visible.asStateFlow()

    @Synchronized
    fun open(reason: Reason) {
        holders += reason
        _visible.value = true
    }

    @Synchronized
    fun close(reason: Reason) {
        holders -= reason
        _visible.value = holders.isNotEmpty()
    }
}
