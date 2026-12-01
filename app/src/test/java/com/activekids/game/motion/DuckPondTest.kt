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
                    val controls = DuckControls(0.38f, 0.28f, 0.2f, 0.22f)
                    assertNull(controls.update(MotionPose(left, right, hip, size)))
                    assertEquals(zone, controls.aim)
                }
            }
        }
    }

    @Test fun eitherFootOrHipDirectionFiresOnceAfterCentering() {
        val controls = DuckControls(0.38f, 0.28f, 0.2f, 0.22f)
        fun frame(leftLift: Int = 0, rightLift: Int = 0, bump: Int = 0, armUp: Boolean = false): DuckShotMove? {
            val hip = Point(500f + bump, 500f)
            val shoulder = Point(hip.x, 300f)
            val aim = Arm(shoulder, Point(hip.x + 100f, 390f))
            val other = Arm(shoulder, if (armUp) Point(hip.x, 180f) else hip)
            fun leg(x: Float, lift: Int) = Leg(hip, null, Point(x, 700f - lift))
            return controls.update(MotionPose(aim, other, hip, 200f, leg(445f, leftLift), leg(555f, rightLift)))
        }
        assertNull(frame(leftLift = 60))
        assertNull(frame())
        repeat(3) { assertNull(frame(armUp = true)); assertNull(frame()) }
        assertEquals(DuckShotMove.KICK, frame(leftLift = 60))
        assertNull(frame(leftLift = 60))
        assertNull(frame())
        assertEquals(DuckShotMove.KICK, frame(rightLift = 60))
        for (side in listOf(-60, 60)) {
            assertNull(frame())
            assertEquals(DuckShotMove.HIP_BUMP, frame(bump = side))
            assertEquals(8, controls.aim)
            assertNull(frame(bump = side))
        }
        assertNull(frame())
        assertNull(controls.update(null))
        assertNull(frame(bump = 60))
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
