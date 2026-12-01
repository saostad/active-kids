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

    @Test fun missedShotConsumesOneBubbleAndRequiresNewAimToFireAgain() {
        val flight = DuckFlight(4000, 100, Random(4), assisted = false, capacity = 2)
        val wrongRow = (flight.lane + 3) % 9
        assertFalse(flight.advance(100, wrongRow))
        assertEquals(1, flight.shots)
        assertEquals(1, flight.ammo)
        flight.advance(100, wrongRow)
        assertEquals(1, flight.ammo)
        flight.advance(100, (wrongRow + 1) % 3 + wrongRow / 3 * 3)
        assertEquals(0, flight.ammo)
        flight.advance(3700, null)
        assertEquals(2, flight.ammo)
        assertEquals(0, flight.impacts)
    }

    @Test fun ducksFlyOffscreenAndOnlyAnIncomingBalloonCostsAHeart() {
        val flight = DuckFlight(4000, 200, Random(9), assisted = false, capacity = 3, balloonInterval = 2)
        val start = flight.x
        flight.advance(2000, null)
        val middle = flight.x
        flight.advance(1999, null)
        assertTrue(flight.x < 0f || flight.x > 1920f)
        assertEquals(kotlin.math.abs(middle - start), kotlin.math.abs(flight.x - middle), 2f)
        flight.advance(1, null)
        assertTrue(flight.balloon)
        assertEquals(0, flight.impacts)
        flight.advance(4000, null)
        assertEquals(1, flight.impacts)
        flight.advance(4000, null)
        assertTrue(flight.balloon)
        assertTrue(flight.advance(200, flight.lane))
        flight.advance(200, null)
        assertEquals(1, flight.impacts)
    }
}
