package com.mownload.app

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Keeps downloads running while the app is in the background, with a progress notification. */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var started = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!started) {
            started = true
            val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
            ServiceCompat.startForeground(this, NOTIF_ID, build(getString(R.string.notif_starting), 0, true), type)
            scope.launch {
                DownloadManager.tasks.collect { list ->   // StateFlow is conflated: slow collectors skip updates
                    val active = list.filter { it.isActive }
                    val waiting = list.count { it.state == TaskState.QUEUED }
                    if (active.isEmpty() && waiting == 0) {
                        ServiceCompat.stopForeground(this@DownloadService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                        stopSelf()
                        return@collect
                    }
                    val first = active.firstOrNull()
                    val text = getString(R.string.notif_text, active.size) +
                        (if (waiting > 0) " • " + getString(R.string.notif_waiting, waiting) else "") +
                        (if (DownloadManager.waitingForWifi) " • " + getString(R.string.waiting_wifi) else "") +
                        (first?.let { "\n${it.title}" } ?: "")
                    getSystemService(NotificationManager::class.java)
                        .notify(NOTIF_ID, build(text, first?.progress?.toInt() ?: 0, first == null))
                    delay(1000)  // at most one notification update per second
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun build(text: String, progress: Int, indeterminate: Boolean): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return NotificationCompat.Builder(this, MownloadApp.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text.lineSequence().first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setProgress(100, progress, indeterminate)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setContentIntent(open)
            .build()
    }

    override fun onDestroy() {
        scope.cancel()
        started = false
        super.onDestroy()
    }

    companion object { const val NOTIF_ID = 1 }
}
