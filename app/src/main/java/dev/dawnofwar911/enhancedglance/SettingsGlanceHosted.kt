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

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CropLandscape
import androidx.compose.material.icons.rounded.Height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.dawnofwar911.core.protocol.GlanceSettings
import dev.dawnofwar911.core.protocol.Packages
import dev.dawnofwar911.enhancedglance.launcher.GlanceSettingsRules
import dev.dawnofwar911.enhancedglance.launcher.GlanceSettingsRules.Fit
import dev.dawnofwar911.enhancedglance.launcher.GlanceSizeRequest
import dev.dawnofwar911.enhancedglance.launcher.OrigamiGlanceHost
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide

/*
 * glance-settings v1 (Origami docs/contracts/glance-settings-v1.md, section 4 state a): while
 * Origami hosts the Glance and speaks glance-settings v1, Origami's part is one link row, "Size and
 * backdrop" (on the settings home and at the top of Layout), which opens Origami's Size and
 * position page (height, width, background), and Layout's wide layouts carry a grey mark when they
 * don't fit the Glance Origami draws, and "Make bigger", which asks Origami (since Origami's
 * settings stage E, PR #74, it opens its Size and position page; nothing changes here until the
 * user applies it there). While Origami's Width isn't Full width its wide layouts are off, and
 * Wide layout is one row saying so that opens that page. An older Origami (no hostSettings) gets a
 * plain "Set the Glance size in Origami" link instead; not hosted, nothing of this shows.
 */

private const val TAG = "GlanceSettings"

/**
 * Opens Origami's Glance settings at [section]; its settings home on an older Origami. Since
 * Origami's settings stage E (PR #74) size, look, placement and layout all open its one **Size and
 * position** page (the wide layouts follow its Width there), so the section only matters to older
 * Origami builds.
 */
internal fun openOrigamiGlanceSettings(context: Context, section: String) {
    val intent = Intent(GlanceSettings.ACTION_OPEN_GLANCE_SETTINGS)
        .setPackage(Packages.ORIGAMI)
        .putExtra(GlanceSettings.EXTRA_SECTION, section)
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

/** The plate as a summary names it ("no plate", "plate", "frosted plate"), on the settings home and here. */
@Composable
internal fun plateSummary(plate: SettingsStatus.Plate): String = stringResource(
    when (plate) {
        SettingsStatus.Plate.OFF -> R.string.settings_appearance_summary_no_plate
        SettingsStatus.Plate.ON -> R.string.settings_appearance_summary_plate
        SettingsStatus.Plate.FROSTED -> R.string.settings_appearance_summary_frosted_plate
    },
)

/**
 * Origami's part of the Glance as one link row: "Size and backdrop" with the grey line [subtitle]
 * ("Height, width, background · Origami" on the settings home, "Set in Origami" with no icon at the
 * top of Layout) and the open-in-new mark, since it leaves this app. A tap opens Origami's Size and position page
 * (Origami 1.0.0: the live preview, Height, Width, Placement and Background). No values are
 * mirrored here: Origami owns them (settings map, 2 Jan 2027).
 */
@Composable
internal fun SizeAndBackdropRow(subtitle: String, icon: ImageVector? = Icons.Rounded.CropLandscape) {
    val context = LocalContext.current
    ClickablePreference(
        label = stringResource(R.string.glance_settings_size_backdrop),
        icon = icon,
        subtitle = subtitle,
        endWidget = { OpenInNewMark() },
    ) { openOrigamiGlanceSettings(context, GlanceSettings.SECTION_SIZE) }
}

/** The grey open-in-new mark at the end of a row that opens another app. */
@Composable
internal fun OpenInNewMark() {
    Icon(
        Icons.AutoMirrored.Rounded.OpenInNew,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(20.dp),
    )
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
    Fit.WideOff -> stringResource(R.string.glance_settings_needs_width)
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
 * Layout › Wide layout while Origami hosts (glance-settings v1), under the group's "Wide layout"
 * heading (grey "Inner screen" at its end): one radio row per layout with its grey fit mark
 * against Origami's Glance ([host]'s hostSettings and measured inner surface, the contract's
 * section 5 rule), "Showing Card + tiles until then" on the chosen one, and Make bigger (a tonal
 * button in the row, origami-core DESIGN.md 4.4),
 * which sends REQUEST_GLANCE_SIZE to Origami ([GlanceSizeRequest.outcome]): RESULT_OK (an older
 * Origami that resized in its dialog) chooses the layout; RESULT_CANCELED with
 * origami_opened_size_page (Origami stage E opened its Size and position page) shows "Finish in
 * Origami" on that row and waits for GLANCE_HOST_CHANGED: once the Glance fits, the layout is
 * chosen ([GlanceSizeRequest.afterHostChange]); a plain RESULT_CANCELED is a decline, said nowhere.
 */
@Composable
internal fun HostedWideLayoutRows(layout: String, host: OrigamiGlanceHost.State, hs: GlanceSettingsRules.HostSettings) {
    val context = LocalContext.current
    // The layout a request is out for, and Origami's size when it went out.
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingAsked by rememberSaveable { mutableStateOf<String?>(null) }
    // The layout waiting on Origami's Size and position page ("Finish in Origami"), and the size then.
    var awaiting by rememberSaveable { mutableStateOf<String?>(null) }
    var awaitingAsked by rememberSaveable { mutableStateOf<String?>(null) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val chosen = pending
        val asked = pendingAsked
        pending = null
        pendingAsked = null
        val opened = result.data?.getBooleanExtra(GlanceSizeRequest.EXTRA_OPENED_SIZE_PAGE, false) == true
        val outcome = GlanceSizeRequest.outcome(result.resultCode, opened)
        Log.i(TAG, "REQUEST_GLANCE_SIZE for $chosen: $outcome")
        when (outcome) {
            GlanceSizeRequest.Outcome.APPLIED -> {
                if (chosen != null) setPref(context, GlancePrefs.wideLayout, chosen)
                OrigamiGlanceHost.refreshAsync(context)
            }
            GlanceSizeRequest.Outcome.PENDING_IN_ORIGAMI -> {
                awaiting = chosen
                awaitingAsked = asked
                OrigamiGlanceHost.refreshAsync(context)
            }
            GlanceSizeRequest.Outcome.DECLINED -> Unit
        }
    }
    val size = hs.size.let { if (hs.canResize) it else it.copy(placement = GlanceSettingsRules.PLACEMENT_FREE) }
    // Waiting on Origami's page: every fresh getHost (GLANCE_HOST_CHANGED, resume) decides.
    LaunchedEffect(awaiting, size, host.inner, hs.wideAllowed) {
        val waitFor = awaiting ?: return@LaunchedEffect
        val asked = GlanceSizeRequest.fromKey(awaitingAsked)
        val wait = if (asked == null) {
            GlanceSizeRequest.Wait.GIVE_UP
        } else {
            GlanceSizeRequest.afterHostChange(asked, size, GlanceSettingsRules.fitLayout(waitFor, size, host.inner, hs.wideAllowed))
        }
        if (wait != GlanceSizeRequest.Wait.KEEP_WAITING) Log.i(TAG, "Glance size from Origami for $waitFor: $wait")
        when (wait) {
            GlanceSizeRequest.Wait.SELECT -> {
                setPref(context, GlancePrefs.wideLayout, waitFor)
                awaiting = null
                awaitingAsked = null
            }
            GlanceSizeRequest.Wait.GIVE_UP -> {
                awaiting = null
                awaitingAsked = null
            }
            GlanceSizeRequest.Wait.KEEP_WAITING -> Unit
        }
    }
    if (!hs.wideAllowed) {
        // Origami's wide layouts are off (its Width isn't Full width): the blocker is on Origami's
        // page, so one row says so and opens it (DESIGN.md 4.7); the chosen layout is kept.
        // Under the Wide layout heading: the chosen layout, kept for when Full width is back.
        PreferenceTemplate(
            title = { Text(layoutTitle(layout)) },
            description = { Text(stringResource(R.string.glance_settings_needs_width)) },
            highlighted = isHighlighted(stringResource(R.string.settings_wide_layout)),
            onClick = { openOrigamiGlanceSettings(context, GlanceSettings.SECTION_SIZE) },
        )
        return
    }
    // A search for Wide layout flashes the first layout (the heading names the group).
    val searched = isHighlighted(stringResource(R.string.settings_wide_layout))
    listOf(GlanceWide.LAYOUT_CARD, GlanceWide.LAYOUT_TILES, GlanceWide.LAYOUT_DASHBOARD).forEach { option ->
        val selected = option == layout
        val fit = GlanceSettingsRules.fitLayout(option, size, host.inner, hs.wideAllowed)
        val mark = fitText(fit)
        val shown = if (selected && fit != Fit.Fits) GlanceSettingsRules.shownNow(option, size, host.inner, hs.wideAllowed) else null
        val until = shown?.takeIf { it != option }?.let { stringResource(R.string.glance_settings_showing_until, layoutTitle(it)) }
        val title = layoutTitle(option)
        val description: (@Composable () -> Unit)? = if (mark != null) {
            {
                Text(listOfNotNull(mark, until).joinToString("\n"))
            }
        } else {
            null
        }
        val makeBigger: (@Composable () -> Unit)? = if (fit is Fit.NeedsBigger && awaiting == option) {
            {
                // Origami's Size and position page is open (or was): finish there.
                FilledTonalButton(onClick = { openOrigamiGlanceSettings(context, GlanceSettings.SECTION_SIZE) }) {
                    Text(stringResource(R.string.glance_settings_finish_in_origami))
                }
            }
        } else if (fit is Fit.NeedsBigger) {
            {
                FilledTonalButton(onClick = {
                    val (minW, minH) = GlanceSettingsRules.requires(option)
                    val intent = Intent(GlanceSettings.ACTION_REQUEST_GLANCE_SIZE)
                        .setPackage(Packages.ORIGAMI)
                        .putExtra(GlanceSettings.KEY_MIN_WIDTH_DP, minW)
                        .putExtra(GlanceSettings.EXTRA_REASON, title)
                    if (minH != null) intent.putExtra(GlanceSettings.KEY_MIN_HEIGHT_DP, minH)
                    pending = option
                    pendingAsked = GlanceSizeRequest.key(size)
                    try {
                        request.launch(intent)
                    } catch (e: ActivityNotFoundException) {
                        pending = null
                        pendingAsked = null
                        Log.w(TAG, "Origami doesn't take REQUEST_GLANCE_SIZE", e)
                        openOrigamiGlanceSettings(context, GlanceSettings.SECTION_SIZE)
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
            highlighted = isHighlighted(title) || (searched && option == GlanceWide.LAYOUT_CARD),
            onClick = { if (!selected) setPref(context, GlancePrefs.wideLayout, option) },
        )
    }
}
