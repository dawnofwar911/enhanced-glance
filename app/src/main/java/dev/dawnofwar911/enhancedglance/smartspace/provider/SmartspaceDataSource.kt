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

import android.content.Context
import androidx.annotation.StringRes
import androidx.datastore.preferences.core.Preferences
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget

/**
 * One At a Glance source (Origami's SmartspaceDataSource).
 *
 * Enhanced Glance: a widget has no process that lives between updates, so a source can't hold
 * a Flow open. Instead each render asks every enabled source for a [Snapshot]: its cards now,
 * when they next change on their own ([Snapshot.redrawAt], scheduled with AlarmManager) and when
 * it next wants the network ([Snapshot.fetchAt], scheduled with JobScheduler). The card building
 * itself is Origami's, unchanged.
 */
abstract class SmartspaceDataSource(
    val context: Context,
    @StringRes val providerName: Int,
    val enabledPref: GlancePrefs.Pref<Boolean>,
) {
    open val isAvailable: Boolean = true
    open val disabledTargets: List<SmartspaceTarget> = emptyList()

    /**
     * Enhanced Glance: answers before the other sources, which can then read what it decided
     * (leave-by: the calendar leaves its event out). Origami gets this from a shared StateFlow.
     */
    open val runsFirst: Boolean = false

    /** Enhanced Glance: whether it reads the network (fetched in refresh jobs, cached for redraws). */
    open val usesNetwork: Boolean = false

    /**
     * What a render gives a source. [network] is false for a redraw, true in a refresh job.
     * Enhanced Glance: [liveNetwork] is a redraw that may fetch live data only (a live match,
     * FootballLive's loop): other sources read their caches as in any redraw.
     */
    class Env(val now: Long, val network: Boolean, val prefs: Preferences, val liveNetwork: Boolean = false)

    data class Snapshot(
        val targets: List<SmartspaceTarget>,
        /** Wall-clock millis the cards next change by themselves (a countdown ticks, a phase ends). */
        val redrawAt: Long? = null,
        /** Wall-clock millis this source next wants fresh data from the network. */
        val fetchAt: Long? = null,
    )

    abstract suspend fun snapshot(env: Env): Snapshot

    open fun requiresSetup(): Boolean = false

    /** Enhanced Glance: [requiresSetup] for a source whose setup depends on another setting. */
    open fun requiresSetup(prefs: Preferences): Boolean = requiresSetup()

    /**
     * Enhanced Glance: start listening for changes (torch, media sessions, Bluetooth) so the widget
     * redraws as they happen. Called while the process is kept alive (the notification listener is
     * bound, the app is open); a source that listens to nothing leaves it empty.
     */
    open fun startLive() {}

    /** The runtime permission this source's setup asks for, offered on the permissions screen. */
    open val setupPermission: String? = null

    /**
     * Fold: made-up cards showing what this source looks like, for "Preview cards" in settings.
     * Return realistic content; the preview marks them as samples and makes them untappable.
     */
    open fun sample(now: Long): List<SmartspaceTarget> = emptyList()

    data class State(
        val targets: List<SmartspaceTarget> = emptyList(),
        val requiresSetup: List<SmartspaceDataSource> = emptyList(),
    ) {
        operator fun plus(other: State): State {
            return State(
                targets = this.targets + other.targets,
                requiresSetup = this.requiresSetup + other.requiresSetup,
            )
        }
    }
}

/** Enhanced Glance: the next minute boundary after [now] (Origami's minute ticks land 50 ms after it). */
internal fun nextMinute(now: Long): Long = now - now % 60_000L + 60_000L + 50
