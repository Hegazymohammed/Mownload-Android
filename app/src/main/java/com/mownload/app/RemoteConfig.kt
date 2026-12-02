package com.mownload.app

import android.content.Context
import com.mownload.app.diag.EventLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Settings Mownload reads from GitHub (config.json in the repo), so yt-dlp behaviour can be changed within hours
 * when YouTube changes — without a new APK. Every value has a safe built-in default used when offline.
 */
data class RemoteConfig(
    val youtubeSkipJs: Boolean = true,
    val youtubeExtractorArgs: String = Engine.FAST_YOUTUBE_ARGS,
    val extraArgs: List<Pair<String, String?>> = emptyList(),   // extra yt-dlp options, allow-listed
    val fastModeDefault: Boolean = true,
    val minVersion: String = "0",                               // older apps are asked to update
    val noticeId: String = "",
    val noticeEn: String = "",
    val noticeAr: String = "",
) {
    fun notice(lang: String) = if (lang == "ar" && noticeAr.isNotBlank()) noticeAr else noticeEn
}

/** Parsing + validation (pure, unit-tested). */
object RemoteConfigParser {
    /**
     * Only these yt-dlp options may come from the internet. Anything that could run commands, write files elsewhere
     * or read other files (--exec, -o, --config-location, --plugin-dirs, --batch-file, --cookies, --netrc-cmd…)
     * is refused, so a hacked or mistyped config.json can't harm the phone.
     */
    val ALLOWED_OPTIONS = setOf(
        "--extractor-args", "--retries", "--fragment-retries", "--extractor-retries", "--concurrent-fragments",
        "--http-chunk-size", "--throttled-rate", "--socket-timeout", "--sleep-requests", "--sleep-interval",
        "--max-sleep-interval", "--force-ipv4", "--force-ipv6", "--geo-bypass",
        // NOT "--no-check-certificates": it would switch off HTTPS checks and allow man-in-the-middle attacks
    )

    private fun safeValue(v: String?) = v == null || (v.length <= 300 && v.none { it == '\n' || it == '\r' || it == '\u0000' })

    fun parse(json: String, defaults: RemoteConfig = RemoteConfig()): RemoteConfig {
        val o = JSONObject(json)   // throws on broken JSON -> caller keeps the previous config
        val extra = mutableListOf<Pair<String, String?>>()
        o.optJSONArray("extra_args")?.let { a ->
            for (i in 0 until a.length()) {
                val e = a.optJSONObject(i) ?: continue
                val opt = e.optString("opt").trim()
                val value = if (e.has("value") && !e.isNull("value")) e.optString("value") else null
                if (opt in ALLOWED_OPTIONS && safeValue(value)) extra += opt to value
            }
        }
        val ytArgs = o.optString("youtube_extractor_args", defaults.youtubeExtractorArgs)
            .takeIf { it.startsWith("youtube:") && safeValue(it) } ?: defaults.youtubeExtractorArgs
        val minVersion = o.optString("min_version", defaults.minVersion).takeIf { Regex("^\\d+(\\.\\d+){0,3}$").matches(it) }
            ?: defaults.minVersion
        val notice = o.optJSONObject("notice")
        return RemoteConfig(
            youtubeSkipJs = o.optBoolean("youtube_skip_js", defaults.youtubeSkipJs),
            youtubeExtractorArgs = ytArgs,
            extraArgs = extra,
            fastModeDefault = o.optBoolean("fast_mode_default", defaults.fastModeDefault),
            minVersion = minVersion,
            noticeId = notice?.optString("id").orEmpty().take(40),
            noticeEn = notice?.optString("en").orEmpty().take(300),
            noticeAr = notice?.optString("ar").orEmpty().take(300),
        )
    }
}

object RemoteConfigStore {
    const val URL_CONFIG = "https://raw.githubusercontent.com/Hegazymohammed/Mownload-Android/main/config.json"
    private const val REFRESH_MS = 6L * 3600 * 1000

    private val _current = MutableStateFlow(RemoteConfig())
    /** Always usable: built-in defaults until a config has been loaded. */
    val current: StateFlow<RemoteConfig> = _current

    private var cache: File? = null

    /** Loads the last downloaded config (instant, works offline). */
    fun init(context: Context) {
        cache = File(context.filesDir, "remote_config.json")
        cache?.takeIf { it.exists() }?.let { f ->
            try { _current.value = RemoteConfigParser.parse(f.readText()) } catch (_: Exception) {}
        }
    }

    /** Downloads config.json from GitHub if the cached one is older than 6 hours (or [force]). */
    suspend fun refresh(force: Boolean = false) = withContext(Dispatchers.IO) {
        val f = cache ?: return@withContext
        if (!force && f.exists() && System.currentTimeMillis() - f.lastModified() < REFRESH_MS) return@withContext
        try {
            val text = EventLog.timed("config", "download config.json") {
                (URL(URL_CONFIG).openConnection() as HttpURLConnection).run {
                    connectTimeout = 10_000; readTimeout = 10_000
                    setRequestProperty("User-Agent", "Mownload-Android")
                    inputStream.bufferedReader().use { it.readText() }
                }
            }
            val cfg = RemoteConfigParser.parse(text)   // validate before saving
            f.writeText(text)
            _current.value = cfg
        } catch (_: Exception) {
            // offline or broken file: keep the previous config (already logged by timed())
        }
    }
}
