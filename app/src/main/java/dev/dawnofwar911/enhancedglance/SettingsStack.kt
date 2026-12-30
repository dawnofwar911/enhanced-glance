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
 * The settings back stack (routes from [SettingsRoutes]), with Enhanced Feed's and Origami's
 * behaviour: one pane on a phone or the cover screen, and on an expanded screen (the unfolded
 * inner screen) the home beside the open page. Pure Kotlin, unit tested on the JVM.
 */
internal object SettingsStack {

    val INITIAL = listOf(SettingsRoutes.HOME)

    /** A page opened from inside another page (Cards › Sport › Football, a search result): it goes on top. */
    fun push(stack: List<String>, route: String): List<String> = when {
        stack.lastOrNull() == route -> stack
        route == SettingsRoutes.HOME -> INITIAL
        else -> stack + route
    }

    /**
     * A category picked on the home, or a page opened from outside its own category (a health
     * check fix, a deep link): it replaces whatever was open below the home, with the pages above
     * it in between, so back walks up the tree (Connections › Google Home goes back to Connections).
     */
    @Suppress("UNUSED_PARAMETER")
    fun openTop(stack: List<String>, route: String): List<String> =
        if (route == SettingsRoutes.HOME) INITIAL else INITIAL + SettingsRoutes.pathOf(route)

    /**
     * The stack after back, or null when back leaves the settings. With [twoPane] the home is
     * always on screen, so back from a category leaves rather than "returning" to the home beside it.
     */
    fun pop(stack: List<String>, twoPane: Boolean): List<String>? {
        if (stack.size <= 1) return null
        val next = stack.dropLast(1)
        if (twoPane && next == INITIAL) return null
        return next
    }

    /** What the second pane shows: the open page, or Cards while only the home is open. */
    fun detail(stack: List<String>): String =
        stack.lastOrNull()?.takeIf { it != SettingsRoutes.HOME } ?: SettingsRoutes.CARDS

    /** For rememberSaveable: the routes joined with commas (no route contains one). */
    fun save(stack: List<String>): String = stack.joinToString(",")

    fun restore(text: String): List<String> =
        text.split(',').filter { it.isNotBlank() }.ifEmpty { INITIAL }.let { if (it.first() == SettingsRoutes.HOME) it else INITIAL + it }
}
