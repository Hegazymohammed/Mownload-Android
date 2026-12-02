package com.mownload.app

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.security.crypto.EncryptedFile
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.util.UUID

/** [encrypted] = stored with AES-256 (all new items; older ones are converted automatically). */
data class VaultItem(val id: String, val title: String, val fileName: String, val sizeBytes: Long, val time: Long,
                     val encrypted: Boolean = false) {
    fun file(dir: File) = File(dir, id + "_" + fileName + if (encrypted) ".enc" else "")
}

/**
 * Private vault: files live in the app's private storage, ENCRYPTED with a key held by the phone's secure
 * hardware (Android Keystore), so they can't be read even if the files are copied off the phone (security fix #5).
 * Opening it needs the phone's fingerprint / face / screen lock (see VaultScreen).
 */
object Vault {
    private lateinit var appContext: Context
    private lateinit var dir: File
    private lateinit var index: File
    private val _items = MutableStateFlow<List<VaultItem>>(emptyList())
    val items: StateFlow<List<VaultItem>> = _items

    /** true after a successful fingerprint/PIN unlock; locks again when the app goes to the background */
    private val _unlocked = MutableStateFlow(false)
    val unlocked: StateFlow<Boolean> = _unlocked
    fun setUnlocked(v: Boolean) {
        _unlocked.value = v
        if (!v && !com.mownload.app.player.Playback.now.value.isPrivate) clearPlayCache()
    }

    private val masterKey by lazy {
        MasterKey.Builder(appContext).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
    }

    private fun encryptedFile(f: File): EncryptedFile =
        EncryptedFile.Builder(appContext, f, masterKey, EncryptedFile.FileEncryptionScheme.AES256_GCM_HKDF_4KB).build()

    private fun open(item: VaultItem): InputStream =
        if (item.encrypted) encryptedFile(item.file(dir)).openFileInput() else item.file(dir).inputStream()

    private fun playDir() = File(appContext.cacheDir, "vault-play")

    fun init(context: Context) {
        appContext = context.applicationContext
        dir = File(context.filesDir, "vault").apply { mkdirs() }
        index = File(dir, "index.json")
        _items.value = parse(if (index.exists()) index.readText() else "[]")
        clearPlayCache()
        // older, unencrypted items are encrypted in the background
        if (_items.value.any { !it.encrypted }) MownloadApp.appScope.launch(Dispatchers.IO) { encryptOldItems() }
    }

    private fun encryptOldItems() {
        for (item in _items.value.filter { !it.encrypted }) {
            try {
                val enc = item.copy(encrypted = true)
                item.file(dir).inputStream().use { input ->
                    encryptedFile(enc.file(dir)).openFileOutput().use { input.copyTo(it, 1 shl 16) }
                }
                item.file(dir).delete()
                _items.update { list -> list.map { if (it.id == item.id) enc else it } }
                save()
            } catch (e: Exception) {
                Log.w(MownloadApp.TAG, "vault encryption failed for one item: ${e.javaClass.simpleName}")
            }
        }
    }

    /**
     * Copies a downloaded file into the vault (encrypted), then deletes the public copy.
     * If the public copy can't be deleted, everything is rolled back, so a "moved" file is never still public.
     */
    suspend fun moveIn(context: Context, h: HistoryItem): Boolean = withContext(Dispatchers.IO) {
        val item = VaultItem(UUID.randomUUID().toString().take(8), h.title, h.fileName.ifEmpty { "file" }, h.sizeBytes,
            System.currentTimeMillis(), encrypted = true)
        try {
            context.contentResolver.openInputStream(Uri.parse(h.uri))!!.use { input ->
                encryptedFile(item.file(dir)).openFileOutput().use { input.copyTo(it, 1 shl 16) }
            }
            if (!History.deleteFile(context, h)) {          // public copy still there -> undo
                item.file(dir).delete()
                History.add(h)                                // deleteFile removed the entry; put it back
                return@withContext false
            }
            _items.update { listOf(item) + it }
            save()
            true
        } catch (e: Exception) {
            Log.w(MownloadApp.TAG, "vault move-in failed: ${e.javaClass.simpleName}")
            item.file(dir).delete()
            false
        }
    }

    /** Decrypts to a private temporary file for playing; it's deleted when the vault locks or the app restarts. */
    suspend fun fileForPlayback(item: VaultItem): File = withContext(Dispatchers.IO) {
        if (!item.encrypted) return@withContext item.file(dir)
        val out = File(playDir().apply { mkdirs() }, item.id + "." + item.fileName.substringAfterLast('.', "bin"))
        if (!out.exists()) open(item).use { input -> out.outputStream().use { input.copyTo(it, 1 shl 16) } }
        out
    }

    fun clearPlayCache() { if (::appContext.isInitialized) playDir().deleteRecursively() }

    /** Moves a file back to Download/Mownload (visible again). */
    suspend fun moveOut(context: Context, item: VaultItem): Boolean = withContext(Dispatchers.IO) {
        try {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, item.fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, Storage.mimeOf(File(item.fileName)))
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Mownload")
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)!!
            context.contentResolver.openOutputStream(uri)!!.use { out -> open(item).use { it.copyTo(out, 1 shl 16) } }
            History.add(HistoryItem(item.id, item.title, item.fileName, uri.toString(), item.sizeBytes, "",
                Environment.DIRECTORY_DOWNLOADS + "/Mownload", "", System.currentTimeMillis()))
            delete(item)
            true
        } catch (e: Exception) {
            Log.w(MownloadApp.TAG, "vault move-out failed: ${e.javaClass.simpleName}")
            false
        }
    }

    fun delete(item: VaultItem) {
        item.file(dir).delete()
        File(playDir(), item.id + "." + item.fileName.substringAfterLast('.', "bin")).delete()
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
                .put("size", v.sizeBytes).put("time", v.time).put("enc", v.encrypted))
        }
    }.toString()

    fun parse(json: String): List<VaultItem> = try {
        val arr = JSONArray(json)
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            VaultItem(o.getString("id"), o.getString("title"), o.getString("file"), o.optLong("size"), o.optLong("time"),
                o.optBoolean("enc", false))
        }
    } catch (e: Exception) { emptyList() }
}
