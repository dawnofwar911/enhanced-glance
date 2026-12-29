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

package dev.dawnofwar911.enhancedglance.engine

import android.content.Context
import dev.dawnofwar911.enhancedglance.engine.sources.NextAlarmSource

/**
 * Collects cards from every enabled source and ranks them. Scaffold ranking: highest priority,
 * then soonest expiry. The launcher's GlanceRanker replaces this in milestone 1.
 */
class GlanceEngine(context: Context) {

    private val sources: List<GlanceSource> = listOf(
        NextAlarmSource(context.applicationContext),
    )

    fun ranked(nowMillis: Long = System.currentTimeMillis()): List<GlanceCard> =
        sources.flatMap { source -> runCatching { source.cards(nowMillis) }.getOrDefault(emptyList()) }
            .filter { it.expiresAtMillis > nowMillis }
            .sortedWith(compareByDescending<GlanceCard> { it.priority }.thenBy { it.expiresAtMillis })
}
