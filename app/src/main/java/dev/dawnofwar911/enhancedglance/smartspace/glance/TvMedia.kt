/*
 * Copyright (C) 2026 dawnofwar911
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

import java.util.Locale

/**
 * Enhanced Glance: what a TV says is on its screen, posted with GLANCE_POST `kind:media` (usually
 * by a Home Assistant automation watching the TV's Android TV Remote / Cast / Bravia entities; see
 * docs/GLANCE_API.md, "A TV's Now Playing card"). Native TV apps and live TV never reach the
 * phone's media controls, so this is the only way they show.
 */
data class PostedMedia(
    /** The TV's name, matched against Cast receivers, Home Assistant players and remote sessions. */
    val device: String? = null,
    /** playing, paused, buffering, on, idle, standby, off, unavailable (Home Assistant's states). */
    val state: String = "on",
    /** The app's name ("YouTube") or its package ("com.netflix.ninja"). */
    val app: String? = null,
    /** The app's package when the sender knows it. */
    val appId: String? = null,
    val title: String? = null,
    val artist: String? = null,
    /** The input ("HDMI 1"), shown when the TV is on an input rather than an app. */
    val source: String? = null,
    /** 0..1, or null when the sender doesn't say. */
    val volume: Double? = null,
    val muted: Boolean = false,
    /** Epoch millis the state last changed, or null (the time it was posted counts). */
    val since: Long? = null,
    /** A package to open on tap (the TV remote app), when installed. */
    val open: String? = null,
)

object TvMedia {

    const val DEFAULT_IDLE_MINUTES = 10
    const val MIN_IDLE_MINUTES = 2
    const val MAX_IDLE_MINUTES = 60

    /**
     * Now playing › "Hide paused TVs and speakers after": how long a paused TV, Cast receiver or
     * Home Assistant player keeps its card. Set from the setting by NowPlayingProvider; read by
     * GlanceCast and GlanceHomeAssistant.
     */
    @Volatile var idleMs: Long = DEFAULT_IDLE_MINUTES * 60_000L

    fun idleMsFor(minutes: Int): Long = minutes.coerceIn(MIN_IDLE_MINUTES, MAX_IDLE_MINUTES) * 60_000L

    private val ACTIVE = setOf("playing", "on", "buffering")
    private val OFF = setOf("off", "standby", "unavailable", "unknown")

    /** What to do with a posted TV report. */
    enum class Show {
        /** A card. */
        SHOW,

        /** On, but nothing to show (home screen, screensaver, a long pause, a muted pause). */
        IDLE,

        /** Off: nothing on that TV is playing, whatever another source says. */
        OFF,
    }

    /** Known TV app packages to the names people know them by. */
    private val LABELS = mapOf(
        "com.google.android.youtube.tv" to "YouTube",
        "com.google.android.youtube.tvkids" to "YouTube Kids",
        "com.google.android.youtube.tvmusic" to "YouTube Music",
        "com.netflix.ninja" to "Netflix",
        "com.amazon.amazonvideo.livingroom" to "Prime Video",
        "com.disney.disneyplus" to "Disney+",
        "com.spotify.tv.android" to "Spotify",
        "uk.co.bbc.iplayer" to "BBC iPlayer",
        "air.itvmobileplayer" to "ITVX",
        "com.channel4.ondemand" to "Channel 4",
        "com.google.android.videos" to "Google TV",
        "com.plexapp.android" to "Plex",
        "com.apple.atve.androidtv.appletv" to "Apple TV",
        "com.wbd.stream" to "Max",
        "com.nowtv.androidtv" to "NOW",
        "com.sony.dtv.tvinput.dvbtuner" to "Live TV",
    )

    /** Home screens, screensavers and ambient modes: the TV is on but nothing is being watched. */
    private val IDLE_APPS = listOf(
        "launcher", "tvlauncher", "launcherx", "backdrop", "screensaver", "dreams", "ambient", "settings",
    )

    /** Packages that say nothing about what's on the screen (the remote service, the Cast shell). */
    private val NO_APP = setOf("com.google.android.tv.remote.service", "com.google.android.apps.mediashell")

    private val GENERIC_PARTS = setOf(
        "com", "org", "net", "uk", "co", "tv", "android", "androidtv", "app", "apps", "google", "livingroom",
        "ninja", "atve", "player", "mobile", "dtv", "tvinput", "air",
    )

    private fun looksLikePackage(s: String) = '.' in s && ' ' !in s

    private fun packageOf(p: PostedMedia): String? =
        p.appId?.takeIf { looksLikePackage(it) } ?: p.app?.takeIf { looksLikePackage(it) }

    /** True on a TV input (live TV, HDMI) rather than an app. */
    fun onInput(p: PostedMedia): Boolean = packageOf(p)?.lowercase(Locale.ROOT)?.contains(".tvinput.") == true

    /** The TV's home screen, screensaver or ambient mode. */
    fun isHomeScreen(p: PostedMedia): Boolean {
        val pkg = packageOf(p)?.lowercase(Locale.ROOT) ?: return false
        if (pkg in LABELS) return false
        return IDLE_APPS.any { pkg.split('.').any { part -> part == it } || pkg.endsWith(".$it") }
    }

    /**
     * The app's name: the sender's own name when it isn't a package, else [installedLabel] (the
     * phone's label for the same package), else a known TV app's name, else a tidied package part.
     * Null when the package says nothing (the remote service).
     */
    fun appLabel(p: PostedMedia, installedLabel: (String) -> String? = { null }): String? {
        p.app?.trim()?.takeIf { it.isNotEmpty() && !looksLikePackage(it) }?.let { return it }
        val pkg = packageOf(p)?.trim() ?: return null
        if (pkg.lowercase(Locale.ROOT) in NO_APP) return null
        LABELS[pkg.lowercase(Locale.ROOT)]?.let { return it }
        runCatching { installedLabel(pkg) }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() && it != pkg }?.let { return it }
        if (onInput(p)) return null
        val part = pkg.split('.').lastOrNull { it.lowercase(Locale.ROOT) !in GENERIC_PARTS && it.length > 1 } ?: return null
        return part.replaceFirstChar { it.titlecase(Locale.ROOT) }
    }

    /** The card's headline: the title, else the app, else the input. */
    fun headline(p: PostedMedia, label: String?): String? =
        p.title?.takeIf { it.isNotBlank() } ?: label ?: p.source?.takeIf { it.isNotBlank() }

    /** The line under it, before "on <TV>": the artist, else the app (when the title is the headline), else the input. */
    fun detail(p: PostedMedia, label: String?): String? {
        val headline = headline(p, label)
        return listOfNotNull(
            p.artist?.takeIf { it.isNotBlank() },
            label?.takeIf { p.title?.isNotBlank() == true },
            p.source?.takeIf { it.isNotBlank() && (onInput(p) || label == null) },
        ).firstOrNull { NowPlayingMatch.normalize(it) != NowPlayingMatch.normalize(headline) }
    }

    /** Paused with the sound off: a session left behind, not something being watched. */
    fun quiet(volume: Double?, muted: Boolean): Boolean = muted || (volume != null && volume <= 0.0)

    /**
     * Whether a posted report shows: playing / on with something to name shows; paused shows for
     * [idleMs] after it paused unless the sound is off; home screens, idle and off don't.
     */
    fun show(p: PostedMedia, postedAt: Long, now: Long, idleMs: Long = this.idleMs, label: String? = appLabel(p)): Show {
        val state = p.state.trim().lowercase(Locale.ROOT)
        return when {
            state in OFF -> Show.OFF
            state == "paused" -> when {
                quiet(p.volume, p.muted) -> Show.IDLE
                now - (p.since ?: postedAt) > idleMs -> Show.IDLE
                headline(p, label) == null -> Show.IDLE
                else -> Show.SHOW
            }
            state in ACTIVE -> if (isHomeScreen(p) || headline(p, label) == null) Show.IDLE else Show.SHOW
            else -> Show.IDLE
        }
    }

    /** When a paused card goes stale (for a redraw then), or null. */
    fun staleAt(p: PostedMedia, postedAt: Long, idleMs: Long = this.idleMs): Long? =
        if (p.state.trim().lowercase(Locale.ROOT) == "paused") (p.since ?: postedAt) + idleMs + 1 else null

    /** Two names for the same device ("Den TV", "Den TV 2", "Den TV Television"). */
    fun sameDevice(a: String?, b: String?): Boolean {
        val ka = NowPlayingIgnore.key(a)
        val kb = NowPlayingIgnore.key(b)
        if (ka.isEmpty() || kb.isEmpty()) return false
        if (ka == kb) return true
        return deviceKey(a.orEmpty()) == deviceKey(b.orEmpty())
    }

    /** "Den TV Television", "Den TV 3" and "Den TV" are one TV (GlanceHomeAssistant.deviceKey). */
    fun deviceKey(name: String): String {
        var key = name.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() || it == ' ' }.trim()
        repeat(3) {
            key = key.removeSuffix(" television").trimEnd().replace(Regex("\\s+\\d+$"), "").trimEnd()
        }
        return key.replace(" ", "")
    }

    /** Two app names for the same app ("YouTube" and "YouTube TV"). */
    fun sameApp(a: String?, b: String?): Boolean {
        val ka = NowPlayingMatch.normalize(a)
        val kb = NowPlayingMatch.normalize(b)
        if (ka.isEmpty() || kb.isEmpty()) return false
        return ka == kb || ka.startsWith(kb) || kb.startsWith(ka)
    }

    /**
     * Whether the TV's own report rules out another source's card for the same TV: when the TV is
     * off, every one; when it's idle, any that isn't playing; when it shows something, any that
     * isn't playing and is another app (a paused podcast left on the Cast receiver while the TV
     * shows live TV).
     */
    fun rulesOut(show: Show, postedLabel: String?, otherApp: String?, otherPlaying: Boolean): Boolean = when (show) {
        Show.OFF -> true
        Show.IDLE -> !otherPlaying
        Show.SHOW -> !otherPlaying && !sameApp(postedLabel, otherApp)
    }
}

/**
 * Enhanced Glance: sessions left behind on a TV or speaker (a paused podcast synced by Spotify
 * Connect that nobody started, at volume 0), so they don't take a Now Playing card. Pure logic.
 */
object IdleSessions {

    /**
     * When a Cast receiver's media counts as paused from: now when it was seen playing first (the
     * user paused it), 0 (long ago) when the first status already said paused, so a session found
     * paused after connecting is never shown as if just paused.
     */
    fun castPausedSince(previous: String?, next: String?, current: Long?, now: Long): Long? = when {
        next != "PAUSED" -> null
        previous == "PAUSED" -> current
        previous == null || previous == "IDLE" -> 0L
        else -> now
    }

    /** A paused Cast or Home Assistant player keeps its card for [keepMs] after it paused, unless the sound is off. */
    fun keepPaused(pausedSince: Long?, quiet: Boolean, now: Long, keepMs: Long = TvMedia.idleMs): Boolean =
        !quiet && now - (pausedSince ?: now) <= keepMs

    /** A volume level out of a maximum is zero. */
    fun volumeZero(volume: Int?, max: Int?): Boolean = volume != null && max != null && max > 0 && volume <= 0

    /**
     * A phone session playing on another device is stale when its position hasn't been updated
     * for [keepMs] and it isn't moving (speed 0) or its volume is 0; a remote session paused at
     * volume 0 is never kept. Local sessions are never judged.
     */
    fun remoteStale(
        remote: Boolean,
        playing: Boolean,
        paused: Boolean,
        volumeZero: Boolean,
        speed: Float,
        sinceUpdateMs: Long?,
        keepMs: Long = TvMedia.idleMs,
    ): Boolean = remote && when {
        paused -> volumeZero
        playing -> sinceUpdateMs != null && sinceUpdateMs >= keepMs && (speed == 0f || volumeZero)
        else -> false
    }
}
