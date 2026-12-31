/*
 * Copyright (c) 2026 dawnofwar911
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
import android.Manifest
import dev.dawnofwar911.enhancedglance.units.GlanceUnits
import android.content.Context
import android.graphics.drawable.Icon
import android.location.Location
import android.text.format.DateFormat
import android.util.Log
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceAirSky
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceCommute
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceLeaveBy
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceLocation
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlancePlaceLookup
import dev.dawnofwar911.enhancedglance.smartspace.glance.LauncherVisibility
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceAction
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import java.time.ZoneId
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Enhanced Glance: "Leave by 08:20 for work · 35 min drive to Milton Keynes" on the chosen
 * weekdays, to reach the work address from settings by the chosen time, when no calendar event is
 * already giving a leave-by card. The address is looked up and the drive timed exactly as leave-by
 * does (free: the phone's Geocoder, Nominatim, Photon; OSRM plus 15% and the leave-by buffer),
 * through [LeaveByProvider]. Shown from 90 min before the leave time until the arrival time; not
 * when the phone is already near work. Notes a dark start when leaving before sunrise (from the
 * golden hour card's cached Open-Meteo sunrise, if any).
 */
class CommuteProvider(context: Context) :
    SmartspaceDataSource(
        context,
        R.string.smartspace_commute,
        GlancePrefs.commute,
    ) {

    private val icon = Icon.createWithResource(context, R.drawable.ic_smartspace_car)

    override val usesNetwork: Boolean = true

    override suspend fun snapshot(env: Env): Snapshot = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val address = env.prefs[GlancePrefs.commuteWorkAddress].trim()
        val zone = ZoneId.systemDefault()
        val arrival = GlanceCommute.arrivalToday(now, zone, env.prefs[GlancePrefs.commuteDays], env.prefs[GlancePrefs.commuteArriveMinutes])
        // Quiet until 3 h before the arrival time, or when a calendar leave-by card is showing.
        if (address.isEmpty() || arrival == null || arrival - now > LOOKAHEAD_MS || GlanceLeaveBy.shown.value.isNotEmpty()) {
            return@withContext Snapshot(emptyList(), redrawAt = nextCheck(now, arrival))
        }
        val plan = try {
            plan(env, address, arrival, now)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "Commute unavailable: ${e.javaClass.simpleName}")
            null
        }
        Snapshot(
            listOfNotNull(plan?.let { toTarget(it, env, now) }),
            redrawAt = if (plan != null) nextMinute(now) else now + 15 * MINUTE,
            fetchAt = now + GlanceLeaveBy.ROUTE_REFRESH_MS,
        )
    }

    private suspend fun plan(env: Env, address: String, arrival: Long, now: Long): GlanceLeaveBy.Plan? {
        val leaveBy = SmartspaceProvider.get(context).source<LeaveByProvider>() ?: return null
        val online = env.network || LauncherVisibility.visible.value
        val here = leaveBy.lastLocation() ?: GlanceLocation.last(context, env.prefs)?.let { (lat, lon) ->
            Location("enhancedglance").apply {
                latitude = lat
                longitude = lon
            }
        } ?: return null
        val work = context.getString(R.string.commute_work)
        val place = when (val found = leaveBy.geocode(address, online, here)) {
            null -> return null
            is GlancePlaceLookup.Result.Vague -> return GlanceLeaveBy.vaguePlan(PLAN_ID, arrival, work, found.area, address)
                .takeIf { GlanceLeaveBy.showing(it, now) }
            is GlancePlaceLookup.Result.Found -> found.hit
        }
        // Already at (or walking distance from) work.
        if (GlanceLeaveBy.distanceMetres(here.latitude, here.longitude, place.lat, place.lon) < GlanceLeaveBy.NEAR_METRES) return null
        val seconds = leaveBy.routeSeconds(here, place, online, now) ?: return null
        val drive = GlanceLeaveBy.driveMinutes(seconds)
        return GlanceLeaveBy.Plan(
            eventId = PLAN_ID,
            begin = arrival,
            title = work,
            place = GlancePlaceLookup.label(address, place),
            lat = place.lat,
            lon = place.lon,
            driveMinutes = drive,
            leaveAt = GlanceLeaveBy.leaveAt(arrival, drive, env.prefs[GlancePrefs.leaveByBufferMinutes]),
            approximate = !place.precise,
            location = address,
        ).takeIf { GlanceLeaveBy.showing(it, now) }
    }

    private suspend fun toTarget(plan: GlanceLeaveBy.Plan, env: Env, now: Long): SmartspaceTarget {
        val leaveBy = SmartspaceProvider.get(context).source<LeaveByProvider>()
        val time = GlanceUnits.shortTime(context, plan.leaveAt)
        val title = when {
            plan.vague -> context.getString(R.string.smartspace_leave_by_vague_title, plan.title, GlanceUnits.shortTime(context, plan.begin))
            GlanceLeaveBy.leaveNow(plan, now) -> context.getString(R.string.smartspace_leave_now, plan.title)
            plan.approximate -> context.getString(R.string.smartspace_leave_by_time_approx, time, plan.title)
            else -> context.getString(R.string.smartspace_leave_by_time, time, plan.title)
        }
        val drive = driveText(plan.driveMinutes)
        // Enhanced Glance: "1 h 6 min to work" (the saved place's name; the address is in the wide
        // panel), "1 h 6 min" when short of room, then "dark till 8:05" as a detail that goes first.
        val route = when {
            plan.vague -> GlanceSubtitle.part(context.getString(R.string.smartspace_leave_by_vague_subtitle, plan.place), priority = GlanceSubtitle.HIGH)
            plan.approximate -> GlanceSubtitle.part(context.getString(R.string.commute_drive_to_label, "~$drive", plan.title), "~$drive", GlanceSubtitle.HIGH)
            else -> GlanceSubtitle.part(context.getString(R.string.commute_drive_to_label, drive, plan.title), drive, GlanceSubtitle.HIGH)
        }
        val sunrise = sunrise(env, now)
        val dark = if (!plan.vague && GlanceCommute.beforeSunrise(plan.leaveAt, sunrise)) {
            GlanceSubtitle.part(
                context.getString(R.string.commute_sunrise, GlanceUnits.shortTime(context, sunrise!!)),
                // Sunrise is always the morning: "dark till 8:05" when short of room
                context.getString(R.string.commute_sunrise, GlanceUnits.shortTimeNoMarker(context, sunrise)),
                GlanceSubtitle.LOW,
            )
        } else {
            null
        }
        val intent = if (plan.vague || plan.approximate) leaveBy?.navigationIntent(plan.location) else leaveBy?.navigationIntent(plan.lat, plan.lon)
        return SmartspaceTarget(
            id = "commute-${plan.begin}",
            headerAction = SmartspaceAction(
                id = "commuteAction-${plan.begin}",
                icon = icon,
                title = title,
                intent = intent,
            ).withSubtitle(listOf(route, dark)),
            score = GlanceLeaveBy.score(plan, now),
            featureType = SmartspaceTarget.FeatureType.FEATURE_COMMUTE_TIME,
            wide = leaveBy?.planDetail(plan, drive),
        )
    }

    /** Today's sunrise from the golden hour card's cached Open-Meteo answer, if it has one. */
    private suspend fun sunrise(env: Env, now: Long): Long? {
        val suns = AirSkyData.sun(context, Env(env.now, network = false, prefs = env.prefs)) ?: return null
        return GlanceAirSky.sunFor(suns, now)?.sunrise
    }

    private fun driveText(minutes: Long): String {
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h == 0L -> context.getString(R.string.smartspace_rain_minutes, m)
            m == 0L -> context.getString(R.string.smartspace_rain_hours, h)
            else -> context.getString(R.string.smartspace_rain_hours_minutes, h, m)
        }
    }

    /** Next look: 3 h before the next arrival time today, else in an hour. */
    private fun nextCheck(now: Long, arrival: Long?): Long =
        arrival?.let { maxOf(it - LOOKAHEAD_MS, now + MINUTE) }?.takeIf { it > now } ?: (now + 60 * MINUTE)

    override fun sample(now: Long): List<SmartspaceTarget> {
        val leaveAt = now + 25 * MINUTE
        val plan = GlanceLeaveBy.Plan(
            eventId = PLAN_ID,
            begin = leaveAt + 45 * MINUTE,
            title = context.getString(R.string.commute_work),
            place = context.getString(R.string.commute_sample_place),
            lat = 52.04,
            lon = -0.76,
            driveMinutes = 35,
            leaveAt = leaveAt,
        )
        val time = GlanceUnits.shortTime(context, plan.leaveAt)
        return listOf(
            SmartspaceTarget(
                id = "commute-sample",
                headerAction = SmartspaceAction(
                    id = "commuteAction-sample",
                    icon = icon,
                    title = context.getString(R.string.smartspace_leave_by_time, time, plan.title),
                ).withSubtitle(
                    listOf(GlanceSubtitle.part(context.getString(R.string.commute_drive_to_label, driveText(35), plan.title), driveText(35), GlanceSubtitle.HIGH)),
                ),
                score = GlanceLeaveBy.score(plan, now),
                featureType = SmartspaceTarget.FeatureType.FEATURE_COMMUTE_TIME,
                wide = SmartspaceProvider.get(context).source<LeaveByProvider>()?.planDetail(plan, driveText(35)),
            ),
        )
    }

    private fun hasLocation() = GlanceLocation.hasPermission(context)

    override fun requiresSetup(): Boolean = !hasLocation()

    override val setupPermission: String = Manifest.permission.ACCESS_COARSE_LOCATION

    companion object {
        private const val TAG = "Commute"
        private const val MINUTE = 60_000L
        /** Considered from this long before the arrival time (the latest a 90-minute heads-up for a 90-minute drive starts). */
        private const val LOOKAHEAD_MS = 3 * 60 * MINUTE
        private const val PLAN_ID = -2L
    }
}
