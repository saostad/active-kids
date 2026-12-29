package com.activekids.game.motion

import com.activekids.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class VolleyCourtTest {
    private fun player(x: Float) = MotionPose(
        Arm(Point(x - 80, 530f), null), Arm(Point(x + 80, 530f), null), Point(x, 750f), 220f,
    )
    private val left = player(190f)
    private val right = player(1730f)
    private val pair = mapOf(0 to left, 1 to right)

    private fun firstPoint(court: BalloonVolleyLogic, poses: Map<Int, MotionPose>) {
        repeat(300) {
            court.advance(16, poses)
            if (court.phase == VolleyPhase.POINT_PAUSE) return
        }
        error("A ball left untouched never reached the floor")
    }

    @Test
    fun lateJoinDoesNotGiveTheNewPlayerTheComputersPoints() {
        val court = BalloonVolleyLogic()
        firstPoint(court, mapOf(0 to left))
        assertEquals(1, court.rightScore)
        court.advance(16, pair)
        assertEquals(0, court.rightScore)
        assertEquals(0, court.mistakesFor(1))
    }

    @Test
    fun swappingEndsDuringServePauseKeepsScoresWithTheirOwners() {
        val court = BalloonVolleyLogic()
        firstPoint(court, pair)
        assertEquals(1, court.rightScore)
        court.advance(16, mapOf(1 to left, 0 to right))
        assertEquals(1, court.leftSlot)
        assertEquals(1, court.leftScore)
        assertEquals(0, court.rightScore)
    }

    @Test
    fun absentPlayerCannotConcedeOrScoreAndComesBackToTheSameSide() {
        for (missing in pair.keys) {
            val court = BalloonVolleyLogic()
            court.advance(16, pair)
            var awayScore = 0
            repeat(300) {
                awayScore += court.advance(16, pair - missing)[missing]
            }
            assertEquals(0, court.mistakesFor(missing))
            assertEquals(0, awayScore)
            assertTrue(court.bot.active)
            court.advance(16, pair)
            assertFalse(court.bot.active)
            assertEquals(0, court.leftSlot)
            assertEquals(1, court.rightSlot)
        }
    }

    @Test
    fun oneSlowFrameMatchesSmallStepsWithoutDroppingTime() {
        val slow = BalloonVolleyLogic()
        val fast = BalloonVolleyLogic()
        slow.advance(360, pair)
        repeat(45) { fast.advance(8, pair) }
        assertTrue("slow=${slow.ball.y}, fast=${fast.ball.y}", abs(slow.ball.y - fast.ball.y) < 1)
    }

    @Test
    fun topMarginSettingLimitsHighReturns() {
        fun highBall(margin: Float): Float {
            val court = BalloonVolleyLogic(settings = AppSettings(volleyTopMarginPercent = margin))
            val ball = court.ball
            val start = left.copy(right = left.right.copy(hand = Point(ball.x, ball.y + 185f)))
            court.advance(16, mapOf(0 to start, 1 to right))
            val hit = left.copy(right = left.right.copy(hand = Point(ball.x, ball.y + 55f)))
            court.advance(16, mapOf(0 to hit, 1 to right))
            var top = court.ball.y
            repeat(60) {
                court.advance(16, pair)
                top = minOf(top, court.ball.y - court.ball.radius)
            }
            return top
        }
        assertTrue(highBall(15f) > highBall(0f) + 100)
    }

    @Test
    fun projectedLandingFollowsSpinAndWallReboundsWithoutGeneratingExtraEvents() {
        val court = BalloonVolleyLogic()
        repeat(25) { court.advance(8, pair) }
        fun move(x: Float, y: Float) {
            val hand = Point(court.ball.x - x, court.ball.y + y)
            court.advance(16, mapOf(0 to left.copy(right = left.right.copy(hand = hand)), 1 to right))
        }
        move(150f, 128f)
        move(44f, 42f)
        assertEquals(1, court.events.count { it.type == VolleyEventType.HIT })
        assertEquals(0, court.events.count { it.type == VolleyEventType.WALL_BOUNCE })
        val forecast = court.landingX
        assertTrue(abs(court.ball.omegaDeg) > 1f)
        repeat(500) {
            court.advance(8, pair)
            val point = court.events.firstOrNull { it.type == VolleyEventType.POINT_SCORED }
            if (point != null) {
                assertEquals(forecast, point.x, court.ball.radius / 4)
                return
            }
        }
        error("A free flight must reach the sand")
    }

    @Test
    fun aDownwardSwingAboveTheTapeIsASpike() {
        val court = BalloonVolleyLogic()
        val ball = court.ball
        val above = left.copy(right = left.right.copy(hand = Point(ball.x - 140f, ball.y - 160f)))
        court.advance(50, mapOf(0 to above, 1 to right))
        val hand = above.right.copy(hand = Point(ball.x - 40f, court.ball.y - 34f))
        court.advance(50, mapOf(0 to above.copy(right = hand), 1 to right))
        assertTrue(court.events.any { it.spike })
        assertTrue(court.ball.vx > 0 && court.ball.vy > 0)
    }

    @Test
    fun aSustainedTwoPersonRallyCanWinWithoutAwardingFakeMatchPoints() {
        val game = BalloonVolleyLogic()
        var prepared = false
        var humanPoints = 0
        repeat(1875) {
            val b = game.ball
            val onLeft = b.x < BalloonVolleyLogic.NET_X
            val side = if (onLeft) VolleySide.LEFT else VolleySide.RIGHT
            val slot = if (onLeft) 0 else 1
            val body = if (onLeft) left else right
            val position = if (b.vy > 0 && b.y >= 340 && game.phase == VolleyPhase.RALLY &&
                b.lastHitSide != side) {
                val sign = if (onLeft) -1f else 1f
                val point = if (prepared) Point(b.x + sign * 36, b.y + 50)
                    else Point(b.x + sign * 150, b.y + 130)
                prepared = !prepared
                pair + (slot to body.copy(right = body.right.copy(hand = point)))
            } else {
                prepared = false
                pair
            }
            humanPoints += game.advance(16, position).sum()
        }
        assertEquals(humanPoints, game.leftScore + game.rightScore)
        assertTrue("returns=${game.sharedReturns}, match points=$humanPoints", game.sharedReturns >= 9)
        assertEquals(game.activeScore + game.sharedReturns / game.returnsPerPoint, game.goalProgress)
        assertTrue(game.activeScore <= maxOf(game.leftScore, game.rightScore))
    }

    @Test
    fun stationaryPlayersDoNotEarnRallyCredit() {
        val game = BalloonVolleyLogic()
        val still = mapOf(0 to player(520f), 1 to player(1400f))
        repeat(1875) { game.advance(16, still) }
        assertEquals(0, game.sharedReturns)
    }

    @Test
    fun aRunOfUncontestedServesCannotCompleteTheActiveGoal() {
        val game = BalloonVolleyLogic()
        repeat(1875) { game.advance(16, pair) }
        assertTrue(game.leftScore + game.rightScore > 0)
        assertEquals(0, game.goalProgress)
    }

    @Test
    fun movingIntoPositionForAHeaderCountsAsActivePlay() {
        val game = BalloonVolleyLogic()
        val team = mapOf(0 to left, 1 to right)
        var ready = false
        repeat(380) {
            val b = game.ball
            val positions = when {
                b.lastHitSlot < 0 -> {
                    val offset = if (ready) Point(-40f, 44f) else Point(-145f, 140f)
                    ready = true
                    team + (0 to left.copy(right = left.right.copy(hand = Point(b.x + offset.x, b.y + offset.y))))
                }
                b.x > 1000f -> {
                    val x = game.landingX.coerceIn(1120f, 1740f)
                    val cx = right.hipCenter.x + (x - right.hipCenter.x).coerceIn(-210f, 210f)
                    val target = if (b.vy > 0 && b.y > 255f) b.x.coerceIn(cx - 210f, cx + 210f) else cx
                    team + (1 to player(target))
                }
                else -> team
            }
            game.advance(16, positions)
            if (game.events.any { it.type == VolleyEventType.HIT && it.slot == 1 && it.hitPart == VolleyHitPart.HEAD }) {
                assertEquals(1, game.sharedReturns)
                return
            }
        }
        error("The moving player never met the ball")
    }
}
