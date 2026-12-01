package com.activekids.game.motion

import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class DuckPondTest {
    @Test fun eitherArmCanAimInEveryZoneAtDifferentBodySizes() {
        for (size in listOf(80f, 210f)) {
            val shoulder = Point(500f, 300f)
            val down = Arm(shoulder, Point(500f, 300f + size))
            val hip = Point(500f, 300f + size)
            for (zone in 0..8) {
                val raised = Arm(shoulder, Point(500f + (zone % 3 - 1) * size, 300f + (zone / 3 - 1) * size * 0.65f))
                for ((left, right) in listOf(down to raised, raised to down)) {
                    assertEquals(zone, MotionPose(left, right, hip, size).duckZone(0.38f, 0.28f))
                }
            }
            assertNull(MotionPose(down, down, hip, size).duckZone(0.38f, 0.28f))
        }
    }

    @Test fun holdSurvivesBriefLostFrameAndTagsExactlyOnce() {
        val flight = DuckFlight(4000, 450, Random(3))
        flight.advance(2000, null)
        val target = flight.lane
        assertFalse(flight.advance(350, target))
        assertFalse(flight.advance(50, null))
        assertTrue(flight.advance(150, target))
        assertFalse(flight.advance(450, target))
        assertFalse(flight.tagged)
        assertEquals(0, flight.escaped)
        assertFalse(flight.advance(4000, null))
        assertEquals(1, flight.escaped)
    }

    @Test fun flightCrossesCellsAndAllNineCanBeTagged() {
        val flight = DuckFlight(2000, 1050, Random(19))
        val taggedCells = mutableSetOf<Int>()
        var crossed = false
        repeat(250) {
            val first = flight.lane
            while (flight.age < 950) flight.advance(10, null)
            crossed = crossed || first != flight.lane
            val cell = flight.lane
            var hit = false
            repeat(105) { if (flight.advance(10, cell)) hit = true }
            assertTrue(hit)
            taggedCells += cell
        }
        assertTrue(crossed)
        assertEquals((0..8).toSet(), taggedCells)
        assertEquals(0, flight.escaped)
    }
}
