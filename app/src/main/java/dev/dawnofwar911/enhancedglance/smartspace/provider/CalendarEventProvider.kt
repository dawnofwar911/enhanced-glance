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
import android.Manifest
import dev.dawnofwar911.enhancedglance.units.GlanceUnits
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.provider.CalendarContract
import android.text.format.DateFormat
import android.util.Log
import androidx.core.content.ContextCompat
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceBold
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceFlights
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceLeaveBy
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceTiming
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceAction
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWidePanels
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Fold Launcher: next calendar event on At a Glance.
 * "Standup · In 12 min · Room 3", then "Standup · Now · until 10:15".
 * Re-evaluated on every minute boundary and whenever the calendar changes.
 */
class CalendarEventProvider(context: Context) :
    SmartspaceDataSource(
        context,
        R.string.smartspace_calendar_events,
        GlancePrefs.calendarEvents,
    ) {

    private val icon = Icon.createWithResource(context, R.drawable.ic_smartspace_event)

    // Enhanced Glance: Origami re-reads on every minute boundary and on calendar changes. The
    // widget redraws each minute while a countdown shows, at the next event's lead-in otherwise,
    // and on calendar changes through a JobScheduler content trigger (GlanceScheduler).
    override suspend fun snapshot(env: Env): Snapshot = withContext(Dispatchers.IO) {
        val now = env.now
        val target = buildTarget(now, skipFlights = env.prefs[GlancePrefs.flights], leaveBy = if (env.prefs[GlancePrefs.leaveBy]) GlanceLeaveBy.shown.value else emptySet())
        val redrawAt = if (target != null) nextMinute(now) else nextLeadIn(now)
        Snapshot(listOfNotNull(target), redrawAt = redrawAt)
    }

    /** When the next event outside today's window starts counting down. */
    private fun nextLeadIn(now: Long): Long? {
        if (!hasPermission()) return null
        val lead = GlanceTiming.LEAD_MINUTES * MINUTE
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, now)
            ContentUris.appendId(it, now + LOOKAHEAD_MS)
        }.build()
        val selection = "${CalendarContract.Instances.ALL_DAY} = 0" +
            " AND ${CalendarContract.Instances.VISIBLE} = 1" +
            " AND ${CalendarContract.Instances.BEGIN} > ${now + lead}" +
            " AND ${CalendarContract.Instances.SELF_ATTENDEE_STATUS} != ${CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED}"
        return try {
            context.contentResolver.query(
                uri,
                arrayOf(CalendarContract.Instances.BEGIN),
                selection,
                null,
                "${CalendarContract.Instances.BEGIN} ASC",
            )?.use { c -> if (c.moveToFirst()) c.getLong(0) - lead else null }
        } catch (e: SecurityException) {
            null
        }
    }

    // Flights get their own card (FlightProvider); leave them out here while it's on.
    // Fold: events the leave-by card is covering are left out too (LeaveByProvider runs first).
    private fun buildTarget(now: Long, skipFlights: Boolean, leaveBy: Set<String> = emptySet()): SmartspaceTarget? {
        val events = queryEvents(now).let { all ->
            if (skipFlights) all.filter { GlanceFlights.parse(it.title, it.location) == null } else all
        }.filter { GlanceLeaveBy.key(it.id, it.begin) !in leaveBy }
        val phase = GlanceTiming.pick(events, now) ?: return null
        val skip = { title: String, location: String? -> skipFlights && GlanceFlights.parse(title, location) != null }
        return toTarget(phase, agenda(phase.event, now, skip))
    }

    /**
     * Enhanced Glance: the wide card's panel: the rest of today after the card's event (time, title,
     * place or length, the calendar's colour), or "Nothing else today".
     */
    private fun agenda(event: GlanceTiming.Event, now: Long, skip: (String, String?) -> Boolean): GlanceWide.Detail {
        val later = GlanceWidePanels.restOfDay(queryDay(now), event.id, event.begin, endOfDay(now)) { it.begin to it.id }
            .filterNot { skip(it.title, it.location) }
        return agendaDetail(later)
    }

    private fun agendaDetail(later: List<DayEvent>): GlanceWide.Detail {
        if (later.isEmpty()) return GlanceWide.Detail.Note(title = null, body = context.getString(R.string.wide_nothing_else_today))
        val timeFormat = GlanceUnits.timeFormat(context)
        return GlanceWide.Detail.Rows(
            later.map { e ->
                GlanceWide.Row(
                    lead = timeFormat.format(Date(e.begin)),
                    title = e.title,
                    sub = e.location?.takeIf { it.isNotBlank() }
                        ?: GlanceWidePanels.minutesText(((e.end - e.begin) / MINUTE).toInt(), context.getString(R.string.wide_unit_hour), context.getString(R.string.wide_unit_min)),
                    stripe = e.color?.let { it or 0xFF000000.toInt() },
                )
            },
        )
    }

    /** One event of today for the agenda, with its calendar's colour. */
    private data class DayEvent(val id: Long, val title: String, val begin: Long, val end: Long, val location: String?, val color: Int?)

    private fun endOfDay(now: Long): Long = java.util.Calendar.getInstance().apply {
        timeInMillis = now
        set(java.util.Calendar.HOUR_OF_DAY, 0)
        set(java.util.Calendar.MINUTE, 0)
        set(java.util.Calendar.SECOND, 0)
        set(java.util.Calendar.MILLISECOND, 0)
        add(java.util.Calendar.DAY_OF_MONTH, 1)
    }.timeInMillis

    /** Today's timed events from [now] to midnight (accepted or not answered, visible calendars). */
    private fun queryDay(now: Long): List<DayEvent> {
        if (!hasPermission()) return emptyList()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, now - GlanceTiming.NOW_MINUTES * MINUTE)
            ContentUris.appendId(it, endOfDay(now))
        }.build()
        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.DISPLAY_COLOR,
        )
        val selection = "${CalendarContract.Instances.ALL_DAY} = 0" +
            " AND ${CalendarContract.Instances.VISIBLE} = 1" +
            " AND ${CalendarContract.Instances.SELF_ATTENDEE_STATUS} != ${CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED}"
        return try {
            context.contentResolver.query(uri, projection, selection, null, "${CalendarContract.Instances.BEGIN} ASC")
                ?.use { c ->
                    buildList {
                        while (c.moveToNext() && size < MAX_AGENDA) {
                            add(
                                DayEvent(
                                    id = c.getLong(0),
                                    title = c.getString(1)?.takeIf { it.isNotBlank() } ?: context.getString(R.string.smartspace_calendar_untitled),
                                    begin = c.getLong(2),
                                    end = c.getLong(3),
                                    location = c.getString(4),
                                    color = if (c.isNull(5)) null else c.getInt(5),
                                ),
                            )
                        }
                    }
                } ?: emptyList()
        } catch (e: SecurityException) {
            emptyList()
        }
    }

    override fun sample(now: Long): List<SmartspaceTarget> {
        val event = GlanceTiming.Event(
            id = -1,
            title = context.getString(R.string.smartspace_sample_event),
            begin = now + 12 * MINUTE,
            end = now + 42 * MINUTE,
            location = context.getString(R.string.smartspace_sample_event_room),
        )
        // Fold: and one already on, so the 2-row Glance's track shows in the preview
        val onNow = event.copy(id = -2, begin = now - 6 * MINUTE, end = now + 24 * MINUTE)
        val agenda = agendaDetail(
            listOf(
                DayEvent(-3, context.getString(R.string.wide_sample_lunch), now + 150 * MINUTE, now + 210 * MINUTE, context.getString(R.string.wide_sample_lunch_place), 0xFF7986CB.toInt()),
                DayEvent(-4, context.getString(R.string.wide_sample_call), now + 300 * MINUTE, now + 330 * MINUTE, null, 0xFF33B679.toInt()),
                DayEvent(-5, context.getString(R.string.wide_sample_pickup), now + 450 * MINUTE, now + 480 * MINUTE, null, 0xFFF6BF26.toInt()),
            ),
        )
        return listOfNotNull(
            GlanceTiming.phaseOf(event, now)?.let { toTarget(it, agenda) },
            GlanceTiming.phaseOf(onNow, now)?.let { toTarget(it, agenda) },
        )
    }

    private fun toTarget(phase: GlanceTiming.Phase, agenda: GlanceWide.Detail? = null): SmartspaceTarget {
        val event = phase.event
        val whenText = when (phase) {
            is GlanceTiming.Phase.Upcoming -> context.getString(R.string.smartspace_calendar_in_minutes, phase.minutesUntil)
            is GlanceTiming.Phase.Now -> context.getString(
                R.string.smartspace_calendar_now_until,
                GlanceUnits.shortTime(context, event.end),
            )
        }
        // Enhanced Glance: the time is the point; the place goes first when room is short.
        val location = GlanceSubtitle.part(event.location?.trim()?.replace('\n', ' '), priority = GlanceSubtitle.LOW)
        val subtitleParts = listOf(GlanceSubtitle.part(whenText, priority = GlanceSubtitle.HIGH), location)
        val openEvent = Intent(Intent.ACTION_VIEW)
            .setData(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, event.id))
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, event.begin)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, event.end)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return SmartspaceTarget(
            id = "calendarEvent-${event.id}-${event.begin}",
            headerAction = SmartspaceAction(
                id = "calendarEventAction-${event.id}-${event.begin}",
                icon = icon,
                title = event.title,
                intent = openEvent,
            ).withSubtitle(subtitleParts),
            score = GlanceTiming.score(phase),
            featureType = SmartspaceTarget.FeatureType.FEATURE_CALENDAR,
            wide = agenda,
            // Fold: 2-row Glance: the event as the headline, a track while it's on
            bold = GlanceBold.Info(
                eyebrow = context.getString(
                    if (phase is GlanceTiming.Phase.Now) R.string.glance_bold_happening_now else R.string.glance_bold_calendar,
                ),
                headline = event.title,
                progress = if (phase is GlanceTiming.Phase.Now && event.end > event.begin) {
                    ((System.currentTimeMillis() - event.begin).toFloat() / (event.end - event.begin)).coerceIn(0f, 1f)
                } else {
                    null
                },
            ).withSupport(
                if (phase is GlanceTiming.Phase.Now) {
                    listOf(GlanceSubtitle.part(context.getString(R.string.glance_bold_until, GlanceUnits.shortTime(context, event.end)), priority = GlanceSubtitle.HIGH), location)
                } else {
                    subtitleParts
                },
            ),
        )
    }

    private fun queryEvents(now: Long): List<GlanceTiming.Event> {
        if (!hasPermission()) return emptyList()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, now - GlanceTiming.NOW_MINUTES * MINUTE)
            ContentUris.appendId(it, now + GlanceTiming.LEAD_MINUTES * MINUTE)
        }.build()
        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.EVENT_LOCATION,
        )
        val selection = "${CalendarContract.Instances.ALL_DAY} = 0" +
            " AND ${CalendarContract.Instances.VISIBLE} = 1" +
            " AND ${CalendarContract.Instances.SELF_ATTENDEE_STATUS} != ${CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED}"
        return try {
            context.contentResolver.query(uri, projection, selection, null, "${CalendarContract.Instances.BEGIN} ASC")
                ?.use { c ->
                    buildList {
                        while (c.moveToNext()) {
                            add(
                                GlanceTiming.Event(
                                    id = c.getLong(0),
                                    title = c.getString(1)?.takeIf { it.isNotBlank() }
                                        ?: context.getString(R.string.smartspace_calendar_untitled),
                                    begin = c.getLong(2),
                                    end = c.getLong(3),
                                    location = c.getString(4),
                                ),
                            )
                        }
                    }
                } ?: emptyList()
        } catch (e: SecurityException) {
            Log.w(TAG, "Calendar permission revoked", e)
            emptyList()
        }
    }

    private fun hasPermission() =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    override fun requiresSetup(): Boolean = !hasPermission()

    override val setupPermission: String = Manifest.permission.READ_CALENDAR

    companion object {
        private const val TAG = "CalendarEventProvider"
        private const val MINUTE = 60_000L
        private const val LOOKAHEAD_MS = 24 * 60 * MINUTE
        private const val MAX_AGENDA = 24
    }
}
