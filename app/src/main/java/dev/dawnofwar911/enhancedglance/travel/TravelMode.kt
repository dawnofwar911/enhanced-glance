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

package dev.dawnofwar911.enhancedglance.travel

import java.util.Currency
import java.util.Locale
import java.util.TimeZone
import org.json.JSONObject

/**
 * Travel mode (Cards › Calendar & travel › Travel mode): a card that appears only while the phone
 * is in another country (or time zone) than home, with the local time next to home's, the
 * exchange rate from home's currency to the local one (Frankfurter, the ECB's reference rates,
 * free and keyless, cached for a day) and the local weather. Home is detected once from the
 * phone's region and time zone on first use and can be changed. Pure Kotlin, unit tested on the
 * JVM (TravelModeTest).
 */
object TravelMode {
    const val RATE_MAX_AGE_MS = 24 * 60 * 60 * 1000L

    /** The ECB reference currencies Frankfurter publishes (checked 30 Dec 2026). */
    val RATE_CURRENCIES = setOf(
        "AUD", "BRL", "CAD", "CHF", "CNY", "CZK", "DKK", "EUR", "GBP", "HKD", "HUF", "IDR", "ILS", "INR", "ISK",
        "JPY", "KRW", "MXN", "MYR", "NOK", "NZD", "PHP", "PLN", "RON", "SEK", "SGD", "THB", "TRY", "USD", "ZAR",
    )

    /** A two-letter region code, upper case, or null when blank or not one. */
    fun region(code: String?): String? = code?.trim()?.uppercase()?.takeIf { it.length == 2 && it.all { c -> c in 'A'..'Z' } }

    /**
     * Whether the phone is away from home: the mobile network's country differs from home's; with
     * no network country (Wi-Fi only, no SIM), the time zone's offset now differs from home's.
     */
    fun isAbroad(homeCountry: String?, networkCountry: String?, homeZone: String?, currentZone: String, now: Long): Boolean {
        val home = region(homeCountry) ?: return false
        val here = region(networkCountry)
        if (here != null) return here != home
        val homeTz = homeZone?.takeIf { it.isNotBlank() }?.let { TimeZone.getTimeZone(it) } ?: return false
        return homeTz.getOffset(now) != TimeZone.getTimeZone(currentZone).getOffset(now)
    }

    /** Whether the local time is worth showing next to home's (a different offset now). */
    fun timeDiffers(homeZone: String?, currentZone: String, now: Long): Boolean {
        val homeTz = homeZone?.takeIf { it.isNotBlank() }?.let { TimeZone.getTimeZone(it) } ?: return false
        return homeTz.getOffset(now) != TimeZone.getTimeZone(currentZone).getOffset(now)
    }

    /** Hours home is ahead (+) or behind (-) the local time now, e.g. -1.0 or 5.5. */
    fun homeOffsetHours(homeZone: String, currentZone: String, now: Long): Double =
        (TimeZone.getTimeZone(homeZone).getOffset(now) - TimeZone.getTimeZone(currentZone).getOffset(now)) / 3_600_000.0

    /** The currency a country uses (ISO 4217), or null. */
    fun currencyOf(country: String?): String? = region(country)?.let { c ->
        runCatching { Currency.getInstance(Locale("", c))?.currencyCode }.getOrNull()
    }

    /** Whether a rate between [from] and [to] can be shown (different, both published). */
    fun rateAvailable(from: String?, to: String?): Boolean =
        from != null && to != null && from != to && from in RATE_CURRENCIES && to in RATE_CURRENCIES

    fun rateUrl(from: String, to: String): String = "https://api.frankfurter.app/latest?from=$from&to=$to"

    /** The rate for 1 [from] in [to] from Frankfurter's answer, or null. */
    fun parseRate(json: String, to: String): Double? = runCatching {
        JSONObject(json).optJSONObject("rates")?.optDouble(to)?.takeIf { !it.isNaN() && it > 0 }
    }.getOrNull()

    /** "1.20" / "185" / "0.0061": about three significant figures, at most four decimals. */
    fun formatRate(rate: Double): String = when {
        rate >= 100 -> Math.round(rate).toString()
        rate >= 10 -> String.format(Locale.ROOT, "%.1f", rate)
        rate >= 0.1 -> String.format(Locale.ROOT, "%.2f", rate)
        else -> String.format(Locale.ROOT, "%.4f", rate)
    }

    /** "+1 h" / "−5½ h" style label pieces: the whole hours and whether there is a half. */
    fun offsetLabel(hours: Double): String {
        val sign = if (hours < 0) "−" else "+"
        val abs = Math.abs(hours)
        val whole = abs.toInt()
        val minutes = Math.round((abs - whole) * 60).toInt()
        return if (minutes == 0) "$sign$whole h" else "$sign$whole h $minutes min"
    }
}
