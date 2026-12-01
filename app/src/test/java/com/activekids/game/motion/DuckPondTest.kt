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
                    val controls = DuckControls(0.38f, 0.28f)
                    assertFalse(controls.update(MotionPose(left, right, hip, size)))
                    assertEquals(zone, controls.aim)
                }
            }
        }
    }

    @Test fun aimingNeverFiresAndTheOtherHandFiresOncePerLift() {
        val controls = DuckControls(0.38f, 0.28f)
        val shoulder = Point(500f, 300f)
        val hip = Point(500f, 500f)
        val low = Arm(shoulder, hip)
        val sight = Arm(shoulder, Point(600f, 390f))
        val high = Arm(shoulder, Point(500f, 180f))
        val middle = Arm(shoulder, shoulder)
        val missing = Arm(shoulder, null)
        fun frame(trigger: Arm, aim: Arm = sight) = controls.update(MotionPose(aim, trigger, hip, 200f))
        assertFalse(frame(high, high))
        repeat(100) { assertFalse(frame(low)) }
        assertTrue(frame(high))
        assertEquals(8, controls.aim)
        assertFalse(frame(high))
        assertFalse(frame(middle))
        assertFalse(frame(high))
        assertFalse(frame(low))
        assertFalse(frame(missing))
        assertFalse(frame(high))
        assertFalse(frame(low))
        assertFalse(controls.update(null))
        assertFalse(frame(high))
        assertFalse(frame(low))
        assertTrue(frame(high))
        assertFalse(frame(low, low))
        assertFalse(frame(sight, low))
        assertTrue(frame(sight, high))
        assertEquals(8, controls.aim)
    }

    @Test fun flightCrossesCellsAndAllNineCanBeTagged() {
        val flight = DuckFlight(2000, 1050, Random(19))
        val taggedCells = mutableSetOf<Int>()
        var crossed = false
        repeat(250) {
            val first = flight.lane
            while (flight.age < 950) flight.advance(10)
            crossed = crossed || first != flight.lane
            val cell = flight.lane
            assertTrue(flight.shoot(cell))
            assertFalse(flight.shoot(cell))
            flight.advance(1050)
            taggedCells += cell
        }
        assertTrue(crossed)
        assertEquals((0..8).toSet(), taggedCells)
        assertEquals(0, flight.escaped)
    }

    @Test fun missConsumesOneBubbleAndPlayerCanRetryTheSameCell() {
        val flight = DuckFlight(4000, 100, Random(4), assisted = false, capacity = 2)
        val wrongRow = (flight.lane + 3) % 9
        flight.advance(100)
        assertFalse(flight.shoot(wrongRow))
        assertEquals(1, flight.shots)
        assertEquals(1, flight.ammo)
        flight.advance(200)
        assertEquals(1, flight.ammo)
        assertFalse(flight.shoot(wrongRow))
        assertEquals(0, flight.ammo)
        assertFalse(flight.shoot(flight.lane))
        assertEquals(2, flight.shots)
        flight.advance(3700)
        assertEquals(2, flight.ammo)
        assertEquals(0, flight.impacts)
    }

    @Test fun lastBubbleCanStillHitTheDisplayedTarget() {
        val flight = DuckFlight(4000, 100, Random(7), assisted = false, capacity = 1)
        flight.advance(2000)
        val cell = flight.lane
        assertTrue(flight.onTarget(cell))
        assertTrue(flight.shoot(cell))
        assertEquals(0, flight.ammo)
        assertFalse(flight.onTarget(cell))
    }

    @Test fun ducksFlyOffscreenAndOnlyAnIncomingBalloonCostsAHeart() {
        val flight = DuckFlight(4000, 200, Random(9), assisted = false, capacity = 3, balloonInterval = 2)
        val start = flight.x
        flight.advance(2000)
        val middle = flight.x
        flight.advance(1999)
        assertTrue(flight.x < 0f || flight.x > 1920f)
        assertEquals(kotlin.math.abs(middle - start), kotlin.math.abs(flight.x - middle), 2f)
        flight.advance(1)
        assertTrue(flight.balloon)
        assertEquals(0, flight.impacts)
        flight.advance(4000)
        assertEquals(1, flight.impacts)
        flight.advance(4000)
        assertTrue(flight.balloon)
        assertTrue(flight.shoot(flight.lane))
        flight.advance(200)
        assertEquals(1, flight.impacts)
    }
}
