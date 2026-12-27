package com.activekids.display

import org.junit.Assert.assertEquals
import org.junit.Test

class PictureLineTest {
    private val period = 1_000f / 60f

    /** A display with [waiting] pictures in line. Each one left out shortens the line, if there is one. */
    private fun run(waiting: Int, checks: Int, shortens: Boolean = true, periodMs: Float = period): Pair<Int, Int> {
        val line = PictureLine()
        var length = waiting
        var leftOut = 0
        repeat(checks) {
            line.taken(periodMs * (0.9f + length), periodMs)
            if (line.takeLeaveOut()) {
                leftOut++
                if (shortens && length > 0) length--
            }
        }
        return length to leftOut
    }

    @Test
    fun emptiesTheLineAndLeavesOutNoMoreThanNeeded() {
        assertEquals(0 to 0, run(waiting = 0, checks = 50))
        assertEquals(0 to 1, run(waiting = 1, checks = 50))
        assertEquals(0 to 2, run(waiting = 2, checks = 50))
    }

    @Test
    fun givesUpOnADisplayThatIsSlowByItself() {
        assertEquals(3, run(waiting = 1, checks = 50, shortens = false).second)
    }

    @Test
    fun aSingleSlowPictureIsNotALine() {
        val line = PictureLine()
        repeat(20) {
            line.taken(if (it % 3 == 0) 40f else 15f, period)
            assertEquals(false, line.takeLeaveOut())
        }
    }

    @Test
    fun leavesFastDisplaysAlone() = assertEquals(0, run(waiting = 2, checks = 50, periodMs = 8.3f).second)
}
