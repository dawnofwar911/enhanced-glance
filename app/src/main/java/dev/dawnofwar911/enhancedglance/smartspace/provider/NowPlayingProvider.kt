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
import android.net.Uri
import android.util.Log
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.media.session.MediaController
import android.service.notification.StatusBarNotification
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.notify.GlanceNotifications
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceBold
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceButton
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceCast
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceHomeAssistant
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceImages
import dev.dawnofwar911.enhancedglance.smartspace.glance.HomeAssistantCredentials
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceAction
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceScores
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import dev.dawnofwar911.enhancedglance.widget.GlanceActionReceiver
import dev.dawnofwar911.enhancedglance.widget.GlanceWidgetProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Origami's NowPlayingProvider: the phone's own media session ("Track", "Artist"), with album art
 * on the 2-row Glance.
 *
 * Enhanced Glance: [MediaListener] follows the sessions behind media notifications from the app's
 * own listener and redraws the widget when the track or play state changes. A card with no
 * notification to open plays/pauses through [GlanceActionReceiver], as Origami's onClick does.
 *
 * Fold: other devices at home playing, from Google Cast receivers on the Wi-Fi and Home Assistant
 * media players. Enhanced Glance: they're followed inside the poll window (LauncherVisibility:
 * a minute every 15 min, while the app is open, while a launcher has the Glance API bound) and
 * the last answer stays on the widget in between.
 */
class NowPlayingProvider(context: Context) :
    SmartspaceDataSource(
        context,
        R.string.smartspace_now_playing,
        GlancePrefs.nowPlaying,
    ) {

    private val defaultIcon = Icon.createWithResource(context, R.drawable.ic_music_note)

    /** The phone's own track, so house players showing the same can be left out. */
    @Volatile var phoneTitle: CharSequence? = null
        private set

    @Volatile var phoneArtist: CharSequence? = null
        private set

    private var lastKey: String? = null

    private val mediaListener: MediaListener by lazy {
        MediaListener(context) { listener ->
            val info = listener.tracking?.info
            val key = "${info?.title}|${info?.artist}|${listener.tracking?.isPlaying()}"
            if (key != lastKey) {
                lastKey = key
                GlanceWidgetProvider.requestUpdate(context)
            }
        }
    }

    override fun startLive() {
        android.os.Handler(android.os.Looper.getMainLooper()).post { runCatching { mediaListener.update(GlanceNotifications.current()) } }
        startHouse()
    }

    private val houseCredentials = HomeAssistantCredentials.get(context)

    /** Fold: other devices at home playing, from Home Assistant, with their artwork once loaded. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val house: Flow<List<Pair<GlanceHomeAssistant.Player, Icon?>>> =
        GlanceHomeAssistant.players(context)
            .distinctUntilChanged()
            .flatMapLatest { players ->
                flow {
                    val config = houseCredentials.config.value
                    emit(players.map { it to GlanceHomeAssistant.cachedArt(config, it.picture) })
                    if (players.any { it.picture != null && GlanceHomeAssistant.cachedArt(config, it.picture) == null }) {
                        emit(players.map { it to GlanceHomeAssistant.art(config, it.picture) })
                    }
                }
            }
            .catch {
                if (it is CancellationException) throw it
                Log.w(GlanceHomeAssistant.TAG, "House Now Playing cards failed", it)
                emit(emptyList())
            }

    /** Fold: Google Cast receivers on the Wi-Fi playing, with their artwork once loaded. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val cast: Flow<List<Pair<GlanceCast.Player, Icon?>>> =
        GlanceCast.players(context)
            .distinctUntilChanged()
            .flatMapLatest { players ->
                flow {
                    emit(players.map { it to GlanceImages.cached(it.imageUrl) })
                    if (players.any { it.imageUrl != null && GlanceImages.cached(it.imageUrl) == null }) {
                        emit(players.map { it to GlanceImages.load(context, it.imageUrl) })
                    }
                }
            }
            .catch {
                if (it is CancellationException) throw it
                Log.w(GlanceCast.TAG, "Cast Now Playing cards failed", it)
                emit(emptyList())
            }

    @Volatile private var castPlayers: List<Pair<GlanceCast.Player, Icon?>> = emptyList()

    @Volatile private var housePlayers: List<Pair<GlanceHomeAssistant.Player, Icon?>> = emptyList()

    private val houseScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var houseJob: Job? = null

    /** Enhanced Glance: follows the house flows for as long as the process lives; they only work inside the poll window. */
    @Synchronized
    private fun startHouse() {
        if (houseJob?.isActive == true) return
        houseJob = houseScope.launch {
            launch {
                cast.collect {
                    if (it != castPlayers) {
                        castPlayers = it
                        GlanceWidgetProvider.requestUpdate(context)
                    }
                }
            }
            launch {
                house.collect {
                    if (it != housePlayers) {
                        housePlayers = it
                        GlanceWidgetProvider.requestUpdate(context)
                    }
                }
            }
        }
    }

    /**
     * The phone's own media session, as far as matching it to a house player goes: its app (package
     * and name), its track, and whether it plays on another device (a cast from this phone).
     */
    private class LocalSession(val packageName: String, val appName: CharSequence?, val title: CharSequence?, val remote: Boolean)

    /**
     * Origami PR #31 rule: one card per playback. A Cast or Home Assistant player matches the phone's
     * own session when it shows the same app (package or app name), the same title (ignoring case
     * and spaces), or the session plays remotely (PLAYBACK_TYPE_REMOTE). A matched player gets no
     * card of its own; its device goes on the phone's card ("on Kids' Speaker"), which keeps its
     * buttons. A house card stays only when no local session matches it.
     */
    private fun matchesLocal(local: LocalSession?, app: String?, title: String?, displayTitle: String?): Boolean {
        local ?: return false
        val n = GlanceHomeAssistant::normalize
        val localApp = n(local.appName)
        val localPackage = n(local.packageName)
        val localTitle = n(local.title)
        val names = listOfNotNull(app, displayTitle).map(n).filter { it.isNotEmpty() }
        if (names.any { it == localApp || it == localPackage }) return true
        if (localApp.isNotEmpty() && n(title) == localApp) return true
        if (localTitle.isNotEmpty() && (n(title) == localTitle || n(displayTitle) == localTitle)) return true
        return false
    }

    /** The house players matched to the phone's session (see [matchesLocal]), by id. */
    private class Matched(val castIds: Set<String>, val haIds: Set<String>, val devices: List<String>)

    private fun matchHouse(local: LocalSession?): Matched {
        if (local == null) return Matched(emptySet(), emptySet(), emptyList())
        val cast = castPlayers.map { it.first }
        val house = housePlayers.map { it.first }
        var castHit = cast.filter { matchesLocal(local, it.app, it.title, it.displayTitle) }
        var haHit = house.filter { matchesLocal(local, it.app, it.title, it.displayTitle) }
        // A remote session (casting from this phone) with nothing else to tell the device apart: it
        // matches the house player when there is only one, so an unrelated speaker isn't hidden.
        if (castHit.isEmpty() && haHit.isEmpty() && local.remote) {
            val haLeft = house.filterNot { GlanceCast.coveredByCast(it, cast) }
            if (cast.size + haLeft.size == 1) {
                castHit = cast
                haHit = haLeft
            }
        }
        // A Home Assistant entry for a matched Cast device is the same playback too.
        haHit = haHit + house.filter { it !in haHit && castHit.isNotEmpty() && GlanceCast.coveredByCast(it, castHit) }
        val devices = (castHit.map { it.deviceName } + haHit.map { it.name })
            .distinctBy { GlanceHomeAssistant.deviceKey(it) }
        return Matched(castHit.map { it.id }.toSet(), haHit.map { it.entityId }.toSet(), devices)
    }

    /**
     * Fold: the phone's own session comes first; a house player showing the same track (Spotify
     * Connect, a cast from this phone) isn't shown twice. Cast beats Home Assistant for the same
     * device or track; at most three house cards in all.
     */
    private fun houseTargets(phoneTitle: CharSequence?, phoneArtist: CharSequence?, matched: Matched): List<SmartspaceTarget> = runCatching {
        val cast = castPlayers
        val house = housePlayers
        val castShown = cast
            .filterNot { (p, _) -> p.id in matched.castIds }
            .filterNot { (p, _) -> GlanceCast.sameAsPhone(p, phoneTitle, phoneArtist) }
        val castList = cast.map { it.first }
        val haShown = house
            .filterNot { (p, _) -> p.entityId in matched.haIds }
            .filterNot { (p, _) -> GlanceHomeAssistant.sameAsPhone(p, phoneTitle, phoneArtist) }
            .filterNot { (p, _) -> GlanceCast.coveredByCast(p, castList) }
        val targets = castShown.map { (p, art) -> { i: Int -> castTarget(p, art, i) } } +
            haShown.map { (p, art) -> { i: Int -> houseTarget(p, art, i) } }
        targets.take(GlanceCast.MAX_CARDS).mapIndexed { i, make -> make(i) }
    }.onFailure { Log.w(GlanceHomeAssistant.TAG, "Couldn't build house Now Playing cards", it) }
        .getOrDefault(emptyList())

    /** Fold: a Now Playing card for a Google Cast receiver: "Track", "Artist · on Kitchen Home Hub". */
    private fun castTarget(p: GlanceCast.Player, art: Icon?, index: Int): SmartspaceTarget {
        val title = p.displayTitle.orEmpty()
        val on = context.getString(R.string.glance_house_on_device, p.deviceName)
        val second = if (p.title != null) {
            p.artist
        } else {
            // App only (Netflix on a TV): its status line when it says more than the app's name.
            p.statusText?.takeIf { GlanceHomeAssistant.normalize(it) != GlanceHomeAssistant.normalize(p.app) }
        }
        val subtitle = listOfNotNull(second, on).joinToString(GlanceBold.SEPARATOR)
        val app = p.app?.takeIf { p.title != null && it != second }
        val label = context.getString(R.string.glance_bold_now_playing)
        val buttons = buildList {
            when {
                p.playing && p.canPause -> add(castButton(R.string.glance_house_pause, p, GlanceCast.Command.PAUSE))
                p.paused && p.canPlay -> add(castButton(R.string.glance_house_play, p, GlanceCast.Command.PLAY))
            }
            if (p.canNext && p.playing) add(castButton(R.string.glance_house_next, p, GlanceCast.Command.NEXT))
        }
        return SmartspaceTarget(
            id = "houseNowPlaying-${p.id}",
            headerAction = SmartspaceAction(
                id = "houseNowPlayingAction-${p.id}",
                icon = defaultIcon,
                title = title,
                subtitle = subtitle,
                intent = googleHomeIntent(),
            ),
            score = SmartspaceScores.SCORE_MEDIA - 0.1f - index * 0.01f,
            featureType = SmartspaceTarget.FeatureType.FEATURE_MEDIA,
            glanceButtons = buttons,
            bold = GlanceBold.Info(
                eyebrow = app?.let { "$label${GlanceBold.SEPARATOR}$it" } ?: label,
                headline = title,
                support = subtitle,
                visuals = listOf(art ?: defaultIcon),
                visualStyle = if (art != null) GlanceBold.VisualStyle.ROUNDED else GlanceBold.VisualStyle.TONAL,
            ),
        )
    }

    private fun castButton(labelRes: Int, p: GlanceCast.Player, command: GlanceCast.Command) = GlanceButton(
        label = context.getString(labelRes),
        url = null,
        confirm = false,
        cast = GlanceCast.Call(p.id, command),
    )

    /** The Google Home app, if installed. */
    private fun googleHomeIntent(): Intent? = runCatching {
        context.packageManager.getLaunchIntentForPackage(GOOGLE_HOME_PACKAGE)
    }.getOrNull()?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Fold: a Now Playing card for a Home Assistant media player: "Track", "Artist · on Living Room TV". */
    private fun houseTarget(p: GlanceHomeAssistant.Player, art: Icon?, index: Int): SmartspaceTarget {
        val title = p.displayTitle.orEmpty()
        val on = context.getString(R.string.glance_house_on_device, p.name)
        val artist = p.artist?.takeIf { p.title != null }
        val subtitle = listOfNotNull(artist, on).joinToString(GlanceBold.SEPARATOR)
        val app = p.app?.takeIf { p.title != null && it != artist }
        val label = context.getString(R.string.glance_bold_now_playing)
        val buttons = buildList {
            when {
                p.playing && p.canPause -> add(houseButton(R.string.glance_house_pause, p, "media_play_pause"))
                p.paused && p.canPlay -> add(houseButton(R.string.glance_house_play, p, "media_play_pause"))
            }
            if (p.canNext && p.playing) add(houseButton(R.string.glance_house_next, p, "media_next_track"))
        }
        return SmartspaceTarget(
            id = "houseNowPlaying-${p.entityId}",
            headerAction = SmartspaceAction(
                id = "houseNowPlayingAction-${p.entityId}",
                icon = defaultIcon,
                title = title,
                subtitle = subtitle,
                intent = homeAssistantIntent(),
            ),
            // Under the phone's own card, after the Cast cards, in the order they were picked.
            score = SmartspaceScores.SCORE_MEDIA - 0.1f - index * 0.01f,
            featureType = SmartspaceTarget.FeatureType.FEATURE_MEDIA,
            glanceButtons = buttons,
            bold = GlanceBold.Info(
                eyebrow = app?.let { "$label${GlanceBold.SEPARATOR}$it" } ?: label,
                headline = title,
                support = subtitle,
                visuals = listOf(art ?: defaultIcon),
                visualStyle = if (art != null) GlanceBold.VisualStyle.ROUNDED else GlanceBold.VisualStyle.TONAL,
            ),
        )
    }

    private fun houseButton(labelRes: Int, p: GlanceHomeAssistant.Player, service: String) = GlanceButton(
        label = context.getString(labelRes),
        url = null,
        confirm = false,
        homeAssistant = GlanceHomeAssistant.Call(p.entityId, service),
    )

    /** The Home Assistant app if it's installed, else Home Assistant in the browser. */
    private fun homeAssistantIntent(): Intent? = runCatching {
        context.packageManager.getLaunchIntentForPackage(GlanceHomeAssistant.HA_APP_PACKAGE)
            ?: houseCredentials.config.value?.baseUrl?.takeIf { it.isNotEmpty() }?.let { Intent(Intent.ACTION_VIEW, Uri.parse(it)) }
    }.getOrNull()?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)


    override suspend fun snapshot(env: Env): Snapshot = withContext(Dispatchers.Main) {
        mediaListener.update(GlanceNotifications.current())
        val tracking = mediaListener.tracking
        val info = tracking?.info
        val local = tracking?.takeIf { info?.title != null }?.let { t ->
            val remote = runCatching { t.controller.playbackInfo?.playbackType == MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE }
                .getOrDefault(false)
            LocalSession(t.packageName, appName(t.packageName), info?.title, remote)
        }
        val matched = runCatching { matchHouse(local) }
            .onFailure { Log.w(GlanceHomeAssistant.TAG, "Couldn't match house players to the phone", it) }
            .getOrDefault(Matched(emptySet(), emptySet(), emptyList()))
        val target = getSmartspaceTarget(mediaListener, matched.devices)
        phoneTitle = info?.title
        phoneArtist = info?.artist
        lastKey = "${info?.title}|${info?.artist}|${tracking?.isPlaying()}"
        startHouse()
        Snapshot(listOfNotNull(target) + houseTargets(info?.title, info?.artist, matched))
    }

    /** Origami's onClick on a card with no notification to open. Main thread. */
    fun toggle() {
        android.os.Handler(android.os.Looper.getMainLooper()).post { mediaListener.toggle() }
    }

    /** The phone's own card; [devices] are the house players it plays on ("on Kids' Speaker"). */
    private fun getSmartspaceTarget(media: MediaListener, devices: List<String> = emptyList()): SmartspaceTarget? {
        val tracking = media.tracking ?: return null
        val title = tracking.info?.title ?: return null

        val sbn = tracking.sbn
        val icon = sbn.notification.smallIcon ?: defaultIcon

        val mediaInfo = tracking.info!!
        val on = devices.takeIf { it.isNotEmpty() }?.let { context.getString(R.string.glance_house_on_device, it.joinToString(", ")) }
        val artistOrApp = mediaInfo.artist?.takeIf { it.isNotEmpty() } ?: appName(sbn.packageName)
        val subtitle: CharSequence = listOfNotNull(artistOrApp, on).joinToString(GlanceBold.SEPARATOR)
        val intent = sbn.notification?.contentIntent
        return SmartspaceTarget(
            id = "nowPlaying-${mediaInfo.hashCode()}",
            headerAction = SmartspaceAction(
                id = "nowPlayingAction-${mediaInfo.hashCode()}",
                icon = icon,
                title = title,
                subtitle = subtitle,
                pendingIntent = intent ?: GlanceActionReceiver.pending(context, GlanceActionReceiver.CODE_MEDIA_TOGGLE),
            ),
            score = SmartspaceScores.SCORE_MEDIA,
            featureType = SmartspaceTarget.FeatureType.FEATURE_MEDIA,
            bold = boldInfo(title, artistOrApp, mediaInfo.art, appName(sbn.packageName), support = subtitle), // Fold
        )
    }

    // Fold: one Icon per album art bitmap, so a rebuilt card doesn't reload the same art
    private var artBitmap: Bitmap? = null
    private var artIcon: Icon? = null

    /**
     * Fold: the 2-row Glance: "Now playing" (and the app) above, the track as the headline, the
     * artist under it, and the album art at the end (the music note on a tonal circle without art).
     */
    private fun boldInfo(
        title: CharSequence,
        artist: CharSequence?,
        art: Bitmap?,
        app: CharSequence?,
        support: CharSequence? = artist,
    ): GlanceBold.Info {
        val visual = art?.let {
            if (it !== artBitmap) {
                artBitmap = it
                // Enhanced Glance: a widget update carries the picture, so keep it small.
                artIcon = Icon.createWithBitmap(scaled(it))
            }
            artIcon
        }
        val label = context.getString(R.string.glance_bold_now_playing)
        return GlanceBold.Info(
            eyebrow = app?.takeIf { it.isNotBlank() && it != artist }?.let { "$label${GlanceBold.SEPARATOR}$it" } ?: label,
            headline = title,
            support = support,
            visuals = listOf(visual ?: defaultIcon),
            visualStyle = if (visual != null) GlanceBold.VisualStyle.ROUNDED else GlanceBold.VisualStyle.TONAL,
        )
    }

    /** Fold: a track for the preview, so the 2-row Glance's media layout can be seen. */
    override fun sample(now: Long): List<SmartspaceTarget> {
        val title = context.getString(R.string.glance_bold_sample_track)
        val artist = context.getString(R.string.glance_bold_sample_artist)
        return listOf(
            SmartspaceTarget(
                id = "nowPlaying-sample",
                headerAction = SmartspaceAction(
                    id = "nowPlayingAction-sample",
                    icon = defaultIcon,
                    title = title,
                    subtitle = artist,
                ),
                score = SmartspaceScores.SCORE_MEDIA,
                featureType = SmartspaceTarget.FeatureType.FEATURE_MEDIA,
                bold = GlanceBold.Info(
                    eyebrow = context.getString(R.string.glance_bold_now_playing),
                    headline = title,
                    support = artist,
                    visuals = listOf(defaultIcon),
                    visualStyle = GlanceBold.VisualStyle.TONAL,
                ),
            ),
        )
    }

    override fun requiresSetup(): Boolean = !GlanceNotifications.isAccessGranted(context)

    private fun appName(packageName: String): CharSequence = try {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(packageName, PackageManager.GET_META_DATA))
    } catch (_: PackageManager.NameNotFoundException) {
        packageName
    }

    companion object {
        private const val ART_PX = 192

        fun scaled(bitmap: Bitmap): Bitmap {
            val big = maxOf(bitmap.width, bitmap.height)
            if (big <= ART_PX) return bitmap
            val f = ART_PX.toFloat() / big
            return Bitmap.createScaledBitmap(bitmap, (bitmap.width * f).toInt().coerceAtLeast(1), (bitmap.height * f).toInt().coerceAtLeast(1), true)
        }
    }
}

/** Fold: the Google Home app, opened from a Cast Now Playing card. */
private const val GOOGLE_HOME_PACKAGE = "com.google.android.apps.chromecast.app"
