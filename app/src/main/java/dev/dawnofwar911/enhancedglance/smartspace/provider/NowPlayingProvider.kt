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
     * Fold: the phone's own session comes first; a house player showing the same track (Spotify
     * Connect, a cast from this phone) isn't shown twice. Cast beats Home Assistant for the same
     * device or track; at most three house cards in all.
     */
    private fun houseTargets(phoneTitle: CharSequence?, phoneArtist: CharSequence?): List<SmartspaceTarget> = runCatching {
        val cast = castPlayers
        val house = housePlayers
        val castShown = cast.filterNot { (p, _) -> GlanceCast.sameAsPhone(p, phoneTitle, phoneArtist) }
        val castList = cast.map { it.first }
        val haShown = house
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
        val target = getSmartspaceTarget(mediaListener)
        val info = mediaListener.tracking?.info
        phoneTitle = info?.title
        phoneArtist = info?.artist
        lastKey = "${info?.title}|${info?.artist}|${mediaListener.tracking?.isPlaying()}"
        startHouse()
        Snapshot(listOfNotNull(target) + houseTargets(info?.title, info?.artist))
    }

    /** Origami's onClick on a card with no notification to open. Main thread. */
    fun toggle() {
        android.os.Handler(android.os.Looper.getMainLooper()).post { mediaListener.toggle() }
    }

    private fun getSmartspaceTarget(media: MediaListener): SmartspaceTarget? {
        val tracking = media.tracking ?: return null
        val title = tracking.info?.title ?: return null

        val sbn = tracking.sbn
        val icon = sbn.notification.smallIcon ?: defaultIcon

        val mediaInfo = tracking.info!!
        val subtitle = mediaInfo.artist?.takeIf { it.isNotEmpty() }
            ?: appName(sbn.packageName)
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
            bold = boldInfo(title, subtitle, mediaInfo.art, appName(sbn.packageName)), // Fold
        )
    }

    // Fold: one Icon per album art bitmap, so a rebuilt card doesn't reload the same art
    private var artBitmap: Bitmap? = null
    private var artIcon: Icon? = null

    /**
     * Fold: the 2-row Glance: "Now playing" (and the app) above, the track as the headline, the
     * artist under it, and the album art at the end (the music note on a tonal circle without art).
     */
    private fun boldInfo(title: CharSequence, artist: CharSequence?, art: Bitmap?, app: CharSequence?): GlanceBold.Info {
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
            support = artist,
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
