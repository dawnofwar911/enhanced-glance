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

import dev.dawnofwar911.enhancedglance.f1.core.F1DriverStanding
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWidePanels
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide
import android.content.Context
import dev.dawnofwar911.enhancedglance.units.GlanceUnits
import android.graphics.drawable.Icon
import android.os.Bundle
import android.text.format.DateFormat
import android.util.Log
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.f1.F1Config
import dev.dawnofwar911.enhancedglance.f1.F1Intents
import dev.dawnofwar911.enhancedglance.f1.F1LiveAlarm
import dev.dawnofwar911.enhancedglance.f1.F1LiveHub
import dev.dawnofwar911.enhancedglance.f1.F1LiveService
import dev.dawnofwar911.enhancedglance.f1.F1OpenF1Poller
import dev.dawnofwar911.enhancedglance.f1.F1Repository
import dev.dawnofwar911.enhancedglance.f1.F1SignalRClient
import dev.dawnofwar911.enhancedglance.f1.F1Text
import dev.dawnofwar911.enhancedglance.f1.core.F1Card
import dev.dawnofwar911.enhancedglance.f1.core.F1Kind
import dev.dawnofwar911.enhancedglance.f1.core.F1Live
import dev.dawnofwar911.enhancedglance.f1.core.F1LiveField
import dev.dawnofwar911.enhancedglance.f1.core.F1Plan
import dev.dawnofwar911.enhancedglance.f1.core.F1Results
import dev.dawnofwar911.enhancedglance.f1.core.F1Session
import dev.dawnofwar911.enhancedglance.f1.core.F1Settings
import dev.dawnofwar911.enhancedglance.f1.core.F1Weekend
import dev.dawnofwar911.enhancedglance.f1.core.SessionPhase
import dev.dawnofwar911.enhancedglance.launcher.GlanceBundles
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceBold
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceAction
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import java.io.IOException
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Fold Launcher: Formula 1 on At a Glance. Enhanced Glance: the F1 live tracker (M5), the one F1
 * path (it replaces the Jolpica-only countdown ported from Origami's F1Provider; the source's
 * switch keeps Origami's key, so it stays on or off across the update).
 *
 * Cards ([F1Plan]): the countdown to the next shown session, the live card with the chosen
 * fields while it runs, and the results for the chosen hours after. Schedule and results from
 * Jolpica; live data from [F1LiveHub], fed by the live service (or, when Android won't start
 * it, by a one-shot snapshot in each refresh job, about every minute while live).
 */
class F1Provider(context: Context) :
    SmartspaceDataSource(
        context,
        R.string.smartspace_f1,
        GlancePrefs.f1,
    ) {

    private val icon = Icon.createWithResource(context, R.drawable.ic_smartspace_flag)
    override val usesNetwork = true

    override suspend fun snapshot(env: Env): Snapshot {
        val now = env.now
        val settings = F1Config.read(env.prefs)
        F1LiveHub.replay?.let { return replaySnapshot(it, settings, now) }

        val weekends = F1Repository.weekends(context, env.network, now)
        var live = F1LiveHub.live(context, settings.follow)
        val window = F1Plan.liveWindow(weekends, now, settings, live?.liveInfo())
        var fetchAt: Long? = null
        if (window != null) {
            F1LiveAlarm.schedule(context, null)
            // Only a refresh job tries to start the service (a redraw runs inside a broadcast).
            if (!F1LiveService.running && !(env.network && F1LiveService.tryStart(context))) {
                // Job mode: the service can't run, so each refresh job takes a snapshot.
                if (env.network) live = fetchOnce(settings) ?: live
                fetchAt = now + JOB_MODE_INTERVAL_MS
            }
        } else {
            F1LiveAlarm.schedule(context, nextWindow(weekends, now, settings))
        }

        val info = live?.liveInfo()
        val cards = F1Plan.cards(weekends, now, settings, info)
        // Results without live timing's: Jolpica's (race, sprint, qualifying), cached by the refresh job.
        val results = cards.filterIsInstance<F1Card.Results>()
            .filter { card -> live?.isAbout(card.session) != true }
            .mapNotNull { card ->
                F1Repository.lastResults(context, card.session.kind, env.network)
                    ?.takeIf { it.season == card.weekend.season && it.round == card.weekend.round }
                    ?.let { card.session.kind to it }
            }.toMap()
        // Enhanced Glance: the drivers' standings for the wide panels (Jolpica, as the standings screen reads them).
        val standings = if (cards.isNotEmpty()) runCatching { F1Repository.driverStandings(context, env.network) }.getOrDefault(emptyList()) else emptyList()
        val targets = cards.map { card ->
            val cardLive = live?.takeIf { it.isAbout(card.session) }
            toTarget(card, cardLive, settings, now, results[card.session.kind]).copy(wide = widePanel(card, cardLive, settings, standings, results[card.session.kind]))
        }
        return Snapshot(
            targets = targets,
            redrawAt = F1Plan.nextChange(weekends, cards, now, settings),
            fetchAt = fetchAt ?: resultsFetchAt(cards, live, now),
        )
    }

    /** When the next live window opens, for the alarm that starts the live service. */
    private fun nextWindow(weekends: List<F1Weekend>, now: Long, settings: F1Settings): Long? {
        if (!settings.liveCard && settings.alerts.isEmpty()) return null
        return weekends.flatMap { it.sessions }
            .filter { settings.shows(it.kind) && it.start - F1Plan.LIVE_LEAD_MS > now }
            .minOfOrNull { it.start - F1Plan.LIVE_LEAD_MS }
    }

    /** A results card with no live result yet: look again in a few minutes (Jolpica fills in). */
    private fun resultsFetchAt(cards: List<F1Card>, live: F1Live?, now: Long): Long? {
        val results = cards.filterIsInstance<F1Card.Results>().firstOrNull() ?: return null
        if (live?.isAbout(results.session) == true && live.phase.isOver) return null
        return if (now - results.finishedAt < 60 * MINUTE) now + 5 * MINUTE else null
    }

    private suspend fun fetchOnce(settings: F1Settings): F1Live? {
        try {
            val full = F1SignalRClient().snapshot()
            if (full != null) {
                F1LiveHub.applyFull(context, full, F1LiveHub.Source.SNAPSHOT)
                return F1LiveHub.live(context, settings.follow)
            }
            F1LiveHub.apply(context, poller.poll(), F1LiveHub.Source.OPENF1)
            return F1LiveHub.live(context, settings.follow)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            Log.d(TAG, "Live data unavailable: ${e.javaClass.simpleName}")
        } catch (e: RuntimeException) {
            Log.d(TAG, "Live data unreadable: ${e.javaClass.simpleName}")
        }
        return null
    }

    /**
     * A replay (Preview a race, or Developer options): its live card while it plays, then its
     * results card, styled as normal but labelled "Replay" so it's never taken for live.
     */
    private fun replaySnapshot(run: F1LiveHub.ReplayRun, settings: F1Settings, now: Long): Snapshot {
        val live = F1LiveHub.live(context, settings.follow) ?: return Snapshot(emptyList())
        val start = live.sessionStart ?: run.replay.t0
        val kind = F1Kind.ofSessionName(live.sessionName) ?: F1Kind.RACE
        val session = F1Session(kind, start)
        val weekend = F1Weekend("2026", "23", live.meeting ?: run.replay.name, listOf(session))
        val finished = run.finishedAt
        val card = if (finished != null || live.phase.isOver) {
            val at = finished ?: now
            F1Card.Results(weekend, session, at, at + run.resultsMs(settings.resultsMs))
        } else {
            F1Card.Live(weekend, session)
        }
        val target = toTarget(card, live, settings.copy(liveCard = true), now, replay = true)
            .copy(wide = widePanel(card, live, settings, emptyList(), null))
        // The hub redraws as the replay moves; this is only the floor.
        return Snapshot(listOf(target.copy(id = target.id + "-replay")), redrawAt = now + 5_000L)
    }

    private fun toTarget(
        card: F1Card,
        live: F1Live?,
        settings: F1Settings,
        now: Long,
        results: F1Results? = null,
        replay: Boolean = false,
    ): SmartspaceTarget {
        val weekend = card.weekend
        val session = card.session
        val name = F1Text.sessionName(context, session.kind)
        val kindKey = "${weekend.id}-${session.kind}"
        val title: String
        val subtitle: CharSequence
        val bold: GlanceBold.Info
        // The followed drivers' codes the card shows in bold (launcher API: headerAction "emphasis").
        var emphasis: List<String> = emptyList()
        // A replay's "Replay" label: where live shows "Live", and at the end of the eyebrow.
        val replayLabel = context.getString(R.string.f1_replay_label)
        val liveLabel = if (replay) replayLabel else context.getString(R.string.glance_bold_live)
        when (card) {
            is F1Card.Countdown -> {
                title = context.getString(R.string.smartspace_f1_session, name, weekend.shortName)
                subtitle = whenText(session.start, card.minutesUntil)
                val progress = if (card.minutesUntil <= COUNTDOWN_MINUTES) 1f - card.minutesUntil.toFloat() / COUNTDOWN_MINUTES else null
                bold = GlanceBold.Info(
                    eyebrow = weekend.shortName,
                    headline = name,
                    support = subtitle,
                    progress = progress,
                    visuals = listOf(icon),
                    visualStyle = GlanceBold.VisualStyle.TONAL,
                )
            }
            is F1Card.Live -> {
                title = context.getString(if (replay) R.string.f1_card_replay_title else R.string.smartspace_f1_live, name, weekend.shortName)
                // 1-row: flags, lap, the top 3 as codes ("VER NOR PIA"), then the other fields.
                val line = live?.let { F1Text.liveLine(context, it, settings.liveFields) }?.takeIf { it.isNotBlank() }
                subtitle = line ?: context.getString(R.string.smartspace_f1_lap_data_soon)
                val flag = live?.takeIf { F1LiveField.FLAGS in settings.liveFields }?.let { F1Text.flag(context, it) }
                val lap = live?.lap
                val total = live?.totalLaps
                // 2-row: with Top 3 on, the top 3 and their gaps get the supporting line to
                // themselves ("VER · NOR +1.2 · PIA +3.4") and the other fields sit by the eyebrow.
                val two = live?.let { F1Text.twoRow(context, it, settings.liveFields) }
                emphasis = live?.let { F1Text.emphasis(it, settings.liveFields) }.orEmpty()
                bold = GlanceBold.Info(
                    eyebrow = when {
                        replay -> listOfNotNull(weekend.shortName, two?.extras, replayLabel).joinToString(GlanceBold.SEPARATOR)
                        two != null -> listOf(weekend.shortName, two.extras ?: liveLabel).joinToString(GlanceBold.SEPARATOR)
                        else -> weekend.shortName
                    },
                    headline = flag?.let { context.getString(R.string.f1_card_headline_flag, name, it) } ?: name,
                    support = two?.top3 ?: F1Text.join(listOf(liveLabel, subtitle), GlanceBold.SEPARATOR),
                    progress = if (lap != null && total != null && total > 0) lap.toFloat() / total else null,
                    visuals = listOf(icon),
                    visualStyle = GlanceBold.VisualStyle.TONAL,
                )
            }
            is F1Card.Results -> {
                title = context.getString(if (replay) R.string.f1_card_result_replay else R.string.f1_card_result, name, weekend.shortName)
                // The podium always ("1 VER 2 NOR 3 PIA"), your drivers in bold.
                subtitle = resultText(live, results, settings)
                emphasis = F1Text.boldParts(subtitle)
                bold = GlanceBold.Info(
                    eyebrow = if (replay) listOf(weekend.shortName, replayLabel).joinToString(GlanceBold.SEPARATOR) else weekend.shortName,
                    headline = context.getString(R.string.f1_card_result_headline, name),
                    support = subtitle,
                    visuals = listOf(icon),
                    visualStyle = GlanceBold.VisualStyle.TONAL,
                )
            }
        }
        val phase = when (card) {
            is F1Card.Countdown -> "next"
            is F1Card.Live -> "live"
            is F1Card.Results -> "result"
        }
        return SmartspaceTarget(
            id = "f1-$kindKey-$phase",
            headerAction = SmartspaceAction(
                id = "f1Action-$kindKey-$phase",
                icon = icon,
                title = title,
                subtitle = subtitle,
                intent = F1Intents.intent(context, settings.tap),
                extras = emphasis.takeIf { it.isNotEmpty() }?.let { codes ->
                    Bundle().apply { putStringArrayList(GlanceBundles.EXTRA_EMPHASIS, ArrayList(codes)) }
                },
            ),
            score = F1Plan.score(card, now),
            featureType = SmartspaceTarget.FeatureType.FEATURE_SPORTS,
            bold = bold,
        )
    }

    /**
     * Enhanced Glance: the wide card's panel. A countdown lists the weekend's sessions still to come
     * and the championship leader; live, the top five with their team colours and gaps, and the lap
     * or latest race control message; a result, the drivers' standings (else the result's top four).
     */
    private fun widePanel(card: F1Card, live: F1Live?, settings: F1Settings, standings: List<F1DriverStanding>, results: F1Results?): GlanceWide.Detail? {
        return when (card) {
            is F1Card.Countdown -> weekendRows(card.weekend, card.session, settings, standings)
            is F1Card.Live -> {
                // Enhanced Glance: before live timing has cars (or without it), the weekend's
                // sessions and the standings, so the wide panel is never left empty.
                val cars = live?.order?.take(GlanceWide.MAX_PANEL_ROWS).orEmpty()
                if (cars.isEmpty()) return weekendRows(card.weekend, card.session, settings, standings)
                val lapText = live?.lap?.let { lap -> live.totalLaps?.let { context.getString(R.string.wide_f1_lap_of, lap, it) } ?: context.getString(R.string.wide_f1_lap, lap) }
                GlanceWide.Detail.Rows(
                    cars.mapIndexed { i, car ->
                        GlanceWide.Row(
                            lead = (car.position ?: (i + 1)).toString(),
                            title = car.code,
                            stripe = GlanceWidePanels.hexColour(car.teamColour),
                            trailing = if (i == 0) context.getString(R.string.wide_f1_leader_short) else car.gapToLeader ?: car.interval,
                            accent = car.followed,
                        )
                    },
                    caption = listOfNotNull(lapText, live?.latestMessage?.message?.take(80)).joinToString(" · ").ifEmpty { null },
                )
            }
            is F1Card.Results -> {
                if (standings.isNotEmpty()) {
                    GlanceWide.Detail.Rows(
                        standings.take(GlanceWide.MAX_PANEL_ROWS).map { d ->
                            GlanceWide.Row(
                                lead = d.position.toString(),
                                title = d.code,
                                trailing = d.points,
                                accent = settings.follow.matches(d.code, d.number, d.team),
                            )
                        },
                        caption = context.getString(R.string.wide_f1_drivers_standings),
                    )
                } else {
                    val rows = results?.rows?.take(GlanceWide.MAX_PANEL_ROWS).orEmpty()
                    if (rows.isEmpty()) return null
                    GlanceWide.Detail.Rows(
                        rows.mapIndexed { i, r ->
                            GlanceWide.Row(lead = (r.position ?: (i + 1)).toString(), title = r.code, trailing = r.time ?: r.status, accent = settings.follow.matches(r.code, null, r.team))
                        },
                    )
                }
            }
        }
    }

    /**
     * Enhanced Glance: the weekend's sessions from [session] on (up to 3: name and day / time,
     * [session] marked), then the top 3 of the drivers' standings (position, code, points; your
     * driver marked): the countdown's panel, and the live card's until timing has cars. Null
     * when there is neither.
     */
    private fun weekendRows(weekend: F1Weekend, session: F1Session, settings: F1Settings, standings: List<F1DriverStanding>): GlanceWide.Detail? {
        val sessions = weekend.sessions.filter { it.end > session.start - 1 }.sortedBy { it.start }.take(3)
        val rows = sessions.map { s ->
            GlanceWide.Row(title = F1Text.sessionName(context, s.kind), trailing = dayAndTime(s.start), accent = s == session, trailingAccent = s == session)
        } + standings.take(3).mapIndexed { i, d ->
            val yours = settings.follow.matches(d.code, d.number, d.team)
            if (i == 0) {
                // The leader's row says what the list is ("Standings  P1 NOR · 230 pts"); the rest follow it.
                GlanceWide.Row(title = context.getString(R.string.wide_f1_standings), trailing = context.getString(R.string.wide_f1_leader, d.code, d.points), accent = yours)
            } else {
                GlanceWide.Row(lead = d.position.toString(), title = d.code, trailing = d.points, accent = yours)
            }
        }
        return if (rows.isEmpty()) null else GlanceWide.Detail.Rows(rows)
    }

    /** The podium and your drivers: from live timing when it followed the session, else Jolpica's results. */
    private fun resultText(live: F1Live?, results: F1Results?, settings: F1Settings): CharSequence {
        if (live != null && (live.phase.isOver || live.phase == SessionPhase.STOPPED) && live.order.isNotEmpty()) {
            return F1Text.resultLine(context, live)
        }
        if (results != null) {
            return F1Text.resultLine(context, results) { code, team -> settings.follow.matches(code, null, team) }
        }
        return context.getString(R.string.f1_card_result_soon)
    }

    override fun startLive() {
        // The settings screen opened: if a session is live, follow it (allowed from the foreground).
        if (F1LiveHub.replay == null && !F1LiveService.running) {
            scope.launchSafely {
                val prefs = GlancePrefs.get(context).snapshot()
                if (prefs[GlancePrefs.f1.key] != true) return@launchSafely
                val settings = F1Config.read(prefs)
                val now = System.currentTimeMillis()
                val weekends = F1Repository.weekends(context, network = false, now)
                if (F1Plan.liveWindow(weekends, now, settings, F1LiveHub.live(context, settings.follow)?.liveInfo()) != null) {
                    F1LiveService.tryStart(context)
                }
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private fun CoroutineScope.launchSafely(block: suspend () -> Unit) {
        launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.d(TAG, "F1 start check failed: ${e.javaClass.simpleName}")
            }
        }
    }

    /** "in 25 min", "in 2 h 15 min", or "Sat 14:00" when it's more than 6 h away. */
    private fun whenText(start: Long, minutesUntil: Long): String = when {
        minutesUntil < 60 -> context.getString(R.string.smartspace_glance_in_minutes, minutesUntil)
        minutesUntil < 6 * 60 -> context.getString(R.string.smartspace_glance_in_hours_minutes, minutesUntil / 60, minutesUntil % 60)
        else -> dayAndTime(start)
    }

    private fun dayAndTime(time: Long): String {
        val day = DateFormat.format("EEE", time)
        return "$day ${GlanceUnits.shortTime(context, time)}"
    }

    /** Qualifying in 2 h 15 min, and the race live. */
    override fun sample(now: Long): List<SmartspaceTarget> {
        val quali = F1Session(F1Kind.QUALIFYING, now + 135 * MINUTE)
        val race = F1Session(F1Kind.RACE, now - 40 * MINUTE)
        val weekend = F1Weekend("sample", "0", "Abu Dhabi Grand Prix", listOf(quali, race))
        val settings = F1Settings()
        val sampleStandings = listOf(
            F1DriverStanding(1, "230", 6, "NOR", "", "", null, null),
            F1DriverStanding(2, "224", 7, "VER", "", "", null, null),
            F1DriverStanding(3, "219", 4, "PIA", "", "", null, null),
        )
        val countdown = F1Card.Countdown(weekend, quali, 135)
        val live = F1Card.Live(weekend, race)
        return listOf(
            toTarget(countdown, null, settings, now).copy(wide = widePanel(countdown, null, settings, sampleStandings, null)),
            toTarget(live, null, settings, now).copy(wide = widePanel(live, null, settings, sampleStandings, null)),
        )
    }

    private companion object {
        const val TAG = "F1Provider"
        const val MINUTE = 60_000L
        const val COUNTDOWN_MINUTES = 180L // Fold
        const val JOB_MODE_INTERVAL_MS = 60_000L
        val poller = F1OpenF1Poller()
    }
}
