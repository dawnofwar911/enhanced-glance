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

package dev.dawnofwar911.enhancedglance.smartspace.glance

import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide
import android.content.Context
import android.graphics.drawable.Icon
import android.text.SpannableString
import android.text.Spanned
import android.graphics.Typeface
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import dev.dawnofwar911.enhancedglance.R

/**
 * Fold Launcher: the 2-row At a Glance's "bold" layout, in the spirit of the Pixel 9/10 large At
 * a Glance and Material 3 Expressive. A card reads as up to three lines:
 *
 *  1. an eyebrow: a small accent-coloured label with the card's icon ("Premier League", "Timer");
 *  2. a big headline, fitted to the width ("Spurs v Arsenal", "4:32", "Mon 28 Dec");
 *  3. a supporting line ("8:45pm", "ends in 20 min", the venue),
 *
 * with, when the card has them, a progress track under the headline, a visual at the end (team
 * crests, album art, a flag) and tonal pill buttons. The 1-row Glance is untouched.
 *
 * A source can say exactly what goes where by giving its target an [Info]; anything it leaves out
 * is derived from the card's title and subtitle by [contentOf], so every source (and every card
 * posted through the Glance API) gets the layout without changes.
 */
object GlanceBold {

    /** Between a title's parts: "Spurs v Arsenal · 8:45pm". */
    const val SEPARATOR = " · "

    /** How a visual is drawn at the end of the card. */
    enum class VisualStyle {
        /** As it is (team crests, flags). */
        PLAIN,

        /** Clipped to a rounded square (album art). */
        ROUNDED,

        /** Tinted in the accent colour on a soft tonal circle (icons standing in for media). */
        TONAL,
    }

    /** What a source can tell the bold layout. Every field is optional. */
    data class Info(
        val eyebrow: CharSequence? = null,
        val headline: CharSequence? = null,
        val support: CharSequence? = null,
        /** 0..1 fills the track under the headline; null shows no track. */
        val progress: Float? = null,
        /** Up to two, shown side by side at the end (home and away crests). */
        val visuals: List<Icon> = emptyList(),
        val visualStyle: VisualStyle = VisualStyle.PLAIN,
        /** The headline is a number that changes (a countdown, a score): tabular figures, ticks when it changes. */
        val numeric: Boolean = false,
        /** "Sample" while previewing cards; shown after the eyebrow. Set by GlancePreview only. */
        val sample: CharSequence? = null,
        /**
         * Epoch millis a running countdown ends at. The view then counts the headline down by
         * itself, second by second, rolling only the digits that change, so the source needn't
         * post every second and a post that changes nothing redraws nothing.
         */
        val countdownEndsAt: Long? = null,
        /** Epoch millis the track starts and ends filling: it then advances smoothly by itself. */
        val progressStartAt: Long? = null,
        val progressEndAt: Long? = null,
        /**
         * Enhanced Glance: [support] as whole pieces ([GlanceSubtitle]), so it is fitted to the
         * room without "…". Used only while their join is still exactly [support].
         */
        val supportParts: List<GlanceSubtitle.Part>? = null,
    ) {
        /** This info with [support] set to [parts] joined in full, the parts kept for fitting. */
        fun withSupport(parts: List<GlanceSubtitle.Part?>): Info {
            val list = parts.filterNotNull()
            return copy(support = GlanceSubtitle.join(list).ifEmpty { null }, supportParts = list.ifEmpty { null })
        }
    }

    /** Everything the bold layout shows for one card. */
    data class Content(
        val eyebrow: CharSequence?,
        val eyebrowIcon: Icon?,
        val headline: CharSequence,
        /** Show the live date (the date/weather card) instead of [headline]. */
        val headlineIsDate: Boolean,
        val headlineMaxLines: Int,
        val support: CharSequence?,
        /** Shown before the support text (the weather icon beside the temperature). */
        val supportIcon: Icon?,
        val progress: Float?,
        val visuals: List<Icon>,
        val visualStyle: VisualStyle,
        val numeric: Boolean,
        val sample: CharSequence?,
        /** See [Info.countdownEndsAt]. */
        val countdownEndsAt: Long? = null,
        /** See [Info.progressStartAt]; both set or neither. */
        val progressStartAt: Long? = null,
        val progressEndAt: Long? = null,
        /**
         * Enhanced Glance: [support] as whole pieces to fit to the room ([GlanceSubtitle.fit]), a
         * 2-row title's rest in front at [GlanceSubtitle.LEAD]; null when it is drawn as it is.
         */
        val supportParts: List<GlanceSubtitle.Part>? = null,
    )

    fun contentOf(context: Context, target: SmartspaceTarget): Content {
        val header = target.headerAction
        val info = target.bold ?: Info()
        val sample = info.sample?.toString()

        if (target.featureType == SmartspaceTarget.FeatureType.FEATURE_WEATHER) {
            // Pixel's date card: a huge date, the weather icon and temperature under it.
            val temp = header?.subtitle?.toString()?.let { stripSample(it, sample) }?.takeIf { it.isNotBlank() }
            return Content(
                eyebrow = info.eyebrow,
                eyebrowIcon = null,
                headline = "",
                headlineIsDate = true,
                headlineMaxLines = 1,
                support = info.support ?: temp,
                supportIcon = if (temp != null) header?.icon else null,
                progress = info.progress,
                visuals = info.visuals,
                visualStyle = info.visualStyle,
                numeric = false,
                sample = info.sample,
            )
        }

        var title = header?.title?.toString().orEmpty()
        var subtitle = header?.subtitle?.toString()?.let { stripSample(it, sample) }?.takeIf { it.isNotBlank() }
        if (title.isBlank()) {
            title = subtitle.orEmpty()
            subtitle = null
        }
        val headline: CharSequence
        val titleRest: String?
        if (info.headline != null) {
            headline = info.headline
            titleRest = null
        } else {
            val cut = title.indexOf(SEPARATOR)
            headline = if (cut > 0) title.substring(0, cut) else title
            titleRest = if (cut > 0) title.substring(cut + SEPARATOR.length).takeIf { it.isNotBlank() } else null
        }
        val eyebrow = info.eyebrow ?: defaultEyebrow(context, target)
        // A source's styled support (the F1 top 3 with your drivers in bold) is kept as it is.
        val styled = info.support as? Spanned
        val support: CharSequence? = styled?.takeIf { it.isNotBlank() }
            ?: (info.support?.toString() ?: listOfNotNull(titleRest, subtitle).joinToString(SEPARATOR))
                .let { dropRepeat(it, eyebrow?.toString()) }
                .takeIf { it.isNotBlank() }
        // Enhanced Glance: the same line as whole pieces, when the source gave them, so it is fitted
        // to the room instead of cut with "…". Styled text (bold drivers) is drawn as it is.
        val supportParts = supportPartsOf(info, styled, titleRest, header, sample, eyebrow?.toString())
            ?.takeIf { support != null && GlanceSubtitle.join(it) == support.toString() }
        val numeric = info.numeric || target.featureType == SmartspaceTarget.FeatureType.FEATURE_SPORTS
        return Content(
            eyebrow = eyebrow,
            eyebrowIcon = header?.icon,
            headline = if (numeric) emphasiseScore(headline) else headline,
            headlineIsDate = false,
            // A long text card with nothing above it may take two lines.
            headlineMaxLines = if (eyebrow == null && sample == null) 2 else 1,
            support = support,
            supportIcon = null,
            progress = info.progress?.coerceIn(0f, 1f),
            visuals = info.visuals.take(2),
            visualStyle = info.visualStyle,
            numeric = numeric,
            sample = info.sample,
            countdownEndsAt = info.countdownEndsAt,
            progressStartAt = info.progressStartAt?.takeIf { info.progressEndAt != null && info.progressEndAt > it },
            progressEndAt = info.progressEndAt?.takeIf { info.progressStartAt != null && it > info.progressStartAt },
            supportParts = supportParts,
        )
    }

    /**
     * Enhanced Glance: the support line's parts: the source's own [Info.supportParts], else the
     * title's rest (kept, [GlanceSubtitle.LEAD]) and the header's subtitle parts, less a "Sample"
     * part and parts that only repeat the eyebrow (as [dropRepeat] does to the text).
     */
    private fun supportPartsOf(
        info: Info,
        styled: Spanned?,
        titleRest: String?,
        header: dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceAction?,
        sample: String?,
        eyebrow: String?,
    ): List<GlanceSubtitle.Part>? {
        if (styled != null && styled.getSpans(0, styled.length, Any::class.java).isNotEmpty()) return null
        fun repeat(p: GlanceSubtitle.Part) = !eyebrow.isNullOrBlank() && p.text.trim().equals(eyebrow.trim(), ignoreCase = true)
        if (info.support != null) {
            return GlanceSubtitle.partsFor(info.support, info.supportParts)?.filterNot { repeat(it) }?.ifEmpty { null }
        }
        val subtitle = header?.subtitle ?: return null
        val raw = header?.subtitleParts?.takeIf { it.isNotEmpty() } ?: return null
        // A preview's "Sample · " in front of the subtitle (stripped from the text too)
        val parts = if (sample != null && raw.firstOrNull()?.text == sample && subtitle.toString() == sample + SEPARATOR + GlanceSubtitle.join(raw.drop(1))) {
            raw.drop(1)
        } else {
            GlanceSubtitle.partsFor(subtitle, raw) ?: return null
        }
        return (listOfNotNull(titleRest?.let { GlanceSubtitle.Part(it, priority = GlanceSubtitle.LEAD) }) + parts)
            .filterNot { repeat(it) }
            .ifEmpty { null }
    }

    /** Labels for card kinds whose source doesn't name one. Null leaves the eyebrow off. */
    private fun defaultEyebrow(context: Context, target: SmartspaceTarget): CharSequence? {
        val res = when (target.featureType) {
            SmartspaceTarget.FeatureType.FEATURE_TIMER -> R.string.glance_bold_timer
            SmartspaceTarget.FeatureType.FEATURE_UPCOMING_ALARM -> R.string.glance_bold_alarm
            SmartspaceTarget.FeatureType.FEATURE_FLIGHT -> R.string.glance_bold_flight
            SmartspaceTarget.FeatureType.FEATURE_MEDIA -> R.string.glance_bold_now_playing
            SmartspaceTarget.FeatureType.FEATURE_PACKAGE_TRACKING -> R.string.glance_bold_parcel
            SmartspaceTarget.FeatureType.FEATURE_TIME_TO_LEAVE -> R.string.glance_bold_leave
            SmartspaceTarget.FeatureType.FEATURE_WEATHER_ALERT -> R.string.glance_bold_rain
            SmartspaceTarget.FeatureType.FEATURE_SEVERE_WEATHER_ALERT -> R.string.glance_bold_weather_warning
            SmartspaceTarget.FeatureType.FEATURE_PAIRED_DEVICE_STATE -> R.string.glance_bold_battery
            SmartspaceTarget.FeatureType.FEATURE_FLASHLIGHT -> R.string.glance_bold_torch
            SmartspaceTarget.FeatureType.FEATURE_LOYALTY_CARD -> R.string.glance_bold_wallet
            else -> return null
        }
        return context.getString(res)
    }

    /** GlancePreview puts "Sample · " in front of the subtitle for the 1-row Glance; the bold layout shows it after the eyebrow instead. */
    private fun stripSample(text: String, sample: String?): String {
        if (sample == null) return text
        if (text == sample) return ""
        val prefix = sample + SEPARATOR
        return if (text.startsWith(prefix)) text.substring(prefix.length) else text
    }

    /** Drops a support part that only repeats the eyebrow ("8:45pm · Premier League" under "Premier League"). */
    private fun dropRepeat(support: String, eyebrow: String?): String {
        if (eyebrow.isNullOrBlank() || support.isBlank()) return support
        return support.split(SEPARATOR).filterNot { it.trim().equals(eyebrow.trim(), ignoreCase = true) }.joinToString(SEPARATOR)
    }

    /** Per timer: (endsAt, length) as first seen, so its track can fill as it runs. */
    private val timerLengths = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Long>>()

    /**
     * A timer on the 2-row Glance: "Timer" above, the time left in big numerals, the label and
     * when it ends (or "Paused") under it, and a track that fills as it runs. Shared by phone and
     * speaker timers. [where] is the speaker's name for a speaker timer.
     */
    fun timerInfo(
        context: Context,
        timer: GlanceTimers.Timer,
        state: GlanceTimers.State,
        where: String?,
        now: Long,
    ): Info {
        val remaining = when (state) {
            is GlanceTimers.State.Running -> state.remainingMs
            is GlanceTimers.State.Paused -> state.remainingMs
            GlanceTimers.State.Ringing -> 0L
        }
        val ends = timer.endsAt
        val known = timerLengths[timer.key]
        val length = when {
            known == null -> remaining
            ends != null && ends != known.first -> maxOf(remaining, known.second + (ends - known.first))
            else -> maxOf(known.second, remaining)
        }
        timerLengths[timer.key] = (ends ?: known?.first ?: 0L) to length
        if (timerLengths.size > MAX_TIMERS) timerLengths.keys.firstOrNull { it != timer.key }?.let { timerLengths.remove(it) }
        val stateText = when (state) {
            is GlanceTimers.State.Running -> ends?.let {
                context.getString(R.string.glance_bold_until, dev.dawnofwar911.enhancedglance.units.GlanceUnits.timeFormat(context).format(java.util.Date(it)))
            }
            is GlanceTimers.State.Paused -> context.getString(R.string.glance_bold_paused)
            // Enhanced Glance: when it ended, so Stop makes sense and how long it has rung is plain
            GlanceTimers.State.Ringing -> ends?.takeIf { it <= now }?.let {
                context.getString(R.string.glance_bold_timer_ended, dev.dawnofwar911.enhancedglance.units.GlanceUnits.timeFormat(context).format(java.util.Date(it)))
            }
        }
        return Info(
            eyebrow = context.getString(R.string.glance_bold_timer),
            headline = if (state is GlanceTimers.State.Ringing) {
                context.getString(R.string.glance_bold_times_up)
            } else {
                GlanceTimers.formatRemaining(remaining)
            },
            support = listOfNotNull(timer.label, where, stateText).joinToString(SEPARATOR),
            progress = if (length > 0) 1f - remaining.toFloat() / length else 1f,
            numeric = true,
            // Fold: while it runs, the view counts down and fills the track by itself
            countdownEndsAt = if (state is GlanceTimers.State.Running) ends else null,
            progressStartAt = if (state is GlanceTimers.State.Running && ends != null && length > 0) ends - length else null,
            progressEndAt = if (state is GlanceTimers.State.Running && ends != null && length > 0) ends else null,
        )
    }

    private const val MAX_TIMERS = 16

    /**
     * Enhanced Glance: a timer as one row of the wide card's timer list: its name, where it runs
     * ([where], a speaker; else "This phone"), and the time left ticking (or "Paused 4:32", "Time's
     * up"). SmartspaceProvider puts every timer's row on each timer card.
     */
    fun timerRow(context: Context, timer: GlanceTimers.Timer, state: GlanceTimers.State, where: String?): GlanceWide.Row {
        val trailing = when (state) {
            is GlanceTimers.State.Running -> GlanceTimers.formatRemaining(state.remainingMs)
            is GlanceTimers.State.Paused -> context.getString(R.string.wide_timer_paused, GlanceTimers.formatRemaining(state.remainingMs))
            GlanceTimers.State.Ringing -> context.getString(R.string.glance_bold_times_up)
        }
        return GlanceWide.Row(
            title = timer.label ?: context.getString(R.string.glance_bold_timer),
            sub = where ?: context.getString(R.string.wide_this_phone),
            trailing = trailing,
            endsAt = if (state is GlanceTimers.State.Running) timer.endsAt else null,
            trailingAccent = state == GlanceTimers.State.Ringing,
        )
    }


    private val SCORE = Regex("""(?<![\d:])\d{1,2}\s?[–-]\s?\d{1,2}(?![\d:])""")

    /** "Spurs 2–1 Arsenal": the score set in big, heavy, tabular numerals. */
    fun emphasiseScore(text: CharSequence): CharSequence {
        val match = SCORE.find(text) ?: return text
        val spannable = SpannableString(text)
        // Enhanced Glance: a widget's text only carries the framework's own spans, so the score is
        // set bold and a little larger instead of through Google Sans Flex's axes.
        spannable.setSpan(StyleSpan(Typeface.BOLD), match.range.first, match.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        spannable.setSpan(RelativeSizeSpan(SCORE_SCALE), match.range.first, match.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return spannable
    }

    private const val SCORE_SCALE = 1.12f
}
