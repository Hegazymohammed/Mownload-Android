package com.mownload.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The browser's ⬇ Download button: when it shows, and which link it sends to the download screen. */
class LinksTest {

    @Test fun youtubeVideoIsDownloadable() {
        assertTrue(isDownloadable("https://m.youtube.com/watch?v=aqz-KE-bpKQ"))
        assertTrue(isDownloadable("https://www.youtube.com/watch?v=aqz-KE-bpKQ&t=30s"))
    }

    @Test fun youtubeShortAndPlaylistAreDownloadable() {
        assertTrue(isDownloadable("https://m.youtube.com/shorts/abc123"))
        assertTrue(isDownloadable("https://m.youtube.com/playlist?list=PL123"))
        assertTrue(isDownloadable("https://youtu.be/aqz-KE-bpKQ"))
    }

    @Test fun youtubeHomeSearchAndChannelsAreNot() {
        assertFalse(isDownloadable("https://m.youtube.com/"))
        assertFalse(isDownloadable("https://m.youtube.com/results?search_query=cats"))
        assertFalse(isDownloadable("https://m.youtube.com/@SomeChannel"))
        assertFalse(isDownloadable("https://youtu.be/"))
    }

    @Test fun otherSitesNeedARealPage() {
        assertTrue(isDownloadable("https://vimeo.com/76979871"))
        assertFalse(isDownloadable("https://vimeo.com/"))
        assertFalse(isDownloadable("about:blank"))
        assertFalse(isDownloadable(""))
        assertFalse(isDownloadable("not a url at all"))
    }

    @Test fun cleanLinkRemovesTrackingAndMobileHost() {
        assertEquals("https://www.youtube.com/watch?v=aqz-KE-bpKQ",
            cleanLink("https://m.youtube.com/watch?v=aqz-KE-bpKQ&pp=ygUFYnVubnk%3D&t=12"))
    }

    @Test fun cleanLinkKeepsVideoWhenInsideAPlaylist() {
        // a video opened from a playlist downloads that video, not the whole list
        assertEquals("https://www.youtube.com/watch?v=VID",
            cleanLink("https://m.youtube.com/watch?v=VID&list=PL123&index=3"))
    }

    @Test fun cleanLinkHandlesPlaylistsShortsAndYoutuBe() {
        assertEquals("https://www.youtube.com/playlist?list=PL123", cleanLink("https://m.youtube.com/playlist?list=PL123"))
        assertEquals("https://www.youtube.com/shorts/abc123", cleanLink("https://m.youtube.com/shorts/abc123"))
        assertEquals("https://www.youtube.com/watch?v=aqz-KE-bpKQ", cleanLink("https://youtu.be/aqz-KE-bpKQ"))
    }

    @Test fun cleanLinkLeavesOtherSitesAlone() {
        val u = "https://www.tiktok.com/@user/video/123?lang=en"
        assertEquals(u, cleanLink(u))
    }
}
