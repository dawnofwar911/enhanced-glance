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

package dev.dawnofwar911.enhancedglance.widget.wide

import android.content.Context
import android.widget.RemoteViews
import dev.dawnofwar911.enhancedglance.widget.GlanceRenderer

/**
 * Enhanced Glance: chart panels ([GlanceWide.Detail.Chart]). Until the charts are drawn, a chart
 * panel shows its figures and caption as text.
 */
internal object GlanceWideCharts {
    fun panel(context: Context, detail: GlanceWide.Detail.Chart, colors: GlanceRenderer.Colors, room: GlanceWide.Room): RemoteViews? {
        if (detail.stats.isEmpty()) return null
        return GlanceWideViews.panel(context, GlanceWide.Detail.Stats(detail.stats, detail.caption), colors, room)
    }
}
