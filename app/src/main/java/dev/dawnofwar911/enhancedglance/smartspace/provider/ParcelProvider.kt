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

import dev.dawnofwar911.enhancedglance.smartspace.model.withSubtitle
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceSubtitle
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.graphics.drawable.Icon
import android.service.notification.StatusBarNotification
import dev.dawnofwar911.enhancedglance.notify.GlanceNotifications
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceNotices
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceAction
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import dev.dawnofwar911.enhancedglance.R
import java.util.Calendar

/**
 * Fold Launcher: parcels on At a Glance, from delivery apps' notifications.
 * "Parcel arriving today · DPD" while one is out for delivery; "Parcel delivered · Evri" for
 * two hours after it lands. Tap opens the app's own notification.
 *
 * Enhanced Glance: reads the app's own notification listener, like [TimerProvider]; without
 * notification access it simply shows nothing. The widget redraws when a card's time runs out.
 */
class ParcelProvider(context: Context) :
    SmartspaceDataSource(
        context,
        R.string.smartspace_parcels,
        GlancePrefs.parcels,
    ) {

    private val icon = Icon.createWithResource(context, R.drawable.ic_smartspace_parcel)
    private data class Parcel(
        val key: String,
        val carrier: String,
        val state: GlanceNotices.ParcelState,
        val expiresAt: Long,
        val contentIntent: PendingIntent?,
    )

    override suspend fun snapshot(env: Env): Snapshot {
        val now = env.now
        val live = GlanceNotifications.current().mapNotNull { parse(it) }.filter { it.expiresAt > now }
        return Snapshot(buildTargets(live), redrawAt = live.minOfOrNull { it.expiresAt }?.plus(50))
    }

    private fun parse(sbn: StatusBarNotification): Parcel? {
        val carrier = GlanceNotices.PARCEL_APPS[sbn.packageName] ?: return null
        val n = sbn.notification ?: return null
        if ((n.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return null
        val text = listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT, Notification.EXTRA_BIG_TEXT, Notification.EXTRA_SUB_TEXT)
            .mapNotNull { n.extras.getCharSequence(it)?.toString() }
            .joinToString(" ")
        val state = GlanceNotices.parcelState(text) ?: return null
        val posted = sbn.postTime
        val expiresAt = when (state) {
            GlanceNotices.ParcelState.DELIVERED -> posted + GlanceNotices.DELIVERED_SHOWN_MS
            GlanceNotices.ParcelState.ARRIVING_TODAY -> endOfDay(posted)
        }
        return Parcel(sbn.key, carrier, state, expiresAt, n.contentIntent)
    }

    private fun buildTargets(parcels: List<Parcel>): List<SmartspaceTarget> {
        val arriving = parcels.filter { it.state == GlanceNotices.ParcelState.ARRIVING_TODAY }
        val delivered = parcels.filter { it.state == GlanceNotices.ParcelState.DELIVERED }
        return listOfNotNull(
            card(arriving, GlanceNotices.SCORE_PARCEL_TODAY, R.string.smartspace_parcel_today, R.plurals.smartspace_parcels_today, delivered),
            card(delivered, GlanceNotices.SCORE_PARCEL_DELIVERED, R.string.smartspace_parcel_delivered, R.plurals.smartspace_parcels_delivered, arriving),
        )
    }

    /** One card per state: "Parcel arriving today · DPD", or "2 parcels arriving today" with the carriers below. */
    private fun card(parcels: List<Parcel>, score: Float, oneRes: Int, manyRes: Int, others: List<Parcel> = emptyList()): SmartspaceTarget? {
        val first = parcels.firstOrNull() ?: return null
        val carriers = parcels.map { it.carrier }.distinct()
        // Enhanced Glance: the carriers as parts, so the later ones go whole when room is short.
        val (title, parts) = if (parcels.size == 1) {
            context.getString(oneRes, first.carrier) to emptyList()
        } else {
            context.resources.getQuantityString(manyRes, parcels.size, parcels.size) to carriers.map { GlanceSubtitle.part(it) }
        }
        val tag = if (first.state == GlanceNotices.ParcelState.DELIVERED) "delivered" else "today"
        return SmartspaceTarget(
            id = "parcel-$tag",
            headerAction = SmartspaceAction(
                id = "parcelAction-$tag-${first.key}",
                icon = icon,
                title = title,
                pendingIntent = first.contentIntent,
            ).withSubtitle(parts),
            score = score,
            featureType = SmartspaceTarget.FeatureType.FEATURE_PACKAGE_TRACKING,
            wide = steps(first.state, others),
        )
    }

    /**
     * Enhanced Glance: the wide card's panel: ordered, shipped, out for delivery, delivered, with
     * the step this card's parcels are at, and the other card's parcels under it.
     */
    private fun steps(state: GlanceNotices.ParcelState, others: List<Parcel>): GlanceWide.Detail {
        val otherCarriers = others.map { it.carrier }.distinct().joinToString(" · ").ifEmpty { null }
        return GlanceWide.Detail.Steps(
            steps = listOf(R.string.wide_parcel_ordered, R.string.wide_parcel_shipped, R.string.wide_parcel_out, R.string.wide_parcel_delivered)
                .map { context.getString(it) },
            current = if (state == GlanceNotices.ParcelState.DELIVERED) 3 else 2,
            caption = otherCarriers?.let {
                context.getString(
                    if (state == GlanceNotices.ParcelState.DELIVERED) R.string.wide_parcel_also_today else R.string.wide_parcel_also_delivered,
                    it,
                )
            },
        )
    }

    override fun sample(now: Long): List<SmartspaceTarget> = listOfNotNull(
        card(
            listOf(Parcel("sample", "DPD", GlanceNotices.ParcelState.ARRIVING_TODAY, now + 60_000L, null)),
            GlanceNotices.SCORE_PARCEL_TODAY,
            R.string.smartspace_parcel_today,
            R.plurals.smartspace_parcels_today,
        ),
    )

    private fun endOfDay(time: Long): Long = Calendar.getInstance().run {
        timeInMillis = time
        set(Calendar.HOUR_OF_DAY, 23)
        set(Calendar.MINUTE, 59)
        set(Calendar.SECOND, 59)
        timeInMillis
    }
}
