package com.activekids.game.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FreezeGrooveTest {
    private val rest = MotionPose(Arm(Point(800f, 400f), Point(725f, 620f)),
        Arm(Point(1000f, 400f), Point(1075f, 620f)), Point(900f, 620f), 220f)
    private val reach = rest.copy(left = rest.left.copy(hand = Point(715f, 280f)),
        right = rest.right.copy(hand = Point(1085f, 280f)))

    @Test
    fun theVocalKeepsItsPlaceAcrossTheSilentInterval() {
        val game = FreezeDanceLogic(3750, 2000, .4f, 200)
        game.advance(3750, emptyMap())
        assertFalse(game.requestMusic(0))
        assertEquals(3750L, game.dancedMs)
        game.advance(1800, emptyMap())
        assertEquals(3750L, game.dancedMs)
        game.advance(250, emptyMap())
        assertTrue(game.requestMusic(0))
        assertEquals(3800L, game.dancedMs)
    }

    @Test
    fun aStationaryPlayerWithTrackingJitterCannotFarmAFreezeAtAnySampleRate() {
        for (frame in listOf(8L, 16L, 32L, 40L)) {
            val game = FreezeDanceLogic(4000, 2000, .4f, 200)
            repeat((4000 / frame).toInt()) {
                val noise = if (it % 2 == 0) 4f else -4f
                game.advance(frame, mapOf(0 to rest.copy(left = rest.left.copy(hand = Point(725f + noise, 620f)))))
            }
            assertFalse("Jitter became energy at $frame ms", game.isSuperFreeze(0))
            assertTrue(game.advance(2000, mapOf(0 to rest)).isEmpty())
        }
    }

    @Test
    fun joiningDuringBrakingDoesNotEarnThePreviousDance() {
        val game = FreezeDanceLogic(2000, 1500, .4f, 200, reactionMs = 350)
        game.advance(1000, mapOf(0 to rest))
        game.advance(1000, mapOf(0 to reach))
        val both = mapOf(0 to reach, 1 to rest)
        game.advance(400, both)
        assertEquals(listOf(0), game.advance(1100, both))
    }

    @Test
    fun anUnseenSwingCannotBridgeAnAbsence() {
        val game = FreezeDanceLogic(2000, 1500, .4f, 200)
        game.advance(200, mapOf(0 to rest))
        game.advance(1300, emptyMap())
        game.advance(500, mapOf(0 to reach))
        assertFalse(game.isSuperFreeze(0))
        assertTrue(game.advance(1500, mapOf(0 to reach)).isEmpty())
    }

    @Test
    fun movingOnlyAnAnkleAfterLockBreaksThePose() {
        val game = FreezeDanceLogic(2000, 1500, .25f, 200)
        val foot = Leg(Point(800f, 650f), null, Point(800f, 935f))
        game.advance(1000, mapOf(0 to rest))
        game.advance(1000, mapOf(0 to reach.copy(leftLeg = foot)))
        val step = foot.copy(ankle = Point(790f, 760f), foot = Point(790f, 760f))
        assertTrue(game.advance(1500, mapOf(0 to reach.copy(leftLeg = step))).isEmpty())
    }

    @Test
    fun musicCompensationDoesNotMoveThePoseLockAndCanBeDisabled() {
        val game = FreezeDanceLogic(2000, 1500, .4f, 200, reactionMs = 350)
        game.advance(1880, mapOf(0 to rest))
        assertTrue(game.requestMusic(0))
        assertFalse(game.requestMusic(120))
        assertFalse(game.freezing)
        game.advance(120, mapOf(0 to reach))
        assertTrue(game.settling)
        assertFalse(game.requestMusic(0))
        game.advance(1380, mapOf(0 to reach))
        assertTrue(game.freezing)
        assertTrue(game.requestMusic(120))
        assertFalse(game.requestMusic(0))
        game.advance(0, emptyMap())
        assertEquals(1380L, game.phaseTime)
        assertEquals(listOf(0), game.advance(120, mapOf(0 to reach)))
        assertTrue(game.requestMusic(0))
    }

    @Test
    fun onlyAnActiveDancerMatchingTheRequestedFinishGetsTheSecondPoint() {
        val game = FreezeDanceLogic(2000, 1500, .4f, 200, reactionMs = 350)
        game.advance(2000, emptyMap())
        game.advance(1500, emptyMap())
        assertEquals(DanceFinish.STAR, game.finish)
        repeat(4) { i ->
            val moving = if (i % 2 == 0) rest else reach
            game.advance(500, mapOf(0 to moving, 1 to moving, 2 to rest))
        }
        val star = rest.copy(left = rest.left.copy(hand = Point(675f, 368f)),
            right = rest.right.copy(hand = Point(1125f, 368f)))
        val poses = mapOf(0 to star, 1 to rest, 2 to star)
        game.advance(350, poses)
        assertTrue(game.isSuperFreeze(0))
        assertFalse(game.isSuperFreeze(1))
        assertEquals(listOf(0, 1), game.advance(1150, poses))
    }

    @Test
    fun withNoBrakingWindowTheDancerMustHoldTheLastMoveEvenAcrossBriefGaps() {
        val game = FreezeDanceLogic(2000, 1500, .25f, 200, reactionMs = 0)
        game.advance(1000, mapOf(0 to rest, 1 to rest))
        game.advance(1000, mapOf(0 to reach, 1 to reach))
        val wobble = reach.copy(left = reach.left.copy(hand = Point(718f, 284f)))
        game.advance(40, mapOf(0 to wobble, 1 to rest))
        game.advance(125, mapOf(1 to rest))
        assertEquals(listOf(0), game.advance(1335, mapOf(0 to wobble, 1 to rest)))
    }

    @Test
    fun changingMovementRequirementOnlyChangesQualificationForTheSameStep() {
        fun play(minimum: Float): List<Int> {
            val game = FreezeDanceLogic(2000, 1500, .25f, 200, moveFraction = minimum)
            val small = rest.copy(right = rest.right.copy(hand = Point(1075f, 500f)))
            game.advance(1000, mapOf(0 to rest))
            game.advance(1000, mapOf(0 to small))
            return game.advance(1500, mapOf(0 to small))
        }
        assertEquals(listOf(0), play(.4f))
        assertTrue(play(.8f).isEmpty())
    }
}
