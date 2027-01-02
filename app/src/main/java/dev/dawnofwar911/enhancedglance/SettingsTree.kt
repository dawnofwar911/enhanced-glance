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

/**
 * Every settings page, by route (docs/SETTINGS.md, "Structure"). A route is its parent's route, a
 * slash and its own name ("cards/calendar/leave_by"), so the tree is the routes themselves: the
 * parent is what comes before the last slash, the top-level page what comes before the first.
 * Pure Kotlin, unit tested on the JVM (SettingsTreeTest).
 */
internal object SettingsRoutes {
    const val HOME = "home"
    const val SEARCH = "search"

    const val CARDS = "cards"
    const val CALENDAR = "cards/calendar"
    const val LEAVE_BY = "cards/calendar/leave_by"
    const val COMMUTE = "cards/calendar/commute"
    const val COUNTDOWNS = "cards/calendar/countdowns"
    const val TRAVEL = "cards/calendar/travel"
    const val TASKS = "cards/calendar/tasks"
    const val WEATHER = "cards/weather"
    const val WARNINGS = "cards/weather/warnings"
    const val UV = "cards/weather/uv"
    const val POLLEN = "cards/weather/pollen"
    const val TIMERS = "cards/timers"
    const val GOOGLE_HOME_TIMERS = "cards/timers/google_home"
    const val NEXT_ALARM = "cards/timers/next_alarm"
    const val SPORT = "cards/sport"
    const val F1 = "cards/sport/f1"
    const val F1_SESSIONS = "cards/sport/f1/sessions"
    const val F1_LIVE = "cards/sport/f1/live"
    const val F1_ALERTS = "cards/sport/f1/alerts"
    const val FOOTBALL = "cards/sport/football"
    const val FOOTBALL_ADD = "cards/sport/football/add"
    const val NOW_PLAYING = "cards/now_playing"
    const val ENERGY = "cards/energy"
    const val ENERGY_PRICES = "cards/energy/prices"
    const val DEVICES = "cards/devices"
    const val EARBUDS = "cards/devices/earbuds"

    const val LAYOUT = "layout"
    const val DATE_TIME = "layout/date_time"

    /** Look and units (its route kept from when the page was called Appearance). */
    const val APPEARANCE = "appearance"
    const val UNITS = "appearance/units"

    const val CONNECTIONS = "connections"
    const val HOME_ASSISTANT = "connections/home_assistant"
    const val GOOGLE_HOME = "connections/google_home"
    const val ENERGY_ACCOUNT = "connections/energy"

    const val API = "api"
    const val API_TRUSTED = "api/trusted"

    const val LAUNCHER = "launcher"

    const val ABOUT = "about"
    const val UPDATES = "about/updates"
    const val DEVELOPER = "about/developer"
    const val BACKUP = "about/backup"

    /** The home's categories, in the order it lists them. */
    val CATEGORIES = listOf(CARDS, LAYOUT, APPEARANCE, CONNECTIONS, API, LAUNCHER, ABOUT)

    /** Every page but the home. */
    val ALL = listOf(
        SEARCH,
        CARDS, CALENDAR, LEAVE_BY, COMMUTE, COUNTDOWNS, TRAVEL, TASKS, WEATHER, WARNINGS, UV, POLLEN, TIMERS, GOOGLE_HOME_TIMERS, NEXT_ALARM,
        SPORT, F1, F1_SESSIONS, F1_LIVE, F1_ALERTS, FOOTBALL, FOOTBALL_ADD, NOW_PLAYING, ENERGY, ENERGY_PRICES,
        DEVICES, EARBUDS,
        LAYOUT, DATE_TIME,
        APPEARANCE, UNITS,
        CONNECTIONS, HOME_ASSISTANT, GOOGLE_HOME, ENERGY_ACCOUNT,
        API, API_TRUSTED,
        LAUNCHER,
        ABOUT, UPDATES, DEVELOPER, BACKUP,
    )

    fun isKnown(route: String?): Boolean = route != null && (route == HOME || route in ALL)

    /**
     * The page a deep link (SettingsActivity.EXTRA_ROUTE: the update notification, a launcher's
     * link) opens, or null for the home: any page of the tree but the home and search.
     */
    fun deepLink(route: String?): String? = route?.takeIf { isKnown(it) && it != HOME && it != SEARCH }

    /** The top-level page a route belongs to. */
    fun topOf(route: String?): String? = route?.substringBefore('/')

    /** The page above [route] (the home for a category), or null for the home. */
    fun parentOf(route: String): String? = when {
        route == HOME -> null
        '/' in route -> route.substringBeforeLast('/')
        else -> HOME
    }

    /** The pages from the category down to [route] (the home not included). */
    fun pathOf(route: String): List<String> =
        if (route == HOME) emptyList() else generateSequence(route) { parentOf(it)?.takeIf { p -> p != HOME } }.toList().reversed()
}

/**
 * Settings search (the search button on the home, as in Enhanced Feed): every option of every
 * page, by a stable id, with the page it is on, the stored keys it changes and words someone might
 * search for it by. The names shown come from string resources (SettingsSearchScreen.kt); the
 * filter is Enhanced Feed's: every word of the query has to match the name, the page names above it
 * or the keywords; names that start with the query come first. Pure Kotlin, unit tested on the JVM.
 */
internal object SettingsSearch {
    data class Option(val id: String, val route: String, val keys: List<String> = emptyList(), val keywords: String = "")

    /** An option with its words filled in for the filter. */
    data class Entry(val option: Option, val title: String, val breadcrumb: String)

    fun filter(entries: List<Entry>, query: String): List<Entry> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        val words = q.split(Regex("\\s+"))
        return entries
            .filter { e ->
                val text = "${e.title} ${e.breadcrumb} ${e.option.keywords}".lowercase()
                words.all { it in text }
            }
            .sortedBy { e ->
                val t = e.title.lowercase()
                when {
                    t.startsWith(q) -> 0
                    q in t -> 1
                    words.all { it in t } -> 2
                    else -> 3
                }
            }
    }

    private fun o(id: String, route: String, vararg keys: String, keywords: String = "") = Option(id, route, keys.toList(), keywords)

    /** Every option in the settings, in page order. */
    val OPTIONS: List<Option> = with(SettingsRoutes) {
        listOf(
            // Cards
            o("preview", CARDS, "glance_preview_until", keywords = "try sample demo test"),
            o("app_cards", CARDS, "enable_smartspace_app_cards", keywords = "other apps tasker home assistant api post"),
            // Calendar & travel
            o("calendar_events", CALENDAR, "enable_smartspace_calendar_events", keywords = "meetings appointments agenda"),
            o("birthdays", CALENDAR, "enable_smartspace_birthdays", keywords = "contacts anniversary"),
            o("countdowns", CALENDAR, "enable_smartspace_countdowns", keywords = "countdown days until dates events holiday anniversary"),
            o("countdown_list", COUNTDOWNS, "user_countdowns", keywords = "countdown dates edit delete emoji yearly"),
            o("countdown_add", COUNTDOWNS, keywords = "countdown new date add"),
            o("countdown_lead", COUNTDOWNS, "countdown_lead_days", keywords = "countdown show from days before lead"),
            o("leave_by", CALENDAR, "enable_smartspace_leave_by", keywords = "travel drive driving traffic directions"),
            o("leave_by_buffer", LEAVE_BY, "smartspace_leave_by_buffer_minutes", keywords = "leave by extra time minutes"),
            o("commute", CALENDAR, "enable_smartspace_commute", keywords = "work drive leave"),
            o("commute_address", COMMUTE, "commute_work_address", keywords = "commute office postcode"),
            o("commute_days", COMMUTE, "commute_days", keywords = "commute weekdays"),
            o("commute_arrive", COMMUTE, "commute_arrive_minutes", keywords = "commute leave time"),
            o("flights", CALENDAR, "enable_smartspace_flights", keywords = "plane travel gate"),
            o("travel", CALENDAR, "enable_smartspace_travel", keywords = "travel mode abroad holiday trip currency exchange"),
            o("travel_home_country", TRAVEL, "travel_home_country", keywords = "travel home country region"),
            o("travel_home_zone", TRAVEL, "travel_home_zone", keywords = "travel home time zone"),
            o("travel_detect", TRAVEL, keywords = "travel detect home again"),
            o("travel_show_time", TRAVEL, "travel_show_time", keywords = "travel time at home difference"),
            o("travel_show_rate", TRAVEL, "travel_show_rate", keywords = "travel exchange rate currency money"),
            o("travel_show_weather", TRAVEL, "travel_show_weather", keywords = "travel local weather"),
            o("tasks", CALENDAR, "enable_smartspace_tasks", keywords = "tasks reminders to-do todo tasks.org opentasks due overdue"),
            o("tasks_apps", TASKS, keywords = "tasks.org opentasks google tasks permission allow"),
            o("tasks_overdue", TASKS, "tasks_overdue", keywords = "overdue late tasks"),
            o("wallet_passes", CALENDAR, "enable_smartspace_wallet_passes", keywords = "boarding tickets wallet passes"),
            o("parcels", CALENDAR, "enable_smartspace_parcels", keywords = "delivery deliveries packages"),
            // Weather & sky
            o("weather", WEATHER, "enable_smartspace_weather", keywords = "forecast temperature"),
            o("rain", WEATHER, "enable_smartspace_rain", keywords = "precipitation umbrella"),
            o("warnings", WEATHER, "enable_smartspace_weather_warnings", keywords = "met office meteoalarm storm alerts"),
            o("warnings_source", WARNINGS, "weather_warning_source", keywords = "met office meteoalarm"),
            o("warnings_region", WARNINGS, "smartspace_weather_warning_region", keywords = "met office area"),
            o("warnings_country", WARNINGS, "weather_warning_country", keywords = "meteoalarm europe"),
            o("warnings_area", WARNINGS, "weather_warning_area", keywords = "meteoalarm region"),
            o("uv", WEATHER, "enable_smartspace_uv", keywords = "sun ultraviolet sunscreen"),
            o("uv_threshold", UV, "uv_threshold", keywords = "uv index level"),
            o("pollen", WEATHER, "enable_smartspace_pollen", keywords = "hay fever allergy"),
            o("pollen_level", POLLEN, "pollen_level", keywords = "pollen moderate high"),
            o("golden_hour", WEATHER, "enable_smartspace_golden_hour", keywords = "sunset photo"),
            o("background_location", WEATHER, keywords = "location permission background gps"),
            // Timers & alarms
            o("phone_timers", TIMERS, "enable_smartspace_phone_timers", keywords = "clock stopwatch"),
            o("google_home_timers", TIMERS, "enable_smartspace_google_home_timers", keywords = "nest speaker"),
            o("google_home_account", GOOGLE_HOME_TIMERS, keywords = "google home sign in account"),
            o("timers_nearby", GOOGLE_HOME_TIMERS, keywords = "nearby devices permission wi-fi local network"),
            o("next_alarm", TIMERS, "enable_smartspace_next_alarm", keywords = "wake clock"),
            o("alarm_app", NEXT_ALARM, "smartspace_alarm_app", keywords = "clock samsung google sleep as android"),
            // Sport
            o("f1", SPORT, "enable_smartspace_f1", keywords = "formula 1 race motorsport"),
            o("f1_preview", F1, keywords = "formula 1 replay demo"),
            o("f1_drivers", F1, "f1_follow_drivers", keywords = "formula 1 follow"),
            o("f1_teams", F1, "f1_follow_teams", keywords = "formula 1 follow constructors"),
            o("f1_sessions", F1, "f1_sessions", keywords = "formula 1 race sprint qualifying practice"),
            o("f1_countdown", F1, "f1_countdown", keywords = "formula 1 before"),
            o("f1_live_card", F1, "f1_live_card", keywords = "formula 1 live timing"),
            o("f1_live_fields", F1_LIVE, "f1_live_fields", keywords = "formula 1 top 3 gaps lap flags pit"),
            o("f1_results", F1, "f1_results_hours", keywords = "formula 1 podium"),
            o("f1_tap", F1, "f1_tap", keywords = "formula 1 tap open standings live timing"),
            o("f1_alerts", F1, "f1_alerts", keywords = "formula 1 notifications"),
            o("f1_notifications", F1_ALERTS, keywords = "formula 1 permission notify"),
            o("f1_exact_alarm", F1_ALERTS, keywords = "formula 1 alarms reminders permission"),
            o("football", SPORT, "enable_smartspace_football", keywords = "soccer scores fixtures"),
            o(
                "football_teams", FOOTBALL, "smartspace_football_teams", "smartspace_football_team_id", "smartspace_football_league",
                keywords = "soccer club order short name",
            ),
            o("football_add", FOOTBALL_ADD, keywords = "soccer search league club national"),
            // Now playing
            o("now_playing", NOW_PLAYING, "enable_smartspace_now_playing", keywords = "media music media controls"),
            o("house_include", NOW_PLAYING, "enable_smartspace_house_now_playing", keywords = "speakers tv house"),
            o("house_cast", NOW_PLAYING, "smartspace_house_source_cast", keywords = "chromecast nest"),
            o("house_ha", NOW_PLAYING, "smartspace_house_source_home_assistant", keywords = "media players"),
            o("house_nearby", NOW_PLAYING, keywords = "nearby devices permission wi-fi"),
            o("house_idle", NOW_PLAYING, "smartspace_house_idle_minutes", keywords = "paused idle stale tv spotify connect minutes"),
            o("house_ignore", NOW_PLAYING, "smartspace_house_ignored", "smartspace_house_allowed", "smartspace_house_ignored_names", keywords = "yoto hide ignore shared controls"),
            // Energy
            o("energy", ENERGY, "enable_smartspace_octopus", keywords = "octopus electricity power"),
            o("energy_supplier", ENERGY, "energy_supplier", keywords = "octopus"),
            o("energy_tariff", ENERGY, "energy_tariff", keywords = "agile tracker go cosy flexible"),
            o("energy_account_link", ENERGY, keywords = "account api key"),
            o("energy_postcode", ENERGY, "energy_postcode", keywords = "region"),
            o("energy_carbon", ENERGY, "energy_carbon", keywords = "co2 green grid"),
            o("energy_window", ENERGY_PRICES, "energy_window_hours", keywords = "cheapest greenest hours"),
            o("energy_cheap", ENERGY_PRICES, "smartspace_octopus_cheap_pence", keywords = "price pence threshold"),
            o("energy_peak", ENERGY_PRICES, "smartspace_octopus_peak_pence", keywords = "price pence threshold"),
            o("energy_usage", ENERGY, "energy_usage", keywords = "smart meter kwh"),
            // Phone & devices
            o("battery_status", DEVICES, "enable_smartspace_battery_status", keywords = "charging"),
            o("headphone_battery", DEVICES, "enable_smartspace_headphone_battery", keywords = "earbuds headphones watch bluetooth"),
            o("device_watch", EARBUDS, "device_battery_watch", keywords = "wear os watch"),
            o("device_low_nudge", EARBUDS, "device_battery_low_nudge", keywords = "battery low charge"),
            o("device_low_level", EARBUDS, "device_battery_low", keywords = "battery percent"),
            o("torch", DEVICES, "enable_smartspace_torch", keywords = "flashlight torch"),
            // Layout
            o("size_backdrop", LAYOUT, keywords = "origami height rows width full background plate frosted size position"),
            o("wide_layout", LAYOUT, "glance_wide_layout", keywords = "wide fold unfolded inner screen tablet tiles dashboard full width"),
            o("wide_tiles", LAYOUT, "glance_wide_tiles", keywords = "wide tiles next in order pinned fold"),
            o("wide_pinned", LAYOUT, "glance_wide_pinned", keywords = "wide tiles pin pinned cards fold"),
            o("show_date", DATE_TIME, "smartspace_show_date", keywords = "header"),
            o("calendar_system", DATE_TIME, "smartspace_calendar", keywords = "gregorian persian lunar"),
            o("show_time", DATE_TIME, "smartspace_show_time", keywords = "clock header"),
            // Look and units
            o("colours", APPEARANCE, "glance_colour_source", keywords = "appearance colour color theme launcher origami system"),
            o("widget_height", APPEARANCE, keywords = "size rows resize bold"),
            o("bold_plate", APPEARANCE, "pref_foldGlanceBoldPlate", keywords = "background plate"),
            o("plate_opacity", APPEARANCE, "glance_plate_opacity", keywords = "plate transparency"),
            o("wide_plate", APPEARANCE, "glance_wide_plate", keywords = "wide tiles plate background fold"),
            o("text_colour", APPEARANCE, "glance_text_color", keywords = "text color light dark"),
            o("paging", APPEARANCE, "glance_widget_paging", keywords = "taps stack swipe"),
            o("rotate", APPEARANCE, "glance_auto_rotate", keywords = "rotate automatic"),
            o("rotate_interval", APPEARANCE, "glance_rotate_seconds", keywords = "rotate seconds"),
            o("time_format", UNITS, "smartspace_time_format", keywords = "12 24 hour clock am pm units formats"),
            o("language", APPEARANCE, keywords = "language translation locale deutsch français español italiano nederlands polski português"),
            o("units_temperature", UNITS, "units_temperature", keywords = "celsius fahrenheit degrees units weather"),
            o("units_distance", UNITS, "units_distance", keywords = "kilometres kilometers miles km mi units"),
            // Connections
            o("ha_url", HOME_ASSISTANT, keywords = "home assistant server address"),
            o("ha_token", HOME_ASSISTANT, keywords = "home assistant long-lived access token"),
            o("ha_status", HOME_ASSISTANT, keywords = "home assistant connection"),
            o("ha_forget", HOME_ASSISTANT, keywords = "home assistant remove"),
            o("google_home_sign_in", GOOGLE_HOME, keywords = "google home account sign out"),
            o("energy_api_key", ENERGY_ACCOUNT, keywords = "octopus energy key"),
            o("energy_account_number", ENERGY_ACCOUNT, keywords = "octopus energy account"),
            o("energy_forget", ENERGY_ACCOUNT, keywords = "octopus energy remove"),
            // Cards API
            o("api_main", API, "enable_smartspace_app_cards", keywords = "cards from other apps"),
            o("api_guide", API, keywords = "help docs tasker home assistant"),
            o("api_allow", API, keywords = "post open posting"),
            o("api_key", API, keywords = "copy key"),
            o("api_new_key", API, keywords = "regenerate key"),
            o("api_trusted", API, keywords = "trusted packages apps"),
            o("api_copy_ha", API, keywords = "home assistant example yaml"),
            o("api_copy_tasker", API, keywords = "tasker example shell"),
            o("api_test", API, keywords = "test card sample"),
            o("api_clear", API, keywords = "clear posted cards"),
            // Launcher mode
            o("launcher_smartspacer", LAUNCHER, keywords = "smartspacer launcher other launchers"),
            // About & troubleshooting
            o("version", ABOUT, keywords = "build about"),
            o("source", ABOUT, keywords = "github code"),
            o("update_channel", UPDATES, keywords = "stable nightly release beta channel"),
            o("update_check", UPDATES, keywords = "update install download"),
            o("whats_new", UPDATES, keywords = "release notes changelog"),
            o("latest_release", UPDATES, keywords = "github release download nightly latest build"),
            o("whats_new_after_update", UPDATES, keywords = "release notes changelog after update automatic"),
            o("update_auto", UPDATES, keywords = "daily check notification"),
            o("run_setup", ABOUT, keywords = "first run welcome onboarding wizard"),
            o("backup", ABOUT, keywords = "backup restore export import save settings file"),
            o("backup_include_secrets", BACKUP, keywords = "backup keys tokens sign-ins password encrypted"),
            o("backup_export", BACKUP, keywords = "backup export save settings file json"),
            o("backup_import", BACKUP, keywords = "restore import load settings file json"),
            o("debug_report", ABOUT, keywords = "bug logs report troubleshooting"),
            // Developer options: the Show developer options switch first, as on the page
            o("developer_options", DEVELOPER, keywords = "developer options debug hide testing turn off"),
            o("motion_log", DEVELOPER, keywords = "animation frame debug developer log"),
            o("f1_replay", DEVELOPER, keywords = "formula 1 replay speed developer status live"),
        )
    }

    /**
     * What decides whether a row that depends on another setting of its page is shown (origami-core
     * DESIGN.md 4.7: a row that doesn't apply is hidden, keeps its value and is left out of search).
     * Read from the stored settings by the search screen; the defaults are the stored defaults.
     */
    data class Shown(
        /** Now playing › Include other devices at home. */
        val houseInclude: Boolean = true,
        /** Date & time › Date. */
        val showDate: Boolean = true,
        /** Weather warnings › Source ("auto", "metoffice", "meteoalarm"). */
        val warningSource: String = WARNING_SOURCE_AUTO,
        /** Energy › Supplier is set (not None). */
        val hasSupplier: Boolean = true,
        /** Earbuds & watch battery › Nudge when low. */
        val lowBatteryNudge: Boolean = true,
        /** Look and units › Background plate. */
        val boldPlate: Boolean = false,
        /** Look and units › Moving between cards is Stack swipe. */
        val stack: Boolean = false,
        /** Look and units › Rotate automatically. */
        val autoRotate: Boolean = false,
        /** Layout › Wide layout is Card + tiles or Dashboard (not Wide card). */
        val wideTiles: Boolean = true,
        /** Layout › Tiles show pinned cards first. */
        val widePinned: Boolean = false,
        /** Origami hosts the Glance and speaks glance-settings v1, so Layout has its Size and backdrop row. */
        val origamiSize: Boolean = false,
    )

    const val WARNING_SOURCE_AUTO = "auto"
    const val WARNING_SOURCE_MET_OFFICE = "metoffice"
    const val WARNING_SOURCE_METEOALARM = "meteoalarm"

    /** Whether the row [id] applies (is on its page) in [state]; rows not listed always apply. */
    fun applies(id: String, state: Shown): Boolean = when (id) {
        "house_cast", "house_ha", "house_ignore" -> state.houseInclude
        "calendar_system" -> state.showDate
        "warnings_region" -> state.warningSource != WARNING_SOURCE_METEOALARM
        "warnings_country", "warnings_area" -> state.warningSource != WARNING_SOURCE_MET_OFFICE
        "energy_cheap", "energy_peak", "energy_tariff", "energy_account_link", "energy_usage" -> state.hasSupplier
        "device_low_level" -> state.lowBatteryNudge
        "plate_opacity" -> state.boldPlate
        "rotate" -> !state.stack
        "rotate_interval" -> !state.stack && state.autoRotate
        "wide_tiles" -> state.wideTiles
        "wide_pinned" -> state.wideTiles && state.widePinned
        // Under the widget's Plate on Look and units, while it is off (the layout is on another page).
        "wide_plate" -> !state.boldPlate
        "size_backdrop" -> state.origamiSize
        else -> true
    }

    /**
     * Whether [option] is listed by search: Developer options' rows only while that page is shown
     * (tap the version seven times; DeveloperOptions), so search never reveals the hidden page.
     */
    fun searchable(option: Option, developerShown: Boolean): Boolean =
        developerShown || SettingsRoutes.pathOf(option.route).none { it == SettingsRoutes.DEVELOPER }
}
