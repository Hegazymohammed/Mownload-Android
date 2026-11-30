package com.mownload.app

import com.mownload.app.player.MediaKinds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Calendar
import java.util.TimeZone

class NightWindowTest {
    private fun m(h: Int, min: Int = 0) = h * 60 + min

    @Test fun normalWindow() {
        assertTrue(NightWindow.isInside(m(2), m(1), m(6)))
        assertTrue(NightWindow.isInside(m(1), m(1), m(6)))     // start is inside
        assertFalse(NightWindow.isInside(m(6), m(1), m(6)))    // end is outside
        assertFalse(NightWindow.isInside(m(12), m(1), m(6)))
    }

    @Test fun windowCrossingMidnight() {
        assertTrue(NightWindow.isInside(m(23, 30), m(23), m(6)))
        assertTrue(NightWindow.isInside(m(3), m(23), m(6)))
        assertFalse(NightWindow.isInside(m(12), m(23), m(6)))
    }

    @Test fun emptyWindowMeansNoLimit() {
        assertTrue(NightWindow.isInside(m(15), m(2), m(2)))
    }

    private fun cal() = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
    private fun at(h: Int, min: Int, day: Int = 1): Long = cal().apply {
        clear(); set(2026, Calendar.DECEMBER, day, h, min, 0)
    }.timeInMillis

    @Test fun nextStartIsLaterToday() {
        assertEquals(at(23, 0), NightWindow.nextStart(at(20, 15), m(23), cal()))
    }

    @Test fun nextStartIsTomorrowWhenTodaysHasPassed() {
        assertEquals(at(1, 0, day = 2), NightWindow.nextStart(at(9, 0), m(1), cal()))
        assertEquals(at(1, 0, day = 2), NightWindow.nextStart(at(1, 0), m(1), cal()))   // strictly after now
    }

    @Test fun minuteOfDayAndLabel() {
        assertEquals(m(13, 45), NightWindow.minuteOfDay(at(13, 45), cal()))
        assertEquals("01:00", NightWindow.label(60))
        assertEquals("23:30", NightWindow.label(m(23, 30)))
    }
}

class StorageReportTest {
    private fun h(id: String, title: String, size: Long, url: String = "", file: String = "$title.mp4", time: Long = 0, q: String = "720p") =
        HistoryItem(id, title, file, "content://$id", size, q, "Download/Mownload", url, time)

    @Test fun biggestFirst() {
        val list = listOf(h("a", "A", 10), h("b", "B", 300), h("c", "C", 50))
        assertEquals(listOf("b", "c"), StorageReport.biggest(list, 2).map { it.id })
        assertEquals(360L, StorageReport.totalBytes(list))
    }

    @Test fun titleNormalizationIgnoresPlaylistNumbersCaseAndSpaces() {
        assertEquals("my song (official video)", StorageReport.normalizeTitle("07 - My Song  (Official Video)"))
    }

    @Test fun sameTitleAndSimilarSizeIsADuplicate() {
        val groups = StorageReport.duplicates(listOf(
            h("new", "My Song", 10_000_000, time = 2), h("old", "01 - my song", 10_200_000, time = 1), h("x", "Other", 5)))
        assertEquals(1, groups.size)
        assertEquals(listOf("new", "old"), groups[0].map { it.id })   // newest first (it is kept)
    }

    @Test fun sameLinkAndQualityIsADuplicate() {
        val g = StorageReport.duplicates(listOf(h("a", "Title A", 1, url = "https://y/1"), h("b", "Renamed", 900, url = "https://y/1")))
        assertEquals(1, g.size)
    }

    @Test fun differentSizesOrTypesAreNotDuplicates() {
        assertTrue(StorageReport.duplicates(listOf(h("a", "Song", 10_000_000), h("b", "Song", 4_000_000))).isEmpty())
        assertTrue(StorageReport.duplicates(listOf(h("a", "Song", 100, file = "Song.mp4"), h("b", "Song", 100, file = "Song.mp3"))).isEmpty())
    }
}

class VaultIndexTest {
    @Test fun saveAndLoadRoundTrip() {
        val items = listOf(VaultItem("ab12cd34", "Secret video", "clip.mp4", 1234, 99), VaultItem("ff00ee11", "سرّي", "a.mp3", 5, 7))
        assertEquals(items, Vault.parse(Vault.serialize(items)))
    }

    @Test fun brokenIndexGivesEmptyVault() {
        assertTrue(Vault.parse("{not json").isEmpty())
    }

    @Test fun fileNameIsUniquePerItem() {
        assertEquals("ab12_clip.mp4", VaultItem("ab12", "t", "clip.mp4", 0, 0).file(File("v")).name)
    }
}

class MediaKindsTest {
    @Test fun recognisesFileTypes() {
        assertTrue(MediaKinds.isAudio("song.MP3"))
        assertTrue(MediaKinds.isVideo("clip.mp4"))
        assertTrue(MediaKinds.isSubtitle("clip.en.srt"))
        assertFalse(MediaKinds.isPlayable("clip.en.srt"))
        assertFalse(MediaKinds.isPlayable("noextension"))
    }

    @Test fun clockFormat() {
        assertEquals("0:00", MediaKinds.clock(-5))
        assertEquals("4:07", MediaKinds.clock(247_000))
        assertEquals("1:05:03", MediaKinds.clock(3_903_000))
    }
}

class AudioCoverArtTest {
    @Test fun mp3DownloadsEmbedTheThumbnailAsCoverArt() {
        val r = Engine.buildRequest("https://x", "Audio only (MP3)", File("w"), "", fast = false)
        assertTrue(r.hasOption("--embed-thumbnail"))
        assertEquals("jpg", r.getOption("--convert-thumbnails"))
    }

    @Test fun videosDoNotEmbedThumbnails() {
        assertFalse(Engine.buildRequest("https://x", "720p", File("w"), "", fast = false).hasOption("--embed-thumbnail"))
    }
}
