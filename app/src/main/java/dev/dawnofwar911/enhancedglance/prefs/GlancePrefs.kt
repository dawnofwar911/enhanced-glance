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

package dev.dawnofwar911.enhancedglance.prefs

import android.content.Context
import androidx.datastore.core.DataMigration
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.dawnofwar911.enhancedglance.f1.core.F1LiveField
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.glanceDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "glance_prefs",
    produceMigrations = { listOf(F1Top3Migration, SettingsCleanupMigration) },
)

/**
 * Enhanced Glance: the At a Glance settings, in place of the launcher's PreferenceManager2 /
 * PreferenceManager. Keys and defaults are Origami's (fold-launcher 16-dev), so a setting means
 * the same thing in both apps. Settings that exist only here are marked.
 */
class GlancePrefs private constructor(context: Context) {

    class Pref<T>(val key: Preferences.Key<T>, val default: T)

    private val store = context.applicationContext.glanceDataStore

    val data: Flow<Preferences> get() = store.data

    suspend fun snapshot(): Preferences = store.data.first()

    fun <T> flow(pref: Pref<T>): Flow<T> = store.data.map { it[pref] }

    suspend fun <T> get(pref: Pref<T>): T = snapshot()[pref]

    suspend fun <T> set(pref: Pref<T>, value: T) {
        store.edit { it[pref.key] = value }
    }

    /**
     * Backup & restore: removes every stored setting [replaceable] accepts, then stores [values]
     * (each already the type its key is read with), in one edit.
     */
    suspend fun replaceSettings(values: Map<String, Any>, replaceable: (String) -> Boolean) {
        store.edit { p ->
            p.asMap().keys.toList().filter { replaceable(it.name) }.forEach { p -= it }
            values.forEach { (name, value) ->
                if (!replaceable(name)) return@forEach
                when (value) {
                    is Boolean -> p[booleanPreferencesKey(name)] = value
                    is Int -> p[intPreferencesKey(name)] = value
                    is Long -> p[longPreferencesKey(name)] = value
                    is Float -> p[floatPreferencesKey(name)] = value
                    is String -> p[stringPreferencesKey(name)] = value
                    is Set<*> -> p[stringSetPreferencesKey(name)] = value.map { it.toString() }.toSet()
                }
            }
        }
    }

    companion object {
        // Sources ("What to show"), Origami's keys and defaults
        val batteryStatus = Pref(booleanPreferencesKey("enable_smartspace_battery_status"), true)
        val calendarEvents = Pref(booleanPreferencesKey("enable_smartspace_calendar_events"), true)
        val nextAlarm = Pref(booleanPreferencesKey("enable_smartspace_next_alarm"), true)
        val alarmApp = Pref(stringPreferencesKey("smartspace_alarm_app"), "")
        val appCards = Pref(booleanPreferencesKey("enable_smartspace_app_cards"), true)
        val f1 = Pref(booleanPreferencesKey("enable_smartspace_f1"), false)
        val football = Pref(booleanPreferencesKey("enable_smartspace_football"), false)
        val footballTeamId = Pref(stringPreferencesKey("smartspace_football_team_id"), "")
        val footballLeague = Pref(stringPreferencesKey("smartspace_football_league"), "all")
        val footballTeams = Pref(stringPreferencesKey("smartspace_football_teams"), "")
        val rain = Pref(booleanPreferencesKey("enable_smartspace_rain"), true)
        val flights = Pref(booleanPreferencesKey("enable_smartspace_flights"), true)

        // Origami's remaining sources (PreferenceManager2, fold-launcher 16-dev a8d8a44)
        val torch = Pref(booleanPreferencesKey("enable_smartspace_torch"), true)
        val nowPlaying = Pref(booleanPreferencesKey("enable_smartspace_now_playing"), true)
        val houseNowPlaying = Pref(booleanPreferencesKey("enable_smartspace_house_now_playing"), true)
        val houseCast = Pref(booleanPreferencesKey("smartspace_house_source_cast"), true)
        val houseHomeAssistant = Pref(booleanPreferencesKey("smartspace_house_source_home_assistant"), true)
        val houseIgnored = Pref(stringSetPreferencesKey("smartspace_house_ignored"), emptySet())
        val houseAllowed = Pref(stringSetPreferencesKey("smartspace_house_allowed"), emptySet())

        /** The display names of the ignored devices, so they're hidden from every source (NowPlayingIgnore). */
        val houseIgnoredNames = Pref(stringSetPreferencesKey("smartspace_house_ignored_names"), emptySet())

        /** Enhanced Glance: minutes a paused TV, speaker or posted TV report keeps its card (TvMedia). */
        val houseIdleMinutes = Pref(intPreferencesKey("smartspace_house_idle_minutes"), 10)
        val phoneTimers = Pref(booleanPreferencesKey("enable_smartspace_phone_timers"), true)
        val googleHomeTimers = Pref(booleanPreferencesKey("enable_smartspace_google_home_timers"), false)
        val walletPasses = Pref(booleanPreferencesKey("enable_smartspace_wallet_passes"), true)
        val parcels = Pref(booleanPreferencesKey("enable_smartspace_parcels"), true)
        val headphoneBattery = Pref(booleanPreferencesKey("enable_smartspace_headphone_battery"), false)
        // Enhanced Glance only: the earbuds card also covers watches, and nudges while a device's
        // battery is at or under this percentage
        val deviceBatteryWatch = Pref(booleanPreferencesKey("device_battery_watch"), true)
        val deviceBatteryLowNudge = Pref(booleanPreferencesKey("device_battery_low_nudge"), true)
        val deviceBatteryLow = Pref(intPreferencesKey("device_battery_low"), 20)
        // The Energy card (was Origami's Octopus card; same key, so it stays on for those who had it)
        val energy = Pref(booleanPreferencesKey("enable_smartspace_octopus"), false)
        /** The Energy card's switch under its old name. */
        val octopus get() = energy
        val octopusCheapPence = Pref(floatPreferencesKey("smartspace_octopus_cheap_pence"), 10f)
        val octopusPeakPence = Pref(floatPreferencesKey("smartspace_octopus_peak_pence"), 30f)
        // Enhanced Glance only: the Energy card's supplier (EnergySuppliers: "none" = grid carbon
        // only; "" = not chosen yet, which picks a supplier whose account is entered), its tariff
        // (TariffKind.key, "auto" = from the account), a GB postcode outward code for the region
        // (blank = from the location), grid carbon "auto" (when the tariff has no price cards) /
        // "on" / "off", the cheapest / greenest window in hours, and smart meter usage.
        val energySupplier = Pref(stringPreferencesKey("energy_supplier"), "")
        val energyTariff = Pref(stringPreferencesKey("energy_tariff"), "auto")
        val energyPostcode = Pref(stringPreferencesKey("energy_postcode"), "")
        val energyCarbon = Pref(stringPreferencesKey("energy_carbon"), "auto")
        val energyWindowHours = Pref(floatPreferencesKey("energy_window_hours"), 2f)
        val energyUsage = Pref(booleanPreferencesKey("energy_usage"), false)
        val birthdays = Pref(booleanPreferencesKey("enable_smartspace_birthdays"), false)
        // Enhanced Glance only: your own countdowns (countdown/Countdowns, a JSON list), off until
        // the first one is added, shown from this many days before
        val countdowns = Pref(booleanPreferencesKey("enable_smartspace_countdowns"), false)
        val countdownList = Pref(stringPreferencesKey("user_countdowns"), "")
        val countdownLeadDays = Pref(intPreferencesKey("countdown_lead_days"), 30)
        // Enhanced Glance only: Travel mode (travel/TravelMode), on (it shows only abroad); home
        // country (ISO code) and time zone, detected on first use ("" until then); what it shows
        val travel = Pref(booleanPreferencesKey("enable_smartspace_travel"), true)
        val travelHomeCountry = Pref(stringPreferencesKey("travel_home_country"), "")
        val travelHomeZone = Pref(stringPreferencesKey("travel_home_zone"), "")
        val travelShowTime = Pref(booleanPreferencesKey("travel_show_time"), true)
        val travelShowRate = Pref(booleanPreferencesKey("travel_show_rate"), true)
        val travelShowWeather = Pref(booleanPreferencesKey("travel_show_weather"), true)
        // Enhanced Glance only: Tasks & reminders (tasks/GlanceTasks), off; overdue tasks included
        val tasks = Pref(booleanPreferencesKey("enable_smartspace_tasks"), false)
        val tasksOverdue = Pref(booleanPreferencesKey("tasks_overdue"), true)
        val weatherWarnings = Pref(booleanPreferencesKey("enable_smartspace_weather_warnings"), false)
        val weatherWarningRegion = Pref(stringPreferencesKey("smartspace_weather_warning_region"), "auto")
        // Enhanced Glance only: warnings source ("auto": the Met Office in the UK, MeteoAlarm elsewhere;
        // "metoffice"; "meteoalarm"), MeteoAlarm country (ISO code, "auto" = from the location) and
        // area names, comma separated (blank = from the location)
        val weatherWarningSource = Pref(stringPreferencesKey("weather_warning_source"), "auto")
        val weatherWarningCountry = Pref(stringPreferencesKey("weather_warning_country"), "auto")
        val weatherWarningArea = Pref(stringPreferencesKey("weather_warning_area"), "")
        // Enhanced Glance only: air and sky cards (Open-Meteo), each off until turned on. UV from
        // this index (WHO "high" = 6); pollen from this level (GlanceAirSky.Level key).
        val uvIndex = Pref(booleanPreferencesKey("enable_smartspace_uv"), false)
        val uvThreshold = Pref(intPreferencesKey("uv_threshold"), 6)
        val pollen = Pref(booleanPreferencesKey("enable_smartspace_pollen"), false)
        val pollenLevel = Pref(stringPreferencesKey("pollen_level"), "high")
        val goldenHour = Pref(booleanPreferencesKey("enable_smartspace_golden_hour"), false)
        val leaveBy = Pref(booleanPreferencesKey("enable_smartspace_leave_by"), true)
        val leaveByBufferMinutes = Pref(intPreferencesKey("smartspace_leave_by_buffer_minutes"), 10)
        // Enhanced Glance only: the morning commute card (off; no work address until the user sets
        // one), the ISO weekdays it runs on (Monday 1 … Sunday 7) and the arrival time in minutes
        val commute = Pref(booleanPreferencesKey("enable_smartspace_commute"), false)
        val commuteWorkAddress = Pref(stringPreferencesKey("commute_work_address"), "")
        val commuteDays = Pref(stringSetPreferencesKey("commute_days"), setOf("1", "2", "3", "4", "5"))
        val commuteArriveMinutes = Pref(intPreferencesKey("commute_arrive_minutes"), 9 * 60)
        val onboarding = Pref(booleanPreferencesKey("enable_smartspace_onboarding"), true)
        // Enhanced Glance: when "Preview cards" ends (Origami keeps this in memory), epoch millis
        val previewUntil = Pref(longPreferencesKey("glance_preview_until"), 0L)
        // OnboardingProvider.PREF_HAS_OPENED_SETTINGS
        val hasOpenedSettings = Pref(booleanPreferencesKey("pref_hasOpenedSettings"), false)
        val showDate = Pref(booleanPreferencesKey("smartspace_show_date"), true)
        val showTime = Pref(booleanPreferencesKey("smartspace_show_time"), false)
        // Origami's header time format; since Units & formats (units/) the 12 / 24-hour clock of
        // every card: "system" (follow the phone), "12_hour_format", "24_hour_format"
        val timeFormat = Pref(stringPreferencesKey("smartspace_time_format"), "system")
        // Enhanced Glance only: units, "system" = follow the phone (UnitChoices)
        val unitsTemperature = Pref(stringPreferencesKey("units_temperature"), "system")
        val unitsDistance = Pref(stringPreferencesKey("units_distance"), "system")
        val calendar = Pref(stringPreferencesKey("smartspace_calendar"), "gregorian")

        // Origami's opt-in plate behind the 2-row Glance (PreferenceManager.glanceBoldPlate)
        val boldPlate = Pref(booleanPreferencesKey("pref_foldGlanceBoldPlate"), false)

        // Enhanced Glance only: weather from Open-Meteo (Origami reads Google's At a Glance widget)
        val weather = Pref(booleanPreferencesKey("enable_smartspace_weather"), true)

        // Enhanced Glance only: how opaque the plate is, in percent
        val plateOpacity = Pref(intPreferencesKey("glance_plate_opacity"), 35)

        // Enhanced Glance only: whether the cards take turns by themselves. Off by default, as in
        // Origami: the front card shows and the user swipes for the rest. (A new key, so the old
        // "rotate every 8 s" default doesn't carry over.)
        val autoRotate = Pref(booleanPreferencesKey("glance_auto_rotate"), false)

        // Enhanced Glance only: seconds between cards while [autoRotate] is on
        val rotateSeconds = Pref(intPreferencesKey("glance_rotate_seconds"), 8)

        // Enhanced Glance only: how the widget pages between cards: "taps" (tap zones, the default)
        // or "stack" (a StackView, one card per vertical swipe). For every Enhanced Glance widget.
        val widgetPaging = Pref(stringPreferencesKey("glance_widget_paging"), "taps")

        // Enhanced Glance only: the wide layouts (widget/wide/GlanceWide), used from 600 dp wide (an
        // unfolded Fold's inner screen): "card" (A, one card full width), "tiles" (B, the card and
        // three tiles, the default) or "dashboard" (C, the card over four tiles, from 3 rows tall).
        // The tiles show the "next" cards (default) or the "pinned" sources first (by source class
        // name, date & weather by default); "wide_plate" gives the tiles a soft plate while the
        // plate setting is off.
        val wideLayout = Pref(stringPreferencesKey("glance_wide_layout"), "tiles")
        val wideTiles = Pref(stringPreferencesKey("glance_wide_tiles"), "next")
        val widePinned = Pref(stringSetPreferencesKey("glance_wide_pinned"), setOf("WeatherProvider"))
        val widePlate = Pref(booleanPreferencesKey("glance_wide_plate"), true)

        // Enhanced Glance only: "auto" (from the wallpaper), "light" or "dark" text
        val textColor = Pref(stringPreferencesKey("glance_text_color"), "auto")

        // Enhanced Glance only: the settings' colours, "system" (the default: the system palettes)
        // or "launcher" (Origami's published scheme, only while Origami is the default home app;
        // kept when it isn't, so it comes back with Origami). See LauncherColorsPayload.kt.
        val colourSource = Pref(stringPreferencesKey("glance_colour_source"), "system")

        // Enhanced Glance only: the last coarse location seen while the app was open, "lat,lon"
        // (rounded to two decimals), for rain and weather when Android won't give one in the background
        val lastLocation = Pref(stringPreferencesKey("glance_last_location"), "")

        // Enhanced Glance only: the F1 live tracker (f1/). Origami's single switch, [f1], still
        // turns the source on and off; these are new. Followed drivers by code ("NOR"), teams by
        // name ("McLaren"); sessions by F1Kind.settingKey; countdown "off" / "1h" / "1d" / "1w"
        // (Origami's fixed 24 h lead is "1d", the default); live fields by F1LiveField.key; alerts
        // by F1AlertKind.key (none by default); tap "app" (Origami's behaviour) / "live_timing" /
        // "standings".
        val f1FollowDrivers = Pref(stringSetPreferencesKey("f1_follow_drivers"), emptySet())
        val f1FollowTeams = Pref(stringSetPreferencesKey("f1_follow_teams"), emptySet())
        val f1Sessions = Pref(stringSetPreferencesKey("f1_sessions"), setOf("race", "sprint", "qualifying", "sprint_qualifying", "practice"))
        val f1Countdown = Pref(stringPreferencesKey("f1_countdown"), "1d")
        val f1LiveCard = Pref(booleanPreferencesKey("f1_live_card"), true)
        val f1ResultsHours = Pref(intPreferencesKey("f1_results_hours"), 3)
        // Top 3 replaced the leader in the defaults (2026-12-29); F1Top3Migration moves stored sets once.
        val f1LiveFields = Pref(stringSetPreferencesKey("f1_live_fields"), F1LiveField.DEFAULT_KEYS)
        internal val f1Top3Migrated = booleanPreferencesKey("f1_top3_migrated")
        val f1Alerts = Pref(stringSetPreferencesKey("f1_alerts"), emptySet())
        val f1Tap = Pref(stringPreferencesKey("f1_tap"), "app")

        // Enhanced Glance only: the card the ranker last put in front (GlanceRanker hysteresis)
        val frontCardId = Pref(stringPreferencesKey("glance_front_card_id"), "")

        /** Every setting, for Backup & restore (backup/): the kind of each key comes from its default. */
        val ALL: List<Pref<*>> by lazy {
            listOf(
                batteryStatus,
                calendarEvents,
                nextAlarm,
                alarmApp,
                appCards,
                f1,
                football,
                footballTeamId,
                footballLeague,
                footballTeams,
                rain,
                flights,
                torch,
                nowPlaying,
                houseNowPlaying,
                houseCast,
                houseHomeAssistant,
                houseIgnored,
                houseAllowed,
                houseIgnoredNames,
                houseIdleMinutes,
                phoneTimers,
                googleHomeTimers,
                walletPasses,
                parcels,
                headphoneBattery,
                deviceBatteryWatch,
                deviceBatteryLowNudge,
                deviceBatteryLow,
                energy,
                octopusCheapPence,
                octopusPeakPence,
                energySupplier,
                energyTariff,
                energyPostcode,
                energyCarbon,
                energyWindowHours,
                energyUsage,
                birthdays,
                countdowns,
                countdownList,
                countdownLeadDays,
                travel,
                travelHomeCountry,
                travelHomeZone,
                travelShowTime,
                travelShowRate,
                travelShowWeather,
                tasks,
                tasksOverdue,
                weatherWarnings,
                weatherWarningRegion,
                weatherWarningSource,
                weatherWarningCountry,
                weatherWarningArea,
                uvIndex,
                uvThreshold,
                pollen,
                pollenLevel,
                goldenHour,
                leaveBy,
                leaveByBufferMinutes,
                commute,
                commuteWorkAddress,
                commuteDays,
                commuteArriveMinutes,
                onboarding,
                previewUntil,
                hasOpenedSettings,
                showDate,
                showTime,
                timeFormat,
                unitsTemperature,
                unitsDistance,
                calendar,
                boldPlate,
                weather,
                plateOpacity,
                autoRotate,
                rotateSeconds,
                widgetPaging,
                wideLayout,
                wideTiles,
                widePinned,
                widePlate,
                textColor,
                colourSource,
                lastLocation,
                f1FollowDrivers,
                f1FollowTeams,
                f1Sessions,
                f1Countdown,
                f1LiveCard,
                f1ResultsHours,
                f1LiveFields,
                f1Alerts,
                f1Tap,
                frontCardId,
            )
        }

        @Volatile private var instance: GlancePrefs? = null

        fun get(context: Context): GlancePrefs = instance ?: synchronized(this) {
            instance ?: GlancePrefs(context).also { instance = it }
        }
    }
}

operator fun <T> Preferences.get(pref: GlancePrefs.Pref<T>): T = this[pref.key] ?: pref.default

/**
 * Once: a stored F1 live-field set with "leader" gets "top3" in its place
 * ([F1LiveField.migrateToTop3]); a marker keeps it from running again, so turning the leader back
 * on later sticks. New installs only get the marker (their default already has Top 3).
 */
private object F1Top3Migration : DataMigration<Preferences> {
    override suspend fun shouldMigrate(currentData: Preferences): Boolean = currentData[GlancePrefs.f1Top3Migrated] != true

    override suspend fun migrate(currentData: Preferences): Preferences {
        val prefs = currentData.toMutablePreferences()
        val fields = GlancePrefs.f1LiveFields.key
        prefs[fields]?.let { prefs[fields] = F1LiveField.migrateToTop3(it) }
        prefs[GlancePrefs.f1Top3Migrated] = true
        return prefs.toPreferences()
    }

    override suspend fun cleanUp() = Unit
}

/**
 * Once: drops the values of settings removed in the settings redesign (docs/SETTINGS.md), so the
 * defaults the app now always uses apply: "Most important first" (smartspace_single_line; the
 * ranker now always picks the front card, which was the default) and the leave-by travel mode
 * (smartspace_leave_by_mode; driving was its only option and nothing read it). Runs while either
 * key is still stored, so it needs no marker.
 */
internal object SettingsCleanupMigration : DataMigration<Preferences> {
    val REMOVED_KEYS = listOf("smartspace_single_line", "smartspace_leave_by_mode")

    override suspend fun shouldMigrate(currentData: Preferences): Boolean =
        currentData.asMap().keys.any { it.name in REMOVED_KEYS }

    override suspend fun migrate(currentData: Preferences): Preferences {
        val prefs = currentData.toMutablePreferences()
        currentData.asMap().keys.filter { it.name in REMOVED_KEYS }.forEach { prefs -= it }
        return prefs.toPreferences()
    }

    override suspend fun cleanUp() = Unit
}
