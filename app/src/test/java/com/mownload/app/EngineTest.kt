package com.mownload.app

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class EngineTest {

    private fun video(heights: List<Int>) = MediaInfo("video", "t", "", null, 600.0, heights, emptyList(), "u", "Youtube")

    // ------------------------------------------------------------ quality choices

    @Test fun playlistsGetEveryQuality() {
        val p = MediaInfo("playlist", "p", "", null, null, emptyList(), emptyList(), "u", "Youtube")
        assertEquals(QUALITY_CHOICES, Engine.qualityChoices(p))
    }

    @Test fun onlyQualitiesTheVideoHasAreOffered() {
        val q = Engine.qualityChoices(video(listOf(1080, 720, 480, 360, 240, 144)))
        assertEquals(listOf("Best", "1080p", "720p", "480p", "360p", "Audio only (MP3)"), q)
    }

    @Test fun lowQualityVideoShowsItsRealHeight() {
        // an old 240p video: only "Best" and MP3 would match, so its real height is added
        assertEquals(listOf("Best", "240p", "Audio only (MP3)"), Engine.qualityChoices(video(listOf(240, 144))))
    }

    @Test fun unknownHeightsFallBackToAllChoices() {
        assertEquals(QUALITY_CHOICES, Engine.qualityChoices(video(emptyList())))
    }

    // ------------------------------------------------------------ yt-dlp command

    private val dir = File("work")

    @Test fun videoRequestCapsHeightAndMergesToMp4() {
        val r = Engine.buildRequest("https://x", "720p", dir, "01 - ", fast = false)
        assertEquals("bv*+ba/b", r.getOption("-f"))
        assertEquals("mp4", r.getOption("--merge-output-format"))
        assertEquals("res:720,vcodec:h264,acodec:aac", r.getOption("-S"))
        assertTrue(r.getOption("-o")!!.endsWith("01 - %(title).150B.%(ext)s"))
        assertTrue(r.hasOption("--no-playlist"))
    }

    @Test fun bestQualityPrefersHighestResolution() {
        val r = Engine.buildRequest("https://x", "Best", dir, "", fast = false)
        assertEquals("res,fps,vcodec:h264,acodec:aac", r.getOption("-S"))
    }

    @Test fun audioRequestConvertsToMp3AndSkipsSubtitles() {
        val r = Engine.buildRequest("https://x", "Audio only (MP3)", dir, "", subMode = "embed", fast = false)
        assertEquals("ba/b", r.getOption("-f"))
        assertTrue(r.hasOption("-x"))
        assertEquals("mp3", r.getOption("--audio-format"))
        assertFalse("no subtitles for MP3", r.hasOption("--write-subs"))
    }

    @Test fun fastModeUsesAria2c() {
        val fast = Engine.buildRequest("https://x", "Best", dir, "", fast = true)
        assertEquals("libaria2c.so", fast.getOption("--downloader"))
        val normal = Engine.buildRequest("https://x", "Best", dir, "", fast = false)
        assertFalse(normal.hasOption("--downloader"))
        assertEquals("10M", normal.getOption("--http-chunk-size"))
    }

    @Test fun subtitlesAsFile() {
        val r = Engine.buildRequest("https://x", "720p", dir, "", subMode = "file", subLangs = "ar, en", fast = false)
        assertTrue(r.hasOption("--write-subs"))
        assertTrue(r.hasOption("--write-auto-subs"))
        assertEquals("ar.*,en.*", r.getOption("--sub-langs"))
        assertEquals("srt", r.getOption("--convert-subs"))
        assertFalse(r.hasOption("--embed-subs"))
    }

    @Test fun subtitlesEmbedded() {
        val r = Engine.buildRequest("https://x", "720p", dir, "", subMode = "embed", subLangs = "en", fast = false)
        assertTrue(r.hasOption("--embed-subs"))
        assertEquals("en.*", r.getOption("--sub-langs"))
    }

    @Test fun subtitlesOffAddsNothing() {
        val r = Engine.buildRequest("https://x", "720p", dir, "", subMode = "off", fast = false)
        assertFalse(r.hasOption("--write-subs"))
    }

    // ------------------------------------------------------------ progress parsing

    @Test fun parsesNativeProgressLine() {
        val line = "[download]  12.3% of ~ 45.00MiB at 3.21MiB/s ETA 00:12"
        assertEquals("3.21MB/s", Engine.parseSpeed(line))
        assertEquals("45.00MB", Engine.parseSize(line))
    }

    @Test fun parsesAria2cProgressLine() {
        val line = "[#2089b0 40MiB/150MiB(26%) CN:16 DL:13MiB ETA:8s]"
        assertEquals("13MB/s", Engine.parseSpeed(line))
        assertEquals("150MB", Engine.parseSize(line))
    }

    @Test fun unrelatedLinesParseToNull() {
        assertNull(Engine.parseSpeed("[youtube] Extracting URL"))
        assertNull(Engine.parseSize("[youtube] Extracting URL"))
    }

    @Test fun detectsPostProcessingSteps() {
        assertTrue(Engine.isPostProcessing("[Merger] Merging formats into \"x.mp4\""))
        assertTrue(Engine.isPostProcessing("[ExtractAudio] Destination: x.mp3"))
        assertFalse(Engine.isPostProcessing("[download] 50.0% of 10MiB"))
    }

    @Test fun unknownErrorsShowTheYtDlpErrorLine() {
        // the "else" branch needs no translations: the last ERROR line is shown, cleaned up
        val raw = "WARNING: something\nERROR: [generic] weird problem happened\n"
        assertEquals("[generic] weird problem happened", Engine.friendlyError(raw))
    }

    // ------------------------------------------------------------ size estimates

    private fun fmt(h: Int, v: String, a: String, ext: String, size: Long?, tbr: Double = 0.0) = JSONObject().apply {
        put("height", h); put("vcodec", v); put("acodec", a); put("ext", ext); put("tbr", tbr)
        if (size != null) put("filesize", size)
    }

    @Test fun sizeIsBestVideoUpToHeightPlusBestAudio() {
        val j = JSONObject().put("formats", JSONArray()
            .put(fmt(0, "none", "mp4a.40.2", "m4a", 5_000_000))           // audio (preferred: m4a)
            .put(fmt(0, "none", "opus", "webm", 4_000_000))
            .put(fmt(1080, "avc1.640028", "none", "mp4", 100_000_000))
            .put(fmt(1080, "vp9", "none", "webm", 80_000_000))             // same height, but H.264 is preferred
            .put(fmt(720, "avc1.4d401f", "none", "mp4", 50_000_000))
            .put(fmt(360, "avc1.4d401e", "mp4a.40.2", "mp4", 20_000_000))) // combined format: no extra audio
        val info = video(listOf(1080, 720, 360))
        val sizes = Engine.estimateSizes(j, info, 600.0)
        assertEquals(105_000_000L, sizes["Best"])
        assertEquals(105_000_000L, sizes["1080p"])
        assertEquals(55_000_000L, sizes["720p"])
        assertEquals(20_000_000L, sizes["480p"])   // best <= 480p is the 360p file, which already has audio
        assertEquals(20_000_000L, sizes["360p"])
        assertEquals(14_400_000L, sizes["Audio only (MP3)"])      // 192 kbps x 600 s / 8
    }

    @Test fun sizeFromBitrateWhenFilesizeMissing() {
        val j = JSONObject().put("formats", JSONArray()
            .put(fmt(720, "avc1", "mp4a", "mp4", null, tbr = 1000.0)))   // 1000 kbps x 100 s = 12.5 MB
        val sizes = Engine.estimateSizes(j, video(listOf(720)), 100.0)
        assertEquals(12_500_000L, sizes["720p"])
    }

    // ------------------------------------------------------------ misc

    @Test fun formatsTime() {
        assertEquals("0:05", fmtTime(5.0))
        assertEquals("10:35", fmtTime(635.0))
        assertEquals("1:02:03", fmtTime(3723.0))
        assertEquals("--:--", fmtTime(null))
    }

    @Test fun subtitleFilesGetTheRightType() {
        assertEquals("application/x-subrip", Storage.mimeOf(File("a.srt")))
        assertEquals("text/vtt", Storage.mimeOf(File("a.vtt")))
    }
}
