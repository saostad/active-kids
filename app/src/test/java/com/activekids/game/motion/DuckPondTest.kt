package com.activekids.game.motion

import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class DuckPondTest {
    @Test fun eitherArmCanAimInEveryZoneAtDifferentBodySizes() {
        for (size in listOf(80f, 210f)) {
            val shoulder = Point(500f, 300f)
            val down = Arm(shoulder, Point(500f, 300f + size))
            for (zone in 0..2) {
                val raised = Arm(shoulder, Point(500f + (zone - 1) * size, 300f - size))
                for ((left, right) in listOf(down to raised, raised to down)) {
                    assertEquals(zone, MotionPose(left, right, shoulder, size).duckZone(0.38f))
                }
            }
            assertNull(MotionPose(down, down, shoulder, size).duckZone(0.38f))
        }
    }

    @Test fun holdSurvivesBriefLostFrameAndTagsExactlyOnce() {
        val flight = DuckFlight(4000, 450, Random(3))
        val target = flight.lane
        assertFalse(flight.advance(350, target))
        assertFalse(flight.advance(50, null))
        assertTrue(flight.advance(150, target))
        assertFalse(flight.advance(450, target))
        assertNotEquals(target, flight.lane)
        assertEquals(0, flight.escaped)
        assertFalse(flight.advance(4000, target))
        assertEquals(1, flight.escaped)
    }
}
