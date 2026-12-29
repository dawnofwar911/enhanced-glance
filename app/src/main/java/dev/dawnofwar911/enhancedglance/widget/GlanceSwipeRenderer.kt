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

@file:Suppress("RestrictedApiAndroidX") // androidx.compose.remote creation API is LIBRARY_GROUP-restricted in alpha

package dev.dawnofwar911.enhancedglance.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Parcel
import android.text.format.DateFormat
import android.widget.RemoteViews
import androidx.compose.remote.core.RcProfiles
import androidx.compose.remote.core.RemoteContext
import androidx.compose.remote.core.operations.TouchExpression
import androidx.compose.remote.core.operations.Utils
import androidx.compose.remote.core.operations.layout.managers.ColumnLayout
import androidx.compose.remote.core.operations.layout.managers.RowLayout
import androidx.compose.remote.core.operations.layout.managers.TextLayout
import androidx.compose.remote.core.operations.layout.modifiers.ScrollModifierOperation
import androidx.compose.remote.core.operations.utilities.AnimatedFloatExpression.ADD
import androidx.compose.remote.core.operations.utilities.AnimatedFloatExpression.DIV
import androidx.compose.remote.core.operations.utilities.AnimatedFloatExpression.MAX
import androidx.compose.remote.core.operations.utilities.AnimatedFloatExpression.MIN
import androidx.compose.remote.core.operations.utilities.AnimatedFloatExpression.MUL
import androidx.compose.remote.core.operations.utilities.AnimatedFloatExpression.ROUND
import androidx.compose.remote.core.operations.utilities.AnimatedFloatExpression.SUB
import androidx.compose.remote.creation.RemoteComposeContext
import androidx.compose.remote.creation.RemoteComposeContextAndroid
import androidx.compose.remote.creation.RemoteComposeWriter
import androidx.compose.remote.creation.actions.HostAction
import androidx.compose.remote.creation.modifiers.ClipModifier
import androidx.compose.remote.creation.modifiers.RecordingModifier
import androidx.compose.remote.creation.modifiers.RectShape
import androidx.compose.remote.creation.modifiers.RoundedRectShape
import androidx.compose.remote.creation.modifiers.ScrollModifier
import androidx.compose.remote.creation.platform.AndroidxRcPlatformServices
import androidx.datastore.preferences.core.Preferences
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceBold
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import java.util.Date

/**
 * Enhanced Glance (swipe test): the ranked cards as a Remote Compose document
 * (RemoteViews(DrawInstructions), API 35+), drawn by the launcher's own copy of the system
 * Remote Compose player. The document is a strip of whole-widget pages, stacked up-down (the
 * default) or side by side ([GlancePrefs.swipeDirection]), that the pager ([PagerScroll], [Pager])
 * drags with the finger and settles on exactly one whole page, at most one page from where the
 * gesture started, entirely on the host side: no broadcast per swipe.
 *
 * Why up-down by default (docs/PLAN.md, "Swipe test"): the system player never asks its parent not
 * to intercept (android17 RemoteComposeView.onTouchEvent has no requestDisallowInterceptTouchEvent),
 * and a Launcher3 home screen (Origami included) takes any drag within 60 degrees of horizontal for
 * its own page scroll once it passes the touch slop (Workspace.determineScrollingStart), cancelling
 * the widget's gesture. Steeper drags are never taken by the workspace, and Launcher3 already stops
 * its drag layer (swipe up for apps, down for notifications) from taking them over a
 * DrawInstructions widget (LauncherAppWidgetHostView.isTaggedAsScrollable), so up-down paging gets
 * the whole gesture.
 *
 * What the platform offers (docs/PLAN.md, "Swipe test"): RemoteViews(DrawInstructions) and
 * DrawInstructions.Builder(List<byte[]>) are public since API 35. There is no
 * RemoteViews(DrawInstructions, fallback) constructor, and a sized RemoteViews can't mix XML and
 * DrawInstructions, so the fallback is decided here at runtime ([support]): this device's own
 * framework is the one the launcher draws with, so what it can play, the launcher can.
 *
 * The document is written with androidx.compose.remote:remote-creation-android (alpha), at
 * document API level 7 (protocol 1.1) with the widgets profile, as AOSP's widget demo (RcTicker)
 * does; Android 16 QPR2 plays up to level 8 and Android 17 up to 9 (CoreDocument.DOCUMENT_API_LEVEL).
 */
object GlanceSwipeRenderer {

    enum class Engine { REMOTE_COMPOSE, FALLBACK }

    class Support(val engine: Engine, val detail: String)

    /** The document version written here (RemoteComposeWriter apiLevel 7 = protocol 1.1). */
    const val DOCUMENT_API_LEVEL = 7

    /** [GlancePrefs.swipeDirection] values. */
    const val DIRECTION_VERTICAL = "vertical"
    const val DIRECTION_HORIZONTAL = "horizontal"

    /** Host action ids (RemoteViews.setOnClickPendingIntent ids inside the document). */
    private const val ACTION_OPEN = 0x4700
    private const val ACTION_BUTTON = 0x4800

    /** The last render that failed and fell back, for the diagnostic in settings. */
    @Volatile var lastError: String? = null
        private set

    @Volatile var lastEngine: Engine? = null
        private set

    /**
     * Whether this device can draw a DrawInstructions widget: API 35+, a system player that takes
     * document version [DOCUMENT_API_LEVEL] (DrawInstructions.getSupportedVersion()), and the
     * framework flag android.appwidget.flags.draw_data_parcel on (without it RemoteViews silently
     * drops the instructions when it is parcelled to the launcher, which is checked here with a
     * real parcel, using public API only).
     */
    fun support(): Support {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            return Support(Engine.FALLBACK, "API ${Build.VERSION.SDK_INT}: DrawInstructions needs API 35+")
        }
        val version = try {
            RemoteViews.DrawInstructions.getSupportedVersion()
        } catch (t: Throwable) {
            return Support(Engine.FALLBACK, "DrawInstructions.getSupportedVersion() failed: ${t.javaClass.simpleName}")
        }
        if (version < DOCUMENT_API_LEVEL) {
            return Support(Engine.FALLBACK, "system player takes document level $version, needs $DOCUMENT_API_LEVEL")
        }
        val parcels = try {
            parcelsInstructions()
        } catch (t: Throwable) {
            return Support(Engine.FALLBACK, "parcel check failed: ${t.javaClass.simpleName}")
        }
        if (!parcels) return Support(Engine.FALLBACK, "draw_data_parcel is off: instructions don't reach the launcher")
        return Support(Engine.REMOTE_COMPOSE, "system player document level $version (API ${Build.VERSION.SDK_INT})")
    }

    /** True when a RemoteViews(DrawInstructions) keeps its payload when parcelled (the flag is on). */
    private fun parcelsInstructions(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return false
        val payload = ByteArray(4096) { 0x2A }
        val views = RemoteViews(RemoteViews.DrawInstructions.Builder(listOf(payload)).build())
        val parcel = Parcel.obtain()
        return try {
            views.writeToParcel(parcel, 0)
            parcel.dataSize() > payload.size
        } finally {
            parcel.recycle()
        }
    }

    fun noteFallback(reason: String) {
        lastEngine = Engine.FALLBACK
        lastError = reason
    }

    /**
     * The swipe widget [widgetId] as a Remote Compose document. Throws if the document can't be
     * written; the caller then draws the normal widget instead ([noteFallback]).
     */
    fun build(
        context: Context,
        targets: List<SmartspaceTarget>,
        prefs: Preferences,
        options: Bundle?,
    ): RemoteViews {
        check(Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM)
        val metrics = context.resources.displayMetrics
        val density = metrics.density
        val fontScale = context.resources.configuration.fontScale
        // Portrait size: min width, max height (the launcher's own convention for these options).
        val widthDp = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)?.takeIf { it > 0 } ?: 300
        val heightDp = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)?.takeIf { it > 0 } ?: 60
        val bold = heightDp >= GlanceRenderer.BOLD_MIN_HEIGHT_DP
        val pages: List<SmartspaceTarget?> = targets.take(GlanceRenderer.MAX_PAGES).ifEmpty { listOf(null) }
        val colors = GlanceRenderer.colors(context, prefs[GlancePrefs.textColor])
        val plateOn = prefs[GlancePrefs.boldPlate]
        val plateColor = withAlpha(colors.plate, prefs[GlancePrefs.plateOpacity].coerceIn(0, 100) * 255 / 100)
        val dateText = dateText(context, prefs)
        val vertical = prefs[GlancePrefs.swipeDirection] != DIRECTION_HORIZONTAL

        fun dp(v: Float) = v * density
        fun sp(v: Float) = v * density * fontScale

        val widthPx = widthDp * density
        val heightPx = heightDp * density
        val doc = RemoteComposeContextAndroid(
            widthPx.toInt(),
            heightPx.toInt(),
            "Enhanced Glance",
            DOCUMENT_API_LEVEL,
            RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_WIDGETS,
            AndroidxRcPlatformServices(),
        ) {
            // The pager's variables and expressions sit at the top of the document, ahead of the
            // layout, so the player keeps them up to date every frame (Pager).
            val pager = if (pages.size > 1) Pager.write(this, pages.size, if (vertical) heightPx else widthPx) else null
            root {
                val radius = dp(24f)
                val outer = if (plateOn) {
                    Modifier.fillMaxSize().clip(RoundedRectShape(radius, radius, radius, radius)).background(plateColor)
                } else {
                    Modifier.fillMaxSize()
                }
                box(outer) {
                    // The strip fills the whole widget, so a drag that starts anywhere on it pages.
                    var stripModifier = Modifier.fillMaxSize().then(ClipModifier(RectShape(0f, 0f, 0f, 0f)))
                    if (pager != null) stripModifier = stripModifier.then(PagerScroll(pager, vertical))
                    val content: RemoteComposeContext.() -> Unit = {
                        pages.forEachIndexed { index, target ->
                            glancePage(context, target, index, pages.size, vertical, bold, colors, dateText, ::dp, ::sp)
                        }
                    }
                    if (vertical) {
                        column(stripModifier, ColumnLayout.START, ColumnLayout.TOP, content)
                    } else {
                        row(stripModifier, RowLayout.START, RowLayout.CENTER, content)
                    }
                }
            }
        }
        val bytes = doc.writer.encodeToByteArray()
        val views = RemoteViews(RemoteViews.DrawInstructions.Builder(listOf(bytes)).build())
        pages.forEachIndexed { index, target ->
            GlanceRenderer.openIntent(context, target)?.let { views.setOnClickPendingIntent(ACTION_OPEN + index, it) }
            if (target != null) {
                target.glanceButtons.take(2).forEachIndexed { b, _ ->
                    views.setOnClickPendingIntent(ACTION_BUTTON + index * 2 + b, GlanceActionReceiver.buttonPending(context, target, b))
                }
            }
        }
        lastEngine = Engine.REMOTE_COMPOSE
        lastError = null
        return views
    }

    /** One full-width page: the card's text, its buttons, and the dots with its own lit. */
    private fun RemoteComposeContext.glancePage(
        context: Context,
        target: SmartspaceTarget?,
        index: Int,
        count: Int,
        vertical: Boolean,
        bold: Boolean,
        colors: GlanceRenderer.Colors,
        dateText: String,
        dp: (Float) -> Float,
        sp: (Float) -> Float,
    ) {
        val pad = dp(16f)
        // Every page is exactly the pager's page size: fillParentMaxWidth / fillParentMaxHeight
        // resolve to the scrolling strip's viewport (LayoutManager, mViewportWidth /
        // mViewportHeight), so page k starts at k x that size, which is where the pager stops. A
        // lone page (no scroll) just fills the widget.
        val size = when {
            count <= 1 -> Modifier.fillMaxSize()
            vertical -> Modifier.fillMaxWidth().fillParentMaxHeight()
            else -> Modifier.fillParentMaxWidth().fillMaxHeight()
        }
        val modifier = size
            .padding(pad, 0f, pad, 0f)
            .onClick(HostAction(ACTION_OPEN + index))
        column(modifier, ColumnLayout.START, ColumnLayout.CENTER) {
            val isDate = GlanceRenderer.isDateCard(target)
            if (isDate) {
                val temp = target?.headerAction?.subtitle?.toString()?.takeIf { it.isNotEmpty() }
                glanceLine(dateText, colors.primary, if (bold) sp(30f) else sp(16f), 1)
                temp?.let { glanceLine(it, colors.primary, sp(14f), 1) }
            } else if (bold) {
                val content = GlanceBold.contentOf(context, target!!)
                val eyebrow = listOfNotNull(content.eyebrow, content.sample).joinToString(GlanceBold.SEPARATOR).ifEmpty { null }
                eyebrow?.let { glanceLine(it, colors.accent, sp(13f), 1) }
                glanceLine(content.headline.toString(), colors.primary, sp(22f), content.headlineMaxLines.coerceIn(1, 2))
                content.support?.toString()?.takeIf { it.isNotEmpty() }?.let { glanceLine(it, colors.secondary, sp(14f), 1) }
                glanceButtons(target, index, colors, dp, sp)
            } else {
                val header = target!!.headerAction
                val title = header?.title?.toString()?.takeIf { it.isNotEmpty() } ?: header?.subtitle?.toString().orEmpty()
                val hasTitle = !header?.title.isNullOrEmpty()
                val subtitle = header?.subtitle?.toString()?.takeIf { it.isNotEmpty() && hasTitle }
                glanceLine(title, colors.primary, sp(16f), 1)
                subtitle?.let { glanceLine(it, colors.secondary, sp(14f), 1) }
            }
            if (count > 1) glancePips(index, count, colors.primary, dp)
        }
    }

    private fun RemoteComposeContext.glanceLine(text: String, color: Int, size: Float, maxLines: Int) {
        text(
            text,
            Modifier.fillMaxWidth(),
            color = color,
            fontSize = size,
            overflow = TextLayout.OVERFLOW_ELLIPSIS,
            maxLines = maxLines,
        )
    }

    private fun RemoteComposeContext.glanceButtons(
        target: SmartspaceTarget,
        index: Int,
        colors: GlanceRenderer.Colors,
        dp: (Float) -> Float,
        sp: (Float) -> Float,
    ) {
        val buttons = target.glanceButtons.take(2)
        if (buttons.isEmpty()) return
        val r = dp(16f)
        row(Modifier.padding(0f, dp(6f), 0f, 0f).spacedBy(dp(8f)), RowLayout.START, RowLayout.CENTER) {
            buttons.forEachIndexed { b, button ->
                box(
                    Modifier.clip(RoundedRectShape(r, r, r, r))
                        .background(withAlpha(colors.primary, 0x33))
                        .padding(dp(12f), dp(6f), dp(12f), dp(6f))
                        .onClick(HostAction(ACTION_BUTTON + index * 2 + b)),
                ) {
                    text(button.label.toString(), color = colors.primary, fontSize = sp(13f), maxLines = 1)
                }
            }
        }
    }

    private fun RemoteComposeContext.glancePips(index: Int, count: Int, color: Int, dp: (Float) -> Float) {
        val size = dp(6f)
        row(Modifier.padding(0f, dp(6f), 0f, 0f).spacedBy(dp(5f)), RowLayout.START, RowLayout.CENTER) {
            repeat(count) { i ->
                box(
                    Modifier.size(size)
                        .clip(RoundedRectShape(size / 2, size / 2, size / 2, size / 2))
                        .background(if (i == index) color else withAlpha(color, 90)),
                )
            }
        }
    }

    /**
     * The pager's state, written at the top of the document (before the layout) so the player
     * re-evaluates the expressions every frame:
     *
     * - [position]: the scroll position in pixels along the paging axis, written by the pager's
     *   own TouchExpression ([PagerScroll]) and read by the strip's scroll modifier.
     * - [scrollMax]: loaded by the scroll modifier at every layout with how far the strip scrolls,
     *   min(last page's offset, content - viewport) = (pages - 1) x page size, since every page is
     *   exactly the viewport's size (ScrollModifierOperation.layout, android17-release).
     * - [page]: one page's size, scrollMax / (pages - 1), so the stops below are exactly the
     *   pages' offsets however big the launcher makes the widget.
     * - [lo], [hi]: the window the gesture may settle in: the page nearest the position, one
     *   page either side, inside 0..scrollMax. Both are whole multiples of [page].
     * - [notchMax]: lo + 2 pages, so STOP_NOTCHES_EVEN over 2 notches steps exactly one page.
     *
     * When a page changes (android17 TouchExpression.touchUp / getStopPosition, the system player's
     * own rule, which a document can't replace): on release the player projects the finger's
     * velocity half a second ahead (target = position + velocity / 2) and stops on the page nearest
     * that, inside the window. So a drag held still at release changes page past half a page, and a
     * drag still moving changes page much sooner: past a quarter of a page when the finger still
     * moves at half a page a second (about 170 px/s on a 2-row widget paging up-down), and a flick
     * changes page from a few pixels. The window keeps any fling to one page.
     *
     * Why not the scroll modifier's own STOP_NOTCHES_SINGLE_EVEN touch (the first version): in the
     * android17 player (TouchExpression, android17-release) that mode bounds each stop to the
     * position at touch-down plus or minus one page, not to a page, so a swipe that starts while
     * the previous one is still settling ends part-way and keeps that offset; its default easing
     * (max velocity 7, acceleration 5, time = |distance| / 14 capped at 2 s) crawls for up to two
     * seconds; and ScrollModifierOperation.onTouchCancel never ends its TouchExpression, so a
     * gesture the launcher takes over (ACTION_CANCEL) leaves the strip wherever the finger was.
     * Here every stop is lo + k x page (a whole page), the window keeps a fling to one page, the
     * easing is fast, and the touch sits on the strip itself, where Component.onTouchCancel ends it
     * with touchUp, so a cancelled gesture settles on a page too.
     */
    private class Pager(
        val position: Float,
        val scrollMax: Float,
        val lo: Float,
        val hi: Float,
        val notchMax: Float,
        val easing: FloatArray,
    ) {
        companion object {
            fun write(doc: RemoteComposeContext, pages: Int, pagePx: Float): Pager {
                val position = doc.reserveFloatVariable()
                val scrollMax = doc.reserveFloatVariable()
                val page = doc.floatExpression(scrollMax, (pages - 1).toFloat(), DIV, 1f, MAX)
                val nearest = doc.floatExpression(position, page, DIV, ROUND)
                val lo = doc.floatExpression(nearest, 1f, SUB, page, MUL, 0f, MAX)
                val hi = doc.floatExpression(nearest, 1f, ADD, page, MUL, scrollMax, MIN)
                val notchMax = doc.floatExpression(lo, page, 2f, MUL, ADD)
                // TouchExpression easing spec {0, max time, max acceleration, max velocity}, in
                // pixels: a whole page settles in about 0.3 s (time = maxTime x distance / (2 x maxV)).
                val p = pagePx.coerceAtLeast(100f)
                val easing = floatArrayOf(0f, 2.4f, 40f * p, 4f * p)
                return Pager(position, scrollMax, lo, hi, notchMax, easing)
            }
        }
    }

    /**
     * The strip's scroll (up-down when [vertical], else sideways) and the pager's touch.
     *
     * The scroll modifier (what RemoteComposeWriter.addModifierScroll writes) only draws the strip
     * at [Pager.position]: its own TouchExpression is a placeholder on a scratch variable, there
     * because the modifier only applies its position when it has one. The pager's real
     * TouchExpression follows it, on the strip itself, which fills the widget, so a drag that
     * starts anywhere on the widget pages. It moves [Pager.position] exactly with the finger from
     * the first move event (the player applies no touch slop to a TouchExpression; only a tap
     * waits for the system touch slop before it stops counting as a click) and, on release or
     * cancel, settles it with STOP_NOTCHES_EVEN on exactly one whole page inside
     * [Pager.lo]..[Pager.hi].
     */
    private class PagerScroll(private val pager: Pager, private val vertical: Boolean) : RecordingModifier.Element {
        override fun write(writer: RemoteComposeWriter) {
            val axis = if (vertical) RemoteContext.FLOAT_TOUCH_POS_Y else RemoteContext.FLOAT_TOUCH_POS_X
            val drag = floatArrayOf(axis, -1f, MUL)
            val scratch = writer.reserveFloatVariable()
            val unusedNotchMax = writer.reserveFloatVariable()
            val direction = if (vertical) ScrollModifier.VERTICAL else ScrollModifier.HORIZONTAL
            ScrollModifierOperation.apply(writer.buffer.buffer, direction, pager.position, pager.scrollMax, unusedNotchMax)
            writer.buffer.addTouchExpression(
                Utils.idFromNan(scratch),
                0f,
                0f,
                1f,
                0f,
                0,
                drag,
                TouchExpression.STOP_GENTLY,
                null,
                null,
            )
            writer.buffer.addContainerEnd()
            writer.buffer.addTouchExpression(
                Utils.idFromNan(pager.position),
                0f,
                pager.lo,
                pager.hi,
                0f,
                3,
                drag,
                TouchExpression.STOP_NOTCHES_EVEN,
                floatArrayOf(2f, pager.notchMax),
                pager.easing,
            )
        }
    }

    /** The date as the TextClock would show it now (the document can't tick; it's redrawn at [nextChange]). */
    private fun dateText(context: Context, prefs: Preferences): String {
        val now = System.currentTimeMillis()
        val (p12, p24) = GlanceRenderer.dateFormats(context, prefs, now)
        val h24 = when (prefs[GlancePrefs.timeFormat]) {
            "12_hour_format" -> false
            "24_hour_format" -> true
            else -> DateFormat.is24HourFormat(context)
        }
        return DateFormat.format(if (h24) p24 else p12, Date(now)).toString()
    }

    /** When the swipe widget's static date next changes: the next minute with the time shown, else midnight. */
    fun nextChange(prefs: Preferences, now: Long): Long {
        if (prefs[GlancePrefs.showTime]) return now - now % 60_000L + 60_000L + 50
        val midnight = java.util.Calendar.getInstance().apply {
            timeInMillis = now
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
            add(java.util.Calendar.DAY_OF_MONTH, 1)
        }
        return midnight.timeInMillis + 50
    }

    private fun withAlpha(color: Int, alpha: Int) = (color and 0x00FFFFFF) or (alpha shl 24)
}
