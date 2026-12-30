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

package dev.dawnofwar911.enhancedglance.tasks

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Tasks & reminders: tasks due today or overdue from the task apps that share them on the phone
 * through the OpenTasks contract (content://<authority>/tasks): Tasks.org (authority
 * `org.tasks.opentasks`, permission `org.tasks.permission.READ_TASKS`) and OpenTasks
 * (`org.dmfs.tasks`, `org.dmfs.permission.READ_TASKS`). Google Tasks has no on-device provider
 * (its API needs a Google Cloud project and sign-in), so it isn't read; Tasks.org can sync Google
 * Tasks and is read instead. Pure Kotlin, unit tested on the JVM (GlanceTasksTest).
 */
object GlanceTasks {
    data class App(val packageName: String, val authority: String, val permission: String, val label: String)

    val APPS = listOf(
        App("org.tasks", "org.tasks.opentasks", "org.tasks.permission.READ_TASKS", "Tasks.org"),
        App("org.dmfs.tasks", "org.dmfs.tasks", "org.dmfs.permission.READ_TASKS", "OpenTasks"),
    )

    // OpenTasks TaskContract.Tasks columns
    const val COL_ID = "_id"
    const val COL_TITLE = "title"
    const val COL_DUE = "due"
    const val COL_ALL_DAY = "is_allday"
    const val COL_STATUS = "status"
    /** STATUS_COMPLETED = 2, STATUS_CANCELLED = 3; open tasks are 0 / 1 / null. */
    const val STATUS_COMPLETED = 2

    val PROJECTION = arrayOf(COL_ID, COL_TITLE, COL_DUE, COL_ALL_DAY, COL_STATUS)

    /** Open tasks due before [endMillis] (the end of today): selection and its argument. */
    fun selection(endMillis: Long): Pair<String, Array<String>> =
        "$COL_DUE IS NOT NULL AND $COL_DUE < ? AND ($COL_STATUS IS NULL OR $COL_STATUS < $STATUS_COMPLETED)" to arrayOf(endMillis.toString())

    data class Task(val app: App, val id: Long, val title: String, val due: Long, val allDay: Boolean)

    data class Summary(val overdue: List<Task>, val today: List<Task>) {
        val all: List<Task> get() = overdue + today
        val isEmpty: Boolean get() = overdue.isEmpty() && today.isEmpty()
    }

    /** The calendar day a task is due on: an all-day due is a UTC midnight (OpenTasks' rule). */
    fun dueDate(task: Task, zone: ZoneId): LocalDate =
        if (task.allDay) Instant.ofEpochMilli(task.due).atZone(ZoneOffset.UTC).toLocalDate()
        else Instant.ofEpochMilli(task.due).atZone(zone).toLocalDate()

    /**
     * Sorts tasks into overdue (due before now: a timed one past its time, an all-day one on an
     * earlier day) and due today, each soonest first; with [includeOverdue] false overdue is empty.
     */
    fun summarise(tasks: List<Task>, now: Long, zone: ZoneId, includeOverdue: Boolean): Summary {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val overdue = ArrayList<Task>()
        val due = ArrayList<Task>()
        tasks.distinctBy { it.app.packageName to it.id }.forEach { t ->
            val day = dueDate(t, zone)
            when {
                day.isBefore(today) -> overdue += t
                day == today && !t.allDay && t.due < now -> overdue += t
                day == today -> due += t
            }
        }
        return Summary(
            overdue = if (includeOverdue) overdue.sortedBy { it.due } else emptyList(),
            today = due.sortedWith(compareBy({ it.allDay }, { it.due })),
        )
    }

    /** The end of today in [zone] (a timed task due after it is tomorrow's). */
    fun endOfToday(now: Long, zone: ZoneId): Long =
        Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

    /**
     * The query bound: all-day tasks are stored as UTC midnights, which can fall after the local
     * end of today west of UTC, so the bound covers tomorrow's UTC midnight too.
     */
    fun queryEnd(now: Long, zone: ZoneId): Long {
        val todayUtcEnd = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        return maxOf(endOfToday(now, zone), todayUtcEnd)
    }
}
