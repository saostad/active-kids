package com.activekids.game

import com.activekids.game.motion.FlowEvent
import com.activekids.game.motion.TrainerEvent
import com.activekids.game.motion.YogaFlowLogic
import com.activekids.game.motion.YogaFlowStage
import com.activekids.game.motion.YogaFormCoach
import com.activekids.game.motion.YogaPhase
import com.activekids.game.motion.YogaPose
import com.activekids.game.motion.YogaSessionPlanner
import com.activekids.game.motion.YogaTrainerLogic
import com.activekids.game.motion.YogaTrainerStage
import com.activekids.game.motion.toTestPose
import com.activekids.settings.YogaDuration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YogaSessionsTest {
    @Test
    fun allTwentyOneYogaPosesMatchAtSmallAndLargeScales() {
        assertEquals(21, YogaPose.entries.size)
        for (pose in YogaPose.entries) {
            assertTrue(pose.name, pose.guide.matches(pose.guide.toTestPose(120f), 0.30f))
            assertTrue(pose.name, pose.guide.matches(pose.guide.toTestPose(280f), 0.30f))
        }
    }

    @Test
    fun yogaFormCoachIdentifiesLimbsAndPraisesFullAlignment() {
        val target = YogaPose.WARRIOR_TWO_LEFT
        val good = YogaFormCoach.coach(target, target.guide.toTestPose(), 0.30f)
        assertTrue(good.aligned)
        assertEquals(1f, good.alignment, 0.001f)

        val wrongArm = YogaPose.MOUNTAIN.guide.toTestPose().copy(
            leftLeg = target.guide.toTestPose().leftLeg,
            rightLeg = target.guide.toTestPose().rightLeg,
        )
        val feedback = YogaFormCoach.coach(target, wrongArm, 0.30f)
        assertFalse(feedback.aligned)
        assertTrue(feedback.coachingCue.contains("arm", ignoreCase = true))

        val missing = YogaFormCoach.coach(target, null, 0.30f)
        assertFalse(missing.aligned)
        assertEquals(0f, missing.alignment, 0.001f)
    }

    @Test
    fun yogaFlowPlannerBuildsAccurate15And20And30MinuteClasses() {
        for (duration in YogaDuration.entries) {
            val schedule = YogaSessionPlanner.buildFlowSchedule(duration, holdSeconds = 25, restSeconds = 6)
            val totalSeconds = schedule.sumOf { it.totalMs } / 1000L
            assertEquals(duration.minutes * 60L, totalSeconds)
            val phases = schedule.map { it.phase }.distinct()
            assertEquals(YogaPhase.entries.toList(), phases)
            assertTrue(schedule.zipWithNext().all { (previous, next) -> previous.phase.ordinal <= next.phase.ordinal })
            assertTrue(schedule.any { it.phase == YogaPhase.COOLDOWN && it.pose.phase == YogaPhase.WARM_UP })
            assertEquals(YogaPose.PRAYER_MOUNTAIN, schedule.last().pose)
        }
    }

    @Test
    fun yogaTrainerAdvancesThroughCurriculumAndTracksMastery() {
        val curriculum = listOf(YogaPose.MOUNTAIN, YogaPose.CHAIR)
        val logic = YogaTrainerLogic(
            curriculum = curriculum,
            masteryHoldMs = 1000L,
            transitionMs = 500L,
            maxAttemptMs = 10_000L,
            tolerance = 0.30f,
            playerCount = 1,
        )
        assertEquals(YogaTrainerStage.TRANSITION, logic.stage)
        logic.advance(500L, mapOf(0 to YogaPose.MOUNTAIN.guide.toTestPose()))
        assertEquals(YogaTrainerStage.PRACTICE, logic.stage)

        logic.advance(1000L, mapOf(0 to YogaPose.MOUNTAIN.guide.toTestPose()))
        assertEquals(YogaTrainerStage.MASTERED, logic.stage)
        assertEquals(1, logic.masteredCounts[0])
        assertTrue(TrainerEvent.POSE_MASTERED in logic.consumeEvents())

        logic.advance(YogaTrainerLogic.MASTERED_CELEBRATE_MS, emptyMap())
        assertEquals(1, logic.poseIndex)
        assertEquals(YogaTrainerStage.TRANSITION, logic.stage)
    }

    @Test
    fun yogaFlowCompletesFullScheduledSession() {
        val schedule = YogaSessionPlanner.buildFlowSchedule(totalSeconds = 60, holdSeconds = 10, restSeconds = 5)
        val logic = YogaFlowLogic(schedule, tolerance = 0.30f, playerCount = 1)
        assertEquals(YogaFlowStage.TRANSITION, logic.stage)

        var elapsed = 0L
        while (!logic.isComplete && elapsed < 120_000L) {
            val pose = logic.currentStep.pose.guide.toTestPose()
            logic.advance(1000L, mapOf(0 to pose))
            elapsed += 1000L
        }
        assertTrue(logic.isComplete)
        assertEquals(0, logic.remainingSessionSeconds)
        assertTrue(logic.alignedSeconds[0] > 0)
        assertTrue(FlowEvent.SESSION_COMPLETE in logic.consumeEvents())
    }

    @Test
    fun yogaFlowKeepsParticipantHistoryAndClearsFeedbackBetweenPoses() {
        val schedule = YogaSessionPlanner.buildFlowSchedule(totalSeconds = 60, holdSeconds = 10, restSeconds = 5)
        val flow = YogaFlowLogic(schedule, tolerance = 0.30f, playerCount = 4)
        val first = flow.currentStep
        val pose = first.pose.guide.toTestPose()
        flow.advance(first.restMs + 1000L, mapOf(2 to pose))
        assertEquals(setOf(2), flow.visibleSlots)
        assertTrue(flow.lastFeedback[2]!!.aligned)

        flow.advance(first.holdMs - 1000L, mapOf(2 to pose))
        assertEquals(YogaFlowStage.TRANSITION, flow.stage)
        assertNull(flow.lastFeedback[2])
        flow.advance(1000L, emptyMap())
        assertTrue(flow.visibleSlots.isEmpty())
        assertEquals(setOf(2), flow.participants)
    }
}
