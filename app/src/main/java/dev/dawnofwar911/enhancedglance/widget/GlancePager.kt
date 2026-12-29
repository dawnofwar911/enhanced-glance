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

package dev.dawnofwar911.enhancedglance.widget

import android.content.Context

/**
 * Enhanced Glance: which card each paged widget shows. A widget can't tell the app what it shows,
 * so the app decides: every render draws the card kept here, and a page tap moves it.
 *
 * The card is kept by its id, so it stays in view when the ranking reorders the cards. A page
 * picked by hand holds for [HOLD_MS]; after that the next render goes back to the front card, so
 * a card looked at long ago doesn't keep hiding the one the ranker put in front.
 */
object GlancePager {
    private const val FILE = "glance_pager"
    const val HOLD_MS = 5 * 60_000L

    /** The page to draw now, of [ids] (the cards' ids in order); 0 is the front card. */
    fun current(context: Context, widgetId: Int, ids: List<String>, now: Long): Int {
        val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val at = prefs.getLong("at_$widgetId", 0L)
        if (now - at !in 0..HOLD_MS) return 0
        val id = prefs.getString("card_$widgetId", null) ?: return 0
        return ids.indexOf(id).coerceAtLeast(0)
    }

    /** A page tap: the card [id] is now in view on [widgetId]. */
    fun set(context: Context, widgetId: Int, id: String, now: Long) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString("card_$widgetId", id)
            .putLong("at_$widgetId", now)
            .apply()
    }

    fun forget(context: Context, widgetIds: IntArray) {
        val editor = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
        widgetIds.forEach { editor.remove("card_$it").remove("at_$it") }
        editor.apply()
    }
}
