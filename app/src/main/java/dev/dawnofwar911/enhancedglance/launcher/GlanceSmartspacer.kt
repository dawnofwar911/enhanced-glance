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

import dev.dawnofwar911.enhancedglance.smartspace.model.fittableSubtitle
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.util.Log
import com.kieronquinn.app.smartspacer.sdk.model.uitemplatedata.SubCardTemplateData
import com.kieronquinn.app.smartspacer.sdk.model.uitemplatedata.TapAction
import com.kieronquinn.app.smartspacer.sdk.model.uitemplatedata.Text
import com.kieronquinn.app.smartspacer.sdk.provider.SmartspacerComplicationProvider
import com.kieronquinn.app.smartspacer.sdk.provider.SmartspacerTargetProvider
import com.kieronquinn.app.smartspacer.sdk.utils.ComplicationTemplate
import com.kieronquinn.app.smartspacer.sdk.utils.TargetTemplate
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceCast
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import dev.dawnofwar911.enhancedglance.widget.GlanceActionReceiver
import com.kieronquinn.app.smartspacer.sdk.model.SmartspaceAction as SsAction
import com.kieronquinn.app.smartspacer.sdk.model.SmartspaceTarget as SsTarget
import com.kieronquinn.app.smartspacer.sdk.model.uitemplatedata.Icon as SsIcon

/**
 * Launcher mode through Smartspacer: the engine's ranked cards as Smartspacer targets, so any
 * launcher with Smartspacer support shows them in its own At a Glance (a sideways pager).
 *
 * The date card isn't a target: Smartspacer draws its own date, and the weather goes beside it as
 * a complication ([GlanceSmartspacerWeather]).
 *
 * How the cards map: a live or finished match with crests is Smartspacer's head-to-head card;
 * everything else is its Basic card (title, subtitle, icon), Pixel's feature type kept where
 * Smartspacer knows it. A running timer shows "Timer" and when it ends, since Smartspacer can't
 * count down. What Basic has no room for is left out: the 2-row Glance's progress track, album
 * art and crests on other cards, and card buttons other than a Now Playing card's first one (its
 * Play/Pause goes on Smartspacer's Button card).
 */
object GlanceSmartspacer {
    private const val TAG = "GlanceSmartspacer"
    const val PACKAGE = "com.kieronquinn.app.smartspacer"
    const val RELEASES_URL = "https://github.com/KieronQuinn/Smartspacer/releases"

    /** Feature types Smartspacer's Basic template accepts and draws like Pixel does; the rest go as undefined. */
    private val PASS_THROUGH = setOf(
        SmartspaceTarget.FeatureType.FEATURE_CALENDAR,
        SmartspaceTarget.FeatureType.FEATURE_REMINDER,
        SmartspaceTarget.FeatureType.FEATURE_UPCOMING_ALARM,
        SmartspaceTarget.FeatureType.FEATURE_TIMER,
        SmartspaceTarget.FeatureType.FEATURE_STOPWATCH,
        SmartspaceTarget.FeatureType.FEATURE_TIPS,
    )

    /** "Spurs 2–1 Arsenal": the two scores. */
    private val SCORE = Regex("""(?<![\d:])(\d{1,2})\s?[–-]\s?(\d{1,2})(?![\d:])""")

    fun isInstalled(context: Context): Boolean = try {
        context.packageManager.getApplicationInfo(PACKAGE, 0).enabled
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    fun launchIntent(context: Context): Intent? =
        context.packageManager.getLaunchIntentForPackage(PACKAGE)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Tells Smartspacer to read the target and the complication again. */
    fun notifyChanged(context: Context) {
        if (!isInstalled(context)) return
        try {
            SmartspacerTargetProvider.notifyChange(context, GlanceSmartspacerTarget::class.java)
            SmartspacerComplicationProvider.notifyChange(context, GlanceSmartspacerWeather::class.java)
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't notify Smartspacer", e)
        }
    }

    /** Front card first, the rest by score, as in the widget and Origami's pager. */
    fun targets(context: Context, cards: List<SmartspaceTarget>): List<SsTarget> =
        cards.filter { it.featureType != SmartspaceTarget.FeatureType.FEATURE_WEATHER }.mapNotNull { card ->
            try {
                targetOf(context, card)
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't map ${card.id}", e)
                null
            }
        }

    private fun targetOf(context: Context, card: SmartspaceTarget): SsTarget? {
        val header = card.headerAction ?: return null
        var title = header.title.toString()
        var subtitle = header.subtitle?.takeIf { it.isNotBlank() }
        // Enhanced Glance: a subtitle in parts is sent fitted whole for a narrow Glance (no "…" mid-word).
        if (title.isNotBlank()) {
            header.fittableSubtitle?.let { parts ->
                subtitle = GlanceBundles.Fitter.of(context, null).fit(parts, null, visuals = false).ifEmpty { null }
            }
        }
        if (title.isBlank()) {
            title = subtitle?.toString().orEmpty()
            subtitle = null
        }
        if (title.isBlank()) return null
        // A running countdown (timers): Smartspacer can't tick a title by itself, so it shows what
        // doesn't go stale: "Timer" and "Pasta · until 14:32" (the 2-row Glance's eyebrow and support).
        val bold = card.bold
        val countdown = bold?.countdownEndsAt?.takeIf { it > System.currentTimeMillis() }
        if (bold != null && countdown != null && !bold.eyebrow.isNullOrBlank() && !bold.support.isNullOrBlank()) {
            title = bold.eyebrow.toString()
            subtitle = bold.support
        }
        val component = ComponentName(context, GlanceSmartspacerTarget::class.java)
        // Our glyphs are single-colour vectors (tinted like the rest of At a Glance); bitmaps keep their colours.
        val icon = header.icon?.let { SsIcon(it, header.contentDescription, shouldTint = it.type == Icon.TYPE_RESOURCE) }
        val tap = LauncherIntents.pendingFor(context, card, header)?.let { TapAction(id = header.id, pendingIntent = it) }
        headToHead(context, card, component, title, subtitle, icon, tap)?.let { return it.create().also { t -> t.score = card.score } }
        nowPlayingButton(context, card, component, title, subtitle, icon, tap)?.let { return it.also { t -> t.score = card.score } }
        val template = TargetTemplate.Basic(
            id = card.id,
            componentName = component,
            featureType = if (card.featureType in PASS_THROUGH) card.featureType.ordinal else SsTarget.FEATURE_UNDEFINED,
            title = Text(title),
            subtitle = subtitle?.let { Text(it) },
            icon = icon,
            onClick = tap,
        )
        return template.create().also { it.score = card.score }
    }

    /**
     * A Now Playing card's Play/Pause (or its first button): Smartspacer's Button card, the track as
     * the title and the button beside it. The card's own tap stays on the title; the button's tap
     * (templateData.subCardAction, drawn by Smartspacer on Android 13+) presses the button in the
     * app (GlanceActionReceiver). Android 12 has no template data, so there the button opens the card.
     */
    private fun nowPlayingButton(
        context: Context,
        card: SmartspaceTarget,
        component: ComponentName,
        title: String,
        subtitle: CharSequence?,
        icon: SsIcon?,
        tap: TapAction?,
    ): SsTarget? {
        if (card.featureType != SmartspaceTarget.FeatureType.FEATURE_MEDIA) return null
        val button = card.glanceButtons.firstOrNull() ?: return null
        val glyph = when (button.media?.command ?: button.cast?.command) {
            GlanceCast.Command.PAUSE -> android.R.drawable.ic_media_pause
            GlanceCast.Command.PLAY -> android.R.drawable.ic_media_play
            GlanceCast.Command.NEXT -> android.R.drawable.ic_media_next
            null -> when (button.homeAssistant?.service) {
                "media_next_track" -> android.R.drawable.ic_media_next
                else -> if (button.label == context.getString(R.string.glance_house_play)) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause
            }
        }
        val press = TapAction(
            id = "${card.id}_button",
            pendingIntent = GlanceActionReceiver.buttonPending(context, card, 0),
        )
        val target = TargetTemplate.Button(
            context = context,
            id = card.id,
            componentName = component,
            title = Text(title),
            subtitle = subtitle?.let { Text(it) },
            icon = icon,
            onClick = tap,
            buttonIcon = SsIcon(Icon.createWithResource(context, glyph), button.label, shouldTint = true),
            buttonText = Text(button.label),
        ).create()
        (target.templateData as? SubCardTemplateData)?.let { data ->
            target.templateData = data.copy(subCardAction = press)
        }
        return target
    }

    /** A live or finished match with both crests: Smartspacer's head-to-head card (crests and scores). */
    private fun headToHead(
        context: Context,
        card: SmartspaceTarget,
        component: ComponentName,
        title: String,
        subtitle: CharSequence?,
        icon: SsIcon?,
        tap: TapAction?,
    ): TargetTemplate? {
        if (card.featureType != SmartspaceTarget.FeatureType.FEATURE_SPORTS) return null
        val bold = card.bold ?: return null
        if (bold.visuals.size < 2) return null
        val score = SCORE.find(bold.headline?.toString() ?: return null) ?: return null
        return TargetTemplate.HeadToHead(
            context = context,
            id = card.id,
            componentName = component,
            title = Text(title),
            subtitle = subtitle?.let { Text(it) },
            icon = icon,
            onClick = tap,
            headToHeadTitle = Text(bold.support?.toString() ?: bold.eyebrow?.toString() ?: ""),
            headToHeadFirstCompetitorIcon = SsIcon(bold.visuals[0], shouldTint = false),
            headToHeadFirstCompetitorText = Text(score.groupValues[1]),
            headToHeadSecondCompetitorIcon = SsIcon(bold.visuals[1], shouldTint = false),
            headToHeadSecondCompetitorText = Text(score.groupValues[2]),
        )
    }

    /** The date card's weather (icon and temperature) as a complication beside Smartspacer's date. */
    fun weather(context: Context, cards: List<SmartspaceTarget>): List<SsAction> {
        val card = cards.firstOrNull { it.featureType == SmartspaceTarget.FeatureType.FEATURE_WEATHER } ?: return emptyList()
        val header = card.headerAction ?: return emptyList()
        val temperature = header.subtitle?.takeIf { it.isNotBlank() } ?: return emptyList()
        return listOf(
            ComplicationTemplate.Basic(
                id = "enhancedGlanceWeather",
                // The weather icons are drawn in colour.
                icon = header.icon?.let { SsIcon(it, header.contentDescription, shouldTint = false) },
                content = Text(temperature),
                onClick = LauncherIntents.pendingFor(context, card, header)?.let { TapAction(id = header.id, pendingIntent = it) },
            ).create(),
        )
    }
}
