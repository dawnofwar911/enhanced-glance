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

import dev.dawnofwar911.enhancedglance.units.GlanceUnits
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.util.Log
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceApi
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceButton
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceCardStore
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceAction
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget

/**
 * Fold Launcher: cards other apps posted through the open At a Glance API
 * (GlanceApi / docs/GLANCE_API.md). Each shows until it expires or its app removes it.
 */
class GlanceApiProvider(context: Context) :
    SmartspaceDataSource(
        context,
        R.string.smartspace_app_cards,
        GlancePrefs.appCards,
    ) {

    private val store = GlanceCardStore.get(context)
    private val icons = mutableMapOf<String, Icon>()

    // Enhanced Glance: Origami watches the store and wakes at the next expiry; the widget reads it
    // at each render, redraws when a card is posted or removed, and at the next expiry.
    override suspend fun snapshot(env: Env): Snapshot {
        val now = env.now
        val cards = store.cards.value
        val live = cards.filter { it.expiresAt == null || it.expiresAt > now }
        if (live.size != cards.size) store.pruneExpired(now)
        // A kind:media card (a TV's Now Playing report) is shown by NowPlayingProvider instead.
        val shown = live.filter { it.media == null }
        return Snapshot(shown.map { toTarget(it) }, redrawAt = shown.mapNotNull { it.expiresAt }.minOrNull()?.plus(50))
    }

    private fun toTarget(card: GlanceApi.Card): SmartspaceTarget = SmartspaceTarget(
        id = "appCard-${card.id}",
        headerAction = SmartspaceAction(
            id = "appCardAction-${card.id}-${card.postedAt}",
            icon = iconFor(card.icon),
            title = card.title,
            subtitle = card.subtitle,
            intent = card.tapUri?.let { tapIntent(context, it) },
        ),
        score = card.score,
        featureType = SmartspaceTarget.FeatureType.FEATURE_REMINDER,
        glanceButtons = card.buttons,
        // Enhanced Glance: the wide card's panel: when it was posted and when it goes
        wide = GlanceWide.Detail.Note(
            title = context.getString(R.string.wide_api_posted, timeOrDay(card.postedAt)),
            body = card.expiresAt?.let { context.getString(R.string.wide_api_expires, timeOrDay(it)) } ?: context.getString(R.string.wide_api_stays),
        ),
    )

    /** "21:30" today, else "Tue 21:30". */
    private fun timeOrDay(t: Long): String {
        val time = GlanceUnits.timeFormat(context).format(java.util.Date(t))
        return if (android.text.format.DateUtils.isToday(t)) time else "${android.text.format.DateFormat.format("EEE", t)} $time"
    }

    override fun sample(now: Long): List<SmartspaceTarget> = listOf(
        toTarget(
            GlanceApi.Card(
                id = "sample",
                title = context.getString(R.string.smartspace_sample_app_card),
                subtitle = context.getString(R.string.smartspace_sample_app_card_subtitle),
                icon = "home",
                score = GlanceApi.SCORE_NORMAL,
                expiresAt = null,
                tapUri = null,
                postedAt = now,
            ),
        ),
        // A card with a button, as Home Assistant would post one.
        toTarget(
            GlanceApi.Card(
                id = "sample-button",
                title = context.getString(R.string.glance_button_sample_title),
                subtitle = context.getString(R.string.smartspace_sample_app_card_subtitle),
                icon = "home",
                score = GlanceApi.SCORE_NORMAL,
                expiresAt = null,
                tapUri = null,
                postedAt = now,
                buttons = listOf(
                    GlanceButton(
                        label = context.getString(R.string.glance_button_sample_label),
                        url = null,
                        confirm = true,
                    ),
                ),
            ),
        ),
    )

    private fun iconFor(name: String?): Icon = icons.getOrPut(name ?: "") {
        val res = when (name) {
            "event" -> R.drawable.ic_smartspace_event
            "timer" -> R.drawable.ic_smartspace_timer
            "flight" -> R.drawable.ic_smartspace_flight
            "parcel" -> R.drawable.ic_smartspace_parcel
            "alarm" -> R.drawable.ic_smartspace_alarm
            "headphones" -> R.drawable.ic_smartspace_headphones
            "ticket" -> R.drawable.ic_smartspace_pass
            "home" -> R.drawable.ic_smartspace_home
            "bell" -> R.drawable.ic_smartspace_bell
            else -> R.drawable.ic_smartspace_info
        }
        Icon.createWithResource(context, res)
    }

    companion object {
        private val BLOCKED_SCHEMES = setOf("intent", "android-app", "content", "file", "javascript", "data")

        /**
         * Only plain VIEW links (https:, geo:, homeassistant:, …) open from a posted card, and never
         * one of the launcher's own screens: the launcher must not become a way for another app to
         * start activities it couldn't start itself.
         */
        fun tapIntent(context: Context, uri: String): Intent? {
            val parsed = runCatching { Uri.parse(uri) }.getOrNull() ?: return null
            val scheme = parsed.scheme?.lowercase() ?: return null
            if (scheme in BLOCKED_SCHEMES) {
                Log.d(GlanceApi.TAG, "Ignoring tap_uri with scheme $scheme")
                return null
            }
            val intent = Intent(Intent.ACTION_VIEW, parsed).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val target = runCatching { context.packageManager.resolveActivity(intent, 0)?.activityInfo?.packageName }.getOrNull()
            if (target == context.packageName) return null
            return intent
        }
    }
}
