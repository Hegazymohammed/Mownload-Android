package com.mownload.app

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class VaultItem(val id: String, val title: String, val fileName: String, val sizeBytes: Long, val time: Long) {
    fun file(dir: File) = File(dir, id + "_" + fileName)
}

/**
 * Private vault: files are moved into the app's own private storage, so the gallery and other apps can't see them.
 * Opening it needs the phone's fingerprint / face / screen lock (see VaultScreen).
 */
object Vault {
    private lateinit var dir: File
    private lateinit var index: File
    private val _items = MutableStateFlow<List<VaultItem>>(emptyList())
    val items: StateFlow<List<VaultItem>> = _items

    /** true after a successful fingerprint/PIN unlock; locks again when the app goes to the background */
    private val _unlocked = MutableStateFlow(false)
    val unlocked: StateFlow<Boolean> = _unlocked
    fun setUnlocked(v: Boolean) { _unlocked.value = v }

    fun init(context: Context) {
        dir = File(context.filesDir, "vault").apply { mkdirs() }
        index = File(dir, "index.json")
        _items.value = parse(if (index.exists()) index.readText() else "[]")
    }

    fun fileOf(item: VaultItem) = item.file(dir)

    /** Copies a downloaded file into the vault, then deletes the public copy. */
    suspend fun moveIn(context: Context, h: HistoryItem): Boolean = withContext(Dispatchers.IO) {
        val item = VaultItem(UUID.randomUUID().toString().take(8), h.title, h.fileName.ifEmpty { "file" }, h.sizeBytes,
            System.currentTimeMillis())
        try {
            context.contentResolver.openInputStream(Uri.parse(h.uri))!!.use { input ->
                item.file(dir).outputStream().use { input.copyTo(it, 1 shl 16) }
            }
            _items.update { listOf(item) + it }
            save()
            History.deleteFile(context, h)   // removes the public file + history entry
            true
        } catch (e: Exception) {
            Log.w(MownloadApp.TAG, "vault move-in failed: ${e.message}")
            item.file(dir).delete()
            false
        }
    }

    /** Moves a file back to Download/Mownload (visible again). */
    suspend fun moveOut(context: Context, item: VaultItem): Boolean = withContext(Dispatchers.IO) {
        try {
            val f = item.file(dir)
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, item.fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, Storage.mimeOf(File(item.fileName)))
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Mownload")
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)!!
            context.contentResolver.openOutputStream(uri)!!.use { out -> f.inputStream().use { it.copyTo(out, 1 shl 16) } }
            History.add(HistoryItem(item.id, item.title, item.fileName, uri.toString(), item.sizeBytes, "",
                Environment.DIRECTORY_DOWNLOADS + "/Mownload", "", System.currentTimeMillis()))
            delete(item)
            true
        } catch (e: Exception) {
            Log.w(MownloadApp.TAG, "vault move-out failed: ${e.message}")
            false
        }
    }

    fun delete(item: VaultItem) {
        item.file(dir).delete()
        _items.update { list -> list.filterNot { it.id == item.id } }
        save()
    }

    private fun save() {
        val tmp = File(dir, "index.tmp")
        tmp.writeText(serialize(_items.value)); tmp.renameTo(index)
    }

    // ---- (de)serialization: pure, unit-tested
    fun serialize(list: List<VaultItem>): String = JSONArray().apply {
        list.forEach { v ->
            put(JSONObject().put("id", v.id).put("title", v.title).put("file", v.fileName)
                .put("size", v.sizeBytes).put("time", v.time))
        }
    }.toString()

    fun parse(json: String): List<VaultItem> = try {
        val arr = JSONArray(json)
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            VaultItem(o.getString("id"), o.getString("title"), o.getString("file"), o.optLong("size"), o.optLong("time"))
        }
    } catch (e: Exception) { emptyList() }
}
