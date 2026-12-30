/*
 * Copyright (c) 2026 dawnofwar911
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
package dev.dawnofwar911.enhancedglance.update

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dev.dawnofwar911.enhancedglance.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * The daily update check ("Check for updates daily", on by default): a periodic JobScheduler job
 * with a network constraint. A newer nightly posts one notification per build; tapping it opens
 * Settings › About, which downloads and installs it.
 */
class UpdateCheckJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: JobParameters): Boolean {
        if (!UpdatePrefs.autoCheck(this)) return false
        scope.launch {
            try {
                val result = AppUpdater.get(applicationContext).runCheck()
                if (result is UpdateState.Available) notifyUpdate(applicationContext, result)
            } catch (t: Throwable) {
                Log.w(AppUpdater.TAG, "daily check failed", t)
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true

    companion object {
        const val JOB_ID = 1101
        private const val CHANNEL_ID = "app_updates"
        private const val NOTIFICATION_ID = 0x0E0D
        private const val DAY_MS = 24L * 60 * 60 * 1000

        /** Schedules (or cancels) the daily check to match the setting. Safe to call often. */
        fun sync(context: Context) {
            runCatching {
                val jobs = context.getSystemService(JobScheduler::class.java) ?: return
                if (!UpdatePrefs.autoCheck(context)) {
                    jobs.cancel(JOB_ID)
                    return
                }
                if (jobs.getPendingJob(JOB_ID) != null) return
                val persisted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECEIVE_BOOT_COMPLETED) ==
                    PackageManager.PERMISSION_GRANTED
                jobs.schedule(
                    JobInfo.Builder(JOB_ID, ComponentName(context, UpdateCheckJob::class.java))
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                        .setPeriodic(DAY_MS, 6 * 60 * 60 * 1000L)
                        .setPersisted(persisted)
                        .build(),
                )
            }.onFailure { Log.w(AppUpdater.TAG, "couldn't schedule the daily check", it) }
        }

        private fun notifyUpdate(context: Context, update: UpdateState.Available) {
            if (UpdatePrefs.notifiedSha(context) == update.latest.sha) return
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                Log.i(AppUpdater.TAG, "build ${update.latest.label} available; notifications off, shown in Settings only")
                return
            }
            runCatching {
                val nm = context.getSystemService(NotificationManager::class.java) ?: return
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, context.getString(R.string.update_channel), NotificationManager.IMPORTANCE_DEFAULT),
                )
                val pending = PendingIntent.getActivity(
                    context,
                    NOTIFICATION_ID,
                    UpdateLinks.aboutIntent(context, install = true),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                nm.notify(
                    NOTIFICATION_ID,
                    NotificationCompat.Builder(context, CHANNEL_ID)
                        .setSmallIcon(R.drawable.ic_update_notification)
                        .setContentTitle(
                            if (update.latest.version.isNotEmpty()) {
                                context.getString(R.string.update_available_version, update.latest.version)
                            } else {
                                context.getString(R.string.update_notification_title, update.latest.build)
                            },
                        )
                        .setContentText(context.getString(R.string.update_notification_text))
                        .setContentIntent(pending)
                        .setAutoCancel(true)
                        .build(),
                )
                UpdatePrefs.setNotifiedSha(context, update.latest.sha)
            }.onFailure { Log.w(AppUpdater.TAG, "update notification failed", it) }
        }
    }
}

/** The updater's two settings, in plain SharedPreferences (read by the job without the app's UI). */
object UpdatePrefs {
    private const val FILE = "app_updates"
    private const val KEY_AUTO = "auto_check"
    private const val KEY_NOTIFIED = "notified_sha"
    private const val KEY_CHANNEL = "update_channel"

    private fun prefs(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun autoCheck(context: Context): Boolean = prefs(context).getBoolean(KEY_AUTO, true)

    fun setAutoCheck(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO, on).apply()
        UpdateCheckJob.sync(context)
    }

    /** Stable or Nightly; no stored choice (a fresh install, or one from before channels) is Stable. */
    fun channel(context: Context): UpdateVersion.Channel = UpdateVersion.Channel.fromKey(prefs(context).getString(KEY_CHANNEL, null))

    fun setChannel(context: Context, channel: UpdateVersion.Channel) =
        prefs(context).edit().putString(KEY_CHANNEL, channel.key).apply()

    fun notifiedSha(context: Context): String? = prefs(context).getString(KEY_NOTIFIED, null)

    fun setNotifiedSha(context: Context, sha: String) = prefs(context).edit().putString(KEY_NOTIFIED, sha).apply()
}
