package com.activekids.game

import com.activekids.game.motion.Arm
import com.activekids.game.motion.Leg
import com.activekids.game.motion.MotionPose
import com.activekids.game.motion.Point
import com.activekids.game.motion.TaekwondoBeltTier
import com.activekids.game.motion.TaekwondoCurriculumPlanner
import com.activekids.game.motion.TaekwondoDojoLogic
import com.activekids.game.motion.TaekwondoEvent
import com.activekids.game.motion.TaekwondoMove
import com.activekids.game.motion.TaekwondoMoveDetector
import com.activekids.game.motion.TaekwondoStage
import com.activekids.game.motion.TaekwondoTrackingKind
import com.activekids.game.motion.toTestPose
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
                    1 -> move.guideChamber
                    else -> if ((phase / 3) % 2 == 0) move.guideStrike else move.guideStrike.mirrored()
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
        assertTrue(seenEvents.any { it == TaekwondoEvent.SESSION_COMPLETE })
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
