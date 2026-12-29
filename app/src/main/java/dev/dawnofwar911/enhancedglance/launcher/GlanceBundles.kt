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

package dev.dawnofwar911.enhancedglance.launcher

import android.content.Context
import dev.dawnofwar911.enhancedglance.widget.GlanceButtonActivity
import android.graphics.drawable.Icon
import android.os.Bundle
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceBold
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceAction
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget

/**
 * Launcher mode, native API: the cards as plain Bundles, field for field Origami's
 * SmartspaceTarget / SmartspaceAction / GlanceBold.Info / GlanceButton, so a launcher needs none
 * of this app's classes. The schema is docs/LAUNCHER_API.md; keys are only ever added.
 */
object GlanceBundles {
    const val API_VERSION = 1

    // Feed
    const val KEY_VERSION = "version"
    const val KEY_GENERATION = "generation"
    const val KEY_TARGETS = "targets"

    // Target
    const val KEY_ID = "id"
    const val KEY_SCORE = "score"
    const val KEY_FEATURE_TYPE = "featureType"
    const val KEY_HEADER_ACTION = "headerAction"
    const val KEY_BASE_ACTION = "baseAction"
    const val KEY_BOLD = "bold"
    const val KEY_BUTTONS = "glanceButtons"

    // Action
    const val KEY_ICON = "icon"
    const val KEY_TITLE = "title"
    const val KEY_SUBTITLE = "subtitle"
    const val KEY_CONTENT_DESCRIPTION = "contentDescription"
    const val KEY_PENDING_INTENT = "pendingIntent"

    // Bold
    const val KEY_EYEBROW = "eyebrow"
    const val KEY_HEADLINE = "headline"
    const val KEY_SUPPORT = "support"
    const val KEY_PROGRESS = "progress"
    const val KEY_VISUALS = "visuals"
    const val KEY_VISUAL_STYLE = "visualStyle"
    const val KEY_NUMERIC = "numeric"
    const val KEY_COUNTDOWN_ENDS_AT = "countdownEndsAt"
    const val KEY_PROGRESS_START_AT = "progressStartAt"
    const val KEY_PROGRESS_END_AT = "progressEndAt"

    // Button
    const val KEY_LABEL = "label"
    const val KEY_URL = "url"
    const val KEY_CONFIRM = "confirm"
    const val KEY_HOUSE = "house"

    /** performAction's actionId for a card's button n (0 or 1): pressed without asking. */
    const val ACTION_BUTTON_PREFIX = "button:"

    fun feed(context: Context, targets: List<SmartspaceTarget>, generation: Long): Bundle = Bundle().apply {
        putInt(KEY_VERSION, API_VERSION)
        putLong(KEY_GENERATION, generation)
        putParcelableArrayList(KEY_TARGETS, ArrayList(targets.map { target(context, it) }))
    }

    private fun target(context: Context, t: SmartspaceTarget): Bundle = Bundle().apply {
        putString(KEY_ID, t.id)
        putFloat(KEY_SCORE, t.score)
        putString(KEY_FEATURE_TYPE, t.featureType.name)
        t.headerAction?.let { putBundle(KEY_HEADER_ACTION, action(context, t, it)) }
        t.baseAction?.let { putBundle(KEY_BASE_ACTION, action(context, t, it)) }
        t.bold?.let { putBundle(KEY_BOLD, bold(it)) }
        if (t.glanceButtons.isNotEmpty()) {
            putParcelableArrayList(
                KEY_BUTTONS,
                ArrayList(
                    t.glanceButtons.mapIndexed { i, b ->
                        Bundle().apply {
                            putString(KEY_LABEL, b.label)
                            putString(KEY_URL, b.url)
                            putBoolean(KEY_CONFIRM, b.confirm)
                            // A house player's play/pause/next (Cast or Home Assistant): no url,
                            // pressed inside Enhanced Glance
                            putBoolean(KEY_HOUSE, b.cast != null || b.homeAssistant != null)
                            // Opens Enhanced Glance's own confirm (when asked for) and presses it
                            putParcelable(KEY_PENDING_INTENT, GlanceButtonActivity.pending(context, t.id, i))
                        }
                    },
                ),
            )
        }
    }

    private fun action(context: Context, t: SmartspaceTarget, a: SmartspaceAction): Bundle = Bundle().apply {
        putString(KEY_ID, a.id)
        a.icon?.let { putParcelable(KEY_ICON, it) }
        putCharSequence(KEY_TITLE, a.title)
        a.subtitle?.let { putCharSequence(KEY_SUBTITLE, it) }
        a.contentDescription?.let { putCharSequence(KEY_CONTENT_DESCRIPTION, it) }
        LauncherIntents.pendingFor(context, t, a)?.let { putParcelable(KEY_PENDING_INTENT, it) }
    }

    private fun bold(b: GlanceBold.Info): Bundle = Bundle().apply {
        b.eyebrow?.let { putCharSequence(KEY_EYEBROW, it) }
        b.headline?.let { putCharSequence(KEY_HEADLINE, it) }
        b.support?.let { putCharSequence(KEY_SUPPORT, it) }
        b.progress?.let { putFloat(KEY_PROGRESS, it) }
        if (b.visuals.isNotEmpty()) putParcelableArrayList(KEY_VISUALS, ArrayList<Icon>(b.visuals))
        putString(KEY_VISUAL_STYLE, b.visualStyle.name)
        putBoolean(KEY_NUMERIC, b.numeric)
        b.countdownEndsAt?.let { putLong(KEY_COUNTDOWN_ENDS_AT, it) }
        b.progressStartAt?.let { putLong(KEY_PROGRESS_START_AT, it) }
        b.progressEndAt?.let { putLong(KEY_PROGRESS_END_AT, it) }
    }
}
