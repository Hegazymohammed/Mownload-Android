package com.mownload.app

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.security.MessageDigest

/**
 * Kids-safe (family) mode: blocks adult websites, forces YouTube Restricted Mode and Google SafeSearch,
 * hides the vault and locks Settings behind a parent PIN. The filter logic is pure + unit-tested.
 */
object KidsFilter {
    private val blockedDomains = setOf(
        "pornhub.com", "xvideos.com", "xnxx.com", "xhamster.com", "redtube.com", "youporn.com", "tube8.com",
        "spankbang.com", "eporner.com", "onlyfans.com", "fansly.com", "chaturbate.com", "stripchat.com",
        "bongacams.com", "cam4.com", "livejasmin.com", "brazzers.com", "rule34.xxx", "e-hentai.org", "nhentai.net",
    )
    // whole words inside the host name (so "essex.ac.uk" or "sussex" are NOT blocked)
    private val blockedHostWords = setOf("porn", "porno", "xxx", "sex", "nsfw", "hentai", "nude", "nudes", "adult", "erotic", "camgirl")

    fun host(url: String): String = try { java.net.URI(url.trim()).host.orEmpty().lowercase() } catch (_: Exception) { "" }

    fun isBlocked(url: String): Boolean {
        val h = host(url).removePrefix("www.")
        if (h.isEmpty()) return false
        if (blockedDomains.any { h == it || h.endsWith(".$it") }) return true
        if (h.endsWith(".xxx") || h.endsWith(".porn") || h.endsWith(".sex") || h.endsWith(".adult")) return true
        return h.split('.', '-').any { it in blockedHostWords }
    }

    /** Adds Google SafeSearch to Google search links. */
    fun withSafeSearch(url: String): String {
        val h = host(url)
        val isGoogleSearch = (h == "google.com" || h.startsWith("www.google.") || h.startsWith("google.")) && "/search" in url
        if (!isGoogleSearch || "safe=active" in url) return url
        return url + (if ('?' in url) "&" else "?") + "safe=active"
    }

    /** YouTube Restricted Mode is a cookie preference. */
    const val YOUTUBE_RESTRICTED_COOKIE = "PREF=f2=8000000"

    fun hashPin(pin: String): String =
        MessageDigest.getInstance("SHA-256").digest(("mownload:" + pin).toByteArray()).joinToString("") { "%02x".format(it) }

    fun isValidPin(pin: String) = pin.length == 4 && pin.all { it.isDigit() }
}

object KidsMode {
    private lateinit var prefs: SharedPreferences
    var enabled by mutableStateOf(false)
        private set
    /** Settings opened with the PIN in this session */
    var settingsUnlocked by mutableStateOf(false)

    fun init(context: Context) {
        prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        enabled = prefs.getBoolean("kids_mode", false)
    }

    fun enable(pin: String) {
        prefs.edit().putBoolean("kids_mode", true).putString("kids_pin", KidsFilter.hashPin(pin)).apply()
        enabled = true; settingsUnlocked = false
    }

    fun checkPin(pin: String) = KidsFilter.hashPin(pin) == prefs.getString("kids_pin", null)

    fun disable(pin: String): Boolean {
        if (!checkPin(pin)) return false
        prefs.edit().putBoolean("kids_mode", false).remove("kids_pin").apply()
        enabled = false; settingsUnlocked = true
        return true
    }
}
