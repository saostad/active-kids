package com.activekids.game.motion

import com.activekids.game.GameKind
import com.activekids.game.GameSummary
import com.activekids.game.ObjectiveLogic
import com.activekids.game.RoundResult
import com.activekids.game.roundGoal
import com.activekids.settings.AppSettings
import com.activekids.settings.GameDifficulty
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HorseJumpLogicTest {
    private companion object {
        const val STANDING_ANKLE_Y = 960f
    }

    /** A whole-body pose: ankles move with the hips, as in a real hop. */
    private fun poseAt(hipY: Float, shoulderY: Float = hipY - 200f) =
        poseWithFeet(hipY, shoulderY, leftAnkleY = hipY + 260f, rightAnkleY = hipY + 260f)

    private fun poseWithFeet(
        hipY: Float,
        shoulderY: Float = hipY - 200f,
        leftAnkleY: Float? = STANDING_ANKLE_Y,
        rightAnkleY: Float? = STANDING_ANKLE_Y,
    ) = MotionPose(
        left = Arm(Point(890f, shoulderY), Point(870f, hipY - 40f)),
        right = Arm(Point(1010f, shoulderY), Point(1030f, hipY - 40f)),
        hipCenter = Point(950f, hipY),
        torsoHeight = 200f,
        leftLeg = Leg(Point(920f, hipY), Point(915f, hipY + 130f), leftAnkleY?.let { Point(910f, it) }),
        rightLeg = Leg(Point(980f, hipY), Point(985f, hipY + 130f), rightAnkleY?.let { Point(990f, it) }),
    )

    private fun singleFenceLogic() = HorseJumpLogic(
        jumpFraction = 0.25f,
        jumpMs = 620L,
        difficulty = GameDifficulty.MEDIUM,
        fences = listOf(HorseFence(1, "Only", 3_000L)),
        footLiftFraction = 0.10f,
        footConfirmMs = 300L,
    )

    @Test
    fun takeoffBeforeTheWindowCannotTurnIntoAClearByWaitingInMidAir() {
        val game = singleFenceLogic()
        game.calibrate(poseAt(700f))
        repeat(18) { game.advance(100, poseAt(700f)) }
        game.advance(100, poseAt(655f))
        assertTrue(game.didJumpThisStep)
        repeat(3) { game.advance(100, poseAt(655f)) }
        assertEquals(0, game.clearedCount)
        assertTrue(checkNotNull(game.activeCueFence()).inJumpWindow)
    }

    @Test
    fun scoreLimitMatchesTheFencesAtActualPlaybackSpeed() {
        // The second fence is at 25.9 seconds in the source, 20.72 seconds at riding speed.
        val rules = AppSettings(roundSeconds = 24, goalRates = mapOf("HORSE_JUMP" to 60))
        assertEquals(6, GameKind.HORSE_JUMP.roundGoal(rules).target)
    }

    @Test
    fun timingRailMovesThroughTheRealScoringBandsAtEveryDifficulty() {
        for (difficulty in GameDifficulty.entries) {
            val ride = HorseJumpLogic(.25f, difficulty = difficulty, fences = listOf(HorseFence(1, "Log", 5000)),
                playbackSpeed = HorseJumpCourse.PLAYBACK_SPEED)
            val standing = poseAt(700f)
            ride.calibrate(standing)
            var previous = -1f
            var sawGold = false
            var afterGold = false
            repeat(625) {
                ride.advance(8, standing)
                val cue = ride.activeCueFence() ?: return@repeat
                assertTrue(cue.cursor > previous)
                assertEquals(cue.inJumpWindow, cue.cursor >= cue.openAt)
                assertEquals(cue.inPerfectWindow, cue.cursor in cue.perfectStart..cue.perfectEnd)
                if (cue.inPerfectWindow) sawGold = true
                if (sawGold && !cue.inPerfectWindow) afterGold = true
                previous = cue.cursor
            }
            assertTrue(sawGold && afterGold)
            assertEquals(1, ride.missedCount)
        }
    }

    @Test
    fun pumpingArmsWithFeetOnTheFloorDoesNotJump() {
        val logic = singleFenceLogic()
        logic.calibrate(poseAt(700f))
        logic.advance(2_500L, poseAt(700f))
        // Arm pumping lifts the shoulders and drags the hip estimate up, but the ankles stay planted.
        var jumped = false
        var hinted = false
        for (t in 2_533L..4_000L step 33L) {
            val up = (t / 200L) % 2L == 0L
            logic.advance(33L, if (up) poseWithFeet(hipY = 650f) else poseWithFeet(hipY = 700f))
            jumped = jumped || logic.didJumpThisStep
            hinted = hinted || logic.feetPlantedHintMs > 0L
        }
        assertFalse("Arm pumping must not make the horse jump", jumped)
        assertEquals(0, logic.clearedCount)
        assertEquals(1, logic.missedCount)
        assertTrue("Player should be told to jump with their feet", hinted)
    }

    @Test
    fun liftingOneLegIsNotAJump() {
        val logic = singleFenceLogic()
        logic.calibrate(poseAt(700f))
        logic.advance(2_900L, poseAt(700f))
        logic.advance(100L, poseWithFeet(hipY = 650f, leftAnkleY = 860f))
        logic.advance(100L, poseWithFeet(hipY = 650f, leftAnkleY = 860f))
        assertEquals(0, logic.clearedCount)
    }

    @Test
    fun feetLiftingJustAfterTheHipsStillCountsAsOneJump() {
        val logic = singleFenceLogic()
        logic.calibrate(poseAt(700f))
        logic.advance(2_900L, poseAt(700f))
        // Push-off: hips rise first while the feet are still on the floor, then the feet leave it.
        logic.advance(33L, poseWithFeet(hipY = 660f))
        assertFalse(logic.didJumpThisStep)
        logic.advance(33L, poseAt(645f))
        assertTrue(logic.didJumpThisStep)
        assertEquals(1, logic.clearedCount)
    }

    @Test
    fun aRealHopCountsEvenWhenOneAnkleIsTrackedLow() {
        val logic = singleFenceLogic()
        logic.calibrate(poseAt(700f))
        logic.advance(2_900L, poseAt(700f))
        // Left ankle rises 15% of torso, the noisier right ankle only 6%: still a two-footed hop.
        logic.advance(33L, poseWithFeet(hipY = 650f, leftAnkleY = 930f, rightAnkleY = 948f))
        assertEquals(1, logic.clearedCount)
    }

    @Test
    fun jumpsAreNotCountedWhileFeetAreOutOfView() {
        val logic = singleFenceLogic()
        logic.calibrate(poseAt(700f))
        logic.advance(2_900L, poseWithFeet(hipY = 700f, leftAnkleY = null, rightAnkleY = null))
        assertFalse(logic.feetVisible)
        logic.advance(100L, poseWithFeet(hipY = 650f, leftAnkleY = null, rightAnkleY = null))
        assertEquals(0, logic.clearedCount)
    }

    @Test
    fun courseHas24OrderedFencesInsideDurationAndIncludesWaterSplash() {
        val fences = HorseJumpCourse.FENCES
        assertEquals(24, fences.size)
        for (i in fences.indices) {
            assertEquals(i + 1, fences[i].number)
            assertTrue(fences[i].takeoffMs + 900L <= HorseJumpCourse.DURATION_MS)
            if (i > 0) {
                assertTrue("Fence ${fences[i].number} out of order", fences[i].takeoffMs > fences[i - 1].takeoffMs)
                assertTrue("Gap before fence ${fences[i].number} too short", fences[i].takeoffMs - fences[i - 1].takeoffMs >= 1_500L)
            }
        }
        assertTrue(fences.any { it.isWater })
        assertTrue(fences.count { it.isCombo } >= 6)
    }

    @Test
    fun perfectGreatAndGoodJumpsScoreWithStreakBonus() {
        val fences = listOf(
            HorseFence(1, "One", 5_000L),
            HorseFence(2, "Two", 10_000L),
            HorseFence(3, "Three", 15_000L),
            HorseFence(4, "Four", 20_000L),
        )
        val logic = HorseJumpLogic(jumpFraction = 0.25f, jumpMs = 620L, difficulty = GameDifficulty.MEDIUM, fences = fences)
        val standing = poseAt(700f)
        val jumped = poseAt(655f)
        logic.calibrate(standing)

        // Advance smoothly in 100ms ticks and jump at exact moments:
        // Fence 1 at 5_000ms (delta 0ms -> PERFECT +3)
        // Fence 2 at 10_450ms (delta 450ms -> GREAT +2)
        // Fence 3 at 15_680ms (delta 680ms -> GOOD +1, plus streak==3 bonus +1 -> 2, and STREAK_MILESTONE)
        // Fence 4 at 20_000ms (delta 0ms -> PERFECT +3, plus streak==4 bonus +1 -> 4)
        val jumpTargets = mapOf(5_000L to HorseJumpGrade.PERFECT, 10_400L to HorseJumpGrade.GREAT, 15_700L to HorseJumpGrade.GOOD, 20_000L to HorseJumpGrade.PERFECT)
        val recordedGrades = mutableListOf<HorseJumpGrade>()
        val timingErrors = mutableListOf<Long>()
        var totalPoints = 0
        var sawMilestone3 = false

        for (t in 100L..21_000L step 100L) {
            val pose = if (t in jumpTargets) jumped else standing
            totalPoints += logic.advance(100L, pose)
            logic.events.forEach { ev ->
                if (ev.type == HorseJumpEventType.CLEARED) {
                    recordedGrades += checkNotNull(ev.grade)
                    timingErrors += ev.timingErrorMs
                }
                if (ev.type == HorseJumpEventType.STREAK_MILESTONE && ev.streak == 3) sawMilestone3 = true
            }
        }

        assertEquals(listOf(HorseJumpGrade.PERFECT, HorseJumpGrade.GREAT, HorseJumpGrade.GOOD, HorseJumpGrade.PERFECT), recordedGrades)
        assertEquals(listOf(0L, 400L, 700L, 0L), timingErrors)
        assertEquals(3 + 2 + (1 + 1) + (3 + 1), totalPoints)
        assertEquals(4, logic.clearedCount)
        assertEquals(2, logic.perfectCount)
        assertEquals(4, logic.streak)
        assertEquals(4, logic.bestStreak)
        assertTrue(sawMilestone3)
    }

    @Test
    fun missedFenceIncrementsCollisionsAndResetsStreakImmediately() {
        val fences = listOf(
            HorseFence(1, "First", 3_000L),
            HorseFence(2, "Second", 6_000L),
        )
        val logic = HorseJumpLogic(jumpFraction = 0.25f, jumpMs = 620L, difficulty = GameDifficulty.MEDIUM, fences = fences)
        val standing = poseAt(700f)
        logic.calibrate(standing)

        // Clear Fence 1, then stand still past Fence 2 window (6_000 + 750 = 6_750ms)
        var sawMiss = false
        for (t in 100L..7_000L step 100L) {
            val pose = if (t == 3_000L) poseAt(650f) else standing
            logic.advance(100L, pose)
            if (logic.events.any { it.type == HorseJumpEventType.MISSED && it.fence?.number == 2 }) {
                sawMiss = true
            }
        }
        assertTrue(sawMiss)
        assertEquals(1, logic.clearedCount)
        assertEquals(1, logic.missedCount)
        assertEquals(1, logic.collisions)
        assertEquals(0, logic.streak)
        assertEquals(HorseFenceStatus.MISSED, logic.fenceStatuses[1])
        assertTrue(logic.stumbleMs > 0L)
    }

    @Test
    fun rapidDoubleCombinationFencesCanBothBeCleared() {
        val combo = listOf(
            HorseFence(14, "Forest Gate A", 221_000L, isCombo = true),
            HorseFence(15, "Forest Rail B", 222_800L, isCombo = true),
        )
        val logic = HorseJumpLogic(jumpFraction = 0.25f, jumpMs = 620L, difficulty = GameDifficulty.MEDIUM, fences = combo)
        val standing = poseAt(700f)
        val jumped = poseAt(655f)
        logic.calibrate(standing)

        // Jump right up near 221_000 and again at 222_800 (1.8s later)
        logic.advance(220_000L, standing)
        for (t in 220_100L..223_600L step 100L) {
            val pose = if (t == 221_000L || t == 222_800L) jumped else standing
            logic.advance(100L, pose)
        }
        assertEquals(2, logic.clearedCount)
        assertEquals(0, logic.missedCount)
        assertEquals(0, logic.collisions)
    }

    @Test
    fun fastTakeoffImpulseTriggersJumpForShoulderRideOrQuickHop() {
        val logic = HorseJumpLogic(
            jumpFraction = 0.25f,
            jumpMs = 620L,
            difficulty = GameDifficulty.MEDIUM,
            fences = listOf(HorseFence(1, "QuickHop", 2_000L)),
        )
        logic.calibrate(poseAt(700f))
        logic.advance(1_900L, poseAt(700f))
        // Rapid upward velocity: -24px in 33ms (= 3.63 torso/s) with only 12% baseline lift
        val pts = logic.advance(33L, poseAt(676f))
        assertTrue(logic.didJumpThisStep)
        assertTrue(logic.airborne)
        assertTrue("Expected quick upward hop in jump window to score fence", pts >= 3)
        assertEquals(1, logic.clearedCount)
    }

    @Test
    fun fourCleanJumpsAfterAMissRestoreOneHeartWithoutGoingNegative() {
        val fences = (1..6).map { idx -> HorseFence(idx, "Fence $idx", idx * 3_000L) }
        val logic = HorseJumpLogic(jumpFraction = 0.25f, jumpMs = 620L, difficulty = GameDifficulty.MEDIUM, fences = fences)
        val standing = poseAt(700f)
        val jumped = poseAt(655f)
        logic.calibrate(standing)

        // Miss Fence 1 -> collisions = 1, then clear Fences 2, 3, 4, 5 -> Fence 5 triggers HEART_RECOVERED & collisions drops back to 0!
        var recovered = false
        for (t in 100L..16_000L step 100L) {
            val shouldJump = t in setOf(6_000L, 9_000L, 12_000L, 15_000L)
            logic.advance(100L, if (shouldJump) jumped else standing)
            if (logic.events.any { it.type == HorseJumpEventType.HEART_RECOVERED }) {
                recovered = true
            }
        }
        assertTrue("Expected 4 clean jumps after a miss to restore 1 heart", recovered)
        assertEquals(1, logic.missedCount)
        assertEquals(4, logic.clearedCount)
        assertEquals(0, logic.collisions)

        // Clearing Fence 6 with collisions already 0 keeps collisions at 0 (no negative overflow).
        for (t in 16_100L..18_500L step 100L) {
            logic.advance(100L, if (t == 18_000L) jumped else standing)
        }
        assertEquals(0, logic.collisions)
    }

    @Test
    fun fullCourseSimulationWinsObjectiveAndMissingLimitEndsRoundWithoutWarmup() {
        val settings = AppSettings(roundSeconds = HorseJumpCourse.DURATION_SECONDS, mistakeLimit = 8)
        val goal = GameKind.HORSE_JUMP.roundGoal(settings)
        assertNull(goal.practiceMs.takeIf { it > 0L })
        assertNotNull(goal.mistakeLimit)
        assertEquals(8, goal.mistakeLimit)

        val winObjective = ObjectiveLogic(goal)
        val logic = HorseJumpLogic(jumpFraction = 0.25f, jumpMs = 620L, difficulty = GameDifficulty.MEDIUM)
        val standing = poseAt(700f)
        val jumped = poseAt(655f)
        logic.calibrate(standing)

        var score = 0
        val takeoffSet = HorseJumpCourse.FENCES.map { it.takeoffMs }.toSet()
        for (t in 100L..HorseJumpCourse.DURATION_MS step 100L) {
            val jumpNow = (t in takeoffSet) || ((t - 100L) in takeoffSet && (t % 100L == 0L))
            score += logic.advance(100L, if (t in takeoffSet || (!logic.airborne && jumpNow)) jumped else standing)
            val secs = ((HorseJumpCourse.DURATION_MS - t + 999L) / 1000L).toInt()
            winObjective.advance(
                GameSummary(
                    phase = if (secs == 0) "Finished" else "Playing",
                    secondsLeft = secs,
                    scores = listOf(score),
                    mistakes = logic.collisions,
                    playerMistakes = mapOf(0 to logic.collisions),
                ),
                100L,
            )
        }
        assertEquals(24, logic.clearedCount)
        assertEquals(0, logic.collisions)
        assertTrue("Score $score should beat target ${goal.target}", score >= goal.target)
        assertEquals(RoundResult.WON, winObjective.result)

        // Missing mistakes right from the start deducts hearts immediately (no warm-up grace).
        val loseObjective = ObjectiveLogic(goal)
        loseObjective.advance(GameSummary("Playing", 305, listOf(0), mistakes = 1, playerMistakes = mapOf(0 to 1)), 1_000L)
        assertEquals(7, loseObjective.remainingMistakes)
        assertNull(loseObjective.result)
        for (mistakes in 2..8) {
            loseObjective.advance(GameSummary("Playing", 305 - mistakes * 3, listOf(0), mistakes,
                playerMistakes = mapOf(0 to mistakes)), 3_000L)
        }
        assertEquals(RoundResult.TOO_MANY_MISTAKES, loseObjective.result)
        assertFalse(loseObjective.goalMet)
    }

    @Test
    fun fasterPlaybackSpeedAdvancesCourseTimelineAndKeepsJumpWindowsSynced() {
        val speed = HorseJumpCourse.PLAYBACK_SPEED
        assertTrue("Expected faster-than-1x ride speed", speed > 1.1f)
        val fenceVideoMs = 12_500L
        val expectedRealMs = (fenceVideoMs / speed).toLong()
        val logic = HorseJumpLogic(
            jumpFraction = 0.25f,
            jumpMs = 620L,
            difficulty = GameDifficulty.MEDIUM,
            fences = listOf(HorseFence(1, "Fast Log", fenceVideoMs)),
            playbackSpeed = speed,
        )
        val standing = poseAt(700f)
        val jumped = poseAt(655f)
        logic.calibrate(standing)

        var grade: HorseJumpGrade? = null
        for (t in 100L..(expectedRealMs + 1_000L) step 100L) {
            val pose = if (t == expectedRealMs) jumped else standing
            logic.advance(100L, pose)
            logic.events.firstOrNull { it.type == HorseJumpEventType.CLEARED }?.grade?.let { grade = it }
        }
        assertEquals(HorseJumpGrade.PERFECT, grade)
        assertEquals(1, logic.clearedCount)
        assertEquals(0, logic.collisions)
        assertTrue(logic.courseTimeMs >= fenceVideoMs)
    }
}
