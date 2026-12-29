/*
 * Copyright (c) 2026 dawnofwar911 (Origami / Enhanced Glance)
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

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import androidx.annotation.VisibleForTesting
import androidx.core.graphics.ColorUtils
import java.util.WeakHashMap
import kotlin.math.max
import kotlin.math.min

/**
 * Keeps full-colour crests and logos readable in the 2-row Glance: Origami's GlanceCrestContrast
 * (lawnchair/src/app/lawnchair/smartspace/glance/GlanceCrestContrast.kt, Origami main 35d9f4f,
 * used by GlanceBoldView.styleVisual for VisualStyle.PLAIN), ported rule for rule.
 *
 * A navy crest (Tottenham's) almost disappears over a dark wallpaper. Each crest is sampled once
 * (24 x 24): if fewer than [MIN_READABLE_SHARE] of its opaque pixels reach a [MIN_RATIO]
 * contrast ratio against the backdrop the Glance text is chosen for (light text = dark backdrop),
 * it gets a soft disc behind it - near-white (#EBFFFFFF) over dark wallpapers, near-black
 * (#D91C1C1E) over light ones (drawable/glance_crest_disc_light / _dark) - with the crest inset
 * [PAD_FRACTION] of the visual's size inside it. Crests that already stand out (Brighton's blue
 * and white) are left as they are.
 */
object GlanceCrestContrast {

    private const val SAMPLE = 24
    private const val MIN_RATIO = 3f
    private const val MIN_READABLE_SHARE = 0.4f
    private const val DARK_BACKDROP_LUMINANCE = 0.03
    private const val LIGHT_BACKDROP_LUMINANCE = 0.8

    /** Inset of the crest inside its disc, as a share of the visual's size. */
    const val PAD_FRACTION = 0.13f

    // Per icon: share of opaque pixels readable on a dark / a light backdrop (empty: unreadable icon).
    private val cache = WeakHashMap<Icon, FloatArray>()

    /** Whether [icon] needs a disc behind it over a dark ([darkBackdrop]) or light backdrop. */
    fun needsBacking(context: Context, icon: Icon?, darkBackdrop: Boolean): Boolean {
        icon ?: return false
        val shares = synchronized(cache) { cache[icon] } ?: run {
            val drawable = runCatching { icon.loadDrawable(context) }.getOrNull()
            (drawable?.let { sample(it) } ?: FloatArray(0)).also { synchronized(cache) { cache[icon] = it } }
        }
        return needsBacking(shares, darkBackdrop)
    }

    @VisibleForTesting
    internal fun needsBacking(shares: FloatArray, darkBackdrop: Boolean): Boolean =
        shares.size == 2 && shares[if (darkBackdrop) 0 else 1] < MIN_READABLE_SHARE

    /** Origami's sample: draw at 24 x 24, count the opaque pixels readable on each backdrop. */
    private fun sample(d: Drawable): FloatArray? = runCatching {
        val bmp = Bitmap.createBitmap(SAMPLE, SAMPLE, Bitmap.Config.ARGB_8888)
        val old = d.copyBounds()
        d.setBounds(0, 0, SAMPLE, SAMPLE)
        d.draw(Canvas(bmp))
        d.bounds = old
        val px = IntArray(SAMPLE * SAMPLE)
        bmp.getPixels(px, 0, SAMPLE, 0, 0, SAMPLE, SAMPLE)
        bmp.recycle()
        shares(px.map { c -> Color.alpha(c) to ColorUtils.calculateLuminance(c or (0xFF shl 24)) })
    }.getOrNull()

    /** From (alpha, luminance) per pixel: the share readable on a dark and on a light backdrop. */
    @VisibleForTesting
    internal fun shares(pixels: List<Pair<Int, Double>>): FloatArray? {
        var opaque = 0
        var onDark = 0
        var onLight = 0
        for ((alpha, l) in pixels) {
            if (alpha < 128) continue
            opaque++
            if (ratio(l, DARK_BACKDROP_LUMINANCE) >= MIN_RATIO) onDark++
            if (ratio(l, LIGHT_BACKDROP_LUMINANCE) >= MIN_RATIO) onLight++
        }
        return if (opaque == 0) null else floatArrayOf(onDark / opaque.toFloat(), onLight / opaque.toFloat())
    }

    private fun ratio(a: Double, b: Double): Float =
        ((max(a, b) + 0.05) / (min(a, b) + 0.05)).toFloat()
}
