package com.mownload.app.diag

import android.content.Context
import android.os.Build
import android.util.Log
import com.mownload.app.MownloadApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One thing that happened: a link read, a download step, an app start… [ms] = how long it took (-1 = n/a). */
data class DiagEvent(val time: Long, val kind: String, val detail: String, val ms: Long = -1)

/** Keeps the last [max] events, oldest dropped first (pure + unit-tested). */
class RingLog(private val max: Int) {
    private val items = ArrayDeque<DiagEvent>()
    @Synchronized fun add(e: DiagEvent) { items.addLast(e); while (items.size > max) items.removeFirst() }
    @Synchronized fun snapshot(): List<DiagEvent> = items.toList()
    @Synchronized fun clear() = items.clear()
    @Synchronized fun load(list: List<DiagEvent>) { items.clear(); list.takeLast(max).forEach { items.addLast(it) } }

    companion object {
        fun toJson(list: List<DiagEvent>): String = JSONArray().apply {
            list.forEach { put(JSONObject().put("t", it.time).put("k", it.kind).put("d", it.detail).put("ms", it.ms)) }
        }.toString()

        fun fromJson(json: String): List<DiagEvent> = try {
            val a = JSONArray(json)
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                DiagEvent(o.getLong("t"), o.getString("k"), o.optString("d"), o.optLong("ms", -1))
            }
        } catch (_: Exception) { emptyList() }
    }
}

/** Privacy: only the website name is ever logged, never the full link or the video title (unit-tested). */
object Privacy {
    fun host(url: String): String =
        try { java.net.URI(url.trim()).host?.lowercase()?.removePrefix("www.")?.removePrefix("m.") ?: "?" } catch (_: Exception) { "?" }

    private val urlRe = Regex("""(?i)\b(?:https?|content|file)://\S+""")
    private val ytdlpIdRe = Regex("""\[([A-Za-z0-9_:]+)] [^\s:]+:""")     // "[youtube] dQw4w9WgXcQ:" -> "[youtube] <id>:"
    private val ytIdParamRe = Regex("""(?i)\b(v=|list=)[A-Za-z0-9_-]+""")

    /**
     * Removes links (replaced by just their website) and video / playlist ids from any text that is logged or
     * reported — e.g. yt-dlp error messages and crash messages. Unit-tested.
     */
    fun scrub(text: String): String = text
        .replace(urlRe) { m -> "<" + host(m.value) + " link>" }
        .replace(ytdlpIdRe) { m -> "[" + m.groupValues[1] + "] <id>:" }
        .replace(ytIdParamRe) { m -> m.groupValues[1] + "<id>" }
}

/** App-wide diagnostics log: recent link readings and downloads with timings, saved on the phone only. */
object EventLog {
    private val ring = RingLog(300)
    private var file: File? = null
    private val _events = MutableStateFlow<List<DiagEvent>>(emptyList())
    val events: StateFlow<List<DiagEvent>> = _events

    fun init(context: Context) {
        file = File(context.filesDir, "diag/events.json").apply { parentFile?.mkdirs() }
        file?.takeIf { it.exists() }?.let { ring.load(RingLog.fromJson(it.readText())) }
        _events.value = ring.snapshot()
    }

    fun log(kind: String, detail: String, ms: Long = -1) {
        val safe = Privacy.scrub(detail)   // never keep links or video ids, even inside error messages
        ring.add(DiagEvent(System.currentTimeMillis(), kind, safe, ms))
        Log.i(MownloadApp.TAG, "[$kind] $safe" + if (ms >= 0) " (${ms} ms)" else "")
        _events.value = ring.snapshot()
        saver.request()   // fix #5: written at most every 2 s, not on every event
    }

    private val saver by lazy {
        com.mownload.app.DebouncedSaver(MownloadApp.appScope, 2000) { file?.writeText(RingLog.toJson(ring.snapshot())) }
    }
    fun flush() = saver.flush()

    fun clear() { ring.clear(); _events.value = emptyList(); try { file?.delete() } catch (_: Exception) {} }

    /** Times [block] and logs it; failures are logged too, then re-thrown. */
    inline fun <T> timed(kind: String, detail: String, block: () -> T): T {
        val start = System.currentTimeMillis()
        try {
            return block().also { log(kind, detail, System.currentTimeMillis() - start) }
        } catch (e: Throwable) {
            log("$kind-failed", "$detail • ${e.message?.lineSequence()?.firstOrNull()?.take(160)}", System.currentTimeMillis() - start)
            throw e
        }
    }
}

/** Device / app details included in reports (no personal data). */
data class DeviceInfo(val appVersion: String, val androidVersion: String, val sdk: Int, val device: String, val abi: String) {
    companion object {
        fun current(appVersion: String) = DeviceInfo(appVersion, Build.VERSION.RELEASE ?: "?", Build.VERSION.SDK_INT,
            "${Build.MANUFACTURER} ${Build.MODEL}", Build.SUPPORTED_ABIS.firstOrNull() ?: "?")
    }
}

object Reports {
    private fun fmt(t: Long) = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(t))

    fun stackTrace(e: Throwable): String = StringWriter().also { e.printStackTrace(PrintWriter(it)) }.toString()

    /** The text the user can share: device info + (crash) + the last [lastEvents] events. Pure + unit-tested. */
    fun build(title: String, device: DeviceInfo, events: List<DiagEvent>, crash: String? = null, lastEvents: Int = 60): String =
        buildString {
            appendLine("=== $title ===")
            appendLine("Mownload ${device.appVersion} • Android ${device.androidVersion} (SDK ${device.sdk}) • ${device.device} • ${device.abi}")
            if (crash != null) { appendLine(); appendLine("--- crash ---"); appendLine(Privacy.scrub(crash.trim())) }
            appendLine(); appendLine("--- recent events ---")
            if (events.isEmpty()) appendLine("(none)")
            events.takeLast(lastEvents).forEach { e ->
                append(fmt(e.time)).append("  ").append(e.kind).append("  ").append(e.detail)
                if (e.ms >= 0) append("  (").append(e.ms).append(" ms)")
                appendLine()
            }
        }
}

/**
 * Crash reporter: if the app crashes, the details are saved on the phone. On the next start Mownload asks
 * whether to send them. Nothing leaves the phone unless the user taps Send.
 */
object CrashReporter {
    private var dir: File? = null
    private val _pending = MutableStateFlow<List<File>>(emptyList())
    val pending: StateFlow<List<File>> = _pending

    fun install(context: Context, appVersion: String) {
        dir = File(context.filesDir, "diag/crashes").apply { mkdirs() }
        refresh()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val text = Reports.build("Crash in thread ${thread.name}", DeviceInfo.current(appVersion),
                    EventLog.events.value, Reports.stackTrace(error))
                File(dir, "crash_${System.currentTimeMillis()}.txt").writeText(text)
            } catch (_: Throwable) {}
            previous?.uncaughtException(thread, error)
        }
    }

    private fun refresh() { _pending.value = dir?.listFiles { f -> f.name.endsWith(".txt") }?.sortedBy { it.name }.orEmpty() }

    /** All pending crash reports as one text (newest last), max ~3 reports. */
    fun pendingText(): String = _pending.value.takeLast(3).joinToString("\n\n") { it.readText() }

    fun clearPending() { _pending.value.forEach { it.delete() }; refresh() }
}
