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

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.util.Log

/**
 * Enhanced Glance: when the widget redraws and refetches, without a foreground service.
 *
 * - Redraws at the moment the cards change (a countdown ticks, an event starts, a card expires):
 *   AlarmManager, non-waking. Within a few minutes [AlarmManager.set] (Android barely moves
 *   near alarms), further out [AlarmManager.setWindow].
 * - Network sources: a periodic job every 15 min (JobScheduler's floor) with a network
 *   constraint, plus a one-off job when a source wants data sooner (rain within the hour, a
 *   live match).
 * - Calendar and contacts changes: a content-trigger job on both providers.
 * - The poll window ([JOB_POLL_WINDOW]): a minute every 15 min on Wi-Fi for the house sources.
 * - Plugging in: a job that runs when charging starts (unplugging is caught while the process
 *   lives, and by the charging card's own redraws).
 * - updatePeriodMillis (30 min) in the widget info is the floor under all of it.
 */
object GlanceScheduler {
    private const val TAG = "GlanceScheduler"

    const val JOB_PERIODIC = 1001
    const val JOB_FETCH_SOON = 1002
    const val JOB_CALENDAR = 1003
    const val JOB_CHARGING = 1004
    const val JOB_FETCH_NOW = 1005

    /**
     * Enhanced Glance: the poll window. Origami's house sources (Google Home speaker timers, Cast
     * and Home Assistant now playing) work while the home screen is in front; here they work for
     * [POLL_WINDOW_MS] every 15 min, besides while the app is open and while a launcher is bound.
     */
    const val JOB_POLL_WINDOW = 1006
    const val POLL_WINDOW_MS = 60_000L

    private const val PERIOD_MS = 15 * 60_000L
    private const val NEAR_MS = 5 * 60_000L
    private const val WINDOW_MS = 60_000L
    private const val MIN_FETCH_DELAY_MS = 30_000L
    private const val OVERDUE_MS = 5 * 60_000L
    private const val PREFS = "glance_scheduler"
    private const val KEY_FETCH_SOON_AT = "fetch_soon_at"

    fun scheduleRedraw(context: Context, at: Long?) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = redrawIntent(context)
        if (at == null) {
            alarms.cancel(intent)
            return
        }
        val now = System.currentTimeMillis()
        if (at - now <= NEAR_MS) {
            alarms.set(AlarmManager.RTC, at, intent)
        } else {
            alarms.setWindow(AlarmManager.RTC, at, WINDOW_MS, intent)
        }
    }

    private fun redrawIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, GlanceWidgetProvider::class.java).setAction(GlanceWidgetProvider.ACTION_REDRAW),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /**
     * A one-off network refresh at [at] (or the periodic job's next run, if that's sooner).
     *
     * Enhanced Glance: a fetch already booked for no later than [at] is left alone. Every redraw
     * (each minute tick, every launcher requestUpdate, every notification change) calls this, and
     * JobScheduler replaces a pending job with the same id and restarts its minimum latency, so
     * re-booking pushed a live match's 60 s fetch out by another minute on each redraw: the fetch
     * starved and the card stayed at the minute and score of the last periodic (15 min) job.
     */
    fun scheduleFetch(context: Context, at: Long?) {
        val jobs = context.getSystemService(JobScheduler::class.java) ?: return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (at == null) {
            jobs.cancel(JOB_FETCH_SOON)
            prefs.edit().remove(KEY_FETCH_SOON_AT).apply()
            return
        }
        val now = System.currentTimeMillis()
        val delay = (at - now).coerceAtLeast(MIN_FETCH_DELAY_MS)
        if (delay >= PERIOD_MS) {
            jobs.cancel(JOB_FETCH_SOON)
            prefs.edit().remove(KEY_FETCH_SOON_AT).apply()
            return
        }
        val target = now + delay
        val booked = prefs.getLong(KEY_FETCH_SOON_AT, 0L)
        if (keepBooked(booked, target, now) && jobs.getPendingJob(JOB_FETCH_SOON) != null) return
        schedule(
            jobs,
            JobInfo.Builder(JOB_FETCH_SOON, service(context))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setMinimumLatency(delay)
                .build(),
        )
        prefs.edit().putLong(KEY_FETCH_SOON_AT, target).apply()
    }

    /**
     * Whether a fetch booked for [booked] should stay rather than be replaced by one at [target]:
     * it is not later than the new one, and not overdue by more than [OVERDUE_MS] (a job that
     * JobScheduler has held back that long, quota or Doze, is booked again).
     */
    internal fun keepBooked(booked: Long, target: Long, now: Long): Boolean =
        booked > 0L && booked <= target && now - booked < OVERDUE_MS

    /** The one-off fetch job started: nothing is booked any more. */
    fun fetchStarted(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_FETCH_SOON_AT).apply()
    }

    /** A network refresh as soon as there is a network (the app was opened, a setting changed). */
    fun fetchNow(context: Context) {
        val jobs = context.getSystemService(JobScheduler::class.java) ?: return
        schedule(
            jobs,
            JobInfo.Builder(JOB_FETCH_NOW, service(context))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .build(),
        )
    }

    /** The standing jobs; scheduled only when missing, so the periodic job keeps its rhythm. */
    fun ensureJobs(context: Context) {
        val jobs = context.getSystemService(JobScheduler::class.java) ?: return
        if (jobs.getPendingJob(JOB_PERIODIC) == null) {
            schedule(
                jobs,
                JobInfo.Builder(JOB_PERIODIC, service(context))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(PERIOD_MS)
                    .setPersisted(true)
                    .build(),
            )
        }
        if (jobs.getPendingJob(JOB_CALENDAR) == null) scheduleCalendar(context)
        if (jobs.getPendingJob(JOB_POLL_WINDOW) == null) {
            schedule(
                jobs,
                JobInfo.Builder(JOB_POLL_WINDOW, service(context))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
                    .setPeriodic(PERIOD_MS)
                    .setPersisted(true)
                    .build(),
            )
        }
        val charging = context.getSystemService(BatteryManager::class.java)?.isCharging == true
        if (charging) {
            jobs.cancel(JOB_CHARGING)
        } else if (jobs.getPendingJob(JOB_CHARGING) == null) {
            schedule(jobs, JobInfo.Builder(JOB_CHARGING, service(context)).setRequiresCharging(true).build())
        }
    }

    /** Content triggers fire once; the job calls this again after each run. */
    fun scheduleCalendar(context: Context) {
        val jobs = context.getSystemService(JobScheduler::class.java) ?: return
        schedule(
            jobs,
            JobInfo.Builder(JOB_CALENDAR, service(context))
                .addTriggerContentUri(
                    JobInfo.TriggerContentUri(CalendarContract.CONTENT_URI, JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS),
                )
                // Birthdays come from contacts too
                .addTriggerContentUri(
                    JobInfo.TriggerContentUri(ContactsContract.Contacts.CONTENT_URI, JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS),
                )
                .setTriggerContentUpdateDelay(2_000L)
                .setTriggerContentMaxDelay(30_000L)
                .build(),
        )
    }

    fun cancelAll(context: Context) {
        context.getSystemService(JobScheduler::class.java)?.cancelAll()
        context.getSystemService(AlarmManager::class.java)?.cancel(redrawIntent(context))
    }

    private fun service(context: Context) = ComponentName(context, GlanceRefreshJob::class.java)

    private fun schedule(jobs: JobScheduler, info: JobInfo) {
        try {
            jobs.schedule(info)
        } catch (e: RuntimeException) {
            // Too many jobs, or a constraint this device refuses: the widget still redraws on the rest.
            Log.w(TAG, "Couldn't schedule job ${info.id}", e)
        }
    }
}
