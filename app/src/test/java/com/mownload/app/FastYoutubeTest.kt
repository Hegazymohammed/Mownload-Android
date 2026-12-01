package com.mownload.app

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** "Reading link" speed: YouTube is read without its JavaScript player (no slow QuickJS challenge on phones). */
class FastYoutubeTest {

    @Test fun recognisesYoutubeLinks() {
        assertTrue(Engine.isYoutubeLink("https://www.youtube.com/watch?v=abc"))
        assertTrue(Engine.isYoutubeLink("https://m.youtube.com/shorts/abc"))
        assertTrue(Engine.isYoutubeLink("https://youtu.be/abc"))
        assertTrue(Engine.isYoutubeLink("https://music.youtube.com/watch?v=abc"))
        assertFalse(Engine.isYoutubeLink("https://vimeo.com/1"))
        assertFalse(Engine.isYoutubeLink("https://notyoutube.com/watch?v=abc"))
        assertFalse(Engine.isYoutubeLink("not a link"))
    }

    @Test fun youtubeDownloadsSkipTheJavascriptPlayer() {
        val r = Engine.buildRequest("https://www.youtube.com/watch?v=abc", "720p", File("w"), "", fast = false)
        assertEquals(Engine.FAST_YOUTUBE_ARGS, r.getOption("--extractor-args"))
    }

    @Test fun lastResortAttemptUsesTheJavascriptPlayer() {
        val r = Engine.buildRequest("https://www.youtube.com/watch?v=abc", "720p", File("w"), "", fast = false, skipJs = false)
        assertFalse(r.hasOption("--extractor-args"))
    }

    @Test fun otherSitesAreUnchanged() {
        val r = Engine.buildRequest("https://vimeo.com/1", "720p", File("w"), "", fast = false)
        assertFalse(r.hasOption("--extractor-args"))
    }

    @Test fun videoWithoutVideoFormatsIsReadAgainFully() {
        val audioOnly = JSONObject().put("title", "t").put("formats", JSONArray()
            .put(JSONObject().put("vcodec", "none").put("acodec", "opus"))).toString()
        assertTrue(Engine.needsFullRead(audioOnly))
        assertTrue(Engine.needsFullRead(JSONObject().put("title", "t").toString()))
    }

    @Test fun normalVideoAndPlaylistsAreKept() {
        val ok = JSONObject().put("formats", JSONArray()
            .put(JSONObject().put("vcodec", "avc1.64001f").put("height", 720))).toString()
        assertFalse(Engine.needsFullRead(ok))
        assertFalse(Engine.needsFullRead(JSONObject().put("_type", "playlist").put("entries", JSONArray()).toString()))
        assertFalse(Engine.needsFullRead("{broken"))
    }
}
