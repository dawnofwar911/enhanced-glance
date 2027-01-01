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

package dev.dawnofwar911.enhancedglance.launcher

import android.content.Context
import dev.dawnofwar911.enhancedglance.widget.GlanceButtonActivity
import android.graphics.drawable.Icon
import android.os.Bundle
import dev.dawnofwar911.core.protocol.GlanceBundles as CoreGlanceBundles
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceBold
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceButton
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceSubtitle
import android.graphics.Paint
import android.graphics.Typeface
import android.util.TypedValue
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceTimers
import java.util.Locale
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceAction
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import dev.dawnofwar911.enhancedglance.smartspace.model.fittableSubtitle

/**
 * Launcher mode, native API: the cards as plain Bundles, field for field Origami's
 * SmartspaceTarget / SmartspaceAction / GlanceBold.Info / GlanceButton, so a launcher needs none
 * of this app's classes. The schema is docs/LAUNCHER_API.md; keys are only ever added.
 * The additive header keys (titleFormat, countdownEndsAt, emphasis) alias origami-core's
 * GlanceBundles (v0.1.2), so launchers read the same constants.
 */
object GlanceBundles {
    /**
     * The launcher API version this app speaks (origami-core LauncherApi.VERSION): 2 adds
     * setHostSpace and the glance-wide payload ("wide", GlanceWideBundles); v1 is unchanged.
     */
    const val API_VERSION = dev.dawnofwar911.core.protocol.LauncherApi.VERSION

    // Feed
    const val KEY_VERSION = "version"
    const val KEY_GENERATION = "generation"
    const val KEY_TARGETS = "targets"

    // Target
    const val KEY_ID = "id"
    const val KEY_SCORE = "score"
    /** v1 final: the card's place in the app's order (0 = front). The order is authoritative. */
    const val KEY_RANK = "rank"
    const val KEY_FEATURE_TYPE = "featureType"
    const val KEY_HEADER_ACTION = "headerAction"
    const val KEY_BASE_ACTION = "baseAction"
    const val KEY_BOLD = "bold"
    const val KEY_BUTTONS = "glanceButtons"

    // Action
    const val KEY_ICON = "icon"
    const val KEY_TITLE = "title"
    const val KEY_SUBTITLE = "subtitle"
    const val KEY_CONTENT_DESCRIPTION = "contentDescription"
    const val KEY_PENDING_INTENT = "pendingIntent"
    /**
     * Header action (additive, 2026-12-29): the title with the time left as "%s" (a
     * java.util.Formatter / Chronometer format, literal "%" doubled), sent with
     * [KEY_COUNTDOWN_ENDS_AT] while a timer runs, so a 1-row card can tick the title itself.
     */
    const val KEY_TITLE_FORMAT = CoreGlanceBundles.KEY_TITLE_FORMAT

    /**
     * Header action (additive, 2026-12-29): ArrayList<String> of substrings of the title,
     * subtitle or bold support to emphasise (the F1 card's followed drivers in its top 3 or
     * podium, "NOR"). The CharSequences also carry them as bold StyleSpans; this key is for a
     * launcher that draws plain text. Absent when there is nothing to emphasise.
     */
    const val KEY_EMPHASIS = CoreGlanceBundles.KEY_EMPHASIS

    /** SmartspaceAction.extras key a source fills for [KEY_EMPHASIS]. */
    const val EXTRA_EMPHASIS = "dev.dawnofwar911.enhancedglance.EMPHASIS"

    /**
     * Action (additive, 2026-12-31): ArrayList<Bundle> of the subtitle's parts, in order, each
     * [KEY_PART_TEXT] (String), [KEY_PART_SHORT] (String?, a shorter way to say it) and
     * [KEY_PART_PRIORITY] (int, higher is kept longer), so a launcher can fit the subtitle to its
     * own width by dropping or shortening whole parts (GlanceSubtitle.fit). Absent when the
     * subtitle has no parts; [KEY_SUBTITLE] is then the subtitle as ever. Not in origami-core yet.
     */
    const val KEY_SUBTITLE_PARTS = "subtitleParts"

    /** Bold (additive, 2026-12-31): [KEY_SUPPORT] as parts, the same shape as [KEY_SUBTITLE_PARTS]. */
    const val KEY_SUPPORT_PARTS = "supportParts"

    // A part of KEY_SUBTITLE_PARTS / KEY_SUPPORT_PARTS
    const val KEY_PART_TEXT = "text"
    const val KEY_PART_SHORT = "short"
    const val KEY_PART_PRIORITY = "priority"

    /**
     * While a card has parts, [KEY_SUBTITLE] / [KEY_SUPPORT] carry them already fitted for a narrow
     * Glance (a launcher that ignores the parts still gets no "…"): the narrowest surface the
     * launcher sent with setHostSpace, else [FALLBACK_WIDTH_DP], less [FALLBACK_PADDING_DP], at
     * [FALLBACK_TEXT_SP] (Origami's 2-row support is 16sp), with a 2-row title's rest in front.
     */
    const val FALLBACK_WIDTH_DP = 320f
    const val FALLBACK_PADDING_DP = 32f
    const val FALLBACK_VISUALS_DP = 80f
    const val FALLBACK_TEXT_SP = 18f
    private const val FALLBACK_SLACK = 0.92f

    // Bold
    const val KEY_EYEBROW = "eyebrow"
    const val KEY_HEADLINE = "headline"
    const val KEY_SUPPORT = "support"
    const val KEY_PROGRESS = "progress"
    const val KEY_VISUALS = "visuals"
    const val KEY_VISUAL_STYLE = "visualStyle"
    const val KEY_NUMERIC = "numeric"
    const val KEY_COUNTDOWN_ENDS_AT = CoreGlanceBundles.KEY_COUNTDOWN_ENDS_AT
    const val KEY_PROGRESS_START_AT = "progressStartAt"
    const val KEY_PROGRESS_END_AT = "progressEndAt"

    // Button
    const val KEY_LABEL = "label"
    const val KEY_URL = "url"
    const val KEY_CONFIRM = "confirm"
    const val KEY_HOUSE = "house"

    /**
     * Button (additive, 2027-01-01): true on the one button to press, a ringing phone timer's
     * Stop, which a launcher may draw with more weight (filled instead of tonal). Absent = false.
     */
    const val KEY_PRIMARY = "primary"

    /**
     * Button (additive, 2027-01-01): what a phone timer's button does, "stop" | "pause" |
     * "resume" | "cancel" | "reset" | "add_time" | "restart" | "other" (TimerActions.Role), for a
     * launcher's icon or accessibility text. Absent on every other button. Pressed like any other
     * button (performAction with its id, or its pendingIntent).
     */
    const val KEY_ROLE = "role"
    // Button "id" (v1 final) reuses KEY_ID.

    /**
     * Legacy (pre-final v1) performAction id for a card's button by index: "button:0", "button:1".
     * Still accepted; v1 final clients pass the button's own "id" instead.
     */
    const val ACTION_BUTTON_PREFIX = "button:"

    /** Every button id starts with this, so it never collides with a header/base action id. */
    const val BUTTON_ID_PREFIX = "button."

    /**
     * The cards for a launcher. With [space] (the caller's last setHostSpace, launcher API v2) the
     * feed also carries the glance-wide payload for it (GlanceWideBundles.addWide).
     */
    fun feed(
        context: Context,
        targets: List<SmartspaceTarget>,
        generation: Long,
        space: GlanceWideWire.HostSpace? = null,
    ): Bundle = Bundle().apply {
        putInt(KEY_VERSION, API_VERSION)
        putLong(KEY_GENERATION, generation)
        // The app's order is authoritative. Scores are made non-increasing down the list, so a
        // launcher whose pager (stable-)sorts by score still shows exactly this order.
        var ceiling = Float.POSITIVE_INFINITY
        val fitter = Fitter.of(context, space)
        val bundles = targets.mapIndexed { rank, t ->
            val score = if (t.score.isNaN()) ceiling else minOf(t.score, ceiling)
            if (!score.isInfinite()) ceiling = score
            target(context, t, rank, if (score.isInfinite()) 0f else score, fitter)
        }
        putParcelableArrayList(KEY_TARGETS, ArrayList(bundles))
        GlanceWideBundles.addWide(context, this, targets, space)
    }

    /**
     * The stable ids of a card's buttons, in order: unique within the card, the same on every
     * render while the card shows the same buttons. Posted cards: "button.action1"/"button.action2";
     * Cast: "button.cast.play|pause|next"; Home Assistant: "button.ha.<service>"; the phone's own
     * media session: "button.media.play|pause|next"; a phone timer: "button.timer.stop|pause|...".
     */
    /** The button of [target] whose stable id ([buttonIds]) is [buttonId], or null when it is gone. */
    fun findButton(target: SmartspaceTarget, buttonId: String): GlanceButton? =
        target.glanceButtons.getOrNull(buttonIds(target.glanceButtons).indexOf(buttonId))

    fun buttonIds(buttons: List<GlanceButton>): List<String> {
        val seen = HashSet<String>()
        return buttons.mapIndexed { i, b ->
            val base = BUTTON_ID_PREFIX + when {
                b.timer != null -> "timer." + b.timer.role.name.lowercase(Locale.ROOT)
                b.media != null -> "media." + b.media.command.name.lowercase(Locale.ROOT)
                b.cast != null -> "cast." + b.cast.command.name.lowercase(Locale.ROOT)
                b.homeAssistant != null -> "ha." + b.homeAssistant.service
                else -> "action${i + 1}"
            }
            var id = base
            var n = 2
            while (!seen.add(id)) id = "$base.${n++}"
            id
        }
    }

    /**
     * The conservative fit for [KEY_SUBTITLE] / [KEY_SUPPORT] while a card has parts (see
     * [FALLBACK_WIDTH_DP]): [roomPx] wide, measured with [paint].
     */
    internal class Fitter(private val roomPx: Float, private val visualsPx: Float, private val paint: Paint) {
        fun fit(parts: List<GlanceSubtitle.Part>, lead: String?, visuals: Boolean): String =
            GlanceSubtitle.fitAfter(parts, roomPx - (if (visuals) visualsPx else 0f), { paint.measureText(it) }, lead)

        companion object {
            fun of(context: Context, space: GlanceWideWire.HostSpace?): Fitter {
                val metrics = context.resources.displayMetrics
                val width = space?.surfaces?.map { it.widthDp }?.filter { it >= 1f }?.minOrNull() ?: FALLBACK_WIDTH_DP
                val fontScale = space?.surfaces?.map { it.fontScale }?.filter { it > 0f }?.maxOrNull()
                val textPx = if (fontScale != null) {
                    FALLBACK_TEXT_SP * fontScale * metrics.density
                } else {
                    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, FALLBACK_TEXT_SP, metrics)
                }
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    textSize = textPx
                    typeface = Typeface.create("sans-serif", Typeface.NORMAL)
                }
                val room = (width - FALLBACK_PADDING_DP).coerceAtLeast(48f) * metrics.density * FALLBACK_SLACK
                return Fitter(room, FALLBACK_VISUALS_DP * metrics.density, paint)
            }
        }
    }

    /** A 2-row card's title rest ("Snow from Fri 3 am" of "Yellow warning · Snow from Fri 3 am"), as GlanceBold.contentOf splits it. */
    internal fun titleRest(t: SmartspaceTarget): String? {
        if (t.bold?.headline != null || t.bold?.support != null) return null
        val title = t.headerAction?.title?.toString().orEmpty()
        val cut = title.indexOf(GlanceBold.SEPARATOR)
        return if (cut > 0) title.substring(cut + GlanceBold.SEPARATOR.length).takeIf { it.isNotBlank() } else null
    }

    private fun parts(parts: List<GlanceSubtitle.Part>): ArrayList<Bundle> = ArrayList(
        parts.map { p ->
            Bundle().apply {
                putString(KEY_PART_TEXT, p.text)
                p.short?.let { putString(KEY_PART_SHORT, it) }
                putInt(KEY_PART_PRIORITY, p.priority)
            }
        },
    )

    private fun target(context: Context, t: SmartspaceTarget, rank: Int, score: Float, fitter: Fitter? = null): Bundle = Bundle().apply {
        putString(KEY_ID, t.id)
        putInt(KEY_RANK, rank)
        putFloat(KEY_SCORE, score)
        putString(KEY_FEATURE_TYPE, t.featureType.name)
        t.headerAction?.let { putBundle(KEY_HEADER_ACTION, action(context, t, it, fitter)) }
        t.baseAction?.let { putBundle(KEY_BASE_ACTION, action(context, t, it, fitter)) }
        t.bold?.let { putBundle(KEY_BOLD, bold(it, fitter)) }
        if (t.glanceButtons.isNotEmpty()) {
            val ids = buttonIds(t.glanceButtons)
            putParcelableArrayList(
                KEY_BUTTONS,
                ArrayList(
                    t.glanceButtons.mapIndexed { i, b ->
                        Bundle().apply {
                            putString(KEY_ID, ids[i])
                            putString(KEY_LABEL, b.label)
                            putString(KEY_URL, b.url)
                            putBoolean(KEY_CONFIRM, b.confirm)
                            // A Now Playing play/pause/next (the phone's session, Cast or Home
                            // Assistant): no url, pressed inside Enhanced Glance
                            putBoolean(KEY_HOUSE, b.media != null || b.cast != null || b.homeAssistant != null || b.timer != null)
                            // A phone timer's Stop / Pause / Resume / Cancel: the clock app's own action
                            if (b.primary) putBoolean(KEY_PRIMARY, true)
                            b.timer?.let { putString(KEY_ROLE, it.role.name.lowercase(Locale.ROOT)) }
                            // Opens Enhanced Glance's own confirm (when asked for) and presses it
                            putParcelable(KEY_PENDING_INTENT, GlanceButtonActivity.pending(context, t.id, ids[i]))
                        }
                    },
                ),
            )
        }
    }

    private fun action(context: Context, t: SmartspaceTarget, a: SmartspaceAction, fitter: Fitter?): Bundle = Bundle().apply {
        putString(KEY_ID, a.id)
        a.icon?.let { putParcelable(KEY_ICON, it) }
        putCharSequence(KEY_TITLE, a.title)
        val subtitleParts = a.fittableSubtitle
        if (subtitleParts != null && a.title.isNotEmpty()) {
            // Fitted for a narrow Glance, with the parts for a launcher that fits them itself
            val fitted = fitter?.fit(subtitleParts, titleRest(t).takeIf { a === t.headerAction }, !t.bold?.visuals.isNullOrEmpty())
                ?: GlanceSubtitle.join(subtitleParts)
            if (fitted.isNotEmpty()) putCharSequence(KEY_SUBTITLE, fitted)
            putParcelableArrayList(KEY_SUBTITLE_PARTS, parts(subtitleParts))
        } else {
            a.subtitle?.let { putCharSequence(KEY_SUBTITLE, it) }
        }
        a.contentDescription?.let { putCharSequence(KEY_CONTENT_DESCRIPTION, it) }
        LauncherIntents.pendingFor(context, t, a)?.let { putParcelable(KEY_PENDING_INTENT, it) }
        // A running timer: the title's countdown format and when it ends, so a 1-row card ticks
        if (a === t.headerAction) {
            a.extras?.getStringArrayList(EXTRA_EMPHASIS)?.takeIf { it.isNotEmpty() }?.let { putStringArrayList(KEY_EMPHASIS, ArrayList(it)) }
            headerCountdown(
                format = a.extras?.getString(GlanceTimers.EXTRA_TITLE_FORMAT),
                extrasEndsAt = a.extras?.getLong(GlanceTimers.EXTRA_ENDS_AT, -1L) ?: -1L,
                boldEndsAt = t.bold?.countdownEndsAt,
                now = System.currentTimeMillis(),
            )?.let { (format, endsAt) ->
                putString(KEY_TITLE_FORMAT, format)
                putLong(KEY_COUNTDOWN_ENDS_AT, endsAt)
            }
        }
    }

    /**
     * The header's [KEY_TITLE_FORMAT] and [KEY_COUNTDOWN_ENDS_AT], or null when the card has no
     * running countdown. [format] is the header's GlanceTimers.EXTRA_TITLE_FORMAT; the end comes
     * from its GlanceTimers.EXTRA_ENDS_AT ([extrasEndsAt], -1 when absent or paused), else the
     * bold countdown. Nothing is sent once the end has passed or when the format has no single "%s".
     */
    fun headerCountdown(format: String?, extrasEndsAt: Long, boldEndsAt: Long?, now: Long): Pair<String, Long>? {
        if (format.isNullOrEmpty() || !isCountdownFormat(format)) return null
        val endsAt = extrasEndsAt.takeIf { it > 0 } ?: boldEndsAt?.takeIf { it > 0 } ?: return null
        if (endsAt <= now) return null
        return format to endsAt
    }

    /** Exactly one "%s" and every other "%" doubled, so String.format(format, time) is safe. */
    fun isCountdownFormat(format: String): Boolean {
        var placeholders = 0
        var i = 0
        while (i < format.length) {
            if (format[i] == '%') {
                when (format.getOrNull(i + 1)) {
                    '%' -> Unit
                    's' -> placeholders++
                    else -> return false
                }
                i += 2
            } else {
                i++
            }
        }
        return placeholders == 1
    }

    /** What a 1-row card shows for [format] with [remainingMs] left: "Timer · 4:32 left". */
    fun countdownTitle(format: String, remainingMs: Long): String =
        String.format(java.util.Locale.ROOT, format, GlanceTimers.formatRemaining(remainingMs.coerceAtLeast(0L)))

    private fun bold(b: GlanceBold.Info, fitter: Fitter?): Bundle = Bundle().apply {
        b.eyebrow?.let { putCharSequence(KEY_EYEBROW, it) }
        b.headline?.let { putCharSequence(KEY_HEADLINE, it) }
        val supportParts = GlanceSubtitle.partsFor(b.support, b.supportParts)
        if (supportParts != null) {
            val fitted = fitter?.fit(supportParts, null, b.visuals.isNotEmpty()) ?: GlanceSubtitle.join(supportParts)
            if (fitted.isNotEmpty()) putCharSequence(KEY_SUPPORT, fitted)
            putParcelableArrayList(KEY_SUPPORT_PARTS, parts(supportParts))
        } else {
            b.support?.let { putCharSequence(KEY_SUPPORT, it) }
        }
        b.progress?.let { putFloat(KEY_PROGRESS, it) }
        if (b.visuals.isNotEmpty()) putParcelableArrayList(KEY_VISUALS, ArrayList<Icon>(b.visuals))
        putString(KEY_VISUAL_STYLE, b.visualStyle.name)
        putBoolean(KEY_NUMERIC, b.numeric)
        b.countdownEndsAt?.let { putLong(KEY_COUNTDOWN_ENDS_AT, it) }
        b.progressStartAt?.let { putLong(KEY_PROGRESS_START_AT, it) }
        b.progressEndAt?.let { putLong(KEY_PROGRESS_END_AT, it) }
    }
}
