package com.mownload.app

import com.mownload.app.diag.DeviceInfo
import com.mownload.app.diag.DiagEvent
import com.mownload.app.diag.Privacy
import com.mownload.app.diag.Reports
import com.mownload.app.diag.RingLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RingLogTest {
    @Test fun keepsOnlyTheNewestEvents() {
        val r = RingLog(3)
        (1..5).forEach { r.add(DiagEvent(it.toLong(), "k$it", "d")) }
        assertEquals(listOf("k3", "k4", "k5"), r.snapshot().map { it.kind })
    }

    @Test fun jsonRoundTrip() {
        val list = listOf(DiagEvent(1, "read", "youtube.com • fast", 2300), DiagEvent(2, "download-failed", "قناة • 720p", -1))
        assertEquals(list, RingLog.fromJson(RingLog.toJson(list)))
    }

    @Test fun brokenFileGivesEmptyLog() {
        assertTrue(RingLog.fromJson("{oops").isEmpty())
    }

    @Test fun loadTrimsToMax() {
        val r = RingLog(2)
        r.load((1..10).map { DiagEvent(it.toLong(), "e$it", "") })
        assertEquals(listOf("e9", "e10"), r.snapshot().map { it.kind })
    }
}

class PrivacyTest {
    @Test fun onlyTheWebsiteNameIsKept() {
        assertEquals("youtube.com", Privacy.host("https://m.youtube.com/watch?v=SECRET123&list=PRIVATE"))
        assertEquals("youtube.com", Privacy.host("https://www.youtube.com/shorts/abc"))
        assertEquals("vimeo.com", Privacy.host("https://vimeo.com/123"))
        assertEquals("?", Privacy.host("not a link"))
    }

    @Test fun linksInMessagesAreReducedToTheWebsite() {
        assertEquals("Unable to download <youtube.com link> (403)",
            Privacy.scrub("Unable to download https://m.youtube.com/watch?v=SECRET123&t=5 (403)"))
        assertEquals("open failed: <media link>", Privacy.scrub("open failed: content://media/external/downloads/42"))
    }

    @Test fun videoIdsAreRemovedFromYtDlpErrors() {
        assertEquals("ERROR: [youtube] <id>: Video unavailable", Privacy.scrub("ERROR: [youtube] dQw4w9WgXcQ: Video unavailable"))
        assertEquals("bad request v=<id> list=<id>", Privacy.scrub("bad request v=dQw4w9WgXcQ list=PL1234abcd"))
    }

    @Test fun ordinaryTextIsUnchanged() {
        assertEquals("youtube.com • 720p • fast", Privacy.scrub("youtube.com • 720p • fast"))
    }
}

class ScrubbedReportsTest {
    @Test fun crashTextInReportsIsScrubbed() {
        val r = Reports.build("Crash", DeviceInfo("1", "15", 35, "d", "a"), emptyList(),
            crash = "java.io.IOException: failed https://youtu.be/SECRET123")
        assertTrue(r.contains("<youtu.be link>"))
        assertFalse(r.contains("SECRET123"))
    }
}

class ReportsTest {
    private val device = DeviceInfo("1.3.3", "15", 35, "Xiaomi Redmi Note 11 Pro 5G", "arm64-v8a")

    @Test fun reportHasDeviceCrashAndEvents() {
        val r = Reports.build("Crash", device, listOf(DiagEvent(0, "read", "youtube.com • fast", 2100)), crash = "java.lang.Boom\n\tat x")
        assertTrue(r.contains("Mownload 1.3.3 • Android 15 (SDK 35) • Xiaomi Redmi Note 11 Pro 5G • arm64-v8a"))
        assertTrue(r.contains("--- crash ---"))
        assertTrue(r.contains("java.lang.Boom"))
        assertTrue(r.contains("read  youtube.com • fast  (2100 ms)"))
    }

    @Test fun reportLimitsEvents() {
        val events = (1..100).map { DiagEvent(it.toLong(), "e$it", "") }
        val r = Reports.build("Diag", device, events, lastEvents = 5)
        assertTrue(r.contains("e100")); assertTrue(r.contains("e96")); assertFalse(r.contains("e95 "))
        assertFalse(r.contains("--- crash ---"))
    }

    @Test fun stackTraceIsReadable() {
        assertTrue(Reports.stackTrace(IllegalStateException("bad state")).startsWith("java.lang.IllegalStateException: bad state"))
    }
}

class RemoteConfigTest {
    @Test fun defaultsMatchTheBuiltInBehaviour() {
        val d = RemoteConfig()
        assertTrue(d.youtubeSkipJs)
        assertEquals(Engine.FAST_YOUTUBE_ARGS, d.youtubeExtractorArgs)
        assertTrue(d.extraArgs.isEmpty())
    }

    @Test fun theRepoConfigFileIsValid() {
        // the real config.json in the repo must parse (it is what every phone downloads)
        val f = listOf(File("../config.json"), File("config.json")).first { it.exists() }
        val c = RemoteConfigParser.parse(f.readText())
        assertTrue(c.youtubeExtractorArgs.startsWith("youtube:"))
    }

    @Test fun readsAllFields() {
        val c = RemoteConfigParser.parse("""{"youtube_skip_js":false,"youtube_extractor_args":"youtube:player_client=tv",
            "fast_mode_default":false,"min_version":"1.4.0",
            "extra_args":[{"opt":"--force-ipv4"},{"opt":"--retries","value":"20"}],
            "notice":{"id":"yt-2026-12","en":"YouTube is slow today","ar":"يوتيوب بطيء اليوم"}}""")
        assertFalse(c.youtubeSkipJs)
        assertEquals("youtube:player_client=tv", c.youtubeExtractorArgs)
        assertFalse(c.fastModeDefault)
        assertEquals("1.4.0", c.minVersion)
        assertEquals(listOf("--force-ipv4" to null, "--retries" to "20"), c.extraArgs)
        assertEquals("يوتيوب بطيء اليوم", c.notice("ar"))
        assertEquals("YouTube is slow today", c.notice("en"))
    }

    @Test fun dangerousOptionsAreRefused() {
        // a hacked or mistyped config.json must never make yt-dlp run commands or touch other files
        val c = RemoteConfigParser.parse("""{"extra_args":[
            {"opt":"--exec","value":"rm -rf /sdcard"}, {"opt":"--exec-before-download","value":"x"},
            {"opt":"-o","value":"/sdcard/evil"}, {"opt":"--config-location","value":"/x"},
            {"opt":"--plugin-dirs","value":"/x"}, {"opt":"--cookies","value":"/x"},
            {"opt":"--retries","value":"5\n--exec evil"}, {"opt":"--socket-timeout","value":"30"}]}""")
        assertEquals(listOf("--socket-timeout" to "30"), c.extraArgs)
    }

    @Test fun badValuesFallBackToDefaults() {
        val c = RemoteConfigParser.parse("""{"youtube_extractor_args":"--exec evil","min_version":"latest!"}""")
        assertEquals(Engine.FAST_YOUTUBE_ARGS, c.youtubeExtractorArgs)
        assertEquals("0", c.minVersion)
    }

    @Test(expected = Exception::class) fun brokenJsonIsRejected() {
        RemoteConfigParser.parse("{not json")
    }

    @Test fun arabicNoticeFallsBackToEnglish() {
        val c = RemoteConfigParser.parse("""{"notice":{"id":"n1","en":"Hello","ar":""}}""")
        assertEquals("Hello", c.notice("ar"))
    }
}
