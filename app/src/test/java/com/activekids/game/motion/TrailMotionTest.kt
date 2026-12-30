package com.activekids.game.motion

import kotlin.math.PI
import org.junit.Assert.*
import org.junit.Test

class TrailMotionTest {
    @Test
    fun aLateCameraFrameShowsLiftAtOnceButCannotTurnOneJumpIntoTwo() {
        assertEquals(0f, TrailMotion.hop(0f, 0, 600), 0f)
        assertTrue(TrailMotion.hop(0f, 66, 600) > 0f)
        var previous = 0f
        for (n in 0..100) {
            val t = n / 100f
            val h = TrailMotion.hop(t, 120, 400)
            if (n <= 50) assertTrue(h >= previous) else assertEquals(TrailMotion.arc(t), h, 0f)
            previous = h
        }
        assertEquals(0f, previous, 0f)
    }

    @Test
    fun takeoffAndLandingAreUprightWithTheTuckHalfwayAcross() {
        assertEquals(0f, TrailMotion.arc(0f), 0f)
        assertEquals(1f, TrailMotion.arc(.5f), 0f)
        assertEquals(0f, TrailMotion.arc(1f), 0f)
        assertEquals(0f, TrailMotion.flip(0f), 0f)
        assertEquals(PI.toFloat(), TrailMotion.flip(.5f), .0001f)
        assertEquals(2f * PI.toFloat(), TrailMotion.flip(1f), .0001f)
        assertTrue(TrailMotion.flip(.25f) < PI / 2)
        assertEquals(0f, TrailMotion.recoil(0f), 0f)
        assertEquals(0f, TrailMotion.recoil(1f), 0f)
        assertTrue(TrailMotion.recoil(.25f) > -TrailMotion.recoil(.75f))
    }

    @Test
    fun fallingObjectsAccelerateBeforeContactAndLoseEnergyAtEveryBounce() {
        fun height(seconds: Float) = TrailMotion.bounce(seconds, 8f, 0f, 16f, .5f)
        assertEquals(8f, height(0f), 0f)
        assertEquals(6f, height(.5f), .0001f)
        assertEquals(0f, height(1f), .0001f)
        assertEquals(2f, height(1.5f), .0001f)
        assertEquals(.5f, height(2.25f), .0001f)
        assertEquals(0f, height(3f), .0001f)
        assertEquals(0f, TrailMotion.fallingHeight(0f, 100f, 9f), .0001f)
        for (ms in 0..3000 step 8) assertTrue(height(ms / 1000f) >= 0f)
    }

    @Test
    fun allThreeWeaponsTouchTheRoadAtEveryAvailableScale() {
        for (percent in 60..110 step 5) {
            val scale = percent / 100f
            assertEquals(.53f * scale, TrailMotion.roadHeight(TrailThrow.BALL, scale), .001f)
            assertEquals(.54f * scale, TrailMotion.roadHeight(TrailThrow.ROCKET, scale), .001f)
            assertEquals(.01f * scale, TrailMotion.roadHeight(TrailThrow.BOMB, scale), .001f)
        }
        for (target in listOf(-2f, 0f, 2f)) {
            assertEquals(target, TrailMotion.kickSide(0f, target, 1f, .9f), .001f)
        }
    }
}
