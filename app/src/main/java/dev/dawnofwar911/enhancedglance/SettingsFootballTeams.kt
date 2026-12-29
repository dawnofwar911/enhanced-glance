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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceFootballTeams
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceImages
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceNet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Origami's GlanceFootballTeamsPreferences, as ported to Enhanced Feed (FootballTeamsSettings.kt
 * there): your teams at the top (order is priority; move, edit the card's short name, remove);
 * below, a debounced ESPN search and, when the search is empty or ESPN's search is down, browsing
 * by league. Teams added from search or migrated from the old single-team setting get ESPN's
 * short name and crest filled in. Every network call is caught: failures show Retry.
 *
 * The list is Enhanced Glance's own (glance_prefs smartspace_football_teams); Enhanced Feed keeps
 * a separate copy for its strip (docs/PLAN.md, built-in Glance hand-over).
 */
@Composable
internal fun FootballTeamsScreen() {
    val context = LocalContext.current
    val prefs = prefsState() ?: return
    val legacyId = prefs[GlancePrefs.footballTeamId]
    val legacyLeague = prefs[GlancePrefs.footballLeague]
    val json = prefs[GlancePrefs.footballTeams]
    // The latest list, written straight away so quick taps build on each other.
    val latest = remember { mutableStateOf(json) }
    LaunchedEffect(json) { latest.value = json }
    val teams = remember(json, legacyId, legacyLeague) { GlanceFootballTeams.decode(json, legacyId, legacyLeague) }
    val scope = rememberCoroutineScope()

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

    // A team migrated from the old id setting has no name or crest yet.
    LaunchedEffect(teams.map { it.espnId }) {
        teams.filter { it.name.startsWith("ESPN team ") || it.logoUrl == null }.forEach { backfill(it.espnId) }
    }

    var query by rememberSaveable { mutableStateOf("") }
    var league by rememberSaveable { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var result by remember { mutableStateOf<PickerResult>(PickerResult.Idle) }
    var editing by remember { mutableStateOf<GlanceFootballTeams.Team?>(null) }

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

    Column(
        Modifier
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 16.dp),
    ) {
        Text(
            stringResource(R.string.glance_football_teams),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(horizontal = 24.dp),
        )
        if (teams.isEmpty()) {
            Text(stringResource(R.string.glance_football_no_teams), modifier = Modifier.padding(16.dp))
        } else {
            Heading(stringResource(R.string.glance_football_your_teams))
            teams.forEachIndexed { index, team ->
                TrackedTeamRow(
                    team = team,
                    canMoveUp = index > 0,
                    canMoveDown = index < teams.lastIndex,
                    onMove = { delta ->
                        val list = teams.toMutableList()
                        val to = (index + delta).coerceIn(0, list.lastIndex)
                        list.add(to, list.removeAt(index))
                        save(list)
                    },
                    onEdit = { editing = team },
                    onRemove = { save(teams.filterNot { it.espnId == team.espnId }) },
                )
            }
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it.take(60) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            singleLine = true,
            label = { Text(stringResource(R.string.glance_football_search)) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    TextButton(onClick = { query = "" }) { Text(stringResource(R.string.glance_football_clear)) }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { retry++ }),
        )

        if (query.trim().length < 2) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(
                    stringResource(R.string.glance_football_browse),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlanceFootballTeams.BROWSE_LEAGUES.forEach { (slug, label) ->
                        FilterChip(
                            selected = league == slug,
                            onClick = { league = if (league == slug) null else slug },
                            label = { Text(label) },
                        )
                    }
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
            PickerResult.Failed -> ListItem(
                headlineContent = { Text(stringResource(R.string.glance_football_error)) },
                trailingContent = { TextButton(onClick = { retry++ }) { Text(stringResource(R.string.glance_football_retry)) } },
            )
            is PickerResult.Done -> if (r.teams.isEmpty()) {
                Text(stringResource(R.string.glance_football_no_results), modifier = Modifier.padding(16.dp))
            } else {
                r.teams.forEach { team ->
                    val tracked = teams.any { it.espnId == team.espnId }
                    val full = teams.size >= GlanceFootballTeams.MAX_TEAMS
                    val enabled = tracked || !full
                    ListItem(
                        headlineContent = { Text(team.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = subtitleOf(team)?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
                        leadingContent = { Crest(team.logoUrl) },
                        trailingContent = {
                            Text(stringResource(if (tracked) R.string.glance_football_added else R.string.glance_football_add))
                        },
                        modifier = Modifier.clickable(enabled = enabled) {
                            if (!tracked && !full) {
                                save(current() + team.copy(subtitle = null))
                                if (team.shortName.isBlank()) backfill(team.espnId)
                            }
                        },
                    )
                }
            }
        }
    }

    editing?.let { team ->
        ShortNameDialog(
            team = team,
            onDismiss = { editing = null },
            onSave = { name ->
                save(current().map { if (it.espnId == team.espnId) it.copy(shortName = name.trim().take(24)) else it })
                editing = null
            },
        )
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
    ListItem(
        headlineContent = { Text(team.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Text(
                stringResource(R.string.glance_football_card_name, team.shortName.ifBlank { team.name }, type),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        leadingContent = { Crest(team.logoUrl) },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlyphButton("↑", stringResource(R.string.glance_football_move_up), canMoveUp) { onMove(-1) }
                GlyphButton("↓", stringResource(R.string.glance_football_move_down), canMoveDown) { onMove(1) }
                GlyphButton("✎", stringResource(R.string.glance_football_edit_short_name), true, onEdit)
                GlyphButton("✕", stringResource(R.string.glance_football_remove), true, onRemove)
            }
        },
    )
}

@Composable
private fun GlyphButton(glyph: String, description: String, enabled: Boolean, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.semantics { contentDescription = description },
    ) { Text(glyph) }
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
