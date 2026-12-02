package com.activekids.game

import com.activekids.game.motion.Arm
import com.activekids.game.motion.Leg
import com.activekids.game.motion.MotionPose
import com.activekids.game.motion.Point
import com.activekids.game.motion.limbsNear
import com.activekids.pose.FrameTransform
import com.activekids.pose.Landmark
import com.activekids.pose.PoseLandmarks
import com.activekids.pose.TrackedPlayer
import com.activekids.settings.AppSettings
import com.activekids.settings.GameDifficulty
import com.activekids.settings.LimbInputMode
import com.activekids.settings.validationErrors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DifficultyAndLimbModeTest {
    private val neutralPose = MotionPose(
        left = Arm(Point(850f, 450f), Point(850f, 690f)),
        right = Arm(Point(1070f, 450f), Point(1070f, 690f)),
        hipCenter = Point(960f, 690f),
        torsoHeight = 240f,
        leftLeg = Leg(Point(910f, 690f), Point(900f, 820f), Point(890f, 940f), Point(875f, 955f)),
        rightLeg = Leg(Point(1010f, 690f), Point(1020f, 820f), Point(1030f, 940f), Point(1045f, 955f)),
    )

    @Test
    fun limbInputModeStrictlyFiltersHandsOnlyAndFeetOnly() {
        val points = MutableList(33) { Landmark(0f, 0f, 0f) }.apply {
            set(PoseLandmarks.LEFT_WRIST, Landmark(0.40f, 0.40f, 0.95f))
            set(PoseLandmarks.RIGHT_WRIST, Landmark(0.60f, 0.40f, 0.95f))
            set(PoseLandmarks.LEFT_HIP, Landmark(0.44f, 0.62f, 0.95f))
            set(PoseLandmarks.RIGHT_HIP, Landmark(0.56f, 0.62f, 0.95f))
            set(PoseLandmarks.LEFT_FOOT_INDEX, Landmark(0.42f, 0.88f, 0.95f))
            set(PoseLandmarks.RIGHT_ANKLE, Landmark(0.58f, 0.85f, 0.95f))
        }
        val transform = FrameTransform(GameSpace.WIDTH, GameSpace.HEIGHT, 1280f, 960f, mirror = false)
        val player = TrackedPlayer(0, points)

        assertEquals(LimbInputMode.HANDS_FEET_BUTT, AppSettings().limbInputMode)
        val allThree = Hands.points(player, transform, 0.5f, LimbInputMode.HANDS_FEET_BUTT)
        assertEquals(5, allThree.size)
        assertEquals(2, allThree.count { !it.isFoot && !it.isButt })
        assertEquals(2, allThree.count { it.isFoot })
        assertEquals(1, allThree.count { it.isButt })

        val both = Hands.points(player, transform, 0.5f, LimbInputMode.HANDS_AND_FEET)
        assertEquals(4, both.size)
        assertEquals(2, both.count { !it.isFoot && !it.isButt })
        assertEquals(2, both.count { it.isFoot })

        val handsOnly = Hands.points(player, transform, 0.5f, LimbInputMode.HANDS_ONLY)
        assertEquals(2, handsOnly.size)
        assertTrue(handsOnly.all { !it.isFoot && !it.isButt })

        val feetOnly = Hands.points(player, transform, 0.5f, LimbInputMode.FEET_ONLY)
        assertEquals(2, feetOnly.size)
        assertTrue(feetOnly.all { it.isFoot })

        val buttOnly = Hands.points(player, transform, 0.5f, LimbInputMode.BUTT_ONLY)
        assertEquals(1, buttOnly.size)
        assertTrue(buttOnly.single().isButt)

        // Single-hip visibility (sideways bump) still extracts a valid butt point.
        val sidewaysPoints = points.toMutableList().apply {
            set(PoseLandmarks.RIGHT_HIP, Landmark(0.56f, 0.62f, 0.1f))
        }
        val sidewaysButt = Hands.points(TrackedPlayer(0, sidewaysPoints), transform, 0.5f, LimbInputMode.BUTT_ONLY)
        assertEquals(1, sidewaysButt.size)
        assertTrue(sidewaysButt.single().isButt)

        val handSpot = Point(850f, 690f)
        val footSpot = Point(1045f, 955f)
        val buttSpot = Point(960f, 690f)
        assertTrue(neutralPose.limbsNear(handSpot, 40f, LimbInputMode.HANDS_ONLY))
        assertFalse(neutralPose.limbsNear(handSpot, 40f, LimbInputMode.FEET_ONLY))
        assertTrue(neutralPose.limbsNear(footSpot, 40f, LimbInputMode.FEET_ONLY))
        assertFalse(neutralPose.limbsNear(footSpot, 40f, LimbInputMode.HANDS_ONLY))
        assertTrue(neutralPose.limbsNear(buttSpot, 40f, LimbInputMode.BUTT_ONLY))
        assertTrue(neutralPose.limbsNear(buttSpot, 40f, LimbInputMode.HANDS_FEET_BUTT))
        assertFalse(neutralPose.limbsNear(handSpot, 40f, LimbInputMode.BUTT_ONLY))
        assertFalse(neutralPose.limbsNear(footSpot, 40f, LimbInputMode.BUTT_ONLY))

    }

    @Test
    fun supportsLimbModeMatchesExpectedGames() {
        val supported = GameKind.entries.filter { it.supportsLimbMode }.toSet()
        assertEquals(
            setOf(
                GameKind.BUBBLE_POP,
                GameKind.METEOR_SHIELD,
                GameKind.BEAT_STUDIO,
            ),
            supported,
        )
        assertFalse(GameKind.MORNING_WORKOUT.supportsLimbMode)
        assertFalse(GameKind.TAEKWONDO_DOJO.supportsLimbMode)
    }

    @Test
    fun perGameDifficultyIsIndependentValidAndMonotonicAcrossAllGames() {
        val custom = AppSettings()
            .withDifficulty(GameKind.TRAIL_DASH, GameDifficulty.HARD)
            .withDifficulty(GameKind.FREEZE_DANCE, GameDifficulty.EASY)
        assertEquals(GameDifficulty.HARD, custom.difficultyFor(GameKind.TRAIL_DASH))
        assertEquals(GameDifficulty.EASY, custom.difficultyFor(GameKind.FREEZE_DANCE))
        assertEquals(GameDifficulty.MEDIUM, custom.difficultyFor(GameKind.BUBBLE_POP))

        val defaults = AppSettings()
        for (kind in GameKind.entries) {
            // MEDIUM equals baseline unchanged
            val medSettings = defaults.withDifficulty(kind, GameDifficulty.MEDIUM)
            assertEquals("${kind.name} default MEDIUM unchanged", defaults, defaults.effectiveFor(kind))
            assertEquals("${kind.name} explicit MEDIUM unchanged", medSettings, medSettings.effectiveFor(kind))

            val easySettings = defaults.withDifficulty(kind, GameDifficulty.EASY).effectiveFor(kind)
            val hardSettings = defaults.withDifficulty(kind, GameDifficulty.HARD).effectiveFor(kind)
            assertEquals("${kind.name} EASY valid", emptyList<String>(), easySettings.validationErrors())
            assertEquals("${kind.name} HARD valid", emptyList<String>(), hardSettings.validationErrors())

            val easyGoal = kind.roundGoal(defaults.withDifficulty(kind, GameDifficulty.EASY))
            val medGoal = kind.roundGoal(defaults.withDifficulty(kind, GameDifficulty.MEDIUM))
            val hardGoal = kind.roundGoal(defaults.withDifficulty(kind, GameDifficulty.HARD))
            assertTrue("${kind.name} easy goal <= medium", easyGoal.target <= medGoal.target)
            assertTrue("${kind.name} medium goal <= hard", medGoal.target <= hardGoal.target)
        }
    }
}
