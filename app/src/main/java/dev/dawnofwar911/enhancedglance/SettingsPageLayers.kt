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

package dev.dawnofwar911.enhancedglance

/**
 * Which settings pages are on screen, bottom to top, and what each is doing (docs/SETTINGS.md,
 * "Motion spec"). Every page is drawn under its own key, so a page that changes role keeps its
 * composition: the page drawn behind the back gesture is the very page shown once the gesture
 * commits, and nothing is composed afresh in the handoff (a fresh page can be empty for its first
 * frames while its settings load, which showed as a flash of blank background).
 * Pure, so it is unit tested (SettingsPageLayersTest).
 */
internal object SettingsPageLayers {
    enum class Role { BEHIND, OUTGOING, CURRENT }

    data class Layer<T>(val page: T, val role: Role)

    /**
     * The layers for the open page [route], the page back returns to while a back gesture runs
     * ([behind], else null) and the page the shared-axis switch is leaving ([outgoing], else null).
     */
    fun <T> layers(route: T, behind: T?, outgoing: T?): List<Layer<T>> = buildList {
        if (behind != null && behind != route) add(Layer(behind, Role.BEHIND))
        if (outgoing != null && outgoing != route && outgoing != behind) add(Layer(outgoing, Role.OUTGOING))
        add(Layer(route, Role.CURRENT))
    }

    /**
     * The leaving page's alpha [ms] into the shared-axis switch: always opaque. It is drawn under
     * the arriving page, which fades in over it, so the two cross-fade and no frame shows neither
     * page (fading the old page out first left a frame or two of near-empty background, which
     * read as a flash, and showed the new page's text before its group cards).
     */
    @Suppress("UNUSED_PARAMETER")
    fun outgoingAlpha(ms: Float): Float = 1f

    /** The arriving page's fade-in fraction [ms] into the switch: 0 to 1 over the first [fadeInMs]. */
    fun incomingFraction(ms: Float, fadeInMs: Int): Float = (ms / fadeInMs).coerceIn(0f, 1f)
}
