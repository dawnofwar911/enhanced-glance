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

import dev.dawnofwar911.enhancedglance.launcher.GlanceSettingsRules.Fit
import dev.dawnofwar911.enhancedglance.launcher.GlanceSettingsRules.HostSize

/**
 * "Make Glance bigger" (glance-settings v1 REQUEST_GLANCE_SIZE), the pure part of this app's side,
 * JVM-tested (GlanceSizeRequestTest).
 *
 * Since Origami's settings redesign stage E (Origami PR #74) Origami no longer resizes in a dialog:
 * it opens its **Size and position** page with the size it suggests and answers at once with
 * RESULT_CANCELED plus the boolean extra [EXTRA_OPENED_SIZE_PAGE] = true. That is not a decline:
 * the user finishes (Apply) or backs out in Origami, and the new size arrives later through
 * GLANCE_HOST_CHANGED / getHost. A plain RESULT_CANCELED (no extra) is still a decline (already
 * big enough, can't fit, not the source); RESULT_OK is an older Origami that resized in place.
 */
object GlanceSizeRequest {

    /** Origami's result extra: its Size and position page was opened instead of resizing now. Not in origami-core. */
    const val EXTRA_OPENED_SIZE_PAGE = "origami_opened_size_page"

    /** android.app.Activity.RESULT_OK, here so this stays plain JVM. */
    const val RESULT_OK = -1

    enum class Outcome {
        /** An older Origami resized in its dialog: select the layout now. */
        APPLIED,

        /** Origami opened its Size and position page: "Finish in Origami", wait for GLANCE_HOST_CHANGED. */
        PENDING_IN_ORIGAMI,

        /** Declined / nothing to do: no message, nothing changes. */
        DECLINED,
    }

    /** What Origami's answer to REQUEST_GLANCE_SIZE means; [openedSizePage] is the extra (false when absent). */
    fun outcome(resultCode: Int, openedSizePage: Boolean): Outcome = when {
        resultCode == RESULT_OK -> Outcome.APPLIED
        openedSizePage -> Outcome.PENDING_IN_ORIGAMI
        else -> Outcome.DECLINED
    }

    enum class Wait {
        /** The Glance now fits the layout: select it, stop waiting. */
        SELECT,

        /** Origami's size hasn't changed yet: keep showing "Finish in Origami". */
        KEEP_WAITING,

        /** The size changed but the layout still doesn't fit (the user picked something else): stop waiting, select nothing. */
        GIVE_UP,
    }

    /**
     * While waiting on Origami's page: what to do after a fresh getHost. [asked] is Origami's size
     * when the request went out, [now] its size now, [fitNow] the layout's fit against it.
     */
    fun afterHostChange(asked: HostSize, now: HostSize, fitNow: Fit): Wait = when {
        fitNow == Fit.Fits -> Wait.SELECT
        now == asked -> Wait.KEEP_WAITING
        else -> Wait.GIVE_UP
    }

    /** [HostSize] as one saveable string (rows|width|placement), and back. */
    fun key(size: HostSize): String = "${size.rows}|${size.width}|${size.placement}"

    fun fromKey(key: String?): HostSize? {
        val p = key?.split('|')?.takeIf { it.size == 3 } ?: return null
        val rows = p[0].toIntOrNull() ?: return null
        return HostSize(rows, p[1], p[2])
    }
}
