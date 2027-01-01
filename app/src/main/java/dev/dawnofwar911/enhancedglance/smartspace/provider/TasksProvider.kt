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

import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceSubtitle
import dev.dawnofwar911.enhancedglance.units.GlanceUnits
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.util.Log
import androidx.core.content.ContextCompat
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceBold
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceAction
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import dev.dawnofwar911.enhancedglance.tasks.GlanceTasks
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Enhanced Glance: Tasks & reminders ([GlanceTasks]). Off by default. One card while anything is
 * due today or overdue: "2 overdue · Call the bank" or "3 tasks today · Buy milk", from Tasks.org
 * and OpenTasks (each read only when installed and its read permission is granted). Tap opens the
 * app the first task is from. Redrawn every 15 minutes and at midnight, so a timed task turns
 * overdue on time.
 */
class TasksProvider(context: Context) :
    SmartspaceDataSource(
        context,
        R.string.smartspace_tasks,
        GlancePrefs.tasks,
    ) {

    private val icon = Icon.createWithResource(context, R.drawable.ic_smartspace_bell)

    override suspend fun snapshot(env: Env): Snapshot = withContext(Dispatchers.IO) {
        val zone = ZoneId.systemDefault()
        val tasks = readable(context).flatMap { app -> runCatching { read(app, env.now, zone) }.getOrDefault(emptyList()) }
        val summary = GlanceTasks.summarise(tasks, env.now, zone, env.prefs[GlancePrefs.tasksOverdue])
        val redrawAt = minOf(env.now + REDRAW_MS, GlanceTasks.endOfToday(env.now, zone) + 50)
        if (summary.isEmpty) return@withContext Snapshot(emptyList(), redrawAt = redrawAt)
        Snapshot(listOf(target(summary)), redrawAt = redrawAt)
    }

    private fun read(app: GlanceTasks.App, now: Long, zone: ZoneId): List<GlanceTasks.Task> {
        val (selection, args) = GlanceTasks.selection(GlanceTasks.queryEnd(now, zone))
        val uri = Uri.parse("content://${app.authority}/tasks")
        val out = ArrayList<GlanceTasks.Task>()
        context.contentResolver.query(uri, GlanceTasks.PROJECTION, selection, args, "${GlanceTasks.COL_DUE} ASC")?.use { c ->
            val id = c.getColumnIndex(GlanceTasks.COL_ID)
            val title = c.getColumnIndex(GlanceTasks.COL_TITLE)
            val due = c.getColumnIndex(GlanceTasks.COL_DUE)
            val allDay = c.getColumnIndex(GlanceTasks.COL_ALL_DAY)
            while (c.moveToNext() && out.size < MAX_ROWS) {
                if (id < 0 || due < 0 || c.isNull(due)) continue
                val name = (if (title >= 0) c.getString(title) else null)?.trim().orEmpty()
                out += GlanceTasks.Task(app, c.getLong(id), name.ifEmpty { context.getString(R.string.tasks_untitled) }, c.getLong(due), allDay >= 0 && c.getInt(allDay) == 1)
            }
        }
        return out
    }

    private fun target(summary: GlanceTasks.Summary): SmartspaceTarget {
        val first = summary.all.first()
        val headline = when {
            summary.overdue.isNotEmpty() -> context.resources.getQuantityString(R.plurals.tasks_overdue, summary.overdue.size, summary.overdue.size)
            else -> context.resources.getQuantityString(R.plurals.tasks_today, summary.today.size, summary.today.size)
        }
        val more = if (summary.overdue.isNotEmpty() && summary.today.isNotEmpty()) {
            context.resources.getQuantityString(R.plurals.tasks_today, summary.today.size, summary.today.size)
        } else {
            null
        }
        return SmartspaceTarget(
            id = "tasks-${first.app.packageName}-${first.id}",
            headerAction = SmartspaceAction(
                id = "tasks-action",
                icon = icon,
                title = "$headline${GlanceBold.SEPARATOR}${first.title}",
                subtitle = more,
                intent = context.packageManager.getLaunchIntentForPackage(first.app.packageName)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            ),
            score = if (summary.overdue.isNotEmpty()) SCORE_OVERDUE else SCORE_TODAY,
            featureType = SmartspaceTarget.FeatureType.FEATURE_REMINDER,
            bold = GlanceBold.Info(
                eyebrow = context.getString(R.string.smartspace_tasks),
                headline = first.title,
            ).withSupport(listOf(GlanceSubtitle.part(headline, priority = GlanceSubtitle.HIGH), GlanceSubtitle.part(more))),
            wide = widePanel(summary),
        )
    }

    /**
     * Enhanced Glance: the wide card's panel: the tasks, overdue first, each with a checkbox and
     * when it was due (overdue ones in the accent colour): "Yesterday", a weekday, "Today" or the time.
     */
    private fun widePanel(summary: GlanceTasks.Summary): GlanceWide.Detail {
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val today = java.time.LocalDate.now(zone)
        return GlanceWide.Detail.Rows(
            summary.all.map { t ->
                val day = java.time.Instant.ofEpochMilli(t.due).atZone(zone).toLocalDate()
                val overdue = t in summary.overdue
                val whenText = when {
                    day == today && !t.allDay -> GlanceUnits.timeFormat(context).format(java.util.Date(t.due))
                    day == today -> context.getString(R.string.wide_today)
                    day == today.minusDays(1) -> context.getString(R.string.wide_yesterday)
                    day.isAfter(today.minusDays(7)) -> day.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault())
                    else -> android.text.format.DateFormat.format(
                        android.text.format.DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), "dMMM"),
                        t.due,
                    ).toString()
                }
                GlanceWide.Row(title = t.title, trailing = whenText, check = true, trailingAccent = overdue || t.due < now && !t.allDay)
            },
        )
    }

    override fun sample(now: Long): List<SmartspaceTarget> {
        val app = GlanceTasks.APPS.first()
        val hour = 3_600_000L
        val t = GlanceTasks.Task(app, 1, context.getString(R.string.tasks_sample), now + hour, allDay = false)
        // Enhanced Glance: one overdue and three due today, each different, so the wide list shows
        // what it does (overdue first in the accent colour, then the day's with their times).
        val overdue = GlanceTasks.Task(app, 2, context.getString(R.string.wide_sample_task_parcel), now - 26 * hour, allDay = false)
        val today = listOf(
            t,
            GlanceTasks.Task(app, 3, context.getString(R.string.wide_sample_task_bins), now + 3 * hour, allDay = false),
            GlanceTasks.Task(app, 4, context.getString(R.string.wide_sample_task_dentist), now + 5 * hour, allDay = false),
        )
        return listOf(target(GlanceTasks.Summary(listOf(overdue), today)))
    }

    companion object {
        private const val TAG = "TasksProvider"
        private const val REDRAW_MS = 15 * 60_000L
        private const val MAX_ROWS = 200
        private const val SCORE_OVERDUE = 4f
        private const val SCORE_TODAY = 2f

        fun installed(context: Context, app: GlanceTasks.App): Boolean =
            runCatching { context.packageManager.getPackageInfo(app.packageName, 0); true }.getOrDefault(false)

        fun granted(context: Context, app: GlanceTasks.App): Boolean =
            ContextCompat.checkSelfPermission(context, app.permission) == PackageManager.PERMISSION_GRANTED

        /** The apps that can be read now (installed and allowed). */
        fun readable(context: Context): List<GlanceTasks.App> = GlanceTasks.APPS.filter { installed(context, it) && granted(context, it) }
            .also { if (it.isEmpty()) Log.d(TAG, "no task app readable") }
    }
}
