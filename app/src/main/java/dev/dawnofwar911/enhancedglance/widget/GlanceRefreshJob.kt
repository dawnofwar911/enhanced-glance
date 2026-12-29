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

import android.app.job.JobParameters
import android.app.job.JobService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import dev.dawnofwar911.enhancedglance.smartspace.glance.LauncherVisibility
import dev.dawnofwar911.enhancedglance.smartspace.provider.SmartspaceProvider

/** Enhanced Glance: runs GlanceScheduler's jobs: a refresh with the network, or a plain redraw. */
class GlanceRefreshJob : JobService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val running = HashMap<Int, Job>()

    override fun onStartJob(params: JobParameters): Boolean {
        val id = params.jobId
        val network = id == GlanceScheduler.JOB_PERIODIC || id == GlanceScheduler.JOB_FETCH_SOON || id == GlanceScheduler.JOB_FETCH_NOW
        if (id == GlanceScheduler.JOB_FETCH_SOON) GlanceScheduler.fetchStarted(applicationContext)
        running[id] = scope.launch {
            try {
                if (id == GlanceScheduler.JOB_POLL_WINDOW) {
                    pollWindow()
                } else {
                    GlanceUpdater.update(applicationContext, network = network)
                }
            } finally {
                if (id == GlanceScheduler.JOB_CALENDAR) GlanceScheduler.scheduleCalendar(applicationContext)
                jobFinished(params, false)
            }
        }
        return true
    }

    /**
     * Opens the poll window for a minute: the house sources connect, poll and redraw the widget as
     * answers come in (each redraw is its own broadcast); a last refresh closes it.
     */
    private suspend fun pollWindow() {
        val app = applicationContext
        LauncherVisibility.open(LauncherVisibility.Reason.JOB)
        try {
            SmartspaceProvider.get(app).startLive()
            delay(GlanceScheduler.POLL_WINDOW_MS)
            GlanceUpdater.update(app, network = true)
        } finally {
            LauncherVisibility.close(LauncherVisibility.Reason.JOB)
        }
    }

    override fun onStopJob(params: JobParameters): Boolean {
        if (params.jobId == GlanceScheduler.JOB_POLL_WINDOW) LauncherVisibility.close(LauncherVisibility.Reason.JOB)
        running.remove(params.jobId)?.cancel()
        // The periodic job comes round again anyway; a one-off fetch is asked for again by the next render.
        return false
    }
}
