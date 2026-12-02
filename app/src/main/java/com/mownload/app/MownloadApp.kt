package com.mownload.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.util.Log
import com.mownload.app.diag.CrashReporter
import com.mownload.app.diag.EventLog
import com.yausername.aria2c.Aria2c
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class MownloadApp : Application() {

    override fun onCreate() {
        super.onCreate()
        // Observability first, so even a crash during start-up is recorded
        EventLog.init(this)
        CrashReporter.install(this, Updater.currentVersion(this))
        RemoteConfigStore.init(this)
        // Fast start: only small file reads here; the heavy engine unpacking runs in the background
        Settings.init(this)
        Settings.applyRemoteFastDefault(RemoteConfigStore.current.value.fastModeDefault)
        Engine.appContext = this
        History.init(this)
        com.mownload.app.Vault.init(this)
        KidsMode.init(this)
        DownloadManager.init(this)
        appScope.launch(Dispatchers.IO) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW))
            startEngine()
        }
        // remote config: at most every 6 hours, never blocks start-up
        appScope.launch {
            RemoteConfigStore.refresh()
            Settings.applyRemoteFastDefault(RemoteConfigStore.current.value.fastModeDefault)
        }
        // new app version? checked quietly once a day (shows a banner only if there is one)
        if (Settings.shouldCheckAppUpdate()) appScope.launch {
            Updater.check(this@MownloadApp, quiet = true)
            Settings.markAppUpdateChecked()
        }
    }

    /** Unpacks Python + yt-dlp + ffmpeg + aria2c (only slow on the very first launch), then updates yt-dlp. */
    private fun startEngine() {
        try {
            EventLog.timed("engine-start", "python + yt-dlp + ffmpeg") {
                YoutubeDL.getInstance().init(this)
                FFmpeg.getInstance().init(this)
            }
            try { Aria2c.getInstance().init(this) } catch (e: Exception) { Log.w(TAG, "aria2c unavailable: ${e.message}") }
            engineReady.complete(Unit)
            _engineStatus.value = ""
            DownloadManager.pump()
            // Speed: run yt-dlp once now so Python and its files are loaded into memory before the first search
            try {
                YoutubeDL.getInstance().execute(YoutubeDLRequest(emptyList<String>()).apply { addOption("--version") })
            } catch (e: Exception) { Log.w(TAG, "warm-up skipped: ${e.message}") }
            Engine.cleanOldInfoFiles()
        } catch (e: Exception) {
            Log.e(TAG, "engine init failed", e)
            _engineStatus.value = getString(R.string.engine_failed, e.message ?: "")
            return
        }
        // YouTube changes often: keep yt-dlp fresh, but check at most once a day
        if (Settings.shouldCheckUpdate()) {
            try {
                val status = YoutubeDL.getInstance().updateYoutubeDL(this, YoutubeDL.UpdateChannel._STABLE)
                Settings.markUpdateChecked()
                Log.i(TAG, "yt-dlp update: $status")
                // security fix #13: a freshly downloaded yt-dlp must match yt-dlp's published checksum
                if (status == YoutubeDL.UpdateStatus.DONE) YtDlpVerifier.verifyInstalled(this)
            } catch (e: Exception) {
                Log.w(TAG, "yt-dlp update skipped: ${e.message}")
            }
        }
    }

    companion object {
        const val TAG = "Mownload"
        const val CHANNEL_ID = "downloads"
        val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val engineReady = CompletableDeferred<Unit>()
        private val _engineStatus = MutableStateFlow("…")   // "" when ready
        val engineStatus: StateFlow<String> = _engineStatus
    }
}
