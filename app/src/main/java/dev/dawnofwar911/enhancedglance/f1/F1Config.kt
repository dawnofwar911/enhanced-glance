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

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import dev.dawnofwar911.enhancedglance.f1.core.F1AlertKind
import dev.dawnofwar911.enhancedglance.f1.core.F1Follow
import dev.dawnofwar911.enhancedglance.f1.core.F1LiveField
import dev.dawnofwar911.enhancedglance.f1.core.F1Plan
import dev.dawnofwar911.enhancedglance.f1.core.F1Settings
import dev.dawnofwar911.enhancedglance.f1.core.F1Tap
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get

/** Reads the F1 settings (GlancePrefs' f1* keys) into the core's [F1Settings]. */
object F1Config {
    private const val HOUR = 60 * 60_000L

    fun read(prefs: Preferences): F1Settings = F1Settings(
        follow = F1Follow(prefs[GlancePrefs.f1FollowDrivers], prefs[GlancePrefs.f1FollowTeams]),
        sessions = prefs[GlancePrefs.f1Sessions],
        countdownLeadMs = F1Settings.countdownLead(prefs[GlancePrefs.f1Countdown]),
        liveCard = prefs[GlancePrefs.f1LiveCard],
        resultsMs = (prefs[GlancePrefs.f1ResultsHours].coerceAtLeast(0) * HOUR).coerceAtMost(F1Plan.RESULTS_MAX_MS),
        liveFields = prefs[GlancePrefs.f1LiveFields].mapNotNull { F1LiveField.of(it) }.toSet(),
        alerts = prefs[GlancePrefs.f1Alerts].mapNotNull { F1AlertKind.of(it) }.toSet(),
        tap = F1Tap.of(prefs[GlancePrefs.f1Tap]),
    )

    suspend fun read(context: Context): F1Settings = read(GlancePrefs.get(context).snapshot())

    /** The F1 source is on at all. */
    suspend fun enabled(context: Context): Boolean = GlancePrefs.get(context).snapshot()[GlancePrefs.f1]
}
