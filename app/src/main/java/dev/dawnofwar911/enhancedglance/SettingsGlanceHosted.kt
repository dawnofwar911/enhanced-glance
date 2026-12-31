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

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.dawnofwar911.core.protocol.Packages
import dev.dawnofwar911.enhancedglance.launcher.GlanceSettingsContract
import dev.dawnofwar911.enhancedglance.launcher.GlanceSettingsRules
import dev.dawnofwar911.enhancedglance.launcher.GlanceSettingsRules.Fit
import dev.dawnofwar911.enhancedglance.launcher.OrigamiGlanceHost
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide

/*
 * glance-settings v1 (Origami docs/contracts/glance-settings-v1.md, section 4 state a): while
 * Origami hosts the Glance and speaks glance-settings v1, Appearance shows Origami's part (height,
 * width, placement, plate, wide layouts) read-only with "Change in Origami", and the wide layouts
 * with a mark when they don't fit the Glance Origami draws, and "Make Glance bigger", which asks
 * Origami (it always confirms; nothing changes here). An older Origami (no hostSettings) gets a
 * plain "Set the Glance size in Origami" link instead; not hosted, nothing of this shows.
 */

private const val TAG = "GlanceSettings"

/** Opens Origami's Glance settings at [section] (size, look, placement, layout); its settings home on an older Origami. */
internal fun openOrigamiGlanceSettings(context: Context, section: String) {
    val intent = Intent(GlanceSettingsContract.ACTION_OPEN_GLANCE_SETTINGS)
        .setPackage(Packages.ORIGAMI)
        .putExtra(GlanceSettingsContract.EXTRA_SECTION, section)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val opened = runCatching { context.startActivity(intent); true }.getOrDefault(false)
    if (!opened) openOrigamiSettings(context)
}

/** Origami's own settings (APPLICATION_PREFERENCES), else its launch intent. */
internal fun openOrigamiSettings(context: Context) {
    val prefs = Intent(Intent.ACTION_APPLICATION_PREFERENCES).setPackage(Packages.ORIGAMI).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (runCatching { context.startActivity(prefs); true }.getOrDefault(false)) return
    runCatching {
        context.packageManager.getLaunchIntentForPackage(Packages.ORIGAMI)?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            ?: context.startActivity(Intent(Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** A small tag: "Both screens", "Inner screen only". */
@Composable
internal fun ScreenTag(text: String) {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun tagFor(screen: String): String = stringResource(
    if (screen == GlanceSettingsContract.SCREEN_INNER) R.string.glance_settings_inner_only else R.string.glance_settings_both_screens,
)

/** One read-only line of "Set in Origami": its name, the value, the screen tag; a tap opens Origami at [section]. */
@Composable
private fun HostRow(label: String, value: String, screen: String, section: String) {
    val context = LocalContext.current
    PreferenceTemplate(
        title = { Text(label) },
        description = { Text(value) },
        endWidget = { ScreenTag(tagFor(screen)) },
        onClick = { openOrigamiGlanceSettings(context, section) },
    )
}

/** "Set in Origami": Origami's part of the Glance, read-only, with Change in Origami. */
@Composable
internal fun OrigamiSetGroup(hs: GlanceSettingsRules.HostSettings) {
    val context = LocalContext.current
    val on = stringResource(R.string.glance_settings_on)
    val off = stringResource(R.string.glance_settings_off)
    PreferenceGroup(
        heading = stringResource(R.string.glance_settings_set_in_origami),
        description = stringResource(R.string.glance_settings_set_in_origami_note),
    ) {
        HostRow(
            stringResource(R.string.glance_settings_height),
            pluralStringResource(R.plurals.glance_settings_rows, hs.rows, hs.rows),
            GlanceSettingsContract.SCREEN_BOTH,
            GlanceSettingsContract.SECTION_SIZE,
        )
        HostRow(
            stringResource(R.string.glance_settings_width),
            stringResource(if (hs.width == GlanceSettingsContract.WIDTH_FULL) R.string.glance_settings_width_full else R.string.glance_settings_width_normal),
            GlanceSettingsContract.SCREEN_INNER,
            GlanceSettingsContract.SECTION_SIZE,
        )
        HostRow(
            stringResource(R.string.glance_settings_placement),
            stringResource(
                when (hs.placement) {
                    GlanceSettingsRules.PLACEMENT_FREE -> R.string.glance_settings_placement_free
                    GlanceSettingsRules.PLACEMENT_EVERY_PAGE -> R.string.glance_settings_placement_every_page
                    else -> R.string.glance_settings_placement_pinned
                },
            ),
            GlanceSettingsContract.SCREEN_BOTH,
            GlanceSettingsContract.SECTION_PLACEMENT,
        )
        HostRow(
            stringResource(R.string.glance_settings_plate),
            listOfNotNull(if (hs.plate) on else off, stringResource(R.string.glance_settings_frosted).takeIf { hs.plate && hs.plateFrosted })
                .joinToString(" \u00b7 "),
            GlanceSettingsContract.SCREEN_BOTH,
            GlanceSettingsContract.SECTION_LOOK,
        )
        HostRow(
            stringResource(R.string.glance_settings_wide_layouts),
            if (hs.wideAllowed) on else off,
            GlanceSettingsContract.SCREEN_INNER,
            GlanceSettingsContract.SECTION_LAYOUT,
        )
        ClickablePreference(
            label = stringResource(R.string.glance_settings_change_in_origami),
            icon = Icons.AutoMirrored.Rounded.OpenInNew,
        ) { openOrigamiGlanceSettings(context, GlanceSettingsContract.SECTION_SIZE) }
    }
}

/** Hosted by an older Origami (glance-wide v1 only): a plain link to Origami's settings for the size. */
@Composable
internal fun OrigamiSizeLinkGroup() {
    val context = LocalContext.current
    PreferenceGroup {
        ClickablePreference(
            label = stringResource(R.string.glance_settings_size_in_origami),
            icon = Icons.Rounded.Height,
            subtitle = stringResource(R.string.glance_settings_size_in_origami_summary),
        ) { openOrigamiSettings(context) }
    }
}

/** The mark under a layout that doesn't fit Origami's Glance, or null when it fits. */
@Composable
private fun fitText(fit: Fit): String? = when (fit) {
    Fit.Fits -> null
    Fit.WideOff -> stringResource(R.string.glance_settings_turn_on_wide)
    is Fit.CantFit -> stringResource(
        if (fit.why == GlanceSettingsRules.WHY_FREE) R.string.glance_settings_resize else R.string.glance_settings_too_big,
    )
    is Fit.NeedsBigger -> when {
        fit.rowsChange && fit.widthChange -> stringResource(R.string.glance_settings_needs_both, fit.to.rows)
        fit.widthChange -> stringResource(R.string.glance_settings_needs_width)
        else -> stringResource(R.string.glance_settings_needs_rows, fit.to.rows)
    }
}

@Composable
private fun layoutTitle(layout: String): String = stringResource(
    when (layout) {
        GlanceWide.LAYOUT_CARD -> R.string.settings_wide_card
        GlanceWide.LAYOUT_DASHBOARD -> R.string.settings_wide_dashboard
        else -> R.string.settings_wide_tiles
    },
)

/**
 * Wide layout while Origami hosts (glance-settings v1): one radio row per layout with its fit mark
 * against Origami's Glance ([host]'s hostSettings and measured inner surface, the contract's
 * section 5 rule), "Showing Card + tiles until then" on the chosen one, and Make Glance bigger,
 * which sends REQUEST_GLANCE_SIZE to Origami: Origami asks the user and, on OK, the layout is chosen.
 */
@Composable
internal fun HostedWideLayoutRows(layout: String, host: OrigamiGlanceHost.State, hs: GlanceSettingsRules.HostSettings) {
    val context = LocalContext.current
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val chosen = pending
        pending = null
        if (result.resultCode == Activity.RESULT_OK) {
            if (chosen != null) setPref(context, GlancePrefs.wideLayout, chosen)
            OrigamiGlanceHost.refreshAsync(context)
        }
    }
    PreferenceTemplate(
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.settings_wide_layout))
                ScreenTag(stringResource(R.string.glance_settings_inner_only))
            }
        },
    )
    val size = hs.size.let { if (hs.canResize) it else it.copy(placement = GlanceSettingsRules.PLACEMENT_FREE) }
    listOf(GlanceWide.LAYOUT_CARD, GlanceWide.LAYOUT_TILES, GlanceWide.LAYOUT_DASHBOARD).forEach { option ->
        val selected = option == layout
        val fit = GlanceSettingsRules.fitLayout(option, size, host.inner, hs.wideAllowed)
        val mark = fitText(fit)
        val shown = if (selected && fit != Fit.Fits) GlanceSettingsRules.shownNow(option, size, host.inner, hs.wideAllowed) else null
        val until = shown?.takeIf { it != option }?.let { stringResource(R.string.glance_settings_showing_until, layoutTitle(it)) }
        val title = layoutTitle(option)
        val description: (@Composable () -> Unit)? = if (mark != null) {
            {
                Column {
                    Text(mark, color = MaterialTheme.colorScheme.tertiary)
                    if (until != null) Text(until, color = MaterialTheme.colorScheme.tertiary)
                }
            }
        } else {
            null
        }
        val makeBigger: (@Composable () -> Unit)? = if (fit is Fit.NeedsBigger) {
            {
                OutlinedButton(onClick = {
                    val (minW, minH) = GlanceSettingsRules.requires(option)
                    val intent = Intent(GlanceSettingsContract.ACTION_REQUEST_GLANCE_SIZE)
                        .setPackage(Packages.ORIGAMI)
                        .putExtra(GlanceSettingsContract.KEY_MIN_WIDTH_DP, minW)
                        .putExtra(GlanceSettingsContract.EXTRA_REASON, title)
                    if (minH != null) intent.putExtra(GlanceSettingsContract.KEY_MIN_HEIGHT_DP, minH)
                    pending = option
                    try {
                        request.launch(intent)
                    } catch (e: ActivityNotFoundException) {
                        pending = null
                        Log.w(TAG, "Origami doesn't take REQUEST_GLANCE_SIZE", e)
                        openOrigamiGlanceSettings(context, GlanceSettingsContract.SECTION_SIZE)
                    }
                }) { Text(stringResource(R.string.glance_settings_make_bigger)) }
            }
        } else {
            null
        }
        PreferenceTemplate(
            title = { Text(title) },
            modifier = Modifier.semantics {
                role = Role.RadioButton
                this.selected = selected
            },
            description = description,
            startWidget = {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(32.dp)) {
                    RadioButton(selected = selected, onClick = null)
                }
            },
            endWidget = makeBigger,
            highlighted = isHighlighted(title),
            onClick = { if (!selected) setPref(context, GlancePrefs.wideLayout, option) },
        )
    }
}
