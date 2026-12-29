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

import android.content.Context
import android.content.Intent
import android.util.Log
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.SettingsActivity
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceCardCache
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceRanker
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
class SmartspaceProvider(private val context: Context) {

    // Origami's order (fold-launcher 16-dev), keeping only the sources ported so far.
    val dataSources: List<SmartspaceDataSource> = listOf(
        WeatherProvider(context), // stands in for SmartspaceWidgetReader (date + weather)
        BatteryStatusProvider(context),
        CalendarEventProvider(context),
        NextAlarmProvider(context),
        GlanceApiProvider(context),
        F1Provider(context),
        FootballProvider(context),
        RainProvider(context), // Fold: rain soon
    )

    private val sourceKeys = dataSources.map { it.javaClass.simpleName }

    class Result(
        /** Ranked: the front card first, the rest by score. */
        val targets: List<SmartspaceTarget>,
        val redrawAt: Long?,
        val fetchAt: Long?,
        val requiresSetup: List<SmartspaceDataSource>,
    )

    suspend fun collect(network: Boolean): Result = withContext(Dispatchers.Default) {
        val prefs = GlancePrefs.get(context).snapshot()
        val now = System.currentTimeMillis()
        val cached = withContext(Dispatchers.IO) { GlanceCardCache.load(context, now) }
        val env = SmartspaceDataSource.Env(now, network, prefs)
        val timeout = if (network) NETWORK_TIMEOUT_MS else REDRAW_TIMEOUT_MS

        val answers: List<Pair<SmartspaceDataSource.State, SmartspaceDataSource.Snapshot>?> = coroutineScope {
            dataSources.map { source ->
                async {
                    when {
                        !source.isAvailable || !prefs[source.enabledPref] ->
                            SmartspaceDataSource.State(targets = source.disabledTargets) to SmartspaceDataSource.Snapshot(emptyList())
                        source.requiresSetup() ->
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
                }
            }.awaitAll()
        }

        var total = SmartspaceDataSource.State()
        val toSave = ArrayList<GlanceCardCache.Entry>()
        val redraws = ArrayList<Long>()
        val fetches = ArrayList<Long>()
        answers.forEachIndexed { index, answer ->
            val key = sourceKeys[index]
            if (answer != null) {
                val (state, snapshot) = answer
                total += state
                state.targets.forEach { target ->
                    GlanceCardCache.ttlFor(target)?.let { ttl -> toSave += GlanceCardCache.Entry(key, target, now + ttl) }
                }
                snapshot.redrawAt?.let { redraws += it }
                snapshot.fetchAt?.let { fetches += it }
            } else {
                val mine = cached.filter { it.source == key && it.expiresAt > now }
                if (mine.isNotEmpty()) {
                    total += SmartspaceDataSource.State(targets = mine.map { it.target })
                    // Still the best we know for this source: keep it stored.
                    toSave += mine
                    redraws += mine.minOf { it.expiresAt }
                }
            }
        }
        withContext(Dispatchers.IO) { GlanceCardCache.save(context, toSave.sortedByDescending { it.target.score }) }

        val all = total.targets
        val shown = if (prefs[GlancePrefs.singleLine]) {
            val ranker = GlanceRanker(currentId = prefs[GlancePrefs.frontCardId].ifEmpty { null })
            val picked = ranker.pick(all)
            val front = ranker.frontId.orEmpty()
            if (front != prefs[GlancePrefs.frontCardId]) GlancePrefs.get(context).set(GlancePrefs.frontCardId, front)
            // BcSmartspaceView sorts by score; the ranker lifted the front card for that.
            picked.sortedByDescending { it.score }
        } else {
            all.sortedByDescending { it.score }
        }
        val targets = if (total.requiresSetup.isNotEmpty()) listOf(setupTarget) + shown else shown
        Result(
            targets = targets,
            redrawAt = redraws.filter { it > now }.minOrNull(),
            fetchAt = fetches.minOrNull(),
            requiresSetup = total.requiresSetup,
        )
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

    private companion object {
        const val TAG = "SmartspaceProvider"
        /** A redraw must finish inside a broadcast; sources only read caches then. */
        const val REDRAW_TIMEOUT_MS = 3_000L
        const val NETWORK_TIMEOUT_MS = 25_000L
    }
}
