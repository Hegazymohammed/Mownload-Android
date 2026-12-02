package com.mownload.app.ui

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mownload.app.DownloadManager
import com.mownload.app.Engine
import com.mownload.app.MediaInfo
import com.mownload.app.R
import kotlinx.coroutines.launch

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var tab by mutableStateOf(0)   // 0 Browse, 1 Download, 2 Music, 3 History, 4 Settings
    var url by mutableStateOf(prefs.getString("last_url", "") ?: "")
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var info by mutableStateOf<MediaInfo?>(null)
        private set
    var quality by mutableStateOf(prefs.getString("quality", "Best") ?: "Best")
    var makeFolder by mutableStateOf(prefs.getBoolean("playlist_folder", true))
    var folderName by mutableStateOf("")
    var subMode by mutableStateOf(com.mownload.app.Settings.subMode)    // "off" | "file" | "embed"
    var subLangs by mutableStateOf(com.mownload.app.Settings.subLangs)
    val selected = mutableStateListOf<Int>()   // playlist entry indexes that are ticked

    /** Shown immediately while the qualities are still loading (title from the browser page, YouTube thumbnail). */
    var previewTitle by mutableStateOf<String?>(null)
        private set
    var previewThumb by mutableStateOf<String?>(null)
        private set

    /**
     * [title] = the page title when coming from the browser, so the card can appear instantly.
     * [fromOtherApp] = the link came from another app (Share) or the clipboard, not typed by the user.
     */
    fun search(title: String? = null, fromOtherApp: Boolean = false) {
        val u = url.trim().let { if (it.isNotEmpty() && !it.startsWith("http")) "https://$it" else it }
        if (u.isEmpty() || loading) return
        if (com.mownload.app.KidsMode.enabled && com.mownload.app.KidsFilter.isBlocked(u)) {
            error = getApplication<Application>().getString(R.string.kids_blocked); info = null
            return
        }
        // security fix #7: another app must not be able to make Mownload contact your router / NAS / this phone
        if (fromOtherApp && Engine.isLocalNetworkLink(u)) {
            error = getApplication<Application>().getString(R.string.blocked_local_link); info = null
            return
        }
        prefs.edit().putString("last_url", u).apply()
        error = null; info = null
        previewTitle = title?.removeSuffix(" - YouTube")?.takeIf { it.isNotBlank() }
        previewThumb = Engine.quickThumbnail(u)
        // already read in the background (browser prefetch) or in the last 10 minutes -> instant
        Engine.cached(u)?.let { show(it); return }
        loading = true
        viewModelScope.launch {
            try {
                show(Engine.fetchInfo(u))
            } catch (e: Exception) {
                error = e.message ?: getApplication<Application>().getString(R.string.err_generic)
            } finally {
                loading = false
            }
        }
    }

    private fun show(i: MediaInfo) {
        info = i
        val choices = Engine.qualityChoices(i)
        if (quality !in choices) quality = choices.first()
        folderName = safeName(i.title)
        selected.clear(); selected.addAll(i.entries.map { it.index })
    }

    private val prefetching = mutableSetOf<String>()

    /**
     * Speed: reads a video in the background as soon as it's opened in the browser,
     * so tapping ⬇ Download shows the qualities instantly. Errors are ignored (search() shows them later).
     */
    fun prefetch(link: String) {
        if (Engine.cached(link) != null || !prefetching.add(link)) return
        viewModelScope.launch {
            try { Engine.fetchInfo(link) } catch (_: Exception) { } finally { prefetching.remove(link) }
        }
    }

    fun toggle(index: Int) { if (index in selected) selected.remove(index) else selected.add(index) }
    fun selectAll(all: Boolean) { selected.clear(); if (all) info?.let { i -> selected.addAll(i.entries.map { it.index }) } }

    /** Returns a short message for a snackbar. */
    fun download(): String {
        val i = info ?: return ""
        val res = getApplication<Application>()
        prefs.edit().putString("quality", quality).putBoolean("playlist_folder", makeFolder).apply()
        com.mownload.app.Settings.setSubtitles(subMode, subLangs)   // remember as the default
        val sm = if (quality.startsWith("Audio")) "off" else subMode
        return if (i.kind == "video") {
            DownloadManager.enqueue(listOf(Triple(i.url, i.title, "")), quality, "", sm, subLangs,
                infoJson = i.infoJson, infoTime = i.fetchedAt)   // download starts without a second lookup
            res.getString(R.string.added_one)
        } else {
            val chosen = i.entries.filter { it.index in selected }
            if (chosen.isEmpty()) return res.getString(R.string.select_one)
            val width = maxOf(2, i.entries.size.toString().length)
            DownloadManager.enqueue(
                chosen.map { Triple(it.url, it.title, it.index.toString().padStart(width, '0') + " - ") },
                quality, if (makeFolder) safeName(folderName.ifBlank { i.title }) else "", sm, subLangs)
            res.getString(R.string.added_many, chosen.size, DownloadManager.atOnce)
        }
    }

    companion object {
        fun safeName(s: String) = s.replace(Regex("[<>:\"/\\\\|?*\\x00-\\x1f]"), "_").trim(' ', '.').take(120)
            .ifEmpty { "Untitled" }
    }
}
