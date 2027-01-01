/*
 * Copyright (C) 2027 dawnofwar911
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

import android.app.Notification
import android.content.Context
import android.service.notification.StatusBarNotification
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView

/**
 * Enhanced Glance: the Android side of telling a ringing phone timer apart ([TimerRinging]):
 * - what the timers card has seen (a notification that was a running / paused timer, when a
 *   clock app's timer was due to end), shared by the card and the event log;
 * - the Stop / Dismiss / Restart buttons a clock app draws inside its notification's own views
 *   (Samsung's alert view) rather than as Notification.actions, and pressing one (inflated here,
 *   then clicked, which sends the clock app's own PendingIntent);
 * - recording clock-app / timer-like notification events for the debug report ([TimerEventLog]).
 * Main thread for everything that inflates views.
 */
object PhoneTimerEvents {
    private const val TAG = PhoneTimerActions.TAG

    /** A notification read as a running / paused timer is remembered this long ("was a timer"). */
    private const val WAS_TIMER_MS = 6 * 60 * 60_000L

    /** A "time's up" notification is the timer's when posted from 5 s before its end to 2 min after. */
    private const val END_SLACK_MS = 5_000L
    private const val END_WINDOW_MS = 2 * 60_000L

    data class RecentEnd(val endsAt: Long, val label: String?)

    private val timerKeys = HashMap<String, Long>()
    private val recentEnds = HashMap<String, RecentEnd>()

    /** The timers card read [key] as a running or paused timer. */
    fun markTimer(key: String, now: Long) {
        synchronized(this) {
            timerKeys[key] = now
            if (timerKeys.size > 32) {
                val oldest = timerKeys.entries.minByOrNull { it.value }?.key
                if (oldest != null) timerKeys.remove(oldest)
            }
        }
    }

    fun wasTimer(key: String, now: Long): Boolean = synchronized(this) {
        timerKeys[key]?.let { now - it < WAS_TIMER_MS } == true
    }

    /** A timer of [packageName] seen running is due to end at [endsAt]. */
    fun noteTimerEnd(packageName: String, endsAt: Long, label: String?) {
        synchronized(this) { recentEnds[packageName] = RecentEnd(endsAt, label) }
    }

    /** The timer of [packageName] that was due to end around [postTime], if one was. */
    fun recentEnd(packageName: String, postTime: Long): RecentEnd? = synchronized(this) {
        recentEnds[packageName]?.takeIf { postTime >= it.endsAt - END_SLACK_MS && postTime - it.endsAt < END_WINDOW_MS }
    }

    /**
     * The clickable buttons drawn in [n]'s own views (heads-up, big, content), as actions with
     * indexes from [TimerActions.VIEW_INDEX_BASE] down, titled with their text (or description).
     * Only buttons whose word has a role. Empty when the views can't be built here.
     */
    fun viewButtons(context: Context, n: Notification): List<TimerActions.Action> =
        viewButtonViews(context, n).mapIndexed { i, (title, _) ->
            TimerActions.Action(index = TimerActions.VIEW_INDEX_BASE - i, title = title)
        }

    @Suppress("DEPRECATION")
    private fun viewButtonViews(context: Context, n: Notification): List<Pair<String, View>> {
        val found = mutableListOf<Pair<String, View>>()
        val seen = HashSet<String>()
        val parent = FrameLayout(context)
        for (rv in listOfNotNull<RemoteViews>(n.headsUpContentView, n.bigContentView, n.contentView)) {
            val root = runCatching { rv.apply(context, parent) }.getOrNull() ?: continue
            collect(root) { view, title ->
                val role = TimerActions.classify(title)
                if (role != TimerActions.Role.OTHER && seen.add(TimerActions.normalise(title))) {
                    found.add(title to view)
                }
            }
        }
        return found
    }

    private fun collect(view: View, out: (View, String) -> Unit) {
        if (view.visibility == View.VISIBLE && view.hasOnClickListeners()) {
            val title = ((view as? TextView)?.text?.toString()?.takeIf { it.isNotBlank() }
                ?: view.contentDescription?.toString()?.takeIf { it.isNotBlank() }
                ?: (view as? ViewGroup)?.let { firstText(it) })
            if (title != null) out(view, title.trim().take(40))
        }
        if (view is ViewGroup) for (i in 0 until view.childCount) collect(view.getChildAt(i), out)
    }

    private fun firstText(group: ViewGroup): String? {
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            (child as? TextView)?.text?.toString()?.takeIf { it.isNotBlank() }?.let { return it }
            (child as? ViewGroup)?.let { firstText(it) }?.let { return it }
        }
        return null
    }

    /**
     * Presses the button drawn in [n]'s views that was offered at [index] titled [title] (the same
     * word again, else the first with [role]): the view's click sends the clock app's own
     * PendingIntent. False when it is gone.
     */
    fun pressViewButton(context: Context, n: Notification, index: Int, title: String, role: TimerActions.Role): Boolean {
        val views = viewButtonViews(context, n)
        val pick = views.getOrNull(TimerActions.VIEW_INDEX_BASE - index)?.takeIf { it.first == title }
            ?: views.firstOrNull { it.first == title }
            ?: views.firstOrNull { TimerActions.classify(it.first) == role }
            ?: return false
        return pick.second.performClick()
    }

    /** What [TimerRinging] needs to know about [sbn]; [viewButtons] when they were read. */
    fun signals(sbn: StatusBarNotification, viewButtons: List<TimerActions.Action>?, now: Long): TimerRinging.Signals {
        val n = sbn.notification
        val texts = standardTexts(n).map { it.second }
        return TimerRinging.Signals(
            isClockApp = TimerSources.isClockApp(sbn.packageName),
            category = n.category,
            channelId = n.channelId,
            fullScreen = n.fullScreenIntent != null,
            insistent = (n.flags and Notification.FLAG_INSISTENT) != 0,
            roles = PhoneTimerActions.actionsOf(n).filterNot { it.needsInput }.map { it.role },
            viewRoles = viewButtons.orEmpty().map { it.role },
            timesUpText = texts.any { TimerRinging.isTimesUp(it) },
            timerWords = texts.any { TimerRinging.hasTimerWords(it) },
            alarmWords = texts.any { TimerRinging.hasAlarmWords(it) },
            postedAtTimerEnd = recentEnd(sbn.packageName, sbn.postTime) != null,
            wasTimer = wasTimer(sbn.key, now),
        )
    }

    private fun standardTexts(n: Notification): List<Pair<String, String>> = listOf(
        "title" to Notification.EXTRA_TITLE, "text" to Notification.EXTRA_TEXT, "sub" to Notification.EXTRA_SUB_TEXT,
        "big" to Notification.EXTRA_BIG_TEXT, "info" to Notification.EXTRA_INFO_TEXT,
    ).mapNotNull { (name, key) -> n.extras?.getCharSequence(key)?.toString()?.let { name to it } }

    /** A text described, never quoted: "times-up", "timer", "alarm", "time" (an m:ss), "text", "empty". */
    private fun describe(text: String): String = when {
        text.isBlank() -> "empty"
        TimerRinging.isTimesUp(text) -> "times-up"
        TimerRinging.hasTimerWords(text) -> "timer"
        TimerRinging.hasAlarmWords(text) -> "alarm"
        TimerSources.hasTime(text) -> "time"
        else -> "text"
    }

    /** Whether the event log keeps [sbn]'s events: a clock app's, or one that looks like a timer or alarm. */
    fun loggable(sbn: StatusBarNotification): Boolean {
        val n = sbn.notification ?: return false
        return TimerSources.isClockApp(sbn.packageName) ||
            n.category == TimerSources.CATEGORY_ALARM || n.category == TimerSources.CATEGORY_STOPWATCH ||
            n.extras?.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN) == true ||
            n.fullScreenIntent != null && standardTexts(n).any { (_, t) -> TimerRinging.hasTimerWords(t) || TimerRinging.isTimesUp(t) }
    }

    /** Records a post (or update) of [sbn] in the event log. Main thread (reads its views). */
    fun recordPosted(context: Context, sbn: StatusBarNotification) {
        if (!loggable(sbn)) return
        runCatching { TimerEventLog.record(event(context, sbn, TimerEventLog.kindOfPost(sbn.key))) }
            .onFailure { Log.d(TAG, "Couldn't log a timer notification: ${it.javaClass.simpleName}") }
    }

    fun recordRemoved(context: Context, sbn: StatusBarNotification) {
        if (!loggable(sbn)) return
        runCatching { TimerEventLog.record(event(context, sbn, TimerEventLog.Kind.REMOVED, readViews = false)) }
    }

    private fun event(context: Context, sbn: StatusBarNotification, kind: TimerEventLog.Kind, readViews: Boolean = true): TimerEventLog.Event {
        val n = sbn.notification
        val now = System.currentTimeMillis()
        val clock = TimerSources.isClockApp(sbn.packageName)
        val actions = PhoneTimerActions.actionsOf(n)
        val views = if (readViews && clock) runCatching { viewButtons(context, n) }.getOrNull() else null
        return TimerEventLog.Event(
            at = now,
            kind = kind,
            packageName = sbn.packageName,
            id = sbn.id,
            key = sbn.key,
            postTime = sbn.postTime,
            channelId = n.channelId,
            category = n.category,
            flags = n.flags,
            fullScreen = n.fullScreenIntent != null,
            deleteIntent = n.deleteIntent != null,
            contentIntent = n.contentIntent != null,
            whenMs = n.`when`,
            showChronometer = n.extras?.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER) == true,
            countDown = n.extras?.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN) == true,
            actions = actions.map { a ->
                val title = if (clock) "'${a.title.take(24)}'" else "(title hidden)"
                "${a.index}:$title sem=${a.semantic} role=${a.role.name.lowercase()}" +
                    (if (a.needsInput) " input" else "") + (if (a.opensActivity) " activity" else "")
            },
            viewButtons = views?.map { "'${it.title.take(24)}'=${it.role.name.lowercase()}" },
            texts = standardTexts(n).map { (name, t) -> "$name:${describe(t)}" },
            ringing = if (kind == TimerEventLog.Kind.REMOVED) null else signals(sbn, views, now).let { TimerRinging.classify(it) },
        )
    }
}
