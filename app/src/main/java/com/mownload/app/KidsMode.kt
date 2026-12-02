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

    // security fix #10: ways around a site filter — link shorteners, translate/web proxies
    private val bypassDomains = setOf(
        "bit.ly", "tinyurl.com", "t.co", "goo.gl", "is.gd", "ow.ly", "cutt.ly", "rebrand.ly", "shorturl.at", "tiny.cc",
        "translate.goog", "hidester.com", "croxyproxy.com", "proxysite.com", "hide.me", "kproxy.com", "4everproxy.com",
        "proxyium.com", "blockaway.net", "whoer.net",
    )

    fun host(url: String): String = try { java.net.URI(url.trim()).host.orEmpty().lowercase() } catch (_: Exception) { "" }

    /** "1.2.3.4" or "[::1]" style hosts (sites reached by IP address dodge name-based filters). */
    fun isIpHost(h: String) = h.startsWith("[") || h.contains(':') || Regex("^\\d{1,3}(\\.\\d{1,3}){3}$").matches(h)

    fun isBlocked(url: String): Boolean {
        val h = host(url).removePrefix("www.")
        if (h.isEmpty()) return false
        if (isIpHost(h)) return true
        if (blockedDomains.any { h == it || h.endsWith(".$it") }) return true
        if (bypassDomains.any { h == it || h.endsWith(".$it") }) return true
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

    /**
     * Security fix #9: waiting time after [failures] wrong PINs in a row.
     * 4 free tries, then 30 s, 1 min, 2 min, 4 min … up to 1 hour — guessing all 10 000 PINs becomes impractical.
     */
    fun lockoutMs(failures: Int): Long =
        if (failures < 5) 0 else minOf(30_000L shl minOf(failures - 5, 20), 60 * 60_000L)
}

sealed interface PinResult {
    data object Ok : PinResult
    data object Wrong : PinResult
    data class LockedOut(val seconds: Long) : PinResult
}

object KidsMode {
    private lateinit var prefs: SharedPreferences
    var enabled by mutableStateOf(false)
        private set
    /** Settings opened with the PIN — relocked whenever the app goes to the background (fix #9) */
    var settingsUnlocked by mutableStateOf(false)

    fun init(context: Context) {
        prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        enabled = prefs.getBoolean("kids_mode", false)
    }

    fun relock() { settingsUnlocked = false }

    fun enable(pin: String) {
        prefs.edit().putBoolean("kids_mode", true).putString("kids_pin", KidsFilter.hashPin(pin))
            .putInt("kids_fails", 0).putLong("kids_locked_until", 0).apply()
        enabled = true; settingsUnlocked = false
    }

    /** Checks the parent PIN, with a growing wait after repeated wrong tries (saved, so restarting doesn't help). */
    fun tryPin(pin: String, now: Long = System.currentTimeMillis()): PinResult {
        val lockedUntil = prefs.getLong("kids_locked_until", 0)
        if (now < lockedUntil) return PinResult.LockedOut((lockedUntil - now + 999) / 1000)
        if (KidsFilter.hashPin(pin) == prefs.getString("kids_pin", null)) {
            prefs.edit().putInt("kids_fails", 0).putLong("kids_locked_until", 0).apply()
            return PinResult.Ok
        }
        val fails = prefs.getInt("kids_fails", 0) + 1
        val wait = KidsFilter.lockoutMs(fails)
        prefs.edit().putInt("kids_fails", fails).putLong("kids_locked_until", if (wait > 0) now + wait else 0).apply()
        return if (wait > 0) PinResult.LockedOut(wait / 1000) else PinResult.Wrong
    }

    fun disable(pin: String): PinResult {
        val r = tryPin(pin)
        if (r == PinResult.Ok) {
            prefs.edit().putBoolean("kids_mode", false).remove("kids_pin").apply()
            enabled = false; settingsUnlocked = true
        }
        return r
    }
}
