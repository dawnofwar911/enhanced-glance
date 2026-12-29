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
