package com.mownload.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Version comparison decides whether the "new version available" banner appears. */
class UpdaterTest {

    @Test fun newerVersionsAreDetected() {
        assertTrue(Updater.isNewer("1.2.1", "1.2.0"))
        assertTrue(Updater.isNewer("1.3.0", "1.2.9"))
        assertTrue(Updater.isNewer("2.0.0", "1.9.9"))
    }

    @Test fun comparesNumbersNotText() {
        assertTrue(Updater.isNewer("1.10.0", "1.9.0"))   // "1.10" > "1.9" even though "1" < "9" as text
    }

    @Test fun sameOrOlderIsNotAnUpdate() {
        assertFalse(Updater.isNewer("1.2.0", "1.2.0"))
        assertFalse(Updater.isNewer("1.1.9", "1.2.0"))
    }

    @Test fun missingPartsCountAsZero() {
        assertFalse(Updater.isNewer("1.2", "1.2.0"))
        assertTrue(Updater.isNewer("1.2.1", "1.2"))
    }

    @Test fun ignoresSuffixes() {
        assertFalse(Updater.isNewer("1.2.0-beta", "1.2.0"))
    }
}
