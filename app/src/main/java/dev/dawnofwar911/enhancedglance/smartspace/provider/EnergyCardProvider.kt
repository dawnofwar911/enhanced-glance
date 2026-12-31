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

import dev.dawnofwar911.enhancedglance.smartspace.model.withSubtitle
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceSubtitle
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWidePanels
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide
import android.content.Context
import dev.dawnofwar911.enhancedglance.units.GlanceUnits
import android.content.Intent
import android.graphics.drawable.Icon
import android.location.Geocoder
import android.net.Uri
import android.telephony.TelephonyManager
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.util.Log
import androidx.core.content.edit
import androidx.core.content.getSystemService
import androidx.datastore.preferences.core.Preferences
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.energy.EnergyProvider
import dev.dawnofwar911.enhancedglance.energy.EnergyRates
import dev.dawnofwar911.enhancedglance.energy.EnergySuppliers
import dev.dawnofwar911.enhancedglance.energy.GridCarbon
import dev.dawnofwar911.enhancedglance.energy.TariffKind
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceBackoff
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceBold
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceLocation
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceNet
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceAction
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import java.text.DecimalFormat
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The Energy card (was Origami's OctopusEnergyProvider). What it shows follows the tariff:
 * - Agile (half-hourly): today's cheapest window ("Cheapest 02:00–04:00 · 8.1p avg"), cheap power
 *   now, peak heads-up
 * - Tracker (daily): today's price and tomorrow's
 * - Go, Intelligent Go, Cosy: the off-peak window, from 2 h before it opens and while it lasts
 * - Flexible: the supplier's events only (Octopus Saving Sessions)
 * - other time-of-use tariffs: Origami's cheap-now and peak thresholds
 * - supplier events (Saving Sessions) on every tariff of a supplier that has them
 * - no supplier, or on "Always": GB grid carbon from the free Carbon Intensity API, the greenest
 *   window today and a warning while the grid is in its "high" band. Hidden outside Great Britain.
 * Supplier data refreshes every 30 min in refresh jobs, backing off when unreachable; redraws use
 * what was fetched. Generic: suppliers are [EnergyProvider]s in [EnergySuppliers].
 */
class EnergyCardProvider(context: Context) :
    SmartspaceDataSource(
        context,
        R.string.smartspace_octopus,
        GlancePrefs.energy,
    ) {

    private val icon = Icon.createWithResource(context, R.drawable.ic_smartspace_bolt)
    private val pence = DecimalFormat("0.#")
    private val kwh = DecimalFormat("0.0")
    private val store = context.getSharedPreferences(STORE, Context.MODE_PRIVATE)

    override val usesNetwork: Boolean = true

    private var data: EnergyProvider.Data? = null
    private var dataFor: String? = null
    private var dataAt = 0L
    private var retryAt = 0L
    private val backoff = GlanceBackoff()
    private var carbonRetryAt = 0L
    private val carbonBackoff = GlanceBackoff()

    override suspend fun snapshot(env: Env): Snapshot = withContext(Dispatchers.IO) {
        val prefs = env.prefs
        val now = System.currentTimeMillis()
        val supplier = EnergySuppliers.resolve(context, prefs[GlancePrefs.energySupplier])
        val picked = supplier?.let { EnergySuppliers.tariff(it, prefs[GlancePrefs.energyTariff]) }
        val outward = GridCarbon.outwardCode(prefs[GlancePrefs.energyPostcode])
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val startOfToday = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val startOfTomorrow = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

        // Supplier data: in refresh jobs (and once on a cold start), every 30 min.
        var supplierData: EnergyProvider.Data? = null
        if (supplier != null) {
            val key = "${supplier.id}|${picked?.key}|$outward|${prefs[GlancePrefs.energyUsage]}|${supplier.credentials(context)?.config?.value?.account}"
            synchronized(this@EnergyCardProvider) {
                if (dataFor != key) {
                    dataFor = key
                    data = null
                    dataAt = 0L
                    retryAt = 0L
                }
            }
            val online = env.network || dataAt == 0L
            if (online && now - dataAt > REFRESH_MS && now >= retryAt) {
                try {
                    data = supplier.load(
                        context,
                        EnergyProvider.Request(
                            now = now,
                            tariff = picked,
                            outward = outward ?: postcodeFromLocation(prefs, network = env.network),
                            wantUsage = prefs[GlancePrefs.energyUsage],
                            startOfToday = startOfToday,
                            startOfYesterday = today.minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(),
                        ),
                    )
                    dataAt = now
                    backoff.success()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.d(TAG, "Supplier unavailable: ${e.javaClass.simpleName}")
                    retryAt = now + backoff.failure()
                }
            }
            supplierData = data
        }

        val targets = ArrayList<SmartspaceTarget>()
        val kind = supplierData?.tariff
        if (supplier != null && supplierData != null) {
            targets += supplierTargets(supplier, supplierData, prefs, now, startOfTomorrow)
        }

        // Grid carbon: none chosen, a tariff with nothing price-based to say, or "Always".
        val carbonMode = prefs[GlancePrefs.energyCarbon]
        val wantCarbon = when (carbonMode) {
            CARBON_ON -> true
            CARBON_OFF -> false
            else -> supplier == null || kind == null || !kind.hasPriceCards
        }
        var carbonFetchAt: Long? = null
        if (wantCarbon) {
            val area = carbonArea(prefs, outward, env.network)
            if (area != null) {
                val url = GridCarbon.url(area.ifEmpty { null }, now)
                val online = env.network && now >= carbonRetryAt
                val forecast = try {
                    GridCarbon.parse(GlanceNet.get(context, url, GridCarbon.REFRESH_MS, network = online)).also { if (online) carbonBackoff.success() }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (e !is GlanceNet.OfflineException) Log.d(TAG, "Grid carbon unavailable: ${e.javaClass.simpleName}")
                    if (online) carbonRetryAt = now + carbonBackoff.failure()
                    // The URL moves with the half hour: fall back to the last forecast fetched.
                    lastCarbon(now)
                }
                if (forecast != null && forecast.slots.isNotEmpty()) {
                    if (online) store.edit { putString(KEY_LAST_CARBON_URL, url) }
                    val carbon = carbonPanel(forecast, prefs[GlancePrefs.energyWindowHours], now, startOfTomorrow)
                    targets += carbonTargets(forecast, prefs[GlancePrefs.energyWindowHours], now, startOfTomorrow).map { it.copy(wide = carbon) }
                }
                carbonFetchAt = maxOf((GlanceNet.fetchedAt(context, url) ?: 0L) + GridCarbon.REFRESH_MS, carbonRetryAt)
            }
        }

        val supplierFetchAt = if (supplier != null) maxOf(dataAt + REFRESH_MS, retryAt) else null
        Snapshot(
            targets,
            redrawAt = if (targets.isNotEmpty()) nextMinute(now) else now + 15 * MINUTE,
            fetchAt = listOfNotNull(supplierFetchAt, carbonFetchAt).minOrNull(),
        )
    }

    // --- supplier ---

    private fun supplierTargets(
        supplier: EnergyProvider,
        data: EnergyProvider.Data,
        prefs: Preferences,
        now: Long,
        startOfTomorrow: Long,
    ): List<SmartspaceTarget> {
        val out = ArrayList<SmartspaceTarget>()
        savingPhase(data.events, now)?.let { out += eventTarget(supplier, it, now) }
        val rates = data.rates
        when (data.tariff?.content) {
            TariffKind.Content.HALF_HOURLY -> {
                cheapestWindow(rates, prefs[GlancePrefs.energyWindowHours], now, startOfTomorrow)?.let { out += cheapestTarget(supplier, it, now) }
                EnergyRates.cheapNow(rates, prefs[GlancePrefs.octopusCheapPence], now)?.let { out += cheapTarget(supplier, it, now) }
                EnergyRates.peak(rates, prefs[GlancePrefs.octopusPeakPence], now)?.let { out += peakTarget(supplier, it, now) }
            }
            TariffKind.Content.DAILY -> EnergyRates.daily(rates, now)?.let { out += dailyTarget(supplier, it) }
            TariffKind.Content.OFF_PEAK -> EnergyRates.offPeak(rates, now)?.let { out += offPeakTarget(supplier, it, now) }
            TariffKind.Content.EVENTS_ONLY -> Unit
            TariffKind.Content.THRESHOLDS, null -> {
                EnergyRates.cheapNow(rates, prefs[GlancePrefs.octopusCheapPence], now)?.let { out += cheapTarget(supplier, it, now) }
                EnergyRates.peak(rates, prefs[GlancePrefs.octopusPeakPence], now)?.let { out += peakTarget(supplier, it, now) }
            }
        }
        // Enhanced Glance: the wide card's panel: the prices from now on (a chart) with now and the
        // cheapest window for the half-hourly cards; today and tomorrow for a daily price.
        val panel = when (data.tariff?.content) {
            TariffKind.Content.HALF_HOURLY, TariffKind.Content.THRESHOLDS, null -> pricePanel(rates, prefs, now, startOfTomorrow)
            TariffKind.Content.DAILY -> EnergyRates.daily(rates, now)?.let { dailyPanel(it) }
            else -> null
        }
        if (prefs[GlancePrefs.energyUsage]) usageTarget(supplier, data)?.let { out += it }
        return if (panel == null) out else out.map { if (it.id == "energy-usage") it else it.copy(wide = panel) }
    }

    /** The half-hourly prices from now on as a chart (green when cheap, red at the peak), with now and the cheapest window. */
    private fun pricePanel(rates: List<EnergyRates.Rate>, prefs: Preferences, now: Long, startOfTomorrow: Long): GlanceWide.Detail? {
        val points = GlanceWidePanels.upcoming(
            rates.map { GlanceWidePanels.Point(it.from, it.to ?: (it.from + 30 * MINUTE), it.pence.toFloat()) },
            now,
            CHART_POINTS,
        )
        if (points.size < 2) return null
        val span = cheapestWindow(rates, prefs[GlancePrefs.energyWindowHours], now, startOfTomorrow)
        val current = EnergyRates.currentRate(rates, now)
        return GlanceWide.Detail.Chart(
            chart = GlanceWide.ChartData(
                kind = GlanceWide.ChartKind.LEVEL_BARS,
                values = points.map { it.value },
                labels = GlanceWidePanels.labels(points, CHART_LABEL_EVERY) { time(it) },
                highlight = span?.let { GlanceWidePanels.rangeOf(points, it.from, it.to) },
                marker = 0,
                low = prefs[GlancePrefs.octopusCheapPence],
                high = prefs[GlancePrefs.octopusPeakPence],
                min = minOf(0f, points.minOf { it.value }),
            ),
            caption = context.getString(R.string.wide_pence_kwh),
            stats = listOfNotNull(
                current?.let { GlanceWide.Stat(value = context.getString(R.string.glance_bold_pence_kwh, pence.format(it.pence)), label = context.getString(R.string.wide_now)) },
                span?.let {
                    GlanceWide.Stat(
                        value = "${time(it.from)}–${time(it.to)}",
                        label = context.getString(R.string.wide_cheapest),
                        sub = context.getString(R.string.energy_bold_avg, pence.format(it.pence)),
                        accent = true,
                    )
                },
            ),
        )
    }

    /** A daily price (Tracker): today's and tomorrow's, and how they differ. */
    private fun dailyPanel(daily: EnergyRates.Daily): GlanceWide.Detail = GlanceWide.Detail.Stats(
        listOfNotNull(
            GlanceWide.Stat(value = context.getString(R.string.glance_bold_pence_kwh, pence.format(daily.today)), label = context.getString(R.string.energy_today)),
            daily.tomorrow?.let { t ->
                GlanceWide.Stat(
                    value = context.getString(R.string.glance_bold_pence_kwh, pence.format(t)),
                    label = context.getString(R.string.wide_tomorrow),
                    sub = GlanceWidePanels.signed(t - daily.today, 1) + "p",
                    accent = t < daily.today,
                )
            },
        ),
    )

    /** The grid's carbon intensity from now on as a chart, with now and the greenest window. */
    private fun carbonPanel(forecast: GridCarbon.Forecast, hours: Float, now: Long, startOfTomorrow: Long): GlanceWide.Detail? {
        val points = GlanceWidePanels.upcoming(forecast.slots.map { GlanceWidePanels.Point(it.from, it.to, it.gramsPerKwh.toFloat()) }, now, CHART_POINTS)
        if (points.size < 2) return null
        val current = GridCarbon.current(forecast.slots, now)
        val w = GridCarbon.greenest(forecast.slots, hours, now, GridCarbon.horizon(now, startOfTomorrow))
        return GlanceWide.Detail.Chart(
            chart = GlanceWide.ChartData(
                kind = GlanceWide.ChartKind.LEVEL_BARS,
                values = points.map { it.value },
                labels = GlanceWidePanels.labels(points, CHART_LABEL_EVERY) { time(it) },
                highlight = w?.let { GlanceWidePanels.rangeOf(points, it.from, it.to) },
                marker = 0,
                low = CARBON_LOW,
                high = CARBON_HIGH,
            ),
            caption = forecast.region?.let { "${context.getString(R.string.wide_grams_kwh)} · $it" } ?: context.getString(R.string.wide_grams_kwh),
            stats = listOfNotNull(
                current?.let { GlanceWide.Stat(value = context.getString(R.string.energy_grams, it.gramsPerKwh), label = context.getString(R.string.wide_now)) },
                w?.let {
                    GlanceWide.Stat(
                        value = "${time(it.from)}–${time(it.to)}",
                        label = context.getString(R.string.wide_greenest),
                        sub = context.getString(R.string.energy_grams, it.averageGrams),
                        accent = true,
                    )
                },
            ),
        )
    }

    /** Today's cheapest run of the window length; after 18:00 the published prices up to tomorrow evening count too. */
    private fun cheapestWindow(rates: List<EnergyRates.Rate>, hours: Float, now: Long, startOfTomorrow: Long): EnergyRates.Span? {
        val until = if (startOfTomorrow - now < 6 * HOUR) now + 24 * HOUR else startOfTomorrow
        return EnergyRates.cheapestWindow(rates, hours, now, until)
    }

    private sealed interface SavingPhase {
        val event: EnergyProvider.Event
        data class Before(override val event: EnergyProvider.Event, val minutesUntil: Long) : SavingPhase
        data class During(override val event: EnergyProvider.Event, val minutesLeft: Long) : SavingPhase
    }

    private fun savingPhase(events: List<EnergyProvider.Event>, now: Long): SavingPhase? {
        val s = events.firstOrNull { it.end > now && it.start - now <= EVENT_LEAD_MS } ?: return null
        return if (now >= s.start) {
            SavingPhase.During(s, ((s.end - now + MINUTE - 1) / MINUTE).coerceAtLeast(1))
        } else {
            SavingPhase.Before(s, ((s.start - now + MINUTE - 1) / MINUTE).coerceAtLeast(1))
        }
    }

    private fun eventTarget(supplier: EnergyProvider, phase: SavingPhase, now: Long): SmartspaceTarget {
        val s = phase.event
        val name = context.getString(supplier.eventNameRes)
        val subtitle = when (phase) {
            is SavingPhase.During -> context.getString(R.string.smartspace_octopus_ends_in, minutes(phase.minutesLeft))
            is SavingPhase.Before -> listOf(
                context.getString(R.string.smartspace_glance_in, minutes(phase.minutesUntil)),
                if (s.joined) context.getString(R.string.smartspace_octopus_joined) else context.getString(supplier.eventJoinRes),
            ).joinToString(" · ")
        }
        val score = when (phase) {
            is SavingPhase.During -> SCORE_EVENT_DURING
            is SavingPhase.Before -> if (phase.minutesUntil <= 60) SCORE_EVENT_LAST_HOUR else SCORE_EVENT_LATER
        }
        return target(
            "energy-event-${supplier.id}-${s.id}",
            "$name ${time(s.start)}–${time(s.end)}",
            subtitle,
            score,
            supplier.dashboardUrl,
            GlanceBold.Info(
                eyebrow = name,
                headline = "${time(s.start)}–${time(s.end)}",
                support = subtitle,
                progress = if (phase is SavingPhase.During) progress(s.start, s.end, now) else null,
            ),
        )
    }

    private fun cheapestTarget(supplier: EnergyProvider, span: EnergyRates.Span, now: Long): SmartspaceTarget {
        val during = now >= span.from
        val avg = pence.format(span.pence)
        val title = if (during) {
            context.getString(R.string.energy_cheapest_now, avg, time(span.to))
        } else {
            context.getString(R.string.energy_cheapest, dayTime(span.from), time(span.to), avg)
        }
        val soon = during || span.from - now <= HOUR
        return target(
            "energy-cheapest-${span.from}",
            title,
            null,
            if (soon) SCORE_WINDOW_SOON else SCORE_WINDOW,
            supplier.dashboardUrl,
            GlanceBold.Info(
                eyebrow = context.getString(R.string.energy_bold_cheapest),
                headline = "${dayTime(span.from)}–${time(span.to)}",
                support = context.getString(R.string.energy_bold_avg, avg),
                progress = if (during) progress(span.from, span.to, now) else null,
            ),
        )
    }

    private fun cheapTarget(supplier: EnergyProvider, span: EnergyRates.Span, now: Long): SmartspaceTarget = target(
        "energy-cheap",
        context.getString(R.string.smartspace_octopus_cheap_now, pence.format(span.pence), time(span.to)),
        null,
        SCORE_CHEAP,
        supplier.dashboardUrl,
        GlanceBold.Info(
            eyebrow = context.getString(R.string.glance_bold_cheap_power),
            headline = context.getString(R.string.glance_bold_pence_kwh, pence.format(span.pence)),
            support = context.getString(R.string.glance_bold_until, time(span.to)),
            progress = progress(span.from, span.to, now),
        ),
    )

    private fun peakTarget(supplier: EnergyProvider, span: EnergyRates.Span, now: Long): SmartspaceTarget {
        val subtitle = if (now >= span.from) {
            context.getString(R.string.smartspace_octopus_peak_now, pence.format(span.pence))
        } else {
            context.getString(R.string.smartspace_octopus_peak_up_to, pence.format(span.pence))
        }
        return target(
            "energy-peak-${span.from}",
            context.getString(R.string.smartspace_octopus_peak, time(span.from), time(span.to)),
            subtitle,
            SCORE_PEAK,
            supplier.dashboardUrl,
            GlanceBold.Info(
                eyebrow = context.getString(R.string.glance_bold_peak_price),
                headline = "${time(span.from)}–${time(span.to)}",
                support = subtitle,
                progress = if (now >= span.from) progress(span.from, span.to, now) else null,
            ),
        )
    }

    private fun offPeakTarget(supplier: EnergyProvider, span: EnergyRates.Span, now: Long): SmartspaceTarget {
        val p = pence.format(span.pence)
        val during = now >= span.from
        val title = if (during) {
            context.getString(R.string.energy_off_peak_now, p, time(span.to))
        } else {
            context.getString(R.string.energy_off_peak, time(span.from), time(span.to), p)
        }
        val support = if (during) {
            context.getString(R.string.glance_bold_until, time(span.to))
        } else {
            context.getString(R.string.smartspace_glance_in, minutes(((span.from - now + MINUTE - 1) / MINUTE).coerceAtLeast(1)))
        }
        return target(
            "energy-offpeak-${span.from}",
            title,
            if (during) null else support,
            if (during) SCORE_OFF_PEAK_DURING else SCORE_OFF_PEAK,
            supplier.dashboardUrl,
            GlanceBold.Info(
                eyebrow = context.getString(R.string.energy_bold_off_peak),
                headline = if (during) context.getString(R.string.glance_bold_pence_kwh, p) else "${time(span.from)}–${time(span.to)}",
                support = if (during) support else "${context.getString(R.string.glance_bold_pence_kwh, p)} · $support",
                progress = if (during) progress(span.from, span.to, now) else null,
            ),
        )
    }

    private fun dailyTarget(supplier: EnergyProvider, daily: EnergyRates.Daily): SmartspaceTarget {
        val today = pence.format(daily.today)
        val tomorrow = daily.tomorrow?.let { pence.format(it) }
        return target(
            "energy-daily",
            if (tomorrow != null) context.getString(R.string.energy_daily_tomorrow, today, tomorrow) else context.getString(R.string.energy_daily, today),
            null,
            SCORE_DAILY,
            supplier.dashboardUrl,
            GlanceBold.Info(
                eyebrow = context.getString(R.string.energy_bold_daily),
                headline = context.getString(R.string.glance_bold_pence_kwh, today),
                support = tomorrow?.let { context.getString(R.string.energy_bold_tomorrow, it) },
            ),
        )
    }

    private fun usageTarget(supplier: EnergyProvider, data: EnergyProvider.Data): SmartspaceTarget? {
        val (amount, todayIn) = when {
            data.usageToday != null -> data.usageToday to true
            data.usageYesterday != null -> data.usageYesterday to false
            else -> return null
        }
        val text = kwh.format(amount)
        return target(
            "energy-usage",
            context.getString(if (todayIn) R.string.energy_usage_today else R.string.energy_usage_yesterday, text),
            null,
            SCORE_USAGE,
            supplier.dashboardUrl,
            GlanceBold.Info(
                eyebrow = context.getString(R.string.energy_bold_usage),
                headline = "$text kWh",
                support = context.getString(if (todayIn) R.string.energy_today else R.string.energy_yesterday),
                numeric = true,
            ),
        )
    }

    // --- grid carbon ---

    private fun carbonTargets(forecast: GridCarbon.Forecast, hours: Float, now: Long, startOfTomorrow: Long): List<SmartspaceTarget> {
        val out = ArrayList<SmartspaceTarget>()
        val current = GridCarbon.current(forecast.slots, now)
        if (GridCarbon.isHigh(current)) {
            val greener = GridCarbon.greenerFrom(forecast.slots, now)
            val parts = listOf(
                greener?.let { GlanceSubtitle.part(context.getString(R.string.energy_carbon_greener_from, dayTime(it)), priority = GlanceSubtitle.HIGH) },
                current?.let { GlanceSubtitle.part(context.getString(R.string.energy_grams, it.gramsPerKwh), priority = GlanceSubtitle.LOW) },
            )
            out += target(
                "energy-carbon-high",
                context.getString(R.string.energy_carbon_high),
                null,
                SCORE_CARBON_HIGH,
                GridCarbon.PAGE,
                GlanceBold.Info(
                    eyebrow = context.getString(R.string.energy_bold_carbon_high),
                    headline = current?.let { context.getString(R.string.energy_grams, it.gramsPerKwh) },
                    support = greener?.let { context.getString(R.string.energy_carbon_greener_from, dayTime(it)) },
                ),
                subtitleParts = parts,
            )
        }
        GridCarbon.greenest(forecast.slots, hours, now, GridCarbon.horizon(now, startOfTomorrow))?.let { w ->
            out += greenestTarget(w, forecast.region, now)
        }
        return out
    }

    private fun greenestTarget(w: GridCarbon.Window, region: String?, now: Long): SmartspaceTarget {
        val during = now >= w.from
        val grams = context.getString(R.string.energy_grams, w.averageGrams)
        // Enhanced Glance: the grid region is a detail that goes first when room is short.
        val parts = listOf(GlanceSubtitle.part(grams, priority = GlanceSubtitle.HIGH), GlanceSubtitle.part(region, priority = GlanceSubtitle.LOW))
        val soon = during || w.from - now <= HOUR
        return target(
            "energy-greenest-${w.from}",
            if (during) context.getString(R.string.energy_greenest_now, time(w.to)) else context.getString(R.string.energy_greenest, dayTime(w.from), time(w.to)),
            null,
            if (soon) SCORE_GREENEST_SOON else SCORE_GREENEST,
            GridCarbon.PAGE,
            GlanceBold.Info(
                eyebrow = context.getString(R.string.energy_bold_greenest),
                headline = "${dayTime(w.from)}–${time(w.to)}",
                progress = if (during) progress(w.from, w.to, now) else null,
            ).withSupport(parts),
            subtitleParts = parts,
        )
    }

    /**
     * Where to read the grid for: the postcode area from settings, else the location's (looked up
     * once per place), else Great Britain as a whole ("") when the phone looks to be in GB; null
     * outside GB.
     */
    private suspend fun carbonArea(prefs: Preferences, outward: String?, network: Boolean): String? {
        if (outward != null) return outward
        val location = GlanceLocation.last(context, prefs)
        if (location != null && !GridCarbon.inGreatBritain(location.first, location.second)) return null
        postcodeFromLocation(prefs, network)?.let { return it }
        return if (location != null || inGb(context)) "" else null
    }

    /** The outward code of the phone's location (Android's Geocoder, cached per ~1 km), or null. */
    @Suppress("DEPRECATION") // the listener form is API 33+; this runs on Dispatchers.IO
    private suspend fun postcodeFromLocation(prefs: Preferences, network: Boolean): String? {
        val (lat, lon) = GlanceLocation.last(context, prefs) ?: return null
        if (!GridCarbon.inGreatBritain(lat, lon)) return null
        val key = String.format(Locale.ROOT, "%.2f,%.2f", lat, lon)
        store.getString(KEY_GEOCODED_AT, null)?.let { saved ->
            if (saved.substringBefore('|') == key) return saved.substringAfter('|').ifEmpty { null }
        }
        if (!network || !Geocoder.isPresent()) return null
        val outward = runCatching {
            Geocoder(context, Locale.UK).getFromLocation(lat, lon, 1)?.firstOrNull()?.postalCode
        }.getOrNull()?.let { GridCarbon.outwardCode(it) }
        store.edit { putString(KEY_GEOCODED_AT, "$key|${outward.orEmpty()}") }
        return outward
    }

    private suspend fun lastCarbon(now: Long): GridCarbon.Forecast? {
        val url = store.getString(KEY_LAST_CARBON_URL, null) ?: return null
        val text = try {
            GlanceNet.get(context, url, Long.MAX_VALUE, network = false)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return null
        }
        return runCatching { GridCarbon.parse(text) }.getOrNull()?.takeIf { f -> f.slots.any { it.to > now } }
    }

    // --- shared ---

    private fun target(
        id: String,
        title: String,
        subtitle: String?,
        score: Float,
        url: String,
        bold: GlanceBold.Info? = null,
        // Enhanced Glance: the subtitle as parts (in place of [subtitle]) to fit without "…"
        subtitleParts: List<GlanceSubtitle.Part?>? = null,
    ) = SmartspaceTarget(
        id = id,
        headerAction = SmartspaceAction(
            id = "${id}Action",
            icon = icon,
            title = title,
            subtitle = subtitle,
            intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        ).let { a -> subtitleParts?.let { a.withSubtitle(it) } ?: a },
        score = score,
        featureType = SmartspaceTarget.FeatureType.FEATURE_REMINDER,
        bold = bold,
    )

    private fun progress(from: Long, to: Long, now: Long): Float =
        ((now - from).toFloat() / (to - from).coerceAtLeast(1L)).coerceIn(0f, 1f)

    private fun time(t: Long) = GlanceUnits.shortTime(context, t)

    /** "13:00" today, else "Thu 02:00". */
    private fun dayTime(t: Long): String = if (DateUtils.isToday(t)) time(t) else "${DateFormat.format("EEE", t)} ${time(t)}"

    private fun minutes(m: Long): String = if (m < 60) {
        context.getString(R.string.smartspace_flight_minutes, m)
    } else {
        context.getString(R.string.smartspace_flight_hours_minutes, m / 60, m % 60)
    }

    /** A Saving Session under way, today's cheapest window and the greenest grid time. */
    override fun sample(now: Long): List<SmartspaceTarget> {
        val supplier = EnergySuppliers.all.first()
        val event = EnergyProvider.Event("sample", now - 40 * MINUTE, now + 20 * MINUTE, joined = true)
        val start = now - now % (30 * MINUTE) + 3 * HOUR
        return listOf(
            eventTarget(supplier, SavingPhase.During(event, 20), now),
            cheapestTarget(supplier, EnergyRates.Span(start, start + 2 * HOUR, 8.1), now),
            greenestTarget(GridCarbon.Window(start, start + 2 * HOUR, 48), context.getString(R.string.energy_sample_region), now),
        )
    }

    companion object {
        private const val TAG = "EnergyCard"
        private const val STORE = "glance_energy"
        private const val KEY_GEOCODED_AT = "geocoded"
        private const val KEY_LAST_CARBON_URL = "last_carbon_url"
        /** The wide panel's chart: up to 24 h of half hours, a time under every 4 h. */
        private const val CHART_POINTS = 48
        private const val CHART_LABEL_EVERY = 8
        /** Grid carbon colours (g/kWh): green to here, red from [CARBON_HIGH] (the API's low / high bands). */
        private const val CARBON_LOW = 120f
        private const val CARBON_HIGH = 200f
        private const val MINUTE = 60_000L
        private const val HOUR = 60 * MINUTE
        private const val REFRESH_MS = 30 * MINUTE
        private const val EVENT_LEAD_MS = 3 * HOUR

        const val CARBON_AUTO = "auto"
        const val CARBON_ON = "on"
        const val CARBON_OFF = "off"

        // Origami's Octopus scores, then the new cards around them.
        const val SCORE_EVENT_DURING = 9.6f
        const val SCORE_EVENT_LAST_HOUR = 9f
        const val SCORE_EVENT_LATER = 6f
        const val SCORE_WINDOW_SOON = 5f
        const val SCORE_OFF_PEAK_DURING = 4.5f
        const val SCORE_OFF_PEAK = 4f
        const val SCORE_CHEAP = 4f
        const val SCORE_WINDOW = 3.5f
        const val SCORE_GREENEST_SOON = 3.5f
        const val SCORE_PEAK = 3f
        const val SCORE_CARBON_HIGH = 3f
        const val SCORE_GREENEST = 2.5f
        const val SCORE_DAILY = 2f
        const val SCORE_USAGE = 1f

        /**
         * Whether to offer grid carbon in settings: a GB postcode area is set, or the phone looks
         * to be in Great Britain (network or SIM country, else the locale).
         */
        fun inGb(context: Context): Boolean {
            val tm = context.getSystemService<TelephonyManager>()
            val country = listOfNotNull(tm?.networkCountryIso, tm?.simCountryIso).firstOrNull { it.isNotBlank() }
                ?: Locale.getDefault().country
            return country.equals("gb", ignoreCase = true) || country.equals("uk", ignoreCase = true)
        }
    }
}
