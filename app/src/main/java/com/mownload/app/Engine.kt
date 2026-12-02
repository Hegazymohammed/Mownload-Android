package com.mownload.app

import com.mownload.app.diag.EventLog
import com.mownload.app.diag.Privacy
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.Locale

val QUALITY_CHOICES = listOf("Best", "2160p (4K)", "1440p", "1080p", "720p", "480p", "360p", "Audio only (MP3)")

data class Entry(val url: String, val title: String, val duration: Double?, val index: Int)

data class MediaInfo(
    val kind: String,          // "video" or "playlist"
    val title: String,
    val uploader: String,
    val thumbnail: String?,
    val duration: Double?,
    val heights: List<Int>,
    val entries: List<Entry>,
    val url: String,
    val site: String,
    val subLangs: List<String> = emptyList(),   // languages with real (uploaded) subtitles
    val autoSubs: Boolean = false,              // auto-generated captions exist
    val sizes: Map<String, Long> = emptyMap(),  // quality choice -> estimated download size in bytes
    val infoJson: String? = null,               // saved yt-dlp info file: the download reuses it (no second lookup)
    val fetchedAt: Long = 0,
)

/** Thin wrapper around yt-dlp (same logic as the desktop app's engine.py). */
object Engine {
    lateinit var appContext: android.content.Context
    private fun str(id: Int) = appContext.getString(id)

    // ------------------------------------------------------------ speed: remember recent links

    /** Recently read links stay ready for 10 minutes, so opening the same video again is instant. */
    const val CACHE_MS = 10 * 60_000L
    /** A saved info file is reused for the download for 2 hours (YouTube's stream links expire later than that). */
    const val INFO_JSON_MS = 2 * 60 * 60_000L

    private val cache = LinkedHashMap<String, MediaInfo>()

    fun cached(url: String, now: Long = System.currentTimeMillis()): MediaInfo? = synchronized(cache) {
        cache[url]?.takeIf { now - it.fetchedAt < CACHE_MS }
    }

    fun remember(url: String, info: MediaInfo) = synchronized(cache) {
        cache.remove(url); cache[url] = info
        while (cache.size > 30) cache.remove(cache.keys.first())   // keep the 30 most recent
    }

    /** May the download reuse the saved info instead of reading the link again? */
    fun canReuseInfo(infoJson: String?, fetchedAt: Long, now: Long = System.currentTimeMillis()) =
        infoJson != null && now - fetchedAt in 0 until INFO_JSON_MS

    /** YouTube video id from any YouTube link (watch, youtu.be, shorts, embed), or null. */
    fun youtubeId(url: String): String? =
        Regex("(?:youtube\\.com/(?:watch\\?(?:.*&)?v=|shorts/|embed/|live/)|youtu\\.be/)([A-Za-z0-9_-]{11})").find(url)?.groupValues?.get(1)

    /** Instant thumbnail for YouTube links, shown while the details are still loading. */
    fun quickThumbnail(url: String): String? = youtubeId(url)?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }

    private val inFlight = mutableMapOf<String, kotlinx.coroutines.Deferred<MediaInfo>>()

    /**
     * Reads a link (instantly if it was read in the last 10 minutes). If the same link is already being read
     * (e.g. the browser prefetch is still running when you tap Download), this waits for that lookup
     * instead of starting a second one.
     */
    suspend fun fetchInfo(url: String, useCache: Boolean = true): MediaInfo {
        if (useCache) cached(url)?.let { EventLog.log("read", Privacy.host(url) + " • from memory", 0); return it }
        val job = synchronized(inFlight) {
            inFlight.getOrPut(url) {
                MownloadApp.appScope.async(Dispatchers.IO) {
                    try { fetchInfoNow(url).also { remember(url, it) } }
                    finally { synchronized(inFlight) { inFlight.remove(url) } }
                }
            }
        }
        return job.await()
    }

    /**
     * Speed: YouTube without its JavaScript player. The Android engine can only solve YouTube's JS challenge with
     * QuickJS, which takes from tens of seconds to minutes on a phone. Skipping the JS player still lists every
     * quality (up to 4K) and the downloads are not throttled (measured: faster overall).
     */
    const val FAST_YOUTUBE_ARGS = "youtube:player_skip=js"

    fun isYoutubeLink(url: String): Boolean {
        val h = try { java.net.URI(url.trim()).host.orEmpty().lowercase() } catch (_: Exception) { "" }
        return h == "youtu.be" || h == "youtube.com" || h.endsWith(".youtube.com")
    }

    /** Reads a link: a single video (with its qualities) or a playlist (fast "flat" listing). */
    private suspend fun fetchInfoNow(url: String, skipJs: Boolean = true): MediaInfo = withContext(Dispatchers.IO) {
        MownloadApp.engineReady.await()
        val cfg = RemoteConfigStore.current.value
        val fastYoutube = skipJs && cfg.youtubeSkipJs && isYoutubeLink(url)
        val req = YoutubeDLRequest(url).apply {
            addOption("--flat-playlist")
            addOption("-J")
            addOption("--no-warnings")
            if (fastYoutube) addOption("--extractor-args", cfg.youtubeExtractorArgs)
            cfg.extraArgs.forEach { (opt, v) -> if (v == null) addOption(opt) else addOption(opt, v) }
            addOption("--")   // security fix #15: everything after this is a link, never an option
        }
        val host = Privacy.host(url)
        val started = System.currentTimeMillis()
        val out = try {
            YoutubeDL.getInstance().execute(req).out
        } catch (e: Exception) {
            EventLog.log("read-failed", "$host • " + (if (fastYoutube) "fast" else "full") + " • " +
                (e.message?.lineSequence()?.lastOrNull { it.isNotBlank() }?.take(160) ?: ""), System.currentTimeMillis() - started)
            // rare: the fast way failed for this video -> read it the slow, fully compatible way
            if (fastYoutube) return@withContext fetchInfoNow(url, skipJs = false)
            throw RuntimeException(friendlyError(e.message ?: e.toString()))
        }
        val tookMs = System.currentTimeMillis() - started
        if (fastYoutube && needsFullRead(out)) {
            EventLog.log("read-retry", "$host • fast read had no video formats", tookMs)
            return@withContext fetchInfoNow(url, skipJs = false)
        }
        EventLog.log("read", "$host • " + (if (fastYoutube) "fast" else "full"), tookMs)
        val j = JSONObject(out)
        val site = siteName(j.optString("extractor_key", j.optString("ie_key", "")))

        if (j.optString("_type") == "playlist" || j.has("entries")) {
            val isYoutube = j.optString("extractor_key").contains("youtube", ignoreCase = true)
            val arr = j.optJSONArray("entries")
            val entries = mutableListOf<Entry>()
            if (arr != null) for (i in 0 until arr.length()) {
                val e = arr.optJSONObject(i) ?: continue
                val title = e.optString("title", "")
                if (title == "[Private video]" || title == "[Deleted video]") continue
                var link = e.optString("webpage_url", "").ifEmpty { e.optString("url", "") }
                if (link.isNotEmpty() && !link.startsWith("http")) {
                    if (!isYoutube) continue
                    link = "https://www.youtube.com/watch?v=$link"
                }
                if (link.isEmpty()) continue
                entries += Entry(link, title.ifEmpty { "Video ${i + 1}" },
                    e.optDouble("duration").takeIf { !it.isNaN() }, i + 1)
            }
            if (entries.size == 1 && entries[0].url != url) return@withContext fetchInfo(entries[0].url)
            if (entries.isEmpty()) throw RuntimeException(str(R.string.err_no_videos))
            val thumb = bestThumb(j) ?: arr?.let { a ->
                (0 until a.length()).asSequence().mapNotNull { a.optJSONObject(it)?.let(::bestThumb) }.firstOrNull()
            }
            return@withContext MediaInfo("playlist", j.optString("title", "Playlist"),
                j.optString("uploader", j.optString("channel", "")), thumb, null, emptyList(), entries, url, site,
                fetchedAt = System.currentTimeMillis())
        }

        val heights = mutableSetOf<Int>()
        j.optJSONArray("formats")?.let { f ->
            for (i in 0 until f.length()) {
                val fo = f.optJSONObject(i) ?: continue
                val h = fo.optInt("height", 0)
                if (h > 0 && fo.optString("vcodec") != "none") heights += h
            }
        }
        val subs = j.optJSONObject("subtitles")?.keys()?.asSequence()?.filter { it != "live_chat" }?.toList().orEmpty()
        val auto = (j.optJSONObject("automatic_captions")?.length() ?: 0) > 0
        val duration = j.optDouble("duration").takeIf { !it.isNaN() }
        val base = MediaInfo("video", j.optString("title", url), j.optString("uploader", j.optString("channel", "")),
            bestThumb(j), duration, heights.sortedDescending(),
            emptyList(), j.optString("webpage_url", url), site, subs.sorted(), auto)
        // save the full details so the download can start without asking the website again
        val infoFile = try {
            File(appContext.cacheDir, "info").apply { mkdirs() }
                .resolve(Integer.toHexString(url.hashCode()) + "_" + System.currentTimeMillis() + ".json")
                .apply { writeText(out) }.absolutePath
        } catch (e: Exception) { null }
        base.copy(sizes = estimateSizes(j, base, duration), infoJson = infoFile, fetchedAt = System.currentTimeMillis())
    }

    /** A single video that came back with no video qualities must be read again with the JS player (unit-tested). */
    internal fun needsFullRead(json: String): Boolean = try {
        val j = JSONObject(json)
        if (j.optString("_type") == "playlist" || j.has("entries")) false
        else {
            val f = j.optJSONArray("formats")
            f == null || (0 until f.length()).none { f.optJSONObject(it)?.optString("vcodec", "none").let { v -> v != null && v != "none" } }
        }
    } catch (_: Exception) { false }

    /** Deletes saved info files older than [INFO_JSON_MS] (they can't be reused any more). */
    fun cleanOldInfoFiles(now: Long = System.currentTimeMillis()) {
        File(appContext.cacheDir, "info").listFiles()?.filter { now - it.lastModified() > INFO_JSON_MS }?.forEach { it.delete() }
    }

    /**
     * Estimated download size for each quality choice, using the same preferences as the download itself:
     * best video up to that height (H.264 preferred) + best audio (M4A preferred). MP3 = 192 kbps x duration.
     */
    internal fun estimateSizes(j: JSONObject, info: MediaInfo, duration: Double?): Map<String, Long> {
        data class F(val h: Int, val v: Boolean, val a: Boolean, val vcodec: String, val ext: String, val size: Long?, val tbr: Double)
        val arr = j.optJSONArray("formats") ?: return emptyMap()
        val fs = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val vc = o.optString("vcodec", "none"); val ac = o.optString("acodec", "none")
            val tbr = o.optDouble("tbr").takeIf { !it.isNaN() } ?: 0.0
            val size = o.optLong("filesize", 0).takeIf { it > 0 } ?: o.optLong("filesize_approx", 0).takeIf { it > 0 }
                ?: if (tbr > 0 && duration != null) (tbr * 1000 / 8 * duration).toLong() else null
            F(o.optInt("height", 0), vc != "none" && vc.isNotEmpty(), ac != "none" && ac.isNotEmpty(), vc, o.optString("ext"), size, tbr)
        }.filter { it.size != null && it.size > 0 }
        val audio = fs.filter { it.a && !it.v }.sortedWith(compareBy<F>({ it.ext != "m4a" }, { -it.tbr })).firstOrNull()
        fun videoFor(maxH: Int?): Long? {
            val vids = fs.filter { it.v && it.h > 0 && (maxH == null || it.h <= maxH) }
            val top = vids.maxOfOrNull { it.h } ?: return null
            val v = vids.filter { it.h == top }.sortedWith(compareBy<F>({ !it.vcodec.startsWith("avc") }, { -it.tbr })).first()
            return v.size!! + (if (v.a) 0 else audio?.size ?: 0)
        }
        val out = mutableMapOf<String, Long>()
        for (q in qualityChoices(info)) {
            val h = Regex("^(\\d+)p").find(q)?.groupValues?.get(1)?.toInt()
            when {
                q.startsWith("Audio") -> duration?.let { out[q] = (192_000 / 8 * it).toLong() }
                q == "Best" -> videoFor(null)?.let { out[q] = it }
                h != null -> videoFor(h)?.let { out[q] = it }
            }
        }
        return out
    }

    private fun bestThumb(j: JSONObject): String? {
        j.optString("thumbnail", "").takeIf { it.isNotEmpty() }?.let { return it }
        val t = j.optJSONArray("thumbnails") ?: return null
        return if (t.length() > 0) t.optJSONObject(t.length() - 1)?.optString("url") else null
    }

    private fun siteName(key: String): String =
        if (key.isEmpty() || key.equals("generic", true)) "Website" else key.replace(Regex("(Tab|Playlist|IE)$"), "")

    /** Quality options that make sense for this video (like the desktop app). */
    fun qualityChoices(info: MediaInfo): List<String> {
        if (info.kind == "playlist" || info.heights.isEmpty()) return QUALITY_CHOICES
        val max = info.heights.max()
        val list = QUALITY_CHOICES.filter { q ->
            val h = Regex("^(\\d+)p").find(q)?.groupValues?.get(1)?.toInt() ?: return@filter true
            h <= max
        }.toMutableList()
        if (list.size == 2) list.add(1, "${max}p")
        return list
    }

    /**
     * Builds the yt-dlp command for one download into its own work folder.
     * [subMode] = "off" | "file" (separate .srt) | "embed" (inside the video), [subLangs] = e.g. "ar,en"
     */
    fun buildRequest(url: String, quality: String, workDir: File, prefix: String,
                     subMode: String = "off", subLangs: String = "en", fast: Boolean = true,
                     infoJson: String? = null, skipJs: Boolean = true): YoutubeDLRequest {
        // speed: with a saved info file yt-dlp skips reading the website again and starts downloading at once
        val req = if (infoJson != null) YoutubeDLRequest(emptyList<String>()).apply { addOption("--load-info-json", infoJson) }
                  else YoutubeDLRequest(url)
        val cfg = RemoteConfigStore.current.value
        if (skipJs && cfg.youtubeSkipJs && isYoutubeLink(url)) req.addOption("--extractor-args", cfg.youtubeExtractorArgs)
        cfg.extraArgs.forEach { (opt, v) -> if (v == null) req.addOption(opt) else req.addOption(opt, v) }
        req.addOption("-o", File(workDir, "$prefix%(title).150B.%(ext)s").absolutePath)
        req.addOption("--no-playlist")
        req.addOption("--no-mtime")
        req.addOption("--newline")
        req.addOption("--retries", 10)
        req.addOption("--fragment-retries", 10)
        req.addOption("--concurrent-fragments", 8)
        if (fast) {
            // aria2c: yt-dlp runs it with 16 connections per file -> much faster on most servers.
            // --summary-interval=1 makes it print progress every second (read by the progress bar)
            req.addOption("--downloader", "libaria2c.so")
            req.addOption("--external-downloader-args", "aria2c:\"--summary-interval=1\"")
        } else {
            req.addOption("--http-chunk-size", "10M")   // avoids YouTube's per-connection throttling
        }
        if (subMode != "off" && !quality.startsWith("Audio")) {
            val langs = subLangs.split(',', ' ', ';').map { it.trim() }.filter { it.isNotEmpty() }
                .joinToString(",") { if (it.contains('*')) it else "$it.*" }   // "en" also matches en-US, en-GB...
            req.addOption("--write-subs")
            req.addOption("--write-auto-subs")
            req.addOption("--sub-langs", langs.ifEmpty { "en.*" })
            req.addOption("--convert-subs", "srt")
            if (subMode == "embed") req.addOption("--embed-subs")
        }
        if (quality.startsWith("Audio")) {
            req.addOption("-f", "ba/b")
            req.addOption("-x")
            req.addOption("--audio-format", "mp3")
            req.addOption("--audio-quality", "192K")
            req.addOption("--embed-metadata")
            req.addOption("--embed-thumbnail")             // cover art for the Music tab / lock screen
            req.addOption("--convert-thumbnails", "jpg")
        } else {
            req.addOption("-f", "bv*+ba/b")
            req.addOption("--merge-output-format", "mp4")
            val h = Regex("^(\\d+)p").find(quality)?.groupValues?.get(1)
            req.addOption("-S", if (h != null) "res:$h,vcodec:h264,acodec:aac" else "res,fps,vcodec:h264,acodec:aac")
        }
        req.addOption("--")   // security fix #15: the link that follows can never be read as an option
        return req
    }

    /**
     * Security fix #7: links that point at this phone or the home network (router, NAS, cameras…).
     * Another app sharing such a link must not make Mownload contact those devices. Pure + unit-tested.
     */
    fun isLocalNetworkLink(url: String): Boolean {
        val host = try { java.net.URI(url.trim()).host?.lowercase()?.trim('[', ']') } catch (_: Exception) { null } ?: return false
        if (host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local") || host.endsWith(".lan") ||
            host.endsWith(".home") || host.endsWith(".internal") || !host.contains('.') && !host.contains(':')) return true
        val v4 = host.split('.').mapNotNull { it.toIntOrNull() }
        if (v4.size == 4 && host.count { it == '.' } == 3) {
            val (a, b) = v4
            return a == 0 || a == 10 || a == 127 || (a == 169 && b == 254) || (a == 172 && b in 16..31) ||
                (a == 192 && b == 168) || (a == 100 && b in 64..127)
        }
        if (host.contains(':')) {   // IPv6
            return host == "::1" || host == "::" || host.startsWith("fe80") || host.startsWith("fc") || host.startsWith("fd")
        }
        return false
    }

    // native:  "[download]  12.3% of ~ 45.00MiB at 3.21MiB/s ETA 00:12"
    // aria2c:  "[#2089b0 40MiB/150MiB(26%) CN:16 DL:13MiB ETA:8s]"
    private val speedRe = Regex("at\\s+([\\d.]+\\s*[KMG]i?B/s)")
    private val sizeRe = Regex("of\\s+~?\\s*([\\d.]+\\s*[KMG]i?B)")
    private val aSpeedRe = Regex("DL:([\\d.]+[KMG]?i?B)")
    private val aSizeRe = Regex("/([\\d.]+[KMG]i?B)\\(")

    fun parseSpeed(line: String): String? = (speedRe.find(line)?.groupValues?.get(1)
        ?: aSpeedRe.find(line)?.groupValues?.get(1)?.let { "$it/s" })?.replace("iB", "B")
    fun parseSize(line: String): String? = (sizeRe.find(line) ?: aSizeRe.find(line))?.groupValues?.get(1)?.replace("iB", "B")
    fun isPostProcessing(line: String) =
        line.startsWith("[Merger]") || line.startsWith("[ExtractAudio]") || line.startsWith("[VideoConvertor]") ||
            line.startsWith("[Metadata]") || line.startsWith("[FixupM3u8]")

    fun friendlyError(raw: String): String {
        val text = raw.lines().lastOrNull { it.contains("ERROR") }?.substringAfter("ERROR:")?.trim()
            ?: raw.lines().firstOrNull { it.isNotBlank() } ?: raw
        val low = text.lowercase(Locale.ROOT)
        return when {
            "unsupported url" in low -> str(R.string.err_unsupported)
            listOf("timed out", "unable to resolve", "network is unreachable", "failed to resolve", "connection")
                .any { it in low } -> str(R.string.err_network)
            "not found" in low || "404" in low -> str(R.string.err_not_found)
            "drm" in low -> str(R.string.err_drm)
            Regex("\\b(login|logged-in|sign in|private|age[- ]restricted)\\b").containsMatchIn(low) -> str(R.string.err_login)
            else -> text.take(200)
        }
    }
}

fun fmtTime(sec: Double?): String {
    if (sec == null || sec < 0) return "--:--"
    val s = sec.toLong()
    val h = s / 3600
    val m = (s % 3600) / 60
    val r = s % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, r) else String.format(Locale.US, "%d:%02d", m, r)
}
