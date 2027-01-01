package com.activekids.game.motion

import org.junit.Assert.*
import org.junit.Test

class ChapterMechanicsTest {
    private fun pose(shift: Float, raised: Boolean = false): MotionPose {
        val y = if (raised) 300f else 570f
        return MotionPose(Arm(Point(900f + shift, 450f), Point(800f + shift, y)),
            Arm(Point(1020f + shift, 450f), Point(1120f + shift, y)), Point(960f, 650f), 200f)
    }

    @Test fun flagsLeaveTheFencesClearAndOneHandCannotCollectTwice() {
        for (cue in listOf(1000L, 2600L, 4000L)) {
            val flags = BridleFlags(HorseJumpCourse.FENCES, cue)
            assertTrue(flags.crossings.isNotEmpty())
            for (time in flags.crossings) {
                assertTrue(HorseJumpCourse.FENCES.all {
                    kotlin.math.abs(time - (it.takeoffMs / HorseJumpCourse.PLAYBACK_SPEED).toLong()) > cue
                })
                assertFalse(flags.collect(time, null))
                assertFalse(flags.collect(time, pose(0f)))
                assertTrue(flags.collect(time, pose(0f, true)))
                assertFalse(flags.collect(time, pose(0f, true)))
            }
        }
    }

    @Test fun reflectedCoasterBendsKeepFilmTimeAndNeedTheSecondGesture() {
        for (n in 1..33) {
            val normal = CoasterCourse.cue(n)
            val reversed = CoasterCourse.cue(n, true)
            assertEquals(normal.targetMs, reversed.targetMs)
            if (normal.action == CoasterAction.LEAN_LEFT) assertEquals(CoasterAction.LEAN_RIGHT, reversed.action)
            if (normal.action == CoasterAction.LEAN_RIGHT) assertEquals(CoasterAction.LEAN_LEFT, reversed.action)
        }
        val ride = CoasterRushLogic(switchback = true)
        ride.advance(3600L, mapOf(0 to pose(0f, true)))
        assertEquals(0, ride.advance(4800L, mapOf(0 to pose(55f))).single())
        assertTrue(ride.advance(16L, mapOf(0 to pose(55f, true))).single() > 0)
    }

    @Test fun fruitCutMatchesEitherDirectionButNotThePerpendicularOrAnIdleHand() {
        val f = FruitEntity(1, FruitKind.APPLE, 300f, 400f, 0f, 0f, verticalCut = true)
        assertTrue(f.followsGrain(1f, -30f))
        assertTrue(f.followsGrain(1f, 30f))
        assertFalse(f.followsGrain(0f, 0f))
        assertFalse(f.followsGrain(30f, 2f))
        assertTrue(f.copy(verticalCut = false).followsGrain(30f, 2f))
        assertFalse(f.copy(verticalCut = null).followsGrain(1f, -30f))
    }

    @Test fun skippingCrossTouchesTheGrassThenReboundsToTheGlove() {
        val shot = SoccerShot(0, 370f, 710f, 1440f, 840f, 120f, 0f, 2250f, false, skips = true)
        val bounce = shot.copy(progress = shot.bounceAt)
        assertEquals(bounce.shadowPoint().y, bounce.currentPoint().y + bounce.radiusAt(bounce.progress), .01f)
        for (p in listOf(.2f, .5f, .9f)) {
            val frame = shot.copy(progress = p)
            assertTrue(frame.currentPoint().y + frame.radiusAt(p) < frame.shadowPoint().y)
        }
        assertEquals(shot.targetY, shot.pointAtProgress(1f).y, .01f)
    }
}
