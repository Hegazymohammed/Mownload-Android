package com.mownload.app

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

/** App settings, saved on the phone and observable by the UI. */
object Settings {
    private lateinit var prefs: SharedPreferences

    fun init(context: Context) {
        prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        theme = prefs.getString("theme", "system") ?: "system"
        fastMode = prefs.getBoolean("fast_mode", true)
        saveTreeUri = prefs.getString("save_tree_uri", null)
        saveTreeLabel = prefs.getString("save_tree_label", null)
        subMode = prefs.getString("sub_mode", "off") ?: "off"
        subLangs = prefs.getString("sub_langs", null) ?: defaultSubLangs()
    }

    /** "system" (follow the phone), "light" or "dark" */
    var theme by mutableStateOf("system")
        private set
    fun updateTheme(v: String) { theme = v; prefs.edit().putString("theme", v).apply() }

    /** aria2c: many connections per file */
    var fastMode by mutableStateOf(true)
        private set
    fun updateFastMode(v: Boolean) { fastMode = v; prefs.edit().putBoolean("fast_mode", v).apply() }

    /** Folder picked by the user (Storage Access Framework tree URI), null = Download/Mownload */
    var saveTreeUri by mutableStateOf<String?>(null)
        private set
    var saveTreeLabel by mutableStateOf<String?>(null)
        private set
    fun setSaveFolder(uri: String?, label: String?) {
        saveTreeUri = uri; saveTreeLabel = label
        prefs.edit().putString("save_tree_uri", uri).putString("save_tree_label", label).apply()
    }
    val saveFolderLabel get() = saveTreeLabel ?: "Download/Mownload"

    /** Subtitles default: "off", "file" (separate .srt) or "embed" (inside the video) */
    var subMode by mutableStateOf("off")
        private set
    var subLangs by mutableStateOf("en")
        private set
    fun setSubtitles(mode: String, langs: String) {
        subMode = mode; subLangs = langs.ifBlank { defaultSubLangs() }
        prefs.edit().putString("sub_mode", mode).putString("sub_langs", subLangs).apply()
    }

    /** yt-dlp is updated at most once a day (fast start, saves data) */
    fun shouldCheckUpdate(): Boolean =
        System.currentTimeMillis() - prefs.getLong("last_update_check", 0) > 24L * 3600 * 1000
    fun markUpdateChecked() = prefs.edit().putLong("last_update_check", System.currentTimeMillis()).apply()

    /** Phone language + English, e.g. "ar,en" */
    fun defaultSubLangs(): String {
        val phone = Locale.getDefault().language
        return if (phone.isNullOrEmpty() || phone == "en") "en" else "$phone,en"
    }
}
