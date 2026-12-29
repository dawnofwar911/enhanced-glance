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

package dev.dawnofwar911.enhancedglance

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.Preferences
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceCast
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceHomeAssistant
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlancePreview
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceWarnings
import dev.dawnofwar911.enhancedglance.smartspace.glance.HomeAssistantCredentials
import dev.dawnofwar911.enhancedglance.smartspace.glance.OctopusCredentials
import dev.dawnofwar911.enhancedglance.smartspace.glance.PermissionRequestActivity
import dev.dawnofwar911.enhancedglance.smartspace.glance.googlehome.GoogleHomeCredentials
import dev.dawnofwar911.enhancedglance.smartspace.glance.googlehome.GoogleHomeSignInActivity
import dev.dawnofwar911.enhancedglance.smartspace.glance.googlehome.GoogleHomeTimers
import dev.dawnofwar911.enhancedglance.smartspace.provider.GoogleHomeTimerProvider
import dev.dawnofwar911.enhancedglance.smartspace.provider.WeatherWarningProvider
import dev.dawnofwar911.enhancedglance.widget.GlanceWidgetProvider
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/*
 * Origami's remaining At a Glance settings (SmartspacePreferences, GlanceHomeAssistantPreferences,
 * GlanceSources2Preferences, GlanceLeaveByPreferences, GlancePreviewPreferences), with the same
 * keys, wording and ranges, drawn with this app's simple rows.
 */

/** Origami's HouseNowPlayingPreferences: under the Now Playing switch. */
@Composable
internal fun HouseNowPlayingSection(prefs: Preferences, tick: Int) {
    val context = LocalContext.current
    val credentials = remember { HomeAssistantCredentials.get(context) }
    val config by credentials.config.collectAsState()
    val haConfigured = config?.complete == true
    val include = prefs[GlancePrefs.houseNowPlaying]
    val cast = prefs[GlancePrefs.houseCast]
    Column(Modifier.padding(start = 16.dp)) {
        SwitchRow(
            stringResource(R.string.glance_house_include),
            stringResource(R.string.glance_house_include_description),
            include,
        ) { setPref(context, GlancePrefs.houseNowPlaying, it) }
        if (include) {
            SwitchRow(
                stringResource(R.string.glance_house_source_cast),
                stringResource(R.string.glance_house_source_cast_description),
                cast,
            ) { setPref(context, GlancePrefs.houseCast, it) }
            if (cast) LocalNetworkPermissionRow(tick)
            SwitchRow(
                stringResource(R.string.glance_house_source_ha),
                stringResource(if (haConfigured) R.string.glance_house_source_ha_description else R.string.glance_house_source_ha_setup),
                prefs[GlancePrefs.houseHomeAssistant],
            ) { setPref(context, GlancePrefs.houseHomeAssistant, it) }
            HouseIgnoreRow(prefs, scanCast = cast)
        }
    }
}

/** Android 17 asks for "Nearby devices" before an app can reach the Wi-Fi's devices; offered when missing. */
@Composable
internal fun LocalNetworkPermissionRow(tick: Int) {
    if (!GoogleHomeTimerProvider.needsLocalNetworkPermission()) return
    val context = LocalContext.current
    val granted = remember(tick) { GoogleHomeTimerProvider.hasLocalNetworkPermission(context) }
    if (granted) return
    ClickRow(stringResource(R.string.glance_house_permission), stringResource(R.string.glance_house_permission_description)) {
        runCatching {
            context.startActivity(
                PermissionRequestActivity.intent(context, GoogleHomeTimerProvider.PERMISSION_LOCAL_NETWORK)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}

/** Which devices at home to leave out (any Yoto is left out unless ticked off). */
@Composable
private fun HouseIgnoreRow(prefs: Preferences, scanCast: Boolean) {
    val context = LocalContext.current
    val ignored = prefs[GlancePrefs.houseIgnored]
    val allowed = prefs[GlancePrefs.houseAllowed]
    val haDiscovered by GlanceHomeAssistant.discovered.collectAsState()
    val castDiscovered by GlanceCast.discovered.collectAsState()
    val castLabel = stringResource(R.string.glance_house_source_label_cast)
    val discovered = remember(haDiscovered, castDiscovered, castLabel) {
        castDiscovered.map { (id, name) -> Triple(id, name, castLabel) } +
            haDiscovered.map { (id, name) -> Triple(id, name, id) }
    }
    LaunchedEffect(scanCast) {
        if (scanCast) runCatching { GlanceCast.scan(context) }
    }
    fun isIgnored(id: String, name: String) = id in ignored || (GlanceHomeAssistant.isYoto(id, name) && id !in allowed)
    val ignoredNames = discovered.filter { (id, name) -> isIgnored(id, name) }.map { it.second }.distinct()
    var open by remember { mutableStateOf(false) }
    ClickRow(
        stringResource(R.string.glance_house_ignore),
        ignoredNames.joinToString().ifEmpty { stringResource(R.string.glance_house_ignore_none) },
    ) { open = true }
    if (open) {
        var selected by remember { mutableStateOf(discovered.filter { (id, name) -> isIgnored(id, name) }.map { it.first }.toSet()) }
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(stringResource(R.string.glance_house_ignore)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (discovered.isEmpty()) Text(stringResource(R.string.glance_house_ignore_empty))
                    discovered.forEach { (id, name, source) ->
                        val checked = id in selected
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { selected = if (checked) selected - id else selected + id }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = checked, onCheckedChange = null)
                            Column(Modifier.padding(start = 8.dp)) {
                                Text(name)
                                Text(source, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val ids = discovered.map { it.first }.toSet()
                    val yoto = discovered.filter { (id, name) -> GlanceHomeAssistant.isYoto(id, name) }.map { it.first }
                    setPref(context, GlancePrefs.houseIgnored, (ignored - ids) + selected)
                    setPref(context, GlancePrefs.houseAllowed, (allowed - ids) + yoto.filter { it !in selected })
                    open = false
                }) { Text(stringResource(R.string.glance_house_done)) }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
}

/** Origami's GoogleHomeSpeakerPreferences: sign in to read the speakers' timers, or sign out. */
@Composable
internal fun GoogleHomeSection() {
    val context = LocalContext.current
    val credentials = remember { GoogleHomeCredentials.get(context) }
    val signedIn by credentials.signedIn.collectAsState()
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf(false) }
    Heading(stringResource(R.string.google_home_speakers))
    if (signedIn) {
        ClickRow(stringResource(R.string.google_home_sign_out), stringResource(R.string.google_home_sign_out_description)) { confirm = true }
    } else {
        ClickRow(stringResource(R.string.google_home_sign_in), stringResource(R.string.google_home_sign_in_description)) {
            context.startActivity(Intent(context, GoogleHomeSignInActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
    if (confirm) {
        ConfirmDialog(stringResource(R.string.google_home_sign_out_confirm), { confirm = false }) {
            scope.launch {
                GlancePrefs.get(context).set(GlancePrefs.googleHomeTimers, false)
                GoogleHomeTimers.get(context).reset()
                credentials.signOut()
                GlanceWidgetProvider.requestUpdate(context)
            }
        }
    }
}

/** Origami's GlanceHomeAssistantPreferences: URL, token, status, forget. */
@Composable
internal fun HomeAssistantSection() {
    val context = LocalContext.current
    val credentials = remember { HomeAssistantCredentials.get(context) }
    val config by credentials.config.collectAsState()
    val reachable by GlanceHomeAssistant.reachable.collectAsState()
    val discovered by GlanceHomeAssistant.discovered.collectAsState()
    val scope = rememberCoroutineScope()
    val configured = config?.complete == true
    LaunchedEffect(config) {
        if (configured) runCatching { GlanceHomeAssistant.check(context) }
    }
    Heading(stringResource(R.string.glance_ha_heading))
    val urlHint = stringResource(R.string.glance_ha_url_hint)
    TextRow(
        stringResource(R.string.glance_ha_url),
        config?.baseUrl.orEmpty().ifBlank { urlHint },
        initial = config?.baseUrl.orEmpty(),
    ) { credentials.save(baseUrl = it, token = null) }
    // The token is never put back in the field or shown whole.
    TextRow(
        stringResource(R.string.glance_ha_token),
        config?.token?.takeIf { it.isNotEmpty() }?.let { credentials.maskedToken() } ?: stringResource(R.string.glance_ha_token_description),
        initial = "",
    ) { credentials.save(baseUrl = null, token = it) }
    if (configured) {
        ClickRow(
            stringResource(R.string.glance_ha_status),
            when (reachable) {
                true -> stringResource(R.string.glance_ha_status_connected, discovered.size)
                false -> stringResource(R.string.glance_ha_status_failed)
                null -> stringResource(R.string.glance_ha_status_checking)
            },
        ) { scope.launch { runCatching { GlanceHomeAssistant.check(context) } } }
    }
    if (config != null) {
        var confirm by remember { mutableStateOf(false) }
        ClickRow(stringResource(R.string.glance_ha_forget)) { confirm = true }
        if (confirm) ConfirmDialog(stringResource(R.string.glance_ha_forget_confirm), { confirm = false }) { credentials.clear() }
    }
}

/** Origami's GlancePreviewPreferences: a sample of every source for two minutes. */
@Composable
internal fun PreviewSection(prefs: Preferences) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val active = prefs[GlancePrefs.previewUntil] > System.currentTimeMillis()
    Heading(stringResource(R.string.smartspace_preview_heading))
    SwitchRow(
        stringResource(R.string.smartspace_preview_cards),
        stringResource(R.string.smartspace_preview_cards_description),
        active,
    ) { on ->
        scope.launch {
            if (on) GlancePreview.start(context) else GlancePreview.stop(context)
            GlanceWidgetProvider.requestUpdate(context)
        }
    }
}

/** Origami's GlanceSources2Preferences: Octopus Energy and the Met Office region (football is its own row). */
@Composable
internal fun Sources2Section(prefs: Preferences) {
    val octopus = prefs[GlancePrefs.octopus]
    val warnings = prefs[GlancePrefs.weatherWarnings]
    if (!octopus && !warnings) return
    val context = LocalContext.current
    Heading(stringResource(R.string.glance_sources2_heading))
    if (octopus) {
        val credentials = remember { OctopusCredentials.get(context) }
        val config by credentials.config.collectAsState()
        val notSet = stringResource(R.string.glance_octopus_not_set)
        // The key is never put back in the field or shown whole.
        TextRow(
            stringResource(R.string.glance_octopus_api_key),
            config?.apiKey?.takeIf { it.isNotEmpty() }?.let { credentials.maskedKey() } ?: notSet,
            initial = "",
        ) { credentials.save(apiKey = it, account = null); GlanceWidgetProvider.requestRefresh(context) }
        TextRow(
            stringResource(R.string.glance_octopus_account),
            config?.account.orEmpty().ifBlank { notSet },
            initial = config?.account.orEmpty(),
        ) { credentials.save(apiKey = null, account = it); GlanceWidgetProvider.requestRefresh(context) }
        FloatSliderRow(stringResource(R.string.glance_octopus_cheap_threshold), prefs[GlancePrefs.octopusCheapPence], 0f, 30f, 0.5f, "p") {
            setPref(context, GlancePrefs.octopusCheapPence, it)
        }
        FloatSliderRow(stringResource(R.string.glance_octopus_peak_threshold), prefs[GlancePrefs.octopusPeakPence], 15f, 60f, 1f, "p") {
            setPref(context, GlancePrefs.octopusPeakPence, it)
        }
        if (config != null) {
            var confirm by remember { mutableStateOf(false) }
            ClickRow(stringResource(R.string.glance_octopus_forget)) { confirm = true }
            if (confirm) ConfirmDialog(stringResource(R.string.glance_octopus_forget_confirm), { confirm = false }) { credentials.clear() }
        }
    }
    if (warnings) {
        var open by remember { mutableStateOf(false) }
        val options = listOf(GlanceWarnings.REGION_AUTO to stringResource(R.string.metoffice_region_auto)) +
            GlanceWarnings.Region.values().map { it.code to stringResource(WeatherWarningProvider.regionName(it)) }
        val current = prefs[GlancePrefs.weatherWarningRegion]
        ClickRow(stringResource(R.string.metoffice_region), options.firstOrNull { it.first == current }?.second ?: options[0].second) { open = true }
        if (open) {
            ChoiceDialog(stringResource(R.string.metoffice_region), options, current, { open = false }) {
                setPref(context, GlancePrefs.weatherWarningRegion, it)
                open = false
            }
        }
    }
}

/** Origami's GlanceLeaveByPreferences: buffer and travel mode, while leave-by is on. */
@Composable
internal fun LeaveBySection(prefs: Preferences) {
    if (!prefs[GlancePrefs.leaveBy]) return
    val context = LocalContext.current
    Heading(stringResource(R.string.glance_leave_by_heading))
    val unit = stringResource(R.string.glance_leave_by_minutes_unit)
    SliderRow(
        stringResource(R.string.glance_leave_by_buffer),
        prefs[GlancePrefs.leaveByBufferMinutes].coerceIn(0, 45) / 5,
        0..9,
        { "${it * 5} $unit" },
    ) { setPref(context, GlancePrefs.leaveByBufferMinutes, it * 5) }
    var open by remember { mutableStateOf(false) }
    val modes = listOf("driving" to stringResource(R.string.glance_leave_by_mode_driving))
    val mode = prefs[GlancePrefs.leaveByMode]
    ClickRow(stringResource(R.string.glance_leave_by_mode), modes.firstOrNull { it.first == mode }?.second ?: modes[0].second) { open = true }
    if (open) {
        ChoiceDialog(stringResource(R.string.glance_leave_by_mode), modes, mode, { open = false }) {
            setPref(context, GlancePrefs.leaveByMode, it)
            open = false
        }
    }
}

/** Origami's SmartspaceDateAndTimePreferences: date, calendar, time and its format. */
@Composable
internal fun DateAndTimeSection(prefs: Preferences) {
    val context = LocalContext.current
    val showDate = prefs[GlancePrefs.showDate]
    val showTime = prefs[GlancePrefs.showTime]
    // At least one of the two stays on.
    val minimum = !showDate || !showTime
    Heading(stringResource(R.string.smartspace_date_and_time))
    SwitchRow(stringResource(R.string.smartspace_date), checked = showDate) {
        if (it || !minimum) setPref(context, GlancePrefs.showDate, it)
    }
    if (showDate) {
        var open by remember { mutableStateOf(false) }
        val calendars = listOf(
            "gregorian" to stringResource(R.string.smartspace_calendar_gregorian),
            "persian" to stringResource(R.string.smartspace_calendar_persian),
            "lunar" to stringResource(R.string.smartspace_calendar_lunar),
        )
        val calendar = prefs[GlancePrefs.calendar]
        ClickRow(stringResource(R.string.smartspace_calendar), calendars.firstOrNull { it.first == calendar }?.second ?: calendars[0].second, indent = true) {
            open = true
        }
        if (open) {
            ChoiceDialog(stringResource(R.string.smartspace_calendar), calendars, calendar, { open = false }) {
                setPref(context, GlancePrefs.calendar, it)
                open = false
            }
        }
    }
    SwitchRow(stringResource(R.string.smartspace_time), checked = showTime) {
        if (it || !minimum) setPref(context, GlancePrefs.showTime, it)
    }
    if (showTime) {
        var open by remember { mutableStateOf(false) }
        val formats = listOf(
            "system" to stringResource(R.string.smartspace_time_follow_system),
            "12_hour_format" to stringResource(R.string.smartspace_time_12_hour_format),
            "24_hour_format" to stringResource(R.string.smartspace_time_24_hour_format),
        )
        val format = prefs[GlancePrefs.timeFormat]
        ClickRow(stringResource(R.string.smartspace_time_format), formats.firstOrNull { it.first == format }?.second ?: formats[0].second, indent = true) {
            open = true
        }
        if (open) {
            ChoiceDialog(stringResource(R.string.smartspace_time_format), formats, format, { open = false }) {
                setPref(context, GlancePrefs.timeFormat, it)
                open = false
            }
        }
    }
}

/** A row that edits a line of text in a dialog. */
@Composable
internal fun TextRow(title: String, description: String, initial: String, onSave: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ClickRow(title, description) { open = true }
    if (open) {
        var text by remember { mutableStateOf(initial) }
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(title) },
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

@Composable
internal fun FloatSliderRow(title: String, value: Float, min: Float, max: Float, step: Float, unit: String, onChange: (Float) -> Unit) {
    var current by remember(value) { mutableStateOf(value.coerceIn(min, max)) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text("${"%.1f".format(current).removeSuffix(".0")}$unit", style = MaterialTheme.typography.bodyMedium)
        Slider(
            value = current,
            onValueChange = { current = ((it - min) / step).roundToInt() * step + min },
            onValueChangeFinished = { onChange(current) },
            valueRange = min..max,
            steps = (((max - min) / step).roundToInt() - 1).coerceAtLeast(0),
        )
    }
}

