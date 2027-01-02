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

package dev.dawnofwar911.enhancedglance

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Co2
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Receipt
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Store
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.datastore.preferences.core.Preferences
import dev.dawnofwar911.enhancedglance.energy.EnergyCredentials
import dev.dawnofwar911.enhancedglance.energy.EnergyProvider
import dev.dawnofwar911.enhancedglance.energy.EnergySuppliers
import dev.dawnofwar911.enhancedglance.energy.GridCarbon
import dev.dawnofwar911.enhancedglance.energy.TariffKind
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.prefs.get
import dev.dawnofwar911.enhancedglance.smartspace.provider.EnergyCardProvider
import dev.dawnofwar911.enhancedglance.widget.GlanceWidgetProvider

/*
 * Cards › Energy (the Energy card's page: main switch, supplier and tariff, a link to the
 * supplier's account in Connections, the postcode area and grid carbon, electricity used),
 * Cards › Energy › Prices & window, and Connections › the supplier's account (API key, account
 * number, forget). Everything comes from the EnergyProvider registry, so a new supplier needs no
 * settings code.
 */

internal fun tariffLabel(kind: TariffKind): Int = when (kind) {
    TariffKind.AGILE -> R.string.energy_tariff_agile
    TariffKind.TRACKER -> R.string.energy_tariff_tracker
    TariffKind.GO -> R.string.energy_tariff_go
    TariffKind.INTELLIGENT_GO -> R.string.energy_tariff_intelligent_go
    TariffKind.COSY -> R.string.energy_tariff_cosy
    TariffKind.FLEXIBLE -> R.string.energy_tariff_flexible
    TariffKind.OTHER -> R.string.energy_tariff_other
}

private fun pence(v: Float, decimals: Int = 1) = "%.${decimals}f".format(v).removeSuffix(".0")

/** The card's summary on the Cards page: "Octopus Energy · Agile", grid carbon only, or Off. */
@Composable
internal fun energySummary(prefs: Preferences): String {
    if (!prefs[GlancePrefs.energy]) return stringResource(R.string.settings_off)
    val context = LocalContext.current
    val supplier = EnergySuppliers.resolve(context, prefs[GlancePrefs.energySupplier])
        ?: return stringResource(R.string.energy_supplier_none_summary)
    val tariff = EnergySuppliers.tariff(supplier, prefs[GlancePrefs.energyTariff])
    return stringResource(supplier.nameRes) + " · " + stringResource(tariff?.let { tariffLabel(it) } ?: R.string.energy_tariff_auto)
}

/** Cards › Energy. */
@Composable
internal fun EnergyPage(onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val prefs = prefsState() ?: return
    val supplier = EnergySuppliers.resolve(context, prefs[GlancePrefs.energySupplier])
    val credentials = remember(supplier?.id) { supplier?.credentials(context) }
    val config = credentials?.config?.collectAsState()?.value
    val hasAccount = config != null && config.apiKey.isNotEmpty() && config.account.isNotEmpty()
    val outward = GridCarbon.outwardCode(prefs[GlancePrefs.energyPostcode])
    val gb = remember { EnergyCardProvider.inGb(context) } || outward != null

    SettingsPage(label = stringResource(R.string.smartspace_octopus)) {
        PrefMainSwitch(
            GlancePrefs.energy,
            prefs,
            stringResource(R.string.settings_energy_switch),
            description = stringResource(R.string.energy_card_description),
        ) {
            PreferenceGroup(
                heading = stringResource(R.string.settings_group_supplier),
                description = stringResource(R.string.energy_supplier_more),
            ) {
                val noneLabel = stringResource(R.string.energy_supplier_none)
                ListPreference(
                    label = stringResource(R.string.energy_supplier),
                    options = listOf(EnergySuppliers.NONE to noneLabel) + EnergySuppliers.all.map { it.id to stringResource(it.nameRes) },
                    selected = supplier?.id ?: EnergySuppliers.NONE,
                    icon = Icons.Rounded.Store,
                    description = if (supplier == null) stringResource(R.string.energy_supplier_none_summary) else null,
                ) { setPref(context, GlancePrefs.energySupplier, it) }

                if (supplier != null) {
                    val auto = stringResource(R.string.energy_tariff_auto)
                    val picked = EnergySuppliers.tariff(supplier, prefs[GlancePrefs.energyTariff])
                    ListPreference(
                        label = stringResource(R.string.energy_tariff),
                        options = (if (supplier.canDetectTariff) listOf(TariffKind.AUTO to auto) else emptyList()) +
                            supplier.tariffs.map { it.key to stringResource(tariffLabel(it)) },
                        selected = picked?.key ?: TariffKind.AUTO,
                        icon = Icons.Rounded.Receipt,
                        description = when {
                            picked == null && credentials != null && !hasAccount -> stringResource(R.string.settings_energy_tariff_needs_account)
                            picked != null && credentials != null && !hasAccount && picked.hasPriceCards ->
                                stringResource(R.string.energy_tariff_needs_postcode)
                            else -> null
                        },
                    ) { setPref(context, GlancePrefs.energyTariff, it) }
                    // The account itself lives in Connections; this row says whether it is set and goes there.
                    if (credentials != null) {
                        ClickablePreference(
                            label = stringResource(R.string.settings_energy_account),
                            icon = Icons.Rounded.Key,
                            subtitle = stringResource(
                                if (hasAccount) R.string.settings_energy_account_connected else R.string.settings_energy_account_missing,
                            ),
                        ) { onOpen(SettingsRoutes.ENERGY_ACCOUNT) }
                    }
                }
            }

            if (gb || supplier != null) {
                PreferenceGroup(heading = stringResource(R.string.settings_group_where_you_are)) {
                    TextFieldPreference(
                        label = stringResource(R.string.energy_postcode),
                        summary = outward ?: stringResource(R.string.energy_postcode_auto),
                        initial = outward.orEmpty(),
                        icon = Icons.Rounded.LocationOn,
                    ) { typed ->
                        setPref(context, GlancePrefs.energyPostcode, GridCarbon.outwardCode(typed).orEmpty())
                    }
                    if (gb) {
                        ListPreference(
                            label = stringResource(R.string.energy_carbon),
                            options = listOf(
                                EnergyCardProvider.CARBON_AUTO to stringResource(R.string.energy_carbon_auto),
                                EnergyCardProvider.CARBON_ON to stringResource(R.string.energy_carbon_on),
                                EnergyCardProvider.CARBON_OFF to stringResource(R.string.energy_carbon_off),
                            ),
                            selected = prefs[GlancePrefs.energyCarbon],
                            icon = Icons.Rounded.Co2,
                        ) { setPref(context, GlancePrefs.energyCarbon, it) }
                    }
                }
            }

            PreferenceGroup(heading = stringResource(R.string.settings_group_on_the_card)) {
                ClickablePreference(
                    label = stringResource(R.string.settings_energy_prices),
                    icon = Icons.Rounded.Tune,
                    subtitle = if (supplier != null) {
                        stringResource(
                            R.string.settings_energy_prices_summary,
                            pence(prefs[GlancePrefs.energyWindowHours]),
                            pence(prefs[GlancePrefs.octopusCheapPence]),
                            pence(prefs[GlancePrefs.octopusPeakPence], 0),
                        )
                    } else {
                        stringResource(R.string.settings_energy_prices_summary_window, pence(prefs[GlancePrefs.energyWindowHours]))
                    },
                ) { onOpen(SettingsRoutes.ENERGY_PRICES) }
                if (supplier != null && credentials != null) {
                    SwitchPreference(
                        label = stringResource(R.string.energy_usage),
                        checked = prefs[GlancePrefs.energyUsage],
                        onCheckedChange = { setPref(context, GlancePrefs.energyUsage, it) },
                        icon = Icons.Rounded.BarChart,
                        description = stringResource(R.string.energy_usage_description),
                    )
                }
            }
        }
    }
}

/** Cards › Energy › Prices & window: the cheapest / greenest window, and the price levels. */
@Composable
internal fun EnergyPricesPage() {
    val context = LocalContext.current
    val prefs = prefsState() ?: return
    val supplier = EnergySuppliers.resolve(context, prefs[GlancePrefs.energySupplier])
    SettingsPage(label = stringResource(R.string.settings_energy_prices)) {
        PreferenceGroup(heading = stringResource(R.string.settings_group_cheapest_window)) {
            SliderPreference(
                label = stringResource(R.string.energy_window),
                value = prefs[GlancePrefs.energyWindowHours],
                valueRange = 0.5f..4f,
                step = 0.5f,
                valueText = { context.getString(R.string.energy_hours, pence(it)) },
                icon = Icons.Rounded.Schedule,
            ) { setPref(context, GlancePrefs.energyWindowHours, it) }
        }
        // Price levels only mean something for a supplier with prices: with None (grid carbon only,
        // chosen on the Energy page) they're hidden, values kept (DESIGN.md 4.7).
        ShownWhen(supplier != null) {
            PreferenceGroup(heading = stringResource(R.string.settings_group_price_levels)) {
                SliderPreference(
                    label = stringResource(R.string.energy_cheap_threshold),
                    value = prefs[GlancePrefs.octopusCheapPence],
                    valueRange = 0f..30f,
                    step = 0.5f,
                    valueText = { "${pence(it)}p" },
                    icon = Icons.Rounded.ArrowDownward,
                ) { setPref(context, GlancePrefs.octopusCheapPence, it) }
                SliderPreference(
                    label = stringResource(R.string.energy_peak_threshold),
                    value = prefs[GlancePrefs.octopusPeakPence],
                    valueRange = 15f..60f,
                    step = 1f,
                    valueText = { "${pence(it, 0)}p" },
                    icon = Icons.Rounded.ArrowUpward,
                ) { setPref(context, GlancePrefs.octopusPeakPence, it) }
            }
        }
    }
}

/** The supplier's API key and account number. The key is never put back in the field or shown whole. */
@Composable
internal fun EnergyAccountRows(supplier: EnergyProvider, credentials: EnergyCredentials) {
    val context = LocalContext.current
    val config by credentials.config.collectAsState()
    val notSet = stringResource(R.string.energy_not_set, stringResource(supplier.accountHelpRes))
    TextFieldPreference(
        label = stringResource(R.string.energy_api_key),
        summary = config?.apiKey?.takeIf { it.isNotEmpty() }?.let { credentials.maskedKey() } ?: notSet,
        initial = "",
        icon = Icons.Rounded.Key,
    ) {
        credentials.save(apiKey = it, account = null)
        GlanceWidgetProvider.requestRefresh(context)
    }
    TextFieldPreference(
        label = stringResource(R.string.energy_account),
        summary = config?.account.orEmpty().ifBlank { notSet },
        initial = config?.account.orEmpty(),
        icon = Icons.Rounded.Person,
    ) {
        credentials.save(apiKey = null, account = it)
        GlanceWidgetProvider.requestRefresh(context)
    }
}

/** The chosen supplier, when it reads an account (for Connections). */
@Composable
internal fun accountSupplier(prefs: Preferences): Pair<EnergyProvider, EnergyCredentials>? {
    val context = LocalContext.current
    val supplier = EnergySuppliers.resolve(context, prefs[GlancePrefs.energySupplier]) ?: return null
    val credentials = remember(supplier.id) { supplier.credentials(context) } ?: return null
    return supplier to credentials
}

/** Connections › the supplier's account (Octopus Energy): API key, account number, forget. */
@Composable
internal fun EnergyAccountPage() {
    val prefs = prefsState() ?: return
    val account = accountSupplier(prefs)
    SettingsPage(label = account?.let { stringResource(it.first.nameRes) } ?: stringResource(R.string.settings_energy_account_title)) {
        if (account == null) {
            PreferenceGroupDescription(stringResource(R.string.settings_energy_account_none))
        } else {
            EnergyAccountContent(account.first, account.second)
        }
    }
}

@Composable
private fun EnergyAccountContent(supplier: EnergyProvider, credentials: EnergyCredentials) {
    val context = LocalContext.current
    val config by credentials.config.collectAsState()
    PreferenceGroup(
        heading = stringResource(R.string.settings_group_account),
        description = stringResource(R.string.settings_energy_account_note),
    ) {
        EnergyAccountRows(supplier, credentials)
    }
    if (config != null) {
        var confirm by remember { mutableStateOf(false) }
        PreferenceGroup {
            ClickablePreference(label = stringResource(R.string.energy_forget), icon = Icons.Rounded.Delete) { confirm = true }
        }
        if (confirm) {
            ConfirmDialog(stringResource(R.string.energy_forget_confirm, stringResource(supplier.nameRes)), { confirm = false }) {
                credentials.clear()
                GlanceWidgetProvider.requestRefresh(context)
            }
        }
    }
}
