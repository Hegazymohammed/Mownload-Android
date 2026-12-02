package com.mownload.app

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.webkit.MimeTypeMap
import androidx.documentfile.provider.DocumentFile
import java.io.File

data class Published(val uri: Uri, val name: String, val size: Long, val folder: String)

/**
 * Moves finished files from the app's work folder to where the user wants them:
 *  - the folder picked in Settings (any folder or SD card, via the Storage Access Framework), or
 *  - the phone's public Download/Mownload folder (default).
 */
object Storage {
    private val junk = listOf(".part", ".ytdl", ".temp", ".tmp")

    /** Returns the published files, main media file first (videos/audio before subtitles). */
    fun publish(context: Context, workDir: File, subFolder: String): List<Published> {
        val files = workDir.listFiles()?.filter { f -> f.isFile && junk.none { f.name.endsWith(it) } }.orEmpty()
            .sortedWith(compareBy({ it.extension.lowercase() in listOf("srt", "vtt", "ass") }, { -it.length() }))
        val tree = Settings.saveTreeUri
        if (tree != null) {
            try {
                return files.map { publishToTree(context, Uri.parse(tree), it, subFolder) }
            } catch (e: Exception) {
                // permission lost or card removed -> fall back to Download/Mownload
                Log.w(MownloadApp.TAG, "custom folder failed, using Downloads: ${e.message}")
            }
        }
        return files.map { publishToDownloads(context, it, subFolder) }
    }

    /** "clip.mp4" -> "clip (1).mp4", "clip (2).mp4"… until [exists] says the name is free. Pure + unit-tested. */
    fun uniqueName(name: String, exists: (String) -> Boolean): String {
        if (!exists(name)) return name
        val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
        val base = name.substring(0, dot); val ext = name.substring(dot)
        var i = 1
        while (exists("$base ($i)$ext")) i++
        return "$base ($i)$ext"
    }

    private fun publishToTree(context: Context, treeUri: Uri, f: File, subFolder: String): Published {
        var dir = DocumentFile.fromTreeUri(context, treeUri) ?: error("Folder not available")
        if (subFolder.isNotBlank()) {
            dir = dir.findFile(subFolder)?.takeIf { it.isDirectory } ?: dir.createDirectory(subFolder)
                ?: error("Can't create folder $subFolder")
        }
        // security fix #11: never delete a file that's already there (it may be the user's own) — use "name (1).mp4"
        val target = dir
        val name = uniqueName(f.name) { target.findFile(it) != null }
        val doc = dir.createFile(mimeOf(f), name) ?: error("Can't create $name")
        context.contentResolver.openOutputStream(doc.uri)!!.use { out -> f.inputStream().use { it.copyTo(out, 1 shl 16) } }
        val size = f.length(); f.delete()
        val label = (Settings.saveFolderLabel) + if (subFolder.isNotBlank()) "/$subFolder" else ""
        return Published(doc.uri, doc.name ?: f.name, size, label)
    }

    private fun publishToDownloads(context: Context, f: File, subFolder: String): Published {
        val relPath = Environment.DIRECTORY_DOWNLOADS + "/Mownload" + (if (subFolder.isNotBlank()) "/$subFolder" else "")
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, f.name)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeOf(f))
            put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Couldn't save ${f.name} to Downloads")
        resolver.openOutputStream(uri)!!.use { out -> f.inputStream().use { it.copyTo(out, 1 shl 16) } }
        resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        val size = f.length(); f.delete()
        return Published(uri, f.name, size, relPath)
    }

    fun mimeOf(f: File): String = when (val ext = f.extension.lowercase()) {
        "srt" -> "application/x-subrip"
        "vtt" -> "text/vtt"
        else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: when (ext) {
            "mp4", "mkv", "webm" -> "video/$ext"
            "mp3", "m4a", "opus" -> "audio/mpeg"
            else -> "application/octet-stream"
        }
    }
}
