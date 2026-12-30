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

import android.content.Context
import android.util.Base64
import android.util.Log
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceNet
import dev.dawnofwar911.enhancedglance.smartspace.glance.OctopusCredentials
import java.io.IOException
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

/**
 * Octopus Energy, the first [EnergyProvider] (Origami's GlanceOctopus network part, behind the
 * generic interface). With the user's own API key and account number (octopus.energy → Personal
 * details → API access): the tariff from the account, its unit rates, Saving Sessions (Kraken
 * GraphQL, the calls the Home Assistant Octopus Energy integration makes) and usage from the smart
 * meter. Without an account, a picked tariff's public prices for the region of the postcode in
 * settings (products and grid supply points are public).
 */
object OctopusEnergy : EnergyProvider {
    private const val REST = "https://api.octopus.energy/v1"
    /** Issues the Kraken token for an API key. */
    private const val GRAPHQL_TOKEN = "https://api.oegb-kraken.energy/v1/graphql/"
    /** Serves savingSessions (Octoplus). */
    private const val GRAPHQL_BACKEND = "https://api.backend.octopus.energy/v1/graphql/"

    private const val MINUTE = 60_000L
    private const val HOUR = 60 * MINUTE
    const val RATES_MAX_AGE_MS = 30 * MINUTE
    private const val ACCOUNT_MAX_AGE_MS = 12 * HOUR
    private const val TOKEN_MAX_AGE_MS = 50 * MINUTE
    private const val PRODUCTS_MAX_AGE_MS = 24 * HOUR
    private const val REGION_MAX_AGE_MS = 30 * 24 * HOUR
    private const val USAGE_MAX_AGE_MS = 2 * HOUR
    private const val TAG = "OctopusEnergy"

    override val id = "octopus"
    override val nameRes = R.string.energy_supplier_octopus
    override val tariffs = listOf(
        TariffKind.AGILE,
        TariffKind.TRACKER,
        TariffKind.GO,
        TariffKind.INTELLIGENT_GO,
        TariffKind.COSY,
        TariffKind.FLEXIBLE,
    )
    override val canDetectTariff = true
    override val accountHelpRes = R.string.energy_octopus_account_help
    override val eventNameRes = R.string.glance_bold_saving_session
    override val eventJoinRes = R.string.smartspace_octopus_not_joined
    override val dashboardUrl = "https://octopus.energy/dashboard/"

    override fun credentials(context: Context): EnergyCredentials = OctopusCredentials.get(context)

    private data class CachedAccount(val number: String, val fetchedAt: Long, val account: OctopusParse.Account)
    private data class CachedToken(val forKeyHash: Int, val fetchedAt: Long, val token: String)

    @Volatile private var accountCache: CachedAccount? = null
    @Volatile private var tokenCache: CachedToken? = null
    @Volatile private var lastEvents: List<EnergyProvider.Event> = emptyList()

    override fun forget() {
        accountCache = null
        tokenCache = null
        lastEvents = emptyList()
    }

    override suspend fun load(context: Context, request: EnergyProvider.Request): EnergyProvider.Data {
        val creds = OctopusCredentials.get(context).config.value?.takeIf { it.apiKey.isNotEmpty() && it.account.isNotEmpty() }
        var parts = 0
        var failures = 0
        suspend fun <T> part(fallback: T, block: suspend () -> T): T {
            parts++
            return try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failures++
                Log.d(TAG, "Octopus part unavailable: ${e.javaClass.simpleName}")
                fallback
            }
        }

        val account = if (creds != null) part(accountCache?.account) { account(context, creds, request.now) } else null
        val picked = request.tariff
        val accountTariff = account?.tariff
        val tariff: OctopusParse.Tariff? = when {
            picked == null -> accountTariff
            accountTariff != null && accountTariff.kind == picked -> accountTariff
            picked.content == TariffKind.Content.EVENTS_ONLY -> null
            else -> part<OctopusParse.Tariff?>(null) { publicTariff(context, picked, accountTariff?.region, request.outward) }
        }
        val kind = picked ?: tariff?.kind
        val rates = if (tariff != null && kind?.content != TariffKind.Content.EVENTS_ONLY) {
            part(emptyList()) { rates(context, tariff, request.now) }
        } else {
            emptyList()
        }
        val events = if (creds != null) part(lastEvents) { savingSessions(creds, request.now).also { lastEvents = it } } else emptyList()
        val meter = account?.meter
        var today: Double? = null
        var yesterday: Double? = null
        if (creds != null && request.wantUsage && meter != null) {
            part(Unit) {
                val json = consumption(context, creds, meter, request.startOfYesterday)
                today = OctopusParse.usage(json, request.startOfToday, request.startOfToday + 24 * HOUR)
                yesterday = OctopusParse.usage(json, request.startOfYesterday, request.startOfToday)
            }
        }
        if (parts > 0 && failures == parts) throw IOException("Octopus unavailable")
        return EnergyProvider.Data(kind, rates, events, today, yesterday)
    }

    private fun basicAuth(creds: EnergyCredentials.Config) =
        mapOf("Authorization" to "Basic " + Base64.encodeToString("${creds.apiKey}:".toByteArray(), Base64.NO_WRAP))

    /** The account's tariff and meter (Basic auth with the key), kept for 12 h. */
    private suspend fun account(context: Context, creds: EnergyCredentials.Config, now: Long): OctopusParse.Account {
        accountCache?.takeIf { it.number == creds.account && now - it.fetchedAt < ACCOUNT_MAX_AGE_MS }?.let { return it.account }
        val json = GlanceNet.get(context, "$REST/accounts/${creds.account}/", maxAgeMs = 0L, headers = basicAuth(creds), diskCache = false, staleOk = false)
        return OctopusParse.parseAccount(json, now).also { accountCache = CachedAccount(creds.account, now, it) }
    }

    /** A picked tariff's public prices: the newest product of that kind, in the account's region or the postcode's. */
    private suspend fun publicTariff(context: Context, kind: TariffKind, accountRegion: String?, outward: String?): OctopusParse.Tariff? {
        val region = accountRegion ?: outward?.let { code ->
            OctopusParse.parseRegion(GlanceNet.get(context, "$REST/industry/grid-supply-points/?postcode=$code", REGION_MAX_AGE_MS))
        } ?: return null
        val products = GlanceNet.get(context, "$REST/products/?brand=OCTOPUS_ENERGY&is_variable=true&page_size=100", PRODUCTS_MAX_AGE_MS)
        val product = OctopusParse.pickProduct(products, kind) ?: return null
        return OctopusParse.Tariff(product, OctopusParse.tariffCode(product, region))
    }

    /** Unit rates (p/kWh inc. VAT) from the last hour to 26 h ahead; public, so disk-cached for 30 min. */
    private suspend fun rates(context: Context, tariff: OctopusParse.Tariff, now: Long): List<EnergyRates.Rate> {
        val from = Instant.ofEpochMilli(now).truncatedTo(ChronoUnit.HOURS).minus(1, ChronoUnit.HOURS)
        val to = from.plus(26, ChronoUnit.HOURS)
        val url = "$REST/products/${tariff.product}/electricity-tariffs/${tariff.code}/standard-unit-rates/" +
            "?period_from=$from&period_to=$to&page_size=200"
        return OctopusParse.parseRates(GlanceNet.get(context, url, RATES_MAX_AGE_MS))
    }

    /** Half-hourly consumption from [from] (smart meters only; usually a day behind). */
    private suspend fun consumption(context: Context, creds: EnergyCredentials.Config, meter: OctopusParse.Meter, from: Long): String {
        val url = "$REST/electricity-meter-points/${meter.mpan}/meters/${meter.serial}/consumption/" +
            "?period_from=${Instant.ofEpochMilli(from)}&page_size=200&order_by=period"
        return GlanceNet.get(context, url, USAGE_MAX_AGE_MS, headers = basicAuth(creds), diskCache = false)
    }

    /** Saving Sessions (TURN_DOWN events) still to come or under way, marked joined or not. */
    private suspend fun savingSessions(creds: EnergyCredentials.Config, now: Long): List<EnergyProvider.Event> {
        val token = token(creds, now)
        val query = """
            query FoldSavingSessions(${'$'}account: String!) {
              savingSessions {
                events(includeDev: false) { id code startAt endAt eventType }
                account(accountNumber: ${'$'}account) { joinedEvents { eventId startAt endAt eventType } }
              }
            }
        """.trimIndent()
        val body = JSONObject()
            .put("query", query)
            .put("variables", JSONObject().put("account", creds.account))
        val json = GlanceNet.postJson(GRAPHQL_BACKEND, body.toString(), mapOf("Authorization" to token))
        val sessions = OctopusParse.parseSavingSessions(json, now)
        if (sessions == null) {
            tokenCache = null
            Log.d(TAG, "savingSessions unavailable")
            return emptyList()
        }
        return sessions.map { EnergyProvider.Event(it.id, it.start, it.end, it.joined) }
    }

    private suspend fun token(creds: EnergyCredentials.Config, now: Long): String {
        tokenCache?.takeIf { it.forKeyHash == creds.apiKey.hashCode() && now - it.fetchedAt < TOKEN_MAX_AGE_MS }?.let { return it.token }
        val body = JSONObject()
            .put("query", "mutation FoldToken(${'$'}key: String!) { obtainKrakenToken(input: {APIKey: ${'$'}key}) { token } }")
            .put("variables", JSONObject().put("key", creds.apiKey))
        val json = JSONObject(GlanceNet.postJson(GRAPHQL_TOKEN, body.toString()))
        val token = json.optJSONObject("data")?.optJSONObject("obtainKrakenToken")?.optString("token")
            ?.takeIf { it.isNotBlank() }
            ?: throw IOException("No Kraken token")
        tokenCache = CachedToken(creds.apiKey.hashCode(), now, token)
        return token
    }
}
