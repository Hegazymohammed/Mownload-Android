package com.mownload.app

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class UpdateInfo(val version: String, val notes: String, val apkUrl: String, val sizeBytes: Long)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val info: UpdateInfo) : UpdateState
    data class Failed(val info: UpdateInfo?, val message: String) : UpdateState
}

/**
 * Update checks against GitHub Releases (Mownload isn't on Google Play).
 * The APK is downloaded by the phone's browser and installed by Android's own installer, so Mownload
 * doesn't need the "install other apps" permission (a common antivirus red flag).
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
            if (!isNewer(tag, currentVersion(context))) {
                _state.value = if (quiet) UpdateState.Idle else UpdateState.UpToDate
                return@withContext
            }
            val assets = json.getJSONArray("assets")
            val apks = (0 until assets.length()).map { assets.getJSONObject(it) }
                .filter { it.getString("name").endsWith(".apk") }
            val name = pickApk(apks.map { it.getString("name") }, Build.SUPPORTED_ABIS.toList())
                ?: throw IllegalStateException("No APK in release $tag")
            val pick = apks.first { it.getString("name") == name }
            _state.value = UpdateState.Available(UpdateInfo(tag, json.optString("body"),
                pick.getString("browser_download_url"), pick.optLong("size")))
        } catch (e: Exception) {
            Log.w(MownloadApp.TAG, "update check failed: ${e.message}")
            _state.value = if (quiet) UpdateState.Idle else UpdateState.Failed(null, e.message ?: "")
        }
    }

    /**
     * Security fix #12: only Mownload's own GitHub download links are ever opened (https, GitHub hosts,
     * this repository) — a tampered update answer can't send the user to another site. Pure + unit-tested.
     */
    fun isTrustedDownload(url: String): Boolean {
        val u = try { java.net.URI(url) } catch (_: Exception) { return false }
        if (u.scheme != "https") return false
        return when (u.host?.lowercase()) {
            "github.com" -> u.path.orEmpty().startsWith("/Hegazymohammed/Mownload-Android/releases/download/")
            "objects.githubusercontent.com", "release-assets.githubusercontent.com" -> true
            else -> false
        }
    }

    /** Opens the APK link in the browser; Android shows its installer when the download finishes. */
    fun openDownload(context: Context, info: UpdateInfo) {
        if (!isTrustedDownload(info.apkUrl)) {
            _state.value = UpdateState.Failed(info, "untrusted download link")
            return
        }
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(info.apkUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            _state.value = UpdateState.Failed(info, e.message ?: "")
        }
    }

    fun dismiss() {
        (state.value as? UpdateState.Available)?.let { dismissedVersion = it.info.version }
        _state.value = UpdateState.Idle
    }

    fun currentVersion(context: Context): String =
        try { context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0" } catch (_: Exception) { "0" }

    /** The APK built for this phone's CPU (first supported ABI wins), else the first APK. Pure + unit-tested. */
    fun pickApk(names: List<String>, supportedAbis: List<String>): String? =
        supportedAbis.firstNotNullOfOrNull { abi -> names.firstOrNull { it.contains(abi) } } ?: names.firstOrNull()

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
