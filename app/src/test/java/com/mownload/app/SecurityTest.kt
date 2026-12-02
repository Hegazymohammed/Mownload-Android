package com.mownload.app

import com.mownload.app.player.ControllerPolicy
import com.mownload.app.share.ShareGuard
import com.mownload.app.share.ShareHttp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException

/** Tests for the security fixes (numbers refer to the security review). */
class ShareServerSecurityTest {
    @Test fun fix1_onlyPrivateLanAddressesAreUsed() {
        listOf("192.168.1.20", "10.0.0.5", "172.16.0.1", "172.31.255.254").forEach { assertTrue(it, ShareHttp.isPrivateLanIpv4(it)) }
        listOf("8.8.8.8", "172.32.0.1", "100.64.1.1", "127.0.0.1", "1.2.3", "300.1.1.1", "fe80::1")
            .forEach { assertFalse(it, ShareHttp.isPrivateLanIpv4(it)) }
    }

    @Test fun fix1_hotspotInterfaceNames() {
        listOf("wlan0", "swlan0", "ap0", "softap0").forEach { assertTrue(it, ShareHttp.isHotspotInterface(it)) }
        listOf("rmnet_data0", "ccmni1", "lo", "dummy0").forEach { assertFalse(it, ShareHttp.isHotspotInterface(it)) }
    }

    private val token = "abcdefghijkmnpqr"

    @Test fun fix2_firstDeviceOwnsTheSession() {
        val g = ShareGuard(startedAt = 0)
        assertTrue(g.allow("192.168.1.10", validToken = true, now = 1))
        assertTrue(g.allow("192.168.1.10", validToken = true, now = 2))
        assertFalse("someone else on the Wi-Fi", g.allow("192.168.1.99", validToken = true, now = 3))
    }

    @Test fun fix2_tokenGuessersAreBlocked() {
        val g = ShareGuard(startedAt = 0, maxMisses = 3)
        repeat(3) { assertFalse(g.allow("192.168.1.66", validToken = false, now = 1)) }
        assertFalse("blocked even with the right token now", g.allow("192.168.1.66", validToken = true, now = 2))
        assertTrue(g.allow("192.168.1.10", validToken = true, now = 2))
    }

    @Test fun fix2_sessionExpiresAfterTenMinutes() {
        val g = ShareGuard(startedAt = 0)
        assertFalse(g.expired(10 * 60_000L))
        assertTrue(g.expired(10 * 60_000L + 1))
        assertFalse(g.allow("192.168.1.10", validToken = true, now = 10 * 60_000L + 1))
    }

    @Test fun routesStillWorkWithTheLongerToken() {
        assertEquals(ShareHttp.Route.Index, ShareHttp.route("/$token/", token))
        assertEquals(ShareHttp.Route.FileById("x1"), ShareHttp.route("/$token/f/x1", token))
        assertEquals(ShareHttp.Route.NotFound, ShareHttp.route("/${token.dropLast(1)}/", token))
        assertEquals(ShareHttp.Route.NotFound, ShareHttp.route("/$token/f/a/b", token))
    }

    @Test fun fix8_headerLinesAreLimited() {
        assertEquals("GET / HTTP/1.1", ShareHttp.readLineLimited(ByteArrayInputStream("GET / HTTP/1.1\r\nHost: x\r\n".toByteArray())))
        assertNull(ShareHttp.readLineLimited(ByteArrayInputStream(ByteArray(0))))
        val huge = ByteArrayInputStream(("A".repeat(20_000) + "\r\n").toByteArray())
        try { ShareHttp.readLineLimited(huge, max = 8192); throw AssertionError("should have refused") } catch (_: IOException) {}
    }

    @Test fun constantTimeTokenCompare() {
        assertTrue(ShareHttp.safeEquals("abc", "abc"))
        assertFalse(ShareHttp.safeEquals("abc", "abd"))
        assertFalse(ShareHttp.safeEquals("abc", "abcd"))
    }
}

class PlayerSecurityTest {
    @Test fun fix3_otherAppsCannotControlThePlayer() {
        assertEquals(ControllerPolicy.Access.FULL, ControllerPolicy.decide(isOwnApp = true, isNotification = false, isTrustedSystem = false))
        assertEquals(ControllerPolicy.Access.FULL, ControllerPolicy.decide(isOwnApp = false, isNotification = true, isTrustedSystem = true))
        assertEquals(ControllerPolicy.Access.PLAYBACK_ONLY,
            ControllerPolicy.decide(isOwnApp = false, isNotification = false, isTrustedSystem = true))
        assertEquals(ControllerPolicy.Access.DENY, ControllerPolicy.decide(isOwnApp = false, isNotification = false, isTrustedSystem = false))
    }
}

class VaultSecurityTest {
    @Test fun fix5_encryptedItemsUseADifferentFileAndAreRemembered() {
        val v = VaultItem("ab12", "t", "clip.mp4", 1, 2, encrypted = true)
        assertEquals("ab12_clip.mp4.enc", v.file(File("vault")).name)
        assertEquals(listOf(v), Vault.parse(Vault.serialize(listOf(v))))
    }

    @Test fun fix5_oldIndexWithoutEncryptionFlagStillLoads() {
        val old = """[{"id":"x","title":"t","file":"a.mp4","size":3,"time":4}]"""
        assertFalse(Vault.parse(old).single().encrypted)
    }
}

class LinkSecurityTest {
    @Test fun fix7_homeNetworkAndThisPhoneAreDetected() {
        listOf("http://192.168.1.1/admin", "http://10.0.0.1:8080/", "http://127.0.0.1/", "http://localhost:5000/x",
            "http://169.254.169.254/latest", "http://172.20.1.1/", "http://router.lan/", "http://nas.local/v.mp4",
            "http://[::1]/", "http://[fe80::1]/", "http://printer/").forEach { assertTrue(it, Engine.isLocalNetworkLink(it)) }
        listOf("https://www.youtube.com/watch?v=x", "https://vimeo.com/1", "https://8.8.8.8/", "https://172.32.0.1/")
            .forEach { assertFalse(it, Engine.isLocalNetworkLink(it)) }
    }

    @Test fun fix15_linkComesAfterDoubleDash() {
        val cmd = Engine.buildRequest("https://youtube.com/watch?v=abc", "720p", File("w"), "", fast = false).buildCommand()
        val dd = cmd.indexOf("--")
        assertTrue(dd >= 0)
        assertEquals("https://youtube.com/watch?v=abc", cmd[dd + 1])
        assertEquals(cmd.size - 2, dd)   // nothing but the link after it
    }

    @Test fun fix11_existingFilesAreNeverReplaced() {
        val existing = setOf("clip.mp4", "clip (1).mp4")
        assertEquals("clip (2).mp4", Storage.uniqueName("clip.mp4") { it in existing })
        assertEquals("new.mp4", Storage.uniqueName("new.mp4") { it in existing })
        assertEquals("README (1)", Storage.uniqueName("README") { it == "README" })
    }

    @Test fun fix12_onlyMownloadGithubDownloadsAreOpened() {
        assertTrue(Updater.isTrustedDownload("https://github.com/Hegazymohammed/Mownload-Android/releases/download/v1.3.4/Mownload-1.3.4-arm64-v8a.apk"))
        assertTrue(Updater.isTrustedDownload("https://objects.githubusercontent.com/x/y"))
        assertFalse(Updater.isTrustedDownload("http://github.com/Hegazymohammed/Mownload-Android/releases/download/v1/a.apk"))
        assertFalse(Updater.isTrustedDownload("https://github.com/someone-else/evil/releases/download/v1/a.apk"))
        assertFalse(Updater.isTrustedDownload("https://evil.example.com/Mownload.apk"))
        assertFalse(Updater.isTrustedDownload("not a url"))
    }

    @Test fun fix13_ytDlpChecksumsAreParsedStrictly() {
        val h = "a".repeat(64)
        val sums = "${"b".repeat(64)}  yt-dlp.exe\n$h  yt-dlp\n${"c".repeat(64)}  yt-dlp_linux\n"
        assertEquals(h, YtDlpVerifier.expectedHash(sums))
        assertNull(YtDlpVerifier.expectedHash("zzz  yt-dlp"))
        assertNull(YtDlpVerifier.expectedHash("${"b".repeat(64)}  yt-dlp.exe"))
        assertTrue(YtDlpVerifier.isSafeTag("2026.10.26"))
        assertTrue(YtDlpVerifier.isSafeTag("2026.10.26.1"))
        assertFalse(YtDlpVerifier.isSafeTag("../../evil"))
        assertFalse(YtDlpVerifier.isSafeTag("2026.10.26/x"))
    }

    @Test fun fix13_sha256OfAFile() {
        val f = File.createTempFile("mownload", ".bin").apply { writeText("abc"); deleteOnExit() }
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", YtDlpVerifier.sha256(f))
    }

    @Test fun fix14_remoteConfigCannotDisableHttpsChecks() {
        val cfg = RemoteConfigParser.parse("""{"extra_args":[{"opt":"--no-check-certificates"},{"opt":"--exec","value":"rm -rf /"},{"opt":"--retries","value":"5"}]}""")
        assertEquals(listOf("--retries" to "5"), cfg.extraArgs)
    }
}

class KidsSecurityTest {
    @Test fun fix9_wrongPinsMakeYouWaitLonger() {
        assertEquals(0, KidsFilter.lockoutMs(4))
        assertEquals(30_000, KidsFilter.lockoutMs(5))
        assertEquals(60_000, KidsFilter.lockoutMs(6))
        assertEquals(120_000, KidsFilter.lockoutMs(7))
        assertEquals(60 * 60_000L, KidsFilter.lockoutMs(30))     // capped at one hour
        assertEquals(60 * 60_000L, KidsFilter.lockoutMs(1000))   // no overflow
    }

    @Test fun fix10_filterBypassesAreBlocked() {
        listOf("http://93.184.216.34/", "http://[2001:db8::1]/", "https://bit.ly/abc", "https://example-com.translate.goog/",
            "https://www.croxyproxy.com/").forEach { assertTrue(it, KidsFilter.isBlocked(it)) }
        assertFalse(KidsFilter.isBlocked("https://m.youtube.com/watch?v=x"))
    }
}
