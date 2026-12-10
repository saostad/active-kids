package com.activekids.game.motion

import com.activekids.settings.GameDifficulty
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PovAdventuresLogicTest {
    private val neutralPose = MotionPose(
        left = Arm(Point(860f, 450f), Point(720f, 450f)),
        right = Arm(Point(1060f, 450f), Point(1200f, 450f)),
        hipCenter = Point(960f, 690f),
        torsoHeight = 240f,
    )

    @Test
    fun coasterRushGradesAllActionsAwardsDoubleThrillAndChargesMisses() {
        val logic = CoasterRushLogic(playerCount = 2, difficulty = GameDifficulty.MEDIUM)
        logic.calibrate(0, neutralPose)
        logic.calibrate(1, neutralPose)

        // Advance to Cue 1 (HANDS_UP at 4200ms) -> both raise hands for Double Thrill
        val handsUp = neutralPose.copy(
            left = Arm(Point(860f, 450f), Point(770f, 290f)),
            right = Arm(Point(1060f, 450f), Point(1150f, 290f)),
        )
        var t = 0L
        var gotDoubleThrill = false
        while (t < 5_000L) {
            val cue = logic.activeCue()
            val pose = if (cue != null && cue.inActionWindow) handsUp else neutralPose
            logic.advance(100L, mapOf(0 to pose, 1 to pose))
            t += 100L
            if (logic.events.any { it.type == CoasterEventType.DOUBLE_THRILL }) gotDoubleThrill = true
        }
        assertTrue("Expected DOUBLE_THRILL when both players raise hands on cue 1", gotDoubleThrill)
        assertEquals(0, logic.collisions)

        // Ignore Cue 2 (LEAN_LEFT around 8700ms) -> charges 1 miss
        var gotMiss = false
        while (t < 11_000L) {
            logic.advance(100L, mapOf(0 to neutralPose, 1 to neutralPose))
            t += 100L
            if (logic.events.any { it.type == CoasterEventType.MISSED }) gotMiss = true
        }
        assertTrue("Expected missed cue after 8700ms + late window", gotMiss)
        assertEquals(1, logic.collisions)
    }

    @Test
    fun coasterRushTracksThrillTelemetryDoubleThrillsAndSlotChecks() {
        val logic = CoasterRushLogic(playerCount = 2, difficulty = GameDifficulty.MEDIUM)
        logic.calibrate(0, neutralPose)
        logic.calibrate(1, neutralPose)

        val handsUp = neutralPose.copy(
            left = Arm(Point(860f, 450f), Point(770f, 290f)),
            right = Arm(Point(1060f, 450f), Point(1150f, 290f)),
        )
        var t = 0L
        var clearedWhileWindow = false
        var sawThrillFlash = false
        while (t < 3_700L) {
            val cue = logic.activeCue()
            val pose = if (cue != null && cue.msUntilTarget <= 350L) handsUp else neutralPose
            logic.advance(100L, mapOf(0 to pose, 1 to pose))
            t += 100L
            if (logic.isSlotClearedForCurrentCue(0) && logic.isSlotClearedForCurrentCue(1)) {
                clearedWhileWindow = true
            }
            if (logic.thrillFlashMs > 0L) sawThrillFlash = true
        }
        assertTrue("Expected both slots marked cleared during cue 1 window", clearedWhileWindow)
        assertEquals(1, logic.doubleThrills)
        assertTrue(logic.perfectCues >= 1)
        assertTrue(sawThrillFlash)
        assertTrue("Expected thrill speed >= 48 MPH, got ${logic.speedMph}", logic.speedMph >= 48)
        assertTrue("Expected G-force >= 1.2G, got ${logic.gForceTenths}", logic.gForceTenths >= 12)
        assertTrue("Expected faster-than-1x coaster video playback", CoasterRushGame.PLAYBACK_SPEED > 1.1f)
    }

}
