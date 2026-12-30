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

package dev.dawnofwar911.enhancedglance

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.coroutines.coroutineContext

/**
 * Plays one settings timeline of [totalMs] on the frame clock: [onFrame] gets the milliseconds
 * since its first frame ([SettingsFrames.elapsedMs]) inside each frame's callback, so everything
 * drawn from that one value (slide, fade, shrink) moves together and a dropped frame just skips
 * ahead. The system's animator duration scale is honoured as every Android animation does (0 =
 * animations off ends it at once). The last call is always exactly [totalMs].
 */
internal suspend fun playSettingsTimeline(totalMs: Int, onFrame: (Float) -> Unit) {
    val scale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    var start = Long.MIN_VALUE
    var done = false
    while (!done) {
        withFrameNanos { now ->
            if (start == Long.MIN_VALUE) start = now
            val ms = SettingsFrames.elapsedMs(start, now, scale, totalMs)
            onFrame(ms)
            done = ms >= totalMs
        }
    }
}

/**
 * The settings' motion log (About › troubleshooting): when on, a small line at the top of the
 * pages shows a frame counter and the motion's state in every frame (phase, pages, ms into it,
 * gesture progress), and every frame of every transition and every back event goes to logcat
 * (tag [TAG], so it is in the shared debug report) with its uptime. A screen recording can then
 * be matched to the code frame by frame. Off by default; kept in the app's own preferences.
 */
internal object SettingsMotionDebug {
    const val TAG = "SettingsMotion"
    private const val PREFS = "settings_motion_debug"
    private const val KEY = "enabled"

    var enabled by mutableStateOf(false)
        private set

    /** The overlay's line: the motion's state in the current frame. */
    var line by mutableStateOf("idle")
        private set

    private var loaded = false

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        enabled = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)
    }

    fun set(context: Context, on: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply()
        loaded = true
        enabled = on
        line = "idle"
    }

    /** One frame of a transition (a no-op unless the log is on). */
    fun frame(phase: String, ms: Float, detail: String = "") {
        if (!enabled) return
        line = "$phase t=${ms.toInt()}ms${if (detail.isEmpty()) "" else " $detail"}"
        Log.d(TAG, "${SystemClock.uptimeMillis()} frame $line")
    }

    /** Something that happened once: a transition starting or ending, a back event. */
    fun event(text: String) {
        if (!enabled) return
        line = text
        Log.d(TAG, "${SystemClock.uptimeMillis()} $text")
    }

    /** The overlay: drawn over the pages, under the status bar, only while the log is on. */
    @Composable
    fun Overlay() {
        if (!enabled) return
        var frames by remember { mutableLongStateOf(0L) }
        LaunchedEffect(Unit) {
            while (true) withFrameNanos { frames++ }
        }
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars), contentAlignment = Alignment.TopCenter) {
            BasicText(
                text = "#$frames $line",
                style = TextStyle(color = Color.White, fontSize = 10.sp, fontFamily = FontFamily.Monospace),
                modifier = Modifier.background(Color(0xCC000000)).padding(horizontal = 4.dp, vertical = 1.dp),
            )
        }
    }
}
