package com.activekids.game

import com.activekids.game.motion.Arm
import com.activekids.game.motion.Leg
import com.activekids.game.motion.MotionPose
import com.activekids.game.motion.Point
import com.activekids.game.motion.TaekwondoBeltTier
import com.activekids.game.motion.TaekwondoCurriculumPlanner
import com.activekids.game.motion.TaekwondoDojoGame
import com.activekids.game.motion.TaekwondoDojoLogic
import com.activekids.game.motion.TaekwondoEvent
import com.activekids.game.motion.TaekwondoMove
import com.activekids.game.motion.TaekwondoMoveDetector
import com.activekids.game.motion.TaekwondoStage
import com.activekids.game.motion.TaekwondoStrikePower
import com.activekids.game.motion.TaekwondoTrackingKind
import com.activekids.game.motion.toTestPose
import com.activekids.pose.FrameTransform
import com.activekids.pose.Landmark
import com.activekids.pose.PoseLandmarks
import com.activekids.pose.TrackedPlayer
import com.activekids.settings.AppSettings
import com.activekids.settings.GoalSetting
import com.activekids.settings.SettingSpecs
import com.activekids.settings.TaekwondoBelt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TaekwondoDojoTest {
    @Test
    fun allTwelveTaekwondoMovesHaveValidReadyChamberAndStrikeGuidesAtSmallAndLargeScales() {
        assertEquals(12, TaekwondoMove.entries.size)
        for (move in TaekwondoMove.entries) {
            for ((label, guide) in listOf(
                "ready" to move.guideReady,
                "chamber" to move.guideChamber,
                "strike" to move.guideStrike,
            )) {
                assertTrue("${move.name} $label small", guide.matches(guide.toTestPose(130f), 0.30f))
                assertTrue("${move.name} $label large", guide.matches(guide.toTestPose(270f), 0.30f))
            }
            if (move.trackingKind == TaekwondoTrackingKind.HOLD_STANCE) {
                assertTrue(
                    "${move.name} evaluateLimbs",
                    move.guideStrike.evaluateLimbs(move.guideStrike.toTestPose(200f), 0.45f).allMatched,
                )
            }
        }
    }

    @Test
    fun curriculumPlannerBuildsBeltSpecificProgramsWithKicksAndBasics() {
        val all = TaekwondoCurriculumPlanner.buildCurriculum(TaekwondoBelt.ALL_BELTS)
        assertEquals(12, all.size)
        assertEquals(all.size, all.toSet().size)
        assertEquals(all.sortedBy { it.belt.ordinal }, all)

        val white = TaekwondoCurriculumPlanner.buildCurriculum(TaekwondoBelt.WHITE_BELT)
        assertTrue(white.isNotEmpty())
        assertTrue(white.all { it.belt == TaekwondoBeltTier.WHITE })

        val yellow = TaekwondoCurriculumPlanner.buildCurriculum(TaekwondoBelt.YELLOW_BELT)
        assertTrue(yellow.contains(TaekwondoMove.SIDE_KICK))
        assertTrue(yellow.contains(TaekwondoMove.FRONT_SNAP_KICK))

        val blue = TaekwondoCurriculumPlanner.buildCurriculum(TaekwondoBelt.BLUE_BELT)
        assertTrue(blue.contains(TaekwondoMove.ROUNDHOUSE_KICK))
        assertTrue(blue.contains(TaekwondoMove.AXE_KICK))
        assertTrue(blue.contains(TaekwondoMove.CRESCENT_KICK))
        assertTrue(blue.contains(TaekwondoMove.DOUBLE_STRIKE_COMBO))
    }

    @Test
    fun detectorValidatesStancesKicksBlocksPunchesAndCombosWithoutPhantomReps() {
        for (move in TaekwondoMove.entries) {
            val detector = TaekwondoMoveDetector(move)
            val readyPose = move.guideReady.toTestPose(220f)
            val chamberPose = move.guideChamber.toTestPose(220f)
            val strikeLeftPose = move.guideStrike.toTestPose(220f)
            val strikeRightPose = move.guideStrike.mirrored().toTestPose(220f)

            if (move.trackingKind == TaekwondoTrackingKind.HOLD_STANCE) {
                val aligned = detector.update(400L, strikeLeftPose, 0.30f)
                assertFalse(aligned.repScored)
                assertTrue("${move.name} stance should align", aligned.stanceAligned)

                val armsDown = MotionPose(
                    Arm(Point(820f, 330f), Point(810f, 540f), Point(815f, 435f)),
                    Arm(Point(980f, 330f), Point(990f, 540f), Point(985f, 435f)),
                    Point(900f, 550f),
                    220f,
                    Leg(Point(852f, 550f), Point(845f, 735f), Point(838f, 920f)),
                    Leg(Point(948f, 550f), Point(955f, 735f), Point(962f, 920f)),
                )
                assertFalse("${move.name} should reject standing neutral", detector.update(400L, armsDown, 0.30f).stanceAligned)
                continue
            }

            // Static ready pose must produce 0 phantom strikes
            var phantomReps = 0
            repeat(5) {
                if (detector.update(300L, readyPose, 0.30f).repScored) phantomReps++
            }
            assertEquals("${move.name} static ready scored phantom reps", 0, phantomReps)

            // Static strike hold must score at most 1 initial rep, never continuously
            var heldReps = 0
            repeat(5) {
                if (detector.update(350L, strikeLeftPose, 0.30f).repScored) heldReps++
            }
            assertTrue("${move.name} held strike scored $heldReps reps", heldReps <= 1)

            // Reset and cycle alternating left <-> right techniques cleanly
            detector.reset(move)
            var scored = 0
            val cycles = listOf(strikeLeftPose, strikeRightPose)
            for (targetPose in cycles) {
                if (detector.update(320L, readyPose, 0.30f).repScored) scored++
                if (detector.update(320L, chamberPose, 0.30f).repScored) scored++
                if (detector.update(320L, targetPose, 0.30f).repScored) scored++
                if (detector.update(320L, readyPose, 0.30f).repScored) scored++
            }
            assertTrue("${move.name} expected >= 2 reps from L/R cycles, got $scored", scored >= 2)
        }
    }

    @Test
    fun dojoLogicProgressesFromDemoToPracticeMasteryAndComplete() {
        val curriculum = listOf(
            TaekwondoMove.HORSE_STANCE,
            TaekwondoMove.SIDE_KICK,
            TaekwondoMove.DOUBLE_STRIKE_COMBO,
        )
        val logic = TaekwondoDojoLogic(
            curriculum = curriculum,
            repsPerMove = 2,
            stanceHoldMs = 1000L,
            demoMs = 1000L,
            maxPracticeMs = 15_000L,
            tolerance = 0.30f,
            playerCount = 1,
        )
        assertEquals(TaekwondoStage.DEMO, logic.stage)

        val seenEvents = mutableListOf<TaekwondoEvent>()
        var elapsed = 0L
        var phase = 0
        while (!logic.isComplete && elapsed < 35_000L) {
            val move = logic.currentMove
            val pose = when {
                logic.stage == TaekwondoStage.DEMO -> move.guideReady
                move.trackingKind == TaekwondoTrackingKind.HOLD_STANCE -> move.guideStrike
                else -> when (phase++ % 3) {
                    0 -> move.guideReady
                    1 -> if (logic.padSide(0) < 0) move.guideChamber else move.guideChamber.mirrored()
                    else -> if (logic.padSide(0) < 0) move.guideStrike else move.guideStrike.mirrored()
                }
            }.toTestPose(220f)
            logic.advance(350L, mapOf(0 to pose))
            seenEvents += logic.consumeEvents()
            elapsed += 350L
        }

        assertTrue(logic.isComplete)
        assertEquals(3, logic.masteredMoves)
        assertEquals(TaekwondoBeltTier.BLACK, logic.earnedBeltTier())
        assertTrue(logic.totalStrikes[0] >= 6)
        assertTrue(seenEvents.any { it == TaekwondoEvent.ENTER_PRACTICE })
        assertTrue(seenEvents.any { it is TaekwondoEvent.REP_SCORED })
        assertTrue(seenEvents.any { it is TaekwondoEvent.MOVE_MASTERED })
        assertTrue(seenEvents.any { it is TaekwondoEvent.ENTER_BOARD_BREAK })
        assertTrue(seenEvents.any { it is TaekwondoEvent.BOARD_BROKEN })
        assertTrue(seenEvents.any { it == TaekwondoEvent.SESSION_COMPLETE })
        assertTrue(logic.boardBroken)
        assertTrue(logic.powerScore[0] > 0)
    }

    @Test
    fun sixBeltProgressionAndVelocityPowerGradingAndAuthenticTerminologyWork() {
        assertEquals(6, TaekwondoBeltTier.entries.size)
        assertEquals(
            listOf(
                TaekwondoBeltTier.WHITE,
                TaekwondoBeltTier.YELLOW,
                TaekwondoBeltTier.GREEN,
                TaekwondoBeltTier.BLUE,
                TaekwondoBeltTier.RED,
                TaekwondoBeltTier.BLACK,
            ),
            TaekwondoBeltTier.entries,
        )

        // Rapid snap from chamber -> strike earns KIHAP power while slow static holds earn CLEAN
        val detector = TaekwondoMoveDetector(TaekwondoMove.SIDE_KICK)
        val ready = TaekwondoMove.SIDE_KICK.guideReady.toTestPose(220f)
        val chamber = TaekwondoMove.SIDE_KICK.guideChamber.toTestPose(220f)
        val strike = TaekwondoMove.SIDE_KICK.guideStrike.toTestPose(220f)

        detector.update(40L, ready, 0.30f)
        detector.update(40L, chamber, 0.30f)
        val fastSnap = detector.update(60L, strike, 0.30f)
        assertTrue(fastSnap.repScored)
        assertEquals(TaekwondoStrikePower.KIHAP, fastSnap.power)
        assertTrue(fastSnap.peakSpeed >= 3.2f)
        assertFalse(fastSnap.cue.contains("KIAI", ignoreCase = true))

        detector.reset(TaekwondoMove.SIDE_KICK)
        detector.update(350L, ready, 0.30f)
        detector.update(350L, chamber, 0.30f)
        val slowSnap = detector.update(350L, strike, 0.30f)
        assertTrue(slowSnap.repScored)
        assertEquals(TaekwondoStrikePower.CLEAN, slowSnap.power)

        // Verify authentic Korean terminology across all move hints & cues (no Japanese 'KIAI' or standalone 'OSS')
        val ossWord = Regex("\\bOSS\\b", RegexOption.IGNORE_CASE)
        for (move in TaekwondoMove.entries) {
            assertFalse("${move.name} cue", move.cue.contains("KIAI", ignoreCase = true))
            assertFalse("${move.name} oss", ossWord.containsMatchIn(move.cue))
            assertFalse("${move.name} hint", ossWord.containsMatchIn(move.motionHint))
        }
    }

    @Test
    fun followingTheAnimatedCoachEarnsBothSidesOfAllTwelveMoves() {
        val failures = mutableListOf<String>()
        for (move in TaekwondoMove.entries) for (dt in listOf(8L, 16L, 33L, 50L)) {
            val logic = TaekwondoDojoLogic(listOf(move), 2, 1000, 5000, 10000, .30f, 1)
            logic.jumpTo(0, TaekwondoStage.PRACTICE)
            while (logic.stage == TaekwondoStage.PRACTICE && logic.stageElapsedMs < 5000L) {
                logic.advance(dt, mapOf(0 to logic.guide.toTestPose(180f)))
            }
            if (logic.masteredMoves != 1) failures += "$move at $dt ms with ${logic.totalStrikes[0]} reps"
        }
        assertTrue(failures.toString(), failures.isEmpty())
    }

    @Test
    fun completingOnlyTheWhiteBeltLessonsCannotAwardBlack() {
        val white = TaekwondoCurriculumPlanner.buildCurriculum(TaekwondoBelt.WHITE_BELT)
        val logic = TaekwondoDojoLogic(white, 2, 1000, 400, 10000, .30f, 1)
        logic.jumpTo(white.lastIndex, TaekwondoStage.COMPLETE)
        assertEquals(TaekwondoBeltTier.WHITE, logic.earnedBeltTier())
    }

    @Test
    fun standingIdleThroughAllTwelveTechniquesDoesNotEarnAPromotion() {
        val logic = TaekwondoDojoLogic(TaekwondoMove.entries, 4, 3500, 5000, 30000, .30f, 1)
        val guard = TaekwondoMove.FIGHTING_GUARD.guideStrike.toTestPose()
        while (!logic.isComplete && logic.sessionElapsedMs < 500000) {
            logic.advance(80, mapOf(0 to guard))
        }
        assertTrue(logic.isComplete)
        assertFalse(logic.boardBroken)
        assertFalse(logic.passed)
        assertNull(logic.promotion)
        assertTrue(logic.masteredMoves <= 2)
    }

    @Test
    fun aHalfFormedStanceCannotBeMasteredByWaitingAndAPauseCostsNothing() {
        val move = TaekwondoMove.HORSE_STANCE
        val good = move.guideStrike.toTestPose(200f)
        val noArms = good.copy(left = good.left.copy(hand = null), right = good.right.copy(hand = null))
        val logic = TaekwondoDojoLogic(listOf(move), 2, 1000, 400, 10000, .30f, 1)
        logic.jumpTo(0, TaekwondoStage.PRACTICE)
        logic.advance(600, mapOf(0 to good))
        val progress = logic.stanceRatio(0)
        logic.advance(0, mapOf(0 to noArms))
        assertEquals(progress, logic.stanceRatio(0), 0f)
        logic.advance(4000, mapOf(0 to noArms))
        assertEquals(0, logic.masteredMoves)
        logic.advance(1000, mapOf(0 to good))
        assertEquals(1, logic.masteredMoves)
    }

    @Test
    fun theCoachStillWorksWithFootTipsOffsetFromAnklesAndDelayedInput() {
        val failures = mutableListOf<String>()
        for (move in TaekwondoMove.entries) for (scale in listOf(139f, 225f)) {
            val logic = TaekwondoDojoLogic(listOf(move), 2, 1300, 5000, 15000, .22f, 1)
            logic.jumpTo(0, TaekwondoStage.PRACTICE)
            val queue = ArrayDeque<MotionPose>()
            while (logic.stage == TaekwondoStage.PRACTICE && logic.stageElapsedMs < 6000L) {
                val pose = logic.guide.toTestPose(scale)
                fun offset(leg: Leg, x: Float) = leg.copy(foot = leg.ankle!!.let { Point(it.x + x, it.y + 12f) })
                queue.addLast(pose.copy(leftLeg = offset(pose.leftLeg!!, -18f), rightLeg = offset(pose.rightLeg!!, 18f)))
                val input = if (queue.size > 12) mapOf(0 to queue.removeFirst()) else emptyMap()
                logic.advance(33, input)
            }
            if (logic.masteredMoves != 1) failures += "$move scale=$scale reps=${logic.totalStrikes[0]}"
        }
        assertTrue(failures.toString(), failures.isEmpty())
    }

    @Test
    fun heldStrikeOnEntryOrAfterOcclusionIsNotANewRep() {
        val move = TaekwondoMove.MIDDLE_PUNCH
        val detector = TaekwondoMoveDetector(move)
        val held = move.guideStrike.toTestPose(200f)
        assertFalse(detector.update(20, held, .30f).repScored)
        detector.update(300, move.guideReady.toTestPose(200f), .30f)
        detector.update(50, null, .30f)
        assertFalse(detector.update(20, held, .30f).repScored)
        detector.update(300, move.guideReady.toTestPose(200f), .30f)
        assertTrue(detector.update(100, held, .30f).repScored)
    }

    @Test
    fun boardIsBrokenOnlyOnTheDisplayedSideAtItsActualHeight() {
        val move = TaekwondoMove.SIDE_KICK
        val ready = move.guideReady.toTestPose(200f)
        val left = move.guideStrike.toTestPose(200f)
        for (invalid in listOf("opposite", "above")) {
            val logic = TaekwondoDojoLogic(listOf(move), 2, 1000, 400, 10000, .30f, 2)
            logic.jumpTo(0, TaekwondoStage.BOARD_BREAK)
            val right = move.guideStrike.mirrored().toTestPose(200f)
            val correct = if (logic.boardTargetSide == 1) right else left
            val miss = if (invalid == "opposite") {
                if (correct === left) right else left
            } else {
                fun lift(leg: Leg): Leg {
                    val tip = leg.ankle!!.copy(y = leg.hip.y - 185f)
                    return leg.copy(ankle = tip, foot = tip)
                }
                if (correct === left) left.copy(leftLeg = lift(left.leftLeg!!))
                else right.copy(rightLeg = lift(right.rightLeg!!))
            }
            logic.advance(320, mapOf(1 to ready))
            logic.advance(90, mapOf(1 to miss))
            assertFalse(invalid, logic.boardBroken)
            logic.advance(320, mapOf(1 to ready))
            logic.advance(90, mapOf(1 to correct))
            assertTrue(logic.boardBroken)
            assertEquals(logic.boardTargetSide, logic.boardBrokenSide)
            assertEquals(1, logic.boardBreakerSlot)
        }
    }

    @Test
    fun theFirstFinisherCannotSkipAPartnersPractice() {
        val move = TaekwondoMove.MIDDLE_PUNCH
        val logic = TaekwondoDojoLogic(listOf(move), 2, 1000, 400, 10000, .30f, 2)
        logic.jumpTo(0, TaekwondoStage.PRACTICE)
        val ready = move.guideReady.toTestPose(200f)
        val left = move.guideStrike.toTestPose(200f)
        val right = move.guideStrike.mirrored().toTestPose(200f)
        for (strike in listOf(left, right)) {
            logic.advance(320, mapOf(0 to ready, 1 to ready))
            logic.advance(110, mapOf(0 to strike, 1 to ready))
        }
        assertEquals(TaekwondoStage.PRACTICE, logic.stage)
        assertEquals(2, logic.totalStrikes[0])
        for (strike in listOf(left, right)) {
            logic.advance(320, mapOf(0 to ready, 1 to ready))
            logic.advance(110, mapOf(0 to strike, 1 to strike))
        }
        assertEquals(listOf(2, 2), logic.totalStrikes.toList())
        assertEquals(TaekwondoStage.MOVE_MASTERED, logic.stage)
        val feedback = logic.consumeEvents().filterIsInstance<TaekwondoEvent.REP_SCORED>()
        for (slot in 0..1) {
            assertEquals(logic.powerScore[slot], feedback.filter { it.slot == slot }.sumOf { it.points })
        }
    }

    @Test
    fun boardBreakStageCompletesOnStrikeOrSafetyTimeout() {
        val logic = TaekwondoDojoLogic(
            curriculum = listOf(TaekwondoMove.SIDE_KICK),
            repsPerMove = 2,
            stanceHoldMs = 1000L,
            demoMs = 500L,
            maxPracticeMs = 10_000L,
            tolerance = 0.30f,
            playerCount = 1,
        )
        logic.jumpTo(0, TaekwondoStage.BOARD_BREAK)
        assertEquals(TaekwondoStage.BOARD_BREAK, logic.stage)
        assertFalse(logic.boardBroken)

        logic.advance(20_000L, emptyMap())
        assertTrue(logic.isComplete)
        assertFalse(logic.boardBroken)
        assertTrue(logic.consumeEvents().any { it == TaekwondoEvent.SESSION_COMPLETE })
    }

    @Test
    fun multiplayerLogicTracksIndependentRepsAndBoardBreakerSlot() {
        val logic = TaekwondoDojoLogic(
            curriculum = listOf(TaekwondoMove.MIDDLE_PUNCH, TaekwondoMove.SIDE_KICK),
            repsPerMove = 2,
            stanceHoldMs = 1000L,
            demoMs = 400L,
            maxPracticeMs = 15_000L,
            tolerance = 0.30f,
            playerCount = 2,
        )
        logic.advance(450L, emptyMap())
        assertEquals(TaekwondoStage.PRACTICE, logic.stage)

        val punchReady = TaekwondoMove.MIDDLE_PUNCH.guideReady.toTestPose(220f)
        val punchLeft = TaekwondoMove.MIDDLE_PUNCH.guideStrike.toTestPose(220f)
        // Only slot 1 punches twice; slot 0 stays neutral
        logic.advance(320L, mapOf(0 to punchReady, 1 to punchReady))
        logic.advance(320L, mapOf(0 to punchReady, 1 to punchLeft))
        assertEquals(0, logic.moveReps[0])
        assertEquals(1, logic.moveReps[1])
        assertTrue(logic.powerScore[1] > 0)
        assertEquals(0, logic.powerScore[0])

        // Jump to finale board break and let slot 1 land the breaking kick
        logic.jumpTo(1, TaekwondoStage.BOARD_BREAK)
        val kickReady = TaekwondoMove.SIDE_KICK.guideReady.toTestPose(220f)
        val kickStrike = TaekwondoMove.SIDE_KICK.guideStrike.toTestPose(220f)
        logic.advance(300L, mapOf(0 to kickReady, 1 to kickReady))
        logic.advance(80L, mapOf(0 to kickReady, 1 to kickStrike))
        assertTrue(logic.boardBroken)
        assertEquals(1, logic.boardBreakerSlot)
    }

    @Test
    fun jumpToStatesAndSlotResetAndThreeStarAchievementAtMinimumRepsWork() {
        val logic = TaekwondoDojoLogic(
            curriculum = TaekwondoMove.entries,
            repsPerMove = 2,
            stanceHoldMs = 1000L,
            demoMs = 500L,
            maxPracticeMs = 10_000L,
            tolerance = 0.30f,
            playerCount = 3,
        )

        logic.jumpTo(6, TaekwondoStage.MOVE_MASTERED)
        assertEquals(7, logic.masteredMoves)
        assertEquals(2, logic.moveReps[0])
        assertTrue(logic.isBeltMastered(TaekwondoBeltTier.WHITE))
        assertFalse(logic.isBeltMastered(TaekwondoBeltTier.BLACK))

        logic.jumpTo(11, TaekwondoStage.COMPLETE)
        assertEquals(24, logic.totalStrikes[0])
        assertEquals(0, logic.totalStrikes[1])
        assertEquals(0, logic.totalStrikes[2])

        logic.resetSlot(0)
        assertEquals(0, logic.totalStrikes[0])
        assertEquals(0, logic.powerScore[0])
        assertEquals(0, logic.moveReps[0])

        // Verify 3-star achievability even at minimum taekwondoRepsPerMove = 2 (12 moves * 2 + 1 board break)
        val starsAll = StarRating.compute(points = 12 * 2 + 25 + 4, target = 12 * 2, won = true)
        assertEquals(3, starsAll)
        val starsWhite = StarRating.compute(points = 4 * 2 + 9 + 4, target = 4 * 2, won = true)
        assertEquals(3, starsWhite)
    }

    @Test
    fun gameRosterIntegrationEnforcesRaisedHandJoinAndKeepsTheDepartedSeatReserved() {
        val settings = AppSettings(maxPlayers = 2, countdownSeconds = 0, soundOn = false, taekwondoBelt = TaekwondoBelt.WHITE_BELT, taekwondoRepsPerMove = 2)
        val transform = FrameTransform(1920f, 1080f, 1280f, 960f, mirror = false)
        val roster = GameRoster(joinHoldMs = 500L)
        val game = TaekwondoDojoGame(settings, sound = null)

        fun simPerson(trackId: Int, x: Float, raised: Boolean): TrackedPlayer {
            val lms = MutableList(33) { Landmark(x, 0.50f, 0f) }
            lms[PoseLandmarks.NOSE] = Landmark(x, 0.28f, 1f)
            lms[PoseLandmarks.LEFT_SHOULDER] = Landmark(x - 0.06f, 0.38f, 1f)
            lms[PoseLandmarks.RIGHT_SHOULDER] = Landmark(x + 0.06f, 0.38f, 1f)
            lms[PoseLandmarks.LEFT_HIP] = Landmark(x - 0.05f, 0.60f, 1f)
            lms[PoseLandmarks.RIGHT_HIP] = Landmark(x + 0.05f, 0.60f, 1f)
            lms[PoseLandmarks.LEFT_WRIST] = Landmark(x - 0.08f, if (raised) 0.20f else 0.56f, 1f)
            lms[PoseLandmarks.RIGHT_WRIST] = Landmark(x + 0.08f, 0.56f, 1f)
            lms[PoseLandmarks.LEFT_KNEE] = Landmark(x - 0.06f, 0.76f, 1f)
            lms[PoseLandmarks.RIGHT_KNEE] = Landmark(x + 0.06f, 0.76f, 1f)
            lms[PoseLandmarks.LEFT_ANKLE] = Landmark(x - 0.07f, 0.90f, 1f)
            lms[PoseLandmarks.RIGHT_ANKLE] = Landmark(x + 0.07f, 0.90f, 1f)
            return TrackedPlayer(trackId, lms)
        }

        // Touch start -> waits even with unenrolled bystander present (arms down)
        roster.startRound(maxGameSlots = 2, starter = null, timestampMs = 0L)
        val bystanderOnly = roster.update(100L, 100L, listOf(simPerson(10, 0.35f, raised = false)), transform, 0.5f, emptySet(), 2)
        assertTrue(bystanderOnly.activePlayers.isEmpty())
        game.update(100L, bystanderOnly.activePlayers, transform, settings)
        assertEquals("Waiting for player", game.summary().phase)

        // Player 1 holds raised hand to enroll solo; bystander remains excluded
        var t = 100L
        var active = emptyList<TrackedPlayer>()
        repeat(8) {
            t += 100L
            val upd = roster.update(100L, t, listOf(simPerson(1, 0.35f, raised = true), simPerson(2, 0.65f, raised = false)), transform, 0.5f, emptySet(), 2)
            active = upd.activePlayers
        }
        assertEquals(1, active.size)
        assertEquals(0, active[0].slot)
        game.update(100L, active, transform, settings)
        assertTrue(game.summary().phase.contains("Watch Demo"))

        // Second player holds a hand up to claim slot 1
        repeat(8) {
            t += 100L
            val upd = roster.update(100L, t, listOf(simPerson(1, 0.35f, raised = false), simPerson(2, 0.65f, raised = true)), transform, 0.5f, emptySet(), 2)
            active = upd.activePlayers
        }
        assertEquals(2, active.size)
        game.update(100L, active, transform, settings)

        // Player 2 goes missing, but retains ownership of that seat
        repeat(4) {
            t += 150L
            val upd = roster.update(150L, t, listOf(simPerson(1, 0.35f, raised = false)), transform, 0.5f, emptySet(), 2)
            active = upd.activePlayers
        }
        assertEquals(1, active.size)
        game.update(150L, active, transform, settings)
        assertEquals(0, game.summary().scores.getOrElse(1) { 0 })
        assertEquals(listOf(1), roster.missingSlots)
        assertEquals(null, roster.nextOpenSlot)
        game.debugJumpTo("HORSE_STANCE", "MOVE_MASTERED")
        val credit = game.summary().scores[0]
        assertTrue(credit > 0)
        game.update(150L, emptyList(), transform, settings)
        assertEquals(credit, game.summary().scores[0])
    }

    @Test
    fun taekwondoSettingsGoalAndGameKindIntegrateCleanly() {
        assertTrue(GameKind.entries.contains(GameKind.TAEKWONDO_DOJO))
        assertEquals(GameKind.TAEKWONDO_DOJO, GameKind.TAEKWONDO_DOJO.next.previous)
        assertTrue(GoalSetting.entries.contains(GoalSetting.TAEKWONDO_DOJO))

        val defaults = AppSettings()
        assertEquals(TaekwondoBelt.ALL_BELTS, defaults.taekwondoBelt)
        assertEquals(4, defaults.taekwondoRepsPerMove)
        assertEquals(5, defaults.taekwondoDemoSeconds)
        val hold = SettingSpecs.all.single { it.key == "taekwondoHoldSeconds" }
        assertNull(hold.validate(defaults.taekwondoHoldSeconds))
        assertNotNull(hold.validate(0f))
        val practice = SettingSpecs.all.single { it.key == "taekwondoPracticeSeconds" }
        assertNull(practice.validate(defaults.taekwondoPracticeSeconds))
        assertNotNull(practice.validate(120f))

        val repsSpec = SettingSpecs.all.first { it.key == "taekwondoRepsPerMove" }
        assertNull(repsSpec.validate(2f))
        assertNull(repsSpec.validate(8f))
        assertNotNull(repsSpec.validate(9f))

        val demoSpec = SettingSpecs.all.first { it.key == "taekwondoDemoSeconds" }
        assertNull(demoSpec.validate(2f))
        assertNull(demoSpec.validate(10f))
        assertNotNull(demoSpec.validate(11f))
    }
}
