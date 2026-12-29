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

import android.content.Context
import android.os.Bundle
import android.os.ResultReceiver
import android.util.Log
import dev.dawnofwar911.enhancedglance.launcher.SettingsImportPlan.Outcome
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceCardStore
import dev.dawnofwar911.enhancedglance.smartspace.glance.HomeAssistantCredentials
import dev.dawnofwar911.enhancedglance.smartspace.glance.OctopusCredentials
import dev.dawnofwar911.enhancedglance.smartspace.glance.googlehome.GoogleHomeCredentials
import dev.dawnofwar911.enhancedglance.widget.GlanceWidgetProvider
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject

/**
 * import_settings (docs/LAUNCHER_API.md, section 12): Origami hands over its At a Glance settings
 * and the credentials it kept, so the move to Enhanced Glance needs no re-entering. Called from
 * [GlanceProviderService] after [GlanceHostTrust.trustedPackage] accepted the caller.
 *
 * Settings use Origami's key names (the same as [GlancePrefs]). Values Enhanced Glance already has
 * (anything the user changed here) are kept unless [EXTRA_OVERWRITE] is set ([SettingsImportPlan]).
 * Credentials go into the same Keystore-encrypted stores the settings screen writes. Never logs a
 * value; the report names keys only.
 */
object SettingsImporter {
    private const val TAG = "GlanceImport"

    const val ACTION_IMPORT_SETTINGS = "import_settings"
    const val IMPORT_VERSION = 1

    private const val P = "dev.dawnofwar911.glance.import."
    const val EXTRA_VERSION = P + "version"
    const val EXTRA_PREFS = P + "prefs"
    const val EXTRA_PREFS_JSON = P + "prefs_json"
    const val EXTRA_OVERWRITE = P + "overwrite"
    const val EXTRA_RESULT = P + "result"
    const val EXTRA_OCTOPUS_API_KEY = P + "octopus_api_key"
    const val EXTRA_OCTOPUS_ACCOUNT = P + "octopus_account"
    const val EXTRA_HA_URL = P + "ha_url"
    const val EXTRA_HA_TOKEN = P + "ha_token"
    const val EXTRA_GOOGLE_HOME_MASTER_TOKEN = P + "google_home_master_token"
    const val EXTRA_GOOGLE_HOME_ANDROID_ID = P + "google_home_android_id"
    const val EXTRA_GOOGLE_HOME_EMAIL = P + "google_home_email"
    const val EXTRA_API_ALLOW_OPEN = P + "api_allow_open"
    const val EXTRA_API_TRUSTED_PACKAGES = P + "api_trusted_packages"

    // The report (ResultReceiver Bundle): ArrayList<String> of names per outcome
    const val REPORT_VERSION = "version"
    const val REPORT_APPLIED = "applied"
    const val REPORT_UNCHANGED = "unchanged"
    const val REPORT_KEPT = "kept"
    const val REPORT_UNKNOWN = "unknown"
    const val REPORT_INVALID = "invalid"

    /** ResultReceiver codes. */
    const val RESULT_IMPORTED = 1
    const val RESULT_REFUSED = 0

    // Names of the credential and API parts in the report
    const val NAME_OCTOPUS_API_KEY = "octopus.api_key"
    const val NAME_OCTOPUS_ACCOUNT = "octopus.account"
    const val NAME_HA_URL = "home_assistant.url"
    const val NAME_HA_TOKEN = "home_assistant.token"
    const val NAME_GOOGLE_HOME = "google_home.account"
    const val NAME_API_ALLOW_OPEN = "glance_api.allow_open"
    const val NAME_API_TRUSTED = "glance_api.trusted_packages"

    private const val LOG_FILE = "glance_import"
    private const val LOG_LAST = "last"

    /** Runs an import from [callerPackage] (already trusted). Returns the report. */
    @Synchronized
    fun import(context: Context, callerPackage: String, options: Bundle): SettingsImportPlan.Report {
        val overwrite = options.getBoolean(EXTRA_OVERWRITE, false)
        val prefs = GlancePrefs.get(context)
        val schema = GlancePrefs.importable.associate { pref ->
            val default = pref.default ?: error("no default")
            pref.key.name to SettingsImportPlan.Field(pref.key.name, SettingsImportPlan.typeOf(default), default)
        }
        val current = runBlocking { prefs.snapshot() }.asMap().mapKeys { it.key.name }
        val report = SettingsImportPlan.planSettings(incomingPrefs(options), schema, current, overwrite)
        runBlocking { prefs.writeImported(report.applied) }

        importOctopus(context, options, overwrite, report)
        importHomeAssistant(context, options, overwrite, report)
        importGoogleHome(context, options, overwrite, report)
        importApi(context, options, overwrite, report)

        remember(context, callerPackage, overwrite, report)
        Log.i(
            TAG,
            "import_settings from $callerPackage: applied ${report.names(Outcome.APPLIED).size}, " +
                "unchanged ${report.names(Outcome.UNCHANGED).size}, kept ${report.names(Outcome.KEPT).size}, " +
                "unknown ${report.names(Outcome.UNKNOWN)}, invalid ${report.names(Outcome.INVALID)}",
        )
        if (report.names(Outcome.APPLIED).isNotEmpty()) GlanceWidgetProvider.requestRefresh(context)
        return report
    }

    /** The settings sent, from [EXTRA_PREFS] (a Bundle) and [EXTRA_PREFS_JSON]; the Bundle wins on a clash. */
    @Suppress("DEPRECATION") // Bundle.get: the values' types are the point
    private fun incomingPrefs(options: Bundle): Map<String, Any?> {
        val map = LinkedHashMap<String, Any?>()
        options.getString(EXTRA_PREFS_JSON)?.let { text ->
            runCatching {
                val json = JSONObject(text)
                json.keys().forEach { key -> map[key] = fromJson(json.opt(key)) }
            }.onFailure { Log.w(TAG, "prefs_json is not a JSON object") }
        }
        val bundle = runCatching { options.getBundle(EXTRA_PREFS) }.getOrNull()
        bundle?.keySet()?.forEach { key -> map[key] = bundle.get(key) }
        return map
    }

    private fun fromJson(value: Any?): Any? = when (value) {
        is JSONArray -> (0 until value.length()).map { value.opt(it) }.takeIf { list -> list.all { it is String } }
        JSONObject.NULL -> null
        else -> value
    }

    private fun importOctopus(context: Context, options: Bundle, overwrite: Boolean, report: SettingsImportPlan.Report) {
        val key = options.getString(EXTRA_OCTOPUS_API_KEY)
        val account = options.getString(EXTRA_OCTOPUS_ACCOUNT)?.let { OctopusCredentials.cleanAccount(it) }
        if (key.isNullOrBlank() && account.isNullOrBlank()) return
        val store = OctopusCredentials.get(context)
        val current = store.config.value
        val newKey = SettingsImportPlan.planCredential(NAME_OCTOPUS_API_KEY, current?.apiKey, key, overwrite, report)
        val newAccount = SettingsImportPlan.planCredential(NAME_OCTOPUS_ACCOUNT, current?.account, account, overwrite, report)
        if (newKey != null || newAccount != null) store.save(newKey, newAccount)
    }

    private fun importHomeAssistant(context: Context, options: Bundle, overwrite: Boolean, report: SettingsImportPlan.Report) {
        val rawUrl = options.getString(EXTRA_HA_URL)
        val token = options.getString(EXTRA_HA_TOKEN)
        if (rawUrl.isNullOrBlank() && token.isNullOrBlank()) return
        val url = rawUrl?.let { HomeAssistantCredentials.cleanUrl(it) }
        if (!rawUrl.isNullOrBlank() && url.isNullOrEmpty()) report.record(NAME_HA_URL, Outcome.INVALID)
        val store = HomeAssistantCredentials.get(context)
        val current = store.config.value
        val newUrl = SettingsImportPlan.planCredential(NAME_HA_URL, current?.baseUrl, url, overwrite, report)
        val newToken = SettingsImportPlan.planCredential(NAME_HA_TOKEN, current?.token, token, overwrite, report)
        if (newUrl != null || newToken != null) store.save(newUrl, newToken)
    }

    private fun importGoogleHome(context: Context, options: Bundle, overwrite: Boolean, report: SettingsImportPlan.Report) {
        val master = options.getString(EXTRA_GOOGLE_HOME_MASTER_TOKEN)?.trim().orEmpty()
        val androidId = options.getString(EXTRA_GOOGLE_HOME_ANDROID_ID)?.trim().orEmpty()
        val email = options.getString(EXTRA_GOOGLE_HOME_EMAIL)?.trim()?.takeIf { it.isNotEmpty() }
        if (master.isEmpty() && androidId.isEmpty()) return
        if (master.isEmpty() || androidId.isEmpty()) {
            report.record(NAME_GOOGLE_HOME, Outcome.INVALID)
            return
        }
        val store = GoogleHomeCredentials.get(context)
        val current = store.account()
        // One credential: the master token and Android id belong together, so it is all or nothing.
        val incoming = "$master\u0000$androidId"
        val have = current?.let { "${it.masterToken}\u0000${it.androidId}" }
        if (SettingsImportPlan.planCredential(NAME_GOOGLE_HOME, have, incoming, overwrite, report) != null) {
            store.save(GoogleHomeCredentials.Account(master, androidId, email))
        }
    }

    private fun importApi(context: Context, options: Bundle, overwrite: Boolean, report: SettingsImportPlan.Report) {
        val store = GlanceCardStore.get(context)
        if (options.containsKey(EXTRA_API_ALLOW_OPEN)) {
            val allow = options.getBoolean(EXTRA_API_ALLOW_OPEN, false)
            val outcome = when {
                store.allowOpen.value == allow -> Outcome.UNCHANGED
                overwrite || !store.hasAllowOpenSetting() -> Outcome.APPLIED
                else -> Outcome.KEPT
            }
            if (outcome == Outcome.APPLIED) store.setAllowOpen(allow)
            report.record(NAME_API_ALLOW_OPEN, outcome)
        }
        options.getString(EXTRA_API_TRUSTED_PACKAGES)?.let { raw ->
            val incoming = store.trustedSet(raw).joinToString(", ")
            val have = store.trustedSet().joinToString(", ")
            SettingsImportPlan.planCredential(NAME_API_TRUSTED, have, incoming, overwrite, report)
                ?.let { store.setTrustedPackages(it) }
        }
    }

    /** The report as the ResultReceiver Bundle. */
    fun reportBundle(report: SettingsImportPlan.Report): Bundle = Bundle().apply {
        putInt(REPORT_VERSION, IMPORT_VERSION)
        putStringArrayList(REPORT_APPLIED, ArrayList(report.names(Outcome.APPLIED)))
        putStringArrayList(REPORT_UNCHANGED, ArrayList(report.names(Outcome.UNCHANGED)))
        putStringArrayList(REPORT_KEPT, ArrayList(report.names(Outcome.KEPT)))
        putStringArrayList(REPORT_UNKNOWN, ArrayList(report.names(Outcome.UNKNOWN)))
        putStringArrayList(REPORT_INVALID, ArrayList(report.names(Outcome.INVALID)))
    }

    /** Sends [report] (or a refusal) to the caller's [EXTRA_RESULT] receiver, when it gave one. */
    @Suppress("DEPRECATION") // getParcelable(key, Class) is API 33+; minSdk is 31
    fun reply(options: Bundle?, report: SettingsImportPlan.Report?) {
        val receiver = runCatching { options?.getParcelable<ResultReceiver>(EXTRA_RESULT) }.getOrNull() ?: return
        runCatching {
            if (report != null) {
                receiver.send(RESULT_IMPORTED, reportBundle(report))
            } else {
                receiver.send(RESULT_REFUSED, Bundle().apply { putInt(REPORT_VERSION, IMPORT_VERSION) })
            }
        }
    }

    /** The last import, for the debug report: when, from whom, and the names per outcome (no values). */
    private fun remember(context: Context, caller: String, overwrite: Boolean, report: SettingsImportPlan.Report) {
        val json = JSONObject()
            .put("at", System.currentTimeMillis())
            .put("caller", caller)
            .put("overwrite", overwrite)
        Outcome.entries.forEach { outcome ->
            json.put(outcome.name.lowercase(), JSONArray(report.names(outcome)))
        }
        context.getSharedPreferences(LOG_FILE, Context.MODE_PRIVATE).edit().putString(LOG_LAST, json.toString()).apply()
    }

    /** The last import as remembered by [remember], or null. */
    fun lastImport(context: Context): String? =
        context.getSharedPreferences(LOG_FILE, Context.MODE_PRIVATE).getString(LOG_LAST, null)
}
