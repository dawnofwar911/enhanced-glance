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

import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.SettingsActivity
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceAction
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceScores
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget

/**
 * Origami's OnboardingProvider: a first card until the settings have been opened once.
 *
 * Enhanced Glance: the launcher's two steps ("swipe up to open the app drawer", "long-press the
 * home screen for settings") don't apply to a widget, so it is one card, reworded: "Welcome to
 * Enhanced Glance · Tap to choose what it shows", opening the app's settings. Same setting key.
 */
class OnboardingProvider(context: Context) :
    SmartspaceDataSource(
        context,
        R.string.smartspace_onboarding,
        GlancePrefs.onboarding,
    ) {

    private val settingsPendingIntent: PendingIntent = PendingIntent.getActivity(
        context,
        REQUEST_CODE_SETTINGS,
        Intent(context, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    override suspend fun snapshot(env: Env): Snapshot {
        if (env.prefs[GlancePrefs.hasOpenedSettings]) return Snapshot(emptyList())
        return Snapshot(
            listOf(
                SmartspaceTarget(
                    id = "onboarding-settings",
                    headerAction = SmartspaceAction(
                        id = "onboarding-settings-action",
                        icon = Icon.createWithResource(context, R.drawable.ic_lightbulb),
                        title = context.getString(R.string.onboarding_welcome),
                        subtitle = context.getString(R.string.onboarding_open_settings_subtitle),
                        pendingIntent = settingsPendingIntent,
                    ),
                    score = SmartspaceScores.SCORE_ONBOARDING,
                    featureType = SmartspaceTarget.FeatureType.FEATURE_ONBOARDING,
                    wide = GlanceWide.Detail.Note(title = null, body = context.getString(R.string.wide_onboarding)),
                ),
            ),
        )
    }

    companion object {
        private const val REQUEST_CODE_SETTINGS = 1
    }
}
