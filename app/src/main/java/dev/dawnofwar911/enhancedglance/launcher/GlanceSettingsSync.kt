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

package dev.dawnofwar911.enhancedglance.launcher

import android.app.Application
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.datastore.preferences.core.Preferences
import dev.dawnofwar911.core.protocol.GlanceSettings
import dev.dawnofwar911.core.protocol.Packages
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import dev.dawnofwar911.enhancedglance.widget.GlanceWidgetProvider
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * glance-settings v1 on Android: the schema's `revision` (kept in a small file, bumped whenever a
 * schema value changes, from Appearance or from Origami's setSetting) and the change broadcast
 * [GlanceSettings.ACTION_SETTINGS_CHANGED], sent to Origami's package only, about 500 ms
 * after the last change, while the process lives (it always does when a setting changes: the
 * settings screen or the provider call is running).
 *
 * It also owns the provider's [store] ([GlanceSettingsStore]): the values in memory, kept current
 * from the DataStore flow here, and one background [worker] thread for the store writes, the
 * debounced widget / feed refresh and the [GlanceSettingsLog] file, so no provider call blocks on
 * disk, a widget update or the network.
 */
object GlanceSettingsSync {
    private const val TAG = "GlanceSettings"
    private const val FILE = "glance_settings_v1"
    private const val KEY_REVISION = "revision"
    private const val KEY_SIGNATURE = "signature"
    private const val DEBOUNCE_MS = 500L

    private const val LOG_FILE = "glance_settings_log.txt"

    private val lock = Any()

    /** The one background thread for the provider's slow work (store writes, refresh, the log file). */
    private val executor: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "GlanceSettings").apply { isDaemon = true }
    }

    val worker: GlanceSettingsStore.Worker = object : GlanceSettingsStore.Worker {
        override fun execute(task: () -> Unit) {
            executor.execute { runCatching(task).onFailure { Log.w(TAG, "settings task failed", it) } }
        }

        override fun schedule(delayMs: Long, task: () -> Unit): GlanceSettingsStore.Cancellable {
            val f = executor.schedule({ runCatching(task).onFailure { Log.w(TAG, "settings task failed", it) } }, delayMs, TimeUnit.MILLISECONDS)
            return GlanceSettingsStore.Cancellable { f.cancel(false) }
        }
    }

    @Volatile private var storeInstance: GlanceSettingsStore? = null

    /** The provider's backend: values from memory, writes and refreshes on [worker]. */
    fun store(context: Context): GlanceSettingsStore = storeInstance ?: synchronized(this) {
        storeInstance ?: run {
            val app = context.applicationContext
            GlanceSettingsStore(
                worker = worker,
                readStored = {
                    // Only before the flow's first value: bounded, so a cold DataStore can't hold the call.
                    runBlocking {
                        withTimeoutOrNull(GlanceSettingsStore.FIRST_READ_BUDGET_MS) { values(GlancePrefs.get(app).snapshot()) }
                    }.also { if (it == null) GlanceSettingsLog.note("first read of the settings took over ${GlanceSettingsStore.FIRST_READ_BUDGET_MS}ms; answered with defaults") }
                },
                persist = { v ->
                    runBlocking {
                        val prefs = GlancePrefs.get(app)
                        prefs.set(GlancePrefs.wideLayout, v.layout)
                        prefs.set(GlancePrefs.wideTiles, v.tiles)
                    }
                    GlanceSettingsLog.deferred("store write layout=${v.layout} tiles=${v.tiles} done")
                },
                refresh = {
                    GlanceWidgetProvider.requestRefresh(app)
                    GlanceSettingsLog.deferred("widget and feed refresh requested")
                },
                revisions = { v -> record(app, v) },
                texts = { texts(app) },
            ).also { storeInstance = it }
        }
    }

    fun values(p: Preferences): GlanceSettingsRules.Values = GlanceSettingsRules.values(p[GlancePrefs.wideLayout], p[GlancePrefs.wideTiles])

    /** Records [values] and answers the revision: bumped when they differ from the last recorded. */
    fun record(context: Context, values: GlanceSettingsRules.Values): Long = synchronized(lock) {
        val sp = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val last = sp.getString(KEY_SIGNATURE, null)
        val revision = sp.getLong(KEY_REVISION, 1L)
        val next = GlanceSettingsRules.nextRevision(last, revision, values)
        val signature = GlanceSettingsRules.signature(values)
        // apply(): in memory now, on disk later; never a disk write on the provider's binder thread.
        if (last != signature) sp.edit().putString(KEY_SIGNATURE, signature).putLong(KEY_REVISION, next).apply()
        next
    }

    /** Call once from Application.onCreate: follows the schema values and tells Origami when they change. */
    fun install(app: Application) {
        installLog(app)
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            var lastSent: Long? = null
            runCatching {
                GlancePrefs.get(app).data.map { values(it) }.distinctUntilChanged().collectLatest { v ->
                    store(app).remember(v)
                    val revision = record(app, v)
                    // The first value at process start is only recorded (nothing changed yet).
                    if (lastSent == null) {
                        lastSent = revision
                        return@collectLatest
                    }
                    if (revision == lastSent) return@collectLatest
                    delay(DEBOUNCE_MS) // a newer change cancels this one (collectLatest)
                    send(app, revision)
                    lastSent = revision
                }
            }.onFailure { Log.w(TAG, "settings sync stopped", it) }
        }
    }

    private fun send(context: Context, revision: Long) {
        runCatching {
            context.sendBroadcast(
                Intent(GlanceSettings.ACTION_SETTINGS_CHANGED)
                    .setPackage(Packages.ORIGAMI)
                    .putExtra(GlanceSettings.KEY_REVISION, revision),
            )
        }.onSuccess { GlanceSettingsLog.broadcast(revision, sent = true) }
            .onFailure {
                Log.w(TAG, "change broadcast failed", it)
                GlanceSettingsLog.broadcast(revision, sent = false)
            }
    }

    /**
     * [GlanceSettingsLog] on Android: each line to logcat (tag GlanceSettings) and the ring kept in
     * a small private file, written on [worker] (never on a binder thread), read back at start.
     */
    private fun installLog(app: Application) {
        val file = File(app.filesDir, LOG_FILE)
        GlanceSettingsLog.sink = { Log.i(GlanceSettingsLog.TAG, it) }
        worker.execute {
            val stored = runCatching { if (file.exists()) file.readLines() else emptyList() }.getOrDefault(emptyList())
            GlanceSettingsLog.restore(stored)
            // Warm the revision file too, so the first provider call doesn't read it.
            app.getSharedPreferences(FILE, Context.MODE_PRIVATE).all
            GlanceSettingsLog.persist = { lines ->
                worker.execute { runCatching { file.writeText(lines.joinToString("\n", postfix = "\n")) } }
            }
        }
    }

    /** The schema's texts in the app's language. */
    fun texts(context: Context): GlanceSettingsRules.Texts = with(context) {
        GlanceSettingsRules.Texts(
            layoutSection = getString(R.string.glance_settings_layout_section),
            layoutTitle = getString(R.string.settings_wide_layout),
            layoutSummary = getString(R.string.glance_settings_layout_summary),
            card = getString(R.string.settings_wide_card),
            cardSummary = getString(R.string.glance_settings_card_summary),
            tiles = getString(R.string.settings_wide_tiles),
            tilesSummary = getString(R.string.glance_settings_tiles_summary),
            dashboard = getString(R.string.settings_wide_dashboard),
            dashboardSummary = getString(R.string.glance_settings_dashboard_summary),
            tilesShow = getString(R.string.settings_wide_tiles_show),
            tilesNext = getString(R.string.settings_wide_tiles_next),
            tilesPinned = getString(R.string.glance_settings_tiles_pinned),
            pinned = getString(R.string.settings_wide_pinned),
            pinnedSummary = getString(R.string.glance_settings_pinned_summary),
            contentSection = getString(R.string.glance_settings_content_section),
            cards = getString(R.string.glance_settings_cards),
            cardsSummary = getString(R.string.glance_settings_cards_summary),
            header = getString(R.string.glance_settings_header),
        )
    }
}
