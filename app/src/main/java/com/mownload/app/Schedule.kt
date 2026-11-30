package com.mownload.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import java.util.Calendar

/** Night downloads: queued downloads only start inside a daily time window (e.g. 01:00–06:00). Pure + unit-tested. */
object NightWindow {
    /** [from]/[to]/[now] are minutes since midnight. Handles windows that cross midnight (23:00–06:00). */
    fun isInside(now: Int, from: Int, to: Int): Boolean = when {
        from == to -> true                   // empty window = no restriction
        from < to -> now in from until to
        else -> now >= from || now < to      // crosses midnight
    }

    /** Next moment (epoch ms) the window opens, strictly after [nowMs]. */
    fun nextStart(nowMs: Long, from: Int, cal: Calendar = Calendar.getInstance()): Long {
        cal.timeInMillis = nowMs
        cal.set(Calendar.HOUR_OF_DAY, from / 60); cal.set(Calendar.MINUTE, from % 60)
        cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
        if (cal.timeInMillis <= nowMs) cal.add(Calendar.DAY_OF_YEAR, 1)
        return cal.timeInMillis
    }

    fun minuteOfDay(ms: Long, cal: Calendar = Calendar.getInstance()): Int {
        cal.timeInMillis = ms
        return cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
    }

    fun label(minutes: Int) = "%02d:%02d".format(minutes / 60, minutes % 60)
}

/** Wakes the app when the night window opens (and after a reboot) so queued downloads start. */
class ScheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        DownloadManager.pump()   // starts the queue (or re-arms the alarm if still outside the window)
    }

    companion object {
        fun arm(context: Context, atMs: Long) {
            val am = context.getSystemService(AlarmManager::class.java)
            val pi = PendingIntent.getBroadcast(context, 7, Intent(context, ScheduleReceiver::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            try {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi)
            } catch (e: SecurityException) {
                Log.w(MownloadApp.TAG, "exact alarm not allowed, using inexact: ${e.message}")
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi)
            }
        }
    }
}
