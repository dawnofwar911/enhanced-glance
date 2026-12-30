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

package dev.dawnofwar911.enhancedglance.smartspace.model

import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceBold
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceButton
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide

data class SmartspaceTarget(
    val id: String,
    val headerAction: SmartspaceAction? = null,
    val baseAction: SmartspaceAction? = null,
    val score: Float = 0f,
    val featureType: FeatureType,
    // Fold: small buttons a posted card (open cards API) shows after its subtitle.
    val glanceButtons: List<GlanceButton> = emptyList(),
    // Fold: what the 2-row Glance's bold layout shows (eyebrow, headline, progress, visuals).
    val bold: GlanceBold.Info? = null,
    // Enhanced Glance: the detail panel the wide layouts show beside the card (widget/wide).
    val wide: GlanceWide.Detail? = null,
    // Enhanced Glance: the source the card came from (its class name; set by SmartspaceProvider),
    // for the wide layouts' pinned tiles.
    val source: String = "",
) {

    enum class FeatureType {
        FEATURE_UNDEFINED,
        FEATURE_WEATHER,
        FEATURE_CALENDAR,
        FEATURE_COMMUTE_TIME,
        FEATURE_FLIGHT,
        FEATURE_TIPS,
        FEATURE_REMINDER,
        FEATURE_ALARM,
        FEATURE_ONBOARDING,
        FEATURE_SPORTS,
        FEATURE_WEATHER_ALERT,
        FEATURE_CONSENT,
        FEATURE_STOCK_PRICE_CHANGE,
        FEATURE_SHOPPING_LIST,
        FEATURE_LOYALTY_CARD,
        FEATURE_MEDIA,
        FEATURE_BEDTIME_ROUTINE,
        FEATURE_FITNESS_TRACKING,
        FEATURE_ETA_MONITORING,
        FEATURE_MISSED_CALL,
        FEATURE_PACKAGE_TRACKING,
        FEATURE_TIMER,
        FEATURE_STOPWATCH,
        FEATURE_UPCOMING_ALARM,
        FEATURE_GAS_STATION_PAYMENT,
        FEATURE_PAIRED_DEVICE_STATE,
        FEATURE_DRIVING_MODE,
        FEATURE_SLEEP_SUMMARY,
        FEATURE_FLASHLIGHT,
        FEATURE_TIME_TO_LEAVE,
        FEATURE_DOORBELL,
        FEATURE_MEDIA_RESUME,
        FEATURE_CROSS_DEVICE_TIMER,
        FEATURE_SEVERE_WEATHER_ALERT,
        FEATURE_HOLIDAY_ALARM,
        FEATURE_SAFETY_CHECK,
        FEATURE_MEDIA_HEADS_UP,
        FEATURE_STEP_COUNTING,
        FEATURE_EARTHQUAKE_ALERT,
        FEATURE_STEP_DATE,
        FEATURE_BLAZE_BUILD_PROGRESS,
        FEATURE_EARTHQUAKE_OCCURRED,
    }
}
