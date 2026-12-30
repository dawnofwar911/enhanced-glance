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
package dev.dawnofwar911.enhancedglance.update

import android.content.Context
import android.content.Intent
import dev.dawnofwar911.enhancedglance.SettingsActivity
import dev.dawnofwar911.enhancedglance.SettingsRoutes

/** Opens Settings › About › Updates, optionally downloading and installing the update (the update notification). */
object UpdateLinks {
    const val EXTRA_INSTALL_UPDATE = "install_update"

    fun aboutIntent(context: Context, install: Boolean): Intent =
        Intent(context, SettingsActivity::class.java)
            .putExtra(SettingsActivity.EXTRA_ROUTE, SettingsRoutes.UPDATES)
            .putExtra(EXTRA_INSTALL_UPDATE, install)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
}
