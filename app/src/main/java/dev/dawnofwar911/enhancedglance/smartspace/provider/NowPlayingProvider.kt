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
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.service.notification.StatusBarNotification
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.notify.GlanceNotifications
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceBold
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceAction
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceScores
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import dev.dawnofwar911.enhancedglance.widget.GlanceActionReceiver
import dev.dawnofwar911.enhancedglance.widget.GlanceWidgetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Origami's NowPlayingProvider: the phone's own media session ("Track", "Artist"), with album art
 * on the 2-row Glance.
 *
 * Enhanced Glance: [MediaListener] follows the sessions behind media notifications from the app's
 * own listener and redraws the widget when the track or play state changes. A card with no
 * notification to open plays/pauses through [GlanceActionReceiver], as Origami's onClick does.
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
    }

    override suspend fun snapshot(env: Env): Snapshot = withContext(Dispatchers.Main) {
        mediaListener.update(GlanceNotifications.current())
        val target = getSmartspaceTarget(mediaListener)
        val info = mediaListener.tracking?.info
        phoneTitle = info?.title
        phoneArtist = info?.artist
        lastKey = "${info?.title}|${info?.artist}|${mediaListener.tracking?.isPlaying()}"
        Snapshot(listOfNotNull(target))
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

