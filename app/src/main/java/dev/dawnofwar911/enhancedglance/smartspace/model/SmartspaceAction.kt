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

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Bundle
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceSubtitle

data class SmartspaceAction(
    val id: String,
    val icon: Icon? = null,
    val title: CharSequence,
    val subtitle: CharSequence? = null,
    val contentDescription: CharSequence? = null,
    val pendingIntent: PendingIntent? = null,
    val intent: Intent? = null,
    val onClick: Runnable? = null,
    val extras: Bundle? = null,
    /**
     * Enhanced Glance: [subtitle] as whole pieces with priorities and short forms, so it can be
     * fitted to the room it is drawn in without "…" ([GlanceSubtitle]). Used only while
     * [GlanceSubtitle.join] of them is still exactly [subtitle] (see [fittableSubtitle]).
     */
    val subtitleParts: List<GlanceSubtitle.Part>? = null,
)

/** The subtitle's parts when they still describe it, else null (the subtitle is drawn as it is). */
val SmartspaceAction.fittableSubtitle: List<GlanceSubtitle.Part>?
    get() = GlanceSubtitle.partsFor(subtitle, subtitleParts)

/** What the card can be counted on to show of its subtitle (all but the parts that may be dropped). */
val SmartspaceAction.shownSubtitle: CharSequence?
    get() = fittableSubtitle?.let { GlanceSubtitle.shown(it) } ?: subtitle

/** An action whose subtitle is [parts], joined in full, with the parts kept for fitting. */
fun SmartspaceAction.withSubtitle(parts: List<GlanceSubtitle.Part?>): SmartspaceAction {
    val list = parts.filterNotNull()
    return copy(subtitle = GlanceSubtitle.join(list).ifEmpty { null }, subtitleParts = list.ifEmpty { null })
}

val SmartspaceAction?.hasIntent get() = this != null && (intent != null || pendingIntent != null || onClick != null)
