package com.brycewg.rememos.ui.shell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NavigationBarScrollTrackerTest {
    @Test
    fun accumulatesSameDirectionUntilThreshold() {
        val tracker = NavigationBarScrollTracker(thresholdPx = 24f)
        assertNull(tracker.onVerticalScroll(-10f))
        assertNull(tracker.onVerticalScroll(-13f))
        assertEquals(false, tracker.onVerticalScroll(-1f))
    }

    @Test
    fun scrollDownShowsBar() {
        val tracker = NavigationBarScrollTracker(thresholdPx = 24f)
        assertNull(tracker.onVerticalScroll(12f))
        assertEquals(true, tracker.onVerticalScroll(12f))
    }

    @Test
    fun changingDirectionClearsAccumulator() {
        val tracker = NavigationBarScrollTracker(thresholdPx = 24f)
        assertNull(tracker.onVerticalScroll(-20f))
        assertNull(tracker.onVerticalScroll(20f))
        assertNull(tracker.onVerticalScroll(-20f))
        assertEquals(true, tracker.onVerticalScroll(24f))
    }

    @Test
    fun resetClearsPartialAccumulation() {
        val tracker = NavigationBarScrollTracker(thresholdPx = 24f)
        assertNull(tracker.onVerticalScroll(-20f))
        tracker.reset()
        assertNull(tracker.onVerticalScroll(-20f))
        assertEquals(false, tracker.onVerticalScroll(-4f))
    }

    @Test
    fun zeroDeltaAndNonPositiveThresholdAreIgnored() {
        val tracker = NavigationBarScrollTracker(thresholdPx = 24f)
        assertNull(tracker.onVerticalScroll(0f))
        val disabled = NavigationBarScrollTracker(thresholdPx = 0f)
        assertNull(disabled.onVerticalScroll(-100f))
    }
}
