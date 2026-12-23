package com.brycewg.rememos.ui.shell

/**
 * Accumulates vertical scroll distance in one direction before toggling the floating navigation
 * bar. Compose passes consumed.y in the standard nested-scroll sign convention:
 * negative = content scrolls forward (finger swipes up) -> hide the bar;
 * positive = content scrolls backward (finger swipes down) -> show the bar.
 *
 * The tracker only reacts when the accumulated same-direction distance reaches [thresholdPx].
 * Changing direction clears the accumulator so tiny jitters never toggle the bar.
 */
class NavigationBarScrollTracker(private val thresholdPx: Float) {
    private var direction: Int = 0 // -1 hide, +1 show, 0 idle
    private var accumulatedPx: Float = 0f

    /** Returns the desired visibility when the threshold is crossed, otherwise null. */
    fun onVerticalScroll(deltaY: Float): Boolean? {
        if (deltaY == 0f || thresholdPx <= 0f) return null
        val nextDirection = if (deltaY < 0f) -1 else 1
        if (nextDirection != direction) {
            direction = nextDirection
            accumulatedPx = 0f
        }
        accumulatedPx += kotlin.math.abs(deltaY)
        if (accumulatedPx < thresholdPx) return null
        accumulatedPx = 0f
        return nextDirection > 0
    }

    fun reset() {
        direction = 0
        accumulatedPx = 0f
    }
}
