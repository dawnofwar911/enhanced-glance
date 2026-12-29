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

import android.content.Intent
import android.graphics.drawable.Icon
import com.kieronquinn.app.smartspacer.sdk.model.SmartspaceTarget
import com.kieronquinn.app.smartspacer.sdk.provider.SmartspacerTargetProvider
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.SettingsActivity

/**
 * Launcher mode: the Enhanced Glance target in Smartspacer. Smartspacer only calls it after its
 * own permission check (the SDK verifies the caller is Smartspacer).
 */
class GlanceSmartspacerTarget : SmartspacerTargetProvider() {

    override fun getSmartspaceTargets(smartspacerId: String): List<SmartspaceTarget> {
        val context = provideContext()
        LauncherFeed.markSeen(context)
        return GlanceSmartspacer.targets(context, LauncherFeed.targets(context))
    }

    override fun getConfig(smartspacerId: String?): Config {
        val context = provideContext()
        return Config(
            label = context.getString(R.string.app_name),
            description = context.getString(R.string.launcher_smartspacer_target_description),
            icon = Icon.createWithResource(context, R.drawable.ic_smartspace_info),
            configActivity = Intent(context, SettingsActivity::class.java),
        )
    }

    /** Cards come and go with what they're about; one can't be put away on its own. */
    override fun onDismiss(smartspacerId: String, targetId: String): Boolean = false
}
