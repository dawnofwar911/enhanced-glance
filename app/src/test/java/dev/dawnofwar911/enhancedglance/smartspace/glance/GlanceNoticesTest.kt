package dev.dawnofwar911.enhancedglance.smartspace.glance

import org.junit.Test

/**
 * Wallet passes, flight codes and parcel states: one row per case in
 * app/src/test/resources/cases/glance_notices.json (a bug fix adds a row there). A failure lists
 * every case that answered differently.
 */
class GlanceNoticesTest {

    @Test fun cases() = RegressionCases.check(
        "glance_notices.json",
        "walletAppName" to RegressionCases::walletAppName,
        "classifyWallet" to RegressionCases::classifyWallet,
        "flightCodeIn" to RegressionCases::flightCodeIn,
        "parcelState" to RegressionCases::parcelState,
    )
}
