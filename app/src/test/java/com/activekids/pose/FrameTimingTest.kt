package com.activekids.pose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameTimingTest {
    @Test
    fun `a frame is released once by its own result and never by an older one`() {
        val released = mutableListOf<Long>()
        val hold = FrameHold()
        hold.hold(100L) { released += 100L }
        assertFalse(hold.finish(60L))
        assertEquals(emptyList<Long>(), released)
        assertTrue(hold.finish(100L))
        assertFalse(hold.finish(100L))
        assertEquals(listOf(100L), released)
    }

    @Test
    fun `starting another frame or shutting down never leaves a frame open`() {
        val released = mutableListOf<Long>()
        val hold = FrameHold()
        hold.hold(1L) { released += 1L }
        hold.hold(2L) { released += 2L }
        assertEquals(listOf(1L), released)
        hold.releaseAll()
        hold.releaseAll()
        assertEquals(listOf(1L, 2L), released)
    }

    @Test
    fun `capture time is read from either camera clock`() {
        val uptime = 50_000_000_000L
        val slept = 7_000_000_000_000L
        val age = 45_000_000L
        assertEquals(49_955L, CaptureClock.toUptimeMs(uptime - age, uptime, uptime + slept))
        assertEquals(49_955L, CaptureClock.toUptimeMs(uptime + slept - age, uptime, uptime + slept))
        assertNull(CaptureClock.toUptimeMs(0L, uptime, uptime + slept))
    }

    @Test
    fun `the fast camera range keeps its low end for dark rooms`() {
        val pixel = listOf(15 to 15, 15 to 24, 24 to 24, 15 to 30, 24 to 30, 30 to 30, 15 to 60, 60 to 60)
        assertEquals(15 to 60, CameraSpeed.pick(pixel, 60))
        assertEquals(15 to 30, CameraSpeed.pick(pixel, 30))
        assertEquals(10 to 30, CameraSpeed.pick(listOf(10 to 30, 15 to 30), 60))
        assertNull(CameraSpeed.pick(emptyList(), 60))
    }
}
