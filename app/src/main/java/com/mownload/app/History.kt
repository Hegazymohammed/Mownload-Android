package com.mownload.app

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class HistoryItem(
    val id: String,
    val title: String,
    val fileName: String,
    val uri: String,
    val sizeBytes: Long,
    val quality: String,
    val folder: String,
    val sourceUrl: String,
    val time: Long,
)

/** Every finished download (kept even after "Clear finished"), saved on the phone. */
object History {
    private lateinit var file: File
    private val _items = MutableStateFlow<List<HistoryItem>>(emptyList())
    val items: StateFlow<List<HistoryItem>> = _items

    fun init(context: Context) {
        file = File(context.filesDir, "history.json")
        load()
    }

    fun add(item: HistoryItem) {
        _items.update { listOf(item) + it.filterNot { o -> o.uri == item.uri } }
        save()
    }

    fun remove(id: String) {
        _items.update { list -> list.filterNot { it.id == id } }
        save()
    }

    fun clear() { _items.value = emptyList(); save() }

    /** Deletes the file itself (only files Mownload created) and the history entry. */
    fun deleteFile(context: Context, item: HistoryItem): Boolean {
        val uri = Uri.parse(item.uri)
        val ok = try {
            if (DocumentsContract.isDocumentUri(context, uri) && uri.authority != "media")
                DocumentsContract.deleteDocument(context.contentResolver, uri)
            else context.contentResolver.delete(uri, null, null) > 0
        } catch (e: Exception) {
            Log.w(MownloadApp.TAG, "delete failed: ${e.message}")
            false
        }
        remove(item.id)
        return ok
    }

    /** Fix #5: written at most once a second instead of on every change. */
    private val saver by lazy { DebouncedSaver(MownloadApp.appScope, 1000) { writeNow() } }
    private fun save() = saver.request()
    fun flush() = saver.flush()

    private fun writeNow() {
        try {
            val arr = JSONArray()
            _items.value.take(2000).forEach { h ->
                arr.put(JSONObject().apply {
                    put("id", h.id); put("title", h.title); put("file", h.fileName); put("uri", h.uri)
                    put("size", h.sizeBytes); put("quality", h.quality); put("folder", h.folder)
                    put("url", h.sourceUrl); put("time", h.time)
                })
            }
            val tmp = File(file.parentFile, "history.tmp")
            tmp.writeText(arr.toString()); tmp.renameTo(file)
        } catch (e: Exception) {
            Log.w(MownloadApp.TAG, "history save failed: ${e.message}")
        }
    }

    private fun load() {
        try {
            if (!file.exists()) return
            val arr = JSONArray(file.readText())
            _items.value = (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                HistoryItem(o.getString("id"), o.getString("title"), o.optString("file"), o.getString("uri"),
                    o.optLong("size"), o.optString("quality"), o.optString("folder"), o.optString("url"), o.optLong("time"))
            }
        } catch (e: Exception) {
            Log.w(MownloadApp.TAG, "history load failed: ${e.message}")
        }
    }
}
