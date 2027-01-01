/*
 * Copyright (c) 2024, Lawnchair
 * Copyright (c) 2026 dawnofwar911 (Origami / Enhanced Glance changes)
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
import android.content.Context
import android.content.Intent
import android.util.Log
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.SettingsActivity
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.units.GlanceUnits
import dev.dawnofwar911.enhancedglance.prefs.get
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceCardCache
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlancePreview
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceRanker
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceTimers
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceNotices
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceAction
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Origami's SmartspaceProvider: every At a Glance source, merged, cached and ranked.
 *
 * Enhanced Glance: instead of combining long-lived flows, [collect] asks each source once, in
 * parallel, and returns the ranked cards plus when the widget should next redraw and refetch.
 * Origami's cold-start rule is kept: a source that doesn't answer in time (or fails) is stood in
 * for by its last cards from GlanceCardCache, while they last.
 */
class SmartspaceProvider private constructor(private val context: Context) {

    // Origami's order (fold-launcher 16-dev a8d8a44): every source.
    val dataSources: List<SmartspaceDataSource> = listOf(
        WeatherProvider(context), // stands in for SmartspaceWidgetReader (date + weather)
        BatteryStatusProvider(context),
        TorchProvider(context),
        NowPlayingProvider(context),
        CalendarEventProvider(context),
        TimerProvider(context),
        GoogleHomeTimerProvider(context),
        // Fold: flights, Wallet passes, parcels, next alarm, earbuds, cards from other apps
        FlightProvider(context),
        WalletPassProvider(context),
        ParcelProvider(context),
        NextAlarmProvider(context),
        HeadphoneBatteryProvider(context),
        GlanceApiProvider(context),
        // Fold: F1, football, Octopus Energy, birthdays, Met Office warnings
        F1Provider(context),
        FootballProvider(context),
        EnergyCardProvider(context),
        BirthdayProvider(context),
        CountdownProvider(context), // Enhanced Glance: your own countdowns
        WeatherWarningProvider(context),
        // Enhanced Glance: UV, pollen and golden hour (Open-Meteo)
        UvIndexProvider(context),
        PollenProvider(context),
        GoldenHourProvider(context),
        RainProvider(context), // Fold: rain soon
        LeaveByProvider(context), // Fold: leave by
        CommuteProvider(context), // Enhanced Glance: the morning commute
        TravelProvider(context), // Enhanced Glance: travel mode (only abroad)
        TasksProvider(context), // Enhanced Glance: tasks due today / overdue (Tasks.org, OpenTasks)
        OnboardingProvider(context),
    )

    /** The source of type [T], for taps and receivers that act on one. */
    inline fun <reified T : SmartspaceDataSource> source(): T? = dataSources.firstOrNull { it is T } as T?

    /** Enhanced Glance: lets every enabled source start listening (see SmartspaceDataSource.startLive). */
    fun startLive() {
        dataSources.forEach { source ->
            runCatching { source.startLive() }.onFailure { Log.d(TAG, "${source.javaClass.simpleName} couldn't start", it) }
        }
    }

    private val sourceKeys = dataSources.map { it.javaClass.simpleName }

    class Result(
        /** Ranked: the front card first, the rest by score. */
        val targets: List<SmartspaceTarget>,
        val redrawAt: Long?,
        val fetchAt: Long?,
        val requiresSetup: List<SmartspaceDataSource>,
        /**
         * Enhanced Glance: the cards for launchers when they differ from the widget's [targets]
         * (Preview cards: a fixed order rather than a new front card every frame, GlancePreview.forLauncher).
         */
        val launcherTargets: List<SmartspaceTarget>? = null,
    )

    suspend fun collect(network: Boolean, liveNetwork: Boolean = false): Result = withContext(Dispatchers.Default) {
        val prefs = GlancePrefs.get(context).snapshot()
        GlanceUnits.update(prefs)
        val now = System.currentTimeMillis()
        // Fold: "Preview cards" swaps every source's sample() in for the real cards.
        GlancePreview.endsAt(prefs, now)?.let { endsAt ->
            val samples = dataSources.flatMap { source ->
                runCatching { source.sample(now) }
                    .onFailure { Log.d(TAG, "sample() failed", it) }
                    .getOrDefault(emptyList())
            }
            val label = context.getString(R.string.smartspace_sample)
            return@withContext Result(
                targets = GlancePreview.frame(samples, label, endsAt, now),
                redrawAt = GlancePreview.nextFrameAt(endsAt, now),
                fetchAt = null,
                requiresSetup = emptyList(),
                launcherTargets = GlancePreview.forLauncher(samples, label),
            )
        }
        val cached = withContext(Dispatchers.IO) { GlanceCardCache.load(context, now) }
        val env = SmartspaceDataSource.Env(now, network, prefs, liveNetwork)
        val timeout = when {
            network -> NETWORK_TIMEOUT_MS
            liveNetwork -> LIVE_TIMEOUT_MS
            else -> REDRAW_TIMEOUT_MS
        }

        suspend fun ask(source: SmartspaceDataSource): Pair<SmartspaceDataSource.State, SmartspaceDataSource.Snapshot>? = when {
            !source.isAvailable || !prefs[source.enabledPref] ->
                SmartspaceDataSource.State(targets = source.disabledTargets) to SmartspaceDataSource.Snapshot(emptyList())
            source.requiresSetup(prefs) ->
                SmartspaceDataSource.State(targets = source.disabledTargets, requiresSetup = listOf(source)) to
                    SmartspaceDataSource.Snapshot(emptyList())
            else -> try {
                withTimeoutOrNull(timeout) { source.snapshot(env) }
                    ?.let { SmartspaceDataSource.State(targets = it.targets) to it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Origami turns a failing source off; a widget would lose it for good on
                // one bad render, so its cached cards stand in instead.
                Log.d(TAG, "${source.javaClass.simpleName} failed", e)
                null
            }
        }

        // Sources that others read (leave-by) answer first; the rest in parallel.
        val first = dataSources.withIndex().filter { it.value.runsFirst }.associate { (i, source) -> i to ask(source) }
        val answers: List<Pair<SmartspaceDataSource.State, SmartspaceDataSource.Snapshot>?> = coroutineScope {
            dataSources.mapIndexed { index, source ->
                async { if (index in first) first[index] else ask(source) }
            }.awaitAll()
        }
        var total = SmartspaceDataSource.State()
        val toSave = ArrayList<GlanceCardCache.Entry>()
        val redraws = ArrayList<Long>()
        val fetches = ArrayList<Long>()
        answers.forEachIndexed { index, answer ->
            val key = sourceKeys[index]
            if (answer != null) {
                val (raw, snapshot) = answer
                // Enhanced Glance: each card knows its source (the wide layouts' pinned tiles).
                val state = raw.copy(targets = raw.targets.map { if (it.source.isEmpty()) it.copy(source = key) else it })
                total += state
                state.targets.forEach { target ->
                    GlanceCardCache.ttlFor(target)?.let { ttl -> toSave += GlanceCardCache.Entry(key, target, now + ttl) }
                }
                snapshot.redrawAt?.let { redraws += it }
                snapshot.fetchAt?.let { fetches += it }
            } else {
                val mine = cached.filter { it.source == key && it.expiresAt > now }
                if (mine.isNotEmpty()) {
                    total += SmartspaceDataSource.State(targets = mine.map { if (it.target.source.isEmpty()) it.target.copy(source = key) else it.target })
                    // Still the best we know for this source: keep it stored.
                    toSave += mine
                    redraws += mine.minOf { it.expiresAt }
                }
            }
        }
        withContext(Dispatchers.IO) { GlanceCardCache.save(context, toSave.sortedByDescending { it.target.score }) }

        // Fold: a timer seen on both the phone and a speaker shows once (the speaker's, with the room)
        val all = GlanceTimers.dedupe(
            total.targets,
            endsAtOf = { target ->
                target.headerAction?.extras?.getLong(GlanceTimers.EXTRA_ENDS_AT, -1L)?.takeIf { it > 0 }
            },
            fromSpeaker = { target ->
                target.headerAction?.extras?.getBoolean(GlanceTimers.EXTRA_FROM_SPEAKER, false) == true
            },
        )
        // Enhanced Glance: every timer card's wide panel lists all the timers, its own marked, and
        // with more than one player, every Now Playing card's lists what plays where.
        val withTimers = mergeWideRows(all, SmartspaceTarget.FeatureType.FEATURE_TIMER, single = true)
            .let { mergeWideRows(it, SmartspaceTarget.FeatureType.FEATURE_MEDIA, single = false) }
        // The ranker always picks the front card (Origami's "Most important first", which was on by
        // default; the switch went in the settings redesign, docs/SETTINGS.md).
        val ranker = GlanceRanker(currentId = prefs[GlancePrefs.frontCardId].ifEmpty { null })
        val picked = ranker.pick(withTimers)
        val front = ranker.frontId.orEmpty()
        if (front != prefs[GlancePrefs.frontCardId]) GlancePrefs.get(context).set(GlancePrefs.frontCardId, front)
        // BcSmartspaceView sorts by score; the ranker lifted the front card for that.
        val shown = picked.sortedByDescending { it.score }
        val targets = if (total.requiresSetup.isNotEmpty()) listOf(setupTarget) + shown else shown
        Result(
            targets = targets,
            redrawAt = redraws.filter { it > now }.minOrNull(),
            fetchAt = fetches.minOrNull(),
            requiresSetup = total.requiresSetup,
        )
    }

    /**
     * Enhanced Glance: the cards of [type] each list all of them in their wide panel (their own row
     * marked): a card's own row is its panel's row, or its title and subtitle. With one such card,
     * it keeps its own row only when [single].
     */
    private fun mergeWideRows(targets: List<SmartspaceTarget>, type: SmartspaceTarget.FeatureType, single: Boolean): List<SmartspaceTarget> {
        val group = targets.filter { it.featureType == type }
        if (group.isEmpty()) return targets
        if (group.size == 1) return if (single) targets else targets.map { if (it.featureType == type) it.copy(wide = null) else it }
        val own = group.map { t ->
            (t.wide as? GlanceWide.Detail.Rows)?.rows
                ?: listOf(GlanceWide.Row(title = t.headerAction?.title?.toString().orEmpty(), sub = t.headerAction?.subtitle?.toString()))
        }
        val merged = GlanceWidePanels.mergeRows(own)
        val byId = group.map { it.id }.zip(merged).toMap()
        return targets.map { t -> byId[t.id]?.let { rows -> t.copy(wide = GlanceWide.Detail.Rows(rows)) } ?: t }
    }

    private val setupTarget = SmartspaceTarget(
        id = "smartspaceSetup",
        headerAction = SmartspaceAction(
            id = "smartspaceSetupAction",
            title = context.getString(R.string.smartspace_requires_setup),
            intent = Intent(context, SettingsActivity::class.java)
                .putExtra(SettingsActivity.EXTRA_PERMISSIONS, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        ),
        score = 999f,
        featureType = SmartspaceTarget.FeatureType.FEATURE_TIPS,
    )

    companion object {
        private const val TAG = "SmartspaceProvider"

        @Volatile private var instance: SmartspaceProvider? = null

        /** One per process, as in Origami (its sources keep state between renders). */
        fun get(context: Context): SmartspaceProvider = instance ?: synchronized(this) {
            instance ?: SmartspaceProvider(context.applicationContext).also { instance = it }
        }

        /** Apps whose notifications a source reads; a change to one redraws the widget. */
        val NOTIFICATION_PACKAGES: Set<String> =
            TimerProvider.CLOCK_PACKAGES + GlanceNotices.WALLET_APPS.keys + GlanceNotices.PARCEL_APPS.keys

        /** A redraw must finish inside a broadcast; sources only read caches then. */
        private const val REDRAW_TIMEOUT_MS = 3_000L
        private const val NETWORK_TIMEOUT_MS = 25_000L
        /** Enhanced Glance: a live redraw fetches one small scoreboard (two at worst). */
        private const val LIVE_TIMEOUT_MS = 12_000L
    }
}
