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

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.VolumeProvider
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import android.util.Log
import android.view.KeyEvent
import androidx.core.os.BundleCompat
import dev.dawnofwar911.enhancedglance.smartspace.glance.IdleSessions
import dev.dawnofwar911.enhancedglance.smartspace.glance.PhoneMediaRules

/**
 * Origami's MediaListener (Lawnchair), in Kotlin: follows the media sessions behind media
 * notifications and tracks the one that is playing.
 *
 * Enhanced Glance: fed the notifications by NowPlayingProvider (from the app's own listener), and
 * every callback runs on the main thread. [onChange] fires when what's playing changes.
 */
class MediaListener(private val context: Context, private val onChange: (MediaListener) -> Unit) : MediaController.Callback() {

    private val handler = Handler(Looper.getMainLooper())
    private val notifyChange = Runnable { onChange(this) }
    private var controllers: List<MediaNotificationController> = emptyList()
    private var notifications: List<StatusBarNotification> = emptyList()

    var tracking: MediaNotificationController? = null
        private set

    /**
     * Enhanced Glance: sessions never to track (Now playing › Devices to ignore: a remote session
     * for an ignored speaker), so the next playing session gets the card instead. Main thread.
     */
    var ignore: (MediaNotificationController) -> Boolean = { false }

    /** Enhanced Glance: the speakers the remote sessions now posted play on (for Devices to ignore). Main thread. */
    fun remoteDevices(): List<String> =
        controllers.mapNotNull { c -> runCatching { c.sharedDevice?.toString()?.trim() }.getOrNull()?.takeIf { it.isNotEmpty() } }.distinct()

    /** Enhanced Glance: re-picks the tracked session (after the ignore list changed). Main thread. */
    fun refresh() = updateTracking()

    /** Main thread only. */
    fun update(sbns: List<StatusBarNotification>) {
        if (sbns.map { it.key to it.postTime } != notifications.map { it.key to it.postTime }) {
            notifications = sbns
            updateControllers(getControllers())
        }
        updateTracking()
    }

    private fun updateControllers(next: List<MediaNotificationController>) {
        controllers.forEach { runCatching { it.controller.unregisterCallback(this) } }
        next.forEach { runCatching { it.controller.registerCallback(this, handler) } }
        controllers = next
    }

    /**
     * Fold (Origami PR #33, ce9b20e): a session the user paused keeps its card, with a Play button,
     * for [PhoneMediaRules.PAUSED_KEEP_MS] (1 minute), so pausing from the Glance doesn't make the
     * card vanish under the finger.
     */
    private var pausedSince = 0L
    private val pausedExpiry = Runnable { updateTracking() }

    /**
     * Enhanced Glance: when (SystemClock.elapsedRealtime) the paused card shown now clears, or null
     * when the tracked session isn't kept paused. The widget schedules a redraw for it.
     */
    var pausedKeepUntil: Long? = null
        private set

    private fun updateTracking() {
        // Enhanced Glance: the controllers are kept between notification changes (Origami rebuilds
        // them on every update), so their track info is reloaded here instead.
        controllers.forEach { runCatching { it.reloadInfo() } }
        val previous = tracking
        tracking = null
        pausedKeepUntil = null
        handler.removeCallbacks(pausedExpiry)

        // The first playing session wins.
        tracking = controllers.firstOrNull { it.isPlaying() && !isIgnored(it) && !it.isLeftBehind() }

        if (tracking != null) {
            pausedSince = 0L
        } else if (previous != null) {
            // Fold: nothing plays; keep the session we were showing while it is only paused.
            val same = controllers.firstOrNull { it.isSameSession(previous) }
            if (same != null && same.isPaused && !isIgnored(same) && !same.isLeftBehind()) {
                val now = SystemClock.elapsedRealtime()
                val keep = PhoneMediaRules.pausedKeep(pausedSince, now)
                pausedSince = keep.pausedSince
                if (keep.keeps) {
                    tracking = same
                    pausedKeepUntil = now + keep.leftMs
                    handler.postDelayed(pausedExpiry, keep.leftMs)
                }
            } else {
                pausedSince = 0L
            }
        } else {
            pausedSince = 0L
        }

        handler.removeCallbacks(notifyChange)
        handler.post(notifyChange)
    }

    private fun isIgnored(c: MediaNotificationController): Boolean = runCatching { ignore(c) }.getOrDefault(false)

    /** Enhanced Glance: the session a Now Playing button is for: the tracked one, else any of [packageName]'s. Main thread. */
    fun controllerFor(packageName: String): MediaNotificationController? =
        tracking?.takeIf { it.packageName == packageName } ?: controllers.firstOrNull { it.packageName == packageName }

    /**
     * Fold: play or pause the tracked session through its transport controls (the old toggle()
     * did nothing for a final click), falling back to the media play/pause key.
     */
    fun playPause() {
        val t = tracking ?: return
        Log.d(TAG, "Play/pause")
        t.playPause()
    }

    private fun getControllers(): List<MediaNotificationController> = notifications.mapNotNull { notif ->
        val token = BundleCompat.getParcelable(notif.notification.extras, Notification.EXTRA_MEDIA_SESSION, MediaSession.Token::class.java)
            ?: return@mapNotNull null
        runCatching { MediaNotificationController(MediaController(context, token), notif) }.getOrNull()
    }

    override fun onPlaybackStateChanged(state: PlaybackState?) {
        super.onPlaybackStateChanged(state)
        updateTracking()
    }

    override fun onMetadataChanged(metadata: MediaMetadata?) {
        super.onMetadataChanged(metadata)
        updateTracking()
    }

    /** Same track, same card: [art] is not part of equality. */
    class MediaInfo(val title: CharSequence?, val artist: CharSequence?, val album: CharSequence?, val art: Bitmap?) {
        override fun equals(other: Any?): Boolean =
            other is MediaInfo && title == other.title && artist == other.artist && album == other.album

        override fun hashCode(): Int = java.util.Objects.hash(title, artist, album)
    }

    inner class MediaNotificationController(val controller: MediaController, val sbn: StatusBarNotification) {
        var info: MediaInfo? = null
            private set

        init {
            reloadInfo()
        }

        val packageName: String get() = controller.packageName

        private fun hasTitle() = info?.title != null

        fun isPlaying(): Boolean {
            if (!hasTitle()) return false
            return controller.playbackState?.state == PlaybackState.STATE_PLAYING
        }

        /** Fold: one text from the session's metadata (display subtitle, album...), or null. */
        fun getMetadataText(key: String): CharSequence? = try {
            controller.metadata?.getText(key)
        } catch (e: RuntimeException) {
            null
        }

        /**
         * Fold: true when this session plays on another device (a cast or the system's shared
         * controls for one), so the house card for that device is the same playback.
         */
        val isRemote: Boolean
            get() = try {
                controller.playbackInfo?.playbackType == MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE
            } catch (e: RuntimeException) {
                false
            }

        /**
         * Enhanced Glance: the session takes volume from its controls (remote playback whose
         * volume isn't fixed), for picking the card with the most control (NowPlayingDedupe).
         */
        val volumeAdjustable: Boolean
            get() = try {
                controller.playbackInfo?.let {
                    it.playbackType == MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE &&
                        it.volumeControl != VolumeProvider.VOLUME_CONTROL_FIXED
                } ?: false
            } catch (e: RuntimeException) {
                false
            }

        /** Enhanced Glance: one text from the media notification's extras, or null. */
        fun notificationText(key: String): CharSequence? =
            runCatching { sbn.notification?.extras?.getCharSequence(key) }.getOrNull()?.takeIf { it.isNotBlank() }

        /**
         * Enhanced Glance: the device the notification says the session plays on
         * (MediaStyle.setRemotePlaybackInfo, Android 14+: `android.mediaRemoteDevice`), or null.
         */
        val remoteDevice: CharSequence?
            get() = notificationText(EXTRA_MEDIA_REMOTE_DEVICE)

        /**
         * Enhanced Glance: the speaker a remote session plays on: [remoteDevice], else, for the
         * remote-control sessions Google Play services ("Shared controls") and the Google Home app
         * post for a speaker, the artist line (which carries the device: "Relaxing Sounds" /
         * "Kids' Speaker"), else the notification's sub text. Null for a local session.
         */
        val sharedDevice: CharSequence?
            get() = remoteDevice ?: if (isRemote && packageName in SHARED_CONTROLS_PACKAGES) {
                info?.artist?.takeIf { it.isNotBlank() } ?: notificationText(Notification.EXTRA_SUB_TEXT)
            } else {
                null
            }

        /**
         * Enhanced Glance: a session on another device left behind (IdleSessions.remoteStale):
         * paused at volume 0, or "playing" with no position update for the idle time while not
         * moving or at volume 0 (a Spotify Connect session synced to a TV nobody started).
         */
        fun isLeftBehind(): Boolean = runCatching {
            if (!isRemote) return@runCatching false
            val state = controller.playbackState ?: return@runCatching false
            val pi = controller.playbackInfo
            val updated = state.lastPositionUpdateTime.takeIf { it > 0 }
            val stale = IdleSessions.remoteStale(
                remote = true,
                playing = state.state == PlaybackState.STATE_PLAYING,
                paused = state.state == PlaybackState.STATE_PAUSED,
                volumeZero = IdleSessions.volumeZero(pi?.currentVolume, pi?.maxVolume),
                speed = state.playbackSpeed,
                sinceUpdateMs = updated?.let { SystemClock.elapsedRealtime() - it },
            )
            if (stale) Log.d(TAG, "Left out $packageName session \"${info?.title}\": idle on another device")
            stale
        }.getOrDefault(false)

        /** Fold: whether this and [other] are the same media session. */
        fun isSameSession(other: MediaNotificationController?): Boolean = try {
            other != null && controller.sessionToken == other.controller.sessionToken
        } catch (e: RuntimeException) {
            false
        }

        /** Fold: paused (not stopped) with a track, so its card can stay with a Play button. */
        val isPaused: Boolean
            get() = hasTitle() && runCatching { controller.playbackState?.state == PlaybackState.STATE_PAUSED }.getOrDefault(false)

        /** Fold: whether the session is playing now (for the Play/Pause button). */
        val isPlayingNow: Boolean
            get() = runCatching { controller.playbackState?.state == PlaybackState.STATE_PLAYING }.getOrDefault(false)

        /** What the session's own transport controls allow (0 when it declares none). */
        val actions: Long
            get() = runCatching { controller.playbackState?.actions }.getOrNull() ?: 0L

        /** Fold: the session can play or pause (sessions that declare no actions are assumed to). */
        fun canPlayPause(): Boolean = PhoneMediaRules.canPlayPause(actions, isPlayingNow)

        /** Fold: the session supports skipping to the next track. */
        fun canSkipNext(): Boolean = PhoneMediaRules.canSkipNext(actions)

        /** Fold: the activity the session says opens its UI (may be null). */
        val sessionActivity: PendingIntent?
            get() = try {
                controller.sessionActivity
            } catch (e: RuntimeException) {
                null
            }

        /** Enhanced Glance: a Play/Pause/Next button on the phone's card, through the transport controls. */
        fun play() = runCatching { controller.transportControls.play() }.onFailure { pressButton(KeyEvent.KEYCODE_MEDIA_PLAY) }

        fun pause() = runCatching { controller.transportControls.pause() }.onFailure { pressButton(KeyEvent.KEYCODE_MEDIA_PAUSE) }

        fun next() = runCatching { controller.transportControls.skipToNext() }.onFailure { pressButton(KeyEvent.KEYCODE_MEDIA_NEXT) }

        /** Fold: play or pause by the playback state, falling back to the media play/pause key. */
        fun playPause() {
            try {
                val controls = controller.transportControls
                if (isPlayingNow) controls.pause() else controls.play()
            } catch (e: RuntimeException) {
                Log.w(TAG, "Play/pause through the transport controls failed, sending the key", e)
                pressButton(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            }
        }

        fun pressButton(keyCode: Int) {
            controller.dispatchMediaButtonEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            controller.dispatchMediaButtonEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        }

        fun reloadInfo() {
            val metadata = runCatching { controller.metadata }.getOrNull()
            info = if (metadata != null) {
                MediaInfo(
                    title = metadata.getText(MediaMetadata.METADATA_KEY_TITLE),
                    artist = metadata.getText(MediaMetadata.METADATA_KEY_ARTIST),
                    album = metadata.getText(MediaMetadata.METADATA_KEY_ALBUM),
                    // Fold: album art for the 2-row Glance
                    art = metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_ART),
                )
            } else {
                MediaInfo(sbn.notification.extras.getCharSequence(Notification.EXTRA_TITLE), null, null, null)
            }
        }
    }

    companion object {
        private const val TAG = "MediaListener"

        /** Notification.EXTRA_MEDIA_REMOTE_DEVICE (API 34), by name so it reads on every version. */
        const val EXTRA_MEDIA_REMOTE_DEVICE = "android.mediaRemoteDevice"

        /** Apps that post a remote-control session for a Cast speaker ("Shared controls"). */
        val SHARED_CONTROLS_PACKAGES = setOf("com.google.android.gms", "com.google.android.apps.chromecast.app")
    }
}
