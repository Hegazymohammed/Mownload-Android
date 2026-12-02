package com.mownload.app

import com.mownload.app.share.ShareHttp
import com.mownload.app.ui.isWideScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareHttpTest {
    private val token = "abc234defg"

    @Test fun parsesRequestLines() {
        assertEquals("GET" to "/x/", ShareHttp.parseRequestLine("GET /x/ HTTP/1.1"))
        assertEquals("POST" to "/", ShareHttp.parseRequestLine("post / HTTP/1.1"))
        assertNull(ShareHttp.parseRequestLine(null))
        assertNull(ShareHttp.parseRequestLine("garbage"))
        assertNull(ShareHttp.parseRequestLine("GET nopath HTTP/1.1"))
    }

    @Test fun routesOnlyUnderTheSecretToken() {
        assertEquals(ShareHttp.Route.Index, ShareHttp.route("/$token/", token))
        assertEquals(ShareHttp.Route.Index, ShareHttp.route("/$token", token))
        assertEquals(ShareHttp.Route.FileById("42"), ShareHttp.route("/$token/f/42", token))
        assertEquals(ShareHttp.Route.FileById("42"), ShareHttp.route("/$token/f/42?x=1", token))
    }

    @Test fun everythingElseIsNotFound() {
        // without the token from the QR code, other people on the Wi-Fi see nothing
        assertEquals(ShareHttp.Route.NotFound, ShareHttp.route("/", token))
        assertEquals(ShareHttp.Route.NotFound, ShareHttp.route("/wrongtoken/", token))
        assertEquals(ShareHttp.Route.NotFound, ShareHttp.route("/$token/f/", token))
        assertEquals(ShareHttp.Route.NotFound, ShareHttp.route("/$token/f/../../etc", token))
    }

    @Test fun tokensAreRandomAndReadable() {
        val a = ShareHttp.newToken(); val b = ShareHttp.newToken()
        assertEquals(16, a.length)   // 80 bits since the security fixes
        assertNotEquals(a, b)
        assertTrue(a.none { it in "01lo" })   // no easily confused characters
    }

    @Test fun htmlIsEscaped() {
        assertEquals("&lt;b&gt;Tom &amp; &quot;Jerry&quot;&lt;/b&gt;", ShareHttp.escape("<b>Tom & \"Jerry\"</b>"))
    }

    @Test fun arabicFileNamesSurviveTheDownload() {
        val h = ShareHttp.contentDisposition("أغنية.mp3")
        assertTrue(h.startsWith("attachment; filename=\"_____.mp3\""))
        assertTrue(h.contains("filename*=UTF-8''%D8%A3%D8%BA%D9%86%D9%8A%D8%A9.mp3"))
    }

    @Test fun pageListsFilesWithTokenLinksAndDirection() {
        val items = listOf(HistoryItem("id1", "My <Song>", "song.mp3", "content://1", 2048, "", "", "", 0))
        val html = ShareHttp.indexHtml(items, token, "Title", "Download", rtl = true) { "$it B" }
        assertTrue(html.contains("dir=\"rtl\""))
        assertTrue(html.contains("href=\"/$token/f/id1\""))
        assertTrue(html.contains("My &lt;Song&gt;"))
        assertTrue(html.contains("2048 B"))
    }
}

class KidsFilterTest {
    @Test fun blocksKnownAdultSites() {
        assertTrue(KidsFilter.isBlocked("https://www.pornhub.com/view_video.php?x=1"))
        assertTrue(KidsFilter.isBlocked("https://m.xvideos.com/"))
        assertTrue(KidsFilter.isBlocked("https://onlyfans.com/someone"))
        assertTrue(KidsFilter.isBlocked("https://anything.xxx/"))
        assertTrue(KidsFilter.isBlocked("https://free-porn-videos.example.com/"))
    }

    @Test fun doesNotBlockInnocentSitesWithSimilarLetters() {
        assertFalse(KidsFilter.isBlocked("https://www.essex.ac.uk/"))        // contains "sex" inside a word
        assertFalse(KidsFilter.isBlocked("https://www.middlesex.gov.uk/"))
        assertFalse(KidsFilter.isBlocked("https://m.youtube.com/watch?v=abc"))
        assertFalse(KidsFilter.isBlocked("https://www.adultlearning.com.au/"))
    }

    @Test fun invalidUrlsAreNotBlocked() {
        assertFalse(KidsFilter.isBlocked(""))
        assertFalse(KidsFilter.isBlocked("not a url"))
    }

    @Test fun addsSafeSearchToGoogle() {
        assertEquals("https://www.google.com/search?q=cats&safe=active", KidsFilter.withSafeSearch("https://www.google.com/search?q=cats"))
        assertEquals("https://www.google.it/search?q=x&safe=active", KidsFilter.withSafeSearch("https://www.google.it/search?q=x"))
        val already = "https://www.google.com/search?q=x&safe=active"
        assertEquals(already, KidsFilter.withSafeSearch(already))
        assertEquals("https://m.youtube.com/", KidsFilter.withSafeSearch("https://m.youtube.com/"))
    }

    @Test fun pinsAreHashedAndValidated() {
        assertEquals(KidsFilter.hashPin("1234"), KidsFilter.hashPin("1234"))
        assertNotEquals(KidsFilter.hashPin("1234"), KidsFilter.hashPin("1235"))
        assertFalse(KidsFilter.hashPin("1234").contains("1234"))   // the PIN itself is never stored
        assertTrue(KidsFilter.isValidPin("0007"))
        assertFalse(KidsFilter.isValidPin("123"))
        assertFalse(KidsFilter.isValidPin("12a4"))
    }
}

class LayoutTest {
    @Test fun phonesUseBottomTabsTabletsUseRail() {
        assertFalse(isWideScreen(411))   // phone
        assertTrue(isWideScreen(600))    // small tablet / unfolded foldable
        assertTrue(isWideScreen(960))    // TV / Chromebook
    }
}
