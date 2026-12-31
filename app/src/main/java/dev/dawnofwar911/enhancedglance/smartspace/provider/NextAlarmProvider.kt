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

import dev.dawnofwar911.enhancedglance.smartspace.model.withSubtitle
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceSubtitle
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide
import android.app.AlarmManager
import dev.dawnofwar911.enhancedglance.units.GlanceUnits
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.provider.AlarmClock
import android.text.format.DateFormat
import androidx.core.content.getSystemService
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceAlarm
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceBold
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceAction
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import java.util.Calendar
import java.util.Date

/**
 * Fold Launcher: the next alarm on At a Glance, the evening before. "Alarm 06:30" · "Tomorrow".
 * Shown when the alarm is within 12 h, or from 20:00 for an alarm the next morning, and only
 * ever in front when nothing else matters (score 1.5). Tap opens the clock app's alarm.
 */
class NextAlarmProvider(context: Context) :
    SmartspaceDataSource(
        context,
        R.string.smartspace_next_alarm,
        GlancePrefs.nextAlarm,
    ) {

    private val icon = Icon.createWithResource(context, R.drawable.ic_smartspace_alarm)
    private val alarmManager = context.getSystemService<AlarmManager>()

    // Enhanced Glance: Origami redraws on ACTION_NEXT_ALARM_CLOCK_CHANGED and every minute; the
    // widget gets that broadcast in its manifest and redraws at the moments the card changes.
    override suspend fun snapshot(env: Env): Snapshot {
        alarmApp = env.prefs[GlancePrefs.alarmApp]
        val now = env.now
        return Snapshot(listOfNotNull(buildTarget(now)), redrawAt = nextChange(now))
    }

    /** When the card appears (12 h before, or 20:00 the evening before), its day label changes, or it goes. */
    private fun nextChange(now: Long): Long? {
        val trigger = alarmManager?.nextAlarmClock?.triggerTime ?: return null
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        val evening = (cal.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, GlanceAlarm.EVENING_HOUR)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= now) add(Calendar.DAY_OF_MONTH, 1)
        }.timeInMillis
        val midnight = (cal.clone() as Calendar).apply {
            add(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        return listOf(trigger - GlanceAlarm.WITHIN_MS, evening, midnight, trigger).filter { it > now }.minOrNull()
    }

    private fun buildTarget(now: Long): SmartspaceTarget? {
        val alarm = alarmManager?.nextAlarmClock ?: return null
        // Fold: say which app set it, and honour "Alarm app" (Samsung Clock's bedtime reminders etc.)
        val creator = alarm.showIntent?.creatorPackage
        val wanted = alarmApp
        if (wanted.isNotEmpty() && creator != wanted) return null
        val hourNow = Calendar.getInstance().apply { timeInMillis = now }.get(Calendar.HOUR_OF_DAY)
        if (!GlanceAlarm.shouldShow(alarm.triggerTime, now, hourNow)) return null
        return alarmTarget(alarm.triggerTime, alarm.showIntent, now, creator?.let(::appLabel))
    }

    @Volatile private var alarmApp: String = ""

    private fun appLabel(pkg: String): String? = runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrNull()

    /** Tomorrow at 06:30. */
    override fun sample(now: Long): List<SmartspaceTarget> {
        val at = Calendar.getInstance().apply {
            timeInMillis = now
            add(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 6)
            set(Calendar.MINUTE, 30)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        return listOf(alarmTarget(at, null, now))
    }

    private fun alarmTarget(triggerTime: Long, showIntent: android.app.PendingIntent?, now: Long, app: String? = null): SmartspaceTarget {
        val time = GlanceUnits.timeFormat(context).format(Date(triggerTime))
        val day = if (isTomorrow(triggerTime, now)) context.getString(R.string.smartspace_alarm_tomorrow) else null
        val subtitle = listOfNotNull(day, app).joinToString(" · ").ifEmpty { null }
        // Enhanced Glance: "Tomorrow" is the point; the app's name goes first when room is short.
        val parts = listOf(GlanceSubtitle.part(day, priority = GlanceSubtitle.HIGH), GlanceSubtitle.part(app, priority = GlanceSubtitle.LOW))
        val showAlarms = Intent(AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return SmartspaceTarget(
            id = "nextAlarm-$triggerTime",
            headerAction = SmartspaceAction(
                id = "nextAlarmAction-$triggerTime",
                icon = icon,
                title = context.getString(R.string.smartspace_alarm_at, time),
                pendingIntent = showIntent,
                intent = if (showIntent == null) showAlarms else null,
            ).withSubtitle(parts),
            score = GlanceAlarm.SCORE,
            featureType = SmartspaceTarget.FeatureType.FEATURE_UPCOMING_ALARM,
            // Fold: 2-row Glance: "Alarm" above the time in big numerals, the day (and app) under it
            bold = GlanceBold.Info(headline = time, numeric = true).withSupport(parts),
            // Enhanced Glance: the wide card's panel: the day and the app, and what a tap does
            wide = GlanceWide.Detail.Note(title = subtitle, body = context.getString(R.string.wide_alarm_tap)),
        )
    }

    private fun isTomorrow(time: Long, now: Long): Boolean {
        val a = Calendar.getInstance().apply { timeInMillis = time }
        val b = Calendar.getInstance().apply { timeInMillis = now }
        return a.get(Calendar.DAY_OF_YEAR) != b.get(Calendar.DAY_OF_YEAR) || a.get(Calendar.YEAR) != b.get(Calendar.YEAR)
    }

    companion object {
        /** Fold: choices for "Alarm app"; "" = any app. */
        val APPS = listOf(
            "" to R.string.glance_alarm_app_any,
            "com.urbandroid.sleep" to R.string.glance_alarm_app_sleep_as_android,
            "com.google.android.deskclock" to R.string.glance_alarm_app_google_clock,
            "com.sec.android.app.clockpackage" to R.string.glance_alarm_app_samsung_clock,
        )
    }
}
