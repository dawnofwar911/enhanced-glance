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

import dev.dawnofwar911.core.protocol.GlanceHost

/**
 * "Hosted by Origami" (glance-wide v1, section 3): whether Origami draws this app's cards, and
 * what that means for the widget-only settings (section 3.3). Pure Kotlin, JVM-tested
 * (GlanceHostRuleTest); [OrigamiGlanceHost] reads the provider and keeps the answer.
 */
object GlanceHostRule {

    /**
     * Hosted = Origami is the default home app and its getHost reply ([reply], null when it didn't
     * answer) is version [GlanceHost.VERSION] with hosting on. Anything else: not hosted.
     */
    fun hosted(origamiIsHome: Boolean, reply: Map<String, Any?>?): Boolean {
        if (!origamiIsHome || reply == null) return false
        val version = (reply[GlanceHost.KEY_VERSION] as? Number)?.toInt()
        return version == GlanceHost.VERSION && reply[GlanceHost.KEY_HOSTING] == true
    }

    /** Whether Origami's own wide setting is on ([GlanceHost.KEY_WIDE_ALLOWED]); false when not hosted. */
    fun wideAllowed(origamiIsHome: Boolean, reply: Map<String, Any?>?): Boolean =
        hosted(origamiIsHome, reply) && reply?.get(GlanceHost.KEY_WIDE_ALLOWED) == true

    /** How the widget-only options (section 3.3) are shown. */
    enum class WidgetOptions {
        /** Not hosted: as ever. */
        SHOWN,

        /** Hosted and no Enhanced Glance widget placed: hidden (Origami's settings own them). */
        HIDDEN,

        /** Hosted with a widget placed too: kept, grouped under "Enhanced Glance widget" with a note. */
        GROUPED,
    }

    fun widgetOptions(hosted: Boolean, widgets: Int): WidgetOptions = when {
        !hosted -> WidgetOptions.SHOWN
        widgets > 0 -> WidgetOptions.GROUPED
        else -> WidgetOptions.HIDDEN
    }

    /**
     * The settings search ids (SettingsSearch.OPTIONS) of the widget-only options in section 3.3:
     * Widget › Height, Plate, Plate opacity, Text colour; Moving between cards › Paging, Rotate
     * automatically, Rotate interval; Wide screens › Tile plates.
     */
    val WIDGET_ONLY_OPTIONS = setOf(
        "widget_height",
        "bold_plate",
        "plate_opacity",
        "text_colour",
        "paging",
        "rotate",
        "rotate_interval",
        "wide_plate",
    )

    /**
     * Whose backing sits behind the cards Origami draws while it hosts this app (glance-settings
     * v1, Origami's follow-up of 31 Dec: "hosted + host plate on: EG draws no plate / blur of its
     * own"). Origami's plate (a tint) is the one backing and its small cards the one blur, so the
     * hosted payload (card Bundles, the wide layouts, each card's panel and tiles) never carries a
     * plate, blur, scrim or tile plate of this app's ([HOSTED_BACKING_KEYS] are never sent;
     * GlanceHostRuleTest checks the real payload). The widget's own Plate / Tile plates settings
     * apply to this app's home screen widget only, hosted or not.
     */
    enum class Backing {
        /** Not hosted: this app's widget draws its own plate per its settings. */
        WIDGET,

        /** Hosted, Origami's plate on (frosted or not): Origami's plate is the backing; none of ours. */
        HOST_PLATE,

        /** Hosted, Origami's plate off: no backing at all (Origami's cards only); none of ours. */
        NONE,
    }

    /** [Backing] for [hosted] with Origami's host settings ([plate]; null on an older Origami). */
    fun backing(hosted: Boolean, plate: Boolean?): Backing = when {
        !hosted -> Backing.WIDGET
        plate == true -> Backing.HOST_PLATE
        else -> Backing.NONE
    }

    /** Whether this app draws any backing of its own into what it renders for [backing]: only for its widget. */
    fun drawsOwnBacking(backing: Backing): Boolean = backing == Backing.WIDGET

    /** Payload keys that would be a backing of this app's own; never part of the hosted payload. */
    val HOSTED_BACKING_KEYS = setOf(
        "plate", "plateColor", "plateOpacity", "plateFrosted", "background", "backgroundColor",
        "blur", "blurRadius", "scrim", "frosted", "glass", "tilePlate", "tilePlates", "widePlate",
    )

    /** The search ids shown with [mode]: everything, or everything but [WIDGET_ONLY_OPTIONS] while hidden. */
    fun searchable(id: String, mode: WidgetOptions): Boolean = mode != WidgetOptions.HIDDEN || id !in WIDGET_ONLY_OPTIONS
}
