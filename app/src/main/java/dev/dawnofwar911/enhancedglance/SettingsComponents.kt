/*
 * Copyright (c) 2024, Lawnchair
 * Copyright (c) 2026 dawnofwar911 (Origami / Enhanced Glance changes)
 *
 * SegmentedPreference's connected button row is adapted from Origami's OrigamiSegmentedRow
 * (github.com/dawnofwar911/origami, lawnchair/src/app/lawnchair/ui/preferences/components/
 * controls/OrigamiChoiceRows.kt, Copyright (C) 2026 dawnofwar911, Apache License 2.0).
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

@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class)

package dev.dawnofwar911.enhancedglance

import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/*
 * Origami's preference components (lawnchair/ui/preferences/components: PreferenceLayout,
 * PreferenceScaffold, TopBar, PreferenceGroup, PreferenceTemplate, SwitchPreference,
 * ClickablePreference, PreferenceCategory, SliderPreference, ListPreference, MainSwitchPreference,
 * WarningPreference), trimmed to what these settings use: rows are Material 3 segmented list items
 * on surfaceContainer, grouped into rounded cards under a primary-coloured heading, under a large
 * collapsing top bar. Enhanced Glance adds an optional icon at the start of every row.
 */

/** True on the unfolded Fold (and tablets), where the settings show as two panes. */
internal val LocalIsExpandedScreen = compositionLocalOf { false }

/** True for a top-level page shown in the right pane, where there is nothing to go back to. */
internal val LocalHideBackArrow = compositionLocalOf { false }

/**
 * What the header's back button does inside the settings' own navigation (the shared-axis slide
 * back); outside it (the first-run setup) the button is the system back.
 */
internal val LocalSettingsBackButton = compositionLocalOf<(() -> Unit)?> { null }

/**
 * The name of the row a search result opened (docs/SETTINGS.md, "Search"): that row scrolls into
 * view and flashes once. Null when the page wasn't opened from search.
 */
internal val LocalSearchHighlight = compositionLocalOf<String?> { null }

/** Whether the row named [label] is the one the search result points at. */
@Composable
internal fun isHighlighted(label: String): Boolean = LocalSearchHighlight.current == label

/** How long a search result's row stays highlighted. */
private const val HIGHLIGHT_MS = 1_600L

/**
 * One settings page: Origami's PreferenceLayout (Scaffold, large collapsing title, or a pinned
 * small one on a large screen) with a scrolling column of groups.
 */
@Composable
internal fun SettingsPage(
    label: String,
    backArrowVisible: Boolean = !LocalHideBackArrow.current,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val expanded = LocalIsExpandedScreen.current
    val scrollBehavior = if (expanded) {
        TopAppBarDefaults.pinnedScrollBehavior()
    } else {
        TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    }
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            val dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            val back: () -> Unit = LocalSettingsBackButton.current ?: { dispatcher?.onBackPressed() }
            val navigationIcon: @Composable () -> Unit = {
                if (backArrowVisible) {
                    Box(Modifier.padding(horizontal = 4.dp)) {
                        FilledTonalIconButton(
                            onClick = back,
                            shapes = IconButtonDefaults.shapes(),
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            ),
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.settings_back))
                        }
                    }
                }
            }
            val actionsRow: @Composable RowScope.() -> Unit = {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) { actions() }
            }
            if (expanded) {
                TopAppBar(
                    title = {
                        Text(
                            label,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.semantics { heading() },
                        )
                    },
                    navigationIcon = navigationIcon,
                    actions = actionsRow,
                    scrollBehavior = scrollBehavior,
                    colors = TopAppBarDefaults.topAppBarColors().copy(
                        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
                )
            } else {
                LargeTopAppBar(
                    title = { Text(label, fontWeight = FontWeight.Medium, modifier = Modifier.semantics { heading() }) },
                    navigationIcon = navigationIcon,
                    actions = actionsRow,
                    scrollBehavior = scrollBehavior,
                    colors = TopAppBarDefaults.topAppBarColors().copy(
                        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    ),
                )
            }
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding())
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            content()
            Spacer(Modifier.height(padding.calculateBottomPadding() + 16.dp))
        }
    }
}

/**
 * A row (or a whole group) shown only while it applies: it slides away (shrink + fade) when a
 * setting on its page turns it off and comes back with its stored value (origami-core DESIGN.md
 * 4.7, Origami's ExpandAndShrink). Nothing is reset while hidden; search leaves it out
 * ([SettingsSearch.applies]).
 */
@Composable
internal fun ShownWhen(visible: Boolean, content: @Composable ColumnScope.() -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) { content() }
    }
}

/** Origami's PreferenceGroup: a heading, then the rows in one rounded card, then a note. */
@Composable
internal fun PreferenceGroup(
    heading: String? = null,
    modifier: Modifier = Modifier,
    description: String? = null,
    headingHint: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier) {
        PreferenceGroupHeading(heading, headingHint)
        Column(
            Modifier
                .padding(horizontal = 16.dp)
                .clip(MaterialTheme.shapes.large),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) { content() }
        if (description != null) PreferenceGroupDescription(description)
    }
}

@Composable
internal fun PreferenceGroupHeading(heading: String?, hint: String? = null) {
    if (heading != null) {
        // [hint]: the screen a whole group applies to ("Inner screen"), grey at the end of the
        // heading, as Origami's screen hint (origami-core DESIGN.md 4.1); never a pill.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .height(48.dp)
                .padding(horizontal = 32.dp)
                .fillMaxWidth(),
        ) {
            Text(
                text = heading,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            if (hint != null) {
                Text(
                    text = hint,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp),
                )
            }
        }
    } else {
        Spacer(Modifier.requiredHeight(8.dp))
    }
}

/** The small note under a group (Origami's PreferenceGroupDescription). */
@Composable
internal fun PreferenceGroupDescription(text: String) {
    Row(Modifier.padding(start = 32.dp, end = 32.dp, top = 12.dp)) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun segmentedColors(container: Color = MaterialTheme.colorScheme.surfaceContainer): ListItemColors =
    ListItemDefaults.segmentedColors(
        containerColor = container,
        disabledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
        supportingContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    )

/** Origami's PreferenceTemplate: one segmented row, clickable when [onClick] is set. */
@Composable
internal fun PreferenceTemplate(
    title: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    description: (@Composable () -> Unit)? = null,
    startWidget: (@Composable () -> Unit)? = null,
    endWidget: (@Composable () -> Unit)? = null,
    shapes: ListItemShapes = ListItemDefaults.shapes(),
    colors: ListItemColors = segmentedColors(),
    highlighted: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    // A search result's row: brought into view, then its card flashes in secondaryContainer.
    var flash by remember { mutableStateOf(false) }
    val bring = remember { BringIntoViewRequester() }
    LaunchedEffect(highlighted) {
        if (highlighted) {
            delay(SettingsFrames.SHARED_AXIS_MS.toLong())
            runCatching { bring.bringIntoView() }
            flash = true
            delay(HIGHLIGHT_MS)
            flash = false
        }
    }
    val flashColor by animateColorAsState(
        if (flash) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        animationSpec = tween(300),
        label = "highlight",
    )
    @Suppress("NAME_SHADOWING")
    val colors = if (highlighted) segmentedColors(flashColor) else colors
    @Suppress("NAME_SHADOWING")
    val modifier = if (highlighted) modifier.bringIntoViewRequester(bring) else modifier
    val titleContent = @Composable {
        CompositionLocalProvider(LocalTextStyle provides MaterialTheme.typography.titleMedium) { title() }
    }
    val descriptionContent = description?.let {
        @Composable { CompositionLocalProvider(LocalTextStyle provides MaterialTheme.typography.bodyMedium) { it() } }
    }
    if (onClick == null) {
        SegmentedListItem(
            content = titleContent,
            shapes = shapes,
            modifier = modifier,
            enabled = enabled,
            leadingContent = startWidget,
            trailingContent = endWidget,
            supportingContent = descriptionContent,
            verticalAlignment = Alignment.CenterVertically,
            colors = colors,
        )
    } else {
        SegmentedListItem(
            onClick = onClick,
            content = titleContent,
            shapes = shapes,
            modifier = modifier,
            enabled = enabled,
            leadingContent = startWidget,
            trailingContent = endWidget,
            supportingContent = descriptionContent,
            verticalAlignment = Alignment.CenterVertically,
            colors = colors,
        )
    }
}

/** The icon at the start of a row, in a 32 dp box as Origami's PreferenceCategory draws it. */
@Composable
internal fun RowIcon(icon: ImageVector, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(32.dp)) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp), tint = tint)
    }
}

private fun iconWidget(icon: ImageVector?): (@Composable () -> Unit)? {
    if (icon == null) return null
    return { RowIcon(icon) }
}

/** A toggle's haptic: Android's toggle on / off feedback, as the system settings give. */
internal fun HapticFeedback.toggle(on: Boolean) =
    performHapticFeedback(if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)

/** Origami's Switch with the check / cross in its thumb; toggling it gives a haptic. */
@Composable
internal fun SettingsSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, enabled: Boolean = true, modifier: Modifier = Modifier) {
    val haptics = LocalHapticFeedback.current
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange?.let { change ->
            { on: Boolean ->
                haptics.toggle(on)
                change(on)
            }
        },
        enabled = enabled,
        modifier = modifier.height(24.dp),
        thumbContent = {
            Icon(
                if (checked) Icons.Filled.Check else Icons.Filled.Close,
                contentDescription = null,
                modifier = Modifier.size(SwitchDefaults.IconSize),
            )
        },
    )
}

/**
 * Origami's SwitchPreference. With [onClick] it is two targets: the row opens a page and the
 * switch, behind a divider, turns the thing on or off.
 */
@Composable
internal fun SwitchPreference(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    icon: ImageVector? = null,
    description: String? = null,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    val haptics = LocalHapticFeedback.current
    PreferenceTemplate(
        title = { Text(label) },
        enabled = enabled,
        description = description?.let { { Text(it) } },
        startWidget = iconWidget(icon),
        highlighted = isHighlighted(label),
        endWidget = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onClick != null) VerticalDivider(Modifier.height(32.dp))
                SettingsSwitch(
                    checked = checked,
                    onCheckedChange = onCheckedChange,
                    enabled = enabled,
                    modifier = Modifier.padding(start = if (onClick != null) 12.dp else 0.dp),
                )
            }
        },
        onClick = {
            if (onClick != null) {
                onClick()
            } else {
                haptics.toggle(!checked)
                onCheckedChange(!checked)
            }
        },
    )
}

/** Origami's ClickablePreference, with an icon and an optional widget at the end. */
@Composable
internal fun ClickablePreference(
    label: String,
    icon: ImageVector? = null,
    subtitle: String? = null,
    enabled: Boolean = true,
    endWidget: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)?,
) {
    PreferenceTemplate(
        title = { Text(label) },
        enabled = enabled,
        description = subtitle?.let { { Text(it) } },
        startWidget = iconWidget(icon),
        endWidget = endWidget,
        highlighted = isHighlighted(label),
        onClick = onClick,
    )
}

/** Origami's PreferenceCategory: an icon, a name and a summary, opening a page. */
@Composable
internal fun PreferenceCategory(
    label: String,
    icon: ImageVector,
    description: String?,
    isSelected: Boolean = false,
    onNavigate: () -> Unit,
) {
    PreferenceTemplate(
        title = {
            Text(label, color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
        },
        description = description?.let { { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis) } },
        startWidget = {
            RowIcon(icon, tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        },
        colors = segmentedColors(
            if (isSelected) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainer,
        ),
        onClick = onNavigate,
    )
}

/** Origami's SliderPreference: the name and value on one line, the slider under them. */
@Composable
internal fun SliderPreference(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    step: Float,
    valueText: (Float) -> String,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    onChange: (Float) -> Unit,
) {
    var current by remember(value) { mutableFloatStateOf(value.coerceIn(valueRange.start, valueRange.endInclusive)) }
    val steps = if (step <= 0f) 0 else (((valueRange.endInclusive - valueRange.start) / step).roundToInt() - 1).coerceAtLeast(0)
    fun snap(v: Float) = if (step <= 0f) v else ((v - valueRange.start) / step).roundToInt() * step + valueRange.start
    PreferenceTemplate(
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(label, modifier = Modifier.weight(1f).padding(end = 8.dp))
                Text(
                    valueText(snap(current)),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        startWidget = iconWidget(icon),
        enabled = enabled,
        highlighted = isHighlighted(label),
        description = {
            Slider(
                value = current,
                enabled = enabled,
                onValueChange = { current = it },
                onValueChangeFinished = { onChange(snap(current)) },
                valueRange = valueRange,
                steps = steps,
                modifier = Modifier.padding(top = 2.dp, bottom = 8.dp).height(24.dp),
            )
        },
    )
}

/** An Int slider (see [SliderPreference]). */
@Composable
internal fun IntSliderPreference(
    label: String,
    value: Int,
    range: IntRange,
    step: Int = 1,
    valueText: (Int) -> String,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    onChange: (Int) -> Unit,
) {
    SliderPreference(
        label = label,
        value = value.toFloat(),
        valueRange = range.first.toFloat()..range.last.toFloat(),
        step = step.toFloat(),
        valueText = { valueText(it.roundToInt()) },
        icon = icon,
        enabled = enabled,
    ) { onChange(it.roundToInt()) }
}

/** Origami's ListPreference: the row shows the choice; tapping opens a sheet of radio buttons. */
@Composable
internal fun ListPreference(
    label: String,
    options: List<Pair<String, String>>,
    selected: String,
    icon: ImageVector? = null,
    description: String? = null,
    enabled: Boolean = true,
    onSelect: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val current = options.firstOrNull { it.first == selected }?.second ?: options.firstOrNull()?.second
    ClickablePreference(
        label = label,
        icon = icon,
        subtitle = listOfNotNull(current, description).joinToString("\n"),
        enabled = enabled,
    ) { open = true }
    if (open) {
        ChoiceSheet(label, options, selected, onDismiss = { open = false }) {
            onSelect(it)
            open = false
        }
    }
}

/** The bottom sheet of radio buttons behind a [ListPreference]. */
@Composable
internal fun ChoiceSheet(
    title: String,
    options: List<Pair<String, String>>,
    selected: String,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(bottom = 16.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            Column(Modifier.verticalScroll(rememberScrollState())) {
                options.forEach { (value, text) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected = value == selected, onClick = { onSelect(value) })
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = value == selected, onClick = null, modifier = Modifier.padding(8.dp))
                        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
        }
    }
}

/** A row listing the chosen options; tapping opens a sheet of checkboxes with Cancel / OK. */
@Composable
internal fun MultiChoicePreference(
    label: String,
    options: List<Pair<String, String>>,
    selected: Set<String>,
    none: String,
    icon: ImageVector? = null,
    summary: String? = null,
    enabled: Boolean = true,
    onSave: (Set<String>) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val labels = options.filter { it.first in selected }.map { it.second }
    ClickablePreference(label = label, icon = icon, subtitle = summary ?: labels.joinToString().ifEmpty { none }, enabled = enabled) {
        if (options.isNotEmpty()) open = true
    }
    if (open) {
        var picked by remember { mutableStateOf(selected) }
        ModalBottomSheet(onDismissRequest = { open = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.padding(bottom = 16.dp)) {
                Text(label, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    options.forEach { (value, text) ->
                        val checked = value in picked
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { picked = if (checked) picked - value else picked + value }
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = checked, onCheckedChange = null, modifier = Modifier.padding(8.dp))
                            Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = { open = false }) {
                        Text(stringResource(android.R.string.cancel))
                    }
                    Spacer(Modifier.size(8.dp))
                    Button(onClick = {
                        onSave(picked)
                        open = false
                    }) { Text(stringResource(android.R.string.ok)) }
                }
            }
        }
    }
}

/** A row that edits one line of text in a dialog. */
@Composable
internal fun TextFieldPreference(
    label: String,
    summary: String,
    initial: String,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    onSave: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    ClickablePreference(label = label, icon = icon, subtitle = summary, enabled = enabled) { open = true }
    if (open) {
        var text by remember { mutableStateOf(initial) }
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(label) },
            text = { OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    onSave(text.trim())
                    open = false
                }) { Text(stringResource(android.R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
}

@Composable
internal fun ConfirmDialog(text: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = {
                onConfirm()
                onDismiss()
            }) { Text(stringResource(android.R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

/** Origami's WarningPreference: an error-coloured note with a warning icon. */
@Composable
internal fun WarningPreference(text: String, onClick: (() -> Unit)? = null) {
    PreferenceTemplate(
        title = {
            CompositionLocalProvider(LocalTextStyle provides MaterialTheme.typography.bodyMedium) {
                Text(text, color = MaterialTheme.colorScheme.error)
            }
        },
        startWidget = { RowIcon(Icons.Rounded.Warning, tint = MaterialTheme.colorScheme.error) },
        onClick = onClick,
    )
}

/**
 * Origami's MainSwitchPreference: a pill-shaped switch row at the top of a page that turns the
 * whole thing on, in primaryContainer while on (as Android's settings do). The page's options
 * ([content]) stay on the page while it is off, so they can be set up first; with
 * [hideContentWhenOff] they show only while it is on.
 */
@Composable
internal fun MainSwitchPreference(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    description: String? = null,
    hideContentWhenOff: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    Column(Modifier.padding(horizontal = 16.dp)) {
        SegmentedListItem(
            onClick = {
                haptics.toggle(!checked)
                onCheckedChange(!checked)
            },
            selected = checked,
            shapes = ListItemDefaults.shapes().copy(
                shape = MaterialTheme.shapes.medium,
                selectedShape = MaterialTheme.shapes.extraLarge,
                pressedShape = CircleShape,
                focusedShape = CircleShape,
                hoveredShape = CircleShape,
            ),
            trailingContent = {
                SettingsSwitch(checked = checked, onCheckedChange = onCheckedChange, modifier = Modifier.padding(16.dp))
            },
            colors = ListItemDefaults.colors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                disabledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            ),
        ) {
            Text(label, style = MaterialTheme.typography.titleMedium)
        }
    }
    if (description != null) {
        Row(Modifier.padding(start = 32.dp, end = 32.dp, top = 8.dp)) {
            Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (hideContentWhenOff) {
        AnimatedVisibility(
            visible = checked,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    }
}

/** One choice of a radio group on the page (Colours, Alarm app, Pollen level): the radio at the start. */
@Composable
internal fun RadioPreference(
    label: String,
    selected: Boolean,
    description: String? = null,
    enabled: Boolean = true,
    highlighted: Boolean = false,
    onClick: () -> Unit,
) {
    PreferenceTemplate(
        title = { Text(label) },
        modifier = Modifier.semantics {
            role = Role.RadioButton
            this.selected = selected
        },
        enabled = enabled,
        description = description?.let { { Text(it) } },
        startWidget = {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(32.dp)) {
                RadioButton(selected = selected, onClick = null, enabled = enabled)
            }
        },
        highlighted = highlighted || isHighlighted(label),
        onClick = onClick,
    )
}

/** A checkbox row (F1's Live card shows): the box at the start, the whole row toggles it. */
@Composable
internal fun CheckboxPreference(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    description: String? = null,
    enabled: Boolean = true,
) {
    val haptics = LocalHapticFeedback.current
    PreferenceTemplate(
        title = { Text(label) },
        modifier = Modifier.semantics { role = Role.Checkbox },
        enabled = enabled,
        description = description?.let { { Text(it) } },
        startWidget = {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(32.dp)) {
                Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
            }
        },
        highlighted = isHighlighted(label),
        onClick = {
            haptics.toggle(!checked)
            onCheckedChange(!checked)
        },
    )
}

/** Where a button sits in a connected row, which picks its shape (Origami's mapping). */
internal enum class SegmentPosition { LEADING, MIDDLE, TRAILING }

/** The first button is leading, the last trailing, the rest middle (a lone button is leading). */
internal fun segmentPosition(index: Int, count: Int): SegmentPosition = when (index) {
    0 -> SegmentPosition.LEADING
    count - 1 -> SegmentPosition.TRAILING
    else -> SegmentPosition.MIDDLE
}

/**
 * Whether every label of a segmented row fits on its button in one line, so none is cut short
 * (Alex, 2 Jan 2027: segmented labels never ellipsise). All sizes in pixels: [rowWidth] is the
 * row's width, [rowPadding] the list item's start + end padding, [gap] the space between buttons,
 * [buttonPadding] a button's start + end content padding and [check] the selected button's check
 * and its gap (reserved on every button, since any of them can be the selected one).
 */
internal fun segmentsFit(labelWidths: List<Int>, rowWidth: Int, rowPadding: Int, gap: Int, buttonPadding: Int, check: Int): Boolean {
    if (labelWidths.isEmpty()) return true
    val n = labelWidths.size
    val button = (rowWidth - rowPadding - gap * (n - 1)) / n
    val room = button - buttonPadding - check
    return labelWidths.all { it <= room }
}

/**
 * A short choice as connected buttons under the row's name (Paging: Taps / Swipe), in
 * Origami's look (`OrigamiSegmentedRow`, design doc D1): a Material 3 expressive connected
 * toggle row, the chosen button filled in `primary` with an 18 dp check (D2), the others in
 * `surfaceContainerHighest`, 40 dp tall and full width.
 *
 * Accessibility stays as Material's segmented buttons had it: the row is a selectable group and
 * each button reads as a radio button with its label and selected state (the toggle button's own
 * checkbox semantics are replaced); each keeps the 48 dp touch target.
 *
 * Labels are never cut short: when any label wouldn't fit its button in one line at the current
 * width and font size ([segmentsFit]), the row is drawn as a [ListPreference] instead. A
 * [description] must not repeat the selected label (the buttons already show it).
 */
@Composable
internal fun SegmentedPreference(
    label: String,
    options: List<Pair<String, String>>,
    selected: String,
    enabled: Boolean = true,
    description: String? = null,
    onSelect: (String) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) { SegmentedOrList(constraints.maxWidth, label, options, selected, enabled, description, onSelect) }
}

@Composable
private fun SegmentedOrList(
    rowWidth: Int,
    label: String,
    options: List<Pair<String, String>>,
    selected: String,
    enabled: Boolean,
    description: String?,
    onSelect: (String) -> Unit,
) {
    // A label that wouldn't fit its button (a long translation, a large font, a narrow screen) is
    // never cut short: the row becomes a list choice (the bottom sheet of radio rows) instead.
    val style = MaterialTheme.typography.labelLarge
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val fits = remember(options, style, density, rowWidth) {
        with(density) {
            segmentsFit(
                labelWidths = options.map { (_, text) -> measurer.measure(text, style = style, maxLines = 1, softWrap = false).size.width },
                rowWidth = rowWidth,
                rowPadding = (SEGMENT_ROW_PADDING * 2).roundToPx(),
                gap = ButtonGroupDefaults.ConnectedSpaceBetween.roundToPx(),
                buttonPadding = (SEGMENT_BUTTON_PADDING * 2 + SEGMENT_SLACK).roundToPx(),
                check = (SEGMENT_CHECK + SEGMENT_CHECK_GAP).roundToPx(),
            )
        }
    }
    if (fits) {
        SegmentedButtonsRow(label, options, selected, enabled, description, onSelect)
    } else {
        ListPreference(label = label, options = options, selected = selected, description = description, enabled = enabled, onSelect = onSelect)
    }
}

/** The list item's own start / end padding around the buttons. */
private val SEGMENT_ROW_PADDING = 16.dp
/** A button's start / end content padding (set on the buttons below, so the fit check matches). */
private val SEGMENT_BUTTON_PADDING = 16.dp
/** The selected button's check and the gap after it (D2). */
private val SEGMENT_CHECK = 18.dp
private val SEGMENT_CHECK_GAP = 6.dp
/** Room for rounding and the connected shapes' inner corners. */
private val SEGMENT_SLACK = 8.dp

@Composable
private fun SegmentedButtonsRow(
    label: String,
    options: List<Pair<String, String>>,
    selected: String,
    enabled: Boolean,
    description: String?,
    onSelect: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    PreferenceTemplate(
        title = { Text(label) },
        enabled = enabled,
        highlighted = isHighlighted(label),
        // A Column, as Enhanced Feed's: the list item's supporting slot overlays its children, so
        // without it the buttons drew on top of the summary (Updates › Update channel).
        description = {
            Column {
                if (description != null) Text(description)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp, bottom = 4.dp)
                        .selectableGroup(),
                ) {
                    options.forEachIndexed { index, (value, text) ->
                        val checked = value == selected
                        val pick = {
                            if (!checked) {
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                onSelect(value)
                            }
                        }
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .semantics(mergeDescendants = true) { contentDescription = text }
                                .selectable(
                                    selected = checked,
                                    enabled = enabled,
                                    role = Role.RadioButton,
                                    interactionSource = null,
                                    indication = null,
                                    onClick = pick,
                                ),
                        ) {
                            ToggleButton(
                                checked = checked,
                                onCheckedChange = { pick() },
                                enabled = enabled,
                                shapes = when (segmentPosition(index, options.size)) {
                                    SegmentPosition.LEADING -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                    SegmentPosition.TRAILING -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                    SegmentPosition.MIDDLE -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                                },
                                colors = ToggleButtonDefaults.colors(
                                    containerColor = colors.surfaceContainerHighest,
                                    contentColor = colors.onSurface,
                                    checkedContainerColor = colors.primary,
                                    checkedContentColor = colors.onPrimary,
                                ),
                                contentPadding = PaddingValues(horizontal = SEGMENT_BUTTON_PADDING),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(40.dp)
                                    // The radio-button semantics on the Box above speak for it.
                                    .clearAndSetSemantics {},
                            ) {
                                if (checked) {
                                    Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(SEGMENT_CHECK))
                                    Spacer(Modifier.width(SEGMENT_CHECK_GAP))
                                }
                                Text(
                                    text = text,
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        },
    )
}
