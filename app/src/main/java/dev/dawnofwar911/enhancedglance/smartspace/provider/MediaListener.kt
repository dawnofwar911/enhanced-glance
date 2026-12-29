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
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.service.notification.StatusBarNotification
import android.util.Log
import android.view.KeyEvent
import androidx.core.os.BundleCompat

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

    private fun updateTracking() {
        tracking?.reloadInfo()
        // If the current controller is not playing, stop tracking it.
        val current = tracking
        if (current != null && (current !in controllers || !current.isPlaying())) tracking = null
        for (mnc in controllers) {
            // Either we are not tracking a controller and this one is valid,
            // or this one is playing while the one we track is not.
            val t = tracking
            if ((t == null && mnc.isPlaying()) || (t != null && mnc.isPlaying() && !t.isPlaying())) {
                tracking = mnc
            }
        }
        handler.removeCallbacks(notifyChange)
        handler.post(notifyChange)
    }

    private fun pressButton(keyCode: Int) {
        tracking?.pressButton(keyCode)
    }

    /** Enhanced Glance: the session a Now Playing button is for: the tracked one, else any of [packageName]'s. Main thread. */
    fun controllerFor(packageName: String): MediaNotificationController? =
        tracking?.takeIf { it.packageName == packageName } ?: controllers.firstOrNull { it.packageName == packageName }

    fun toggle() {
        Log.d(TAG, "Toggle")
        pressButton(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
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
         * Enhanced Glance: what the session's own transport controls allow, for the card's Play/Pause
         * and Next buttons. A session that lists no actions still takes the media keys.
         */
        private val actions: Long
            get() = runCatching { controller.playbackState?.actions }.getOrNull() ?: 0L

        val isPaused: Boolean
            get() = hasTitle() && runCatching { controller.playbackState?.state == PlaybackState.STATE_PAUSED }.getOrDefault(false)

        val canPause: Boolean
            get() = actions == 0L || actions and (PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE) != 0L

        val canPlay: Boolean
            get() = actions == 0L || actions and (PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PLAY_PAUSE) != 0L

        val canNext: Boolean
            get() = actions and PlaybackState.ACTION_SKIP_TO_NEXT != 0L

        /** Enhanced Glance: a Play/Pause/Next button on the phone's card, through the transport controls. */
        fun play() = runCatching { controller.transportControls.play() }.onFailure { pressButton(KeyEvent.KEYCODE_MEDIA_PLAY) }

        fun pause() = runCatching { controller.transportControls.pause() }.onFailure { pressButton(KeyEvent.KEYCODE_MEDIA_PAUSE) }

        fun next() = runCatching { controller.transportControls.skipToNext() }.onFailure { pressButton(KeyEvent.KEYCODE_MEDIA_NEXT) }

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

    private companion object {
        const val TAG = "MediaListener"
    }
}
