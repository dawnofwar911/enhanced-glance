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

import android.content.Intent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.datastore.preferences.core.Preferences
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import dev.dawnofwar911.enhancedglance.smartspace.glance.PermissionRequestActivity
import dev.dawnofwar911.enhancedglance.smartspace.provider.TasksProvider
import dev.dawnofwar911.enhancedglance.tasks.GlanceTasks

/*
 * Cards › Calendar & travel › Tasks & reminders: the main switch, each task app (installed?
 * allowed? Allow), and whether overdue tasks count. Off by default.
 */

@Composable
internal fun tasksSummary(prefs: Preferences): String {
    val context = LocalContext.current
    val tick = LocalResumeTick.current
    val readable = remember(tick) { TasksProvider.readable(context).map { it.label } }
    return if (readable.isEmpty()) stringResource(R.string.tasks_summary_none) else readable.joinToString(", ")
}

@Composable
internal fun TasksPage() {
    val context = LocalContext.current
    val prefs = prefsState() ?: return
    val tick = LocalResumeTick.current
    SettingsPage(label = stringResource(R.string.smartspace_tasks)) {
        PrefMainSwitch(
            GlancePrefs.tasks,
            prefs,
            stringResource(R.string.tasks_switch),
            description = stringResource(R.string.tasks_description),
        ) {
            PreferenceGroup(heading = stringResource(R.string.tasks_group_apps), description = stringResource(R.string.tasks_apps_note)) {
                GlanceTasks.APPS.forEach { app ->
                    val installed = remember(tick) { TasksProvider.installed(context, app) }
                    val granted = remember(tick) { TasksProvider.granted(context, app) }
                    when {
                        !installed -> ClickablePreference(
                            label = app.label,
                            icon = Icons.Rounded.Download,
                            subtitle = stringResource(R.string.tasks_app_not_installed),
                            onClick = null,
                        )
                        granted -> ClickablePreference(
                            label = app.label,
                            icon = Icons.Rounded.CheckCircle,
                            subtitle = stringResource(R.string.tasks_app_reading),
                            onClick = null,
                        )
                        else -> ClickablePreference(
                            label = app.label,
                            icon = Icons.Rounded.Lock,
                            subtitle = stringResource(R.string.tasks_app_allow),
                        ) {
                            runCatching {
                                context.startActivity(PermissionRequestActivity.intent(context, app.permission).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        }
                    }
                }
            }
            PreferenceGroup(heading = stringResource(R.string.settings_group_on_the_widget)) {
                PrefSwitch(
                    GlancePrefs.tasksOverdue,
                    prefs,
                    stringResource(R.string.tasks_overdue_switch),
                    Icons.Rounded.History,
                    description = stringResource(R.string.tasks_overdue_description),
                )
            }
        }
    }
}
