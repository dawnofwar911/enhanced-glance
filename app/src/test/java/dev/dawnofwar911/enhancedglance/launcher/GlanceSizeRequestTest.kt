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

package dev.dawnofwar911.enhancedglance.launcher

import dev.dawnofwar911.core.protocol.GlanceSettings
import dev.dawnofwar911.enhancedglance.launcher.GlanceSettingsRules.Fit
import dev.dawnofwar911.enhancedglance.launcher.GlanceSettingsRules.HostSize
import dev.dawnofwar911.enhancedglance.launcher.GlanceSizeRequest.Outcome
import dev.dawnofwar911.enhancedglance.launcher.GlanceSizeRequest.Wait
import dev.dawnofwar911.enhancedglance.widget.wide.GlanceWide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** "Make Glance bigger" against Origami's settings stage E (Origami PR #74): the result and the wait. */
class GlanceSizeRequestTest {

    private val canceled = 0 // android.app.Activity.RESULT_CANCELED

    private val pinned2Normal = HostSize(2, GlanceSettings.WIDTH_NORMAL, GlanceSettingsRules.PLACEMENT_PINNED)
    private val pinned3Full = HostSize(3, GlanceSettings.WIDTH_FULL, GlanceSettingsRules.PLACEMENT_PINNED)

    @Test
    fun extraNameIsOrigamis() {
        assertEquals("origami_opened_size_page", GlanceSizeRequest.EXTRA_OPENED_SIZE_PAGE)
        assertEquals(-1, GlanceSizeRequest.RESULT_OK)
    }

    @Test
    fun canceledWithOpenedSizePageIsPendingNotDeclined() {
        assertEquals(Outcome.PENDING_IN_ORIGAMI, GlanceSizeRequest.outcome(canceled, openedSizePage = true))
    }

    @Test
    fun plainCanceledStaysADecline() {
        assertEquals(Outcome.DECLINED, GlanceSizeRequest.outcome(canceled, openedSizePage = false))
    }

    @Test
    fun okFromAnOlderOrigamiIsApplied() {
        assertEquals(Outcome.APPLIED, GlanceSizeRequest.outcome(GlanceSizeRequest.RESULT_OK, openedSizePage = false))
        assertEquals(Outcome.APPLIED, GlanceSizeRequest.outcome(GlanceSizeRequest.RESULT_OK, openedSizePage = true))
    }

    @Test
    fun anyOtherCodeWithoutTheExtraIsADecline() {
        assertEquals(Outcome.DECLINED, GlanceSizeRequest.outcome(1, openedSizePage = false)) // RESULT_FIRST_USER
    }

    @Test
    fun waitSelectsOnceTheGlanceFits() {
        assertEquals(Wait.SELECT, GlanceSizeRequest.afterHostChange(pinned2Normal, pinned3Full, Fit.Fits))
    }

    @Test
    fun waitKeepsWaitingWhileOrigamisSizeIsUnchanged() {
        val stillSmall = Fit.NeedsBigger(pinned2Normal, pinned3Full)
        assertEquals(Wait.KEEP_WAITING, GlanceSizeRequest.afterHostChange(pinned2Normal, pinned2Normal, stillSmall))
        assertEquals(Wait.KEEP_WAITING, GlanceSizeRequest.afterHostChange(pinned2Normal, pinned2Normal, Fit.WideOff))
    }

    @Test
    fun waitGivesUpWhenTheSizeChangedButStillDoesntFit() {
        val other = pinned2Normal.copy(rows = 3)
        assertEquals(Wait.GIVE_UP, GlanceSizeRequest.afterHostChange(pinned2Normal, other, Fit.NeedsBigger(other, pinned3Full)))
        val free = pinned2Normal.copy(placement = GlanceSettingsRules.PLACEMENT_FREE)
        assertEquals(Wait.GIVE_UP, GlanceSizeRequest.afterHostChange(pinned2Normal, free, Fit.CantFit(GlanceSettingsRules.WHY_FREE)))
    }

    @Test
    fun endToEndWithTheFitRule() {
        // Dashboard needs Full width + rows; asked at 2 rows normal (wide off, as width follows it now).
        val before = GlanceSettingsRules.fitLayout(GlanceWide.LAYOUT_DASHBOARD, pinned2Normal, null, wideAllowed = false)
        assertEquals(Wait.KEEP_WAITING, GlanceSizeRequest.afterHostChange(pinned2Normal, pinned2Normal, before))
        // The user applies 3 rows Full width in Origami: wide follows Width, so it's allowed now.
        val after = GlanceSettingsRules.fitLayout(GlanceWide.LAYOUT_DASHBOARD, pinned3Full, null, wideAllowed = true)
        assertEquals(Fit.Fits, after)
        assertEquals(Wait.SELECT, GlanceSizeRequest.afterHostChange(pinned2Normal, pinned3Full, after))
    }

    @Test
    fun sizeKeyRoundTrips() {
        assertEquals(pinned3Full, GlanceSizeRequest.fromKey(GlanceSizeRequest.key(pinned3Full)))
        assertNull(GlanceSizeRequest.fromKey(null))
        assertNull(GlanceSizeRequest.fromKey("x|full|pinned"))
        assertNull(GlanceSizeRequest.fromKey("3|full"))
    }
}
