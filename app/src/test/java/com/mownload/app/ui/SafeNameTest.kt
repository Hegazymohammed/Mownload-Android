package com.mownload.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** Playlist folder names must be valid on every phone / SD card file system. */
class SafeNameTest {

    @Test fun replacesForbiddenCharacters() {
        assertEquals("AC_DC_ Live _ Best_", MainViewModel.safeName("AC/DC: Live | Best?"))
    }

    @Test fun trimsDotsAndSpaces() {
        assertEquals("My playlist", MainViewModel.safeName("  My playlist...  "))
    }

    @Test fun emptyBecomesUntitled() {
        assertEquals("Untitled", MainViewModel.safeName("   "))
    }

    @Test fun keepsArabicAndLimitsLength() {
        assertEquals("قائمة التشغيل", MainViewModel.safeName("قائمة التشغيل"))
        assertEquals(120, MainViewModel.safeName("a".repeat(300)).length)
    }
}
