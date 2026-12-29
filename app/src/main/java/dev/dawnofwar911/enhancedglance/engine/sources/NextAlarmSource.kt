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

package dev.dawnofwar911.enhancedglance.engine.sources

import android.app.AlarmManager
import android.content.Context
import android.text.format.DateFormat
import dev.dawnofwar911.enhancedglance.engine.GlanceCard
import dev.dawnofwar911.enhancedglance.engine.GlanceSource
import java.util.concurrent.TimeUnit

/** Shows the next alarm when it rings within 12 hours. Needs no permission. */
class NextAlarmSource(private val context: Context) : GlanceSource {

    override fun cards(nowMillis: Long): List<GlanceCard> {
        val alarm = context.getSystemService(AlarmManager::class.java)?.nextAlarmClock ?: return emptyList()
        val until = alarm.triggerTime - nowMillis
        if (until <= 0 || until > TimeUnit.HOURS.toMillis(12)) return emptyList()
        val time = DateFormat.getTimeFormat(context).format(alarm.triggerTime)
        return listOf(
            GlanceCard(
                id = "alarm",
                title = "Alarm $time",
                priority = 10,
                expiresAtMillis = alarm.triggerTime,
                tapAction = alarm.showIntent,
            ),
        )
    }
}
