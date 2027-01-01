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
package dev.dawnofwar911.enhancedglance.smartspace.provider

import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWidePanels
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.SettingsActivity
import dev.dawnofwar911.enhancedglance.SettingsRoutes
import dev.dawnofwar911.enhancedglance.countdown.Countdowns
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceBold
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceAction
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import java.time.LocalDate
import java.time.ZoneId

/**
 * Enhanced Glance: your own countdowns ([Countdowns]), set up in Cards › Calendar & travel ›
 * Countdowns. Each date within the lead time ("Show from", 30 days by default) is a card, the
 * soonest three at most: "🏖️ 12 days to Holiday", "Tomorrow: Holiday", "Holiday is today".
 * Redrawn at midnight. Tap opens the Countdowns settings. Birthdays stay their own card.
 */
class CountdownProvider(context: Context) :
    SmartspaceDataSource(
        context,
        R.string.smartspace_countdowns,
        GlancePrefs.countdowns,
    ) {

    private val icon = Icon.createWithResource(context, R.drawable.ic_smartspace_event)

    private val openSettings: PendingIntent by lazy {
        PendingIntent.getActivity(
            context,
            REQUEST_SETTINGS,
            Intent(context, SettingsActivity::class.java)
                .putExtra(SettingsActivity.EXTRA_ROUTE, SettingsRoutes.COUNTDOWNS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    override suspend fun snapshot(env: Env): Snapshot {
        val list = Countdowns.decode(env.prefs[GlancePrefs.countdownList])
        if (list.isEmpty()) return Snapshot(emptyList())
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val due = Countdowns.due(list, today, env.prefs[GlancePrefs.countdownLeadDays])
        val midnight = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() + 50
        val panel = panel(Countdowns.due(list, today, PANEL_LEAD_DAYS))
        return Snapshot(due.map { target(it, today).copy(wide = panel) }, redrawAt = midnight)
    }

    /** Enhanced Glance: the wide card's panel: your soonest countdowns, the days to each on a tonal box. */
    private fun panel(all: List<Countdowns.Due>): GlanceWide.Detail? {
        if (all.size < 2) return null
        return GlanceWide.Detail.Stats(
            GlanceWidePanels.countdownStats(all.map { it.countdown.label to it.days.toInt() }, PANEL_COUNT) { days ->
                context.resources.getQuantityString(R.plurals.wide_days, days, days)
            },
            boxed = true,
        )
    }

    private fun target(due: Countdowns.Due, today: LocalDate): SmartspaceTarget {
        val c = due.countdown
        val title = when (due.days) {
            0L -> context.getString(R.string.countdown_today, c.label)
            1L -> context.getString(R.string.countdown_tomorrow, c.label)
            else -> context.resources.getQuantityString(R.plurals.countdown_days_to, due.days.toInt(), due.days.toInt(), c.label)
        }
        val bold = GlanceBold.Info(
            eyebrow = context.getString(R.string.smartspace_countdowns),
            headline = when (due.days) {
                0L -> context.getString(R.string.countdown_bold_today)
                1L -> context.getString(R.string.countdown_bold_tomorrow)
                else -> context.resources.getQuantityString(R.plurals.countdown_bold_days, due.days.toInt(), due.days.toInt())
            },
            support = c.label,
            numeric = due.days > 1,
        )
        return SmartspaceTarget(
            id = "countdown-${c.id}-${due.on}",
            headerAction = SmartspaceAction(
                id = "countdown-${c.id}-action",
                icon = icon,
                title = title,
                pendingIntent = openSettings,
            ),
            score = score(due.days),
            featureType = SmartspaceTarget.FeatureType.FEATURE_REMINDER,
            bold = bold,
        )
    }

    override fun sample(now: Long): List<SmartspaceTarget> {
        val today = LocalDate.now()
        val c = Countdowns.Countdown("sample", context.getString(R.string.countdown_sample_name), today.plusDays(12), emoji = "🏖️")
        val more = listOf(
            Countdowns.Due(c, c.date, 12),
            Countdowns.Due(Countdowns.Countdown("sample2", context.getString(R.string.wide_sample_anniversary), today.plusDays(27)), today.plusDays(27), 27),
            Countdowns.Due(Countdowns.Countdown("sample3", context.getString(R.string.wide_sample_race), today.plusDays(45)), today.plusDays(45), 45),
        )
        return listOf(target(Countdowns.Due(c, c.date, 12), today).copy(wide = panel(more)))
    }

    private companion object {
        const val REQUEST_SETTINGS = 0x5C00
        /**
         * The wide panel shows countdowns this far off and the soonest [PANEL_COUNT] of them (the
         * contract's 4 figures; each layout shows as many as its width holds).
         */
        const val PANEL_LEAD_DAYS = 3650
        const val PANEL_COUNT = 4
        /** On the day like a birthday (5); further off, a little lower each week, never above the calendar. */
        fun score(days: Long): Float = when {
            days == 0L -> 5f
            days == 1L -> 2.5f
            else -> (2f - days / 30f).coerceAtLeast(0.6f)
        }
    }
}
