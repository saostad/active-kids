package com.activekids.game.motion

import com.activekids.game.GameSpace
import com.activekids.game.Hands
import com.activekids.game.bubblepop.BubblePopConfig
import com.activekids.game.bubblepop.BubblePopLogic
import com.activekids.game.bubblepop.HandPoint
import com.activekids.pose.FrameTransform
import com.activekids.pose.Landmark
import com.activekids.pose.PoseLandmarks
import com.activekids.pose.TrackedPlayer
import com.activekids.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class MotionGamesTest {
    private val resting = MotionPose(
        left = Arm(Point(850f, 450f), Point(850f, 690f)),
        right = Arm(Point(1070f, 450f), Point(1070f, 690f)),
        hipCenter = Point(960f, 690f),
        torsoHeight = 240f,
    )
    private val handsUp = resting.copy(
        left = resting.left.copy(hand = Point(800f, 280f)),
        right = resting.right.copy(hand = Point(1120f, 280f)),
    )
    private val armsOut = resting.copy(
        left = resting.left.copy(hand = Point(620f, 450f)),
        right = resting.right.copy(hand = Point(1300f, 450f)),
    )

    @Test
    fun touchingTheStarMovesTheNextTargetAwayFromTheHand() {
        val first = starTarget(resting, score = 0, sizeFraction = 0.3f)
        assertFalse(first.reachedBy(resting))
        val reaching = resting.copy(left = resting.left.copy(hand = first.center))
        assertTrue(first.reachedBy(reaching))
        assertFalse(starTarget(reaching, score = 1, sizeFraction = 0.3f).reachedBy(reaching))
    }

    @Test
    fun targetsStayOnScreenNearAnEdge() {
        val nearEdge = resting.copy(left = Arm(Point(10f, 30f), null))
        val target = starTarget(nearEdge, score = 0, sizeFraction = 0.3f)
        assertEquals(target.radius, target.center.x, 0.001f)
        assertEquals(target.radius, target.center.y, 0.001f)
    }

    @Test
    fun interruptedHoldsResetAndEachPlayerScoresAtMostOncePerPrompt() {
        val scores = IntArray(2)
        val logic = PoseMatchLogic(promptMs = 3000, holdMs = 800, tolerance = 0.3f, scores)
        assertFalse(logic.update(700, mapOf(0 to handsUp)))
        assertFalse(logic.update(100, emptyMap()))
        assertFalse(logic.update(100, mapOf(0 to handsUp)))
        assertEquals(0.125f, logic.progress(0), 0.001f)
        assertTrue(logic.update(700, mapOf(0 to handsUp, 1 to handsUp)))
        assertEquals(listOf(1, 0), scores.toList())
        assertTrue(logic.update(100, mapOf(0 to handsUp, 1 to handsUp)))
        assertFalse(logic.update(1300, mapOf(0 to handsUp, 1 to handsUp)))
        assertEquals(listOf(1, 1), scores.toList())
        assertEquals(PosePrompt.ARMS_OUT, logic.prompt)
        assertFalse(logic.update(800, mapOf(0 to handsUp)))
        assertTrue(logic.update(800, mapOf(0 to armsOut)))
        assertEquals(listOf(2, 1), scores.toList())
    }

    @Test
    fun bothArmsMustBeVisibleAndArmsOutWorksWithMirroring() {
        val points = MutableList(33) { Landmark(0f, 0f, 0f) }.apply {
            set(PoseLandmarks.LEFT_SHOULDER, Landmark(0.40f, 0.4f, 1f))
            set(PoseLandmarks.RIGHT_SHOULDER, Landmark(0.60f, 0.4f, 1f))
            set(PoseLandmarks.LEFT_HIP, Landmark(0.40f, 0.65f, 1f))
            set(PoseLandmarks.RIGHT_HIP, Landmark(0.60f, 0.65f, 1f))
            set(PoseLandmarks.LEFT_WRIST, Landmark(0.20f, 0.4f, 1f))
            set(PoseLandmarks.RIGHT_WRIST, Landmark(0.80f, 0.4f, 1f))
        }
        for (mirror in listOf(false, true)) {
            val transform = FrameTransform(GameSpace.WIDTH, GameSpace.HEIGHT, 1280f, 960f, mirror)
            val pose = checkNotNull(TrackedPlayer(0, points).motionPose(transform, 0.5f))
            assertTrue(PosePrompt.ARMS_OUT.matches(pose, 0.3f))
            assertFalse(PosePrompt.ARMS_OUT.matches(pose.copy(left = pose.left.copy(hand = null)), 0.3f))
        }
    }

    @Test
    fun resilientMotionPoseRecoversWhenHipsOrOneShoulderDropOut() {
        val base = MutableList(33) { Landmark(0f, 0f, 0f) }.apply {
            set(PoseLandmarks.LEFT_SHOULDER, Landmark(0.42f, 0.38f, 0.9f))
            set(PoseLandmarks.RIGHT_SHOULDER, Landmark(0.58f, 0.38f, 0.9f))
            set(PoseLandmarks.LEFT_HIP, Landmark(0.44f, 0.62f, 0.9f))
            set(PoseLandmarks.RIGHT_HIP, Landmark(0.56f, 0.62f, 0.9f))
            set(PoseLandmarks.LEFT_WRIST, Landmark(0.24f, 0.40f, 0.8f))
            set(PoseLandmarks.RIGHT_WRIST, Landmark(0.76f, 0.40f, 0.8f))
            set(PoseLandmarks.LEFT_ANKLE, Landmark(0.44f, 0.88f, 0.7f))
        }
        for (mirror in listOf(false, true)) {
            val transform = FrameTransform(GameSpace.WIDTH, GameSpace.HEIGHT, 1280f, 960f, mirror)

            // 1. One hip drops out (vis = 0f): single-hip fallback recovers
            val oneHipMissing = base.toMutableList().apply { set(PoseLandmarks.RIGHT_HIP, Landmark(0f, 0f, 0f)) }
            val p1 = TrackedPlayer(0, oneHipMissing).resilientMotionPose(transform, 0.5f)
            assertNotNull(p1)
            assertEquals(transform.mapY(0.62f) - transform.mapY(0.38f), p1!!.torsoHeight, 2f)
            assertNotNull(p1.left.hand)
            assertNotNull(p1.right.hand)
            assertTrue(p1.left.shoulder.x <= p1.right.shoulder.x)

            // 2a. Both hips drop out with cached torso height
            val noHips = base.toMutableList().apply {
                set(PoseLandmarks.LEFT_HIP, Landmark(0f, 0f, 0f))
                set(PoseLandmarks.RIGHT_HIP, Landmark(0f, 0f, 0f))
            }
            val p2a = TrackedPlayer(0, noHips).resilientMotionPose(transform, 0.5f, cachedTorsoHeight = 240f)
            assertNotNull(p2a)
            assertEquals(240f, p2a!!.torsoHeight, 0.1f)
            assertEquals(transform.mapY(0.38f) + 240f, p2a.hipCenter.y, 2f)

            // 2b. Both hips drop out without cached torso height -> infers from shoulder width
            val p2b = TrackedPlayer(0, noHips).resilientMotionPose(transform, 0.5f, cachedTorsoHeight = null)
            assertNotNull(p2b)
            assertTrue(p2b!!.torsoHeight > 200f)
            assertNotNull(p2b.footPoints().firstOrNull())

            // 3. Sideways turn: one shoulder drops out while other shoulder + hip remain
            val oneShoulder = base.toMutableList().apply { set(PoseLandmarks.RIGHT_SHOULDER, Landmark(0f, 0f, 0f)) }
            val p3 = TrackedPlayer(0, oneShoulder).resilientMotionPose(transform, 0.5f)
            assertNotNull(p3)
            assertEquals(transform.mapY(0.62f) - transform.mapY(0.38f), p3!!.torsoHeight, 2f)
        }
    }

    @Test
    fun feetAndKicksWorkAcrossTargetsHandsExtractorAndBubblePop() {
        val kickPoint = Point(1220f, 820f)
        val kicking = resting.copy(
            leftLeg = Leg(Point(900f, 690f), Point(900f, 820f), Point(890f, 940f), Point(875f, 955f)),
            rightLeg = Leg(Point(1020f, 690f), Point(1120f, 770f), Point(1200f, 820f), kickPoint),
        )
        assertFalse(kicking.handsNear(kickPoint, 70f))
        assertTrue(kicking.feetNear(kickPoint, 70f))
        assertTrue(kicking.limbsNear(kickPoint, 70f, includeFeet = true))
        assertFalse(kicking.limbsNear(kickPoint, 70f, includeFeet = false))

        val star = StarTarget(kickPoint, 75f)
        assertTrue(star.reachedBy(kicking, includeFeet = true))
        assertTrue(star.reachedByFoot(kicking))
        assertFalse(star.reachedBy(kicking, includeFeet = false))

        val points = MutableList(33) { Landmark(0f, 0f, 0f) }.apply {
            set(PoseLandmarks.LEFT_WRIST, Landmark(0.4f, 0.4f, 0.9f))
            set(PoseLandmarks.RIGHT_WRIST, Landmark(0.6f, 0.4f, 0.9f))
            set(PoseLandmarks.LEFT_FOOT_INDEX, Landmark(0.42f, 0.88f, 0.9f))
            set(PoseLandmarks.RIGHT_ANKLE, Landmark(0.58f, 0.85f, 0.9f))
        }
        val transform = FrameTransform(GameSpace.WIDTH, GameSpace.HEIGHT, 1280f, 960f, mirror = false)
        val player = TrackedPlayer(0, points)
        val handsOnly = Hands.points(player, transform, 0.5f, includeFeet = false)
        assertEquals(2, handsOnly.size)
        assertTrue(handsOnly.all { !it.isFoot })

        val handsAndFeet = Hands.points(player, transform, 0.5f, includeFeet = true)
        assertEquals(4, handsAndFeet.size)
        assertEquals(2, handsAndFeet.count { it.isFoot })

        val game = BubblePopLogic(
            BubblePopConfig(10_000L, 0L, 2f, 50f, 25f, 100_000L, 1),
            1920f, 1080f, Random(42),
        )
        repeat(6) { game.update(100, emptyList()) }
        val bubble = game.bubbles.single()
        game.update(1, listOf(HandPoint(slot = 0, x = bubble.x, y = bubble.y, isFoot = true)))
        assertEquals(1, game.scores[0])
        assertTrue(game.lastPopDetails.single().byFoot)
        assertTrue(AppSettings().useFeet)
    }
}
