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

package dev.dawnofwar911.enhancedglance.debug

import android.Manifest
import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.util.Log
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import dev.dawnofwar911.enhancedglance.BuildConfig
import dev.dawnofwar911.enhancedglance.R
import dev.dawnofwar911.enhancedglance.launcher.GlanceHostRule
import dev.dawnofwar911.enhancedglance.launcher.GlanceSettingsLog
import dev.dawnofwar911.enhancedglance.launcher.GlanceSettingsSync
import dev.dawnofwar911.enhancedglance.launcher.LauncherFeed
import dev.dawnofwar911.enhancedglance.launcher.OrigamiGlanceHost
import dev.dawnofwar911.enhancedglance.notify.GlanceNotifications
import dev.dawnofwar911.enhancedglance.prefs.GlancePrefs
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceCardStore
import dev.dawnofwar911.enhancedglance.smartspace.glance.HomeAssistantCredentials
import dev.dawnofwar911.enhancedglance.smartspace.glance.OctopusCredentials
import dev.dawnofwar911.enhancedglance.smartspace.glance.googlehome.GoogleHomeCredentials
import dev.dawnofwar911.enhancedglance.widget.GlanceWidgetProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import dev.dawnofwar911.enhancedglance.smartspace.glance.GlanceWeatherLog
import dev.dawnofwar911.enhancedglance.smartspace.provider.TimerProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Settings > About & troubleshooting > Share debug log (gap #12; 1.0.1 redaction in [DebugRedaction]): Origami's FoldDebugReport for Enhanced Glance, the same
 * shape as Enhanced Feed's FeedDebugReport. A status header (version, permissions, settings,
 * which credentials are set but never their values, launcher clients, posted cards, the last
 * import) and this process's logcat (every Glance tag: sources, ranker, launcher feed, trust
 * decisions), shared as a text file through a FileProvider so a big log can't exceed the Binder
 * limit. The header alone also goes as EXTRA_TEXT.
 */
object GlanceDebugReport {
    private const val TAG = "GlanceDebugReport"
    private const val MAX_LOG_CHARS = 200_000
    private const val MAX_SUMMARY_CHARS = 20_000
    private const val DIR = "debug_reports"
    private const val FILE_NAME = "enhanced-glance-debug.txt"

    /** Settings never written to the report (see [DebugRedaction]). */
    internal val PRIVATE_KEYS get() = DebugRedaction.PRIVATE_KEYS

    suspend fun share(context: Context) {
        val report = withContext(Dispatchers.IO) {
            runCatching {
                val header = runCatching { statusText(context) }.getOrElse { "status failed: $it\n" }
                val dir = File(context.cacheDir, DIR).apply { mkdirs() }
                // One file, overwritten each time, so old reports don't pile up in the cache.
                val file = File(dir, FILE_NAME)
                file.bufferedWriter().use { w ->
                    w.write(header)
                    w.write("\n---- logcat (this app, scrubbed) ----\n")
                    w.write(DebugRedaction.scrubAll(ownLogcat()))
                }
                summary(header) to file
            }
        }.getOrElse { t ->
            Log.w(TAG, "debug report couldn't be written", t)
            runCatching { Toast.makeText(context, R.string.debug_report_failed, Toast.LENGTH_SHORT).show() }
            return
        }
        try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.debugreport", report.second)
            val subject = context.getString(R.string.debug_report_subject)
            val send = Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, subject)
                .putExtra(Intent.EXTRA_TEXT, report.first)
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            // ClipData carries the read grant through the chooser to the app picked.
            send.clipData = ClipData.newRawUri(subject, uri)
            val chooser = Intent.createChooser(send, context.getString(R.string.debug_report_share))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
        } catch (t: Throwable) {
            Log.w(TAG, "debug report share failed", t)
            runCatching { Toast.makeText(context, R.string.debug_report_share_failed, Toast.LENGTH_SHORT).show() }
        }
    }

    /** The status header. */
    suspend fun statusText(context: Context): String = buildString {
        val now = System.currentTimeMillis()
        appendLine("Enhanced Glance debug report")
        appendLine("time: ${stamp(now)}")
        appendLine("version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}), package ${context.packageName}")
        appendLine("device: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        appendLine("redacted: keys, tokens, accounts, addresses, places and coordinates (settings and log lines)")

        appendLine()
        appendLine("== Permissions ==")
        appendLine("notification access: ${GlanceNotifications.isAccessGranted(context)}")
        listOf(
            Manifest.permission.READ_CALENDAR,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_BACKGROUND_LOCATION,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.BLUETOOTH_CONNECT,
            "android.permission.ACCESS_LOCAL_NETWORK",
        ).forEach { p ->
            val granted = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
            appendLine("${p.substringAfterLast('.')}: $granted")
        }

        appendLine()
        appendLine("== Widgets and launchers ==")
        val widgets = runCatching {
            AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, GlanceWidgetProvider::class.java)).size
        }.getOrDefault(-1)
        appendLine("home screen widgets: $widgets")
        appendLine("launcher clients bound: ${LauncherFeed.listeners.registeredCallbackCount}")
        appendLine("launcher active (seen in 2 days): ${LauncherFeed.isActive(context)}")
        appendLine("feed generation: ${LauncherFeed.generation}")
        val targets = runCatching { LauncherFeed.targets(context) }.getOrDefault(emptyList())
        appendLine("cards (${targets.size}), front first:")
        targets.forEachIndexed { i, t ->
            appendLine("  $i ${t.featureType.name} id=${t.id} score=${t.score} bold=${t.bold != null} buttons=${t.glanceButtons.size}")
        }

        appendLine()
        appendLine("== Glance settings (Origami, glance-settings v1) ==")
        glanceSettingsLines(context).forEach { appendLine(it) }

        appendLine()
        appendLine("== Weather and location ==")
        weatherLines(GlanceWeatherLog.lines()).forEach { appendLine(it) }

        appendLine()
        appendLine("== Phone timers ==")
        runCatching { TimerProvider(context).debugLines() }
            .onFailure { appendLine("timer lines failed: ${it.javaClass.simpleName}") }
            .getOrNull()?.forEach { appendLine(it) }

        appendLine()
        appendLine("== Trust and posted cards ==")
        val cards = GlanceCardStore.get(context)
        appendLine("allow apps to post: ${cards.allowOpen.value}")
        appendLine("trusted packages: ${cards.trustedSet().sorted().joinToString(", ").ifEmpty { "none" }}")
        appendLine("posted cards: ${cards.cards.value.size}")

        appendLine()
        appendLine("== Credentials (set or not; never the values) ==")
        val octopus = OctopusCredentials.get(context).config.value
        appendLine("octopus: key ${!octopus?.apiKey.isNullOrEmpty()}, account ${!octopus?.account.isNullOrEmpty()}")
        val ha = HomeAssistantCredentials.get(context).config.value
        appendLine("home assistant: url ${!ha?.baseUrl.isNullOrEmpty()}, token ${!ha?.token.isNullOrEmpty()}")
        appendLine("google home: signed in ${GoogleHomeCredentials.get(context).signedIn.value}")


        appendLine()
        appendLine("== Settings (set keys; others are at their defaults) ==")
        val prefs = GlancePrefs.get(context).snapshot().asMap().mapKeys { it.key.name }
        settingsLines(prefs).forEach { appendLine(it) }
    }

    /**
     * The hosted state, Origami's plate, whose backing is drawn, the schema values and revision, and
     * the [GlanceSettingsLog] lines (provider calls, refusals, deferred work, change broadcasts,
     * hosted / plate changes). Package names, uids, values and revisions only; no personal data.
     */
    private fun glanceSettingsLines(context: Context): List<String> = buildList {
        val host = OrigamiGlanceHost.state.value
        val hs = host.hostSettings
        add("hosted: ${host.hosted} (wide allowed ${host.wideAllowed}, Origami installed ${host.origamiInstalled}, host settings v1 ${hs != null})")
        if (hs != null) {
            add("origami: rows ${hs.rows}/${hs.maxRows}, width ${hs.width}, placement ${hs.placement}, plate ${hs.plate}, frosted ${hs.plateFrosted}, wide layouts ${hs.wideAllowed}")
        }
        val backing = GlanceHostRule.backing(host.hosted, hs?.plate)
        add("backing: ${backing.name.lowercase(Locale.ROOT)} (this app draws its own: ${GlanceHostRule.drawsOwnBacking(backing)}; hosted payload carries none)")
        runCatching {
            val store = GlanceSettingsSync.store(context)
            if (store.warm) {
                val v = store.values()
                add("schema: layout ${v.layout}, tiles ${v.tiles}, revision ${store.revision()}")
            } else {
                add("schema: not read yet in this process")
            }
        }
        val lines = GlanceSettingsLog.lines()
        add("log (${lines.size}, oldest first; tag ${GlanceSettingsLog.TAG}):")
        if (lines.isEmpty()) add("  none (no provider call, broadcast or hosted change recorded)")
        lines.forEach { add("  $it") }
    }

    /**
     * The [GlanceWeatherLog] lines: where the date card's weather place came from, fix age, distance
     * moved (rounded), fetched / cached / failed, and what the card showed. Never a coordinate or place.
     */
    internal fun weatherLines(lines: List<String>): List<String> = buildList {
        add("log (${lines.size}, oldest first; tag ${GlanceWeatherLog.TAG}):")
        if (lines.isEmpty()) add("  none (the weather card hasn't been built in this or the last process)")
        lines.forEach { add("  ${DebugRedaction.scrubAll(it).trimEnd()}") }
    }

    /** One "key = value" line per stored setting, sorted, with [PRIVATE_KEYS] redacted. */
    internal fun settingsLines(prefs: Map<String, Any?>): List<String> = prefs.toSortedMap().map { (key, value) ->
        val shown = when {
            DebugRedaction.isPrivateKey(key) -> DebugRedaction.HIDDEN
            value is Set<*> -> value.map { it.toString() }.sorted().joinToString(", ", "[", "]")
            else -> value.toString()
        }
        "$key = $shown"
    }

    /** The header for EXTRA_TEXT, capped well below the Binder limit. */
    internal fun summary(header: String, maxChars: Int = MAX_SUMMARY_CHARS): String =
        if (header.length <= maxChars) header else header.take(maxChars) + "\n… (full report in the attached file)\n"

    private fun stamp(ms: Long) = SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.ROOT).format(Date(ms))

    private fun ownLogcat(): String = try {
        val process = ProcessBuilder("logcat", "-d", "-v", "threadtime", "--pid=${Process.myPid()}")
            .redirectErrorStream(true).start()
        val text = process.inputStream.bufferedReader().use { reader ->
            val sb = StringBuilder()
            val buf = CharArray(8192)
            while (true) {
                val n = reader.read(buf)
                if (n < 0) break
                sb.append(buf, 0, n)
                if (sb.length > MAX_LOG_CHARS * 2) sb.delete(0, sb.length - MAX_LOG_CHARS)
            }
            if (sb.length > MAX_LOG_CHARS) sb.delete(0, sb.length - MAX_LOG_CHARS)
            sb.toString()
        }
        runCatching { process.destroy() }
        text
    } catch (t: Throwable) {
        "logcat dump failed: ${t.javaClass.name}: ${t.message}\n"
    }
}
