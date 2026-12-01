package com.mownload.app

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Performance fix #4: yt-dlp / aria2c print many progress lines per second. Redrawing the whole download list for
 * each one wastes battery and stutters on cheap phones, so progress for each download is let through at most
 * once every [intervalMs]. Forced updates (finished, state change) always pass. Pure + unit-tested.
 */
class ProgressThrottle(private val intervalMs: Long = 500) {
    private val last = HashMap<String, Long>()

    @Synchronized
    fun shouldEmit(key: String, nowMs: Long, force: Boolean = false): Boolean {
        val prev = last[key]
        if (force || prev == null || nowMs - prev >= intervalMs) { last[key] = nowMs; return true }
        return false
    }

    @Synchronized fun forget(key: String) { last.remove(key) }
}

/**
 * Performance fix #5: instead of rewriting a whole JSON file on every change, changes are collected and written
 * once, [delayMs] after the first one. [flush] writes immediately (used when the app goes to the background).
 */
class DebouncedSaver(
    private val scope: CoroutineScope,
    private val delayMs: Long,
    private val dispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO,
    private val write: () -> Unit,
) {
    private val pending = AtomicBoolean(false)

    fun request() {
        if (pending.compareAndSet(false, true)) scope.launch(dispatcher) {
            delay(delayMs)
            if (pending.compareAndSet(true, false)) safeWrite()
        }
    }

    fun flush() {
        pending.set(false)
        safeWrite()
    }

    private fun safeWrite() = try { write() } catch (_: Exception) {}
}
