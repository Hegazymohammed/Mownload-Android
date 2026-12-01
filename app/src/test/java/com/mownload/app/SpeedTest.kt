package com.mownload.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Speed fixes: link cache, info-file reuse, attempt order, instant YouTube thumbnails. */
class SpeedTest {
    private fun info(fetchedAt: Long) =
        MediaInfo("video", "t", "", null, 10.0, listOf(720), emptyList(), "u", "Youtube", fetchedAt = fetchedAt)

    @Test fun recentLinksComeFromTheCache() {
        val i = info(fetchedAt = 1_000_000)
        Engine.remember("https://y/cache-1", i)
        assertSame(i, Engine.cached("https://y/cache-1", now = 1_000_000 + Engine.CACHE_MS - 1))
    }

    @Test fun cacheExpiresAfterTenMinutes() {
        Engine.remember("https://y/cache-2", info(fetchedAt = 0))
        assertNull(Engine.cached("https://y/cache-2", now = Engine.CACHE_MS))
        assertNull(Engine.cached("https://y/never-seen", now = 0))
    }

    @Test fun cacheKeepsOnlyTheMostRecent30Links() {
        repeat(35) { Engine.remember("https://y/many-$it", info(fetchedAt = 0)) }
        assertNull(Engine.cached("https://y/many-0", now = 1))         // oldest dropped
        assertTrue(Engine.cached("https://y/many-34", now = 1) != null)
    }

    @Test fun savedInfoIsReusedForTwoHoursOnly() {
        assertTrue(Engine.canReuseInfo("/x.json", fetchedAt = 0, now = Engine.INFO_JSON_MS - 1))
        assertFalse(Engine.canReuseInfo("/x.json", fetchedAt = 0, now = Engine.INFO_JSON_MS))
        assertFalse(Engine.canReuseInfo(null, fetchedAt = 0, now = 1))
        assertFalse(Engine.canReuseInfo("/x.json", fetchedAt = 100, now = 50))   // clock went backwards
    }

    @Test fun downloadUsesSavedInfoInsteadOfTheLink() {
        val r = Engine.buildRequest("https://youtube.com/watch?v=abc", "720p", File("w"), "", fast = false, infoJson = "/c/info.json")
        assertEquals("/c/info.json", r.getOption("--load-info-json"))
        assertFalse("link is not read again", r.buildCommand().contains("https://youtube.com/watch?v=abc"))
    }

    @Test fun withoutSavedInfoTheLinkIsUsed() {
        val r = Engine.buildRequest("https://youtube.com/watch?v=abc", "720p", File("w"), "", fast = false)
        assertFalse(r.hasOption("--load-info-json"))
        assertTrue(r.buildCommand().contains("https://youtube.com/watch?v=abc"))
    }

    @Test fun attemptOrderFastestFirstThenSafer() {
        val lastResort = Attempt(false, false, skipJs = false)   // solves YouTube's JS challenge: slow but most compatible
        assertEquals(listOf(Attempt(true, true), Attempt(false, true), Attempt(false, false), lastResort), downloadAttempts(true, true))
        assertEquals(listOf(Attempt(false, true), Attempt(false, false), lastResort), downloadAttempts(false, true))
        assertEquals(listOf(Attempt(true, false), Attempt(false, false), lastResort), downloadAttempts(true, false))
        assertEquals(listOf(Attempt(false, false), lastResort), downloadAttempts(false, false))
    }

    @Test fun youtubeIdsFromEveryLinkShape() {
        val id = "aqz-KE-bpKQ"
        listOf("https://www.youtube.com/watch?v=$id", "https://m.youtube.com/watch?feature=share&v=$id&t=5",
            "https://youtu.be/$id", "https://www.youtube.com/shorts/$id", "https://www.youtube.com/embed/$id",
            "https://www.youtube.com/live/$id").forEach { assertEquals(it, id, Engine.youtubeId(it)) }
        assertNull(Engine.youtubeId("https://vimeo.com/76979871"))
        assertNull(Engine.youtubeId("https://www.youtube.com/playlist?list=PL123"))
    }

    @Test fun instantThumbnailForYoutube() {
        assertEquals("https://i.ytimg.com/vi/aqz-KE-bpKQ/hqdefault.jpg", Engine.quickThumbnail("https://youtu.be/aqz-KE-bpKQ"))
        assertNull(Engine.quickThumbnail("https://vimeo.com/1"))
    }
}

class UpdaterPickTest {
    private val names = listOf("Mownload-1.3.0-armeabi-v7a.apk", "Mownload-1.3.0-arm64-v8a.apk")

    @Test fun picksTheApkForThisPhone() {
        assertEquals("Mownload-1.3.0-arm64-v8a.apk", Updater.pickApk(names, listOf("arm64-v8a", "armeabi-v7a")))
        assertEquals("Mownload-1.3.0-armeabi-v7a.apk", Updater.pickApk(names, listOf("armeabi-v7a")))
    }

    @Test fun unknownCpuFallsBackToFirstApk() {
        assertEquals(names[0], Updater.pickApk(names, listOf("x86_64")))
        assertNull(Updater.pickApk(emptyList(), listOf("arm64-v8a")))
    }
}
