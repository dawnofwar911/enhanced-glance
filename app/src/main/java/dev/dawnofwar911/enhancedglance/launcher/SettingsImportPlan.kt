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

/**
 * import_settings (docs/LAUNCHER_API.md, section 12): what an import from Origami changes.
 *
 * Pure logic (no Android types) so it can be unit tested; [SettingsImporter] reads the stores,
 * applies [Report.applied] and the credential fills, and sends the report back.
 *
 * The rule, for every setting and every credential: Enhanced Glance's own value wins. An imported
 * value is written only where Enhanced Glance still has the key unset or at its default (an empty
 * credential part), unless the call says overwrite. Writing the same import twice changes nothing
 * the second time, so the call is idempotent.
 */
object SettingsImportPlan {

    enum class Type { BOOLEAN, INT, LONG, FLOAT, STRING, STRING_SET }

    /** A setting that may be imported: its key (Origami's name), type and Enhanced Glance's default. */
    data class Field(val name: String, val type: Type, val default: Any)

    /** What happened to one imported name. */
    enum class Outcome {
        /** Written: Enhanced Glance had it unset or at its default (or overwrite was asked). */
        APPLIED,

        /** Enhanced Glance already has this value: nothing to write. */
        UNCHANGED,

        /** Enhanced Glance has its own, different value (the user changed it): kept. */
        KEPT,

        /** Not a key Enhanced Glance imports. */
        UNKNOWN,

        /** The value has the wrong type or is incomplete. */
        INVALID,
    }

    /** The outcome per name, in the order seen, plus the setting values to write. */
    class Report {
        val outcomes = LinkedHashMap<String, Outcome>()
        val applied = LinkedHashMap<String, Any>()

        fun names(outcome: Outcome): List<String> = outcomes.filterValues { it == outcome }.keys.toList()

        fun record(name: String, outcome: Outcome) {
            outcomes[name] = outcome
        }
    }

    /**
     * Plans the settings part of an import into [report]: [incoming] (Origami key to value),
     * [schema] (the importable keys), [current] (what Enhanced Glance has stored now; a key that is
     * absent is unset).
     */
    fun planSettings(
        incoming: Map<String, Any?>,
        schema: Map<String, Field>,
        current: Map<String, Any?>,
        overwrite: Boolean,
        report: Report = Report(),
    ): Report {
        for ((name, raw) in incoming) {
            val field = schema[name]
            if (field == null) {
                report.record(name, Outcome.UNKNOWN)
                continue
            }
            val value = coerce(raw, field.type)
            if (value == null) {
                report.record(name, Outcome.INVALID)
                continue
            }
            val stored = current[name]?.let { coerce(it, field.type) }
            val effective = stored ?: field.default
            val outcome = when {
                effective == value -> Outcome.UNCHANGED
                overwrite || stored == null || stored == field.default -> Outcome.APPLIED
                else -> Outcome.KEPT
            }
            if (outcome == Outcome.APPLIED) report.applied[name] = value
            report.record(name, outcome)
        }
        return report
    }

    /**
     * One credential part (an Octopus key, a Home Assistant URL, …): the value to save, or null to
     * leave it. [incoming] already cleaned the way the store cleans it; blank means "not sent".
     */
    fun planCredential(
        name: String,
        current: String?,
        incoming: String?,
        overwrite: Boolean,
        report: Report,
    ): String? {
        val value = incoming?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val have = current?.takeIf { it.isNotEmpty() }
        val outcome = when {
            have == value -> Outcome.UNCHANGED
            overwrite || have == null -> Outcome.APPLIED
            else -> Outcome.KEPT
        }
        report.record(name, outcome)
        return value.takeIf { outcome == Outcome.APPLIED }
    }

    /**
     * A Bundle or JSON value as [type], or null when it can't be: numbers widen or narrow only
     * when no information is lost, a set is any collection or array of strings.
     */
    fun coerce(value: Any?, type: Type): Any? = when (type) {
        Type.BOOLEAN -> value as? Boolean
        Type.STRING -> value as? String
        Type.INT -> integral(value)?.takeIf { it >= Int.MIN_VALUE && it <= Int.MAX_VALUE }?.toInt()
        Type.LONG -> integral(value)
        Type.FLOAT -> (value as? Number)?.toFloat()?.takeIf { !it.isNaN() && !it.isInfinite() }
        Type.STRING_SET -> when (value) {
            is Collection<*> -> value.takeIf { c -> c.all { it is String } }?.map { it as String }?.toSet()
            is Array<*> -> value.takeIf { a -> a.all { it is String } }?.map { it as String }?.toSet()
            else -> null
        }
    }

    private fun integral(value: Any?): Long? = when (value) {
        is Int -> value.toLong()
        is Long -> value
        is Short -> value.toLong()
        is Byte -> value.toLong()
        is Double -> value.takeIf { it == Math.floor(it) && !it.isInfinite() }?.toLong()
        is Float -> value.takeIf { it == Math.floor(it.toDouble()).toFloat() && !it.isInfinite() }?.toLong()
        else -> null
    }

    /** The [Type] of a setting from its default value. */
    fun typeOf(default: Any): Type = when (default) {
        is Boolean -> Type.BOOLEAN
        is Int -> Type.INT
        is Long -> Type.LONG
        is Float -> Type.FLOAT
        is String -> Type.STRING
        is Set<*> -> Type.STRING_SET
        else -> throw IllegalArgumentException("Unsupported setting type ${default.javaClass.simpleName}")
    }
}
