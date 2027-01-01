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
@file:OptIn(ExperimentalMaterial3Api::class)

package dev.dawnofwar911.enhancedglance

import android.content.Context
import android.content.Intent
import android.net.Uri
import java.text.DateFormat
import java.time.Instant
import java.util.Date
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.update.AppUpdater
import dev.dawnofwar911.enhancedglance.update.UpdateChanges
import dev.dawnofwar911.enhancedglance.update.UpdateReleaseNotes
import dev.dawnofwar911.enhancedglance.update.UpdateState
import dev.dawnofwar911.enhancedglance.update.UpdateVersion

/**
 * The Updates sheet (Origami's ChangesDialog, dawnofwar911/origami @ 619582e1): "Updates", the
 * installed and offered build ("Build #390 → #394", or "1.0.0 → 1.1.0" between stable releases),
 * then what changed between them, newest first. A stable release offered: a card per stable release
 * with its GitHub release notes (headings, bullets, bold), a tap opens the release. A nightly: a card
 * per merged pull request, its title and "#54 • <short sha> • <age>", a tap opens the pull request;
 * a commit made straight on main shows its first line and "by <author> • <short sha> • <age>". When
 * GitHub can't list them ([UpdateChanges.Result.Fallback]) the release notes show instead, with one
 * grey line saying why. Cancel, or Download update (download, verify, install,
 * exactly as the Download and install row). Opened from About › Updates when a build is available.
 */
@Composable
internal fun UpdatesSheet(
    available: UpdateState.Available,
    onDismiss: () -> Unit,
    onDownload: () -> Unit,
) {
    val context = LocalContext.current
    val updater = remember { AppUpdater.get(context) }
    var result by remember(available) { mutableStateOf<UpdateChanges.Result?>(null) }
    LaunchedEffect(available) { result = updater.changesFor(available) }
    val installed = updater.installed
    ChangesSheet(
        headerLine = headerText(UpdateChanges.header(installed, available.latest)),
        range = UpdateChanges.range(installed, available.latest),
        result = result,
        onDismiss = onDismiss,
    ) {
        OutlinedButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        Spacer(Modifier.width(8.dp))
        Button(onClick = {
            onDownload()
            onDismiss()
        }) { Text(stringResource(R.string.update_changes_download)) }
    }
}

/**
 * The same Updates sheet once after an update: from [from], the build seen before ([fromVersion] its
 * versionName), to the installed one ("Build #221 → #222", "1.1.0 → 1.1.1"): the pull requests
 * after a nightly, the release notes of each stable release since [from] after a stable release
 * (only when its notes are new to you, FirstRun.afterUpdate). This build's bundled notes show when
 * GitHub can't list them or the previous build isn't known. Done closes it.
 */
@Composable
internal fun UpdatedSheet(from: UpdateVersion.BuildId, fromVersion: String?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val updater = remember { AppUpdater.get(context) }
    var result by remember(from) { mutableStateOf<UpdateChanges.Result?>(null) }
    LaunchedEffect(from) { result = updater.changesSinceLastSeen(from, fromVersion, ReleaseNotes.read(context)) }
    val installed = updater.installed
    val header = UpdateChanges.header(from, installed)
    ChangesSheet(
        headerLine = if (header.from.isEmpty()) stringResource(R.string.update_installed, installed.display) else headerText(header),
        range = UpdateChanges.range(from, installed),
        result = result,
        onDismiss = onDismiss,
    ) {
        Button(onClick = onDismiss) { Text(stringResource(R.string.setup_done)) }
    }
}

/** The sheet both share: "Updates", [headerLine], the commit cards (or the notes) and [buttons]. */
@Composable
private fun ChangesSheet(
    headerLine: String,
    range: UpdateChanges.Range?,
    result: UpdateChanges.Result?,
    onDismiss: () -> Unit,
    buttons: @Composable RowScope.() -> Unit,
) {
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 640.dp),
        ) {
            Column(Modifier.padding(horizontal = 24.dp)) {
                Text(
                    stringResource(R.string.update_heading),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    headerLine,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp, bottom = 16.dp),
                )
            }
            LazyColumn(
                Modifier
                    .weight(1f, fill = false)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                when (val r = result) {
                    null -> item {
                        Row(Modifier.padding(horizontal = 8.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text(
                                stringResource(R.string.update_changes_loading),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 12.dp),
                            )
                        }
                    }
                    is UpdateChanges.Result.Commits -> {
                        itemsIndexed(r.commits, key = { _, c -> c.sha }) { index, commit ->
                            CommitCard(
                                commit = commit,
                                shape = segmentShape(index, r.commits.lastIndex),
                                onClick = { openLink(context, UpdateChanges.cardUrl(AppUpdater.OWNER, AppUpdater.REPO, commit)) },
                            )
                        }
                        val more = r.total - r.commits.size
                        if (more > 0 && range != null) {
                            item {
                                Text(
                                    stringResource(R.string.update_changes_more, more),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(MaterialTheme.shapes.small)
                                        .clickable {
                                            openLink(
                                                context,
                                                "https://github.com/${AppUpdater.OWNER}/${AppUpdater.REPO}/compare/${range.base}...${range.head}",
                                            )
                                        }
                                        .padding(horizontal = 8.dp, vertical = 12.dp),
                                )
                            }
                        }
                    }
                    is UpdateChanges.Result.Releases -> {
                        itemsIndexed(r.releases, key = { _, rel -> rel.version }) { index, release ->
                            ReleaseCard(
                                release = release,
                                shape = segmentShape(index, r.releases.lastIndex),
                                onClick = {
                                    openLink(
                                        context,
                                        release.url.ifEmpty { "https://github.com/${AppUpdater.OWNER}/${AppUpdater.REPO}/releases/tag/v${release.version}" },
                                    )
                                },
                            )
                        }
                    }
                    is UpdateChanges.Result.Fallback -> {
                        item {
                            Text(
                                stringResource(fallbackReason(r.why)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
                            )
                        }
                        if (r.notes.isEmpty()) {
                            item {
                                NoteCard(stringResource(R.string.update_changes_no_notes), segmentShape(0, 0))
                            }
                        } else {
                            itemsIndexed(r.notes) { index, note -> NoteCard(note, segmentShape(index, r.notes.lastIndex)) }
                        }
                    }
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.End,
                content = buttons,
            )
        }
    }
}

/**
 * One card: a merged pull request (its title, then "#54 • <sha> • <age>") or a commit on main (its
 * first line, "by <author> • <sha> • <age>" and its first body line), grey under the title.
 */
@Composable
private fun CommitCard(commit: UpdateChanges.Commit, shape: Shape, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(
            commit.title,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            if (commit.pr > 0) {
                stringResource(R.string.update_changes_pr_info, commit.pr, commit.shortSha, ageText(commit.date))
            } else {
                stringResource(R.string.update_changes_commit_info, commit.author, commit.shortSha, ageText(commit.date))
            },
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp),
        )
        if (commit.detail.isNotEmpty()) {
            Text(
                commit.detail,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

/**
 * A stable release: its version, "Released <date>", then its notes (headings, bullets, **bold**);
 * a tap opens the release on GitHub.
 */
@Composable
private fun ReleaseCard(release: UpdateReleaseNotes.Release, shape: Shape, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(release.version, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        releaseDate(release.date)?.let {
            Text(
                stringResource(R.string.update_changes_release_info, it),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (release.blocks.isEmpty()) {
            Text(
                stringResource(R.string.update_changes_no_notes),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        release.blocks.forEachIndexed { i, block ->
            when (block) {
                is UpdateReleaseNotes.Block.Heading -> Text(
                    markdown(block.text),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = if (i == 0) 8.dp else 14.dp).semantics { heading() },
                )
                is UpdateReleaseNotes.Block.Bullet -> Row(Modifier.padding(top = 6.dp, start = (block.level * 16).dp)) {
                    Text("•", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                    Text(markdown(block.text), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 10.dp))
                }
                is UpdateReleaseNotes.Block.Paragraph -> Text(
                    markdown(block.text),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

/** A line's **bold** and `code` runs as styled text (UpdateReleaseNotes.inline). */
private fun markdown(text: String): AnnotatedString = buildAnnotatedString {
    UpdateReleaseNotes.inline(text).forEach { span ->
        when {
            span.bold -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(span.text) }
            span.code -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(span.text) }
            else -> append(span.text)
        }
    }
}

/** A release's publish date in the phone's format ("1 Jan 2027"); null when it can't be read. */
private fun releaseDate(iso: String): String? = runCatching {
    DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date.from(Instant.parse(iso)))
}.getOrNull()

/** A release-notes line in the fallback, in the same card as a commit (its **bold** drawn). */
@Composable
private fun NoteCard(text: String, shape: Shape) {
    Text(
        markdown(text),
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    )
}

/** Origami's PreferenceGroupItem cut: round outer corners, small inner ones. */
private fun segmentShape(index: Int, last: Int): Shape {
    val outer = 20.dp
    val inner = 4.dp
    return RoundedCornerShape(
        topStart = if (index == 0) outer else inner,
        topEnd = if (index == 0) outer else inner,
        bottomStart = if (index == last) outer else inner,
        bottomEnd = if (index == last) outer else inner,
    )
}

@Composable
private fun headerText(header: UpdateChanges.Header): String = when {
    header.versions -> stringResource(R.string.update_changes_versions, header.from, header.to)
    header.from.isEmpty() -> stringResource(R.string.update_changes_from_local, header.to)
    else -> stringResource(R.string.update_changes_builds, header.from, header.to)
}

private fun fallbackReason(why: UpdateChanges.Why): Int = when (why) {
    UpdateChanges.Why.RATE_LIMITED -> R.string.update_changes_rate_limited
    UpdateChanges.Why.OFFLINE -> R.string.update_changes_offline
    UpdateChanges.Why.UNAVAILABLE -> R.string.update_changes_unavailable
    UpdateChanges.Why.NO_RANGE -> R.string.update_changes_no_range
    UpdateChanges.Why.NO_PREVIOUS -> R.string.update_changes_no_previous
}

/** "8m", "3h", "2d" like Origami's ChangesDialog; the date itself when it can't be read. */
@Composable
private fun ageText(iso: String): String {
    val age = UpdateChanges.age(System.currentTimeMillis(), iso) ?: return iso.substringBefore('T')
    val n = age.count.toInt()
    return when (age.unit) {
        UpdateChanges.AgeUnit.JUST_NOW -> stringResource(R.string.update_age_now)
        UpdateChanges.AgeUnit.MINUTES -> stringResource(R.string.update_age_minutes, n)
        UpdateChanges.AgeUnit.HOURS -> stringResource(R.string.update_age_hours, n)
        UpdateChanges.AgeUnit.DAYS -> stringResource(R.string.update_age_days, n)
        UpdateChanges.AgeUnit.WEEKS -> stringResource(R.string.update_age_weeks, n)
        UpdateChanges.AgeUnit.MONTHS -> stringResource(R.string.update_age_months, n)
        UpdateChanges.AgeUnit.YEARS -> stringResource(R.string.update_age_years, n)
    }
}

private fun openLink(context: Context, url: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
