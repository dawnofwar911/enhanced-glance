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

package dev.dawnofwar911.enhancedglance.smartspace.glance

import android.content.Context
import android.util.Log
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * [GlanceWeatherLog] on Android: each new line to logcat (tag GlanceWeather) and the ring kept in a
 * small private file, written on one worker thread and read back when the process starts, so the
 * debug report has the weather's story even when logcat only holds the last few seconds.
 */
object GlanceWeatherLogStore {
    private const val FILE = "weather_log.txt"
    private val worker: ExecutorService = Executors.newSingleThreadExecutor()
    @Volatile private var installed = false

    fun install(context: Context) {
        if (installed) return
        synchronized(this) {
            if (installed) return
            installed = true
            val file = File(context.applicationContext.filesDir, FILE)
            GlanceWeatherLog.sink = { Log.i(GlanceWeatherLog.TAG, it) }
            worker.execute {
                val stored = runCatching { if (file.exists()) file.readLines() else emptyList() }.getOrDefault(emptyList())
                GlanceWeatherLog.restore(stored)
                GlanceWeatherLog.persist = { lines ->
                    worker.execute { runCatching { file.writeText(lines.joinToString("\n", postfix = "\n")) } }
                }
            }
        }
    }
}
