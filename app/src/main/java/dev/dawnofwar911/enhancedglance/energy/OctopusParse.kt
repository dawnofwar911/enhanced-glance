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

package dev.dawnofwar911.enhancedglance.energy

import dev.dawnofwar911.enhancedglance.energy.EnergyRates.Rate
import org.json.JSONArray
import org.json.JSONObject

/**
 * Enhanced Glance: reading Octopus Energy's API answers. Pure Kotlin (org.json only), unit tested
 * in OctopusParseTest. The account, rates and Saving Sessions readers are Origami's
 * (fold-launcher GlanceOctopus), moved here; product, region and usage are new.
 */
object OctopusParse {

    /** An electricity import tariff: "E-1R-AGILE-24-10-01-H" is product "AGILE-24-10-01", region H. */
    data class Tariff(val product: String, val code: String) {
        val region: String get() = code.substringAfterLast('-')
        val kind: TariffKind get() = classify(product)
    }

    /** The meter the account's current agreement is on (for usage), when it has one. */
    data class Meter(val mpan: String, val serial: String)

    data class Account(val tariff: Tariff?, val meter: Meter?)

    data class SavingSession(val id: String, val start: Long, val end: Long, val joined: Boolean)

    /** The electricity import agreement in force at [now], and its meter. */
    fun parseAccount(json: String, now: Long): Account {
        val points = JSONObject(json).optJSONArray("properties").objects()
            .flatMap { it.optJSONArray("electricity_meter_points").objects() }
            .filter { !it.optBoolean("is_export", false) }
        for (point in points) {
            val agreement = point.optJSONArray("agreements").objects().firstOrNull { a ->
                val from = EnergyRates.parseInstant(a.optString("valid_from")) ?: Long.MIN_VALUE
                val to = if (a.isNull("valid_to")) null else EnergyRates.parseInstant(a.optString("valid_to"))
                from <= now && (to == null || now < to)
            } ?: continue
            val code = agreement.optString("tariff_code").takeIf { it.isNotBlank() } ?: continue
            val mpan = point.optString("mpan").takeIf { it.isNotBlank() }
            val serial = point.optJSONArray("meters").objects()
                .map { it.optString("serial_number") }
                .lastOrNull { it.isNotBlank() }
            return Account(tariffFromCode(code), if (mpan != null && serial != null) Meter(mpan, serial) else null)
        }
        return Account(null, null)
    }

    fun parseTariff(json: String, now: Long): Tariff? = parseAccount(json, now).tariff

    /** "E-1R-AGILE-24-10-01-H" → product "AGILE-24-10-01". Two-rate (E-2R, Economy 7) meters have no standard rates. */
    fun tariffFromCode(code: String): Tariff? {
        val parts = code.split('-')
        if (parts.size < 4 || parts[0] != "E" || parts[1] != "1R") return null
        return Tariff(parts.subList(2, parts.size - 1).joinToString("-"), code)
    }

    /** What kind of tariff a product code is ("AGILE-24-10-01" → Agile). */
    fun classify(product: String): TariffKind {
        val p = product.uppercase()
        return when {
            p.contains("OUTGOING") || p.contains("EXPORT") -> TariffKind.OTHER
            p.startsWith("AGILE") -> TariffKind.AGILE
            p.startsWith("SILVER") || p.contains("TRACKER") -> TariffKind.TRACKER
            p.startsWith("IOG") || p.startsWith("INTELLI-VAR") || p.startsWith("INTELLI-GO") ||
                p.startsWith("INTELLI-BB") -> TariffKind.INTELLIGENT_GO
            p.startsWith("GO-") -> TariffKind.GO
            p.startsWith("COSY") -> TariffKind.COSY
            p.startsWith("VAR-") || p.startsWith("FLEX") -> TariffKind.FLEXIBLE
            else -> TariffKind.OTHER
        }
    }

    /**
     * The product to read public prices from for a chosen tariff kind (when there is no account
     * to read it from): the newest import product of that kind in Octopus' public product list.
     */
    fun pickProduct(productsJson: String, kind: TariffKind): String? {
        val wanted = displayNames[kind]
        return JSONObject(productsJson).optJSONArray("results").objects()
            .filter { it.optString("direction", "IMPORT") == "IMPORT" && !it.optBoolean("is_prepay", false) && !it.optBoolean("is_business", false) }
            .filter { p ->
                if (kind == TariffKind.TRACKER) {
                    p.optBoolean("is_tracker", false) || classify(p.optString("code")) == TariffKind.TRACKER
                } else {
                    if (wanted != null) p.optString("display_name") == wanted else classify(p.optString("code")) == kind
                }
            }
            .maxByOrNull { EnergyRates.parseInstant(it.optString("available_from")) ?: Long.MIN_VALUE }
            ?.optString("code")?.takeIf { it.isNotBlank() }
    }

    private val displayNames = mapOf(
        TariffKind.AGILE to "Agile Octopus",
        TariffKind.GO to "Octopus Go",
        TariffKind.INTELLIGENT_GO to "Intelligent Octopus Go",
        TariffKind.FLEXIBLE to "Flexible Octopus",
        TariffKind.COSY to "Cosy Octopus",
    )

    /** The electricity region letter ("A".."P") for a postcode, from industry/grid-supply-points. */
    fun parseRegion(json: String): String? = JSONObject(json).optJSONArray("results").objects()
        .map { it.optString("group_id").removePrefix("_") }
        .firstOrNull { it.length == 1 && it[0] in 'A'..'P' }

    /** "E-1R-AGILE-24-10-01-H" for a product and region letter. */
    fun tariffCode(product: String, region: String) = "E-1R-$product-$region"

    /** Unit rates, p/kWh inc. VAT, sorted. Fixed tariffs list a direct debit and a non direct debit price; take direct debit. */
    fun parseRates(json: String): List<Rate> {
        val results = JSONObject(json).optJSONArray("results").objects()
        val hasDirectDebit = results.any { it.optString("payment_method") == "DIRECT_DEBIT" }
        return results
            .filter { !hasDirectDebit || it.optString("payment_method") != "NON_DIRECT_DEBIT" }
            .mapNotNull { r ->
                val from = EnergyRates.parseInstant(r.optString("valid_from")) ?: return@mapNotNull null
                val to = if (r.isNull("valid_to")) null else EnergyRates.parseInstant(r.optString("valid_to"))
                Rate(from, to, r.optDouble("value_inc_vat", Double.NaN).takeIf { !it.isNaN() } ?: return@mapNotNull null)
            }
            .sortedBy { it.from }
    }

    /**
     * Saving Sessions still to come or under way, marked joined or not. Null when the answer had
     * no data (an error: the caller drops its token).
     */
    fun parseSavingSessions(json: String, now: Long): List<SavingSession>? {
        val root = JSONObject(json)
        val data = root.optJSONObject("data")?.optJSONObject("savingSessions") ?: return null
        val joined = data.optJSONObject("account")?.optJSONArray("joinedEvents").objects()
        val joinedIds = joined.map { it.optString("eventId") }.toSet()
        fun session(id: String, o: JSONObject, isJoined: Boolean): SavingSession? {
            if (o.optString("eventType").let { it.isNotBlank() && it != "TURN_DOWN" }) return null
            val start = EnergyRates.parseInstant(o.optString("startAt")) ?: return null
            val end = EnergyRates.parseInstant(o.optString("endAt")) ?: return null
            return SavingSession(id, start, end, isJoined).takeIf { end > now }
        }
        val events = data.optJSONArray("events").objects().mapNotNull { e ->
            val id = e.optString("id")
            session(id, e, id in joinedIds)
        }
        val joinedOnly = joined.mapNotNull { j ->
            val id = j.optString("eventId")
            if (events.any { it.id == id }) null else session(id, j, true)
        }
        return (events + joinedOnly).sortedBy { it.start }
    }

    /** kWh used from [from] (inclusive) to [to], from a consumption answer; null when none of it is in yet. */
    fun usage(json: String, from: Long, to: Long): Double? {
        val rows = JSONObject(json).optJSONArray("results").objects().mapNotNull { r ->
            val start = EnergyRates.parseInstant(r.optString("interval_start")) ?: return@mapNotNull null
            val kwh = r.optDouble("consumption", Double.NaN).takeIf { !it.isNaN() } ?: return@mapNotNull null
            start to kwh
        }.filter { it.first in from until to }
        return if (rows.isEmpty()) null else rows.sumOf { it.second }
    }

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
}
