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

/**
 * Enhanced Glance: the kinds of electricity tariff the Energy card knows how to read, whoever
 * supplies them. The kind decides what the card shows ([content]); a supplier lists the kinds it
 * offers. [key] is what the "energy_tariff" setting stores ("auto" = read it from the account).
 */
enum class TariffKind(val key: String, val content: Content) {
    /** Half-hourly prices (Octopus Agile): today's cheapest slots, cheap now, peak. */
    AGILE("agile", Content.HALF_HOURLY),
    /** One price per day (Octopus Tracker): today's price and tomorrow's. */
    TRACKER("tracker", Content.DAILY),
    /** A cheap night window (Octopus Go). */
    GO("go", Content.OFF_PEAK),
    /** A cheap night window plus smart charging (Intelligent Octopus Go). */
    INTELLIGENT_GO("intelligent_go", Content.OFF_PEAK),
    /** Several cheap windows a day (Cosy Octopus). */
    COSY("cosy", Content.OFF_PEAK),
    /** A flat price (Flexible Octopus): supplier events (Saving Sessions) only. */
    FLEXIBLE("flexible", Content.EVENTS_ONLY),
    /** Anything else time-of-use: cheap-now and peak thresholds, as Origami did. */
    OTHER("other", Content.THRESHOLDS),
    ;

    enum class Content { HALF_HOURLY, DAILY, OFF_PEAK, EVENTS_ONLY, THRESHOLDS }

    /** Whether the card has something price-based to say; if not, grid carbon fills in on "Automatic". */
    val hasPriceCards: Boolean get() = content != Content.EVENTS_ONLY

    companion object {
        const val AUTO = "auto"

        fun fromKey(key: String?): TariffKind? = entries.firstOrNull { it.key == key }
    }
}
