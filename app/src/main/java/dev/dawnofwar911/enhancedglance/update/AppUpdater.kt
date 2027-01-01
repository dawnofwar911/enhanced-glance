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
package dev.dawnofwar911.enhancedglance.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import dev.dawnofwar911.enhancedglance.BuildConfig
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** Where the updater is in its check / download / install. */
sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val latest: UpdateVersion.BuildId) : UpdateState

    /** Stable channel, and the installed build (a nightly) is later than the latest stable release. */
    data class AheadOfStable(val latest: UpdateVersion.BuildId) : UpdateState
    data class Available(
        val latest: UpdateVersion.BuildId,
        val assetName: String,
        val url: String,
        val size: Long,
        val sha256: String?,
        /** The release's notes (the Updates sheet shows them when it can't list the commits). */
        val notes: String = "",
    ) : UpdateState
    data class Downloading(val latest: UpdateVersion.BuildId, val progress: Float) : UpdateState
    /** Downloaded and verified; handed to the system installer (or waiting to be). */
    data class ReadyToInstall(val latest: UpdateVersion.BuildId, val file: File) : UpdateState
    data class Failed(val reason: String) : UpdateState
}

/**
 * The in-app updater (Origami's NightlyBuildsRepository pattern): checks the rolling
 * "glance-nightly" release of dawnofwar911/enhanced-glance through GitHub's public API (no token), downloads
 * the APK, checks its SHA-256 against GitHub's asset digest and its signing certificate against
 * this install's, then installs it with a PackageInstaller session (Android shows its own
 * "update this app?" prompt). One instance per process ([get]) so Settings, the daily check and
 * the notification share one state. Nothing throws out of here; failures end in [UpdateState.Failed]
 * and a log line under [TAG].
 */
class AppUpdater private constructor(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    /** Install as soon as the download finishes (Download and install, or the notification). */
    @Volatile private var installWhenReady = false

    /** An install waiting for "Install unknown apps" to be allowed. */
    @Volatile private var waitingForPermission: File? = null

    val installed: UpdateVersion.BuildId
        get() = UpdateVersion.installed(BuildConfig.VERSION_CODE, BuildConfig.VERSION_NAME)

    fun check() {
        scope.launch { runCheck() }
    }

    /** Checks once and returns the result; a download or install in progress is kept. */
    suspend fun runCheck(): UpdateState = mutex.withLock {
        val before = _state.value
        if (before is UpdateState.Downloading || before is UpdateState.ReadyToInstall) return before
        _state.value = UpdateState.Checking
        val channel = UpdatePrefs.channel(context)
        val result = try {
            val found = fetchLatest(channel)
            if (found == null) {
                UpdateState.Failed(if (channel == UpdateVersion.Channel.STABLE) "no APK in the latest stable release" else "no APK in the latest release")
            } else {
                val (latest, a, body) = found
                val verdict = UpdateVersion.verdict(channel, latest, installed)
                Log.i(TAG, "check ($channel): installed ${installed.label}, latest ${latest.label} -> $verdict")
                when (verdict) {
                    UpdateVersion.Verdict.NEWER -> UpdateState.Available(
                        latest = latest,
                        assetName = a.optString("name"),
                        url = a.optString("browser_download_url"),
                        size = a.optLong("size"),
                        sha256 = UpdateVersion.sha256FromDigest(a.optString("digest").takeIf { it.isNotEmpty() }),
                        notes = body,
                    )
                    UpdateVersion.Verdict.AHEAD_OF_STABLE -> UpdateState.AheadOfStable(latest)
                    UpdateVersion.Verdict.UP_TO_DATE -> UpdateState.UpToDate(latest)
                }
            }
        } catch (e: HttpStatusException) {
            Log.w(TAG, "check failed: HTTP ${e.code}")
            UpdateState.Failed(
                if (e.code == 404 && channel == UpdateVersion.Channel.STABLE) "no stable release yet" else "GitHub answered HTTP ${e.code}",
            )
        } catch (e: IOException) {
            Log.w(TAG, "check failed: ${e.javaClass.simpleName}: ${e.message}")
            UpdateState.Failed("offline or GitHub unreachable")
        } catch (e: Exception) {
            Log.w(TAG, "check failed: ${e.javaClass.simpleName}: ${e.message}")
            UpdateState.Failed(e.message ?: e.javaClass.simpleName)
        }
        _state.value = result
        result
    }

    /**
     * The latest build of [channel] with its APK asset and release notes, or null when the release
     * has no APK of ours (or, for Stable, no build marker to compare it by). Throws on network errors.
     */
    private fun fetchLatest(channel: UpdateVersion.Channel): Triple<UpdateVersion.BuildId, JSONObject, String>? {
        val release = JSONObject(httpGetText(if (channel == UpdateVersion.Channel.STABLE) STABLE_API else RELEASE_API))
        val assets = release.optJSONArray("assets")
        val byName = buildMap {
            for (i in 0 until (assets?.length() ?: 0)) {
                val a = assets!!.optJSONObject(i) ?: continue
                put(a.optString("name"), a)
            }
        }
        val body = release.optString("body")
        return when (channel) {
            UpdateVersion.Channel.NIGHTLY -> {
                val name = UpdateVersion.pickAsset(byName.keys.toList())
                val latest = name?.let(UpdateVersion::parseAsset)
                if (name == null || latest == null) {
                    Log.w(TAG, "$TAG_NAME has no APK: ${byName.keys}")
                    null
                } else {
                    Triple(latest, byName.getValue(name), body)
                }
            }
            UpdateVersion.Channel.STABLE -> {
                val tag = release.optString("tag_name")
                if (!UpdateVersion.isStableRelease(tag, release.optBoolean("prerelease"), release.optBoolean("draft"))) {
                    Log.w(TAG, "latest release $tag is not a stable release")
                    return null
                }
                val name = UpdateVersion.pickStableAsset(byName.keys.toList())
                val latest = name?.let { UpdateVersion.parseStable(tag, it, body) }
                if (name == null || latest == null) {
                    Log.w(TAG, "stable $tag has no APK or build marker: ${byName.keys}")
                    null
                } else {
                    Triple(latest, byName.getValue(name), body)
                }
            }
        }
    }

    /** The last compare answers by range (the commits between two builds never change). */
    private val changesMemory = HashMap<String, UpdateChanges.Result.Commits>()

    /** After a rate limit, no compare calls until then (ms); the sheet shows the release notes. */
    @Volatile private var changesRetryAt = 0L

    /**
     * The Updates sheet's list. A stable release offered: the GitHub release notes of each stable
     * release from the installed build's to it ([releasesBetween]). A nightly offered: one card per
     * pull request merged into main since the installed build, plus commits made straight on main,
     * newest first, from GitHub's public compare API ([UpdateChanges.parseCompare]). Cached in memory
     * and on disk, so opening the sheet again costs no request. Falls back to the release notes when
     * there is no range (a local build), GitHub's rate limit is reached, the phone is offline or
     * GitHub doesn't know a commit. Never throws.
     */
    suspend fun changesFor(available: UpdateState.Available): UpdateChanges.Result {
        val notes = UpdateChanges.releaseNotes(available.notes)
        return if (available.latest.isStable) {
            releasesBetween(installed, BuildConfig.VERSION_NAME, available.latest, notes)
        } else {
            changesBetween(installed, available.latest, notes)
        }
    }

    /**
     * The after-update Updates sheet's list: from [from] (the build seen before this one, [fromVersion]
     * its versionName) to the installed build, with this build's bundled notes as the fallback. A
     * stable release installed: the release notes of the stable releases since [from]; otherwise the
     * pull requests and commits. No range means the previous build isn't known (an install from
     * before its versionName was kept).
     */
    suspend fun changesSinceLastSeen(from: UpdateVersion.BuildId, fromVersion: String?, notes: List<String>): UpdateChanges.Result =
        if (installed.isStable) {
            releasesBetween(from, fromVersion, installed, notes)
        } else {
            changesBetween(from, installed, notes, UpdateChanges.Why.NO_PREVIOUS)
        }

    /**
     * [fetch] run in the updater's own scope, waited for at most [UpdateChanges.SHEET_WAIT_MS]; null
     * when it takes longer. It carries on in the background and caches its answer, so opening the
     * sheet again is instant. (A blocking request isn't cancelled by a timeout, so waiting on it
     * directly would hold the tap until the connection timed out.)
     */
    suspend fun <T : Any> withinSheetWait(fetch: suspend () -> T?): T? {
        val job = scope.async { fetch() }
        return withTimeoutOrNull(UpdateChanges.SHEET_WAIT_MS) { job.await() }
    }

    /**
     * [changesFor], fetched before the Updates sheet opens (About › Updates › Download and install
     * shows "Checking what's new…" meanwhile): at most [UpdateChanges.SHEET_WAIT_MS], then the
     * offered release's notes ([UpdateChanges.Why.SLOW]). Instant when the answer is cached.
     */
    suspend fun changesForSheet(available: UpdateState.Available): UpdateChanges.Result =
        withinSheetWait { changesFor(available) }
            ?: UpdateChanges.Result.Fallback(UpdateChanges.Why.SLOW, UpdateChanges.releaseNotes(available.notes))

    /** [changesSinceLastSeen] for the after-update sheet, fetched before it opens in the same way. */
    suspend fun changesSinceLastSeenForSheet(from: UpdateVersion.BuildId, fromVersion: String?, notes: List<String>): UpdateChanges.Result =
        withinSheetWait { changesSinceLastSeen(from, fromVersion, notes) }
            ?: UpdateChanges.Result.Fallback(UpdateChanges.Why.SLOW, notes)

    /** The last releases answer (the stable releases listed, newest first), kept for this process. */
    @Volatile private var releasesMemory: List<UpdateReleaseNotes.Release>? = null

    /**
     * The stable releases' notes between [from] and [to] (a stable release), newest first, from
     * GitHub's releases list (cached in memory, and on disk in cache/update_releases so an offline
     * sheet still has them once [to] was listed). Falls back to [notes] when GitHub can't answer.
     */
    private suspend fun releasesBetween(
        from: UpdateVersion.BuildId,
        fromVersion: String?,
        to: UpdateVersion.BuildId,
        notes: List<String>,
    ): UpdateChanges.Result = withContext(Dispatchers.IO) {
        fun pick(all: List<UpdateReleaseNotes.Release>): UpdateChanges.Result.Releases? =
            UpdateReleaseNotes.between(all, from, fromVersion, to).takeIf { it.isNotEmpty() }?.let { UpdateChanges.Result.Releases(it) }
        releasesMemory?.let { pick(it) }?.let { return@withContext it }
        val cached = File(File(context.cacheDir, "update_releases"), "releases.json")
        val fromDisk = if (cached.isFile) runCatching { UpdateReleaseNotes.parseReleases(cached.readText()) }.getOrNull() else null
        fromDisk?.let { pick(it) }?.let {
            releasesMemory = fromDisk
            return@withContext it
        }
        val now = System.currentTimeMillis()
        if (now < changesRetryAt) {
            Log.i(TAG, "releases: rate limited until $changesRetryAt, showing release notes")
            return@withContext UpdateChanges.Result.Fallback(UpdateChanges.Why.RATE_LIMITED, notes)
        }
        var code: Int? = null
        try {
            val conn = open(UpdateReleaseNotes.releasesUrl(OWNER, REPO))
            try {
                conn.setRequestProperty("Accept", "application/vnd.github+json")
                val status = conn.responseCode
                code = status
                if (status !in 200..299) {
                    if (status == 403 || status == 429) {
                        changesRetryAt = UpdateChanges.retryAt(now, conn.getHeaderField("x-ratelimit-reset"), conn.getHeaderField("retry-after"))
                    }
                    Log.w(TAG, "releases: answered HTTP $status")
                    return@withContext UpdateChanges.Result.Fallback(UpdateChanges.whyFor(status), notes)
                }
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                val all = UpdateReleaseNotes.parseReleases(text)
                releasesMemory = all
                runCatching {
                    cached.parentFile?.mkdirs()
                    cached.writeText(text)
                }
                val result = pick(all) ?: return@withContext UpdateChanges.Result.Fallback(UpdateChanges.Why.UNAVAILABLE, notes)
                Log.i(TAG, "releases: ${result.releases.joinToString { it.version }} for ${from.label} -> ${to.label}")
                result
            } finally {
                conn.disconnect()
            }
        } catch (e: IOException) {
            Log.w(TAG, "releases: ${e.javaClass.simpleName}: ${e.message}")
            UpdateChanges.Result.Fallback(UpdateChanges.whyFor(code), notes)
        } catch (e: Exception) {
            Log.w(TAG, "releases: ${e.javaClass.simpleName}: ${e.message}")
            UpdateChanges.Result.Fallback(UpdateChanges.Why.UNAVAILABLE, notes)
        }
    }

    /** The commits [from] ... [to] (see [changesFor]); [noRange] is the reason shown when there is no range. */
    private suspend fun changesBetween(
        from: UpdateVersion.BuildId,
        to: UpdateVersion.BuildId,
        notes: List<String>,
        noRange: UpdateChanges.Why = UpdateChanges.Why.NO_RANGE,
    ): UpdateChanges.Result = withContext(Dispatchers.IO) {
        val range = UpdateChanges.range(from, to)
            ?: return@withContext UpdateChanges.Result.Fallback(noRange, notes)
        val key = range.cacheKey
        synchronized(changesMemory) { changesMemory[key] }?.let { return@withContext it }
        val dir = File(context.cacheDir, "update_changes")
        val cached = File(dir, "$key.json")
        if (cached.isFile) {
            runCatching { UpdateChanges.parseCompare(cached.readText()) }.getOrNull()?.takeIf { it.commits.isNotEmpty() || it.versionOnly }?.let {
                synchronized(changesMemory) { changesMemory[key] = it }
                return@withContext it
            }
        }
        val now = System.currentTimeMillis()
        if (now < changesRetryAt) {
            Log.i(TAG, "changes: rate limited until $changesRetryAt, showing release notes")
            return@withContext UpdateChanges.Result.Fallback(UpdateChanges.Why.RATE_LIMITED, notes)
        }
        var code: Int? = null
        try {
            val conn = open(UpdateChanges.compareUrl(OWNER, REPO, range))
            try {
                conn.setRequestProperty("Accept", "application/vnd.github+json")
                val status = conn.responseCode
                code = status
                if (status !in 200..299) {
                    if (status == 403 || status == 429) {
                        changesRetryAt = UpdateChanges.retryAt(now, conn.getHeaderField("x-ratelimit-reset"), conn.getHeaderField("retry-after"))
                    }
                    Log.w(TAG, "changes: compare ${range.base}...${range.head} answered HTTP $status")
                    return@withContext UpdateChanges.Result.Fallback(UpdateChanges.whyFor(status), notes)
                }
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                val result = UpdateChanges.parseCompare(text)
                if (result.commits.isEmpty() && !result.versionOnly) {
                    return@withContext UpdateChanges.Result.Fallback(UpdateChanges.Why.UNAVAILABLE, notes)
                }
                runCatching {
                    dir.mkdirs()
                    dir.listFiles()?.forEach { it.delete() }
                    cached.writeText(text)
                }
                synchronized(changesMemory) { changesMemory[key] = result }
                Log.i(TAG, "changes: ${result.commits.size} of ${result.total} commits ${range.base}...${range.head}")
                result
            } finally {
                conn.disconnect()
            }
        } catch (e: IOException) {
            Log.w(TAG, "changes: ${e.javaClass.simpleName}: ${e.message}")
            UpdateChanges.Result.Fallback(UpdateChanges.whyFor(code), notes)
        } catch (e: Exception) {
            Log.w(TAG, "changes: ${e.javaClass.simpleName}: ${e.message}")
            UpdateChanges.Result.Fallback(UpdateChanges.Why.UNAVAILABLE, notes)
        }
    }

    /** Settings' Update channel: saves the choice, drops what the old channel found and checks again. */
    fun setChannel(channel: UpdateVersion.Channel) {
        if (UpdatePrefs.channel(context) == channel) return
        UpdatePrefs.setChannel(context, channel)
        scope.launch {
            mutex.withLock {
                when (val s = _state.value) {
                    is UpdateState.Downloading -> Unit // finishes; the install still refuses a downgrade
                    is UpdateState.ReadyToInstall -> {
                        s.file.delete()
                        _state.value = UpdateState.Idle
                    }
                    else -> _state.value = UpdateState.Idle
                }
            }
            runCheck()
        }
    }

    /** Settings' "Download and install", and the update notification: check if needed, download, install. */
    fun downloadAndInstall() {
        scope.launch {
            when (val s = _state.value) {
                is UpdateState.ReadyToInstall -> install(s.file)
                is UpdateState.Downloading -> installWhenReady = true
                else -> {
                    val available = s as? UpdateState.Available ?: runCheck() as? UpdateState.Available
                    if (available == null) {
                        Log.i(TAG, "download+install: nothing newer")
                        return@launch
                    }
                    installWhenReady = true
                    download(available)
                }
            }
        }
    }

    private suspend fun download(available: UpdateState.Available) {
        _state.value = UpdateState.Downloading(available.latest, 0f)
        val file = try {
            downloadApk(available) { p -> _state.value = UpdateState.Downloading(available.latest, p) }
        } catch (e: Exception) {
            Log.w(TAG, "download failed: ${e.javaClass.simpleName}: ${e.message}")
            installWhenReady = false
            _state.value = UpdateState.Failed("download failed")
            return
        }
        val problem = verify(file)
        if (problem != null) {
            Log.e(TAG, "refusing the download: $problem")
            file.delete()
            installWhenReady = false
            _state.value = UpdateState.Failed(problem)
            return
        }
        Log.i(TAG, "downloaded and verified ${available.assetName}")
        _state.value = UpdateState.ReadyToInstall(available.latest, file)
        if (installWhenReady) {
            installWhenReady = false
            install(file)
        }
    }

    private fun downloadApk(available: UpdateState.Available, onProgress: (Float) -> Unit): File {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, "update.apk")
        val digest = MessageDigest.getInstance("SHA-256")
        val conn = open(available.url)
        try {
            if (conn.responseCode !in 200..299) throw IOException("HTTP ${conn.responseCode}")
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: available.size
            conn.inputStream.use { input ->
                file.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    var lastReported = -1
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        digest.update(buf, 0, n)
                        done += n
                        if (total > 0) {
                            val pct = (done * 100 / total).toInt()
                            if (pct != lastReported) {
                                lastReported = pct
                                onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                            }
                        }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
        val hex = digest.digest().joinToString("") { "%02x".format(it) }
        if (available.sha256 != null && !hex.equals(available.sha256, ignoreCase = true)) {
            file.delete()
            throw IOException("SHA-256 mismatch (expected ${available.sha256}, got $hex)")
        }
        return file
    }

    /**
     * Null when [file] is an APK of this app that the system will accept as an in-place update; else
     * why not. Accepted: signed by the pinned release certificate, or its v3 rotation lineage
     * (signingCertificateHistory) contains this install's CURRENT signer, i.e. the key this install
     * is signed with handed over to the APK's key. A certificate this install merely used in the past
     * is not enough: retired keys lost rollback, so the system would refuse such an APK anyway.
     */
    private fun verify(file: File): String? {
        val pm = context.packageManager
        val info: PackageInfo = archiveInfo(pm, file) ?: return "not a readable APK"
        if (info.packageName != context.packageName) return "APK is for ${info.packageName}"
        if (!UpdateVersion.installAllowed(info.longVersionCode, installed)) {
            return "build ${info.longVersionCode} is not newer than the installed build"
        }
        val signing = info.signingInfo ?: return "APK is not signed"
        val signers = signing.apkContentsSigners
        if (signers.isNullOrEmpty()) return "APK is not signed"
        val current = signers.map { sha256(it) }
        // Current signer last; null for multiple signers (no rotation then)
        val history = (if (signing.hasMultipleSigners()) null else signing.signingCertificateHistory)
            ?.map { sha256(it) } ?: current
        val mine = installedSigners(pm)
        val ok = current.all { it == RELEASE_CERT_SHA256 } ||
            (mine.isNotEmpty() && mine.all { it in history })
        return if (ok) null else "signed with a different key"
    }

    private fun sha256(sig: Signature): String =
        MessageDigest.getInstance("SHA-256").digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }

    /** SHA-256 of the certificate(s) this install is currently signed with (empty if unreadable). */
    @Suppress("DEPRECATION")
    private fun installedSigners(pm: PackageManager): List<String> = runCatching {
        val own = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()),
            )
        } else {
            pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        }
        own.signingInfo?.apkContentsSigners?.map { sha256(it) }.orEmpty()
    }.getOrDefault(emptyList())

    @Suppress("DEPRECATION")
    private fun archiveInfo(pm: PackageManager, file: File): PackageInfo? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(
                file.path,
                PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()),
            )
        } else {
            pm.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNING_CERTIFICATES)
        }
    }.getOrNull()

    /** Hands a verified APK to a PackageInstaller session; asks for "Install unknown apps" first if needed. */
    fun install(file: File) {
        try {
            if (!file.exists()) {
                _state.value = UpdateState.Idle
                return
            }
            val pm = context.packageManager
            if (!pm.canRequestPackageInstalls()) {
                Log.i(TAG, "install: asking for Install unknown apps")
                waitingForPermission = file
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                return
            }
            waitingForPermission = null
            val installer = pm.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(context.packageName)
                setSize(file.length())
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            val id = installer.createSession(params)
            installer.openSession(id).use { session ->
                session.openWrite("update.apk", 0, file.length()).use { out ->
                    file.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                val status = Intent(context, UpdateInstallReceiver::class.java).setPackage(context.packageName)
                val pending = PendingIntent.getBroadcast(
                    context,
                    id,
                    status,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                )
                Log.i(TAG, "install: committing session $id")
                session.commit(pending.intentSender)
            }
        } catch (e: Exception) {
            Log.w(TAG, "install failed: ${e.javaClass.simpleName}: ${e.message}")
            _state.value = UpdateState.Failed("install failed")
        }
    }

    /** Settings came back to the front: finish an install that waited for the permission. */
    fun onResumed() {
        val file = waitingForPermission ?: return
        if (context.packageManager.canRequestPackageInstalls()) scope.launch { install(file) }
    }

    /** From [UpdateInstallReceiver]: the installer failed or was cancelled; the download stays for a retry. */
    fun onInstallFailed(message: String?) {
        Log.w(TAG, "installer: ${message ?: "failed"}")
        val s = _state.value
        if (s !is UpdateState.ReadyToInstall) _state.value = UpdateState.Failed(message ?: "install failed")
    }

    private fun httpGetText(url: String): String {
        val conn = open(url)
        try {
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            val code = conn.responseCode
            if (code !in 200..299) throw HttpStatusException(code)
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "EnhancedGlance/${BuildConfig.VERSION_NAME}")
        }

    companion object {
        const val TAG = "GlanceUpdate"
        const val OWNER = "dawnofwar911"
        const val REPO = "enhanced-glance"
        const val TAG_NAME = "glance-nightly"
        const val RELEASE_API = "https://api.github.com/repos/$OWNER/$REPO/releases/tags/$TAG_NAME"
        /** GitHub's latest release that is neither a draft nor a pre-release (the Stable channel). */
        const val STABLE_API = "https://api.github.com/repos/$OWNER/$REPO/releases/latest"
        const val RELEASE_PAGE = "https://github.com/$OWNER/$REPO/releases/tag/$TAG_NAME"

        /**
         * SHA-256 of the release signing certificate (glance-release-2, signing/README.md), accepted even
         * before an install has rotated to it.
         */
        const val RELEASE_CERT_SHA256 = "1d3ee5878424f6c7d0fd7292b7da20a054e0f94e9b7e28ef9c71805fce38da40"

        @Volatile private var instance: AppUpdater? = null

        fun get(context: Context): AppUpdater = instance ?: synchronized(this) {
            instance ?: AppUpdater(context.applicationContext).also { instance = it }
        }
    }
}

/** GitHub answered with an HTTP error status (404: no such release). */
class HttpStatusException(val code: Int) : IOException("HTTP $code")
