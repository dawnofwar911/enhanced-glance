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
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.units.GlanceUnits
import dev.dawnofwar911.enhancedglance.prefs.get
import dev.dawnofwar911.enhancedglance.widget.GlanceWidgetProvider
import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.graphics.drawable.Icon
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.text.format.DateFormat
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.content.getSystemService
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceLeaveBy
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlancePlaceLookup
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceNet
import dev.dawnofwar911.enhancedglance.smartspace.glance.LauncherVisibility
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceAction
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import dev.dawnofwar911.enhancedglance.R
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceLocation
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onCompletion

/**
 * Fold Launcher: "Leave by 08:20 for Dentist · 25 min drive to Oxford" for the next calendar
 * event in the next 3 hours that has a place to drive to. The place is looked up once, free
 * (the phone's Geocoder, OpenStreetMap Nominatim with the full text and the postcode, komoot
 * Photon; [GlancePlaceLookup]); when only an area matches, the card says "Near <area>" with no
 * drive time and opens Maps with the location text and the drive timed by the public OSRM server from the
 * last known location, plus 15% for traffic and the buffer from settings. Shown from 90 min
 * before the leave time; "Leave now" once it has passed, until the event starts. While it shows,
 * the plain calendar card for the same event steps aside.
 *
 * Enhanced Glance: geocoding and routes use the network in refresh jobs and inside the poll window
 * (LauncherVisibility); a redraw works from what is cached. This source runs before the calendar,
 * so the calendar card knows which event leave-by is covering. Falls back to the location kept
 * when the app was last opened. The lookups and routes are shared with the commute card
 * (CommuteProvider), which times the drive to the work address the same way.
 */
class LeaveByProvider(context: Context) :
    SmartspaceDataSource(
        context,
        R.string.smartspace_leave_by,
        GlancePrefs.leaveBy,
    ) {

    private val icon = Icon.createWithResource(context, R.drawable.ic_smartspace_car)
    private val geocodeStore = context.getSharedPreferences(GEOCODE_STORE, Context.MODE_PRIVATE)

    private data class Route(val fromLat: Double, val fromLon: Double, val fetchedAt: Long, val seconds: Double)

    private val routes = ConcurrentHashMap<String, Route>()

    private data class Candidate(val id: Long, val title: String, val begin: Long, val location: String)

    override val runsFirst: Boolean = true

    override val usesNetwork: Boolean = true

    override suspend fun snapshot(env: Env): Snapshot = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val online = env.network || LauncherVisibility.visible.value
        val plan = try {
            planFor(now, online = online, bufferMinutes = env.prefs[GlancePrefs.leaveByBufferMinutes], prefs = env.prefs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "Leave-by unavailable: ${e.javaClass.simpleName}")
            null
        }
        GlanceLeaveBy.setShown(setOfNotNull(plan?.key))
        Snapshot(
            listOfNotNull(plan?.let { toTarget(it, now) }),
            // Origami re-plans every minute; the text changes by the minute while it shows.
            redrawAt = if (plan != null) nextMinute(now) else now + 15 * MINUTE,
            fetchAt = if (plan != null) now + GlanceLeaveBy.ROUTE_REFRESH_MS else null,
        )
    }

    /** The event to leave for now, if any. Network only when [online] (home screen showing). */
    private suspend fun planFor(now: Long, online: Boolean, bufferMinutes: Int, prefs: androidx.datastore.preferences.core.Preferences): GlanceLeaveBy.Plan? {
        val candidates = queryEvents(now)
        if (candidates.isEmpty()) return null
        val here = lastLocation() ?: GlanceLocation.last(context, prefs)?.let { (lat, lon) ->
            Location("enhancedglance").apply {
                latitude = lat
                longitude = lon
            }
        } ?: return null
        return candidates.take(MAX_CANDIDATES).mapNotNull { event ->
            val place = when (val found = geocode(event.location, online, here)) {
                null -> return@mapNotNull null
                is GlancePlaceLookup.Result.Vague ->
                    return@mapNotNull GlanceLeaveBy.vaguePlan(event.id, event.begin, event.title, found.area, event.location)
                is GlancePlaceLookup.Result.Found -> found.hit
            }
            val away = GlanceLeaveBy.distanceMetres(here.latitude, here.longitude, place.lat, place.lon)
            if (away < GlanceLeaveBy.NEAR_METRES) return@mapNotNull null
            val seconds = routeSeconds(here, place, online, now) ?: return@mapNotNull null
            val drive = GlanceLeaveBy.driveMinutes(seconds)
            GlanceLeaveBy.Plan(
                eventId = event.id,
                begin = event.begin,
                title = event.title,
                place = GlancePlaceLookup.label(event.location, place),
                approximate = !place.precise,
                location = event.location,
                lat = place.lat,
                lon = place.lon,
                driveMinutes = drive,
                leaveAt = GlanceLeaveBy.leaveAt(event.begin, drive, bufferMinutes),
            )
        }
            .filter { GlanceLeaveBy.showing(it, now) }
            .minByOrNull { it.leaveAt }
    }

    private fun queryEvents(now: Long): List<Candidate> {
        if (!hasCalendar()) return emptyList()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            android.content.ContentUris.appendId(it, now)
            android.content.ContentUris.appendId(it, now + GlanceLeaveBy.LOOKAHEAD_MS)
        }.build()
        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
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
                            val begin = c.getLong(2)
                            val location = c.getString(3)?.trim().orEmpty()
                            if (begin <= now || location.isEmpty() || GlanceLeaveBy.isOnline(location)) continue
                            val title = c.getString(1)?.takeIf { it.isNotBlank() }
                                ?: context.getString(R.string.smartspace_calendar_untitled)
                            add(Candidate(c.getLong(0), title, begin, location))
                        }
                    }
                } ?: emptyList()
        } catch (e: SecurityException) {
            emptyList()
        }
    }

    /**
     * Cached per location text (hits for good; large areas and misses are retried after a day).
     * Order: the phone's Geocoder with the full text, then Nominatim with the full text and with the
     * postcode, then Photon; the first precise hit (nearest to the phone) wins, else the nearest
     * small area (approximate), else the first large area (vague).
     */
    internal suspend fun geocode(location: String, online: Boolean, here: Location): GlancePlaceLookup.Result? {
        val key = location.trim().lowercase(Locale.ROOT)
        val now = System.currentTimeMillis()
        geocodeStore.getString(key, null)?.let { saved ->
            val parts = saved.split('|')
            val at = parts.getOrNull(0)?.toLongOrNull() ?: 0L
            val fresh = now - at < MISS_RETRY_MS
            when (parts.getOrNull(1)) {
                MISS -> if (fresh || !online) return null
                VAGUE -> if (fresh || !online) return GlancePlaceLookup.Result.Vague(parts.getOrNull(2)?.ifBlank { null })
                else -> {
                    val lat = parts.getOrNull(1)?.toDoubleOrNull()
                    val lon = parts.getOrNull(2)?.toDoubleOrNull()
                    val kind = parts.getOrNull(5)?.let { k -> GlancePlaceLookup.Kind.entries.firstOrNull { it.name == k } }
                    if (lat != null && lon != null && kind != null) {
                        return GlancePlaceLookup.Result.Found(
                            GlancePlaceLookup.Hit(lat, lon, parts.getOrNull(3)?.ifBlank { null }, parts.getOrNull(4)?.ifBlank { null }, kind),
                        )
                    }
                }
            }
        }
        if (!online) return null
        val found = lookUp(location, here.latitude, here.longitude)
        geocodeStore.edit {
            putString(
                key,
                when (found) {
                    null -> "$now|$MISS"
                    is GlancePlaceLookup.Result.Vague -> "$now|$VAGUE|${clean(found.area)}"
                    is GlancePlaceLookup.Result.Found ->
                        "$now|${found.hit.lat}|${found.hit.lon}|${clean(found.hit.name)}|${clean(found.hit.locality)}|${found.hit.kind.name}"
                },
            )
        }
        Log.d(TAG, "Place lookup: ${found?.javaClass?.simpleName ?: "nothing"}")
        return found
    }

    private fun clean(s: String?) = s.orEmpty().replace("|", " ")

    private suspend fun lookUp(location: String, lat: Double, lon: Double): GlancePlaceLookup.Result? {
        val all = mutableListOf<GlancePlaceLookup.Hit>()
        // Stop at the first source with a precise hit; otherwise gather everything and choose.
        fun preciseIn(hits: List<GlancePlaceLookup.Hit>): GlancePlaceLookup.Result? {
            all += hits
            return GlancePlaceLookup.best(hits, GlancePlaceLookup.Kind.PRECISE, lat, lon)?.let { GlancePlaceLookup.Result.Found(it) }
        }
        val full = GlancePlaceLookup.fullQuery(location)
        preciseIn(geocodeWithAndroid(full))?.let { return it }
        for (q in GlancePlaceLookup.queries(location)) {
            preciseIn(fetchHits(GlancePlaceLookup.nominatimUrl(q, lat, lon), GlancePlaceLookup::parseNominatim))?.let { return it }
        }
        preciseIn(fetchHits(GlancePlaceLookup.photonUrl(full, lat, lon), GlancePlaceLookup::parsePhoton))?.let { return it }
        return GlancePlaceLookup.choose(all, lat, lon)
    }

    @Suppress("DEPRECATION") // the listener form is API 33+; this runs on Dispatchers.IO
    private fun geocodeWithAndroid(query: String): List<GlancePlaceLookup.Hit> {
        if (!Geocoder.isPresent()) return emptyList()
        return try {
            Geocoder(context).getFromLocationName(query, 5).orEmpty().map { a ->
                val small = listOf(a.locality, a.subLocality, a.postalCode)
                val large = listOf(a.subAdminArea, a.adminArea, a.countryName)
                val kind = GlancePlaceLookup.kindAndroid(a.featureName, a.thoroughfare, a.premises, small, large)
                val name = when (kind) {
                    GlancePlaceLookup.Kind.PRECISE -> a.featureName?.takeIf { f -> (small + large).none { it.equals(f, ignoreCase = true) } }
                        ?: a.thoroughfare ?: a.premises
                    else -> a.featureName ?: a.locality ?: a.subAdminArea
                }
                GlancePlaceLookup.Hit(a.latitude, a.longitude, name, a.locality ?: a.subLocality, kind)
            }
        } catch (e: Exception) {
            Log.d(TAG, "Geocoder failed: ${e.javaClass.simpleName}")
            emptyList()
        }
    }

    private suspend fun fetchHits(url: String, parse: (String) -> List<GlancePlaceLookup.Hit>): List<GlancePlaceLookup.Hit> = try {
        parse(GlanceNet.get(context, url, MISS_RETRY_MS, diskCache = false, staleOk = false))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.d(TAG, "Place lookup failed: ${e.javaClass.simpleName}")
        emptyList()
    }

    internal suspend fun routeSeconds(here: Location, place: GlancePlaceLookup.Hit, online: Boolean, now: Long): Double? {
        val destKey = "${place.lat},${place.lon}"
        val cached = routes[destKey]
        val moved = cached != null &&
            GlanceLeaveBy.distanceMetres(cached.fromLat, cached.fromLon, here.latitude, here.longitude) > MOVED_METRES
        if (cached != null && !moved && now - cached.fetchedAt < GlanceLeaveBy.ROUTE_REFRESH_MS) return cached.seconds
        if (!online) return cached?.takeIf { now - it.fetchedAt < OFFLINE_ROUTE_MS }?.seconds
        return try {
            val url = GlanceLeaveBy.routeUrl(here.latitude, here.longitude, place.lat, place.lon)
            val seconds = GlanceLeaveBy.parseRouteSeconds(
                GlanceNet.get(context, url, GlanceLeaveBy.ROUTE_REFRESH_MS, diskCache = false, staleOk = false),
            )
            if (seconds != null) routes[destKey] = Route(here.latitude, here.longitude, now, seconds)
            seconds ?: cached?.seconds
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "Route unavailable: ${e.javaClass.simpleName}")
            cached?.seconds
        }
    }

    @SuppressLint("MissingPermission") // checked by hasLocation(), and SecurityException is caught
    internal fun lastLocation(): Location? {
        if (!hasLocation()) return null
        val manager = context.getSystemService<LocationManager>() ?: return null
        return try {
            manager.getProviders(true)
                .mapNotNull { manager.getLastKnownLocation(it) }
                .maxByOrNull { it.time }
        } catch (e: SecurityException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    private fun toTarget(plan: GlanceLeaveBy.Plan, now: Long): SmartspaceTarget {
        if (plan.vague) return vagueTarget(plan, now)
        val time = GlanceUnits.shortTime(context, plan.leaveAt)
        val title = when {
            GlanceLeaveBy.leaveNow(plan, now) -> context.getString(R.string.smartspace_leave_now, plan.title)
            plan.approximate -> context.getString(R.string.smartspace_leave_by_time_approx, time, plan.title)
            else -> context.getString(R.string.smartspace_leave_by_time, time, plan.title)
        }
        val h = plan.driveMinutes / 60
        val m = plan.driveMinutes % 60
        val drive = when {
            h == 0L -> context.getString(R.string.smartspace_rain_minutes, m)
            m == 0L -> context.getString(R.string.smartspace_rain_hours, h)
            else -> context.getString(R.string.smartspace_rain_hours_minutes, h, m)
        }
        return SmartspaceTarget(
            id = "leaveBy-${plan.key}",
            headerAction = SmartspaceAction(
                id = "leaveByAction-${plan.key}",
                icon = icon,
                title = title,
                // Only roughly there: let Maps find the real place from the calendar's text.
                intent = if (plan.approximate) navigationIntent(plan.location) else navigationIntent(plan.lat, plan.lon),
            ).withSubtitle(listOf(drivePart(drive, plan))),
            score = GlanceLeaveBy.score(plan, now),
            featureType = SmartspaceTarget.FeatureType.FEATURE_TIME_TO_LEAVE,
            wide = planDetail(plan, drive),
        )
    }

    /**
     * Enhanced Glance: the wide card's panel for a leave-by or commute [plan]: the drive, when to
     * leave and when it starts (or when to arrive), and the place under them. Null for a vague one.
     */
    internal fun planDetail(plan: GlanceLeaveBy.Plan, drive: String): GlanceWide.Detail? {
        if (plan.vague) return null
        val time = GlanceUnits.timeFormat(context)
        val approx = if (plan.approximate) "~" else ""
        return GlanceWide.Detail.Stats(
            stats = listOf(
                GlanceWide.Stat(value = approx + drive, label = context.getString(R.string.wide_drive)),
                GlanceWide.Stat(value = approx + time.format(Date(plan.leaveAt)), label = context.getString(R.string.wide_leave), accent = true),
                GlanceWide.Stat(value = time.format(Date(plan.begin)), label = context.getString(R.string.wide_arrive)),
            ),
            caption = plan.place,
        )
    }

    /**
     * Enhanced Glance: "35 min drive to Example Place, High Street" as one part; short of room
     * "35 min drive to Example Place" (the place's first part), else just "35 min drive". The full
     * place is in the wide panel.
     */
    private fun drivePart(drive: String, plan: GlanceLeaveBy.Plan): GlanceSubtitle.Part? {
        val res = if (plan.approximate) R.string.smartspace_leave_by_drive_approx else R.string.smartspace_leave_by_drive
        val full = context.getString(res, drive, plan.place)
        val place = plan.place.substringBefore(',').trim()
        val short = if (place.isNotEmpty() && place != plan.place.trim()) {
            context.getString(res, drive, place)
        } else {
            context.getString(if (plan.approximate) R.string.leave_by_drive_only_approx else R.string.leave_by_drive_only, drive)
        }
        return GlanceSubtitle.part(full, short, GlanceSubtitle.HIGH)
    }

    /** Only an area matched: "Funivity at 9:20am" · "Near Central Bedfordshire · tap for directions", no drive time. */
    private fun vagueTarget(plan: GlanceLeaveBy.Plan, now: Long): SmartspaceTarget = SmartspaceTarget(
        id = "leaveBy-${plan.key}",
        headerAction = SmartspaceAction(
            id = "leaveByAction-${plan.key}",
            icon = icon,
            title = context.getString(R.string.smartspace_leave_by_vague_title, plan.title, GlanceUnits.shortTime(context, plan.begin)),
            subtitle = context.getString(R.string.smartspace_leave_by_vague_subtitle, plan.place),
            intent = navigationIntent(plan.location),
        ),
        score = GlanceLeaveBy.score(plan, now),
        featureType = SmartspaceTarget.FeatureType.FEATURE_TIME_TO_LEAVE,
    )

    /** Google Maps directions to the raw location text (Maps' own search finds it). */
    internal fun navigationIntent(location: String): Intent {
        val q = Uri.encode(location)
        val navigate = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$q&mode=d")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val resolves = runCatching { context.packageManager.resolveActivity(navigate, 0) != null }.getOrDefault(false)
        return if (resolves) {
            navigate
        } else {
            Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/dir/?api=1&destination=$q&travelmode=driving"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    /** Google Maps turn-by-turn, else a maps link any browser or maps app can open. */
    internal fun navigationIntent(lat: Double, lon: Double): Intent {
        val point = "${"%.6f".format(Locale.ROOT, lat)},${"%.6f".format(Locale.ROOT, lon)}"
        val navigate = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$point&mode=d"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val resolves = runCatching { context.packageManager.resolveActivity(navigate, 0) != null }.getOrDefault(false)
        return if (resolves) {
            navigate
        } else {
            Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/dir/?api=1&destination=$point&travelmode=driving"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    override fun sample(now: Long): List<SmartspaceTarget> {
        val drive = 25L
        val leaveAt = now + 20 * MINUTE
        val plan = GlanceLeaveBy.Plan(
            eventId = -1,
            begin = leaveAt + (drive + 10) * MINUTE,
            title = context.getString(R.string.smartspace_sample_leave_by_event),
            place = context.getString(R.string.smartspace_sample_leave_by_place),
            lat = 51.7520,
            lon = -1.2577,
            driveMinutes = drive,
            leaveAt = leaveAt,
        )
        return listOf(toTarget(plan, now))
    }

    private fun hasCalendar() =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    private fun hasLocation() =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    override fun requiresSetup(): Boolean = !hasCalendar() || !hasLocation()

    override val setupPermission: String = Manifest.permission.ACCESS_COARSE_LOCATION

    companion object {
        private const val TAG = "LeaveByProvider"
        private const val MINUTE = 60_000L
        private const val MAX_CANDIDATES = 3
        /** v2: the free lookup with precise/vague hits (v1 cached area-only matches as places). */
        private const val GEOCODE_STORE = "glance_leave_by_places_v2"
        private const val MISS = "-"
        private const val VAGUE = "~"
        private const val MISS_RETRY_MS = 24 * 60 * 60_000L
        /** A route is re-timed when the phone has moved this far since it was fetched. */
        private const val MOVED_METRES = 2_000.0
        /** With the home screen hidden, a route this old is still good enough to keep the card. */
        private const val OFFLINE_ROUTE_MS = 2 * 60 * 60_000L
    }
}
