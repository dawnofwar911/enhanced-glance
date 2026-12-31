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
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWidePanels
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide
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
import androidx.datastore.preferences.core.Preferences
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceBold
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceFlights
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceAction
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import dev.dawnofwar911.enhancedglance.R
import java.util.Date
import java.util.TimeZone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Fold Launcher: the next flight on At a Glance, from calendar events (Gmail adds them for you).
 * - From 24 h before: "BA 117 to New York" · "Departs 18:40"
 * - Within 3 h: "Boarding in 25 min · departs 18:40", then "Departs in 10 min"
 * - In the air: "BA 31 lands 13:55" (in the arrival airport's time zone when the event has one)
 *
 * The plain calendar card for the same event is left out by [CalendarEventProvider] while this is on.
 * Live gate and delay data can come from [GlanceFlights.statusSource]; by default there is none.
 */
class FlightProvider(context: Context) :
    SmartspaceDataSource(
        context,
        R.string.smartspace_flights,
        GlancePrefs.flights,
    ) {

    private val icon = Icon.createWithResource(context, R.drawable.ic_smartspace_flight)

    private data class FlightEvent(
        val id: Long,
        val begin: Long,
        val end: Long,
        val beginZone: String?,
        val endZone: String?,
        val flight: GlanceFlights.Flight,
    )

    // Enhanced Glance: Origami re-reads on calendar changes and whenever the card's text changes;
    // the widget redraws at that moment (GlanceFlights.nextChange) and on calendar changes (a
    // JobScheduler content trigger).
    override suspend fun snapshot(env: Env): Snapshot = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val (target, nextChange) = buildTarget(now)
        Snapshot(listOfNotNull(target), redrawAt = nextChange.coerceIn(now + 1_000L, now + 15 * MINUTE) + 50)
    }

    private suspend fun buildTarget(now: Long): Pair<SmartspaceTarget?, Long> {
        val candidates = queryFlights(now).mapNotNull { event ->
            val status = runCatching { GlanceFlights.statusSource.statusOf(event.flight, event.begin) }
                .onFailure { Log.d(TAG, "Flight status unavailable: ${it.javaClass.simpleName}") }
                .getOrNull()
            GlanceFlights.phaseOf(event.begin, event.end, now, status)?.let { (event to status) to it }
        }
        val (picked, phase) = GlanceFlights.pick(candidates) ?: return null to now + 15 * MINUTE
        val (event, status) = picked
        return toTarget(event, status, phase) to GlanceFlights.nextChange(phase, now)
    }

    private fun toTarget(event: FlightEvent, status: GlanceFlights.Status?, phase: GlanceFlights.Phase): SmartspaceTarget {
        val flight = event.flight
        val departs = timeIn(phase.departure, event.beginZone)
        val lands = timeIn(phase.arrival, event.endZone ?: event.beginZone)
        val named = flight.to?.let { context.getString(R.string.smartspace_flight_to, flight.code, it) } ?: flight.code
        // Enhanced Glance: as parts, so the time to boarding or take-off stays and the departure time
        // (in the wide panel too) goes first when room is short, then the gate.
        val gate = status?.gate?.let { GlanceSubtitle.part(context.getString(R.string.smartspace_flight_gate, it), priority = GlanceSubtitle.MEDIUM) }
        val (title, parts) = when (phase) {
            is GlanceFlights.Phase.Later -> named to listOf(GlanceSubtitle.part(context.getString(R.string.smartspace_flight_departs, departs), priority = GlanceSubtitle.HIGH))
            is GlanceFlights.Phase.BoardingIn -> named to listOf(
                GlanceSubtitle.part(context.getString(R.string.smartspace_flight_boarding_in, formatMinutes(phase.minutes)), priority = GlanceSubtitle.HIGH),
                gate,
                GlanceSubtitle.part(context.getString(R.string.smartspace_flight_departs_lower, departs), priority = GlanceSubtitle.LOW),
            )
            is GlanceFlights.Phase.DepartsIn -> named to listOf(
                GlanceSubtitle.part(context.getString(R.string.smartspace_flight_departs_in, formatMinutes(phase.minutes)), priority = GlanceSubtitle.HIGH),
                gate,
            )
            is GlanceFlights.Phase.InFlight ->
                context.getString(R.string.smartspace_flight_lands, flight.code, lands) to listOf(GlanceSubtitle.part(flight.to, priority = GlanceSubtitle.HIGH))
        }
        val openEvent = Intent(Intent.ACTION_VIEW)
            .setData(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, event.id))
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, event.begin)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, event.end)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return SmartspaceTarget(
            id = "flight-${event.id}-${event.begin}",
            headerAction = SmartspaceAction(
                id = "flightAction-${event.id}-${event.begin}",
                icon = icon,
                title = title,
                intent = openEvent,
            ).withSubtitle(parts),
            score = GlanceFlights.score(phase),
            featureType = SmartspaceTarget.FeatureType.FEATURE_FLIGHT,
            bold = boldInfo(flight, phase, parts, lands), // Fold
            wide = wideInfo(flight, status, phase, departs, lands),
        )
    }

    /**
     * Enhanced Glance: the wide card's panel: where from and when it leaves, the flight time (and
     * what's left of it in the air), where to and when it lands; the gate as a pill when known.
     */
    private fun wideInfo(flight: GlanceFlights.Flight, status: GlanceFlights.Status?, phase: GlanceFlights.Phase, departs: String, lands: String): GlanceWide.Detail {
        val hour = context.getString(R.string.wide_unit_hour)
        val min = context.getString(R.string.wide_unit_min)
        val length = ((phase.arrival - phase.departure) / MINUTE).toInt()
        val inAir = phase is GlanceFlights.Phase.InFlight
        val left = ((phase.arrival - System.currentTimeMillis()) / MINUTE).toInt().coerceAtLeast(0)
        return GlanceWide.Detail.Stats(
            stats = listOf(
                GlanceWide.Stat(value = flight.from ?: flight.code, label = context.getString(R.string.wide_departs), sub = departs),
                GlanceWide.Stat(
                    value = GlanceWidePanels.minutesText(length, hour, min),
                    label = context.getString(R.string.wide_flight_time),
                    sub = if (inAir) context.getString(R.string.wide_left, GlanceWidePanels.minutesText(left, hour, min)) else null,
                ),
                GlanceWide.Stat(value = flight.to ?: "—", label = context.getString(R.string.wide_lands), sub = lands, accent = inAir),
            ),
            chips = listOfNotNull(status?.gate?.let { context.getString(R.string.smartspace_flight_gate, it) }),
        )
    }

    /**
     * Fold: the 2-row Glance: the flight number above, where it's going as the headline, boarding,
     * gate or landing time under it, and a track across the flight while it's in the air.
     */
    private fun boldInfo(flight: GlanceFlights.Flight, phase: GlanceFlights.Phase, parts: List<GlanceSubtitle.Part?>, lands: String): GlanceBold.Info {
        val inAir = phase is GlanceFlights.Phase.InFlight
        val length = (phase.arrival - phase.departure).coerceAtLeast(1L)
        val info = GlanceBold.Info(
            eyebrow = flight.code,
            headline = flight.to?.let { to -> flight.from?.let { "$it → $to" } ?: to } ?: flight.code,
            support = if (inAir) context.getString(R.string.smartspace_flight_lands, flight.code, lands).substringAfter(flight.code).trim() else null,
            progress = if (inAir) ((System.currentTimeMillis() - phase.departure).toFloat() / length).coerceIn(0f, 1f) else null,
        )
        return if (inAir) info else info.withSupport(parts)
    }

    override fun sample(now: Long): List<SmartspaceTarget> {
        val flight = GlanceFlights.Flight("BA", "117", "London", "New York")
        val duration = 12 * 60 * MINUTE + 15 * MINUTE
        // Before departure, boarding countdown, in the air.
        return listOf(now + 6 * 60 * MINUTE, now + GlanceFlights.BOARDING_BEFORE_MS + 25 * MINUTE, now - 2 * 60 * MINUTE)
            .mapIndexedNotNull { i, departs ->
                val event = FlightEvent(-1L - i, departs, departs + duration, "Europe/London", "Asia/Hong_Kong", flight)
                GlanceFlights.phaseOf(event.begin, event.end, now)?.let { toTarget(event, null, it) }
            }
    }

    /** "18:40" in the airport's zone when the calendar knows it, else the phone's. */
    private fun timeIn(time: Long, zone: String?): String {
        val format = GlanceUnits.timeFormat(context)
        zone?.let { TimeZone.getTimeZone(it) }?.let { format.timeZone = it }
        return format.format(Date(time))
    }

    private fun formatMinutes(minutes: Long): String = if (minutes < 60) {
        context.getString(R.string.smartspace_flight_minutes, minutes)
    } else {
        context.getString(R.string.smartspace_flight_hours_minutes, minutes / 60, minutes % 60)
    }

    private fun queryFlights(now: Long): List<FlightEvent> {
        if (!hasPermission()) return emptyList()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, now - GlanceFlights.MAX_DURATION_MS)
            ContentUris.appendId(it, now + GlanceFlights.LEAD_MS)
        }.build()
        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.EVENT_TIMEZONE,
            CalendarContract.Instances.EVENT_END_TIMEZONE,
        )
        val selection = "${CalendarContract.Instances.ALL_DAY} = 0" +
            " AND ${CalendarContract.Instances.VISIBLE} = 1" +
            " AND ${CalendarContract.Instances.SELF_ATTENDEE_STATUS} != ${CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED}"
        return try {
            context.contentResolver.query(uri, projection, selection, null, "${CalendarContract.Instances.BEGIN} ASC")
                ?.use { c ->
                    buildList {
                        while (c.moveToNext()) {
                            val title = c.getString(1) ?: continue
                            val flight = GlanceFlights.parse(title, c.getString(4)) ?: continue
                            add(
                                FlightEvent(
                                    id = c.getLong(0),
                                    begin = c.getLong(2),
                                    end = c.getLong(3),
                                    beginZone = c.getString(5),
                                    endZone = c.getString(6),
                                    flight = flight,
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

    // Calendar events asks for the same permission; don't ask twice.
    override fun requiresSetup(prefs: Preferences): Boolean = !hasPermission() && !prefs[GlancePrefs.calendarEvents]

    override val setupPermission: String = Manifest.permission.READ_CALENDAR

    companion object {
        private const val TAG = "FlightProvider"
        private const val MINUTE = 60_000L
    }
}
