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

package dev.dawnofwar911.enhancedglance.smartspace.glance

import java.text.Normalizer
import java.time.OffsetDateTime
import java.util.Locale

/**
 * Enhanced Glance: official weather warnings across Europe from MeteoAlarm (EUMETNET), the free
 * per-country Atom feeds (https://feeds.meteoalarm.org/feeds/meteoalarm-legacy-atom-<country>,
 * CC BY 4.0). Each entry is one warning for one area ("Haute-Savoie", "Kreis Oberallgäu"); only
 * the areas matching the user's are kept. Yellow / orange / red map onto [GlanceWarnings.Level]
 * (orange is the Met Office's amber), green ("no warning") entries are dropped. Pure Kotlin,
 * unit tested in GlanceMeteoAlarmTest.
 */
object GlanceMeteoAlarm {
    const val FEED_BASE = "https://feeds.meteoalarm.org/feeds/meteoalarm-legacy-atom-"
    const val PAGE = "https://meteoalarm.org/"

    /** ISO 3166 country code → feed name. The UK is here too, though the Met Office feed is preferred there. */
    val COUNTRIES: Map<String, String> = linkedMapOf(
        "AT" to "austria", "BE" to "belgium", "BA" to "bosnia-herzegovina", "BG" to "bulgaria",
        "HR" to "croatia", "CY" to "cyprus", "CZ" to "czechia", "DK" to "denmark", "EE" to "estonia",
        "FI" to "finland", "FR" to "france", "DE" to "germany", "GR" to "greece", "HU" to "hungary",
        "IS" to "iceland", "IE" to "ireland", "IL" to "israel", "IT" to "italy", "LV" to "latvia",
        "LT" to "lithuania", "LU" to "luxembourg", "MT" to "malta", "MD" to "moldova", "ME" to "montenegro",
        "NL" to "netherlands", "MK" to "republic-of-north-macedonia", "NO" to "norway", "PL" to "poland",
        "PT" to "portugal", "RO" to "romania", "RS" to "serbia", "SK" to "slovakia", "SI" to "slovenia",
        "ES" to "spain", "SE" to "sweden", "CH" to "switzerland", "UA" to "ukraine", "GB" to "united-kingdom",
    )

    fun feedUrl(country: String): String? = COUNTRIES[country.uppercase(Locale.ROOT)]?.let { FEED_BASE + it }

    data class Entry(val area: String, val warning: GlanceWarnings.Warning)

    /** MeteoAlarm's name, shown as it is in every language. */
    const val ISSUER = "MeteoAlarm"

    /** Every warning entry in a country feed, green ones dropped. */
    fun parse(atom: String): List<Entry> =
        Regex("<entry>(.*?)</entry>", RegexOption.DOT_MATCHES_ALL).findAll(atom).mapNotNull { m ->
            val body = m.groupValues[1]
            val area = tag(body, "cap:areaDesc") ?: return@mapNotNull null
            val title = tag(body, "title").orEmpty()
            val head = Regex("^(Yellow|Orange|Red|Green)\\s+(.+?)\\s+Warning\\b", RegexOption.IGNORE_CASE).find(title)
            val level = when (head?.groupValues?.get(1)?.lowercase(Locale.ROOT)) {
                "yellow" -> GlanceWarnings.Level.YELLOW
                "orange" -> GlanceWarnings.Level.AMBER
                "red" -> GlanceWarnings.Level.RED
                "green" -> null
                else -> when (tag(body, "cap:severity")?.lowercase(Locale.ROOT)) {
                    "moderate" -> GlanceWarnings.Level.YELLOW
                    "severe" -> GlanceWarnings.Level.AMBER
                    "extreme" -> GlanceWarnings.Level.RED
                    else -> null
                }
            } ?: return@mapNotNull null
            val type = head?.groupValues?.get(2)?.trim()?.takeIf { it.isNotEmpty() }
                ?: tag(body, "cap:event")?.removeSuffix(" warning")?.trim()
                ?: return@mapNotNull null
            val from = time(tag(body, "cap:onset") ?: tag(body, "cap:effective"))
            val until = time(tag(body, "cap:expires"))
            val link = Regex("<link[^>]*href=\"(https://meteoalarm\\.org\\?geocode=[^\"]+)\"").find(body)?.groupValues?.get(1)
            Entry(area, GlanceWarnings.Warning(level, type.replaceFirstChar { it.titlecase(Locale.ROOT) }, from, until, link, area, ISSUER))
        }.toList()

    /**
     * The warnings for the user's area: entries whose area matches one of [names] (the place's
     * district, county, region or town from the phone's geocoder, or what the user typed). Matching
     * ignores case and accents, and allows one name to contain the other ("Kreis Oberallgäu" and
     * "Oberallgäu"). One card per level and type.
     */
    fun forArea(entries: List<Entry>, names: List<String>): List<GlanceWarnings.Warning> {
        val wanted = names.map { normalise(it) }.filter { it.length >= 2 }
        if (wanted.isEmpty()) return emptyList()
        return entries.filter { e ->
            val area = " ${normalise(e.area)} "
            // Whole words only, so "Ain" doesn't match "Maine-et-Loire".
            wanted.any { w -> area.contains(" $w ") || (area.trim().length >= 4 && " $w ".contains(area)) }
        }.map { it.warning }.distinctBy { Triple(it.level, it.type, it.from) }
    }

    fun normalise(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
            .lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), " ").trim()

    private fun time(text: String?): Long? = text?.let { runCatching { OffsetDateTime.parse(it.trim()).toInstant().toEpochMilli() }.getOrNull() }

    private fun tag(body: String, name: String): String? =
        Regex("<$name>(.*?)</$name>", RegexOption.DOT_MATCHES_ALL).find(body)?.groupValues?.get(1)?.trim()?.let { unescape(it) }

    private fun unescape(s: String) = s
        .removePrefix("<![CDATA[").removeSuffix("]]>")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&")
}
