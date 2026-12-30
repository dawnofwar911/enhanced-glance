/*
 * Copyright (c) 2026 dawnofwar911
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
import androidx.annotation.StringRes

/**
 * Enhanced Glance: one electricity supplier the Energy card can read. Adding a supplier is one
 * implementation of this interface plus an entry in [EnergySuppliers.all]; the card, the settings
 * (supplier and tariff pickers, account fields) and the cards' wording follow from it. The card
 * itself never names a supplier except through [nameRes] / [eventNameRes].
 */
interface EnergyProvider {
    /** Stored in the "energy_supplier" setting; never change it once shipped. */
    val id: String

    @get:StringRes val nameRes: Int

    /** The tariffs the user can pick by hand, in the order shown. */
    val tariffs: List<TariffKind>

    /** Whether "Detect from my account" is offered (and is the default). */
    val canDetectTariff: Boolean

    /** The supplier's own account (API key + account number) the user may enter; null if it needs none. */
    fun credentials(context: Context): EnergyCredentials?

    /** Where the user finds their API key ("octopus.energy → Personal details → API access"). */
    @get:StringRes val accountHelpRes: Int

    /** What the supplier calls its demand events ("Saving Session"), and the hint to join one. */
    @get:StringRes val eventNameRes: Int
    @get:StringRes val eventJoinRes: Int

    /** Opened when an Energy card from this supplier is tapped. */
    val dashboardUrl: String

    /**
     * Everything the card needs, from the network. Called from refresh jobs only. Parts that fail
     * keep their last answer; throws only when nothing could be read at all.
     */
    suspend fun load(context: Context, request: Request): Data

    /** Drops anything cached for the current account (after the user changes it). */
    fun forget() {}

    data class Request(
        val now: Long,
        /** The tariff the user picked, or null to detect it from the account. */
        val tariff: TariffKind?,
        /** A GB postcode outward code ("HP18"), for public prices by region when there is no account. */
        val outward: String?,
        val wantUsage: Boolean,
        /** Midnight today and yesterday, local time, for usage. */
        val startOfToday: Long,
        val startOfYesterday: Long,
    )

    data class Data(
        /** The tariff in force: the one picked, or the one the account says. Null when unknown. */
        val tariff: TariffKind?,
        val rates: List<EnergyRates.Rate> = emptyList(),
        val events: List<Event> = emptyList(),
        val usageToday: Double? = null,
        val usageYesterday: Double? = null,
    )

    /** A demand event (Octopus Saving Session): use less between [start] and [end]. */
    data class Event(val id: String, val start: Long, val end: Long, val joined: Boolean)
}

/** Every supplier, in the order the settings list them. "none" is grid carbon only. */
object EnergySuppliers {
    const val NONE = "none"

    val all: List<EnergyProvider> = listOf(OctopusEnergy)

    fun byId(id: String?): EnergyProvider? = all.firstOrNull { it.id == id }

    /**
     * The supplier in use: the stored choice; with none stored yet (installs from before the
     * supplier picker), Octopus when its account was already entered, else none.
     */
    fun resolve(context: Context, stored: String): EnergyProvider? = when {
        stored == NONE -> null
        stored.isNotEmpty() -> byId(stored)
        else -> all.firstOrNull { it.credentials(context)?.complete == true }
    }

    /** The tariff setting for [provider]: null = detect (when it can), else the picked kind. */
    fun tariff(provider: EnergyProvider, stored: String): TariffKind? {
        val picked = TariffKind.fromKey(stored)?.takeIf { it in provider.tariffs }
        return picked ?: if (provider.canDetectTariff) null else provider.tariffs.firstOrNull()
    }
}
