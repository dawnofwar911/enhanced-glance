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

import java.util.concurrent.atomic.AtomicInteger

/**
 * The provider's side of glance-settings v1 that keeps every call fast (Origami waits at most
 * 2.5 s, this app answers well under 1 s): the values come from memory ([remember], kept current by
 * GlanceSettingsSync's collector), a setSetting only updates that memory and the revision (an
 * apply()-style write), and the slow parts are posted to [worker]: the store write ([persist], a
 * DataStore edit) and, debounced by [refreshDebounceMs], the widget / feed refresh ([refresh]).
 * Nothing slow runs on the binder thread. Pure Kotlin; GlanceSettingsStoreTest checks it with a
 * fake worker and a timing guard.
 */
class GlanceSettingsStore(
    private val worker: Worker,
    /** A blocking read of the stored values, used only before [remember] has had one (bounded by its caller). */
    private val readStored: () -> GlanceSettingsRules.Values?,
    private val persist: (GlanceSettingsRules.Values) -> Unit,
    private val refresh: () -> Unit,
    private val revisions: (GlanceSettingsRules.Values) -> Long,
    private val texts: () -> GlanceSettingsRules.Texts,
    private val refreshDebounceMs: Long = REFRESH_DEBOUNCE_MS,
) : GlanceSettingsRules.Backend {

    /** Where the slow work goes: one background thread, in order. */
    interface Worker {
        fun execute(task: () -> Unit)

        /** Runs [task] after [delayMs]; the handle cancels it. */
        fun schedule(delayMs: Long, task: () -> Unit): Cancellable
    }

    fun interface Cancellable {
        fun cancel()
    }

    @Volatile private var latest: GlanceSettingsRules.Values? = null
    private val pendingWrites = AtomicInteger(0)
    private val refreshLock = Any()
    private var pendingRefresh: Cancellable? = null

    /**
     * The stored values as they are now (from the store's own updates). Ignored while one of this
     * store's writes is still on its way, so an older value can't undo a setSetting just answered.
     */
    fun remember(values: GlanceSettingsRules.Values) {
        if (pendingWrites.get() == 0) latest = values
    }

    /** Whether a value is in memory (no blocking read needed). */
    val warm: Boolean get() = latest != null

    override fun values(): GlanceSettingsRules.Values =
        latest ?: (readStored() ?: GlanceSettingsRules.values(null, null)).also { if (pendingWrites.get() == 0) latest = it }

    override fun revision(): Long = revisions(values())

    override fun write(values: GlanceSettingsRules.Values): Long {
        latest = values
        pendingWrites.incrementAndGet()
        worker.execute {
            try {
                persist(values)
            } finally {
                pendingWrites.decrementAndGet()
            }
        }
        requestRefresh()
        return revisions(values)
    }

    override fun texts(): GlanceSettingsRules.Texts = texts.invoke()

    /** One refresh [refreshDebounceMs] after the last write (a newer write moves it). */
    private fun requestRefresh() = synchronized(refreshLock) {
        pendingRefresh?.cancel()
        pendingRefresh = worker.schedule(refreshDebounceMs) {
            synchronized(refreshLock) { pendingRefresh = null }
            refresh()
        }
    }

    companion object {
        const val REFRESH_DEBOUNCE_MS = 500L

        /** The longest a provider call may wait for a first read of the store before answering with defaults. */
        const val FIRST_READ_BUDGET_MS = 600L
    }
}
