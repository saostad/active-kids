package com.activekids.game.motion

import com.activekids.settings.AppSettings
import org.junit.Assert.*
import org.junit.Test

class StreetAmmoTest {
    @Test fun oneKickCanWaitForTheLastPartOfReloadButCannotChangeLanesOrFireTwice() {
        val trigger = StreetTrigger(300)
        assertFalse(trigger.fire(0, 1, true, false, 301))
        assertFalse(trigger.pending)
        assertFalse(trigger.fire(10, 1, true, false, 300))
        assertTrue(trigger.pending)
        assertFalse(trigger.fire(80, 1, true, false, 230))
        assertTrue(trigger.fire(310, 1, false, false, 0))
        assertFalse(trigger.fire(311, 1, false, false, 0))
        for (side in listOf(-1, null)) {
            assertFalse(trigger.fire(400, 1, true, false, 100))
            assertFalse(trigger.fire(500, side, false, false, 0))
            assertFalse(trigger.fire(550, 1, false, false, 0))
        }
        trigger.fire(600, 0, true, false, 200)
        assertFalse(trigger.fire(950, 0, false, false, 0))
        assertTrue(trigger.fire(1000, 0, true, false, 0))
    }
    private val settings = AppSettings(zombieReserve = 4, zombieReloadSeconds = 1f)

    @Test fun manualReloadTakesTimeAndTransfersOnlyMissingShells() {
        val ammo = StreetAmmo(settings.copy(zombieManualReload = true), emergency = false)
        assertTrue(ammo.consume())
        assertNull(ammo.advance(500, jumped = false))
        assertEquals(StreetAmmo.Event.STARTED, ammo.advance(16, jumped = true))
        assertFalse(ammo.consume())
        assertNull(ammo.advance(999, jumped = false))
        assertEquals(1, ammo.loaded)
        assertEquals(StreetAmmo.Event.READY, ammo.advance(1, jumped = false))
        assertEquals(2, ammo.loaded)
        assertEquals(3, ammo.spare)
    }

    @Test fun automaticReloadStartsWhenEmptyWithoutAHop() {
        val ammo = StreetAmmo(settings, emergency = false)
        assertTrue(ammo.consume())
        assertNull(ammo.advance(16, jumped = true))
        assertTrue(ammo.consume())
        assertEquals(StreetAmmo.Event.STARTED, ammo.advance(16, jumped = false))
        assertEquals(StreetAmmo.Event.READY, ammo.advance(1000, jumped = false))
        assertEquals(2, ammo.loaded)
        assertEquals(2, ammo.spare)
    }

    @Test fun manualReloadStillRequiresAHopOnEasy() {
        val ammo = StreetAmmo(settings.copy(zombieManualReload = true), emergency = true)
        repeat(2) { assertTrue(ammo.consume()) }
        assertNull(ammo.advance(1000, jumped = false))
        assertEquals(StreetAmmo.Event.STARTED, ammo.advance(16, jumped = true))
    }

    @Test fun onlyEasyCreatesEmergencyShellsAndAutoReloadWorks() {
        val tinyReserve = settings.copy(zombieReserve = 0)
        val easy = StreetAmmo(tinyReserve, emergency = true)
        val hard = StreetAmmo(tinyReserve, emergency = false)
        for (ammo in listOf(easy, hard)) {
            assertTrue(ammo.consume())
            assertTrue(ammo.consume())
            assertFalse(ammo.consume())
            assertTrue(ammo.dry)
        }
        assertNull(hard.advance(2000, jumped = true))
        assertEquals(StreetAmmo.Event.EMERGENCY, easy.advance(10, jumped = false))
        assertEquals(StreetAmmo.Event.STARTED, easy.advance(10, jumped = false))
        assertEquals(StreetAmmo.Event.READY, easy.advance(1000, jumped = false))
        assertEquals(2, easy.loaded)
        assertEquals(0, easy.spare)
        hard.supply(6)
        assertEquals(6, hard.spare)
    }
    @Test fun oneFootKickAndHipMovementDoNotReloadButTwoFootHopDoes() {
        val jump = StreetReloadJump(.1f)
        fun pose(leftLift: Float, rightLift: Float, hipY: Float = 650f): MotionPose {
            val hip = Point(500f, hipY)
            val arm = Arm(Point(450f, 450f), Point(350f, 450f))
            return MotionPose(arm, arm, hip, 200f,
                Leg(hip, null, Point(450f, 950f - leftLift)),
                Leg(hip, null, Point(550f, 950f - rightLift)))
        }
        assertFalse(jump.update(16, 16, pose(0f, 0f)))
        assertFalse(jump.update(32, 16, pose(100f, 0f)))
        assertFalse(jump.update(48, 16, pose(0f, 0f, 600f)))
        assertTrue(jump.update(64, 16, pose(23f, 34f)))
        assertTrue(jump.airborne)
        assertFalse(jump.update(80, 16, pose(30f, 40f)))
        assertFalse(jump.update(96, 16, pose(0f, 0f)))
        assertFalse(jump.airborne)
        assertTrue(jump.update(112, 16, pose(28f, 30f)))
    }

}
