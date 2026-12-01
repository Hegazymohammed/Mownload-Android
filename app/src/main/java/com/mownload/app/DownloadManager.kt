package com.mownload.app

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log
import com.mownload.app.diag.EventLog
import com.mownload.app.diag.Privacy
import androidx.core.content.ContextCompat
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

enum class TaskState { QUEUED, RUNNING, PROCESSING, PAUSED, DONE, FAILED, CANCELLED }

/** [skipJs] = read YouTube without its JavaScript player (no slow QuickJS challenge). */
data class Attempt(val useInfo: Boolean, val fast: Boolean, val skipJs: Boolean = true)

/** Order of download attempts, fastest first (pure + unit-tested). */
fun downloadAttempts(canReuseInfo: Boolean, fastMode: Boolean): List<Attempt> = buildList {
    if (canReuseInfo) add(Attempt(useInfo = true, fast = fastMode))
    add(Attempt(useInfo = false, fast = fastMode))
    if (fastMode) add(Attempt(useInfo = false, fast = false))
    // last resort: solve YouTube's JavaScript challenge (slow with QuickJS on phones, but the most compatible)
    add(Attempt(useInfo = false, fast = false, skipJs = false))
}

data class Task(
    val id: String,
    val url: String,
    val title: String,
    val quality: String,
    val subFolder: String,     // e.g. playlist name ("" = straight into Download/Mownload)
    val prefix: String,        // e.g. "01 - " for playlists
    val seq: Long,
    val state: TaskState = TaskState.QUEUED,
    val progress: Float = 0f,  // 0..100
    val speed: String = "",
    val size: String = "",
    val eta: Long = -1,
    val message: String = "",
    val resultUri: String? = null,
    val userPaused: Boolean = false,
    val subMode: String = "off",   // "off" | "file" | "embed"
    val subLangs: String = "en",
    val infoJson: String? = null,  // saved info from the link lookup (lets the download start immediately)
    val infoTime: Long = 0,
) {
    val isActive get() = state == TaskState.RUNNING || state == TaskState.PROCESSING
    val isFinished get() = state == TaskState.DONE || state == TaskState.FAILED || state == TaskState.CANCELLED
}

/**
 * Ordered download queue: runs [atOnce] downloads at the same time (default 2), in the order they were added.
 * Pause = stop the yt-dlp process but keep the partial file; resume re-runs it and yt-dlp continues.
 * The list is saved to disk, so unfinished downloads continue after the app (or phone) restarts.
 */
object DownloadManager {
    private lateinit var appContext: Context
    private val _tasks = MutableStateFlow<List<Task>>(emptyList())
    val tasks: StateFlow<List<Task>> = _tasks
    // touched from several download threads at once -> thread-safe maps
    private val jobs = java.util.concurrent.ConcurrentHashMap<String, Job>()
    private val stopReason = java.util.concurrent.ConcurrentHashMap<String, TaskState>()   // why a process was killed (PAUSED / CANCELLED)
    private var seq = 0L
    private val lock = Any()

    var atOnce: Int
        get() = prefs.getInt("at_once", 2)
        set(v) { prefs.edit().putInt("at_once", v.coerceIn(1, 5)).apply(); pump() }

    private val prefs by lazy { appContext.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    private val stateFile by lazy { File(appContext.filesDir, "downloads.json") }
    private fun workDir(id: String) = File(appContext.cacheDir, "work/$id").apply { mkdirs() }

    private fun s(id: Int) = appContext.getString(id)

    /** true on Wi-Fi / unmetered networks; downloads wait for it when "Wi-Fi only" is on */
    private val _unmetered = MutableStateFlow(true)
    val unmetered: StateFlow<Boolean> = _unmetered

    fun init(context: Context) {
        appContext = context.applicationContext
        restore()
        val cm = appContext.getSystemService(ConnectivityManager::class.java)
        _unmetered.value = !cm.isActiveNetworkMetered
        cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                val free = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                if (free != _unmetered.value) { _unmetered.value = free; if (free) pump() }
            }
            override fun onLost(network: Network) { _unmetered.value = !cm.isActiveNetworkMetered }
        })
    }

    /** Wi-Fi only is on and we're on mobile data -> queued downloads wait */
    val waitingForWifi get() = Settings.wifiOnly && !_unmetered.value

    /** Night downloads is on and it's outside the chosen hours -> queued downloads wait */
    val waitingForNight get() = Settings.nightOnly &&
        !NightWindow.isInside(NightWindow.minuteOfDay(System.currentTimeMillis()), Settings.nightFrom, Settings.nightTo)

    // ------------------------------------------------------------------ public actions

    fun enqueue(items: List<Triple<String, String, String>>, quality: String, subFolder: String,
                subMode: String = "off", subLangs: String = "en", infoJson: String? = null, infoTime: Long = 0) {
        // items = (url, title, prefix)
        val new = items.map { (url, title, prefix) ->
            Task(UUID.randomUUID().toString(), url, title, quality, subFolder, prefix, ++seq,
                subMode = subMode, subLangs = subLangs,
                infoJson = if (items.size == 1) infoJson else null, infoTime = infoTime)
        }
        _tasks.update { new.reversed() + it }   // newest on top, batch keeps its own order when sorted by seq
        save(); pump()
    }

    fun pause(id: String) {
        val t = find(id) ?: return
        when (t.state) {
            TaskState.QUEUED -> set(id) { it.copy(state = TaskState.PAUSED, userPaused = true) }
            TaskState.RUNNING -> {
                set(id) { it.copy(userPaused = true, message = s(R.string.st_pausing)) }
                stopProcess(id, TaskState.PAUSED)
            }
            else -> {}
        }
        save()
    }

    fun resume(id: String) {
        val t = find(id) ?: return
        if (t.state == TaskState.PAUSED || t.state == TaskState.FAILED) {
            set(id) { it.copy(state = TaskState.QUEUED, userPaused = false, message = "") }
            save(); pump()
        }
    }

    fun cancel(id: String) {
        val t = find(id) ?: return
        if (t.isActive) stopProcess(id, TaskState.CANCELLED)
        else if (!t.isFinished) {
            set(id) { it.copy(state = TaskState.CANCELLED, message = s(R.string.st_cancelled)) }
            workDir(id).deleteRecursively()
        }
        save()
    }

    fun remove(id: String) {
        _tasks.update { list -> list.filterNot { it.id == id } }
        save()
    }

    fun pauseAll() = _tasks.value.filter { it.state == TaskState.QUEUED || it.state == TaskState.RUNNING }
        .forEach { pause(it.id) }

    fun resumeAll() = _tasks.value.filter { it.state == TaskState.PAUSED }.sortedBy { it.seq }.forEach { resume(it.id) }

    fun clearFinished() {
        _tasks.update { list -> list.filterNot { it.isFinished } }
        save()
    }

    // ------------------------------------------------------------------ queue

    /** Start waiting downloads, oldest first, while fewer than [atOnce] are running. */
    fun pump() {
        if (!MownloadApp.engineReady.isCompleted) return
        if (waitingForWifi) return   // they start automatically when Wi-Fi connects
        if (waitingForNight) {       // night downloads: wake up when the window opens
            if (_tasks.value.any { it.state == TaskState.QUEUED })
                ScheduleReceiver.arm(appContext, NightWindow.nextStart(System.currentTimeMillis(), Settings.nightFrom))
            return
        }
        synchronized(lock) {
            val running = _tasks.value.count { it.isActive }
            val free = atOnce - running
            if (free <= 0) return
            _tasks.value.filter { it.state == TaskState.QUEUED }.sortedBy { it.seq }.take(free).forEach { start(it) }
        }
        ensureService()
    }

    private fun start(task: Task) {
        set(task.id) { it.copy(state = TaskState.RUNNING, message = s(R.string.st_starting)) }
        jobs[task.id] = MownloadApp.appScope.launch(Dispatchers.IO) {
            val dir = workDir(task.id)
            val host = Privacy.host(task.url)
            val started = System.currentTimeMillis()
            EventLog.log("download-start", "$host • ${task.quality}" + (if (Settings.fastMode) " • fast" else ""))
            try {
                val callback: (Float, Long, String) -> Unit = { progress, eta, line ->
                    if (Engine.isPostProcessing(line)) {
                        set(task.id) { it.copy(state = TaskState.PROCESSING, progress = 100f, message = s(R.string.st_processing)) }
                    } else if (progress >= 0 &&
                        progressThrottle.shouldEmit(task.id, System.currentTimeMillis(), force = progress >= 100f)) {
                        set(task.id) {
                            if (it.state != TaskState.RUNNING) it else it.copy(
                                progress = progress, eta = eta, message = "",
                                speed = Engine.parseSpeed(line) ?: it.speed, size = Engine.parseSize(line) ?: it.size)
                        }
                    }
                }
                // Try the fastest way first, then safer ones:
                //  1. saved info file (no second website lookup) 2. read the link again 3. normal (non-aria2c) mode
                val reuse = Engine.canReuseInfo(task.infoJson, task.infoTime) && File(task.infoJson!!).exists()
                val attempts = downloadAttempts(reuse, Settings.fastMode)
                for ((i, attempt) in attempts.withIndex()) {
                    try {
                        YoutubeDL.getInstance().execute(
                            Engine.buildRequest(task.url, task.quality, dir, task.prefix, task.subMode, task.subLangs,
                                fast = attempt.fast, infoJson = if (attempt.useInfo) task.infoJson else null,
                                skipJs = attempt.skipJs),
                            task.id, callback)
                        break
                    } catch (e: YoutubeDL.CanceledException) {
                        throw e
                    } catch (e: Exception) {
                        if (i == attempts.lastIndex || stopReason.containsKey(task.id)) throw e
                        Log.w(MownloadApp.TAG, "attempt ${i + 1} failed, trying a safer way: ${e.message}")
                        EventLog.log("download-retry", "$host • attempt ${i + 1}/${attempts.size} " + attempt +
                            " • " + (e.message?.lineSequence()?.lastOrNull { it.isNotBlank() }?.take(160) ?: ""))
                        set(task.id) { it.copy(message = s(R.string.st_retrying)) }
                    }
                }
                set(task.id) { it.copy(state = TaskState.PROCESSING, progress = 100f, message = s(R.string.st_saving)) }
                val files = Storage.publish(appContext, dir, task.subFolder)
                dir.deleteRecursively()
                val main = files.firstOrNull()
                main?.let {
                    History.add(HistoryItem(task.id, task.title, it.name, it.uri.toString(), it.size, task.quality,
                        it.folder, task.url, System.currentTimeMillis()))
                }
                set(task.id) { it.copy(state = TaskState.DONE, message = s(R.string.st_done), resultUri = main?.uri?.toString()) }
                EventLog.log("download-done", "$host • ${task.quality} • " + ((main?.size ?: 0) / 1_048_576) + " MB",
                    System.currentTimeMillis() - started)
            } catch (e: Throwable) {
                when (stopReason.remove(task.id)) {
                    TaskState.PAUSED -> set(task.id) { it.copy(state = TaskState.PAUSED, message = "") }
                    TaskState.CANCELLED -> {
                        dir.deleteRecursively()
                        set(task.id) { it.copy(state = TaskState.CANCELLED, message = s(R.string.st_cancelled)) }
                    }
                    else -> {
                        Log.w(MownloadApp.TAG, "download failed", e)
                        EventLog.log("download-failed", "$host • ${task.quality} • " +
                            (e.message?.lineSequence()?.lastOrNull { it.isNotBlank() }?.take(200) ?: e.javaClass.simpleName),
                            System.currentTimeMillis() - started)
                        set(task.id) { it.copy(state = TaskState.FAILED, message = Engine.friendlyError(e.message ?: e.toString())) }
                    }
                }
            } finally {
                jobs.remove(task.id)
                progressThrottle.forget(task.id)
                save()
                pump()
            }
        }
    }

    private fun stopProcess(id: String, reason: TaskState) {
        stopReason[id] = reason
        if (!YoutubeDL.getInstance().destroyProcessById(id)) {
            // process not started yet: the job will notice the state on its own
            jobs[id]?.cancel()
        }
    }

    private fun ensureService() {
        if (_tasks.value.any { it.isActive || it.state == TaskState.QUEUED }) {
            try {
                ContextCompat.startForegroundService(appContext, Intent(appContext, DownloadService::class.java))
            } catch (e: Exception) {
                Log.w(MownloadApp.TAG, "could not start service: ${e.message}")
            }
        }
    }

    // ------------------------------------------------------------------ state helpers + persistence

    private fun find(id: String) = _tasks.value.firstOrNull { it.id == id }
    private fun set(id: String, f: (Task) -> Task) = _tasks.update { list -> list.map { if (it.id == id) f(it) else it } }

    /** Fix #4: at most 2 progress updates per second per download (finish always passes). */
    private val progressThrottle = ProgressThrottle(500)

    /** Fix #5: the queue file is written at most once a second, not on every change. */
    private val saver by lazy { DebouncedSaver(MownloadApp.appScope, 1000) { writeNow() } }
    private fun save() = saver.request()

    /** Writes pending changes right away (called when the app goes to the background). */
    fun flush() = saver.flush()

    private fun writeNow() {
        try {
            val arr = JSONArray()
            _tasks.value.take(300).forEach { t ->
                arr.put(JSONObject().apply {
                    put("id", t.id); put("url", t.url); put("title", t.title); put("quality", t.quality)
                    put("sub", t.subFolder); put("prefix", t.prefix); put("seq", t.seq)
                    put("state", t.state.name); put("progress", t.progress.toDouble())
                    put("message", t.message); put("uri", t.resultUri ?: ""); put("userPaused", t.userPaused)
                    put("subMode", t.subMode); put("subLangs", t.subLangs)
                    put("infoJson", t.infoJson ?: ""); put("infoTime", t.infoTime)
                })
            }
            val tmp = File(stateFile.parentFile, "downloads.tmp")
            tmp.writeText(arr.toString())
            tmp.renameTo(stateFile)
        } catch (e: Exception) {
            Log.w(MownloadApp.TAG, "save failed: ${e.message}")
        }
    }

    private fun restore() {
        try {
            if (!stateFile.exists()) return
            val arr = JSONArray(stateFile.readText())
            val list = (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                var state = TaskState.valueOf(o.getString("state"))
                val userPaused = o.optBoolean("userPaused")
                // stopped because the app closed -> continue automatically; paused by the user -> stay paused
                if (state == TaskState.RUNNING || state == TaskState.PROCESSING) state = TaskState.QUEUED
                if (state == TaskState.PAUSED && !userPaused) state = TaskState.QUEUED
                Task(o.getString("id"), o.getString("url"), o.getString("title"), o.getString("quality"),
                    o.optString("sub"), o.optString("prefix"), o.getLong("seq"), state,
                    o.optDouble("progress", 0.0).toFloat(), message = o.optString("message"),
                    resultUri = o.optString("uri").ifEmpty { null }, userPaused = userPaused,
                    subMode = o.optString("subMode", "off"), subLangs = o.optString("subLangs", "en"),
                    infoJson = o.optString("infoJson").ifEmpty { null }, infoTime = o.optLong("infoTime"))
            }
            seq = list.maxOfOrNull { it.seq } ?: 0
            _tasks.value = list
        } catch (e: Exception) {
            Log.w(MownloadApp.TAG, "restore failed: ${e.message}")
        }
    }
}
