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
        wifiOnly = prefs.getBoolean("wifi_only", false)
        onboardingDone = prefs.getBoolean("onboarding_done", false)
        nightOnly = prefs.getBoolean("night_only", false)
        nightFrom = prefs.getInt("night_from", 60)    // 01:00
        nightTo = prefs.getInt("night_to", 360)       // 06:00
    }

    /** Night downloads: only start downloads between [nightFrom] and [nightTo] (minutes since midnight) */
    var nightOnly by mutableStateOf(false)
        private set
    var nightFrom by mutableStateOf(60)
        private set
    var nightTo by mutableStateOf(360)
        private set
    fun updateNight(enabled: Boolean, from: Int = nightFrom, to: Int = nightTo) {
        nightOnly = enabled; nightFrom = from; nightTo = to
        prefs.edit().putBoolean("night_only", enabled).putInt("night_from", from).putInt("night_to", to).apply()
    }

    /** Only download on Wi-Fi / unmetered networks (saves mobile data) */
    var wifiOnly by mutableStateOf(false)
        private set
    fun updateWifiOnly(v: Boolean) { wifiOnly = v; prefs.edit().putBoolean("wifi_only", v).apply() }

    /** First-run guide shown? */
    var onboardingDone by mutableStateOf(true)
        private set
    fun finishOnboarding() { onboardingDone = true; prefs.edit().putBoolean("onboarding_done", true).apply() }

    /** Last link offered from the clipboard, so the same one isn't offered twice */
    var lastClipboardLink: String?
        get() = prefs.getString("last_clip", null)
        set(v) { prefs.edit().putString("last_clip", v).apply() }

    /** App update check: at most once a day, automatically */
    fun shouldCheckAppUpdate(): Boolean =
        System.currentTimeMillis() - prefs.getLong("last_app_update_check", 0) > 24L * 3600 * 1000
    fun markAppUpdateChecked() = prefs.edit().putLong("last_app_update_check", System.currentTimeMillis()).apply()

    /** App language: "" = follow the phone, "en" or "ar". Uses Android 13+ per-app languages. */
    fun currentLanguage(context: Context): String =
        if (android.os.Build.VERSION.SDK_INT >= 33)
            context.getSystemService(android.app.LocaleManager::class.java).applicationLocales.toLanguageTags()
                .substringBefore(',').substringBefore('-')
        else ""

    fun setLanguage(context: Context, tag: String) {
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            context.getSystemService(android.app.LocaleManager::class.java).applicationLocales =
                if (tag.isEmpty()) android.os.LocaleList.getEmptyLocaleList() else android.os.LocaleList.forLanguageTags(tag)
        }
    }

    /** "system" (follow the phone), "light" or "dark" */
    var theme by mutableStateOf("system")
        private set
    fun updateTheme(v: String) { theme = v; prefs.edit().putString("theme", v).apply() }

    /** Notices from config.json the user closed (by id), so they don't come back. */
    private var dismissedNotices by mutableStateOf(setOf<String>())
    fun isNoticeDismissed(id: String): Boolean {
        if (dismissedNotices.isEmpty()) dismissedNotices = prefs.getStringSet("dismissed_notices", emptySet())!!.toSet()
        return id in dismissedNotices
    }
    fun dismissNotice(id: String) {
        dismissedNotices = dismissedNotices + id
        prefs.edit().putStringSet("dismissed_notices", dismissedNotices).apply()
    }

    /** The remote config can change the fast-mode default, but never overrides the user's own choice. */
    fun applyRemoteFastDefault(v: Boolean) { if (!prefs.contains("fast_mode")) fastMode = v }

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
