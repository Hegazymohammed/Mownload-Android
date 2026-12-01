package com.mownload.app

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fix #4: at most 2 progress updates per second per download. */
class ProgressThrottleTest {
    @Test fun firstUpdatePassesThenAtMostTwicePerSecond() {
        val t = ProgressThrottle(500)
        // 20 progress lines in one second (every 50 ms) -> only the ones at 0 ms and 500 ms get through
        val passed = (0 until 1000 step 50).count { t.shouldEmit("a", it.toLong()) }
        assertEquals(2, passed)
    }

    @Test fun eachDownloadHasItsOwnClock() {
        val t = ProgressThrottle(500)
        assertTrue(t.shouldEmit("a", 0))
        assertTrue(t.shouldEmit("b", 10))    // another download isn't held back by "a"
        assertFalse(t.shouldEmit("a", 100))
    }

    @Test fun finishAlwaysPasses() {
        val t = ProgressThrottle(500)
        assertTrue(t.shouldEmit("a", 0))
        assertTrue(t.shouldEmit("a", 10, force = true))   // 100 % is never swallowed
    }

    @Test fun forgetStartsFresh() {
        val t = ProgressThrottle(500)
        t.shouldEmit("a", 0); t.forget("a")
        assertTrue(t.shouldEmit("a", 1))
    }
}

/** Fix #5: many changes -> one file write. */
@OptIn(ExperimentalCoroutinesApi::class)
class DebouncedSaverTest {
    private val dispatcher = StandardTestDispatcher()
    private val scope = TestScope(dispatcher)

    @Test fun tenChangesWriteOnce() {
        var writes = 0
        val s = DebouncedSaver(scope, 1000, dispatcher) { writes++ }
        repeat(10) { s.request() }
        scope.advanceTimeBy(999); scope.runCurrent()
        assertEquals(0, writes)                      // nothing written yet
        scope.advanceTimeBy(2); scope.runCurrent()
        assertEquals(1, writes)                      // exactly one write for all 10 changes
    }

    @Test fun laterChangesGetTheirOwnWrite() {
        var writes = 0
        val s = DebouncedSaver(scope, 1000, dispatcher) { writes++ }
        s.request(); scope.advanceTimeBy(1001); scope.runCurrent()
        s.request(); scope.advanceTimeBy(1001); scope.runCurrent()
        assertEquals(2, writes)
    }

    @Test fun flushWritesNowAndCancelsThePendingWrite() {
        var writes = 0
        val s = DebouncedSaver(scope, 1000, dispatcher) { writes++ }
        s.request()
        s.flush()
        assertEquals(1, writes)
        scope.advanceTimeBy(2000); scope.runCurrent()
        assertEquals(1, writes)                      // the scheduled one doesn't write a second time
    }

    @Test fun aFailingWriteDoesNotCrash() {
        val s = DebouncedSaver(scope, 10, dispatcher) { error("disk full") }
        s.request(); scope.advanceTimeBy(20); scope.runCurrent()
        s.flush()   // no exception escapes
    }
}
