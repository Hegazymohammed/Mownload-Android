package com.mownload.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import android.util.Log
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class UpdateInfo(val version: String, val notes: String, val apkUrl: String, val sizeBytes: Long)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val info: UpdateInfo) : UpdateState
    data class Downloading(val info: UpdateInfo, val percent: Int) : UpdateState
    data class Failed(val info: UpdateInfo?, val message: String) : UpdateState
}

/**
 * In-app updates from GitHub Releases (Mownload isn't on Google Play).
 * Picks the APK for this phone's CPU, downloads it and opens the Android installer.
 * Updates install over the current app because they're signed with the same key.
 */
object Updater {
    private const val API = "https://api.github.com/repos/Hegazymohammed/Mownload-Android/releases/latest"
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state
    var dismissedVersion: String? = null

    suspend fun check(context: Context, quiet: Boolean = false) = withContext(Dispatchers.IO) {
        if (!quiet) _state.value = UpdateState.Checking
        try {
            val conn = (URL(API).openConnection() as HttpURLConnection).apply {
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "Mownload-Android")
                connectTimeout = 15000; readTimeout = 15000
            }
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            val tag = json.getString("tag_name").removePrefix("v")
            val current = currentVersion(context)
            if (!isNewer(tag, current)) {
                _state.value = if (quiet) UpdateState.Idle else UpdateState.UpToDate
                return@withContext
            }
            val abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a"
            val assets = json.getJSONArray("assets")
            val apks = (0 until assets.length()).map { assets.getJSONObject(it) }
                .filter { it.getString("name").endsWith(".apk") }
            val pick = apks.firstOrNull { it.getString("name").contains(abi) } ?: apks.firstOrNull()
                ?: throw IllegalStateException("No APK in release $tag")
            _state.value = UpdateState.Available(UpdateInfo(tag, json.optString("body"),
                pick.getString("browser_download_url"), pick.optLong("size")))
        } catch (e: Exception) {
            Log.w(MownloadApp.TAG, "update check failed: ${e.message}")
            _state.value = if (quiet) UpdateState.Idle else UpdateState.Failed(null, e.message ?: "")
        }
    }

    /** Downloads the APK (with progress), then opens the installer. */
    suspend fun downloadAndInstall(context: Context, info: UpdateInfo) = withContext(Dispatchers.IO) {
        if (!context.packageManager.canRequestPackageInstalls()) {
            // first time: the user must allow "install unknown apps" for Mownload
            context.startActivity(Intent(AndroidSettings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            _state.value = UpdateState.Failed(info, context.getString(R.string.allow_install))
            return@withContext
        }
        try {
            val dir = File(context.cacheDir, "update").apply { mkdirs() }
            val apk = File(dir, "Mownload-${info.version}.apk")
            val conn = (URL(info.apkUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Mownload-Android")
                connectTimeout = 20000; readTimeout = 30000
            }
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: info.sizeBytes
            var done = 0L
            var lastPct = -1
            conn.inputStream.use { input ->
                apk.outputStream().use { out ->
                    val buf = ByteArray(1 shl 16)
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        out.write(buf, 0, n); done += n
                        val pct = if (total > 0) (done * 100 / total).toInt() else 0
                        if (pct != lastPct) { lastPct = pct; _state.value = UpdateState.Downloading(info, pct) }
                    }
                }
            }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", apk)
            context.startActivity(Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
            _state.value = UpdateState.Available(info)
        } catch (e: Exception) {
            Log.w(MownloadApp.TAG, "update download failed", e)
            _state.value = UpdateState.Failed(info, e.message ?: "")
        }
    }

    fun dismiss() {
        (state.value as? UpdateState.Available)?.let { dismissedVersion = it.info.version }
        if (state.value !is UpdateState.Downloading) _state.value = UpdateState.Idle
    }

    fun currentVersion(context: Context): String =
        try { context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0" } catch (_: Exception) { "0" }

    /** "1.10.0" > "1.9.2" */
    fun isNewer(remote: String, local: String): Boolean {
        val r = remote.split('.', '-').mapNotNull { it.toIntOrNull() }
        val l = local.split('.', '-').mapNotNull { it.toIntOrNull() }
        for (i in 0 until maxOf(r.size, l.size)) {
            val a = r.getOrElse(i) { 0 }; val b = l.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return false
    }
}
