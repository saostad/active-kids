package com.activekids.display

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ceil
import kotlin.math.max

class PictureQueueTest {
    private val period = 1_000f / 60f

    /**
     * A display that takes one picture per signal out of a queue of at most [places]. Making a picture takes
     * [workMs], or longer now and then. Returns the average wait on screen in the first and the last second.
     */
    private fun run(seconds: Int, workMs: (Int) -> Float, places: Int = 3, watched: Boolean = true): Triple<Float, Float, Int> {
        val queue = PictureQueue(period)
        val waits = ArrayList<Float>()
        var shownAt = -1_000f
        val shown = ArrayDeque<Float>()
        var leftOut = 0
        var leaveOut = false
        for (i in 0 until seconds * 60) {
            val start = i * period
            if (leaveOut) {
                leaveOut = false
                leftOut++
                continue
            }
            while (shown.isNotEmpty() && shown.first() <= start) shown.removeFirst()
            // Handing over waits until the display has taken a picture out.
            val free = if (shown.size >= places) shown[shown.size - places] else start
            val done = max(start, free) + workMs(i)
            shownAt = max(shownAt + period, ceil(done / period) * period)
            shown.addLast(shownAt)
            waits += shownAt - start
            leaveOut = queue.finished(start.toLong(), done - start, done - start - 3f) && watched
        }
        return Triple(waits.take(60).average().toFloat(), waits.takeLast(60).average().toFloat(), leftOut)
    }

    @Test
    fun oneSlowPictureNoLongerDelaysEverythingAfterIt() {
        val hiccup = { i: Int -> if (i in 20..21) 45f else 5f }
        val (_, stuck, _) = run(6, hiccup, watched = false)
        val (_, drained, leftOut) = run(6, hiccup)
        assertTrue("The queue stays full by itself: $stuck ms", stuck > 40f)
        assertTrue("$drained ms", drained < 34f)
        assertTrue("$leftOut pictures left out", leftOut in 1..4)
        // The same when the queue has only two places and fills up.
        val (_, full, _) = run(6, hiccup, places = 2)
        assertTrue("$full ms", full < 34f)
    }

    @Test
    fun smoothOrSlowPicturesAreLeftAlone() {
        assertEquals(0, run(6, { 5f }).third)
        // A phone that needs 30 ms for each picture has no queue; dropping some would only make it worse.
        val queue = PictureQueue(period)
        assertTrue((0 until 300).none { queue.finished(it * 33L, 34f, 26f) })
    }

    @Test
    fun aQueueThatCannotBeEmptiedCostsFewPictures() {
        val queue = PictureQueue(period)
        val leftOut = (0 until 3_600).count { queue.finished((it * period).toLong(), 60f, 14f) }
        assertTrue("$leftOut in a minute", leftOut in 4..60)
        assertEquals(60f, queue.delayMs, 0f)
        assertEquals(60, queue.perSecond)
    }
}
