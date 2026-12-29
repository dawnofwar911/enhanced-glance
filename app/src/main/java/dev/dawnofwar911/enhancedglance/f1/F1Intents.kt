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

package dev.dawnofwar911.enhancedglance.f1

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import dev.dawnofwar911.enhancedglance.f1.core.F1Tap

/** What a tap on an F1 card or notification opens (the "Tap opens" setting). */
object F1Intents {
    const val LIVE_TIMING_URL = "https://www.formula1.com/en/timing/f1-live"
    /** The official F1 app (live timing lives in it). */
    const val F1_APP_PACKAGE = "com.softpauer.f1timingapp2014.basic"

    fun intent(context: Context, tap: F1Tap): Intent = when (tap) {
        // Origami's behaviour: the F1 app when it's installed, else live timing on the web.
        F1Tap.APP -> runCatching { context.packageManager.getLaunchIntentForPackage(F1_APP_PACKAGE) }.getOrNull() ?: web()
        F1Tap.LIVE_TIMING -> web()
        F1Tap.STANDINGS -> Intent(context, F1StandingsActivity::class.java)
    }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun pending(context: Context, tap: F1Tap, requestCode: Int): PendingIntent = PendingIntent.getActivity(
        context,
        requestCode,
        intent(context, tap),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun web() = Intent(Intent.ACTION_VIEW, Uri.parse(LIVE_TIMING_URL))
}
