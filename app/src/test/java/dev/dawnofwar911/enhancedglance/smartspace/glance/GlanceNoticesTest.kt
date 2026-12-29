package dev.dawnofwar911.enhancedglance.smartspace.glance

import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceNotices.PassKind
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceNotices.ParcelState
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceNotices.WalletNotice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class GlanceNoticesTest {
    private val google = "com.google.android.apps.walletnfcrel"
    private val samsung = "com.samsung.android.spay"

    @Test fun walletAppNames() {
        assertEquals("Google Wallet", GlanceNotices.walletAppName(google))
        assertEquals("Samsung Wallet", GlanceNotices.walletAppName(samsung))
        assertNull(GlanceNotices.walletAppName("com.example.app"))
    }

    @Test fun boardingPassWithGate() {
        val d = GlanceNotices.classifyWallet(WalletNotice(google, "Boarding pass", "BA 31 to New York · Gate B12 · Boards 10:15"))
        assertEquals(PassKind.BOARDING_PASS, d.kind)
    }

    @Test fun ticketWithSeatDetails() {
        val d = GlanceNotices.classifyWallet(WalletNotice(google, "Tottenham v Arsenal", "Your ticket · Section 112 Row K"))
        assertEquals(PassKind.TICKET, d.kind)
    }

    @Test fun loyaltyCardNeedsToBeOngoing() {
        val notice = WalletNotice(samsung, "Tesco Clubcard", "Show your card at checkout")
        assertFalse(GlanceNotices.classifyWallet(notice).show)
        assertEquals(PassKind.PASS, GlanceNotices.classifyWallet(notice.copy(ongoing = true)).kind)
    }

    @Test fun offersAreNeverPasses() {
        assertFalse(GlanceNotices.classifyWallet(WalletNotice(samsung, "Exclusive offer", "Get 20% off your next purchase")).show)
        assertFalse(GlanceNotices.classifyWallet(WalletNotice(samsung, "Your pass", "Tap to open", channelId = "marketing")).show)
        assertFalse(GlanceNotices.classifyWallet(WalletNotice(google, "Your pass", "Tap to open", category = "promo")).show)
    }

    @Test fun paymentsAreNeverPasses() {
        assertFalse(GlanceNotices.classifyWallet(WalletNotice(google, "Tesco", "Paid £4.50 with Visa")).show)
    }

    @Test fun otherAppsAreSkipped() {
        val d = GlanceNotices.classifyWallet(WalletNotice("com.example.app", "Boarding pass", "BA 31 Gate B12"))
        assertNull(d.kind)
        assertEquals("not a wallet app", d.reason)
    }

    @Test fun flightCodes() {
        assertEquals("BA 31", GlanceNotices.flightCodeIn("Your flight BA0031 departs"))
        assertEquals("U2 8123", GlanceNotices.flightCodeIn("easyJet U2 8123 to Geneva"))
        assertNull(GlanceNotices.flightCodeIn("Q1 2026 results"))
        assertNull(GlanceNotices.flightCodeIn("no flight here"))
    }

    @Test fun parcelStates() {
        assertEquals(ParcelState.ARRIVING_TODAY, GlanceNotices.parcelState("Your parcel is out for delivery"))
        assertEquals(ParcelState.DELIVERED, GlanceNotices.parcelState("Your parcel was delivered and left in your safe place"))
        assertNull(GlanceNotices.parcelState("Your parcel could not be delivered"))
        assertNull(GlanceNotices.parcelState("Hello"))
    }
}
