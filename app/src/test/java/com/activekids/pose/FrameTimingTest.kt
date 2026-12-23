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
    fun `the camera holds its frame rate and keeps a slower range for dark rooms`() {
        val pixel = listOf(15 to 15, 15 to 24, 24 to 24, 15 to 30, 24 to 30, 30 to 30, 15 to 60, 60 to 60)
        assertEquals(60 to 60, CameraSpeed.steady(pixel, 60))
        assertEquals(30 to 30, CameraSpeed.steady(pixel, 30))
        assertEquals(15 to 60, CameraSpeed.darkRoom(pixel, 60))
        assertEquals(15 to 30, CameraSpeed.darkRoom(pixel, 30))
        assertEquals(15 to 30, CameraSpeed.steady(listOf(10 to 30, 15 to 30), 60))
        assertNull(CameraSpeed.steady(emptyList(), 60))
    }

    @Test
    fun `the camera slows down only in a room that stays dark`() {
        val watch = CameraSpeed.LightWatch(fastFrameNs = 16_000_000L)
        var now = 0L
        fun hold(iso: Int, exposureMs: Long, ms: Long): Int {
            var changes = 0
            repeat((ms / 16).toInt()) {
                now += 16
                if (watch.update(iso, exposureMs * 1_000_000L, isoLimit = 1600, nowMs = now)) changes++
            }
            return changes
        }
        assertEquals("Lit room", 0, hold(iso = 200, exposureMs = 12, ms = 10_000))
        assertEquals("Shadow", 0, hold(iso = 1600, exposureMs = 16, ms = 1_000))
        assertEquals(0, hold(iso = 300, exposureMs = 16, ms = 100))
        assertEquals(1, hold(iso = 1600, exposureMs = 16, ms = 3_000))
        assertTrue(watch.dark)
        assertEquals("Slower exposures halve the gain without meaning more light", 0, hold(iso = 800, exposureMs = 32, ms = 10_000))
        assertEquals("Lights on", 1, hold(iso = 200, exposureMs = 32, ms = 3_000))
        assertFalse(watch.dark)
    }
}
