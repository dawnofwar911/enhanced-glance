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

package dev.dawnofwar911.enhancedglance.backup

import org.json.JSONArray
import org.json.JSONObject

/**
 * Backup & restore (About & troubleshooting › Backup & restore): every setting, card choice,
 * football team, F1 follow, countdown and energy supplier / tariff choice in one JSON file.
 * Secrets are never in it: API keys, tokens and accounts live in their own encrypted stores, not in
 * the settings, and any setting whose name looks like one is left out anyway; after a restore
 * they are entered again in Connections. Pure Kotlin, unit tested on the JVM (GlanceBackupTest).
 *
 * File: `{"format":"enhanced-glance-backup","schema":1,"exportedAt":<ms>,"app":"1.0.1 (154)",
 * "settings":{"<key>":{"t":"b|i|l|f|s|ss","v":<value>}}}`. A file from a newer schema is
 * refused; keys this version doesn't know, or with another type, are skipped and listed.
 */
object GlanceBackup {
    const val FORMAT = "enhanced-glance-backup"
    /** 2 added the optional password-encrypted "secrets" section; schema 1 files still import. */
    const val SCHEMA = 2
    const val MIME = "application/json"

    enum class Kind(val tag: String) {
        BOOL("b"), INT("i"), LONG("l"), FLOAT("f"), STRING("s"), STRING_SET("ss");

        companion object {
            fun ofTag(tag: String?): Kind? = entries.firstOrNull { it.tag == tag }

            /** The kind of a setting from its default or stored value. */
            fun of(value: Any?): Kind? = when (value) {
                is Boolean -> BOOL
                is Int -> INT
                is Long -> LONG
                is Float -> FLOAT
                is String -> STRING
                is Set<*> -> STRING_SET
                else -> null
            }
        }
    }

    /** Kept by the app itself, never backed up or restored (where the phone was, bookkeeping). */
    val NOT_SETTINGS = setOf(
        "glance_last_location", "glance_front_card_id", "pref_hasOpenedSettings", "f1_top3_migrated",
        "glance_preview_until", "enable_smartspace_onboarding",
    )

    private val SECRET_WORDS = listOf("token", "secret", "password", "api_key", "apikey", "credential", "cookie")

    /** Whether [key] may be in a backup (and replaced by a restore). */
    fun isBackedUp(key: String): Boolean {
        val k = key.lowercase()
        return key !in NOT_SETTINGS && SECRET_WORDS.none { k.contains(it) }
    }

    /** [secrets] is a [SecretBox] envelope, or null to leave keys and sign-ins out. */
    fun encode(values: Map<String, Any?>, exportedAt: Long, app: String, secrets: JSONObject? = null): String {
        val settings = JSONObject()
        values.toSortedMap().forEach { (key, value) ->
            if (!isBackedUp(key)) return@forEach
            val kind = Kind.of(value) ?: return@forEach
            val v: Any = when (value) {
                is Set<*> -> JSONArray(value.map { it.toString() }.sorted())
                is Float -> value.toDouble()
                else -> value!!
            }
            settings.put(key, JSONObject().put("t", kind.tag).put("v", v))
        }
        return JSONObject()
            .put("format", FORMAT)
            .put("schema", SCHEMA)
            .put("exportedAt", exportedAt)
            .put("app", app)
            .put("settings", settings)
            .apply { if (secrets != null) put("secrets", secrets) }
            .toString(2)
    }

    data class Parsed(
        val exportedAt: Long,
        val app: String,
        /** Ready to store: each value has the type this version reads the key with. */
        val values: Map<String, Any>,
        /** Keys left out: unknown to this version, another type, or not restorable. */
        val skipped: List<String>,
        /** The encrypted keys-and-sign-ins section, when the file has one. */
        val secrets: JSONObject? = null,
    )

    class BackupException(val reason: Reason) : Exception(reason.name)

    enum class Reason { NOT_A_BACKUP, NEWER_VERSION, UNREADABLE }

    /**
     * Reads a backup. [known] is every setting this version has, with its kind; only those keys
     * with a matching kind are restored.
     */
    fun decode(json: String, known: Map<String, Kind>): Parsed {
        val root = runCatching { JSONObject(json) }.getOrElse { throw BackupException(Reason.UNREADABLE) }
        if (root.optString("format") != FORMAT) throw BackupException(Reason.NOT_A_BACKUP)
        val schema = root.optInt("schema", -1)
        if (schema < 1) throw BackupException(Reason.NOT_A_BACKUP)
        if (schema > SCHEMA) throw BackupException(Reason.NEWER_VERSION)
        val settings = root.optJSONObject("settings") ?: throw BackupException(Reason.NOT_A_BACKUP)
        val values = LinkedHashMap<String, Any>()
        val skipped = ArrayList<String>()
        settings.keys().asSequence().sorted().forEach { key ->
            val entry = settings.optJSONObject(key)
            val kind = Kind.ofTag(entry?.optString("t"))
            val want = known[key]
            val value = if (entry == null || kind == null || want == null || kind != want || !isBackedUp(key)) null else read(entry, kind)
            if (value == null) skipped += key else values[key] = value
        }
        return Parsed(root.optLong("exportedAt", 0L), root.optString("app"), values, skipped, root.optJSONObject("secrets"))
    }

    private fun read(entry: JSONObject, kind: Kind): Any? = runCatching {
        if (!entry.has("v")) return@runCatching null
        when (kind) {
            Kind.BOOL -> entry.get("v") as? Boolean
            Kind.INT -> (entry.get("v") as? Number)?.toInt()
            Kind.LONG -> (entry.get("v") as? Number)?.toLong()
            Kind.FLOAT -> (entry.get("v") as? Number)?.toFloat()
            Kind.STRING -> entry.get("v") as? String
            Kind.STRING_SET -> entry.optJSONArray("v")?.let { arr -> (0 until arr.length()).map { arr.optString(it) }.toSet() }
        }
    }.getOrNull()

    /** What the import preview lists. */
    data class Preview(
        val settings: Int,
        val cardsOn: Int,
        val countdowns: Int,
        val footballTeams: Int,
        val f1Follows: Int,
        val energySupplier: String?,
        val skipped: Int,
    )

    fun preview(parsed: Parsed): Preview {
        val v = parsed.values
        fun jsonArrayCount(key: String): Int = (v[key] as? String)?.takeIf { it.isNotBlank() }
            ?.let { runCatching { JSONArray(it).length() }.getOrDefault(0) } ?: 0
        return Preview(
            settings = v.size,
            cardsOn = v.count { (k, value) -> k.startsWith("enable_smartspace_") && value == true },
            countdowns = jsonArrayCount("user_countdowns"),
            footballTeams = jsonArrayCount("smartspace_football_teams"),
            f1Follows = ((v["f1_follow_drivers"] as? Set<*>)?.size ?: 0) + ((v["f1_follow_teams"] as? Set<*>)?.size ?: 0),
            energySupplier = (v["energy_supplier"] as? String)?.takeIf { it.isNotBlank() },
            skipped = parsed.skipped.size,
        )
    }

    /** "enhanced-glance-backup-2026-12-30.json" */
    fun fileName(date: String): String = "enhanced-glance-backup-$date.json"
}
