package com.activekids.game

import com.activekids.game.motion.Arm
import com.activekids.game.motion.ExerciseRepDetector
import com.activekids.game.motion.ExerciseTrackingKind
import com.activekids.game.motion.Leg
import com.activekids.game.motion.MorningExercise
import com.activekids.game.motion.MorningWorkoutLogic
import com.activekids.game.motion.MotionPose
import com.activekids.game.motion.Point
import com.activekids.game.motion.ScheduledWorkoutStep
import com.activekids.game.motion.WorkoutEvent
import com.activekids.game.motion.WorkoutPhase
import com.activekids.game.motion.WorkoutSessionPlanner
import com.activekids.game.motion.WorkoutStage
import com.activekids.game.motion.computeBreathState
import com.activekids.game.motion.toTestPose
import com.activekids.settings.AppSettings
import com.activekids.settings.SettingSpecs
import com.activekids.settings.WorkoutDuration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MorningWorkoutTest {
    @Test
    fun allMorningExercisesHaveValidGuidesAtSmallAndLargeScales() {
        assertEquals(24, MorningExercise.entries.size)
        for (ex in MorningExercise.entries) {
            assertTrue("${ex.name} guideA small", ex.guideA.matches(ex.guideA.toTestPose(130f), 0.30f))
            assertTrue("${ex.name} guideA large", ex.guideA.matches(ex.guideA.toTestPose(270f), 0.30f))
            assertTrue("${ex.name} guideB small", ex.guideB.matches(ex.guideB.toTestPose(130f), 0.30f))
            assertTrue("${ex.name} guideB large", ex.guideB.matches(ex.guideB.toTestPose(270f), 0.30f))
            if (ex.trackingKind == ExerciseTrackingKind.HOLD_STRETCH) {
                assertTrue(
                    "${ex.name} evaluateStretch",
                    ex.guideA.evaluateStretch(ex.guideA.toTestPose(200f), 0.30f, ex.seated).allMatched,
                )
            }
        }
    }

    @Test
    fun workoutPlannerBuildsAccurate10And15And20And30MinuteSessionsWithSeatedVariedCoolDown() {
        for (duration in WorkoutDuration.entries) {
            val schedule = WorkoutSessionPlanner.buildSchedule(duration, workSeconds = 35, restSeconds = 15)
            val totalSeconds = schedule.sumOf { it.totalMs } / 1000L
            assertEquals(duration.minutes * 60L, totalSeconds)
            assertEquals(0L, schedule.first().restMs)

            val phases = schedule.map { it.exercise.phase }.toSet()
            assertEquals(WorkoutPhase.entries.toSet(), phases)

            // Phase order is strictly non-decreasing from Warm-Up -> Cardio -> Strength -> Cool-Down
            val ordinals = schedule.map { it.exercise.phase.ordinal }
            assertEquals(ordinals.sorted(), ordinals)
            assertEquals(MorningExercise.SUNRISE_STRETCH, schedule.last().exercise)

            val cooldown = schedule.filter { it.exercise.phase == WorkoutPhase.COOLDOWN }
            assertEquals(cooldown.size, cooldown.map { it.exercise }.toSet().size)
            assertTrue("Expected seated floor stretches in ${duration.name}", cooldown.count { it.exercise.seated } >= 2)
            assertTrue(cooldown.any { it.exercise == MorningExercise.SEATED_BUTTERFLY })

            val leftStep = cooldown.first { it.exercise == MorningExercise.STRETCH_LEFT }
            val rightStep = cooldown.first { it.exercise == MorningExercise.STRETCH_RIGHT }
            assertEquals(leftStep.index + 1, rightStep.index)
            assertTrue("Left side stretch should be shorter than 35s, was ${leftStep.workMs}", leftStep.workMs < 35_000L)
            assertTrue("Right side stretch should be shorter than 35s, was ${rightStep.workMs}", rightStep.workMs < 35_000L)
            assertTrue("Side switch rest should be quicker than 15s, was ${rightStep.restMs}", rightStep.restMs < 15_000L)

            val standardRestOk = schedule.drop(1)
                .filter { it.exercise.restBeforeScale >= 0.99f }
                .all { it.restMs == 15_000L }
            assertTrue(standardRestOk)
        }

        // Edge interval lengths hit exact totals too
        for ((w, r) in listOf(20 to 5, 60 to 30)) {
            for (duration in WorkoutDuration.entries) {
                val edge = WorkoutSessionPlanner.buildSchedule(duration, workSeconds = w, restSeconds = r)
                assertEquals(duration.minutes * 60L, edge.sumOf { it.totalMs } / 1000L)
            }
        }
    }

    @Test
    fun coolDownStretchMatchingTurnsAllBodyPartsGreenForRealisticOverheadSideAndSeatedPoses() {
        val scale = 200f
        fun pt(nx: Float, ny: Float) = Point(900f + nx * scale, 550f + ny * scale)
        val seatedLeft = Leg(pt(-0.22f, 0f), pt(-0.84f, 0.30f), pt(-0.14f, 0.56f))
        val seatedRight = Leg(pt(0.22f, 0f), pt(0.84f, 0.30f), pt(0.14f, 0.56f))
        val standLeft = Leg(pt(-0.22f, 0f), pt(-0.25f, 0.85f), pt(-0.28f, 1.70f))
        val standRight = Leg(pt(0.22f, 0f), pt(0.25f, 0.85f), pt(0.28f, 1.70f))

        // 1. Overhead stretch with straight-up arms, slightly curved arch, or wrists clipped out of frame
        val straightUp = MotionPose(
            Arm(pt(-0.38f, -1.0f), pt(-0.35f, -1.92f), pt(-0.36f, -1.46f)),
            Arm(pt(0.38f, -1.0f), pt(0.35f, -1.92f), pt(0.36f, -1.46f)),
            pt(0f, 0f), scale, seatedLeft, seatedRight,
        )
        assertTrue(MorningExercise.SUNRISE_STRETCH.guideA.evaluateStretch(straightUp, 0.30f, seated = true).allMatched)

        val archUp = straightUp.copy(
            left = Arm(pt(-0.38f, -1.0f), pt(-0.18f, -1.88f), pt(-0.46f, -1.46f)),
            right = Arm(pt(0.38f, -1.0f), pt(0.18f, -1.88f), pt(0.46f, -1.46f)),
        )
        assertTrue(MorningExercise.SUNRISE_STRETCH.guideA.evaluateStretch(archUp, 0.30f, seated = true).allMatched)

        val clippedHands = straightUp.copy(
            left = straightUp.left.copy(hand = null),
            right = straightUp.right.copy(hand = null),
        )
        assertTrue(MorningExercise.SUNRISE_STRETCH.guideA.evaluateStretch(clippedHands, 0.30f, seated = true).allMatched)

        // Arms hanging down at sides or held horizontally must NOT match overhead sunrise
        val armsDown = straightUp.copy(
            left = Arm(pt(-0.38f, -1.0f), pt(-0.48f, -0.05f), pt(-0.46f, -0.52f)),
            right = Arm(pt(0.38f, -1.0f), pt(0.48f, -0.05f), pt(0.46f, -0.52f)),
        )
        val downStatus = MorningExercise.SUNRISE_STRETCH.guideA.evaluateStretch(armsDown, 0.30f, seated = true)
        assertFalse(downStatus.leftArm)
        assertFalse(downStatus.rightArm)

        // 2. Standing Left Side Stretch with support hand resting on hip
        val sideWithHandOnHip = MotionPose(
            Arm(pt(-0.48f, -0.92f), pt(-0.28f, -0.04f), pt(-0.74f, -0.50f)),
            Arm(pt(0.28f, -1.04f), pt(-0.22f, -1.84f), pt(0.12f, -1.48f)),
            pt(0f, 0f), scale, standLeft, standRight,
        )
        assertTrue(MorningExercise.STRETCH_LEFT.guideA.evaluateStretch(sideWithHandOnHip, 0.30f, seated = false).allMatched)

        // 3. Seated Butterfly / Straddle match folded legs even with occluded ankles, and reject standing legs
        val butterflyOccludedAnkles = MorningExercise.SEATED_BUTTERFLY.guideA.toTestPose(scale).let { base ->
            base.copy(
                leftLeg = base.leftLeg?.copy(ankle = null),
                rightLeg = base.rightLeg?.copy(ankle = null),
            )
        }
        assertTrue(MorningExercise.SEATED_BUTTERFLY.guideA.evaluateStretch(butterflyOccludedAnkles, 0.30f, seated = true).allMatched)

        val standingInSeated = MorningExercise.SEATED_BUTTERFLY.guideA.toTestPose(scale).copy(
            leftLeg = standLeft,
            rightLeg = standRight,
        )
        val seatedCheck = MorningExercise.SEATED_BUTTERFLY.guideA.evaluateStretch(standingInSeated, 0.30f, seated = true)
        assertFalse(seatedCheck.leftLeg)
        assertFalse(seatedCheck.rightLeg)
    }

    @Test
    fun breathStateCyclesSmoothlyBetweenInhaleAndExhale() {
        val start = computeBreathState(0L)
        val midIn = computeBreathState(1500L)
        val peak = computeBreathState(2999L)
        val midOut = computeBreathState(4500L)
        val end = computeBreathState(6000L)

        assertTrue(start.inhaling)
        assertEquals(0f, start.level, 0.01f)
        assertTrue(midIn.inhaling)
        assertEquals(0.5f, midIn.level, 0.05f)
        assertTrue(peak.level > 0.99f)
        assertFalse(midOut.inhaling)
        assertEquals(0.5f, midOut.level, 0.05f)
        assertTrue(end.inhaling)
        assertEquals(0f, end.level, 0.01f)
    }

    @Test
    fun repDetectorCountsAllDynamicExerciseTypesAndCoolDownStretches() {
        val dynamicKinds = ExerciseTrackingKind.entries.filter { it != ExerciseTrackingKind.HOLD_STRETCH }
        for (kind in dynamicKinds) {
            val ex = MorningExercise.entries.first { it.trackingKind == kind }
            val detector = ExerciseRepDetector(ex)
            val poseA = ex.guideA.toTestPose(220f)
            val poseB = ex.guideB.toTestPose(220f)

            // Holding static poseA repeatedly must not rack up phantom reps
            var staticReps = 0
            repeat(4) {
                if (detector.update(250L, poseA, 0.30f).repAdded) staticReps++
            }
            val initialAllowed = if (staticReps <= 1) true else false
            assertTrue("${ex.name} static pose counted $staticReps reps", initialAllowed)

            // Oscillating guideA <-> guideB counts clean reps
            var reps = 0
            repeat(4) {
                if (detector.update(300L, poseA, 0.30f).repAdded) reps++
                if (detector.update(300L, poseB, 0.30f).repAdded) reps++
            }
            assertTrue("${ex.name} (${kind.name}) expected >= 3 reps from oscillation, got $reps", reps >= 3)
        }

        // Cool-down stretch evaluates aligned posture without counting phantom reps
        val stretch = MorningExercise.STRETCH_LEFT
        val detector = ExerciseRepDetector(stretch)
        val result = detector.update(500L, stretch.guideA.toTestPose(220f), 0.30f)
        assertFalse(result.repAdded)
        assertTrue(result.stretchAligned)
    }

    @Test
    fun morningWorkoutLogicRunsFullSessionAndFiresEvents() {
        val schedule = listOf(
            ScheduledWorkoutStep(0, MorningExercise.OVERHEAD_REACH, workMs = 4000L, restMs = 0L),
            ScheduledWorkoutStep(1, MorningExercise.SQUATS, workMs = 4000L, restMs = 1000L),
            ScheduledWorkoutStep(2, MorningExercise.SUNRISE_STRETCH, workMs = 3000L, restMs = 1000L),
        )
        val logic = MorningWorkoutLogic(schedule, tolerance = 0.30f, playerCount = 1)
        assertEquals(WorkoutStage.WORK, logic.stage)

        val seenEvents = mutableListOf<WorkoutEvent>()
        var elapsed = 0L
        var phaseToggle = false
        while (!logic.isComplete && elapsed < 30_000L) {
            val ex = logic.currentStep.exercise
            val pose = (if (phaseToggle) ex.guideB else ex.guideA).toTestPose(220f)
            phaseToggle = !phaseToggle
            logic.advance(400L, mapOf(0 to pose))
            seenEvents += logic.consumeEvents()
            elapsed += 400L
        }

        assertTrue(logic.isComplete)
        assertEquals(0, logic.remainingSessionSeconds)
        assertTrue(logic.totalReps[0] > 0)
        assertTrue(logic.stretchSeconds[0] > 0)
        assertTrue(logic.caloriesBurned > 0f)
        assertTrue(seenEvents.any { it is WorkoutEvent.REP_SCORED })
        assertTrue(seenEvents.any { it == WorkoutEvent.ENTER_REST })
        assertTrue(seenEvents.any { it == WorkoutEvent.ENTER_WORK })
        assertTrue(seenEvents.any { it == WorkoutEvent.SESSION_COMPLETE })
    }

    @Test
    fun morningWorkoutSettingsAndGameKindIntegration() {
        assertTrue(GameKind.entries.contains(GameKind.MORNING_WORKOUT))
        assertEquals(GameKind.MORNING_WORKOUT, GameKind.MORNING_WORKOUT.next.previous)
        assertEquals(Int.MAX_VALUE.coerceAtMost(10), GameKind.MORNING_WORKOUT.roundGoal(AppSettings(roundSeconds = 60)).target)

        val defaults = AppSettings()
        assertEquals(WorkoutDuration.MIN_15, defaults.workoutDuration)
        assertEquals(35, defaults.workoutWorkSeconds)
        assertEquals(15, defaults.workoutRestSeconds)

        val workSpec = SettingSpecs.all.first { it.key == "workoutWorkSeconds" }
        assertNull(workSpec.validate(20f))
        assertNull(workSpec.validate(60f))
        assertNotNull(workSpec.validate(65f))

        val restSpec = SettingSpecs.all.first { it.key == "workoutRestSeconds" }
        assertNull(restSpec.validate(5f))
        assertNull(restSpec.validate(30f))
        assertNotNull(restSpec.validate(35f))
    }
}
