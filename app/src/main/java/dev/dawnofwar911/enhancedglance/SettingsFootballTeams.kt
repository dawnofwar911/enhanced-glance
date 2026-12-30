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

import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceFootballTeams
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceImages
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceNet
import androidx.datastore.preferences.core.Preferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The followed teams, read from and written to glance_prefs smartspace_football_teams (Enhanced
 * Glance's own list; Enhanced Feed keeps a separate copy for its strip, docs/PLAN.md). Shared by
 * the Football page and its Add a team page. Teams added from search or migrated from the old
 * single-team setting get ESPN's short name and crest filled in; network failures are caught.
 */
private class FootballTeamsEditor(
    private val context: Context,
    private val scope: CoroutineScope,
    private val latest: MutableState<String>,
    private val legacyId: String,
    private val legacyLeague: String,
) {
    fun current() = GlanceFootballTeams.decode(latest.value, legacyId, legacyLeague)

    fun save(list: List<GlanceFootballTeams.Team>) {
        val encoded = GlanceFootballTeams.encode(list)
        latest.value = encoded
        setPref(context, GlancePrefs.footballTeams, encoded)
    }

    /** Fills in ESPN's short name ("Spurs") and crest for a team added from search or migrated. */
    fun backfill(espnId: String) {
        scope.launch {
            val info = try {
                GlanceFootballTeams.parseTeamInfo(GlanceNet.get(context, GlanceFootballTeams.teamUrl(espnId), DAY_MS))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            } ?: return@launch
            val list = current()
            if (list.none { it.espnId == espnId }) return@launch
            save(
                list.map { t ->
                    if (t.espnId != espnId) {
                        t
                    } else {
                        t.copy(
                            name = if (t.name.startsWith("ESPN team ")) info.name else t.name,
                            shortName = t.shortName.ifBlank { info.shortName },
                            logoUrl = t.logoUrl ?: info.logoUrl,
                            national = t.national || info.national,
                        )
                    }
                },
            )
        }
    }
}

@Composable
private fun rememberFootballTeamsEditor(prefs: Preferences): Pair<List<GlanceFootballTeams.Team>, FootballTeamsEditor> {
    val context = LocalContext.current
    val legacyId = prefs[GlancePrefs.footballTeamId]
    val legacyLeague = prefs[GlancePrefs.footballLeague]
    val json = prefs[GlancePrefs.footballTeams]
    // The latest list, written straight away so quick taps build on each other.
    val latest = remember { mutableStateOf(json) }
    LaunchedEffect(json) { latest.value = json }
    val scope = rememberCoroutineScope()
    val editor = remember(legacyId, legacyLeague) { FootballTeamsEditor(context, scope, latest, legacyId, legacyLeague) }
    val teams = remember(json, legacyId, legacyLeague) { GlanceFootballTeams.decode(json, legacyId, legacyLeague) }
    return teams to editor
}

/**
 * Cards › Sport › Football (Origami's GlanceFootballTeamsPreferences, as ported to Enhanced Feed):
 * the main switch, your teams (order is priority; move, edit the card's short name, remove) and
 * Add a team, which opens [FootballAddTeamScreen] through [onAddTeam].
 */
@Composable
internal fun FootballTeamsScreen(onAddTeam: () -> Unit) {
    val prefs = prefsState() ?: return
    val (teams, editor) = rememberFootballTeamsEditor(prefs)
    var editing by remember { mutableStateOf<GlanceFootballTeams.Team?>(null) }

    // A team migrated from the old id setting has no name or crest yet.
    LaunchedEffect(teams.map { it.espnId }) {
        teams.filter { it.name.startsWith("ESPN team ") || it.logoUrl == null }.forEach { editor.backfill(it.espnId) }
    }

    SettingsPage(label = stringResource(R.string.settings_football)) {
        PrefMainSwitch(GlancePrefs.football, prefs, stringResource(R.string.settings_football_switch)) {
            PreferenceGroup(
                heading = stringResource(R.string.settings_group_your_teams),
                description = stringResource(if (teams.isEmpty()) R.string.settings_football_no_teams else R.string.settings_football_note),
            ) {
                teams.forEachIndexed { index, team ->
                    TrackedTeamRow(
                        team = team,
                        canMoveUp = index > 0,
                        canMoveDown = index < teams.lastIndex,
                        onMove = { delta ->
                            val list = teams.toMutableList()
                            val to = (index + delta).coerceIn(0, list.lastIndex)
                            list.add(to, list.removeAt(index))
                            editor.save(list)
                        },
                        onEdit = { editing = team },
                        onRemove = { editor.save(teams.filterNot { it.espnId == team.espnId }) },
                    )
                }
                val full = teams.size >= GlanceFootballTeams.MAX_TEAMS
                ClickablePreference(
                    label = stringResource(R.string.glance_football_add_heading),
                    icon = Icons.Rounded.Add,
                    enabled = !full,
                    onClick = onAddTeam,
                )
            }
        }
    }

    editing?.let { team ->
        ShortNameDialog(
            team = team,
            onDismiss = { editing = null },
            onSave = { name ->
                editor.save(editor.current().map { if (it.espnId == team.espnId) it.copy(shortName = name.trim().take(24)) else it })
                editing = null
            },
        )
    }
}

/**
 * Cards › Sport › Football › Add a team: a debounced ESPN search and, when the search is empty or
 * ESPN's search is down, browsing by league. Every network call is caught: failures show Retry.
 */
@Composable
internal fun FootballAddTeamScreen() {
    val context = LocalContext.current
    val prefs = prefsState() ?: return
    val (teams, editor) = rememberFootballTeamsEditor(prefs)

    var query by rememberSaveable { mutableStateOf("") }
    var league by rememberSaveable { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var result by remember { mutableStateOf<PickerResult>(PickerResult.Idle) }

    LaunchedEffect(query, league, retry) {
        val q = query.trim()
        if (q.length < 2 && league == null) {
            result = PickerResult.Idle
            return@LaunchedEffect
        }
        if (q.length >= 2) delay(SEARCH_DEBOUNCE_MS)
        result = PickerResult.Loading
        result = try {
            PickerResult.Done(if (q.length >= 2) searchTeams(context, q) else browseLeague(context, league!!))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            PickerResult.Failed
        }
    }

    SettingsPage(label = stringResource(R.string.glance_football_add_heading)) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it.take(60) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            singleLine = true,
            shape = MaterialTheme.shapes.large,
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            label = { Text(stringResource(R.string.glance_football_search)) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) {
                        Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.glance_football_clear))
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { retry++ }),
        )

        if (query.trim().length < 2) {
            PreferenceGroupHeading(stringResource(R.string.settings_group_browse))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(horizontal = 16.dp),
            ) {
                GlanceFootballTeams.BROWSE_LEAGUES.forEach { (slug, label) ->
                    FilterChip(
                        selected = league == slug,
                        onClick = { league = if (league == slug) null else slug },
                        label = { Text(label) },
                    )
                }
            }
        }

        when (val r = result) {
            PickerResult.Idle -> Unit
            PickerResult.Loading -> Box(
                Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }
            PickerResult.Failed -> PreferenceGroup {
                PreferenceTemplate(
                    title = { Text(stringResource(R.string.glance_football_error)) },
                    endWidget = { TextButton(onClick = { retry++ }) { Text(stringResource(R.string.glance_football_retry)) } },
                )
            }
            is PickerResult.Done -> if (r.teams.isEmpty()) {
                PreferenceGroupDescription(stringResource(R.string.glance_football_no_results))
            } else {
                val heading = if (query.trim().length >= 2) {
                    stringResource(R.string.settings_search_results)
                } else {
                    GlanceFootballTeams.BROWSE_LEAGUES.firstOrNull { it.first == league }?.second
                }
                PreferenceGroup(heading = heading) {
                    r.teams.forEach { team ->
                        val tracked = teams.any { it.espnId == team.espnId }
                        val full = teams.size >= GlanceFootballTeams.MAX_TEAMS
                        PreferenceTemplate(
                            title = { Text(team.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            description = subtitleOf(team)?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
                            startWidget = { Crest(team.logoUrl) },
                            endWidget = {
                                if (tracked) {
                                    Icon(Icons.Rounded.Check, contentDescription = stringResource(R.string.glance_football_added))
                                } else {
                                    Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.glance_football_add))
                                }
                            },
                            enabled = tracked || !full,
                            onClick = {
                                if (!tracked && !full) {
                                    editor.save(editor.current() + team.copy(subtitle = null))
                                    if (team.shortName.isBlank()) editor.backfill(team.espnId)
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

private sealed interface PickerResult {
    data object Idle : PickerResult
    data object Loading : PickerResult
    data object Failed : PickerResult
    data class Done(val teams: List<GlanceFootballTeams.Team>) : PickerResult
}

/** ESPN's v2 search, then v3 when v2 finds nothing or fails (as Origami's picker does). */
private suspend fun searchTeams(context: Context, query: String): List<GlanceFootballTeams.Team> {
    val first = try {
        GlanceFootballTeams.parseSearchV2(
            GlanceNet.get(context, GlanceFootballTeams.searchUrlV2(query), SEARCH_MAX_AGE_MS, diskCache = false, staleOk = false),
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }
    if (!first.isNullOrEmpty()) return first
    return GlanceFootballTeams.parseSearchV3(
        GlanceNet.get(context, GlanceFootballTeams.searchUrlV3(query), SEARCH_MAX_AGE_MS, diskCache = false, staleOk = false),
    )
}

private suspend fun browseLeague(context: Context, slug: String): List<GlanceFootballTeams.Team> =
    GlanceFootballTeams.parseLeagueTeams(GlanceNet.get(context, GlanceFootballTeams.leagueTeamsUrl(slug), DAY_MS), slug)

@Composable
private fun subtitleOf(team: GlanceFootballTeams.Team): String? {
    val national = stringResource(R.string.glance_football_national)
    return when {
        team.subtitle != null && team.national && !team.subtitle.contains("team", ignoreCase = true) -> "$national · ${team.subtitle}"
        team.subtitle != null -> team.subtitle
        team.national -> national
        else -> null
    }
}

@Composable
private fun TrackedTeamRow(
    team: GlanceFootballTeams.Team,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMove: (Int) -> Unit,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
) {
    val type = stringResource(if (team.national) R.string.glance_football_national else R.string.glance_football_club)
    PreferenceTemplate(
        title = { Text(team.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        description = {
            Text(
                stringResource(R.string.glance_football_card_name, team.shortName.ifBlank { team.name }, type),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        startWidget = { Crest(team.logoUrl) },
        endWidget = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TeamButton(Icons.Rounded.ArrowUpward, stringResource(R.string.glance_football_move_up), canMoveUp) { onMove(-1) }
                TeamButton(Icons.Rounded.ArrowDownward, stringResource(R.string.glance_football_move_down), canMoveDown) { onMove(1) }
                TeamButton(Icons.Rounded.Edit, stringResource(R.string.glance_football_edit_short_name), true, onEdit)
                TeamButton(Icons.Rounded.Close, stringResource(R.string.glance_football_remove), true, onRemove)
            }
        },
        onClick = onEdit,
    )
}

@Composable
private fun TeamButton(icon: ImageVector, description: String, enabled: Boolean, onClick: () -> Unit) {
    // The default 48 dp touch target (it was 36 dp).
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(icon, contentDescription = description, modifier = Modifier.size(20.dp))
    }
}

/** The team's crest from ESPN (cached by GlanceImages, as the football card's are), or a plain disc. */
@Composable
private fun Crest(url: String?) {
    val context = LocalContext.current
    val bitmap by produceState<ImageBitmap?>(initialValue = null, url) {
        value = runCatching {
            GlanceImages.load(context, url)?.loadDrawable(context)?.toBitmap()?.asImageBitmap()
        }.getOrNull()
    }
    val modifier = Modifier
        .size(32.dp)
        .clip(CircleShape)
        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
    val image = bitmap
    if (image == null) {
        Box(modifier)
    } else {
        Image(image, contentDescription = null, modifier = modifier)
    }
}

@Composable
private fun ShortNameDialog(
    team: GlanceFootballTeams.Team,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var text by rememberSaveable(team.espnId) { mutableStateOf(team.shortName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(team.name) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(24) },
                singleLine = true,
                label = { Text(stringResource(R.string.glance_football_short_name)) },
                placeholder = { Text(team.name) },
            )
        },
        confirmButton = { TextButton(onClick = { onSave(text) }) { Text(stringResource(android.R.string.ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

private const val SEARCH_DEBOUNCE_MS = 400L
private const val SEARCH_MAX_AGE_MS = 10 * 60_000L
private const val DAY_MS = 24 * 60 * 60_000L
