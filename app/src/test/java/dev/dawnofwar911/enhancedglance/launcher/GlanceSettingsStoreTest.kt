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

import dev.dawnofwar911.core.protocol.GlanceSettings
import dev.dawnofwar911.enhancedglance.launcher.GlanceSettingsRules.Values
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * glance-settings v1 robustness (Origami's follow-up of 31 Dec 2026): every provider call answers
 * well under 1 s, with no store write and no widget refresh on the calling (binder) thread; the
 * slow work runs later on the worker, the refresh debounced to one.
 */
class GlanceSettingsStoreTest {

    private val texts = GlanceSettingsRules.Texts(
        "Layout", "Wide layout", "s", "Wide card", "s", "Card + tiles", "s", "Dashboard", "s",
        "Tiles show", "Next cards", "Pinned cards first", "Pinned cards", "s", "Cards", "Cards and order", "s", "Date and time",
    )

    /** A worker that only collects tasks: nothing runs until the test says so. */
    private class FakeWorker : GlanceSettingsStore.Worker {
        val now = mutableListOf<() -> Unit>()
        val later = mutableListOf<Pair<Long, () -> Unit>>()
        val cancelled = mutableSetOf<Int>()
        override fun execute(task: () -> Unit) { now += task }
        override fun schedule(delayMs: Long, task: () -> Unit): GlanceSettingsStore.Cancellable {
            val i = later.size
            later += delayMs to task
            return GlanceSettingsStore.Cancellable { cancelled += i }
        }
        fun runAll() {
            now.toList().also { now.clear() }.forEach { it() }
            later.forEachIndexed { i, (_, t) -> if (i !in cancelled) t() }
            later.clear(); cancelled.clear()
        }
    }

    private class Recorder {
        val persisted = mutableListOf<Values>()
        var refreshes = 0
        var revision = 4L
        var lastSignature: String? = "dashboard|next"
        fun record(v: Values): Long {
            revision = GlanceSettingsRules.nextRevision(lastSignature, revision, v)
            lastSignature = GlanceSettingsRules.signature(v)
            return revision
        }
    }

    private fun store(worker: GlanceSettingsStore.Worker, r: Recorder, stored: Values? = Values("dashboard", "next"), persistDelayMs: Long = 0) =
        GlanceSettingsStore(
            worker = worker,
            readStored = { stored },
            persist = { if (persistDelayMs > 0) Thread.sleep(persistDelayMs); synchronized(r) { r.persisted += it } },
            refresh = { if (persistDelayMs > 0) Thread.sleep(persistDelayMs); synchronized(r) { r.refreshes++ } },
            revisions = { synchronized(r) { r.record(it) } },
            texts = { texts },
        )

    private fun set(store: GlanceSettingsStore, key: String, value: Any?) = GlanceSettingsRules.call(
        GlanceSettings.METHOD_SET_SETTING,
        mapOf(GlanceSettings.KEY_KEY to key, GlanceSettings.KEY_VALUE to value, GlanceSettings.KEY_REVISION to 4L),
        true,
        store,
    )!!

    @Test fun setSettingDefersTheWriteAndTheRefresh() {
        val worker = FakeWorker()
        val r = Recorder()
        val s = store(worker, r)
        val reply = set(s, GlanceSettingsRules.KEY_TILES, "pinned")
        // Answered with the new value and a bumped revision, nothing slow done yet.
        assertEquals(true, reply[GlanceSettings.KEY_OK])
        assertEquals(5L, reply[GlanceSettings.KEY_REVISION])
        assertEquals(emptyList<Values>(), r.persisted)
        assertEquals(0, r.refreshes)
        assertEquals(Values("dashboard", "pinned"), s.values())
        // getSettings straight after sees it too, still without the store.
        val get = GlanceSettingsRules.call(GlanceSettings.METHOD_GET_SETTINGS, null, true, s)!!
        assertEquals(5L, get[GlanceSettings.KEY_REVISION])
        assertEquals(0, r.refreshes)
        worker.runAll()
        assertEquals(listOf(Values("dashboard", "pinned")), r.persisted)
        assertEquals(1, r.refreshes)
    }

    @Test fun refreshIsDebouncedToOne() {
        val worker = FakeWorker()
        val r = Recorder()
        val s = store(worker, r)
        set(s, GlanceSettingsRules.KEY_TILES, "pinned")
        set(s, GlanceSettingsRules.KEY_LAYOUT, "card")
        set(s, GlanceSettingsRules.KEY_LAYOUT, "tiles")
        assertTrue(worker.later.all { it.first == GlanceSettingsStore.REFRESH_DEBOUNCE_MS })
        worker.runAll()
        assertEquals(3, r.persisted.size)
        assertEquals(Values("tiles", "pinned"), r.persisted.last())
        assertEquals(1, r.refreshes)
    }

    @Test fun refusedAndUnchangedWritesDoNothingSlow() {
        val worker = FakeWorker()
        val r = Recorder()
        val s = store(worker, r)
        assertEquals(false, set(s, GlanceSettingsRules.KEY_LAYOUT, "hexagon")[GlanceSettings.KEY_OK])
        assertEquals(true, set(s, GlanceSettingsRules.KEY_LAYOUT, "dashboard")[GlanceSettings.KEY_OK])
        assertTrue(worker.now.isEmpty())
        assertTrue(worker.later.isEmpty())
    }

    @Test fun anOlderStoredValueDoesNotUndoAPendingWrite() {
        val worker = FakeWorker()
        val r = Recorder()
        val s = store(worker, r)
        set(s, GlanceSettingsRules.KEY_TILES, "pinned")
        s.remember(Values("dashboard", "next")) // the flow's older value, before the write lands
        assertEquals(Values("dashboard", "pinned"), s.values())
        worker.runAll()
        s.remember(Values("dashboard", "pinned"))
        assertEquals(Values("dashboard", "pinned"), s.values())
        s.remember(Values("card", "pinned")) // a later change from Appearance
        assertEquals(Values("card", "pinned"), s.values())
    }

    /** Timing guard: with a store write and a refresh that each take 1.5 s, every call still answers in under 1 s. */
    @Test fun callsAnswerUnderOneSecondWhileTheSlowWorkRuns() {
        val executor = Executors.newSingleThreadScheduledExecutor()
        val worker = object : GlanceSettingsStore.Worker {
            override fun execute(task: () -> Unit) { executor.execute(task) }
            override fun schedule(delayMs: Long, task: () -> Unit): GlanceSettingsStore.Cancellable {
                val f = executor.schedule(task, delayMs, TimeUnit.MILLISECONDS)
                return GlanceSettingsStore.Cancellable { f.cancel(false) }
            }
        }
        val r = Recorder()
        val s = store(worker, r, persistDelayMs = 1_500)
        val caller = Thread.currentThread()
        listOf("pinned", "next", "pinned").forEach { v ->
            val started = System.nanoTime()
            set(s, GlanceSettingsRules.KEY_TILES, v)
            GlanceSettingsRules.call(GlanceSettings.METHOD_GET_SETTINGS, null, true, s)
            val ms = (System.nanoTime() - started) / 1_000_000
            assertTrue("setSetting + getSettings took ${ms}ms", ms < 1_000)
        }
        assertTrue(Thread.currentThread() === caller)
        synchronized(r) { assertEquals(0, r.refreshes) }
        // The slow work does happen, later, on the worker: three writes and one refresh.
        val done = CountDownLatch(1)
        executor.schedule({ done.countDown() }, GlanceSettingsStore.REFRESH_DEBOUNCE_MS + 50, TimeUnit.MILLISECONDS)
        assertTrue(done.await(15, TimeUnit.SECONDS))
        executor.shutdown()
        assertTrue(executor.awaitTermination(15, TimeUnit.SECONDS))
        synchronized(r) {
            assertEquals(3, r.persisted.size)
            assertEquals(1, r.refreshes)
        }
    }

    @Test fun firstReadWithoutAStoredValueAnswersDefaults() {
        val s = store(FakeWorker(), Recorder(), stored = null)
        assertEquals(GlanceSettingsRules.values(null, null), s.values())
    }
}
