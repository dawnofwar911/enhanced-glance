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

package dev.dawnofwar911.enhancedglance.f1

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.f1.core.F1DriverStanding
import dev.dawnofwar911.enhancedglance.f1.core.F1Follow
import dev.dawnofwar911.enhancedglance.f1.core.F1Live
import dev.dawnofwar911.enhancedglance.f1.core.F1TeamStanding

/**
 * The F1 card's "Standings in Enhanced Glance" tap: the session's running order (live, or the
 * last one followed), and the drivers' and teams' championships from Jolpica.
 */
class F1StandingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setTitle(R.string.f1_standings_title)
        setContent {
            val ctx = LocalContext.current
            val scheme = if (isSystemInDarkTheme()) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
            MaterialTheme(colorScheme = scheme) {
                Surface(Modifier.fillMaxSize()) { StandingsScreen() }
            }
        }
    }
}

private sealed interface Loaded<out T> {
    data object Loading : Loaded<Nothing>
    data object Failed : Loaded<Nothing>
    data class Done<T>(val value: T) : Loaded<T>
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StandingsScreen() {
    val context = LocalContext.current
    val version by F1LiveHub.version.collectAsState()
    val follow by produceState(F1Follow()) { value = F1Config.read(context).follow }
    val live: F1Live? = remember(version, follow) { F1LiveHub.live(context, follow) }
    var tab by remember { mutableIntStateOf(if (live != null) 0 else 1) }
    var drivers by remember { mutableStateOf<Loaded<List<F1DriverStanding>>>(Loaded.Loading) }
    var teams by remember { mutableStateOf<Loaded<List<F1TeamStanding>>>(Loaded.Loading) }
    LaunchedEffect(Unit) {
        val d = F1Repository.driverStandings(context, network = true)
        drivers = if (d.isEmpty()) Loaded.Failed else Loaded.Done(d)
        val t = F1Repository.teamStandings(context, network = true)
        teams = if (t.isEmpty()) Loaded.Failed else Loaded.Done(t)
    }
    Column(Modifier.safeDrawingPadding()) {
        Text(
            stringResource(R.string.f1_standings_title),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
        )
        val titles = listOf(R.string.f1_standings_session, R.string.f1_standings_drivers, R.string.f1_standings_teams)
        PrimaryTabRow(selectedTabIndex = tab) {
            titles.forEachIndexed { i, title -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(stringResource(title)) }) }
        }
        when (tab) {
            0 -> SessionList(live)
            1 -> Rows(drivers) { list ->
                items(list) { d ->
                    val followed = follow.matches(d.code, d.number, d.team)
                    StandingRow(
                        position = d.position,
                        title = "${d.givenName} ${d.familyName}",
                        subtitle = d.team,
                        trailing = stringResource(R.string.f1_standings_points, d.points),
                        bold = followed,
                    )
                }
            }
            else -> Rows(teams) { list ->
                items(list) { t ->
                    StandingRow(t.position, t.name, null, stringResource(R.string.f1_standings_points, t.points), bold = follow.teams.any { F1Follow.teamKey(it) == F1Follow.teamKey(t.name) })
                }
            }
        }
    }
}

@Composable
private fun SessionList(live: F1Live?) {
    if (live == null || live.order.isEmpty()) {
        Text(stringResource(R.string.f1_standings_no_session), modifier = Modifier.padding(16.dp))
        return
    }
    val context = LocalContext.current
    LazyColumn {
        item {
            val header = listOfNotNull(live.meeting, live.sessionName, F1Text.lap(context, live), F1Text.flag(context, live)).joinToString(F1Text.SEPARATOR)
            Text(header, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(16.dp))
        }
        items(live.order) { car ->
            val gap = when {
                car.retired -> stringResource(R.string.f1_field_retired, "").trim()
                car.position == 1 -> live.fastestLap?.takeIf { it.code == car.code }?.time.orEmpty()
                else -> car.gapToLeader.orEmpty()
            }
            StandingRow(car.position, car.name ?: car.code, car.team, gap, bold = car.followed)
        }
    }
}

@Composable
private fun <T> Rows(state: Loaded<List<T>>, content: androidx.compose.foundation.lazy.LazyListScope.(List<T>) -> Unit) {
    when (state) {
        Loaded.Loading -> Text(stringResource(R.string.f1_standings_loading), modifier = Modifier.padding(16.dp))
        Loaded.Failed -> Text(stringResource(R.string.f1_standings_error), modifier = Modifier.padding(16.dp))
        is Loaded.Done -> LazyColumn { content(state.value) }
    }
}

@Composable
private fun StandingRow(position: Int?, title: String, subtitle: String?, trailing: String, bold: Boolean) {
    val weight = if (bold) FontWeight.Bold else null
    ListItem(
        leadingContent = { Text(position?.toString() ?: "–", fontWeight = weight) },
        headlineContent = { Text(title, fontWeight = weight) },
        supportingContent = if (subtitle != null) { { Text(subtitle) } } else null,
        trailingContent = { Text(trailing, fontWeight = weight) },
    )
}
