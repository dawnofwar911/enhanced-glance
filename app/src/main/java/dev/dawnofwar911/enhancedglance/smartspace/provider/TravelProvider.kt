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

package dev.dawnofwar911.enhancedglance.smartspace.provider

import dev.dawnofwar911.enhancedglance.smartspace.model.withSubtitle
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceSubtitle
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWidePanels
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.telephony.TelephonyManager
import android.util.Log
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.SettingsActivity
import dev.dawnofwar911.enhancedglance.SettingsRoutes
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceBold
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceLocation
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceNet
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceWeather
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceAction
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import dev.dawnofwar911.enhancedglance.travel.TravelMode
import dev.dawnofwar911.enhancedglance.units.GlanceUnits
import java.util.Currency
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlinx.coroutines.CancellationException

/**
 * Enhanced Glance: Travel mode ([TravelMode]). Shows only while the phone is away from home:
 * "Spain · £1 = €1.20" with "Home is 1 h behind · 22°C Sunny" under it. Home (country and time
 * zone) is detected the first time this runs (the SIM's country, else the phone's region; the
 * time zone in use, or the home country's first) and can be changed in Cards › Calendar & travel
 * › Travel mode. The rate is fetched at most daily; the weather is the weather card's own (same
 * request, same cache). On by default, since it shows nothing at home.
 */
class TravelProvider(context: Context) :
    SmartspaceDataSource(
        context,
        R.string.smartspace_travel,
        GlancePrefs.travel,
    ) {

    override val usesNetwork = true

    private val icon = Icon.createWithResource(context, R.drawable.ic_smartspace_flight)

    private val openSettings: PendingIntent by lazy {
        PendingIntent.getActivity(
            context,
            REQUEST_SETTINGS,
            Intent(context, SettingsActivity::class.java)
                .putExtra(SettingsActivity.EXTRA_ROUTE, SettingsRoutes.TRAVEL)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    override suspend fun snapshot(env: Env): Snapshot {
        val prefs = env.prefs
        val (homeCountry, homeZone) = TravelHome.ensure(context, prefs)
        val network = TravelHome.networkCountry(context)
        val zone = TimeZone.getDefault().id
        if (!TravelMode.isAbroad(homeCountry, network, homeZone, zone, env.now)) return Snapshot(emptyList())
        val here = TravelMode.region(network)
        val placeName = here?.let { Locale("", it).getDisplayCountry(Locale.getDefault()) }?.takeIf { it.isNotBlank() }
            ?: TimeZone.getDefault().getDisplayName(false, TimeZone.LONG, Locale.getDefault())

        val money = if (prefs[GlancePrefs.travelShowRate]) rateOf(homeCountry, here, env.network) else null
        val rate = money?.let { context.getString(R.string.travel_rate, symbol(it.from), symbol(it.to), TravelMode.formatRate(it.rate)) }
        val offset = if (prefs[GlancePrefs.travelShowTime] && TravelMode.timeDiffers(homeZone, zone, env.now)) {
            TravelMode.homeOffsetHours(homeZone, zone, env.now)
        } else {
            null
        }
        val time = offset?.let { homeTimeText(it) }
        val current = if (prefs[GlancePrefs.travelShowWeather]) weatherNow(env) else null
        val weather = current?.let { "${it.text} ${context.getString(conditionFor(it.kind))}" }

        val title = listOfNotNull(placeName, rate).joinToString(GlanceBold.SEPARATOR)
        // Enhanced Glance: home time first, the weather goes first when room is short.
        val timePart = GlanceSubtitle.part(time, priority = GlanceSubtitle.HIGH)
        val weatherPart = GlanceSubtitle.part(weather, priority = GlanceSubtitle.MEDIUM)
        val target = SmartspaceTarget(
            id = "travel-${here ?: zone}",
            headerAction = SmartspaceAction(
                id = "travel-action",
                icon = icon,
                title = context.getString(R.string.travel_title, title),
                pendingIntent = openSettings,
            ).withSubtitle(listOf(timePart, weatherPart)),
            score = SCORE,
            featureType = SmartspaceTarget.FeatureType.FEATURE_TIPS,
            bold = GlanceBold.Info(
                eyebrow = context.getString(R.string.travel_eyebrow, placeName),
                headline = rate ?: time ?: placeName,
            ).withSupport(listOf(if (rate != null) timePart else null, weatherPart)),
            wide = widePanel(money, offset, current, weather),
        )
        return Snapshot(listOf(target), fetchAt = if (rate == null && prefs[GlancePrefs.travelShowRate]) env.now + HOUR else null)
    }

    /** A rate from home's currency to the local one. */
    private data class Money(val from: String, val to: String, val rate: Double)

    /**
     * Enhanced Glance: the wide card's panel: money (10 of home's currency in the local one and
     * back), time (how far home is ahead or behind) and the weather here with today's range.
     */
    private fun widePanel(money: Money?, offset: Double?, current: GlanceWeather.Current?, weather: String?): GlanceWide.Detail? {
        val stats = listOfNotNull(
            money?.let { m ->
                GlanceWide.Stat(
                    value = "${symbol(m.from)}10 = ${symbol(m.to)}${GlanceWidePanels.money(10 * m.rate)}",
                    label = context.getString(R.string.wide_money),
                    sub = "${symbol(m.to)}10 = ${symbol(m.from)}${GlanceWidePanels.money(10 / m.rate)}",
                )
            },
            // The clock at home ("21:26") with how far off it is under it: the card's subtitle
            // already says "Home is 1 h behind", so the panel adds the time itself.
            offset?.let { GlanceWide.Stat(value = homeClock(it), label = context.getString(R.string.wide_time_at_home), sub = TravelMode.offsetLabel(it)) },
            weather?.let {
                GlanceWide.Stat(
                    value = it,
                    label = context.getString(R.string.wide_weather),
                    sub = current?.high?.let { h -> current.low?.let { l -> context.getString(R.string.wide_high_low, Math.round(h).toInt(), Math.round(l).toInt()) } },
                )
            },
        )
        return if (stats.isEmpty()) null else GlanceWide.Detail.Stats(stats)
    }

    /** Home's currency to the local one, or null when there is no rate to show (same currency, not published, offline). */
    private suspend fun rateOf(homeCountry: String?, here: String?, network: Boolean): Money? {
        val from = TravelMode.currencyOf(homeCountry)
        val to = TravelMode.currencyOf(here)
        if (!TravelMode.rateAvailable(from, to)) return null
        val url = TravelMode.rateUrl(from!!, to!!)
        val rate = try {
            TravelMode.parseRate(GlanceNet.get(context, url, TravelMode.RATE_MAX_AGE_MS, network = network), to)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e !is GlanceNet.OfflineException) Log.d(TAG, "Rate unavailable: ${e.javaClass.simpleName}")
            null
        } ?: return null
        return Money(from, to, rate)
    }

    private fun symbol(code: String): String = runCatching { Currency.getInstance(code).getSymbol(Locale.getDefault()) }.getOrDefault(code)

    /** The time at home now, [hours] from the time here, in the user's clock format. */
    private fun homeClock(hours: Double, now: Long = System.currentTimeMillis()): String =
        GlanceUnits.timeFormat(context).format(java.util.Date(now + Math.round(hours * HOUR)))

    /** "Home is 1 h behind" / "Home is 5 h 30 min ahead". */
    private fun homeTimeText(hours: Double): String {
        val label = TravelMode.offsetLabel(abs(hours)).removePrefix("+")
        return context.getString(if (hours < 0) R.string.travel_home_behind else R.string.travel_home_ahead, label)
    }

    /** The weather card's cached answer (fetched in refresh jobs only), for "22°C Sunny". */
    private suspend fun weatherNow(env: Env): GlanceWeather.Current? {
        val location = GlanceLocation.last(context, env.prefs) ?: return null
        val fahrenheit = GlanceUnits.fahrenheit()
        val url = GlanceWeather.url(location.first, location.second, fahrenheit)
        val current = try {
            GlanceWeather.parse(GlanceNet.get(context, url, GlanceWeather.MAX_AGE_MS, network = env.network), fahrenheit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } ?: return null
        val fetchedAt = GlanceNet.fetchedAt(context, url) ?: 0L
        if (env.now - fetchedAt > GlanceWeather.STALE_MS) return null
        return current
    }

    private fun conditionFor(kind: GlanceWeather.Kind): Int = when (kind) {
        GlanceWeather.Kind.CLEAR -> R.string.weather_clear
        GlanceWeather.Kind.PARTLY_CLOUDY -> R.string.weather_partly_cloudy
        GlanceWeather.Kind.CLOUDY -> R.string.weather_cloudy
        GlanceWeather.Kind.FOG -> R.string.weather_fog
        GlanceWeather.Kind.RAIN -> R.string.weather_rain
        GlanceWeather.Kind.SNOW -> R.string.weather_snow
        GlanceWeather.Kind.STORM -> R.string.weather_storm
    }

    override fun sample(now: Long): List<SmartspaceTarget> = listOf(
        SmartspaceTarget(
            id = "travel-sample",
            headerAction = SmartspaceAction(
                id = "travel-sample-action",
                icon = icon,
                title = context.getString(R.string.travel_title, context.getString(R.string.travel_sample_title)),
                subtitle = context.getString(R.string.travel_sample_support),
            ),
            score = SCORE,
            featureType = SmartspaceTarget.FeatureType.FEATURE_TIPS,
            bold = GlanceBold.Info(
                eyebrow = context.getString(R.string.travel_eyebrow, context.getString(R.string.travel_sample_place)),
                headline = context.getString(R.string.travel_sample_rate),
                support = context.getString(R.string.travel_sample_support),
            ),
            wide = widePanel(
                Money("GBP", "EUR", 1.2),
                -1.0,
                SAMPLE_WEATHER,
                "${SAMPLE_WEATHER.text} ${context.getString(conditionFor(SAMPLE_WEATHER.kind))}",
            ),
        ),
    )

    private companion object {
        const val TAG = "TravelProvider"
        const val REQUEST_SETTINGS = 0x7A00
        const val HOUR = 60 * 60 * 1000L
        const val SCORE = 1.5f

        /** The sample card's weather ("22°C Sunny", as its subtitle), with a range for the panel. */
        val SAMPLE_WEATHER = GlanceWeather.Current(22.0, 0, isDay = true, fahrenheit = false, high = 25.0, low = 16.0)
    }
}

/** Travel mode's home: detected once, kept in the settings, editable on the Travel mode page. */
object TravelHome {
    fun networkCountry(context: Context): String? = runCatching {
        context.getSystemService(TelephonyManager::class.java)?.networkCountryIso
    }.getOrNull()?.takeIf { it.isNotBlank() }

    private fun simCountry(context: Context): String? = runCatching {
        context.getSystemService(TelephonyManager::class.java)?.simCountryIso
    }.getOrNull()?.takeIf { it.isNotBlank() }

    /** What home would be detected as now: (country, time zone). */
    fun detect(context: Context): Pair<String, String> {
        val country = TravelMode.region(simCountry(context)) ?: TravelMode.region(Locale.getDefault().country) ?: ""
        val here = TravelMode.region(networkCountry(context))
        val zone = if (here == null || here == country) {
            TimeZone.getDefault().id
        } else {
            runCatching { android.icu.util.TimeZone.getAvailableIDs(country).firstOrNull() }.getOrNull() ?: TimeZone.getDefault().id
        }
        return country to zone
    }

    /** The stored home, detecting and storing it the first time. */
    suspend fun ensure(context: Context, prefs: androidx.datastore.preferences.core.Preferences): Pair<String, String> {
        val country = prefs[GlancePrefs.travelHomeCountry]
        val zone = prefs[GlancePrefs.travelHomeZone]
        if (country.isNotBlank() && zone.isNotBlank()) return country to zone
        val (c, z) = detect(context)
        val store = GlancePrefs.get(context)
        if (country.isBlank() && c.isNotBlank()) store.set(GlancePrefs.travelHomeCountry, c)
        if (zone.isBlank()) store.set(GlancePrefs.travelHomeZone, z)
        return country.ifBlank { c } to zone.ifBlank { z }
    }
}
