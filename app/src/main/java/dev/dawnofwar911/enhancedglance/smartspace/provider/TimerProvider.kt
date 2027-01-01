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

import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Bundle
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.Chronometer
import android.widget.FrameLayout
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.notify.GlanceNotifications
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceBold
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceButton
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceButtons
import dev.dawnofwar911.enhancedglance.smartspace.glance.PhoneTimerActions
import dev.dawnofwar911.enhancedglance.smartspace.glance.PhoneTimerEvents
import dev.dawnofwar911.enhancedglance.smartspace.glance.TimerEventLog
import dev.dawnofwar911.enhancedglance.smartspace.glance.TimerRinging
import dev.dawnofwar911.enhancedglance.smartspace.glance.TimerActions
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceTimers
import dev.dawnofwar911.enhancedglance.smartspace.glance.LiveTimerExtras
import dev.dawnofwar911.enhancedglance.smartspace.glance.PausedTimers
import dev.dawnofwar911.enhancedglance.smartspace.glance.TimerSources
import dev.dawnofwar911.enhancedglance.smartspace.glance.TimerViewsScan
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceAction
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Fold Launcher: a running countdown timer from the phone's clock app on At a Glance.
 * "Timer · 4:32 left" (or the timer's label), ticking every second; tap opens the clock app.
 *
 * Understands:
 * - any notification with a counting-down chronometer (EXTRA_SHOW_CHRONOMETER + EXTRA_CHRONOMETER_COUNT_DOWN, `when` = end),
 * - clock apps that draw their own chronometer in a custom view (Google Clock), by inflating it,
 * - as a last resort for clock apps, a "4:32" in the notification text.
 *
 * 1.0.1: beyond the three built-in clocks, any clock app and any app's alarm / stopwatch /
 * timer-like ongoing notification ([TimerSources]); Samsung's and Google's formats are unchanged.
 *
 * Enhanced Glance: reads the app's own notification listener (GlanceNotificationListener) instead
 * of the launcher's. The widget doesn't redraw every second: the time left is a Chronometer the
 * system counts down; the widget redraws each minute (the track) and when the timer ends.
 */
class TimerProvider(context: Context) :
    SmartspaceDataSource(
        context,
        R.string.smartspace_phone_timers,
        GlancePrefs.phoneTimers,
    ) {

    private val icon = Icon.createWithResource(context, R.drawable.ic_smartspace_timer)
    private val parsedCache = mutableMapOf<String, Pair<Long, PhoneTimer?>>()

    private data class PhoneTimer(
        val timer: GlanceTimers.Timer,
        val contentIntent: PendingIntent?,
        /** Known to be running (or, with [pausedUntimed], paused), but the app doesn't say how long is left. */
        val untimed: Boolean = false,
        /** Paused, time left unknown: the card says "Paused" with no time. */
        val pausedUntimed: Boolean = false,
        /** Enhanced Glance: the notification's key and actions, for the card's buttons ([TimerActions]). */
        val notificationKey: String? = null,
        val actions: List<TimerActions.Action> = emptyList(),
        /** What a ringing timer's Stop falls back to when [actions] has none ([TimerActions.Fallback]). */
        val fallback: TimerActions.Fallback = TimerActions.Fallback(),
    )

    override suspend fun snapshot(env: Env): Snapshot {
        val sbns = GlanceNotifications.current()
        // Inflating a clock app's custom view (Google Clock) must happen on the main thread.
        val timers = withContext(Dispatchers.Main) { parseAll(sbns) }
        if (timers.isEmpty()) return Snapshot(emptyList())
        val now = System.currentTimeMillis()
        val urgent = GlanceTimers.mostUrgent(timers.map { it.timer }, now)
        val phoneTimer = timers.firstOrNull { it.timer == urgent && !it.untimed }
        val target = phoneTimer?.let { buildTarget(it, now) }
            ?: timers.filter { it.untimed }.minByOrNull { if (it.pausedUntimed) 1 else 0 }?.let { buildUntimedTarget(it) }
        val endsAt = phoneTimer?.timer?.endsAt
        val redrawAt = when {
            endsAt == null -> null
            endsAt > now -> minOf(endsAt + 50, now + PROGRESS_REDRAW_MS)
            else -> endsAt + if (phoneTimer?.timer?.ringing == true) GlanceTimers.RINGING_HOLD_MS else GlanceTimers.RINGING_GRACE_MS
        }
        return Snapshot(listOfNotNull(target), redrawAt = redrawAt)
    }

    /**
     * Runs [block] on the paused-timers memory (loaded from private storage on first use) and
     * saves it when [block] changed it. Times and notification keys only.
     */
    private fun <T> pauseMemory(block: (PausedTimers.Memory) -> T): T = synchronized(PAUSE_LOCK) {
        val prefs = context.applicationContext.getSharedPreferences(PAUSE_MEMORY_FILE, Context.MODE_PRIVATE)
        val memory = pauseMemoryLoaded ?: PausedTimers.Memory.decode(prefs.getString(PAUSE_MEMORY_KEY, null))
            .also { pauseMemoryLoaded = it }
        val before = memory.encode()
        val result = block(memory)
        val after = memory.encode()
        if (after != before) prefs.edit().putString(PAUSE_MEMORY_KEY, after).apply()
        result
    }

    private fun isGroupSummary(n: Notification) = (n.flags and Notification.FLAG_GROUP_SUMMARY) != 0

    private var lastSeen: List<StatusBarNotification> = emptyList()

    private fun hasGroupChildren(sbn: StatusBarNotification) = lastSeen.any {
        it.key != sbn.key && it.packageName == sbn.packageName && it.groupKey == sbn.groupKey
    }

    private fun parseAll(sbns: List<StatusBarNotification>): List<PhoneTimer> {
        lastSeen = sbns
        val live = sbns.mapTo(mutableSetOf()) { it.key }
        parsedCache.keys.retainAll(live)
        synchronized(firstSeen) { firstSeen.keys.retainAll(live) }
        // Only once the listener has given a list: an empty one may just mean it isn't connected yet.
        if (sbns.isNotEmpty()) pauseMemory { it.retain(live, System.currentTimeMillis()) }
        return sbns.mapNotNull { sbn ->
            val cached = parsedCache[sbn.key]
            if (cached != null && cached.first == sbn.postTime) {
                cached.second
            } else {
                val parsed = runCatching { parse(sbn) }
                    .onFailure { Log.d(TAG, "Could not read a timer notification: ${it.javaClass.simpleName}") }
                    .getOrNull()
                parsedCache[sbn.key] = sbn.postTime to parsed
                parsed
            }
        }
    }

    /** [readTimer], and what a running timer's end was, so a later pause can say what was left ([PausedTimers.Memory]). */
    private fun parse(sbn: StatusBarNotification, trace: MutableList<String>? = null): PhoneTimer? {
        val read = readTimer(sbn, trace)
        if (read == null) {
            TimerEventLog.verdict(sbn.key, sbn.postTime, "not a timer (${trace?.lastOrNull { it.startsWith("path=") } ?: "no countdown found"})")
            return null
        }
        // Enhanced Glance: the clock app's own actions, for Stop / Pause / Resume / Cancel on the card
        val n = sbn.notification
        val actions = n?.let { PhoneTimerActions.actionsOf(it) }.orEmpty()
        val parsed = read.copy(
            notificationKey = sbn.key,
            actions = actions,
            fallback = n?.let { fallbackOf(sbn, it, actions, read.fallback) } ?: TimerActions.Fallback(),
        )
        val timer = parsed.timer
        val now = System.currentTimeMillis()
        when {
            timer.ringing -> Unit
            parsed.pausedUntimed || timer.isPaused && !parsed.untimed -> PhoneTimerEvents.markTimer(sbn.key, now)
            // Running again (resumed): forget the paused time, the live countdown is read as before.
            parsed.untimed -> {
                PhoneTimerEvents.markTimer(sbn.key, now)
                pauseMemory { it.onRunning(sbn.key, null, now) }
            }
            else -> {
                if (timer.endsAt == null || timer.endsAt > now) PhoneTimerEvents.markTimer(sbn.key, now)
                pauseMemory { it.onRunning(sbn.key, timer.endsAt, now) }
                // So the clock app's "time's up" notification can be told apart from an alarm's
                timer.endsAt?.let { end -> PhoneTimerEvents.noteTimerEnd(sbn.packageName, end, timer.label) }
            }
        }
        TimerEventLog.verdict(sbn.key, sbn.postTime, describe(parsed, now))
        return parsed
    }

    /**
     * A ringing timer's Stop when the notification's actions have none: a Stop / Dismiss drawn in
     * its views (read only for a clock app whose actions don't stop it), its delete intent, then
     * its content intent (Open). Main thread (inflates the views).
     */
    private fun fallbackOf(
        sbn: StatusBarNotification,
        n: Notification,
        actions: List<TimerActions.Action>,
        known: TimerActions.Fallback,
    ): TimerActions.Fallback {
        val stops = actions.filterNot { it.needsInput }.any {
            it.role == TimerActions.Role.STOP || it.role == TimerActions.Role.CANCEL || it.role == TimerActions.Role.RESET
        }
        val views = when {
            known.viewButtons.isNotEmpty() -> known.viewButtons
            stops || !TimerSources.isClockApp(sbn.packageName) -> emptyList()
            else -> runCatching { PhoneTimerEvents.viewButtons(context, n) }.getOrDefault(emptyList())
        }
        return TimerActions.Fallback(views, n.deleteIntent != null, n.contentIntent != null)
    }

    /** The event log's words for what the card made of a timer. */
    private fun describe(parsed: PhoneTimer, now: Long): String = when {
        parsed.timer.ringing -> "ringing"
        parsed.pausedUntimed -> "paused (no time)"
        parsed.untimed -> "running (no time)"
        else -> when (val st = GlanceTimers.stateOf(parsed.timer, now)) {
            is GlanceTimers.State.Running -> "running, ${st.remainingMs / 1000}s left"
            is GlanceTimers.State.Paused -> "paused, ${st.remainingMs / 1000}s left"
            GlanceTimers.State.Ringing -> "finished by its countdown (time's up, not marked ringing by the app)"
            null -> "ended"
        }
    }

    private fun readTimer(sbn: StatusBarNotification, trace: MutableList<String>? = null): PhoneTimer? {
        val n = sbn.notification ?: return null
        val extras = n.extras
        // 1.0.1: any clock app (or app named like one) and any app's alarm / stopwatch / timer-like
        // ongoing notification, not just the three built-in clocks (TimerSources).
        val isClockApp = TimerSources.isClockApp(sbn.packageName)
        val category = n.category
        val ongoing = (n.flags and Notification.FLAG_ONGOING_EVENT) != 0
        val timerWording = mentionsTimer(n)
        val label = labelOf(n)
        val key = "${sbn.packageName}:${sbn.key}"
        val paused = looksPaused(n)

        // 0a. Enhanced Glance: a finished timer still ringing (Stop / Dismiss, no Pause / Resume).
        ringingTimer(sbn, n, isClockApp, timerWording, key, trace)?.let { return it }

        // 0. Android 17 MetricStyle (Google Clock on SDK 37): the timer is a TimeDifference metric.
        metricTimer(n, key)?.let { trace?.add("path=metric"); return PhoneTimer(it, n.contentIntent) }

        // 1. A standard counting-down chronometer: `when` is the end time.
        if (extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER) &&
            extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN)
        ) {
            trace?.add("path=chronometer-extras")
            return PhoneTimer(GlanceTimers.Timer(key, label, n.`when`), n.contentIntent)
        }
        if (!TimerSources.mayDrawTimer(sbn.packageName, category, ongoing, timerWording)) {
            trace?.add("path=none (not a timer source)")
            return null
        }

        // 2. A custom view with its own chronometer (Google Clock draws one this way).
        val now = System.currentTimeMillis()
        val views = viewsOf(n)
        (chronometerEnd(sbn, views, trace) ?: parcelChronometerEnd(sbn, views, trace))?.let { found ->
            val (endsAt, remainingAtPost) = found
            // A chronometer the app stopped is a paused timer, even where its buttons don't say so.
            val timer = if (paused || found.stopped) {
                GlanceTimers.Timer(key, label, endsAt = null, pausedRemaining = remainingAtPost)
            } else {
                GlanceTimers.Timer(key, label, endsAt)
            }
            return PhoneTimer(timer, n.contentIntent)
        }

        // 2b. One UI Live Notification / Now Bar and Android 16 Live Update extras: a chronometer
        // base key, a chip RemoteViews nested anywhere in the extras, a chip / short critical text
        // (LiveTimerExtras), in the notification and then in its public version.
        // Not for a stopwatch: its chip counts up, and its "4:32" isn't a time left.
        val stopwatch = category == TimerSources.CATEGORY_STOPWATCH ||
            extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.contains("stopwatch", ignoreCase = true) == true
        (if (stopwatch) null else liveExtrasTimer(sbn, n, trace))?.let { found ->
            val timer = if (paused || found.stopped) {
                val left = found.remaining ?: found.endsAt?.let { it - now } ?: 0L
                GlanceTimers.Timer(key, label, endsAt = null, pausedRemaining = left.coerceAtLeast(0L))
            } else {
                GlanceTimers.Timer(key, label, found.endsAt)
            }
            return PhoneTimer(timer, n.contentIntent)
        }

        // 2c. A paused timer whose notification carries no countdown (Samsung Clock, One UI 9: the
        // chip's chronometer is reset and the texts hold no time). Never "Running" while the
        // buttons say it's paused. Not where the standard texts hold an m:ss (AOSP Clock: step 3).
        if (paused && !stopwatch && !(isGroupSummary(n) && hasGroupChildren(sbn))) {
            val writes = isClockApp && TimerSources.mayWriteTimer(sbn.packageName, category, ongoing, timerWording)
            if (!writes || textRemaining(n) == null) {
                pausedTimer(sbn, n, views, now, key, label, trace)?.let { return it }
            }
        }

        // 3. Clock apps only: a remaining time written in an ongoing timer's text.
        // Kept narrow so an alarm ("7:00") or a stopwatch never reads as a timer.
        if (!isClockApp || !TimerSources.mayWriteTimer(sbn.packageName, category, ongoing, timerWording)) {
            trace?.add("path=none (no countdown; text not read: clock=$isClockApp ongoing=$ongoing timerWords=$timerWording)")
            return null
        }
        // 3a. A `when` in the next day on a running timer is its end (One UI's status bar chip counts down to it).
        if (!paused) {
            TimerSources.endFromWhen(n.`when`, now)?.let {
                trace?.add("path=when")
                return PhoneTimer(GlanceTimers.Timer(key, label, it), n.contentIntent)
            }
        }
        val remaining = textRemaining(n)
        if (remaining == null && sbn.packageName == SAMSUNG_CLOCK && !paused) {
            // Fallback when the chip can't be inflated: "15 m / 7:58 am" carries the end clock time.
            samsungEndFromText(n, now)?.let {
                trace?.add("path=samsung-end-text")
                return PhoneTimer(GlanceTimers.Timer(key, label, it), n.contentIntent)
            }
        }
        if (remaining == null && !paused && looksRunning(n)) {
            // Last try: a running timer whose texts (its own, its group's, its public version's)
            // give its length ("10 min"), counted from when it was first seen running.
            durationFromTexts(sbn, n)?.let { (duration, where) ->
                val start = synchronized(firstSeen) { firstSeen.getOrPut(sbn.key) { sbn.postTime } }
                val endsAt = start + duration
                if (endsAt > now) {
                    trace?.add("path=duration-text ($where, from first seen ${rel(start - now)})")
                    return PhoneTimer(GlanceTimers.Timer(key, label, endsAt), n.contentIntent)
                }
            }
        }
        if (remaining == null && paused) {
            trace?.add("path=none (paused, no time found)")
            return null
        }
        if (remaining == null) {
            // Nothing a listener can read says how long is left (the debug report's timer lines
            // show what was tried), so all we can honestly say is that one is running.
            if (sbn.packageName == SAMSUNG_CLOCK && !(isGroupSummary(n) && hasGroupChildren(sbn))) {
                trace?.add("path=untimed (running, time left not found)")
                return PhoneTimer(GlanceTimers.Timer(key, label, endsAt = null), n.contentIntent, untimed = true)
            }
            trace?.add("path=none (no time found)")
            return null
        }
        trace?.add("path=text")
        val timer = if (paused) {
            GlanceTimers.Timer(key, label, endsAt = null, pausedRemaining = remaining)
        } else {
            GlanceTimers.Timer(key, label, sbn.postTime + remaining)
        }
        return PhoneTimer(timer, n.contentIntent)
    }

    /**
     * Enhanced Glance: a timer that has finished and is still ringing ([TimerRinging.classify]:
     * no Pause / Resume / Snooze, something says it rings, something says it is a timer). It ended
     * at that timer's end, else the notification's `when` (in the last hour), else when first seen.
     * The buttons drawn in its views are read (for the classification and Stop) when its actions
     * don't stop it.
     */
    private fun ringingTimer(
        sbn: StatusBarNotification,
        n: Notification,
        isClockApp: Boolean,
        timerWording: Boolean,
        key: String,
        trace: MutableList<String>?,
    ): PhoneTimer? {
        if (!isClockApp && n.category != TimerSources.CATEGORY_ALARM && n.fullScreenIntent == null) return null
        val now = System.currentTimeMillis()
        val actions = PhoneTimerActions.actionsOf(n).filterNot { it.needsInput }
        if (actions.any { it.role == TimerActions.Role.PAUSE || it.role == TimerActions.Role.RESUME || it.role == TimerActions.Role.SNOOZE }) {
            return null
        }
        val actionStops = actions.any { it.role == TimerActions.Role.STOP }
        val views = if (isClockApp && !actionStops) {
            runCatching { PhoneTimerEvents.viewButtons(context, n) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val texts = ringingTexts(n)
        val base = PhoneTimerEvents.signals(sbn, views, now)
        val signals = base.copy(
            timesUpText = base.timesUpText || texts.any { isTimesUp(it) },
            timerWords = base.timerWords || timerWording || texts.any { TimerSources.mentionsTimer(it) || TimerRinging.hasTimerWords(it) },
        )
        val verdict = TimerRinging.classify(signals)
        if (!verdict.ringing) {
            trace?.add("ringing? no: ${verdict.reason}")
            return null
        }
        val recent = PhoneTimerEvents.recentEnd(sbn.packageName, sbn.postTime)
        val endsAt = recent?.endsAt
            ?: n.`when`.takeIf { it in (now - GlanceTimers.RINGING_HOLD_MS)..now }
            ?: synchronized(firstSeen) { firstSeen.getOrPut(sbn.key) { sbn.postTime } }
        val label = labelOf(n)?.takeUnless { isTimesUp(it) } ?: recent?.label
        trace?.add("path=ringing (${verdict.reason}; view buttons=${views.size})")
        return PhoneTimer(
            GlanceTimers.Timer(key, label, endsAt, ringing = true),
            n.contentIntent,
            fallback = TimerActions.Fallback(views, n.deleteIntent != null, n.contentIntent != null),
        )
    }

    /** The texts a ringing timer's notification shows: the standard and One UI ones, and its content view's. */
    @Suppress("DEPRECATION")
    private fun ringingTexts(n: Notification): List<String> {
        val views = listOfNotNull(n.contentView, n.bigContentView, n.headsUpContentView).flatMap { v ->
            runCatching { TimerViewsScan.texts(parcelWords(v)) }.getOrDefault(emptyList())
        }
        return timeTexts(n).map { it.second } + views
    }

    private fun isTimesUp(text: String): Boolean = TimerRinging.isTimesUp(text)

    /**
     * A paused timer's time left ([PausedTimers.resolve]): remembered from when it was running,
     * else the chip view's text, a stopped chip chronometer, or a worded duration in One UI's info
     * texts. With none of those, a Samsung Clock timer still shows as Paused (no time); another
     * app's falls through to the text steps. The trace names the source, never a text.
     */
    private fun pausedTimer(
        sbn: StatusBarNotification,
        n: Notification,
        views: List<Pair<String, android.widget.RemoteViews>>,
        now: Long,
        key: String,
        label: String?,
        trace: MutableList<String>?,
    ): PhoneTimer? {
        val remembered = pauseMemory { it.onPaused(sbn.key, sbn.postTime, now) }
        var chipTexts = emptyList<String>()
        var stoppedLeft: Long? = null
        if (remembered == null) {
            val elapsedNow = SystemClock.elapsedRealtime()
            val elapsedAtPost = elapsedNow - (now - sbn.postTime)
            // The chip's own views (One UI's chronometer / chip / Now Bar RemoteViews), not the expanded notification.
            val chipViews = views.filter { (name, _) -> CHIP_VIEW_WORDS.any { name.contains(it, ignoreCase = true) } }
            val texts = mutableListOf<String>()
            for ((name, remoteViews) in chipViews) {
                val words = runCatching { parcelWords(remoteViews) }.getOrNull() ?: continue
                val found = TimerViewsScan.texts(words)
                trace?.add("paused chip $name: ${found.size} texts, ${found.count { TimerSources.hasTime(it) }} with a time")
                texts += found
                if (stoppedLeft == null) {
                    stoppedLeft = TimerViewsScan.scan(words)?.let { c ->
                        PausedTimers.stoppedLeft(c.base, c.countDown, c.started, elapsedAtPost)
                    }
                }
            }
            chipTexts = texts
        }
        val info = n.extras.keySet().sorted()
            .filter { TimerSources.isSamsungLiveKey(it) && it.endsWith("Info") }
            .mapNotNull { extrasText(n.extras, it) }
        val result = PausedTimers.resolve(remembered, chipTexts, stoppedLeft, info)
        val first = if (remembered != null) pauseMemory { it.pausedSource(sbn.key) } else null
        trace?.add(
            "paused time from: ${result.source.label}" +
                if (first != null && first != PausedTimers.Source.REMEMBERED) " (first read from ${first.label})" else "",
        )
        val left = result.remainingMs
        if (left != null) {
            // Remember a time read now too, so it stays put (and survives a restart) while paused.
            if (remembered == null) pauseMemory { it.rememberPaused(sbn.key, left, result.source, now) }
            trace?.add("path=paused (${result.source.name.lowercase()})")
            return PhoneTimer(GlanceTimers.Timer(key, label, endsAt = null, pausedRemaining = left), n.contentIntent)
        }
        if (sbn.packageName == SAMSUNG_CLOCK) {
            trace?.add("path=paused-untimed")
            return PhoneTimer(GlanceTimers.Timer(key, label, endsAt = null), n.contentIntent, untimed = true, pausedUntimed = true)
        }
        return null
    }

    /**
     * A running or paused timer from an Android 17 MetricStyle notification (Google Clock).
     * Read straight from the extras the style writes ("android.metrics"), which works even
     * where rebuilding the style through Notification.Builder doesn't.
     */
    @Suppress("DEPRECATION")
    private fun metricTimer(n: Notification, key: String): GlanceTimers.Timer? {
        val extras = n.extras
        val metrics = (extras.get(EXTRA_METRICS) as? ArrayList<*>)?.filterIsInstance<Bundle>()
            ?.takeIf { it.isNotEmpty() } ?: return null
        val critical = metrics.getOrNull(extras.getInt(EXTRA_METRICS_CRITICAL, 0))
        val timers = (listOfNotNull(critical) + metrics).mapNotNull { metric ->
            val value = metric.getBundle("value") ?: return@mapNotNull null
            if (value.getInt("_type") != METRIC_TYPE_TIME_DIFFERENCE || !value.getBoolean("countDown")) {
                return@mapNotNull null
            }
            metric to value
        }
        val (metric, value) = timers.firstOrNull() ?: return null
        val label = metric.getCharSequence("label")?.toString()?.trim()?.trimEnd(':')?.trim()
            ?.takeIf { l -> l.isNotEmpty() && GENERIC_TITLES.none { l.equals(it, ignoreCase = true) } }
            ?.take(MAX_LABEL)
            ?: labelOf(n)
        if (value.containsKey("pausedDuration")) {
            return GlanceTimers.Timer(key, label, endsAt = null, pausedRemaining = value.getLong("pausedDuration"))
        }
        val endsAt = when {
            value.containsKey("zeroTime") -> value.getLong("zeroTime")
            value.containsKey("zeroElapsedRealtime") ->
                GlanceTimers.endFromChronometerBase(value.getLong("zeroElapsedRealtime"), clocksNow())
            else -> return null
        }
        return GlanceTimers.Timer(key, label, endsAt)
    }

    /** A chronometer's end (epoch ms), what was left when posted, and whether the app stopped it. */
    private data class Countdown(val endsAt: Long, val remainingAtPost: Long, val stopped: Boolean = false)

    /** The notification's RemoteViews, each with a name for the debug report. */
    @Suppress("DEPRECATION")
    private fun viewsOf(n: Notification): List<Pair<String, android.widget.RemoteViews>> {
        // One UI keeps its live chronometer in the Now Bar / chip extras (the chronometer view first).
        val inExtras = remoteViewsIn(n.extras).sortedByDescending { (k, _) -> k.contains("chronometer", ignoreCase = true) }
        val pub = n.publicVersion
        return inExtras + listOfNotNull(
            n.contentView?.let { "content" to it },
            n.bigContentView?.let { "big" to it },
            n.headsUpContentView?.let { "headsUp" to it },
            pub?.contentView?.let { "public.content" to it },
            pub?.bigContentView?.let { "public.big" to it },
        ) + (pub?.extras?.let { remoteViewsIn(it) }?.map { (k, v) -> "public.$k" to v } ?: emptyList())
    }

    /** Every RemoteViews in [extras] and its nested bundles / arrays, with its key path. */
    @Suppress("DEPRECATION")
    private fun remoteViewsIn(extras: Bundle?, prefix: String = "", depth: Int = 0): List<Pair<String, android.widget.RemoteViews>> {
        if (extras == null || depth > 4) return emptyList()
        return extras.keySet().sorted().flatMap { key ->
            when (val v = runCatching { extras.get(key) }.getOrNull()) {
                is android.widget.RemoteViews -> listOf("$prefix$key" to v)
                is Bundle -> remoteViewsIn(v, "$prefix$key/", depth + 1)
                is Array<*> -> v.filterIsInstance<Bundle>().flatMapIndexed { i, b -> remoteViewsIn(b, "$prefix$key[$i]/", depth + 1) }
                is List<*> -> v.filterIsInstance<Bundle>().flatMapIndexed { i, b -> remoteViewsIn(b, "$prefix$key[$i]/", depth + 1) }
                else -> emptyList()
            }
        }
    }

    /**
     * The extras as a plain tree for [LiveTimerExtras]: bundles as maps, texts as strings, arrays as
     * lists, a RemoteViews as what a parcel scan of it found, anything else by its type.
     */
    @Suppress("DEPRECATION")
    private fun extrasTree(extras: Bundle?, depth: Int = 0): Map<String, Any?> {
        if (extras == null) return emptyMap()
        return extras.keySet().associateWith { key ->
            runCatching { treeValue(extras.get(key), depth) }.getOrElse { LiveTimerExtras.Opaque("unreadable") }
        }
    }

    private fun treeValue(v: Any?, depth: Int): Any? = when (v) {
        null, is Boolean, is Number -> v
        is CharSequence -> v.toString()
        is Bundle -> if (depth < 4) extrasTree(v, depth + 1) else LiveTimerExtras.Opaque("Bundle")
        is android.widget.RemoteViews -> remoteViewsInfo(v)
        is Array<*> -> v.map { treeValue(it, depth + 1) }
        is List<*> -> v.map { treeValue(it, depth + 1) }
        is IntArray -> LiveTimerExtras.Opaque("int[${v.size}]")
        is LongArray -> LiveTimerExtras.Opaque("long[${v.size}]")
        is FloatArray -> LiveTimerExtras.Opaque("float[${v.size}]")
        is BooleanArray -> LiveTimerExtras.Opaque("boolean[${v.size}]")
        is ByteArray -> LiveTimerExtras.Opaque("byte[${v.size}]")
        else -> LiveTimerExtras.Opaque(v.javaClass.simpleName.ifEmpty { "object" })
    }

    private fun remoteViewsInfo(v: android.widget.RemoteViews): LiveTimerExtras.Views {
        val words = runCatching { parcelWords(v) }.getOrNull()
        return LiveTimerExtras.Views(bytes = (words?.size ?: 0) * 4, chrono = words?.let { TimerViewsScan.scan(it) })
    }

    /** [LiveTimerExtras.find] over the notification's extras, then its public version's. */
    private fun liveExtrasTimer(
        sbn: StatusBarNotification,
        n: Notification,
        trace: MutableList<String>?,
    ): LiveTimerExtras.Found? {
        val sources = listOfNotNull(
            "extras" to n.extras,
            n.publicVersion?.extras?.let { "public" to it },
        )
        for ((name, bundle) in sources) {
            val tree = extrasTree(bundle)
            // Both clocks read together, here: never a wall time read before the views were inflated.
            val clocks = clocksNow()
            val found = LiveTimerExtras.find(tree, clocks.wall, clocks.elapsed, sbn.postTime) ?: continue
            trace?.add("path=live-extras ($name ${found.source})")
            return found
        }
        trace?.add("live-extras: no time (${sources.joinToString { it.first }})")
        return null
    }

    /** A worded duration ("10 min") in the texts of the notification, its group's other notifications, or its public version. */
    private fun durationFromTexts(sbn: StatusBarNotification, n: Notification): Pair<Long, String>? {
        val siblings = lastSeen.filter { it.key != sbn.key && it.packageName == sbn.packageName && it.groupKey == sbn.groupKey }
            .mapNotNull { it.notification }
        val sources = listOf("own" to n) + siblings.map { "group" to it } +
            (listOfNotNull(n.publicVersion) + siblings.mapNotNull { it.publicVersion }).map { "public" to it }
        for ((where, note) in sources) {
            for ((_, text) in timeTexts(note)) {
                TimerSources.durationFromText(text)?.let { return it to where }
            }
        }
        return null
    }

    /** Clock apps offer "Pause" on a running timer (and no "Resume"). */
    private fun looksRunning(n: Notification): Boolean {
        val titles = n.actions?.mapNotNull { it.title?.toString()?.lowercase() } ?: return false
        return titles.any { t -> PAUSE_WORDS.any { t.contains(it) } } && titles.none { t -> RESUME_WORDS.any { t.contains(it) } }
    }

    /**
     * End time (epoch ms) of a counting-down Chronometer in the notification's own views, and what
     * was left when posted, by inflating them (Google Clock's custom view, Samsung's chip).
     */
    private fun chronometerEnd(
        sbn: StatusBarNotification,
        views: List<Pair<String, android.widget.RemoteViews>>,
        trace: MutableList<String>?,
    ): Countdown? {
        if (views.isEmpty()) return null
        val parent = FrameLayout(context)
        for ((name, remoteViews) in views) {
            val root = runCatching { remoteViews.apply(context, parent) }
                .onFailure { trace?.add("inflate $name: ${it.javaClass.simpleName}") }
                .getOrNull() ?: continue
            val chronometer = findChronometer(root)
            // Both clocks read now, after the (slow) inflate: never a wall time from before it.
            val clocks = clocksNow()
            val elapsedNow = clocks.elapsed
            if (chronometer == null) {
                trace?.add("inflate $name: ok, no chronometer")
                continue
            }
            val delta = chronometer.base - elapsedNow
            trace?.add("inflate $name: chronometer countDown=${chronometer.isCountDown} base=${rel(delta)}")
            // A base in the future is a countdown even where the flag isn't set (a count-up from the future makes no sense).
            if (!chronometer.isCountDown && delta <= 0) continue
            if (delta > DAY_MS || delta < -DAY_MS) continue
            val endsAt = GlanceTimers.endFromChronometerBase(chronometer.base, clocks)
            val elapsedAtPost = elapsedNow - (clocks.wall - sbn.postTime)
            trace?.add("path=inflated-$name")
            return Countdown(endsAt, chronometer.base - elapsedAtPost)
        }
        return null
    }

    /**
     * The same, read out of the parcelled RemoteViews ([TimerViewsScan]) when inflating them gave
     * no usable chronometer: Samsung Clock's chip can't always be built in another app.
     */
    private fun parcelChronometerEnd(
        sbn: StatusBarNotification,
        views: List<Pair<String, android.widget.RemoteViews>>,
        trace: MutableList<String>?,
    ): Countdown? {
        for ((name, remoteViews) in views) {
            val words = runCatching { parcelWords(remoteViews) }
                .onFailure { trace?.add("scan $name: ${it.javaClass.simpleName}") }
                .getOrNull() ?: continue
            val chrono = TimerViewsScan.scan(words)
            val clocks = clocksNow()
            val elapsedNow = clocks.elapsed
            if (chrono == null) {
                val texts = TimerViewsScan.texts(words)
                trace?.add("scan $name: ${words.size} words, no chronometer, ${texts.size} texts (${texts.count { TimerSources.hasTime(it) }} with a time)")
                continue
            }
            trace?.add("scan $name: base=${rel(chrono.base - elapsedNow)} countDown=${chrono.countDown} started=${chrono.started}")
            val endsAt = TimerViewsScan.endsAt(chrono, clocks.wall, clocks.elapsed) ?: continue
            val elapsedAtPost = elapsedNow - (clocks.wall - sbn.postTime)
            trace?.add("path=scanned-$name")
            return Countdown(endsAt, chrono.base - elapsedAtPost, stopped = chrono.started == false)
        }
        return null
    }

    /** The RemoteViews' parcel as 32-bit words (a word the parcel won't give up, such as a binder, reads 0). */
    private fun parcelWords(remoteViews: android.widget.RemoteViews): IntArray {
        val parcel = android.os.Parcel.obtain()
        try {
            remoteViews.writeToParcel(parcel, 0)
            val count = minOf(parcel.dataSize(), MAX_SCAN_BYTES) / 4
            return IntArray(count) { i ->
                parcel.setDataPosition(i * 4)
                runCatching { parcel.readInt() }.getOrDefault(0)
            }
        } finally {
            parcel.recycle()
        }
    }

    /** The wall clock and the Chronometer clock, read together ([GlanceTimers.Clocks]). */
    private fun clocksNow() = GlanceTimers.Clocks(System.currentTimeMillis(), SystemClock.elapsedRealtime())

    private fun rel(deltaMs: Long): String = (if (deltaMs >= 0) "+" else "") + "${deltaMs / 1000}s"

    /** End time from Samsung's "15 m / 7:58 am" secondary info, to the minute. */
    private fun samsungEndFromText(n: Notification, now: Long): Long? {
        val info = (n.extras.getCharSequence(EXTRA_SAMSUNG_SECONDARY) ?: n.extras.getCharSequence(EXTRA_SAMSUNG_SECONDARY_OLD))
            ?.toString() ?: return null
        val match = SAMSUNG_END_TIME.find(info.substringAfterLast('/')) ?: return null
        var hour = match.groupValues[1].toInt()
        val minute = match.groupValues[2].toInt()
        val meridiem = match.groupValues[3].lowercase().filter { it == 'a' || it == 'p' }
        if (meridiem == "p" && hour < 12) hour += 12
        if (meridiem == "a" && hour == 12) hour = 0
        if (hour > 23 || minute > 59) return null
        val cal = java.util.Calendar.getInstance().apply {
            timeInMillis = now
            set(java.util.Calendar.HOUR_OF_DAY, hour)
            set(java.util.Calendar.MINUTE, minute)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis < now - 60_000) cal.add(java.util.Calendar.DAY_OF_MONTH, 1)
        return cal.timeInMillis
    }

    private fun findChronometer(view: View): Chronometer? {
        if (view is Chronometer) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findChronometer(view.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    /** The notification's texts a remaining time may be written in (standard and One UI live-notification ones). */
    private fun timeTexts(n: Notification): List<Pair<String, String>> {
        val extras = n.extras
        val standard = listOf(
            Notification.EXTRA_TITLE, Notification.EXTRA_TEXT, Notification.EXTRA_SUB_TEXT,
            Notification.EXTRA_BIG_TEXT, Notification.EXTRA_INFO_TEXT,
        ).mapNotNull { k -> extras.getCharSequence(k)?.toString()?.let { k to it } }
        val samsung = extras.keySet().sorted()
            .filter { TimerSources.isSamsungLiveKey(it) }
            .mapNotNull { k -> extrasText(extras, k)?.let { k to it } }
        return standard + samsung
    }

    @Suppress("DEPRECATION")
    private fun extrasText(extras: Bundle, key: String): String? = when (val v = runCatching { extras.get(key) }.getOrNull()) {
        is CharSequence -> v.toString()
        else -> null
    }

    /**
     * A "4:32" left in the standard texts only: One UI's own texts carry the end clock time
     * ("15 m / 7:58 am", or "19:58"), which would read as minutes and seconds. The debug report
     * lists which of those hold a time, so a format that does carry the time left can be added.
     */
    private fun textRemaining(n: Notification): Long? = timeTexts(n)
        .filterNot { (key, _) -> TimerSources.isSamsungLiveKey(key) }
        .firstNotNullOfOrNull { (_, text) -> TimerSources.remainingFromText(text) }

    private fun mentionsTimer(n: Notification): Boolean {
        val extras = n.extras
        val text = listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT, Notification.EXTRA_SUB_TEXT)
            .mapNotNull { extras.getCharSequence(it)?.toString() }
            .joinToString(" ")
        return TimerSources.mentionsTimer(text)
    }

    private fun labelOf(n: Notification): String? {
        val title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim()
            ?: return null
        if (title.isEmpty() || TimerSources.hasTime(title)) return null
        if (GENERIC_TITLES.any { title.equals(it, ignoreCase = true) }) return null
        return title.take(MAX_LABEL)
    }

    /** Clock apps offer "Resume"/"Start" on a paused timer and "Pause" on a running one. */
    private fun looksPaused(n: Notification): Boolean {
        // Enhanced Glance: a finished timer's "Restart" holds "start" but doesn't make it paused
        val titles = n.actions?.mapNotNull { it.title?.toString()?.lowercase() }
            ?.filterNot { TimerActions.classify(it) == TimerActions.Role.RESTART } ?: return false
        val canResume = titles.any { t -> RESUME_WORDS.any { t.contains(it) } }
        val canPause = titles.any { t -> PAUSE_WORDS.any { t.contains(it) } }
        return canResume && !canPause
    }

    private fun buildUntimedTarget(phoneTimer: PhoneTimer): SmartspaceTarget {
        val timer = phoneTimer.timer
        val name = timer.label ?: context.getString(R.string.smartspace_timer)
        val paused = phoneTimer.pausedUntimed
        return SmartspaceTarget(
            id = "phoneTimer-${timer.key}",
            headerAction = SmartspaceAction(
                id = "phoneTimerAction-${timer.key}",
                icon = icon,
                title = context.getString(
                    if (paused) R.string.smartspace_timer_paused_untimed else R.string.smartspace_timer_running,
                    name,
                ),
                pendingIntent = phoneTimer.contentIntent,
            ),
            score = GlanceTimers.SCORE,
            featureType = SmartspaceTarget.FeatureType.FEATURE_TIMER,
            glanceButtons = buttonsFor(phoneTimer, if (paused) TimerActions.State.PAUSED else TimerActions.State.RUNNING),
            // A paused timer whose time left can't be read: "Timer" / "Paused" (/ its label), never "Running".
            bold = if (paused) {
                GlanceBold.Info(
                    eyebrow = context.getString(R.string.glance_bold_timer),
                    headline = context.getString(R.string.glance_bold_paused),
                    support = timer.label,
                )
            } else {
                null
            },
        )
    }

    private fun buildTarget(phoneTimer: PhoneTimer, now: Long): SmartspaceTarget? {
        val timer = phoneTimer.timer
        val state = GlanceTimers.stateOf(timer, now) ?: return null
        val name = timer.label ?: context.getString(R.string.smartspace_timer)
        val title = when (state) {
            is GlanceTimers.State.Running -> context.getString(
                R.string.smartspace_timer_left,
                name,
                GlanceTimers.formatRemaining(state.remainingMs),
            )
            is GlanceTimers.State.Paused -> context.getString(
                R.string.smartspace_timer_paused,
                name,
                GlanceTimers.formatRemaining(state.remainingMs),
            )
            GlanceTimers.State.Ringing -> context.getString(R.string.smartspace_timer_done, name)
        }
        return SmartspaceTarget(
            id = "phoneTimer-${timer.key}",
            headerAction = SmartspaceAction(
                id = "phoneTimerAction-${timer.key}",
                icon = icon,
                title = title,
                pendingIntent = phoneTimer.contentIntent,
                extras = Bundle().apply {
                    putLong(GlanceTimers.EXTRA_ENDS_AT, timer.endsAt ?: -1L)
                    // Enhanced Glance: the 1-row widget counts "Timer · %s left" down with a Chronometer
                    if (state is GlanceTimers.State.Running) {
                        putString(
                            GlanceTimers.EXTRA_TITLE_FORMAT,
                            GlanceTimers.chronometerFormat { context.getString(R.string.smartspace_timer_left, name, it) },
                        )
                    }
                },
            ),
            score = GlanceTimers.SCORE,
            featureType = SmartspaceTarget.FeatureType.FEATURE_TIMER,
            glanceButtons = buttonsFor(
                phoneTimer,
                when (state) {
                    is GlanceTimers.State.Running -> TimerActions.State.RUNNING
                    is GlanceTimers.State.Paused -> TimerActions.State.PAUSED
                    GlanceTimers.State.Ringing -> TimerActions.State.RINGING
                },
            ),
            bold = GlanceBold.timerInfo(context, timer, state, null, now), // Fold
            wide = GlanceWide.Detail.Rows(listOf(GlanceBold.timerRow(context, timer, state, null))),
        )
    }

    /**
     * Enhanced Glance: the card's buttons, the clock app's own actions for a timer in [state]
     * ([TimerActions.pick]): Stop (primary) on a ringing one, Pause / Cancel on a running one,
     * Resume / Cancel on a paused one. Labelled in the app's language, except an action with no
     * known role (or +1:00), which keeps the clock app's own title.
     */
    private fun buttonsFor(phoneTimer: PhoneTimer, state: TimerActions.State): List<GlanceButton> {
        val key = phoneTimer.notificationKey ?: return emptyList()
        val picks = TimerActions.pick(state, phoneTimer.actions, phoneTimer.fallback)
        PhoneTimerActions.noteCard(key, state, picks)
        return picks.map { pick ->
            val res = when {
                pick.role == TimerActions.Role.OPEN -> R.string.timer_action_open
                pick.primary -> R.string.timer_action_stop
                else -> when (pick.role) {
                    TimerActions.Role.STOP -> R.string.timer_action_stop
                    TimerActions.Role.PAUSE -> R.string.timer_action_pause
                    TimerActions.Role.RESUME -> R.string.timer_action_resume
                    TimerActions.Role.CANCEL -> R.string.timer_action_cancel
                    TimerActions.Role.RESET -> R.string.timer_action_reset
                    TimerActions.Role.RESTART -> R.string.timer_action_restart
                    else -> null
                }
            }
            val label = res?.let { context.getString(it) }
                ?: pick.action.title.trim().takeIf { it.isNotEmpty() }
                ?: context.getString(if (pick.role == TimerActions.Role.ADD_TIME) R.string.timer_action_add_minute else R.string.timer_action_stop)
            GlanceButton(
                label = label.take(GlanceButtons.MAX_LABEL),
                url = null,
                confirm = false,
                timer = GlanceButton.TimerCall(
                    notificationKey = key,
                    role = pick.role,
                    actionIndex = pick.action.index,
                    actionTitle = pick.action.title,
                    opensActivity = pick.action.opensActivity,
                ),
                primary = pick.primary,
            )
        }
    }

    /**
     * The "== Phone timers ==" lines of the debug report: each notification the timers card looks
     * at, what it carries (flags, `when` and chronometer bases as times from now, which extras
     * there are and whether a text holds an "m:ss" time) and how it was read. Package names,
     * extra key names, booleans and durations only: never a title, label or other text.
     */
    suspend fun debugLines(): List<String> = withContext(Dispatchers.Main) {
        val now = System.currentTimeMillis()
        val sbns = GlanceNotifications.current()
        lastSeen = sbns
        val candidates = sbns.filter { sbn ->
            val n = sbn.notification ?: return@filter false
            TimerSources.mayAffectTimers(sbn.packageName, n.category) ||
                n.extras?.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN) == true ||
                n.extras?.containsKey(EXTRA_METRICS) == true
        }
        buildList {
            add("notifications: ${sbns.size}, may hold a timer: ${candidates.size}")
            add("last card buttons: ${PhoneTimerActions.lastCard() ?: "none shown since start"}")
            candidates.forEachIndexed { i, sbn ->
                val n = sbn.notification
                val extras = n.extras
                val ongoing = (n.flags and Notification.FLAG_ONGOING_EVENT) != 0
                add(
                    "#$i ${sbn.packageName} cat=${n.category} ongoing=$ongoing " +
                        "summary=${isGroupSummary(n)}${if (isGroupSummary(n)) "(children=${hasGroupChildren(sbn)})" else ""} " +
                        "showChrono=${extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER)} " +
                        "countDown=${extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN)} " +
                        "when=${rel(n.`when` - now)} posted=${rel(sbn.postTime - now)} " +
                        "timerWords=${mentionsTimer(n)} pausedButtons=${looksPaused(n)} " +
                        "label=${if (labelOf(n) != null) "set" else "none"} actions=${n.actions?.size ?: 0}",
                )
                // Enhanced Glance: the actions the card's buttons come from. A clock app's titles are
                // its own button words ("Stop", "Pause"), shown; another app's stay hidden.
                val clock = TimerSources.isClockApp(sbn.packageName)
                val acts = PhoneTimerActions.actionsOf(n)
                add(
                    "   actions: " + acts.joinToString(", ") { a ->
                        val title = if (clock) "'${a.title.take(24)}'" else "(title hidden)"
                        "${a.index}:$title sem=${a.semantic} role=${a.role.name.lowercase()}" +
                            (if (a.needsInput) " input" else "") + (if (a.opensActivity) " activity" else "")
                    }.ifEmpty { "none" } +
                        " | ringing-style=${TimerActions.looksRinging(acts)} fullScreen=${n.fullScreenIntent != null} " +
                        "insistent=${(n.flags and Notification.FLAG_INSISTENT) != 0} channel=${if (clock) n.channelId else "(hidden)"} " +
                        "delete=${n.deleteIntent != null} content=${n.contentIntent != null}",
                )
                val times = timeTexts(n).map { (k, t) -> "${k.removePrefix("android.")}:${if (TimerSources.hasTime(t)) "time" else "no-time"}" }
                add("   texts: ${times.joinToString(", ").ifEmpty { "none" }}")
                if (TimerSources.isClockApp(sbn.packageName)) {
                    addAll(notificationDump(n, now))
                } else {
                    add("   samsung extras: ${samsungExtrasSummary(extras, now).ifEmpty { "none" }}")
                }
                val trace = mutableListOf<String>()
                val parsed = runCatching { parse(sbn, trace) }
                    .onFailure { trace.add("parse failed: ${it.javaClass.simpleName}") }
                    .getOrNull()
                trace.forEach { add("   $it") }
                if (parsed != null) {
                    val state = when {
                        parsed.pausedUntimed -> TimerActions.State.PAUSED
                        parsed.untimed -> TimerActions.State.RUNNING
                        else -> when (GlanceTimers.stateOf(parsed.timer, now)) {
                            is GlanceTimers.State.Running -> TimerActions.State.RUNNING
                            is GlanceTimers.State.Paused -> TimerActions.State.PAUSED
                            GlanceTimers.State.Ringing -> TimerActions.State.RINGING
                            null -> null
                        }
                    }
                    val picks = state?.let { TimerActions.pick(it, acts, parsed.fallback) }.orEmpty()
                    val fb = parsed.fallback
                    add(
                        "   fallback: view buttons=${fb.viewButtons.joinToString { "'${it.title.take(24)}'=${it.role.name.lowercase()}" }.ifEmpty { "none" }} " +
                            "delete=${fb.deleteIntent} content=${fb.contentIntent}",
                    )
                    add("   buttons: " + picks.joinToString { "${it.role.name.lowercase()}#${buttonSource(it.action.index)}${if (it.primary) "*" else ""}" }.ifEmpty { "none (tap opens the clock app)" })
                }
                val result = when {
                    parsed == null -> "not a timer"
                    parsed.pausedUntimed -> "paused, no time left (card says Paused)"
                    parsed.untimed -> "running, no time left (card says Running)"
                    else -> when (val state = GlanceTimers.stateOf(parsed.timer, now)) {
                        is GlanceTimers.State.Running -> "running, ${state.remainingMs / 1000}s left"
                        is GlanceTimers.State.Paused -> "paused, ${state.remainingMs / 1000}s left"
                        GlanceTimers.State.Ringing -> if (parsed.timer.ringing) "ringing (clock app says so)" else "ringing"
                        null -> "ended"
                    }
                }
                add("   result: $result")
            }
            // Enhanced Glance: what the clock apps posted lately, and how it was read (TimerEventLog)
            addAll(TimerEventLog.lines(now))
        }
    }

    /** A button's source for the debug report: its action index, or the fallback it uses. */
    private fun buttonSource(index: Int): String = when {
        index == TimerActions.DELETE_INTENT_INDEX -> "delete-intent"
        index == TimerActions.CONTENT_INTENT_INDEX -> "content-intent"
        TimerActions.isViewIndex(index) -> "view${TimerActions.VIEW_INDEX_BASE - index}"
        else -> index.toString()
    }

    /**
     * For a clock app's notification: its views, Android 16 promotion fields, style, then every
     * extras key with its value's type ([LiveTimerExtras.dump]: names, types, times from now and
     * chronometer scans only, never a text), and the same for its public version.
     */
    @Suppress("DEPRECATION")
    private fun notificationDump(n: Notification, now: Long): List<String> = buildList {
        val elapsed = SystemClock.elapsedRealtime()
        fun views(note: Notification): String = listOf(
            "content" to note.contentView, "big" to note.bigContentView, "headsUp" to note.headsUpContentView,
        ).joinToString(" ") { (name, v) ->
            "$name=" + (v?.let { LiveTimerExtras.describe(remoteViewsInfo(it), now, elapsed) } ?: "none")
        }
        add("   views: ${views(n)}")
        val promotable = if (android.os.Build.VERSION.SDK_INT >= 36) {
            runCatching { n.hasPromotableCharacteristics().toString() }.getOrDefault("?")
        } else {
            "n/a"
        }
        val shortCritical = n.extras.getCharSequence(LiveTimerExtras.EXTRA_SHORT_CRITICAL_TEXT)?.toString()
        add(
            "   android16: promotedFlag=${(n.flags and FLAG_PROMOTED_ONGOING) != 0} promotable=$promotable " +
                "requestPromoted=${n.extras.getBoolean(LiveTimerExtras.EXTRA_REQUEST_PROMOTED)} " +
                "shortCriticalText=${shortCritical?.let { LiveTimerExtras.describe(it, now, elapsed) } ?: "none"} " +
                "flags=0x${Integer.toHexString(n.flags)} visibility=${n.visibility}",
        )
        val template = n.extras.getString(Notification.EXTRA_TEMPLATE)
        add("   style: ${template?.takeIf { it.startsWith("android.app.Notification$") }?.substringAfter('$') ?: if (template == null) "none" else "other"}")
        add("   extras (${n.extras.size()} keys; * = live-notification family):")
        addAll(LiveTimerExtras.dump(extrasTree(n.extras), now, elapsed, indent = "     "))
        val pub = n.publicVersion
        if (pub == null) {
            add("   publicVersion: none")
        } else {
            add("   publicVersion: ${views(pub)}, extras ${pub.extras.size()} keys:")
            addAll(LiveTimerExtras.dump(extrasTree(pub.extras), now, elapsed, indent = "     "))
        }
    }

    /** One UI live-notification extras: key, type, and for a long a time from now (wall clock or uptime) when it is within a day. */
    @Suppress("DEPRECATION")
    private fun samsungExtrasSummary(extras: Bundle, now: Long): String {
        val elapsed = SystemClock.elapsedRealtime()
        return extras.keySet().sorted().filter { TimerSources.isSamsungLiveKey(it) }.joinToString(", ") { key ->
            val name = key.removePrefix("android.")
            when (val v = runCatching { extras.get(key) }.getOrNull()) {
                null -> "$name=null"
                is CharSequence -> "$name(text:${if (TimerSources.hasTime(v.toString())) "time" else "no-time"})"
                is Boolean -> "$name=$v"
                is Int -> "$name(int)"
                is Long -> when {
                    kotlin.math.abs(v - now) < DAY_MS -> "$name(long wall ${rel(v - now)})"
                    kotlin.math.abs(v - elapsed) < DAY_MS -> "$name(long uptime ${rel(v - elapsed)})"
                    v in 1..DAY_MS -> "$name(long ${v / 1000}s)"
                    else -> "$name(long)"
                }
                else -> "$name(${v.javaClass.simpleName})"
            }
        }
    }

    override fun sample(now: Long): List<SmartspaceTarget> {
        val timer = GlanceTimers.Timer("sample", context.getString(R.string.smartspace_sample_timer), endsAt = now + 4 * 60_000L + 32_000L)
        // Fold: a sample timer shows its track part way through (a real one fills as it runs).
        return listOfNotNull(buildTarget(PhoneTimer(timer, contentIntent = null), now))
            .map { it.copy(bold = it.bold?.copy(progress = SAMPLE_PROGRESS)) }
    }

    override fun requiresSetup(): Boolean = !GlanceNotifications.isAccessGranted(context)

    companion object {
        private const val TAG = "TimerProvider"
        private const val SAMPLE_PROGRESS = 0.55f // Fold
        private const val PROGRESS_REDRAW_MS = 60_000L // Enhanced Glance

        // Fold Launcher: shows why a clock notification wasn't read. Turn off once timers work.
        private const val MAX_LABEL = 30

        private const val EXTRA_METRICS = "android.metrics"
        private const val EXTRA_METRICS_CRITICAL = "android.metrics.criticalIndex"
        private const val METRIC_TYPE_TIME_DIFFERENCE = 1
        private const val SAMSUNG_CLOCK = TimerSources.SAMSUNG_CLOCK
        // One UI's live-notification keys are under "android." (build 213 and earlier looked them up without it).
        private const val EXTRA_SAMSUNG_SECONDARY = "android.ongoingActivityNoti.secondaryInfo"
        private const val EXTRA_SAMSUNG_SECONDARY_OLD = "ongoingActivityNoti.secondaryInfo"
        private const val FLAG_PROMOTED_ONGOING = 0x00040000 // Notification.FLAG_PROMOTED_ONGOING (API 36)

        /** One UI's chip / Now Bar views among the extras' RemoteViews (by key name). */
        private val CHIP_VIEW_WORDS = listOf("chronometer", "chip", "nowbar")

        private const val PAUSE_MEMORY_FILE = "phone_timers"
        private const val PAUSE_MEMORY_KEY = "paused_timers"
        private var pauseMemoryLoaded: PausedTimers.Memory? = null
        private val PAUSE_LOCK = Any()

        /** Running clock timers' first-seen post time, by notification key (for the duration-text fallback). */
        private val firstSeen = mutableMapOf<String, Long>()
        private val SAMSUNG_END_TIME = Regex("""(\d{1,2})[:.](\d{2})\s*([AaPp]\.?\s*[Mm]\.?)?""")

        /** The built-in clock apps (others are recognised by [TimerSources.isClockApp]). */
        val CLOCK_PACKAGES = TimerSources.KNOWN_CLOCKS

        private const val DAY_MS = 24 * 60 * 60 * 1000L
        private const val MAX_SCAN_BYTES = 512 * 1024
        private val GENERIC_TITLES = listOf("Timer", "Timers", "Clock")
        private val RESUME_WORDS = listOf("resume", "start", "continue")
        private val PAUSE_WORDS = listOf("pause", "stop")
    }
}
