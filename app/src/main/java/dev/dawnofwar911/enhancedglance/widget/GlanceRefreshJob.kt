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
import kotlinx.coroutines.launch

/** Enhanced Glance: runs GlanceScheduler's jobs: a refresh with the network, or a plain redraw. */
class GlanceRefreshJob : JobService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val running = HashMap<Int, Job>()

    override fun onStartJob(params: JobParameters): Boolean {
        val id = params.jobId
        val network = id == GlanceScheduler.JOB_PERIODIC || id == GlanceScheduler.JOB_FETCH_SOON || id == GlanceScheduler.JOB_FETCH_NOW
        running[id] = scope.launch {
            try {
                GlanceUpdater.update(applicationContext, network = network)
            } finally {
                if (id == GlanceScheduler.JOB_CALENDAR) GlanceScheduler.scheduleCalendar(applicationContext)
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running.remove(params.jobId)?.cancel()
        // The periodic job comes round again anyway; a one-off fetch is asked for again by the next render.
        return false
    }
}
