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

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.service.notification.StatusBarNotification
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.notify.GlanceNotifications
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceApi
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceBold
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceCardStore
import dev.dawnofwar911.enhancedglance.smartspace.glance.PostedMedia
import dev.dawnofwar911.enhancedglance.smartspace.glance.TvMedia
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceButton
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceCast
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceHomeAssistant
import dev.dawnofwar911.enhancedglance.smartspace.glance.NowPlayingDedupe
import dev.dawnofwar911.enhancedglance.smartspace.glance.NowPlayingIgnore
import dev.dawnofwar911.enhancedglance.smartspace.glance.NowPlayingMatch
import dev.dawnofwar911.enhancedglance.smartspace.glance.PhoneMediaRules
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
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
 * own listener and redraws the widget when the track or play state changes. A tap opens the media
 * app (notification intent, else session activity, else launch intent); with none of those it
 * plays/pauses through [GlanceActionReceiver], as Origami's onClick does (Origami PR #33). A paused
 * session keeps its card with a Play button for [PhoneMediaRules.PAUSED_KEEP_MS], then clears.
 *
 * Fold: other devices at home playing, from Google Cast receivers on the Wi-Fi and Home Assistant
 * media players. Enhanced Glance: they're followed inside the poll window (LauncherVisibility:
 * a minute every 15 min, while the app is open, while a launcher has the Glance API bound) and
 * the last answer stays on the widget in between.
 *
 * One card per playback (Origami PR #31): the phone's session and a house player that are the same
 * playback become one card ([phoneMatch], Origami's rule); the card that gives the most control
 * stands for it, with the others' artwork, album and device ([targets], NowPlayingDedupe).
 */
class NowPlayingProvider(context: Context) :
    SmartspaceDataSource(
        context,
        R.string.smartspace_now_playing,
        GlancePrefs.nowPlaying,
    ) {

    private val defaultIcon = Icon.createWithResource(context, R.drawable.ic_music_note)

    private var lastKey: String? = null

    private val mediaListener: MediaListener by lazy {
        MediaListener(context) { listener ->
            rememberSharedDevices(listener.remoteDevices())
            val info = listener.tracking?.info
            val key = "${info?.title}|${info?.artist}|${listener.tracking?.isPlaying()}"
            if (key != lastKey) {
                lastKey = key
                GlanceWidgetProvider.requestUpdate(context)
            }
        }.also { it.ignore = ::sessionIgnored }
    }

    /**
     * Enhanced Glance: Now playing › Devices to ignore, for every source (NowPlayingIgnore): the
     * stored ids and names, plus the names of ignored Cast / Home Assistant devices seen now (so a
     * device ignored before names were stored is matched by name straight away).
     */
    @Volatile private var ignoreRule = NowPlayingIgnore.Rule()

    private fun ruleOf(ids: Set<String>, names: Set<String>): NowPlayingIgnore.Rule {
        val seen = (GlanceCast.discovered.value + GlanceHomeAssistant.discovered.value)
            .filter { (id, _) -> id in ids }.map { it.second }
        return NowPlayingIgnore.Rule(ids, names + seen)
    }

    /** A phone session for an ignored speaker (a shared-controls session for it): never tracked. */
    private fun sessionIgnored(c: MediaListener.MediaNotificationController): Boolean {
        val rule = ignoreRule
        if (rule.keys.isEmpty()) return false
        val names = listOf<CharSequence?>(
            c.info?.artist,
            c.notificationText(android.app.Notification.EXTRA_SUB_TEXT),
            c.notificationText(android.app.Notification.EXTRA_TEXT),
            c.getMetadataText(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE),
            c.getMetadataText(MediaMetadata.METADATA_KEY_DISPLAY_DESCRIPTION),
            c.getMetadataText(MediaMetadata.METADATA_KEY_ALBUM),
            c.getMetadataText(MediaMetadata.METADATA_KEY_ALBUM_ARTIST),
        )
        val device = rule.ignoredSessionDevice(c.isRemote, c.sharedDevice, names) ?: return false
        logIgnored(c, device)
        return true
    }

    @Volatile private var lastIgnoreLog: String? = null

    private fun logIgnored(c: MediaListener.MediaNotificationController, device: String) {
        val line = "nowplaying: left out ${c.packageName} session \"${c.info?.title}\" (remote=${c.isRemote}): plays on ignored device \"$device\""
        if (line == lastIgnoreLog) return
        lastIgnoreLog = line
        Log.i(GlanceCast.TAG, line)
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
            // Devices to ignore: follow the setting, re-pick the phone's session when it changes,
            // and store the names of ignored devices as they're seen, so every source can match them.
            launch {
                val prefs = GlancePrefs.get(context)
                combine(
                    prefs.flow(GlancePrefs.houseIgnored),
                    prefs.flow(GlancePrefs.houseIgnoredNames),
                    GlanceCast.discovered,
                    GlanceHomeAssistant.discovered,
                ) { ids, names, cast, ha -> Triple(ids, names, cast + ha) }
                    .distinctUntilChanged()
                    .collect { (ids, names, discovered) ->
                        val missing = NowPlayingIgnore.missingNames(ids, names, discovered)
                        if (missing.isNotEmpty()) runCatching { prefs.set(GlancePrefs.houseIgnoredNames, names + missing) }
                        val rule = ruleOf(ids, names)
                        if (rule != ignoreRule) {
                            ignoreRule = rule
                            withContext(Dispatchers.Main) { runCatching { mediaListener.refresh() } }
                            GlanceWidgetProvider.requestUpdate(context)
                        }
                    }
            }
            // Now playing › Hide paused TVs and speakers after (TvMedia.idleMs, read by every source).
            launch {
                GlancePrefs.get(context).flow(GlancePrefs.houseIdleMinutes).distinctUntilChanged().collect {
                    val ms = TvMedia.idleMsFor(it)
                    if (ms != TvMedia.idleMs) {
                        TvMedia.idleMs = ms
                        GlanceWidgetProvider.requestUpdate(context)
                    }
                }
            }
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
     * Fold: the phone's own card, and what it plays, so a house card showing the same is left out.
     * [apps] are the names the session's app goes by (the notification's app, the package's label);
     * [remote] is true when the session plays on another device (a cast from this phone).
     * Enhanced Glance: [intent] is the notification's own tap (Origami's headerAction pendingIntent;
     * here the card falls back to a play/pause broadcast, which a merged house card must not take).
     */
    private data class Phone(
        val target: SmartspaceTarget?,
        val title: CharSequence?,
        val artist: CharSequence?,
        val packageName: String? = null,
        val apps: List<String> = emptyList(),
        val remote: Boolean = false,
        /** Other names the session gives (album, display subtitle/description): a remote-control
         *  session for a Cast device often puts the Cast app or the device there. */
        val extras: List<String> = emptyList(),
        val intent: PendingIntent? = null,
        /** The speaker a remote session plays on (shared controls), when it says. */
        val device: String? = null,
        /** What the session lets you do, for picking the card with the most control. */
        val controls: NowPlayingDedupe.Controls = NowPlayingDedupe.Controls(),
        val album: String? = null,
        /** Enhanced Glance: the session is playing now (not paused), for a TV's own report. */
        val playing: Boolean = false,
    )

    private fun phoneOf(media: MediaListener): Phone {
        val tracking = media.tracking
        val info = tracking?.info
        val apps = if (tracking == null) {
            emptyList()
        } else {
            listOfNotNull(
                runCatching { sbnAppName(tracking.sbn).toString() }.getOrNull(),
                runCatching { appName(tracking.packageName).toString() }.getOrNull(),
            ).filter { a -> a.isNotBlank() }.distinct()
        }
        return Phone(
            target = getSmartspaceTarget(media),
            title = info?.title,
            artist = info?.artist,
            packageName = tracking?.packageName,
            apps = apps,
            remote = tracking?.isRemote == true,
            extras = if (tracking == null) {
                emptyList()
            } else {
                listOf(
                    MediaMetadata.METADATA_KEY_ALBUM,
                    MediaMetadata.METADATA_KEY_DISPLAY_TITLE,
                    MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE,
                    MediaMetadata.METADATA_KEY_DISPLAY_DESCRIPTION,
                    MediaMetadata.METADATA_KEY_ALBUM_ARTIST,
                ).mapNotNull { key -> tracking.getMetadataText(key)?.toString()?.takeIf { t -> t.isNotBlank() } }.distinct()
            },
            // Origami PR #33: the card's own tap, which a merged house card takes over.
            intent = tracking?.let { it.sbn.notification?.contentIntent ?: it.sessionActivity },
            device = tracking?.let { t -> runCatching { t.sharedDevice?.toString()?.trim() }.getOrNull()?.takeIf { it.isNotEmpty() } },
            controls = tracking?.let { t ->
                val opens = (t.sbn.notification?.contentIntent ?: t.sessionActivity) != null ||
                    runCatching { context.packageManager.getLaunchIntentForPackage(t.packageName) }.getOrNull() != null
                NowPlayingDedupe.phoneControls(t.actions, t.canPlayPause(), t.volumeAdjustable, opens)
            } ?: NowPlayingDedupe.Controls(),
            album = info?.album?.toString()?.trim()?.takeIf { it.isNotEmpty() },
            playing = tracking?.isPlayingNow == true,
        )
    }

    /**
     * Origami PR #31 (NowPlayingProvider.internalTargets), with Enhanced Glance's rule for which
     * card stands: every card that is one playback (the phone's own session and the house players
     * it plays on, found by [phoneMatch]; any cards for the same device or the same track) becomes
     * one card, the one that gives the most control (NowPlayingDedupe: Play/Pause first, then the
     * most other controls, then the most to show, then Cast, Home Assistant, phone), with the
     * artwork, album and device it lacks taken from the others. A house card standing for the
     * phone's own playback takes the phone card's tap and place. A Home Assistant player Cast
     * already covers is left out; at most three house cards in all.
     */
    private fun targets(
        phone: Phone,
        cast: List<Pair<GlanceCast.Player, Icon?>>,
        house: List<Pair<GlanceHomeAssistant.Player, Icon?>>,
        posted: List<GlanceApi.Card> = emptyList(),
        now: Long = System.currentTimeMillis(),
    ): List<SmartspaceTarget> =
        runCatching { withTvReports(phone, cast, house, posted, now) }
            .onFailure { Log.w(GlanceHomeAssistant.TAG, "Couldn't build house Now Playing cards", it) }
            .getOrDefault(listOfNotNull(phone.target))

    /** One candidate card, with what NowPlayingDedupe compares and the artwork it can give. */
    private sealed class Entry(val card: NowPlayingDedupe.Card, val art: Icon?, val why: String?) {
        class OnPhone(val target: SmartspaceTarget, card: NowPlayingDedupe.Card, art: Icon?) : Entry(card, art, null)
        class OnCast(val player: GlanceCast.Player, card: NowPlayingDedupe.Card, art: Icon?, why: String?) : Entry(card, art, why)
        class OnHa(val player: GlanceHomeAssistant.Player, card: NowPlayingDedupe.Card, art: Icon?, why: String?) : Entry(card, art, why)
        class OnPosted(val tv: Tv, card: NowPlayingDedupe.Card) : Entry(card, null, null)

        val label: String
            get() = when (this) {
                is OnPhone -> "phone"
                is OnCast -> "cast ${player.deviceName}"
                is OnHa -> "HA ${player.name}"
                is OnPosted -> "TV ${tv.media.device ?: tv.card.id}"
            }
    }

    /** Enhanced Glance: a TV's own report (GLANCE_POST kind:media), with what it decided. */
    private class Tv(val card: GlanceApi.Card, val media: PostedMedia, val label: String?, val show: TvMedia.Show)

    /**
     * Enhanced Glance: the TVs' own reports first. A TV that says it's off rules out every other
     * card for it; one that's idle (home screen, a long or muted pause) rules out any that isn't
     * playing; one that shows an app rules out any that isn't playing and is another app (a paused
     * podcast left on its Cast receiver by Spotify Connect). What it shows joins the other cards
     * as one more source (NowPlayingDedupe.Source.POSTED), so the same playback is still one card.
     */
    private fun withTvReports(
        phone: Phone,
        cast: List<Pair<GlanceCast.Player, Icon?>>,
        house: List<Pair<GlanceHomeAssistant.Player, Icon?>>,
        posted: List<GlanceApi.Card>,
        now: Long,
    ): List<SmartspaceTarget> {
        val rule = ignoreRule
        val tvs = posted.mapNotNull { c ->
            val m = c.media ?: return@mapNotNull null
            if (rule.ignoresName(m.device)) return@mapNotNull null
            val label = TvMedia.appLabel(m) { pkg -> installedLabel(pkg) }
            Tv(c, m, label, TvMedia.show(m, c.postedAt, now, label = label))
        }
        if (tvs.isEmpty()) return dedupedTargets(phone, cast, house, emptyList())
        fun ruledOut(device: String?, app: String?, playing: Boolean): Tv? =
            tvs.firstOrNull { tv -> TvMedia.sameDevice(tv.media.device, device) && TvMedia.rulesOut(tv.show, tv.label, app, playing) }
        val keptCast = cast.filter { (p, _) ->
            val by = ruledOut(p.deviceName, p.app, p.playing)
            if (by != null) logRuledOut("cast ${p.deviceName}", p.app, by)
            by == null
        }
        val keptHouse = house.filter { (p, _) ->
            val by = ruledOut(p.name, p.app, p.playing)
            if (by != null) logRuledOut("HA ${p.name}", p.app, by)
            by == null
        }
        val phoneBy = if (phone.target != null && phone.remote) ruledOut(phone.device, phone.apps.firstOrNull(), phone.playing) else null
        if (phoneBy != null) logRuledOut("phone session", phone.apps.firstOrNull(), phoneBy)
        val keptPhone = if (phoneBy != null) Phone(target = null, title = null, artist = null) else phone
        return dedupedTargets(keptPhone, keptCast, keptHouse, tvs.filter { it.show == TvMedia.Show.SHOW })
    }

    @Volatile private var lastRuledOutLog: String? = null

    private fun logRuledOut(what: String, app: String?, by: Tv) {
        val line = "nowplaying: left out $what (app \"$app\"): the TV says ${by.show} (${by.media.state}, ${by.label})"
        if (line == lastRuledOutLog) return
        lastRuledOutLog = line
        Log.i(GlanceCast.TAG, line)
    }

    /** The phone's label for a package, or null when it isn't installed. */
    private fun installedLabel(pkg: String): String? = runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrNull()

    private fun dedupedTargets(
        phone: Phone,
        cast: List<Pair<GlanceCast.Player, Icon?>>,
        house: List<Pair<GlanceHomeAssistant.Player, Icon?>>,
        tvs: List<Tv>,
    ): List<SmartspaceTarget> {
        val castPlayers = cast.map { it.first }
        val haCandidates = house.filterNot { (p, _) -> GlanceCast.coveredByCast(p, castPlayers) }
        val playingCount = cast.count { it.first.playing } + haCandidates.count { it.first.playing }
        val phoneTarget = phone.target
        // Every house player that is the phone's playback (a cast group and its speaker can both be).
        val castWhy = cast.map { (p, _) ->
            if (phoneTarget == null) null else phoneMatch(phone, p.title, p.artist, p.app ?: p.statusText, p.deviceName, p.playing, playingCount)
        }
        val haWhy = haCandidates.map { (p, _) ->
            if (phoneTarget == null) null else phoneMatch(phone, p.title, p.artist, p.app, p.name, p.playing, playingCount)
        }
        val opensHome = googleHomeIntent() != null
        val opensHa = homeAssistantIntent() != null
        val entries = buildList<Entry> {
            if (phoneTarget != null) {
                val bold = phoneTarget.bold
                val art = bold?.visuals?.firstOrNull()?.takeIf { bold.visualStyle == GlanceBold.VisualStyle.ROUNDED }
                val linkedDevice = (castWhy.indices.firstOrNull { castWhy[it] != null }?.let { castPlayers[it].deviceName })
                    ?: haWhy.indices.firstOrNull { haWhy[it] != null }?.let { haCandidates[it].first.name }
                val card = NowPlayingDedupe.Card(
                    source = NowPlayingDedupe.Source.PHONE,
                    device = phone.device?.takeIf { phone.remote } ?: linkedDevice,
                    title = phone.title?.toString(),
                    artist = phone.artist?.toString(),
                    controls = phone.controls,
                    hasArt = art != null,
                    // A remote-control session's album is often the Cast app or the speaker: not an album.
                    album = phone.album?.takeUnless { phone.remote },
                )
                add(Entry.OnPhone(phoneTarget, card, art))
            }
            cast.forEachIndexed { i, (p, art) ->
                val card = NowPlayingDedupe.Card(
                    source = NowPlayingDedupe.Source.CAST,
                    device = p.deviceName,
                    title = p.displayTitle,
                    artist = p.artist,
                    controls = NowPlayingDedupe.castControls(p.hasMedia && p.mediaSessionId != null, p.canPause || p.canPlay, p.commands, opensHome),
                    hasArt = art != null,
                    album = p.album,
                )
                add(Entry.OnCast(p, card, art, castWhy[i]))
            }
            haCandidates.forEachIndexed { i, (p, art) ->
                val card = NowPlayingDedupe.Card(
                    source = NowPlayingDedupe.Source.HOME_ASSISTANT,
                    device = p.name,
                    title = p.displayTitle,
                    artist = p.artist,
                    controls = NowPlayingDedupe.homeAssistantControls(p.features, opensHa),
                    hasArt = art != null,
                    album = p.album,
                )
                add(Entry.OnHa(p, card, art, haWhy[i]))
            }
            tvs.forEach { tv ->
                val card = NowPlayingDedupe.Card(
                    source = NowPlayingDedupe.Source.POSTED,
                    device = tv.media.device,
                    title = TvMedia.headline(tv.media, tv.label),
                    artist = TvMedia.detail(tv.media, tv.label),
                    controls = NowPlayingDedupe.Controls(openApp = postedIntent(tv) != null, playPause = tv.card.buttons.isNotEmpty()),
                    hasArt = false,
                )
                add(Entry.OnPosted(tv, card))
            }
        }
        val cards = entries.map { it.card }
        val linked = if (phoneTarget == null) emptySet() else entries.indices.filter { entries[it].why != null }.toSet()
        val groups = NowPlayingDedupe.groups(cards, linked)
        logGroups(entries, groups)

        val out = mutableListOf<SmartspaceTarget>()
        var houseIndex = 0
        for (g in groups) {
            val fill = g.fill(cards)
            val art = fill.art?.let { entries[it].art }
            val album = fill.album?.let { cards[it].album }
            val device = fill.device?.let { cards[it].device }
            // The phone's own playback, shown on a house card: it takes the phone card's tap and place.
            val standsForPhone = phoneTarget != null && 0 in g.members && entries[g.winner] !is Entry.OnPhone
            val intent = phone.intent.takeIf { standsForPhone }
            when (val w = entries[g.winner]) {
                is Entry.OnPhone -> out += phoneWithFill(w.target, phone, art, album, device)
                is Entry.OnCast -> if (houseIndex < GlanceCast.MAX_CARDS) {
                    out += castTarget(w.player, w.art ?: art, houseIndex++, intent, standsForPhone, album)
                }
                is Entry.OnHa -> if (houseIndex < GlanceCast.MAX_CARDS) {
                    out += houseTarget(w.player, w.art ?: art, houseIndex++, intent, standsForPhone, album)
                }
                is Entry.OnPosted -> if (houseIndex < GlanceCast.MAX_CARDS) {
                    out += postedTarget(w.tv, art, houseIndex++, intent, standsForPhone, album)
                }
            }
        }
        return out
    }

    /** The phone's card standing for a playback, with the artwork, album and device it lacked. */
    private fun phoneWithFill(target: SmartspaceTarget, phone: Phone, art: Icon?, album: String?, device: String?): SmartspaceTarget {
        var t = target
        if (art != null) {
            t = t.copy(bold = t.bold?.copy(visuals = listOf(art), visualStyle = GlanceBold.VisualStyle.ROUNDED))
        }
        // An album only where the card had no artist (it showed the app's name instead).
        if (album != null && phone.artist.isNullOrBlank()) {
            t = t.copy(
                headerAction = t.headerAction?.copy(subtitle = album),
                bold = t.bold?.copy(support = album),
            )
        }
        if (device != null) t = withDevice(t, device)
        return t
    }

    @Volatile private var lastGroupLog: String? = null

    /** Which card stood for each playback that more than one source reported, and why. */
    private fun logGroups(entries: List<Entry>, groups: List<NowPlayingDedupe.Group>) {
        val merged = groups.filter { it.members.size > 1 }
        val line = if (merged.isEmpty()) {
            null
        } else {
            merged.joinToString("; ") { g ->
                val fill = g.fill(entries.map { it.card })
                val took = listOfNotNull(
                    fill.art?.let { "art from ${entries[it].label}" },
                    fill.album?.let { "album from ${entries[it].label}" },
                    fill.device?.let { "device from ${entries[it].label}" },
                )
                "nowplaying: one playback from " +
                    g.members.joinToString { "${entries[it].label} (controls ${entries[it].card.controls.score}${entries[it].why?.let { w -> ", $w" } ?: ""})" } +
                    "; kept ${entries[g.winner].label}" + (if (took.isEmpty()) "" else " + ${took.joinToString()}")
            }
        }
        if (line == lastGroupLog) return
        lastGroupLog = line
        if (line != null) Log.i(GlanceCast.TAG, line)
    }

    /**
     * Fold: why a house player is the same playback as the phone's own session, or null when it
     * isn't (someone else's cast, music on the phone itself). Asking the Assistant to play on a
     * speaker leaves a remote-control session on the phone (Google Play services' "Shared
     * controls") whose title is the Cast app ("Relaxing Sounds") and whose artist is the device
     * ("Kids' Speaker"), while the receiver has the real track, so titles alone miss it. Apart
     * from the same track, a match needs the session to be remote playback; the session's package
     * is never required to be the Cast app's.
     */
    private fun phoneMatch(
        phone: Phone,
        title: String?,
        artist: String?,
        app: String?,
        device: String,
        playing: Boolean,
        playingCount: Int,
    ): String? {
        val session = NowPlayingMatch.Session(
            title = phone.title,
            artist = phone.artist,
            packageName = phone.packageName,
            apps = phone.apps,
            remote = phone.remote,
            // The speaker a shared-controls session names, so it matches that speaker's card.
            extras = phone.extras + listOfNotNull(phone.device),
        )
        val why = NowPlayingMatch.why(session, title, artist, app, device, playing, playingCount)
        logCompare(phone, title, artist, app, device, why)
        return why
    }

    // Fold: the last comparison logged per house device, so a steady state logs once.
    private val lastCompareLog = HashMap<String, String>()

    /** Fold: the fields compared, under FoldGlance, so the match rules can be tuned from debug logs. */
    @Synchronized
    private fun logCompare(phone: Phone, title: String?, artist: String?, app: String?, device: String, why: String?) {
        val line = "nowplaying: compare session[title=\"${phone.title}\" artist=\"${phone.artist}\" " +
            "pkg=${phone.packageName} apps=${phone.apps} extras=${phone.extras} remote=${phone.remote}] " +
            "house[device=\"$device\" app=\"$app\" title=\"$title\" artist=\"$artist\"] -> ${why ?: "no match"}"
        if (lastCompareLog[device] == line) return
        if (lastCompareLog.size > 16) lastCompareLog.clear()
        lastCompareLog[device] = line
        Log.d(GlanceCast.TAG, line)
    }

    /** Fold: the phone's card with the device it plays on added under the track. */
    private fun withDevice(target: SmartspaceTarget, device: String): SmartspaceTarget {
        val on = context.getString(R.string.glance_house_on_device, device)
        fun add(text: CharSequence?): CharSequence =
            if (text.isNullOrBlank() || GlanceHomeAssistant.normalize(text) == GlanceHomeAssistant.normalize(device)) {
                on
            } else {
                "$text${GlanceBold.SEPARATOR}$on"
            }
        return target.copy(
            headerAction = target.headerAction?.let { it.copy(subtitle = add(it.subtitle)) },
            bold = target.bold?.let { it.copy(support = add(it.support)) },
        )
    }

    /** Fold: a Now Playing card for a Google Cast receiver: "Track", "Artist · on Kitchen Home Hub". */
    private fun castTarget(
        p: GlanceCast.Player,
        art: Icon?,
        index: Int,
        phoneIntent: PendingIntent? = null,
        merged: Boolean = false,
        albumFill: String? = null,
    ): SmartspaceTarget {
        val title = p.displayTitle.orEmpty()
        val on = context.getString(R.string.glance_house_on_device, p.deviceName)
        // The artist, else the app's name; with no title (Netflix on a TV), a status line that says
        // more than the app's name (PhoneMediaRules.houseDetail).
        // Enhanced Glance: with no artist, the album (its own, else one from the same playback's other cards).
        val second = PhoneMediaRules.houseDetail(p.title, p.artist ?: p.album ?: albumFill, p.app, p.statusText)
        // Fold: the phone's own playback on this device puts the device first, so it isn't cut off.
        val subtitle = PhoneMediaRules.houseSubtitle(second, on, merged, GlanceBold.SEPARATOR)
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
                pendingIntent = phoneIntent,
                intent = if (phoneIntent == null) googleHomeIntent() else null,
            ),
            // The phone's own playback keeps the phone card's place.
            score = if (merged) SmartspaceScores.SCORE_MEDIA else SmartspaceScores.SCORE_MEDIA - 0.1f - index * 0.01f,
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
    private fun houseTarget(
        p: GlanceHomeAssistant.Player,
        art: Icon?,
        index: Int,
        phoneIntent: PendingIntent? = null,
        merged: Boolean = false,
        albumFill: String? = null,
    ): SmartspaceTarget {
        val title = p.displayTitle.orEmpty()
        val on = context.getString(R.string.glance_house_on_device, p.name)
        // The artist, else the app's name (PhoneMediaRules.houseDetail).
        // Enhanced Glance: with no artist, the album (its own, else one from the same playback's other cards).
        val artist = PhoneMediaRules.houseDetail(p.title, p.artist ?: p.album ?: albumFill, p.app)
        val subtitle = PhoneMediaRules.houseSubtitle(artist, on, merged, GlanceBold.SEPARATOR)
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
                pendingIntent = phoneIntent,
                intent = if (phoneIntent == null) homeAssistantIntent() else null,
            ),
            // Under the phone's own card, after the Cast cards, in the order they were picked; the
            // phone's own playback keeps the phone card's place.
            score = if (merged) SmartspaceScores.SCORE_MEDIA else SmartspaceScores.SCORE_MEDIA - 0.1f - index * 0.01f,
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

    /**
     * Enhanced Glance: a TV's own Now Playing card (GLANCE_POST kind:media): what's on it ("Live
     * TV", "Netflix", a title), the input or app under it, "on <TV>". A tap opens the card's
     * tap_uri, else the app it names (media_open), else Google TV / Google Home (both have a TV
     * remote). Its buttons are the card's own (Home Assistant webhooks).
     */
    private fun postedTarget(
        tv: Tv,
        art: Icon?,
        index: Int,
        phoneIntent: PendingIntent? = null,
        merged: Boolean = false,
        albumFill: String? = null,
    ): SmartspaceTarget {
        val m = tv.media
        val title = TvMedia.headline(m, tv.label).orEmpty()
        val detail = TvMedia.detail(m, tv.label) ?: albumFill
        val subtitle = m.device?.let { PhoneMediaRules.houseSubtitle(detail, context.getString(R.string.glance_house_on_device, it), merged, GlanceBold.SEPARATOR) }
            ?: detail
        val app = tv.label?.takeIf { m.title != null && it != detail }
        val label = context.getString(R.string.glance_bold_now_playing)
        return SmartspaceTarget(
            id = "houseNowPlaying-posted-${tv.card.id}",
            headerAction = SmartspaceAction(
                id = "houseNowPlayingAction-posted-${tv.card.id}",
                icon = defaultIcon,
                title = title,
                subtitle = subtitle,
                pendingIntent = phoneIntent,
                intent = if (phoneIntent == null) postedIntent(tv) else null,
            ),
            score = if (merged) SmartspaceScores.SCORE_MEDIA else SmartspaceScores.SCORE_MEDIA - 0.1f - index * 0.01f,
            featureType = SmartspaceTarget.FeatureType.FEATURE_MEDIA,
            glanceButtons = tv.card.buttons,
            bold = GlanceBold.Info(
                eyebrow = app?.let { "$label${GlanceBold.SEPARATOR}$it" } ?: label,
                headline = title,
                support = subtitle,
                visuals = listOf(art ?: defaultIcon),
                visualStyle = if (art != null) GlanceBold.VisualStyle.ROUNDED else GlanceBold.VisualStyle.TONAL,
            ),
        )
    }

    /** Enhanced Glance: what a TV card's tap opens (see [postedTarget]), or null. */
    private fun postedIntent(tv: Tv): Intent? =
        tv.card.tapUri?.let { GlanceApiProvider.tapIntent(context, it) }
            ?: listOfNotNull(tv.media.open, GOOGLE_TV_PACKAGE, GOOGLE_HOME_PACKAGE).firstNotNullOfOrNull { pkg ->
                runCatching { context.packageManager.getLaunchIntentForPackage(pkg) }.getOrNull()
            }?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** The Home Assistant app if it's installed, else Home Assistant in the browser. */
    private fun homeAssistantIntent(): Intent? = runCatching {
        context.packageManager.getLaunchIntentForPackage(GlanceHomeAssistant.HA_APP_PACKAGE)
            ?: houseCredentials.config.value?.baseUrl?.takeIf { it.isNotEmpty() }?.let { Intent(Intent.ACTION_VIEW, Uri.parse(it)) }
    }.getOrNull()?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)


    override suspend fun snapshot(env: Env): Snapshot = withContext(Dispatchers.Main) {
        // Devices to ignore, read now so a shared-controls session for an ignored speaker is left
        // out even before the house flows have started.
        runCatching {
            val prefs = GlancePrefs.get(context).data.first()
            ignoreRule = ruleOf(prefs[GlancePrefs.houseIgnored], prefs[GlancePrefs.houseIgnoredNames])
            TvMedia.idleMs = TvMedia.idleMsFor(prefs[GlancePrefs.houseIdleMinutes])
        }
        mediaListener.update(GlanceNotifications.current())
        val tracking = mediaListener.tracking
        val info = tracking?.info
        val phone = phoneOf(mediaListener)
        lastKey = "${info?.title}|${info?.artist}|${tracking?.isPlaying()}"
        startHouse()
        // Enhanced Glance: a paused card clears after PhoneMediaRules.PAUSED_KEEP_MS (Origami posts
        // a Handler callback in its process); the widget redraws then even if this process is gone.
        val redrawAt = mediaListener.pausedKeepUntil?.let { until ->
            System.currentTimeMillis() + (until - SystemClock.elapsedRealtime()).coerceAtLeast(0L) + 50
        }
        // Enhanced Glance: the TVs' own reports (GLANCE_POST kind:media), redrawn when one expires
        // or a paused one goes stale.
        val now = System.currentTimeMillis()
        val posted = GlanceCardStore.get(context).cards.value.filter { it.media != null && (it.expiresAt == null || it.expiresAt > now) }
        val tvRedraw = posted.flatMap { c -> listOfNotNull(c.expiresAt?.plus(50), c.media?.let { TvMedia.staleAt(it, c.postedAt) }) }
            .filter { it > now }.minOrNull()
        Snapshot(
            targets(phone, castPlayers, housePlayers, posted, now),
            redrawAt = listOfNotNull(redrawAt, tvRedraw).minOrNull(),
        )
    }

    /** Enhanced Glance: a Play/Pause/Next button on the phone's own card. Main thread. */
    fun press(call: GlanceButton.MediaCall) {
        val controller = mediaListener.controllerFor(call.packageName) ?: return
        Log.d(GlanceCast.TAG, "nowplaying: ${call.command} on ${call.packageName}")
        when (call.command) {
            GlanceCast.Command.PLAY -> controller.play()
            GlanceCast.Command.PAUSE -> controller.pause()
            GlanceCast.Command.NEXT -> controller.next()
        }
    }

    /** Origami's onClick on a card with nothing to open: play/pause (PR #33 playPause). */
    fun toggle() {
        android.os.Handler(android.os.Looper.getMainLooper()).post { mediaListener.playPause() }
    }

    /**
     * The phone's own card, with Origami PR #33's Play/Pause and Next buttons. Enhanced Glance: the
     * buttons act on the session's own transport controls, pressed in the app (GlanceActionReceiver).
     */
    private fun getSmartspaceTarget(media: MediaListener): SmartspaceTarget? {
        val tracking = media.tracking ?: return null
        val title = tracking.info?.title ?: return null

        val sbn = tracking.sbn
        val icon = sbn.notification.smallIcon ?: defaultIcon

        val mediaInfo = tracking.info!!
        // Origami's fallback: artist, else the notification's app name, else the session package's
        // label (PhoneMediaRules.subtitle).
        val subtitle = PhoneMediaRules.subtitle(
            mediaInfo.artist,
            runCatching { sbnAppName(sbn) }.getOrNull(),
        ) { appName(tracking.packageName) }
        // Fold (Origami PR #33): a tap opens the media app: the notification's intent, else the
        // session's own activity, else the app's launcher activity; only with none of those does it
        // play/pause (here through GlanceActionReceiver, a widget can't run Origami's onClick).
        val intent = sbn.notification?.contentIntent ?: tracking.sessionActivity
        val launch = if (intent == null) {
            runCatching { context.packageManager.getLaunchIntentForPackage(tracking.packageName) }
                .getOrNull()?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            null
        }
        return SmartspaceTarget(
            id = "nowPlaying-${mediaInfo.hashCode()}",
            headerAction = SmartspaceAction(
                id = "nowPlayingAction-${mediaInfo.hashCode()}",
                icon = icon,
                title = title,
                subtitle = subtitle,
                pendingIntent = intent
                    ?: if (launch == null) GlanceActionReceiver.pending(context, GlanceActionReceiver.CODE_MEDIA_TOGGLE) else null,
                intent = launch,
            ),
            score = SmartspaceScores.SCORE_MEDIA,
            featureType = SmartspaceTarget.FeatureType.FEATURE_MEDIA,
            glanceButtons = phoneButtons(tracking), // Fold
            bold = boldInfo(title, subtitle, mediaInfo.art, runCatching { sbnAppName(sbn) }.getOrNull()), // Fold
        )
    }

    /**
     * Fold (Origami PR #33 phoneButtons): Play/Pause (its label follows the playback state) and
     * Next (only while playing and when the session can skip). Rules in [PhoneMediaRules].
     */
    private fun phoneButtons(tracking: MediaListener.MediaNotificationController): List<GlanceButton> =
        PhoneMediaRules.buttons(tracking.isPlayingNow, tracking.actions).map { command ->
            val label = when (command) {
                GlanceCast.Command.PLAY -> R.string.glance_house_play
                GlanceCast.Command.PAUSE -> R.string.glance_house_pause
                GlanceCast.Command.NEXT -> R.string.glance_house_next
            }
            mediaButton(label, tracking.packageName, command)
        }

    private fun mediaButton(labelRes: Int, packageName: String, command: GlanceCast.Command) = GlanceButton(
        label = context.getString(labelRes),
        url = null,
        confirm = false,
        media = GlanceButton.MediaCall(packageName, command),
    )

    /** Origami's StatusBarNotification.getAppName: the notification's substitute app name when allowed, else the app's. */
    private fun sbnAppName(sbn: StatusBarNotification): CharSequence {
        val subName = sbn.notification.extras.getString(EXTRA_SUBSTITUTE_APP_NAME)
        if (subName != null && context.packageManager.checkPermission(PERM_SUBSTITUTE_APP_NAME, sbn.packageName) == PackageManager.PERMISSION_GRANTED) {
            return subName
        }
        return appName(sbn.packageName)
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
        private const val MAX_SHARED_DEVICES = 12

        private val _sharedDevices = MutableStateFlow<List<String>>(emptyList())

        /** Speakers seen playing through the phone's shared controls (remote sessions), for Devices to ignore. */
        val sharedDevices: StateFlow<List<String>> = _sharedDevices.asStateFlow()

        private fun rememberSharedDevices(names: List<String>) {
            if (names.isEmpty()) return
            _sharedDevices.update { old ->
                val keys = old.map { NowPlayingIgnore.key(it) }.toSet()
                val added = names.filter { NowPlayingIgnore.key(it) !in keys }
                if (added.isEmpty()) old else (old + added).takeLast(MAX_SHARED_DEVICES)
            }
        }

        fun scaled(bitmap: Bitmap): Bitmap {
            val big = maxOf(bitmap.width, bitmap.height)
            if (big <= ART_PX) return bitmap
            val f = ART_PX.toFloat() / big
            return Bitmap.createScaledBitmap(bitmap, (bitmap.width * f).toInt().coerceAtLeast(1), (bitmap.height * f).toInt().coerceAtLeast(1), true)
        }
    }
}

private const val PERM_SUBSTITUTE_APP_NAME = "android.permission.SUBSTITUTE_NOTIFICATION_APP_NAME"
private const val EXTRA_SUBSTITUTE_APP_NAME = "android.substName"

/** Fold: the Google Home app, opened from a Cast Now Playing card. */
private const val GOOGLE_HOME_PACKAGE = "com.google.android.apps.chromecast.app"

/** Enhanced Glance: the Google TV app (it has a TV remote), opened from a TV's own card. */
private const val GOOGLE_TV_PACKAGE = "com.google.android.videos"
