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
@file:OptIn(ExperimentalMaterial3Api::class)

package dev.dawnofwar911.enhancedglance

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.Preferences
import dev.dawnofwar911.enhancedglance.countdown.Countdowns
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID

/*
 * Cards › Calendar & travel › Countdowns: your own named dates (Countdowns). The main switch,
 * the list (tap one to edit or delete it), Add a countdown, and how many days before a date its
 * card starts showing. Adding the first countdown turns the card on.
 */

/** "2 countdowns · next: Holiday in 12 days", or "None yet". */
@Composable
internal fun countdownsSummary(prefs: Preferences): String {
    val list = Countdowns.decode(prefs[GlancePrefs.countdownList])
    if (list.isEmpty()) return stringResource(R.string.countdown_summary_none)
    val today = LocalDate.now()
    val next = Countdowns.sortedForList(list, today).firstOrNull()?.takeIf { Countdowns.daysUntil(it, today) != null }
    val count = pluralStringResource(R.plurals.countdown_summary_count, list.size, list.size)
    return if (next == null) count else count + " · " + stringResource(R.string.countdown_summary_next, next.label, daysText(Countdowns.daysUntil(next, today) ?: 0))
}

@Composable
private fun daysText(days: Long): String = when (days) {
    0L -> stringResource(R.string.countdown_in_today)
    1L -> stringResource(R.string.countdown_in_tomorrow)
    else -> pluralStringResource(R.plurals.countdown_in_days, days.toInt(), days.toInt())
}

@Composable
internal fun CountdownsPage() {
    val context = LocalContext.current
    val prefs = prefsState() ?: return
    val list = Countdowns.decode(prefs[GlancePrefs.countdownList])
    val today = LocalDate.now()
    var editing by remember { mutableStateOf<Countdowns.Countdown?>(null) }
    var adding by remember { mutableStateOf(false) }

    fun save(updated: List<Countdowns.Countdown>, turnOn: Boolean) {
        setPref(context, GlancePrefs.countdownList, Countdowns.encode(updated))
        if (turnOn) setPref(context, GlancePrefs.countdowns, true)
    }

    SettingsPage(label = stringResource(R.string.smartspace_countdowns)) {
        PrefMainSwitch(
            GlancePrefs.countdowns,
            prefs,
            stringResource(R.string.countdown_switch),
            description = stringResource(R.string.countdown_description),
        ) {
            PreferenceGroup(heading = stringResource(R.string.countdown_list_heading)) {
                Countdowns.sortedForList(list, today).forEach { c ->
                    val days = Countdowns.daysUntil(c, today)
                    val next = Countdowns.nextOccurrence(c, today) ?: c.date
                    val parts = listOfNotNull(
                        formatDate(context, next),
                        stringResource(R.string.countdown_yearly).takeIf { c.yearly },
                        if (days == null) stringResource(R.string.countdown_passed) else daysText(days),
                    )
                    ClickablePreference(
                        label = c.label,
                        icon = Icons.Rounded.Event,
                        subtitle = parts.joinToString(" · "),
                    ) { editing = c }
                }
                ClickablePreference(
                    label = stringResource(R.string.countdown_add),
                    icon = Icons.Rounded.Add,
                    subtitle = stringResource(R.string.countdown_add_description),
                ) { adding = true }
            }
            PreferenceGroup(
                heading = stringResource(R.string.settings_group_on_the_widget),
                description = stringResource(R.string.countdown_lead_note),
            ) {
                val lead = prefs[GlancePrefs.countdownLeadDays]
                ListPreference(
                    label = stringResource(R.string.countdown_lead),
                    options = (Countdowns.LEAD_DAYS + lead).distinct().sorted().map { d ->
                        d.toString() to pluralStringResource(R.plurals.countdown_lead_days, d, d)
                    },
                    selected = lead.toString(),
                    icon = Icons.Rounded.HourglassTop,
                ) { setPref(context, GlancePrefs.countdownLeadDays, it.toInt()) }
            }
        }
    }

    if (adding) {
        CountdownDialog(
            initial = null,
            onDismiss = { adding = false },
            onSave = { c ->
                save(Countdowns.upsert(list, c), turnOn = Countdowns.turnsOnWhenAdding(list))
                adding = false
            },
            onDelete = null,
        )
    }
    editing?.let { c ->
        CountdownDialog(
            initial = c,
            onDismiss = { editing = null },
            onSave = { updated ->
                save(Countdowns.upsert(list, updated), turnOn = false)
                editing = null
            },
            onDelete = {
                save(Countdowns.remove(list, c.id), turnOn = false)
                editing = null
            },
        )
    }
}

@Suppress("UNUSED_PARAMETER")
private fun formatDate(context: android.content.Context, date: LocalDate): String {
    val pattern = DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), "d MMM yyyy")
    return date.format(DateTimeFormatter.ofPattern(pattern))
}

/** Add or edit one countdown: name, date, every year, emoji; Delete when editing. */
@Composable
private fun CountdownDialog(
    initial: Countdowns.Countdown?,
    onDismiss: () -> Unit,
    onSave: (Countdowns.Countdown) -> Unit,
    onDelete: (() -> Unit)?,
) {
    val context = LocalContext.current
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var emoji by remember { mutableStateOf(initial?.emoji.orEmpty()) }
    var yearly by remember { mutableStateOf(initial?.yearly ?: false) }
    var date by remember { mutableStateOf(initial?.date ?: LocalDate.now().plusDays(7)) }
    var picking by remember { mutableStateOf(false) }
    val cleanName = Countdowns.cleanName(name)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (initial == null) R.string.countdown_add else R.string.countdown_edit)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(Countdowns.MAX_NAME) },
                    label = { Text(stringResource(R.string.countdown_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(onClick = { picking = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.countdown_date_value, formatDate(context, date)))
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.countdown_repeat_yearly), modifier = Modifier.weight(1f))
                    Switch(checked = yearly, onCheckedChange = { yearly = it })
                }
                OutlinedTextField(
                    value = emoji,
                    onValueChange = { emoji = it.take(Countdowns.MAX_EMOJI_CHARS) },
                    label = { Text(stringResource(R.string.countdown_emoji)) },
                    placeholder = { Text("🎉") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (onDelete != null) {
                    TextButton(onClick = onDelete, modifier = Modifier.padding(top = 4.dp)) {
                        Text(stringResource(R.string.countdown_delete))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = cleanName != null,
                onClick = {
                    cleanName?.let { n ->
                        onSave(
                            Countdowns.Countdown(
                                id = initial?.id ?: UUID.randomUUID().toString(),
                                name = n,
                                date = date,
                                yearly = yearly,
                                emoji = Countdowns.cleanEmoji(emoji),
                            ),
                        )
                    }
                },
            ) { Text(stringResource(R.string.countdown_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )

    if (picking) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { date = LocalDate.ofEpochDay(Math.floorDiv(it, 86_400_000L)) }
                    picking = false
                }) { Text(stringResource(android.R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { picking = false }) { Text(stringResource(android.R.string.cancel)) } },
        ) {
            DatePicker(state = state)
        }
    }
}
