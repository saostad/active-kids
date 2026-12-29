package com.activekids.game

import com.activekids.pose.Landmark
import com.activekids.pose.PlayerTracker
import com.activekids.pose.PoseLandmarks
import com.activekids.pose.TrackedPlayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProximityGuardTest {
    private val maxTorso = 0.34f
    private val aspectRatio = 16f / 9f

    private fun poseWithTorso(x: Float, torsoHeight: Float): List<Landmark> =
        MutableList(33) { Landmark(x, 0.5f, 0f) }.apply {
            val halfW = (torsoHeight * 0.30f) / aspectRatio
            val halfH = torsoHeight * 0.5f
            set(PoseLandmarks.NOSE, Landmark(x, 0.5f - halfH * 1.3f, 1f))
            set(PoseLandmarks.LEFT_SHOULDER, Landmark(x - halfW, 0.5f - halfH, 1f))
            set(PoseLandmarks.RIGHT_SHOULDER, Landmark(x + halfW, 0.5f - halfH, 1f))
            set(PoseLandmarks.LEFT_ANKLE, Landmark(x - halfW, .71f, 1f))
            set(PoseLandmarks.RIGHT_ANKLE, Landmark(x + halfW, .71f, 1f))
            set(PoseLandmarks.LEFT_HIP, Landmark(x - halfW, 0.5f + halfH, 1f))
            set(PoseLandmarks.RIGHT_HIP, Landmark(x + halfW, 0.5f + halfH, 1f))
        }

    private fun eval(
        guard: ProximityGuard,
        dtMs: Long,
        players: List<TrackedPlayer> = emptyList(),
        rawPoses: List<List<Landmark>> = players.map { it.landmarks },
        enabled: Boolean = true,
        inActiveGame: Boolean = true,
    ) = guard.evaluate(dtMs, enabled, inActiveGame, players, rawPoses, maxTorso, aspectRatio)

    @Test
    fun briefCloseApproachWarnsAndClearsWithoutPausing() {
        val guard = ProximityGuard()
        val close = TrackedPlayer(0, poseWithTorso(0.5f, torsoHeight = 0.38f))
        val safe = TrackedPlayer(0, poseWithTorso(0.5f, torsoHeight = 0.22f))

        val warn = eval(guard, 200L, listOf(close))
        assertEquals(ProximityState.WARNING, warn.state)
        assertFalse(warn.isGamePaused)
        assertFalse(warn.playWarningCue)

        val cleared = eval(guard, 100L, listOf(safe))
        assertEquals(ProximityState.CLEAR, cleared.state)
        assertFalse(cleared.isGamePaused)
    }

    @Test
    fun sustainedTooClosePausesAndReplaysWarningCuePeriodically() {
        val guard = ProximityGuard()
        val close = TrackedPlayer(0, poseWithTorso(0.5f, torsoHeight = 0.40f))

        val w = eval(guard, 300L, listOf(close))
        assertEquals(ProximityState.WARNING, w.state)

        val paused = eval(guard, 300L, listOf(close))
        assertEquals(ProximityState.PAUSED, paused.state)
        assertTrue(paused.isGamePaused)
        assertTrue(paused.playWarningCue)
        assertEquals(listOf(0), paused.tooCloseSlots)

        val quiet = eval(guard, 2_000L, listOf(close))
        assertEquals(ProximityState.PAUSED, quiet.state)
        assertFalse(quiet.playWarningCue)

        val repeated = eval(guard, 3_000L, listOf(close))
        assertEquals(ProximityState.PAUSED, repeated.state)
        assertTrue(repeated.playWarningCue)
    }

    @Test
    fun hysteresisRequiresSteppingSafelyBackBeforeResumeCountdown() {
        val guard = ProximityGuard()
        val close = TrackedPlayer(0, poseWithTorso(0.5f, torsoHeight = 0.40f))
        eval(guard, 600L, listOf(close))
        assertEquals(ProximityState.PAUSED, guard.snapshot.state)

        // ratio = 0.95 (between 0.90 hysteresis and 1.0 trigger) must stay PAUSED.
        val borderline = TrackedPlayer(0, poseWithTorso(0.5f, torsoHeight = maxTorso * 0.95f))
        assertEquals(ProximityState.PAUSED, eval(guard, 600L, listOf(borderline)).state)

        // Step safely back (ratio = 0.80 <= 0.90): wait SAFE_CONFIRM_MS then enter RESUMING.
        val safe = TrackedPlayer(0, poseWithTorso(0.5f, torsoHeight = maxTorso * 0.80f))
        assertEquals(ProximityState.PAUSED, eval(guard, 200L, listOf(safe)).state)
        val resuming = eval(guard, 200L, listOf(safe))
        assertEquals(ProximityState.RESUMING, resuming.state)
        assertTrue(resuming.isGamePaused)
        assertEquals(2, resuming.resumeSecondsLeft)

        val midCountdown = eval(guard, 800L, listOf(safe))
        assertEquals(ProximityState.RESUMING, midCountdown.state)
        assertEquals(1, midCountdown.resumeSecondsLeft)

        val resumed = eval(guard, 800L, listOf(safe))
        assertEquals(ProximityState.CLEAR, resumed.state)
        assertFalse(resumed.isGamePaused)
        assertTrue(resumed.playResumeCue)
    }

    @Test
    fun steppingCloseDuringResumeCountdownImmediatelyRePauses() {
        val guard = ProximityGuard()
        val close = TrackedPlayer(0, poseWithTorso(0.5f, torsoHeight = 0.40f))
        val safe = TrackedPlayer(0, poseWithTorso(0.5f, torsoHeight = 0.20f))

        eval(guard, 600L, listOf(close))
        eval(guard, 400L, listOf(safe))
        assertEquals(ProximityState.RESUMING, guard.snapshot.state)

        val rePaused = eval(guard, 100L, listOf(close))
        assertEquals(ProximityState.PAUSED, rePaused.state)
        assertTrue(rePaused.isGamePaused)
        assertTrue(rePaused.playWarningCue)
    }

    @Test
    fun coveredLensCannotClearThePauseWithoutAVisibleReturn() {
        val guard = ProximityGuard()
        val close = TrackedPlayer(0, poseWithTorso(0.5f, torsoHeight = 0.40f))

        eval(guard, 600L, listOf(close))
        assertEquals(ProximityState.PAUSED, guard.snapshot.state)

        // Kid steps right up to the lens so detection drops out for 1s: still PAUSED!
        val stillPaused = eval(guard, 1_000L, players = emptyList(), rawPoses = emptyList())
        assertEquals(ProximityState.PAUSED, stillPaused.state)

        val covered = eval(guard, 9_000L, players = emptyList(), rawPoses = emptyList())
        assertEquals(ProximityState.PAUSED, covered.state)
    }

    @Test
    fun untrackedForegroundSiblingInCenterTriggersPauseWhileCornerSpectatorDoesNot() {
        val guard = ProximityGuard()
        val trackedSafe = TrackedPlayer(0, poseWithTorso(0.45f, torsoHeight = 0.20f))
        val cornerClose = poseWithTorso(0.05f, torsoHeight = maxTorso * 1.35f)
        val centerBystanderClose = poseWithTorso(0.65f, torsoHeight = maxTorso * 1.25f)

        eval(guard, 700L, listOf(trackedSafe), listOf(trackedSafe.landmarks, cornerClose))
        assertEquals(ProximityState.CLEAR, guard.snapshot.state)

        val paused = eval(guard, 700L, listOf(trackedSafe), listOf(trackedSafe.landmarks, centerBystanderClose))
        assertEquals(ProximityState.PAUSED, paused.state)
        assertTrue(paused.bystanderTooClose)
    }

    @Test
    fun menuWarnsWithoutPausingAndDisabledSettingAlwaysClears() {
        val guard = ProximityGuard()
        val close = TrackedPlayer(0, poseWithTorso(0.5f, torsoHeight = 0.42f))

        val menuWarn = eval(guard, 2_000L, listOf(close), inActiveGame = false)
        assertEquals(ProximityState.WARNING, menuWarn.state)
        assertFalse(menuWarn.isGamePaused)

        val disabled = eval(guard, 2_000L, listOf(close), enabled = false, inActiveGame = true)
        assertEquals(ProximityState.CLEAR, disabled.state)
        assertFalse(disabled.isGamePaused)
    }

    @Test
    fun closeUpFaceOnlyPoseTriggersTorsoFallbackAndProximityPause() {
        val guard = ProximityGuard()
        // Only eyes and ears visible very close to camera (hips & shoulders out of frame).
        val closeFaceOnly = MutableList(33) { Landmark(0.5f, 0.5f, 0f) }.apply {
            set(PoseLandmarks.NOSE, Landmark(0.50f, 0.50f, 1f))
            set(PoseLandmarks.LEFT_EYE, Landmark(0.44f, 0.44f, 1f))
            set(PoseLandmarks.RIGHT_EYE, Landmark(0.56f, 0.44f, 1f))
            set(PoseLandmarks.LEFT_EAR, Landmark(0.37f, 0.46f, 1f))
            set(PoseLandmarks.RIGHT_EAR, Landmark(0.63f, 0.46f, 1f))
        }

        val estimatedTorso = PlayerTracker.apparentTorsoHeight(closeFaceOnly, aspectRatio)
        assertTrue("Expected close-up face estimate > $maxTorso, got $estimatedTorso", estimatedTorso > maxTorso)

        val paused = eval(guard, 600L, listOf(TrackedPlayer(0, closeFaceOnly)))
        assertEquals(ProximityState.PAUSED, paused.state)
        assertTrue(paused.isGamePaused)
    }

    @Test
    fun shortChildCrossingTheCalibratedFloorLineStopsBeforeTheTorsoLimit() {
        fun child(y: Float) = poseWithTorso(.5f, .17f).toMutableList().apply {
            set(PoseLandmarks.LEFT_ANKLE, Landmark(.45f,y,1f))
            set(PoseLandmarks.RIGHT_ANKLE, Landmark(.55f,y,1f))
        }
        val line = FloorBoundary()
        line.observe(listOf(child(.81f)), 0, .5f)
        assertEquals(null, line.readPercent())
        line.observe(listOf(child(.81f)), 400, .5f)
        val limit = checkNotNull(line.readPercent()) / 100f
        assertEquals(.81f, limit, .001f)
        line.observe(listOf(child(.8f),child(.8f)), 500, .5f)
        assertEquals(null, line.readPercent())
        val guard = ProximityGuard()
        fun sample(y: Float, dt: Long) = guard.evaluate(dt,true,true,listOf(TrackedPlayer(0, child(.76f))),
            listOf(child(y)),.25f,aspectRatio, limit, 250L)
        assertEquals(ProximityState.CLEAR, sample(.75f, 600).state)
        assertEquals(ProximityState.WARNING, sample(.93f, 80).state)
        assertEquals(ProximityState.PAUSED, sample(.93f, 180).state)
        assertEquals(ProximityState.PAUSED, sample(.80f, 600).state)
        assertEquals(ProximityState.RESUMING, sample(.74f, 500).state)
        assertEquals(ProximityState.PAUSED, sample(.9f, 500).state)
        assertEquals(ProximityState.RESUMING, sample(.74f, 500).state)
        assertEquals(ProximityState.CLEAR, sample(.74f, 1600).state)
    }

    @Test
    fun aRawChildFilteredOutByTheTrackerStillPausesTheRound() {
        val guard = ProximityGuard()
        val settings = com.activekids.settings.AppSettings()
        val pose = poseWithTorso(.5f,.29f)
        val paused = guard.evaluate(settings.proximityDelayMs.toLong(), true,true,emptyList(),listOf(pose),
            settings.maxPlayerTorsoHeight,aspectRatio, warningMs = settings.proximityDelayMs.toLong())
        assertTrue(paused.bystanderTooClose && paused.isGamePaused)
        assertTrue(eval(guard,5000,rawPoses=emptyList()).isGamePaused)
    }

    @Test
    fun shortChildWithoutCalibrationAndCroppedFeetBothStopPlay() {
        val guard = ProximityGuard()
        val settings = com.activekids.settings.AppSettings()
        fun body(ankle: Float, visibility: Float = 1f) = poseWithTorso(.5f, .17f).toMutableList().apply {
            this[PoseLandmarks.LEFT_ANKLE] = Landmark(.44f, ankle, visibility)
            this[PoseLandmarks.RIGHT_ANKLE] = Landmark(.56f, ankle, visibility)
        }
        val safe = body(.77f)
        val stale = listOf(TrackedPlayer(0, safe))
        fun sample(raw: List<List<Landmark>>, dt: Long, line: Float = 0f, fresh: Boolean = true) =
            guard.evaluate(dt,true,true,stale,raw,settings.maxPlayerTorsoHeight,aspectRatio,
                line,settings.proximityDelayMs.toLong(),visibility = settings.landmarkVisibility, freshFrame = fresh)
        assertEquals(ProximityState.CLEAR, sample(listOf(safe), 500).state)
        assertEquals(ProximityState.WARNING, sample(listOf(body(.91f)), 80).state)
        assertTrue(sample(emptyList(), 300).isGamePaused)
        assertTrue(sample(listOf(safe), 2000, fresh = false).isGamePaused)
        assertEquals(ProximityState.RESUMING, sample(listOf(safe), 500).state)
        assertTrue(sample(listOf(safe,body(.75f, .2f)), 2000).isGamePaused)
        guard.reset()
        val cropped = sample(listOf(body(1.2f)), 300, .84f)
        assertTrue(cropped.cropped && cropped.isGamePaused)
        assertTrue(sample(listOf(body(.72f, 0f)), 5000,.84f).isGamePaused)
        assertEquals(ProximityState.RESUMING, sample(listOf(safe), 500, .84f).state)
        assertEquals(ProximityState.CLEAR, sample(listOf(safe), 1600, .84f).state)
    }
}
