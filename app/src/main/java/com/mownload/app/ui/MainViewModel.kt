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
import kotlinx.coroutines.launch

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var tab by mutableStateOf(0)   // 0 Browse, 1 Download, 2 History, 3 Settings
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

    fun search() {
        val u = url.trim().let { if (it.isNotEmpty() && !it.startsWith("http")) "https://$it" else it }
        if (u.isEmpty() || loading) return
        prefs.edit().putString("last_url", u).apply()
        loading = true; error = null; info = null
        viewModelScope.launch {
            try {
                val i = Engine.fetchInfo(u)
                info = i
                val choices = Engine.qualityChoices(i)
                if (quality !in choices) quality = choices.first()
                folderName = safeName(i.title)
                selected.clear(); selected.addAll(i.entries.map { it.index })
            } catch (e: Exception) {
                error = e.message ?: "Something went wrong"
            } finally {
                loading = false
            }
        }
    }

    fun toggle(index: Int) { if (index in selected) selected.remove(index) else selected.add(index) }
    fun selectAll(all: Boolean) { selected.clear(); if (all) info?.let { i -> selected.addAll(i.entries.map { it.index }) } }

    /** Returns a short message for a snackbar. */
    fun download(): String {
        val i = info ?: return ""
        prefs.edit().putString("quality", quality).putBoolean("playlist_folder", makeFolder).apply()
        com.mownload.app.Settings.setSubtitles(subMode, subLangs)   // remember as the default
        val sm = if (quality.startsWith("Audio")) "off" else subMode
        return if (i.kind == "video") {
            DownloadManager.enqueue(listOf(Triple(i.url, i.title, "")), quality, "", sm, subLangs)
            "Added to downloads"
        } else {
            val chosen = i.entries.filter { it.index in selected }
            if (chosen.isEmpty()) return "Select at least one video"
            val width = maxOf(2, i.entries.size.toString().length)
            DownloadManager.enqueue(
                chosen.map { Triple(it.url, it.title, it.index.toString().padStart(width, '0') + " - ") },
                quality, if (makeFolder) safeName(folderName.ifBlank { i.title }) else "", sm, subLangs)
            "${chosen.size} videos added - ${DownloadManager.atOnce} at a time"
        }
    }

    companion object {
        fun safeName(s: String) = s.replace(Regex("[<>:\"/\\\\|?*\\x00-\\x1f]"), "_").trim(' ', '.').take(120)
            .ifEmpty { "Untitled" }
    }
}
