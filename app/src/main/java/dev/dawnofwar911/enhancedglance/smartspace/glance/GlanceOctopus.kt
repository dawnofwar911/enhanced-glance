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

package dev.dawnofwar911.enhancedglance.smartspace.glance

import android.content.Context
import dev.dawnofwar911.enhancedglance.energy.EnergyCredentials
import dev.dawnofwar911.enhancedglance.energy.OctopusEnergy

/**
 * Fold Launcher: the user's Octopus API key and account number, in no-backup storage, encrypted
 * with an AES-GCM key that never leaves the Android Keystore. Never logged.
 *
 * Enhanced Glance: the storage is now the generic [EnergyCredentials]; this keeps Origami's file
 * ("octopus/credentials.bin") and Keystore alias so details entered before the Energy card stay.
 * The network part of Origami's GlanceOctopus is [OctopusEnergy], the parsing energy/OctopusParse.
 */
class OctopusCredentials private constructor(context: Context) :
    EnergyCredentials(context, "octopus", "fold_octopus_v1", { EnergyCredentials.defaultCleanAccount(it) }, { OctopusEnergy.forget() }) {

    companion object {
        /** "a-1234abcd " → "A-1234ABCD"; only letters, digits and dashes reach the URL. */
        fun cleanAccount(raw: String): String = EnergyCredentials.defaultCleanAccount(raw)

        @Volatile private var instance: OctopusCredentials? = null

        fun get(context: Context): OctopusCredentials = instance ?: synchronized(this) {
            instance ?: OctopusCredentials(context.applicationContext).also { instance = it }
        }
    }
}
