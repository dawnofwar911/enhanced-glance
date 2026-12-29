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
import dev.dawnofwar911.enhancedglance.launcher.LauncherFeed
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceButton
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceButtons

/**
 * Enhanced Glance: a button on a widget card (a posted card's action1/action2, a house player's
 * play/pause/next). Origami presses it from its own view and shows its confirm dialog there; a
 * widget can only open an activity, so this one does both: the confirm dialog when the button
 * asks for one, else it presses straight away and closes without showing anything.
 */
class GlanceButtonActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val button = find(intent)
        if (button == null) {
            finish()
            return
        }
        if (!button.confirm) {
            GlanceButtons.press(this, button)
            finish()
            return
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(getString(R.string.glance_button_confirm_title, button.label))
            .setPositiveButton(button.label) { _, _ -> GlanceButtons.press(this, button, confirmed = true) }
            .setNegativeButton(android.R.string.cancel, null)
            .setOnDismissListener { finish() }
            .show()
    }

    private fun find(intent: Intent): GlanceButton? {
        val targetId = intent.getStringExtra(EXTRA_TARGET) ?: return null
        val index = intent.getIntExtra(EXTRA_INDEX, -1)
        val target = LauncherFeed.targets(this).firstOrNull { it.id == targetId } ?: return null
        return target.glanceButtons.getOrNull(index)
    }

    companion object {
        const val EXTRA_TARGET = "glance_button_target"
        const val EXTRA_INDEX = "glance_button_index"

        fun intent(context: Context, targetId: String, index: Int): Intent =
            Intent(context, GlanceButtonActivity::class.java)
                .setData(Uri.parse("enhancedglance://button/${Uri.encode(targetId)}/$index"))
                .putExtra(EXTRA_TARGET, targetId)
                .putExtra(EXTRA_INDEX, index)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)

        fun pending(context: Context, targetId: String, index: Int): PendingIntent = PendingIntent.getActivity(
            context,
            (targetId.hashCode() * 31 + index) and 0x7fffffff,
            intent(context, targetId, index),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
