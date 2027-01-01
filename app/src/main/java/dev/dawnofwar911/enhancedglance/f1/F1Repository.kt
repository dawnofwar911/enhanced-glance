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

package dev.dawnofwar911.enhancedglance.f1

import android.content.Context
import android.util.Log
import dev.dawnofwar911.enhancedglance.f1.core.F1DriverStanding
import dev.dawnofwar911.enhancedglance.f1.core.F1Kind
import dev.dawnofwar911.enhancedglance.f1.core.F1Plan
import dev.dawnofwar911.enhancedglance.f1.core.F1Results
import dev.dawnofwar911.enhancedglance.f1.core.F1TeamStanding
import dev.dawnofwar911.enhancedglance.f1.core.F1Weekend
import dev.dawnofwar911.enhancedglance.f1.core.Jolpica
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceNet
import kotlinx.coroutines.CancellationException

/**
 * Jolpica, cached in GlanceNet's disk cache: the season's schedule (6 h; once the season is
 * over, next season's too), standings (1 h) and the last results (10 min). A redraw
 * ([network] false) only reads the cache. A 404 for the last results (the current season has none
 * yet, as every January) is no data: null, never an exception that stops the other F1 cards.
 */
object F1Repository {
    private const val TAG = "F1Repository"
    private const val SCHEDULE_MAX_AGE_MS = 6 * 60 * 60_000L
    private const val STANDINGS_MAX_AGE_MS = 60 * 60_000L
    private const val RESULTS_MAX_AGE_MS = 10 * 60_000L

    /** Every weekend of the current season, plus next season's once this one has ended. */
    suspend fun weekends(context: Context, network: Boolean, now: Long): List<F1Weekend> {
        val season = fetch(context, Jolpica.SEASON_URL, SCHEDULE_MAX_AGE_MS, network)?.let { Jolpica.parseSchedule(it) }.orEmpty()
        val over = season.isEmpty() || season.last().sessions.last().end < now
        if (!over) return season
        val year = season.lastOrNull()?.season?.toIntOrNull()?.plus(1) ?: java.time.Year.now().value
        val next = fetch(context, "${Jolpica.BASE}/$year.json", SCHEDULE_MAX_AGE_MS, network)?.let { Jolpica.parseSchedule(it) }.orEmpty()
        return season + next
    }

    suspend fun driverStandings(context: Context, network: Boolean): List<F1DriverStanding> =
        fetch(context, Jolpica.DRIVER_STANDINGS_URL, STANDINGS_MAX_AGE_MS, network)?.let { Jolpica.parseDriverStandings(it) }.orEmpty()

    suspend fun teamStandings(context: Context, network: Boolean): List<F1TeamStanding> =
        fetch(context, Jolpica.TEAM_STANDINGS_URL, STANDINGS_MAX_AGE_MS, network)?.let { Jolpica.parseTeamStandings(it) }.orEmpty()

    /** The last race's, sprint's or qualifying's results (Jolpica has none for practice). */
    suspend fun lastResults(context: Context, kind: F1Kind, network: Boolean): F1Results? {
        val url = when (kind) {
            F1Kind.RACE -> Jolpica.LAST_RESULTS_URL
            F1Kind.SPRINT -> Jolpica.LAST_SPRINT_URL
            F1Kind.QUALIFYING -> Jolpica.LAST_QUALIFYING_URL
            else -> return null
        }
        return try {
            fetchResults(context, url, network)?.let { Jolpica.parseResults(it, kind) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "Jolpica results unreadable: ${e.javaClass.simpleName}")
            null
        }
    }

    /**
     * The last results' body: fresh when it can be, the cached copy when the network fails, and
     * null when Jolpica says 404, so an empty season never brings back last season's results. (A
     * redraw still reads the cache; [F1Plan]'s 7-day window and the season/round match drop it.)
     */
    private suspend fun fetchResults(context: Context, url: String, network: Boolean): String? = try {
        GlanceNet.get(context, url, RESULTS_MAX_AGE_MS, staleOk = false, network = network)
    } catch (e: CancellationException) {
        throw e
    } catch (e: GlanceNet.HttpException) {
        if (Jolpica.isNoData(e.code)) {
            null
        } else {
            Log.d(TAG, "Jolpica results unavailable: HTTP ${e.code}")
            fetch(context, url, RESULTS_MAX_AGE_MS, network = false)
        }
    } catch (e: GlanceNet.OfflineException) {
        null
    } catch (e: Exception) {
        Log.d(TAG, "Jolpica results unavailable: ${e.javaClass.simpleName}")
        fetch(context, url, RESULTS_MAX_AGE_MS, network = false)
    }

    private suspend fun fetch(context: Context, url: String, maxAgeMs: Long, network: Boolean): String? = try {
        GlanceNet.get(context, url, maxAgeMs, network = network)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        if (e !is GlanceNet.OfflineException) Log.d(TAG, "Jolpica unavailable: ${e.javaClass.simpleName}")
        null
    }
}
