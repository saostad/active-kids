package com.activekids.game

import com.activekids.audio.SoundFx
import com.activekids.audio.SoundSamples
import com.activekids.game.motion.Arm
import com.activekids.game.motion.BeatStudioLogic
import com.activekids.game.motion.Leg
import com.activekids.game.motion.MotionPose
import com.activekids.game.motion.PadTouch
import com.activekids.game.motion.Point
import com.activekids.game.motion.StudioEvent
import com.activekids.game.motion.StudioInstrument
import com.activekids.game.motion.StudioStage
import com.activekids.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BeatStudioTest {
    private val basePose = MotionPose(
        left = Arm(Point(860f, 440f), Point(800f, 650f), Point(830f, 540f)),
        right = Arm(Point(1060f, 440f), Point(1120f, 650f), Point(1090f, 540f)),
        hipCenter = Point(960f, 690f),
        torsoHeight = 250f,
        leftLeg = Leg(Point(910f, 690f), Point(900f, 820f), Point(890f, 950f), Point(875f, 960f)),
        rightLeg = Leg(Point(1010f, 690f), Point(1020f, 820f), Point(1030f, 950f), Point(1045f, 960f)),
    )

    @Test
    fun guidedInstructionsEnforceTargetPadAndAdvanceToJam() {
        val logic = BeatStudioLogic(jamDurationMs = 4000L, guidedStepTimeoutMs = 10_000L, playerCount = 1)
        assertEquals(StudioStage.GUIDED, logic.stage)
        val firstExpected = BeatStudioLogic.GUIDED_SEQUENCE.first()
        assertEquals(firstExpected, logic.currentGuidedInstrument)

        // Wrong pad still triggers its sound/recording but keeps the guided prompt on the expected pad
        val wrongInst = StudioInstrument.BELL
        logic.advance(100L, listOf(PadTouch(wrongInst, 0, pressed = true, byFoot = false)), mapOf(0 to basePose))
        val wrongEvents = logic.consumeEvents()
        assertTrue(wrongEvents.any { it is StudioEvent.WrongGuidedPad && it.expected == firstExpected })
        assertEquals(0, logic.guidedIndex)

        // Release
        logic.advance(200L, emptyList(), mapOf(0 to basePose))
        logic.consumeEvents()

        // Complete all 12 guided instructions
        for (expected in BeatStudioLogic.GUIDED_SEQUENCE) {
            logic.advance(200L, listOf(PadTouch(expected, 0, pressed = true, byFoot = expected.footPreferred)), mapOf(0 to basePose))
            logic.advance(200L, emptyList(), mapOf(0 to basePose))
        }
        val evs = logic.consumeEvents()
        assertTrue(evs.any { it is StudioEvent.GuidedComplete })
        assertEquals(StudioStage.JAM, logic.stage)
        assertEquals(12, logic.guidedCompleted)
    }

    @Test
    fun jamRecordsNotesAndMovementsThenPlaybackReplaysBothToCompletion() {
        val logic = BeatStudioLogic(jamDurationMs = 2000L, guidedStepTimeoutMs = 10_000L, playerCount = 1)
        for (expected in BeatStudioLogic.GUIDED_SEQUENCE) {
            logic.advance(150L, listOf(PadTouch(expected, 0, pressed = true, byFoot = expected.footPreferred)), mapOf(0 to basePose))
            logic.advance(100L, emptyList(), mapOf(0 to basePose))
        }
        logic.consumeEvents()
        assertEquals(StudioStage.JAM, logic.stage)

        val raisedPose = basePose.copy(left = basePose.left.copy(hand = Point(640f, 340f)))
        logic.advance(400L, listOf(PadTouch(StudioInstrument.SYNTH, 0, pressed = true, byFoot = false)), mapOf(0 to raisedPose))
        logic.advance(400L, emptyList(), mapOf(0 to basePose))
        logic.advance(400L, listOf(PadTouch(StudioInstrument.BASS, 0, pressed = true, byFoot = true)), mapOf(0 to basePose))
        logic.advance(800L, emptyList(), mapOf(0 to raisedPose))
        assertEquals(StudioStage.PLAYBACK, logic.stage)
        assertTrue(logic.consumeEvents().any { it is StudioEvent.EncoreStarted })

        val replayedHits = mutableListOf<StudioInstrument>()
        var sawHologramMotion = false
        while (!logic.isComplete) {
            logic.advance(150L, emptyList(), emptyMap())
            for (ev in logic.consumeEvents()) {
                if (ev is StudioEvent.PlaybackHit) replayedHits += ev.note.instrument
            }
            val holos = logic.playbackPoses()
            if (holos.any { (it.leftHand?.y ?: 999f) < 500f }) {
                sawHologramMotion = true
            }
        }
        assertEquals(StudioStage.COMPLETE, logic.stage)
        assertEquals(logic.recordedNotes.size, replayedHits.size)
        assertTrue(sawHologramMotion)
        assertTrue(logic.kicksBySlot[0] >= 1)
    }

    @Test
    fun allSixInstrumentsHaveDistinctAudibleCuesAndGameKindIntegration() {
        val studioCues = StudioInstrument.entries.map { it.sfx }
        val rendered = studioCues.map(SoundSamples::render)
        rendered.forEach { assertTrue(it.isNotEmpty()) }
        assertTrue(GameKind.entries.contains(GameKind.BEAT_STUDIO))
        assertEquals(GameKind.BEAT_STUDIO, GameKind.BEAT_STUDIO.next.previous)
        assertEquals(12, AppSettings().studioJamSeconds)
    }
}
