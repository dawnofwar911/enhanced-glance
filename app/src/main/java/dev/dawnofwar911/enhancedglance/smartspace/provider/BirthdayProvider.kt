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

package dev.dawnofwar911.enhancedglance.smartspace.provider

import android.text.format.DateFormat
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWidePanels
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import dev.dawnofwar911.enhancedglance.widget.GlanceWidgetProvider
import android.Manifest
import android.app.Activity
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.util.Log
import androidx.core.content.ContextCompat
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceBold
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceAction
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import dev.dawnofwar911.enhancedglance.R
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.MonthDay
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn

/**
 * Fold Launcher: birthdays on At a Glance, from contacts' birthday dates and, when Calendar access
 * is already granted, a synced Google "Birthdays" calendar.
 * - On the day, 07:00–21:00: "Sam's birthday · turns 31" (age when the year is known), score 5
 * - The evening before, from 18:00: "Tomorrow: Jo's birthday", score 2
 * Tap opens the contact. Needs Contacts access, asked for with the system dialog.
 */
class BirthdayProvider(context: Context) :
    SmartspaceDataSource(
        context,
        R.string.smartspace_birthdays,
        GlancePrefs.birthdays,
    ) {

    private val icon = Icon.createWithResource(context, R.drawable.ic_smartspace_cake)

    private data class Birthday(
        val name: String,
        val day: MonthDay,
        val year: Int?,
        val contactUri: Uri?,
    )

    // Enhanced Glance: Origami re-reads on contact changes and at each boundary (7:00, 18:00, 21:00,
    // midnight); the widget redraws at the next boundary, and on contact changes through the
    // content-trigger job (GlanceScheduler).
    override suspend fun snapshot(env: Env): Snapshot = withContext(Dispatchers.IO) {
        if (!hasContacts()) return@withContext Snapshot(emptyList())
        val now = System.currentTimeMillis()
        val birthdays = runCatching { readBirthdays(now) }
            .onFailure { Log.d(TAG, "Birthdays unreadable: ${it.javaClass.simpleName}") }
            .getOrDefault(emptyList())
        Snapshot(
            buildTargets(birthdays, LocalDateTime.now()),
            redrawAt = (nextBoundary(LocalDateTime.now()) - System.currentTimeMillis()).coerceIn(1_000L, HOUR) + 50 + now,
        )
    }

    private fun buildTargets(birthdays: List<Birthday>, now: LocalDateTime): List<SmartspaceTarget> {
        val today = now.toLocalDate()
        val hour = now.hour
        val showToday = hour in TODAY_FROM_HOUR until TODAY_UNTIL_HOUR
        val showTomorrow = hour >= TOMORROW_FROM_HOUR
        val panel = upcoming(birthdays, today)
        return buildList<SmartspaceTarget> {
            if (showToday) {
                birthdays.filter { isOn(it.day, today) }.forEach { add(todayTarget(it, today)) }
            }
            if (showTomorrow) {
                val tomorrow = today.plusDays(1)
                birthdays.filter { isOn(it.day, tomorrow) }.forEach { add(tomorrowTarget(it, tomorrow)) }
            }
        }.map { it.copy(wide = panel) }
    }

    /**
     * Enhanced Glance: the wide card's panel: the next birthdays (today's first), with the age they
     * turn when known and the day: today, tomorrow, a weekday within the week, else the date.
     */
    private fun upcoming(birthdays: List<Birthday>, today: LocalDate): GlanceWide.Detail? {
        val next = GlanceWidePanels.nextBirthdays(birthdays.map { Triple(it.name, it.day, it.year) }, today, UPCOMING)
        if (next.isEmpty()) return null
        return GlanceWide.Detail.Rows(
            next.map { b ->
                val day = when (b.days) {
                    0L -> context.getString(R.string.wide_today)
                    1L -> context.getString(R.string.wide_tomorrow)
                    in 2L..6L -> b.date.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault())
                    else -> DateFormat.format(DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), "dMMM"), java.util.Date(b.date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli())).toString()
                }
                GlanceWide.Row(
                    title = b.name,
                    sub = b.turns?.let { context.getString(R.string.wide_turns, it) },
                    trailing = day,
                    trailingAccent = b.days == 0L,
                    accent = b.days == 0L,
                )
            },
        )
    }

    /** 29 February birthdays are kept on the 28th in other years. */
    private fun isOn(day: MonthDay, date: LocalDate): Boolean =
        day == MonthDay.from(date) ||
            (day == LEAP_DAY && !date.isLeapYear && date.monthValue == 2 && date.dayOfMonth == 28)

    private fun todayTarget(b: Birthday, today: LocalDate): SmartspaceTarget {
        val age = b.year?.let { today.year - it }?.takeIf { it in 1..129 }
        val title = if (age != null) {
            context.getString(R.string.smartspace_birthday_today_age, firstName(b.name), age)
        } else {
            context.getString(R.string.smartspace_birthday_today, firstName(b.name))
        }
        // Fold: 2-row Glance: "Birthday" above "Sam's birthday", "turns 31" under it
        val bold = GlanceBold.Info(
            eyebrow = context.getString(R.string.glance_bold_birthday),
            headline = context.getString(R.string.smartspace_birthday_today, firstName(b.name)),
            support = age?.let { title.substringAfter(GlanceBold.SEPARATOR, "").ifBlank { null } },
        )
        return target("birthday-today-${b.name}-$today", title, b.contactUri, SCORE_TODAY, bold)
    }

    private fun tomorrowTarget(b: Birthday, tomorrow: LocalDate): SmartspaceTarget =
        target(
            "birthday-tomorrow-${b.name}-$tomorrow",
            context.getString(R.string.smartspace_birthday_tomorrow, firstName(b.name)),
            b.contactUri,
            SCORE_TOMORROW,
            GlanceBold.Info( // Fold
                eyebrow = context.getString(R.string.glance_bold_tomorrow),
                headline = context.getString(R.string.smartspace_birthday_today, firstName(b.name)),
            ),
        )

    private fun target(id: String, title: String, contactUri: Uri?, score: Float, bold: GlanceBold.Info? = null) = SmartspaceTarget(
        id = id,
        headerAction = SmartspaceAction(
            id = "${id}Action",
            icon = icon,
            title = title,
            intent = contactUri?.let { Intent(Intent.ACTION_VIEW, it).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) },
        ),
        score = score,
        featureType = SmartspaceTarget.FeatureType.FEATURE_REMINDER,
        bold = bold, // Fold
    )

    private fun firstName(name: String) = name.trim().substringBefore(' ').ifBlank { name }

    /** 07:00, 18:00, 21:00 and midnight are when the cards change. */
    private fun nextBoundary(now: LocalDateTime): Long {
        val today = now.toLocalDate()
        val next = listOf(TODAY_FROM_HOUR, TOMORROW_FROM_HOUR, TODAY_UNTIL_HOUR)
            .map { today.atTime(it, 0) }
            .firstOrNull { it.isAfter(now) } ?: today.plusDays(1).atStartOfDay()
        return next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }

    private fun readBirthdays(now: Long): List<Birthday> {
        val contacts = readContacts()
        val known = contacts.map { firstName(it.name).lowercase() to it.day }.toSet()
        val calendar = readCalendar(now).filter { (firstName(it.name).lowercase() to it.day) !in known }
        return contacts + calendar
    }

    private fun readContacts(): List<Birthday> {
        val projection = arrayOf(
            ContactsContract.Data.CONTACT_ID,
            ContactsContract.Data.LOOKUP_KEY,
            ContactsContract.Data.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Event.START_DATE,
        )
        val selection = "${ContactsContract.Data.MIMETYPE} = ? AND ${ContactsContract.CommonDataKinds.Event.TYPE} = ?"
        val args = arrayOf(
            ContactsContract.CommonDataKinds.Event.CONTENT_ITEM_TYPE,
            ContactsContract.CommonDataKinds.Event.TYPE_BIRTHDAY.toString(),
        )
        return try {
            context.contentResolver.query(ContactsContract.Data.CONTENT_URI, projection, selection, args, null)?.use { c ->
                buildList {
                    while (c.moveToNext()) {
                        val name = c.getString(2)?.takeIf { it.isNotBlank() } ?: continue
                        val (day, year) = parseDate(c.getString(3)) ?: continue
                        val uri = runCatching { ContactsContract.Contacts.getLookupUri(c.getLong(0), c.getString(1)) }.getOrNull()
                        add(Birthday(name, day, year, uri))
                    }
                }.distinctBy { it.name to it.day }
            } ?: emptyList()
        } catch (e: SecurityException) {
            Log.w(TAG, "Contacts permission revoked", e)
            emptyList()
        }
    }

    /** Google's Birthdays calendar, if it syncs to this phone and Calendar access is already granted. */
    private fun readCalendar(now: Long): List<Birthday> {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            return emptyList()
        }
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, now - 2 * DAY)
            ContentUris.appendId(it, now + 3 * DAY)
        }.build()
        val projection = arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN)
        val selection = "${CalendarContract.Instances.ALL_DAY} = 1 AND (" +
            "${CalendarContract.Instances.OWNER_ACCOUNT} LIKE '%#contacts@group.v.calendar.google.com'" +
            " OR ${CalendarContract.Instances.CALENDAR_DISPLAY_NAME} = 'Birthdays')"
        return try {
            context.contentResolver.query(uri, projection, selection, null, null)?.use { c ->
                buildList {
                    while (c.moveToNext()) {
                        val name = nameFromTitle(c.getString(0) ?: continue) ?: continue
                        // All-day events start at midnight UTC on their date.
                        val date = Instant.ofEpochMilli(c.getLong(1)).atZone(ZoneOffset.UTC).toLocalDate()
                        add(Birthday(name, MonthDay.from(date), null, null))
                    }
                }.distinctBy { it.name to it.day }
            } ?: emptyList()
        } catch (e: Exception) {
            Log.d(TAG, "Birthdays calendar unreadable: ${e.javaClass.simpleName}")
            emptyList()
        }
    }

    /** "Sam Taylor's birthday", "Sam’s birthday", "Birthday: Sam" → the name. */
    private fun nameFromTitle(title: String): String? {
        val t = title.trim()
        Regex("^(.+?)['’]s? birthday$", RegexOption.IGNORE_CASE).find(t)?.let { return it.groupValues[1].trim() }
        Regex("^birthday[:\\-–]\\s*(.+)$", RegexOption.IGNORE_CASE).find(t)?.let { return it.groupValues[1].trim() }
        return null
    }

    /** "1995-02-18", "--02-18" (no year), "19950218", or a timestamp starting with a date. */
    private fun parseDate(raw: String?): Pair<MonthDay, Int?>? {
        val s = raw?.trim() ?: return null
        return runCatching {
            when {
                s.startsWith("--") -> MonthDay.of(s.substring(2, 4).toInt(), s.substring(5, 7).toInt()) to null
                s.length >= 10 && s[4] == '-' -> {
                    val date = LocalDate.parse(s.substring(0, 10))
                    MonthDay.from(date) to date.year.takeIf { it > 1900 }
                }
                s.length == 8 && s.all { it.isDigit() } -> {
                    val year = s.substring(0, 4).toInt()
                    MonthDay.of(s.substring(4, 6).toInt(), s.substring(6, 8).toInt()) to year.takeIf { it > 1900 }
                }
                else -> null
            }
        }.getOrNull()
    }

    override fun sample(now: Long): List<SmartspaceTarget> {
        val today = LocalDate.now()
        val year = today.year - 31
        val sam = Birthday(context.getString(R.string.smartspace_sample_birthday), MonthDay.from(today), year, null)
        val jo = Birthday(context.getString(R.string.smartspace_sample_birthday_tomorrow), MonthDay.from(today.plusDays(1)), null, null)
        val panel = upcoming(listOf(sam, jo, Birthday(context.getString(R.string.wide_sample_birthday), MonthDay.from(today.plusDays(12)), null, null)), today)
        return listOf(
            todayTarget(sam, today).copy(wide = panel),
            tomorrowTarget(jo, today.plusDays(1)).copy(wide = panel),
        )
    }

    private fun hasContacts() =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    override fun requiresSetup(): Boolean = !hasContacts()

    override val setupPermission: String = Manifest.permission.READ_CONTACTS

    private companion object {
        const val TAG = "BirthdayProvider"
        /** Birthdays on the wide panel. */
        const val UPCOMING = 4
        const val HOUR = 60 * 60_000L
        const val DAY = 24 * HOUR
        const val TODAY_FROM_HOUR = 7
        const val TODAY_UNTIL_HOUR = 21
        const val TOMORROW_FROM_HOUR = 18
        const val SCORE_TODAY = 5f
        const val SCORE_TOMORROW = 2f
        val LEAP_DAY: MonthDay = MonthDay.of(2, 29)
    }
}
