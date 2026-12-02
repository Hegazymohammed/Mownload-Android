package com.mownload.app

import android.content.Context
import android.util.Log
import com.yausername.youtubedl_android.YoutubeDL
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Security fix #13: the engine downloads new yt-dlp versions from GitHub and runs them.
 * After every update we check the file against yt-dlp's own published SHA2-256SUMS for that version;
 * a file that doesn't match is deleted and the copy bundled inside Mownload is restored.
 */
object YtDlpVerifier {

    /** The hash listed for [fileName] in a SHA2-256SUMS file ("<hash>  <name>" per line), or null. Pure + unit-tested. */
    fun expectedHash(sums: String, fileName: String = "yt-dlp"): String? =
        sums.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }
            .map { it.split(Regex("\\s+"), limit = 2) }
            .firstOrNull { it.size == 2 && it[1].removePrefix("*") == fileName }
            ?.get(0)?.lowercase()?.takeIf { Regex("^[0-9a-f]{64}$").matches(it) }

    fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(1 shl 16)
            while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** Only yt-dlp's own release tags (e.g. 2026.10.26 or 2026.10.26.1), so the URL can't be redirected elsewhere. */
    fun isSafeTag(tag: String) = Regex("^\\d{4}\\.\\d{2}\\.\\d{2}(\\.\\d+)?$").matches(tag)

    private fun ytdlpDir(context: Context): File? =
        listOf(context.noBackupFilesDir, context.filesDir).map { File(it, "youtubedl-android/yt-dlp") }
            .firstOrNull { File(it, "yt-dlp").exists() }

    /**
     * Returns true if the installed update is genuine (or couldn't be checked because GitHub was unreachable —
     * it's then checked again after the next update). Returns false after removing a file that did NOT match.
     */
    fun verifyInstalled(context: Context): Boolean {
        val tag = try { YoutubeDL.getInstance().version(context) } catch (_: Exception) { null } ?: return true
        if (!isSafeTag(tag)) return true
        val dir = ytdlpDir(context) ?: return true
        val sums = try {
            val c = URL("https://github.com/yt-dlp/yt-dlp/releases/download/$tag/SHA2-256SUMS").openConnection() as HttpURLConnection
            c.connectTimeout = 15000; c.readTimeout = 15000; c.instanceFollowRedirects = true
            c.inputStream.bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            Log.w(MownloadApp.TAG, "yt-dlp checksum list unavailable: ${e.javaClass.simpleName}")
            return true
        }
        val expected = expectedHash(sums) ?: return true
        val actual = sha256(File(dir, "yt-dlp"))
        if (actual == expected) return true
        Log.e(MownloadApp.TAG, "yt-dlp update failed its checksum - restoring the bundled version")
        dir.deleteRecursively()
        try { YoutubeDL.getInstance().init_ytdlp(context, dir) } catch (e: Exception) {
            Log.w(MownloadApp.TAG, "restore failed: ${e.javaClass.simpleName}")
        }
        return false
    }
}
