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

package dev.dawnofwar911.enhancedglance.widget

import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.launcher.GlanceBundles
import dev.dawnofwar911.enhancedglance.launcher.LauncherFeed
import dev.dawnofwar911.enhancedglance.launcher.LauncherIntents
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceButton
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceButtons
import dev.dawnofwar911.enhancedglance.smartspace.model.SmartspaceTarget
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Enhanced Glance: a button on a widget card (a posted card's action1/action2, a house player's
 * play/pause/next). Origami presses it from its own view and shows its confirm dialog there; a
 * widget can only open an activity, so this one does both: the confirm dialog when the button
 * asks for one, else it presses straight away and closes without showing anything.
 *
 * The cards are read asynchronously ([LauncherFeed.targetsAsync]): on a cold start that is a
 * render from caches of up to 4 s, which must not block the main thread. The activity is
 * translucent and shows nothing while it loads, then acts and finishes.
 *
 * Buttons are found by the card's id and the button's stable id (GlanceBundles.buttonIds), as in
 * GlanceActionReceiver and the API's performAction, so a re-rank or a card update between the
 * render and the tap can't press another button.
 */
class GlanceButtonActivity : Activity() {

    private val scope = MainScope()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val targetId = intent.getStringExtra(EXTRA_TARGET)
        if (targetId == null) {
            finish()
            return
        }
        val open = intent.getBooleanExtra(EXTRA_OPEN, false)
        val buttonId = intent.getStringExtra(EXTRA_BUTTON)
        scope.launch {
            val target = runCatching { LauncherFeed.targetsAsync(this@GlanceButtonActivity) }
                .getOrDefault(emptyList())
                .firstOrNull { it.id == targetId }
            if (isFinishing || isDestroyed) return@launch
            if (open) {
                open(targetId, target)
                finish()
                return@launch
            }
            val button = target?.let { t -> buttonId?.let { GlanceBundles.findButton(t, it) } }
            if (button == null) {
                finish()
                return@launch
            }
            if (!button.confirm) {
                GlanceButtons.press(this@GlanceButtonActivity, button)
                finish()
                return@launch
            }
            confirm(button)
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun confirm(button: GlanceButton) {
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(getString(R.string.glance_button_confirm_title, button.label))
            .setPositiveButton(button.label) { _, _ -> GlanceButtons.press(this, button, confirmed = true) }
            .setNegativeButton(android.R.string.cancel, null)
            .setOnDismissListener { finish() }
            .show()
    }

    /**
     * Stack swipe: a tap on a card (a collection item can only send its fill-in intent through the
     * stack's template, which is this activity). Opens what the card opens in the other modes: its
     * own action, else the calendar for the date card.
     */
    private fun open(targetId: String, target: SmartspaceTarget?) {
        val action = target?.let { t -> listOfNotNull(t.headerAction, t.baseAction).firstOrNull { it.pendingIntent != null || it.intent != null } }
        when {
            target != null && action != null -> LauncherIntents.run(this, target, action)
            targetId == GlanceRenderer.DATE_ID || GlanceRenderer.isDateCard(target) && target != null ->
                runCatching { startActivity(GlanceRenderer.openCalendarIntent()) }
        }
    }

    companion object {
        const val EXTRA_TARGET = "glance_button_target"
        /** The button's stable id (GlanceBundles.buttonIds), never its position. */
        const val EXTRA_BUTTON = "glance_button_id"
        const val EXTRA_OPEN = "glance_open"
        private const val REQUEST_TEMPLATE = 0x5743

        /**
         * Stack swipe: the template every card and button of the stack fills in. Mutable, as a
         * fill-in template must be; it can only ever start this (explicit, unexported) activity.
         */
        fun template(context: Context): PendingIntent = PendingIntent.getActivity(
            context,
            REQUEST_TEMPLATE,
            Intent(context, GlanceButtonActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS),
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        /** Stack swipe: the fill-in for a tap on the card [targetId]. */
        fun openFillIn(targetId: String): Intent = Intent()
            .setData(Uri.parse("enhancedglance://open/${Uri.encode(targetId)}"))
            .putExtra(EXTRA_TARGET, targetId)
            .putExtra(EXTRA_OPEN, true)

        /** Stack swipe: the fill-in for the button [buttonId] of the card [targetId]. */
        fun buttonFillIn(targetId: String, buttonId: String): Intent = Intent()
            .setData(Uri.parse("enhancedglance://button/${Uri.encode(targetId)}/${Uri.encode(buttonId)}"))
            .putExtra(EXTRA_TARGET, targetId)
            .putExtra(EXTRA_BUTTON, buttonId)

        fun intent(context: Context, targetId: String, buttonId: String): Intent =
            Intent(context, GlanceButtonActivity::class.java)
                .setData(Uri.parse("enhancedglance://button/${Uri.encode(targetId)}/${Uri.encode(buttonId)}"))
                .putExtra(EXTRA_TARGET, targetId)
                .putExtra(EXTRA_BUTTON, buttonId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)

        fun pending(context: Context, targetId: String, buttonId: String): PendingIntent = PendingIntent.getActivity(
            context,
            "$targetId/$buttonId".hashCode() and 0x7fffffff,
            intent(context, targetId, buttonId),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
