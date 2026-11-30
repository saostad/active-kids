package com.activekids.game

import com.activekids.game.motion.Arm
import com.activekids.game.motion.MotionPose
import com.activekids.game.motion.Point
import com.activekids.game.motion.motionPose
import com.activekids.pose.FrameTransform
import com.activekids.pose.Landmark
import com.activekids.pose.PoseLandmarks
import com.activekids.pose.TrackedPlayer
import com.activekids.settings.AppSettings
import com.activekids.settings.SettingSpecs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MenuGesturesTest {
    private val gestures = MenuGestures()

    @Test
    fun anEdgeDetectionCannotBrowseOrKeepAHoldAfterLeavingTheCenter() {
        val corner = MenuCandidate(0, MenuGesture.NEUTRAL, 800f)
        val center = MenuCandidate(1, MenuGesture.NEUTRAL, 20f)
        fun frame(time: Long, vararg people: MenuCandidate) =
            gestures.advanceCandidates(people.toList(), time, 400, 250)
        assertNull(frame(0, corner))
        for (time in 100L..600L step 100L) {
            assertNull(frame(time, corner.copy(gesture = MenuGesture.PREVIOUS)))
        }
        assertNull(gestures.playerSlot)
        assertNull(frame(700, corner, center))
        assertEquals(1, gestures.playerSlot)
        val reaching = center.copy(gesture = MenuGesture.NEXT)
        assertNull(frame(800, corner, reaching))
        assertNull(frame(1000, corner, reaching))
        assertNull(frame(1200, corner, reaching.copy(distanceFromCenter = 800f)))
        assertNull(gestures.playerSlot)
        assertEquals(0f, gestures.progress, 0f)
    }

    @Test
    fun stackedWristsAtUpperChestAreAcceptedWithCrossingForearms() {
        val xPose = MotionPose(
            Arm(Point(850f, 450f), Point(958f, 394f), Point(855f, 530f)),
            Arm(Point(1070f, 450f), Point(962f, 425f), Point(1070f, 540f)),
            Point(960f, 690f), 240f,
        )
        assertTrue(xPose.isCrossedArmsExit())
        assertFalse(xPose.copy(right = xPose.right.copy(hand = null)).isCrossedArmsExit())
        val palmsTogether = xPose.copy(
            left = xPose.left.copy(hand = Point(960f, 455f)),
            right = xPose.right.copy(hand = Point(960f, 455f)),
        )
        assertFalse(palmsTogether.isCrossedArmsExit())
    }

    @Test
    fun aChildCanBrowseWhileTheAdultStandsBesideThem() {
        val adult = MenuCandidate(0, MenuGesture.NEUTRAL, 0f)
        val child = MenuCandidate(1, MenuGesture.NEUTRAL, 150f)
        fun frame(time: Long, childGesture: MenuGesture, adultGesture: MenuGesture = MenuGesture.NEUTRAL) =
            gestures.advanceCandidates(listOf(adult.copy(gesture = adultGesture), child.copy(gesture = childGesture)),
                time, 400, 250)
        assertNull(frame(0, MenuGesture.NEUTRAL))
        assertEquals(0, gestures.playerSlot)
        assertNull(frame(100, MenuGesture.NEXT))
        assertEquals(1, gestures.playerSlot)
        assertNull(frame(300, MenuGesture.NEXT, MenuGesture.PREVIOUS))
        assertEquals(1 to MenuGesture.NEXT, frame(500, MenuGesture.NEXT, MenuGesture.PREVIOUS))
    }

    @Test
    fun smallUpperBodyCanBrowseInBothDirectionsWithoutVisibleHips() {
        val raw = MutableList(33) { Landmark(0f, 0f, 0f) }
        raw[PoseLandmarks.LEFT_SHOULDER] = Landmark(0.51f, 0.4f, 0.9f)
        raw[PoseLandmarks.RIGHT_SHOULDER] = Landmark(0.49f, 0.4f, 0.9f)
        val transform = FrameTransform(1920f, 1080f, 1280f, 960f, mirror = true)
        raw[PoseLandmarks.RIGHT_WRIST] = Landmark(0.47f, 0.41f, 0.5f)
        assertEquals(MenuGesture.NEXT, TrackedPlayer(0, raw).menuMotionPose(transform, 0.5f)?.menuGesture(0.45f))
        raw[PoseLandmarks.RIGHT_WRIST] = Landmark(0.49f, 0.45f, 0.5f)
        raw[PoseLandmarks.LEFT_WRIST] = Landmark(0.53f, 0.41f, 0.5f)
        assertEquals(MenuGesture.PREVIOUS, TrackedPlayer(0, raw).menuMotionPose(transform, 0.5f)?.menuGesture(0.45f))
    }

    @Test
    fun aHeldGameplayPoseCannotReplayUntilThePlayerLowersTheirHands() {
        for (time in 0L..1200L step 100L) assertNull(sample(time, MenuGesture.CONFIRM))
        assertFalse(gestures.armed)
        sample(1300, MenuGesture.NEUTRAL)
        for (time in 1400L..2100L step 100L) assertNull(sample(time, MenuGesture.CONFIRM))
        assertEquals(MenuGesture.CONFIRM, sample(2200, MenuGesture.CONFIRM))
    }

    @Test
    fun browsingRotatesContinuouslyPerHoldAndAllowsImmediateDirectionSwitch() {
        sample(0, MenuGesture.NEUTRAL)
        for (time in 100L..800L step 100L) assertNull(sample(time, MenuGesture.NEXT))
        assertEquals(MenuGesture.NEXT, sample(900, MenuGesture.NEXT))
        assertTrue(gestures.armed)

        // Cooldown (260ms) keeps progress reset while holding NEXT; holding past cooldown rotates again seamlessly!
        assertNull(sample(1000, MenuGesture.NEXT))
        assertEquals(0f, gestures.progress, 0.001f)
        assertNull(sample(1200, MenuGesture.NEXT))
        for (time in 1300L..1900L step 100L) assertNull(sample(time, MenuGesture.NEXT))
        assertEquals(MenuGesture.NEXT, sample(2000, MenuGesture.NEXT))

        // Switching direction to PREVIOUS overrides cooldown immediately without waiting for neutral
        assertNull(sample(2100, MenuGesture.PREVIOUS))
        assertEquals(MenuGesture.PREVIOUS, gestures.active)
        for (time in 2200L..2800L step 100L) assertNull(sample(time, MenuGesture.PREVIOUS))
        assertEquals(MenuGesture.PREVIOUS, sample(2900, MenuGesture.PREVIOUS))

        // Holding CONFIRM still disarms immediately so a game cannot launch repeatedly without lowering hands
        sample(3000, MenuGesture.NEUTRAL)
        for (time in 3100L..3800L step 100L) assertNull(sample(time, MenuGesture.CONFIRM))
        assertEquals(MenuGesture.CONFIRM, sample(3900, MenuGesture.CONFIRM))
        assertFalse(gestures.armed)
    }

    @Test
    fun circularRotationWrapsEndlesslyAcrossMultipleLaps() {
        assertEquals(GameKind.SHAPE_GATE, GameKind.METEOR_SHIELD.next)
        assertEquals(GameKind.YOGA_TRAINER, GameKind.SHAPE_GATE.next)
        assertEquals(GameKind.SHAPE_GATE, GameKind.YOGA_TRAINER.previous)
        val total = GameKind.entries.size
        var cur = GameKind.entries.first()
        repeat(total * 2 + 5) { cur = cur.offset(1) }
        assertEquals(GameKind.entries[5], cur)
        repeat(total * 2 + 5) { cur = cur.offset(-1) }
        assertEquals(GameKind.entries.first(), cur)
    }

    @Test
    fun duplicatedFramesTrackingGapsAndPlayerChangesCannotCompleteAHold() {
        sample(0, MenuGesture.NEUTRAL)
        sample(100, MenuGesture.CONFIRM)
        sample(300, MenuGesture.CONFIRM)
        repeat(12) { assertNull(sample(300, MenuGesture.CONFIRM)) }
        assertEquals(0.25f, gestures.progress, 0.001f)
        assertNull(sample(900, MenuGesture.CONFIRM))
        assertFalse(gestures.armed)
        sample(1000, MenuGesture.NEUTRAL)
        sample(1100, MenuGesture.CONFIRM)
        assertNull(sample(1200, MenuGesture.CONFIRM, slot = 1))
        assertFalse(gestures.armed)
        assertEquals(0f, gestures.progress, 0.001f)
    }

    @Test
    fun ambiguousPoseCancelsTheHoldAndOneRaisedHandCanConfirm() {
        val neutral = MotionPose(
            Arm(Point(850f, 450f), Point(825f, 690f)), Arm(Point(1070f, 450f), Point(1095f, 690f)),
            Point(960f, 690f), 240f,
        )
        val right = neutral.copy(right = neutral.right.copy(hand = Point(1230f, 460f)))
        val both = right.copy(left = neutral.left.copy(hand = Point(680f, 450f)))
        val raised = neutral.copy(left = neutral.left.copy(hand = Point(860f, 300f)))
        assertEquals(MenuGesture.NEUTRAL, neutral.menuGesture(0.45f))
        assertEquals(MenuGesture.NEXT, right.menuGesture(0.45f))
        assertEquals(MenuGesture.AMBIGUOUS, both.menuGesture(0.45f))
        assertEquals(MenuGesture.CONFIRM, raised.menuGesture(0.45f))
        sample(0, MenuGesture.NEUTRAL)
        sample(100, MenuGesture.NEXT)
        sample(300, MenuGesture.NEXT)
        assertNull(sample(400, MenuGesture.AMBIGUOUS))
        assertEquals(0f, gestures.progress, 0.001f)
        assertNull(sample(500, MenuGesture.CONFIRM))
        assertEquals(MenuGesture.CONFIRM, gestures.active)
    }

    @Test
    fun browseDirectionUsesTheDisplayedCameraOrientation() {
        val pose = MutableList(33) { Landmark(0f, 0f, 0f) }
        pose[PoseLandmarks.LEFT_SHOULDER] = Landmark(0.4f, 0.4f, 1f)
        pose[PoseLandmarks.RIGHT_SHOULDER] = Landmark(0.6f, 0.4f, 1f)
        pose[PoseLandmarks.LEFT_HIP] = Landmark(0.4f, 0.65f, 1f)
        pose[PoseLandmarks.RIGHT_HIP] = Landmark(0.6f, 0.65f, 1f)
        pose[PoseLandmarks.LEFT_WRIST] = Landmark(0.25f, 0.4f, 1f)
        pose[PoseLandmarks.RIGHT_WRIST] = Landmark(0.7f, 0.65f, 1f)
        val player = TrackedPlayer(0, pose)
        fun gesture(mirrored: Boolean) = player.motionPose(FrameTransform(1920f, 1080f, 1280f, 960f, mirrored), 0.5f)
            ?.menuGesture(0.45f)
        assertEquals(MenuGesture.PREVIOUS, gesture(false))
        assertEquals(MenuGesture.NEXT, gesture(true))
    }

    @Test
    fun gameKindPreviousAndNextWrapAroundAllGames() {
        assertEquals(GameKind.entries.last(), GameKind.entries.first().previous)
        assertEquals(GameKind.entries.first(), GameKind.entries.last().next)
        for (kind in GameKind.entries) {
            assertEquals(kind, kind.next.previous)
            assertEquals(kind, kind.previous.next)
            assertEquals(kind.next, kind.offset(1))
            assertEquals(kind.previous, kind.offset(-1))
        }
    }

    @Test
    fun crossedArmsExitDetectsChestCrossUnderNormalAndMirroredPosesOnly() {
        val base = MotionPose(
            Arm(Point(850f, 450f), Point(825f, 690f)),
            Arm(Point(1070f, 450f), Point(1095f, 690f)),
            Point(960f, 690f),
            240f,
        )
        assertFalse(base.isCrossedArmsExit())

        // Arms crossed cleanly over chest ("X")
        val crossed = base.copy(
            left = base.left.copy(hand = Point(1040f, 540f)),
            right = base.right.copy(hand = Point(880f, 540f)),
        )
        assertTrue(crossed.isCrossedArmsExit())

        // Crossed overhead -> should NOT trigger (normal overhead stretch / star reach)
        val overhead = base.copy(
            left = base.left.copy(hand = Point(1040f, 360f)),
            right = base.right.copy(hand = Point(880f, 360f)),
        )
        assertFalse(overhead.isCrossedArmsExit())

        // Single hand reaching across chest while the other stays out -> NOT crossed
        val singleReach = base.copy(
            left = base.left.copy(hand = Point(1030f, 540f)),
            right = base.right.copy(hand = Point(1180f, 460f)),
        )
        assertFalse(singleReach.isCrossedArmsExit())

        // Missing hand -> false
        assertFalse(crossed.copy(right = crossed.right.copy(hand = null)).isCrossedArmsExit())

        // Verify full Transform pipeline works identically when mirrored or unmirrored
        val raw = MutableList(33) { Landmark(0f, 0f, 0f) }
        raw[PoseLandmarks.LEFT_SHOULDER] = Landmark(0.42f, 0.40f, 1f)
        raw[PoseLandmarks.RIGHT_SHOULDER] = Landmark(0.58f, 0.40f, 1f)
        raw[PoseLandmarks.LEFT_HIP] = Landmark(0.44f, 0.65f, 1f)
        raw[PoseLandmarks.RIGHT_HIP] = Landmark(0.56f, 0.65f, 1f)
        raw[PoseLandmarks.LEFT_WRIST] = Landmark(0.56f, 0.50f, 1f)
        raw[PoseLandmarks.RIGHT_WRIST] = Landmark(0.44f, 0.50f, 1f)
        val tracked = TrackedPlayer(0, raw)
        assertTrue(tracked.motionPose(FrameTransform(1920f, 1080f, 1280f, 960f, false), 0.5f)!!.isCrossedArmsExit())
        assertTrue(tracked.motionPose(FrameTransform(1920f, 1080f, 1280f, 960f, true), 0.5f)!!.isCrossedArmsExit())
    }

    @Test
    fun exitTrackerHidesOverlayDuringGraceWindowToleratesBriefDropoutAndCompletesHold() {
        val tracker = ExitGestureTracker()
        val holdMs = 2500L

        // Silent grace window [0..599ms]
        assertFalse(tracker.advance(0, 0L, holdMs))
        assertTrue(tracker.rawHolding)
        assertFalse(tracker.isOverlayVisible)
        assertEquals(0f, tracker.progress, 0.001f)

        assertFalse(tracker.advance(0, 500L, holdMs))
        assertFalse(tracker.isOverlayVisible)

        // Past 600ms grace -> ring becomes visible
        assertFalse(tracker.advance(0, 600L, holdMs))
        assertTrue(tracker.isOverlayVisible)
        assertTrue(tracker.progress > 0f)

        // Brief tracking dropout (<= 350ms) preserves hold state
        assertFalse(tracker.advance(0, 1550L, holdMs))
        val midProgress = tracker.progress
        assertEquals(0.5f, midProgress, 0.01f)
        assertFalse(tracker.advance(null, 1750L, holdMs))
        assertTrue(tracker.rawHolding)
        assertEquals(midProgress, tracker.progress, 0.001f)

        // Lowering arms longer than dropout tolerance resets cleanly
        assertFalse(tracker.advance(null, 1950L, holdMs))
        assertFalse(tracker.rawHolding)
        assertFalse(tracker.isOverlayVisible)
        assertEquals(0f, tracker.progress, 0.001f)

        // Full fresh hold completes and triggers exit at holdMs
        assertFalse(tracker.advance(0, 2000L, holdMs))
        assertFalse(tracker.advance(0, 3500L, holdMs))
        assertTrue(tracker.isOverlayVisible)
        assertTrue(tracker.advance(0, 4500L, holdMs))
        assertFalse(tracker.rawHolding)
        assertFalse(tracker.isOverlayVisible)
    }

    @Test
    fun exitGestureSettingsHaveExpectedDefaultsAndSliderBounds() {
        val defaults = AppSettings()
        assertTrue(defaults.exitGestureEnabled)
        assertEquals(2.5f, defaults.exitHoldSeconds, 0.001f)
        val spec = SettingSpecs.gestureMenu.single { it.key == "exitHoldSeconds" }
        assertEquals(1.5f, spec.min, 0.001f)
        assertEquals(5.0f, spec.max, 0.001f)
        assertEquals(0.5f, spec.step, 0.001f)
    }

    @Test
    fun eachArmHasItsOwnBrowsingThresholdWithoutChangingRaiseToStart() {
        val neutral = MotionPose(
            Arm(Point(850f, 450f), Point(825f, 690f)),
            Arm(Point(1070f, 450f), Point(1095f, 690f)),
            Point(960f, 690f),
            240f,
        )
        val left = neutral.copy(left = neutral.left.copy(hand = Point(754f, 450f)))
        val right = neutral.copy(right = neutral.right.copy(hand = Point(1166f, 450f)))
        val raised = neutral.copy(right = neutral.right.copy(hand = Point(1070f, 335f)))

        assertEquals(MenuGesture.PREVIOUS, left.menuGesture(0.45f, leftReachFraction = 0.30f, rightReachFraction = 0.60f))
        assertEquals(MenuGesture.NEUTRAL, right.menuGesture(0.45f, leftReachFraction = 0.30f, rightReachFraction = 0.60f))
        assertEquals(MenuGesture.NEUTRAL, left.menuGesture(0.45f, leftReachFraction = 0.60f, rightReachFraction = 0.30f))
        assertEquals(MenuGesture.NEXT, right.menuGesture(0.45f, leftReachFraction = 0.60f, rightReachFraction = 0.30f))
        assertEquals(MenuGesture.CONFIRM, raised.menuGesture(0.45f, leftReachFraction = 0.60f, rightReachFraction = 0.60f))
    }

    @Test
    fun menuGestureAppliesHysteresisToPreventBoundaryChatter() {
        val neutral = MotionPose(
            Arm(Point(850f, 450f), Point(825f, 690f)),
            Arm(Point(1070f, 450f), Point(1095f, 690f)),
            Point(960f, 690f),
            240f,
        )
        // Reach = 0.45 -> enterDist = 108f, stayDist = 77.76f
        val justEnteredRight = neutral.copy(right = neutral.right.copy(hand = Point(1182f, 460f))) // dxOut = 112 > 108
        assertEquals(MenuGesture.NEXT, justEnteredRight.menuGesture(0.45f))

        // Jitter slightly inward (dxOut = 88 -> 36.7% of torsoHeight): NEUTRAL without active hold, NEXT with hysteresis!
        val jitterRight = neutral.copy(right = neutral.right.copy(hand = Point(1158f, 460f)))
        assertEquals(MenuGesture.NEUTRAL, jitterRight.menuGesture(0.45f))
        assertEquals(MenuGesture.NEXT, jitterRight.menuGesture(0.45f, currentActive = MenuGesture.NEXT))

        // Drop well inside stay threshold (dxOut = 60 -> 25% of torsoHeight) -> NEUTRAL even with hysteresis
        val loweredRight = neutral.copy(right = neutral.right.copy(hand = Point(1130f, 460f)))
        assertEquals(MenuGesture.NEUTRAL, loweredRight.menuGesture(0.45f, currentActive = MenuGesture.NEXT))
    }

    @Test
    fun diagonalSingleHandReachIsNeverAmbiguous() {
        val neutral = MotionPose(
            Arm(Point(850f, 450f), Point(825f, 690f)),
            Arm(Point(1070f, 450f), Point(1095f, 690f)),
            Point(960f, 690f),
            240f,
        )
        // With reach=0.35 (enterDist=84, sideVertUp=108), hand at (1210, 345) satisfies BOTH isUp (dy=105>84)
        // and isSide (dx=140>84, dy<=108); single arm resolves cleanly to dominant NEXT instead of AMBIGUOUS.
        val diagonalOut = neutral.copy(right = neutral.right.copy(hand = Point(1210f, 345f)))
        assertEquals(MenuGesture.NEXT, diagonalOut.menuGesture(0.35f))

        // At default 45% reach, drifting high while already holding NEXT or wide while holding CONFIRM locks without AMBIGUOUS
        val diagonalHigh = neutral.copy(right = neutral.right.copy(hand = Point(1210f, 330f)))
        assertEquals(MenuGesture.CONFIRM, diagonalHigh.menuGesture(0.45f, currentActive = MenuGesture.CONFIRM))
        assertEquals(MenuGesture.NEXT, diagonalHigh.menuGesture(0.45f, currentActive = MenuGesture.NEXT))

        // Relaxed lower side reach (dy = +135px below shoulder, still within relaxed side reach vertical cone)
        val relaxedLeft = neutral.copy(left = neutral.left.copy(hand = Point(700f, 585f)))
        assertEquals(MenuGesture.PREVIOUS, relaxedLeft.menuGesture(0.45f))
    }

    @Test
    fun briefNeutralFlickerAndMissingFramesPreserveMenuHoldProgress() {
        val tracker = MenuGestures()
        val gapMs = 450L
        val holdMs = 800L

        assertNull(tracker.advance(0, MenuGesture.NEUTRAL, 0L, holdMs, gapMs))
        assertNull(tracker.advance(0, MenuGesture.CONFIRM, 100L, holdMs, gapMs))
        assertNull(tracker.advance(0, MenuGesture.CONFIRM, 400L, holdMs, gapMs))
        assertNull(tracker.advance(0, MenuGesture.CONFIRM, 700L, holdMs, gapMs))
        assertEquals(MenuGesture.CONFIRM, tracker.active)
        val progressBeforeFlicker = tracker.progress
        assertEquals(0.75f, progressBeforeFlicker, 0.001f)

        // Single NEUTRAL flicker (100ms) keeps active gesture and progress intact
        assertNull(tracker.advance(0, MenuGesture.NEUTRAL, 800L, holdMs, gapMs))
        assertEquals(MenuGesture.CONFIRM, tracker.active)
        assertEquals(progressBeforeFlicker, tracker.progress, 0.001f)

        // Missing-pose frame within gapMs preserves state
        assertTrue(tracker.isWithinGrace(950L, gapMs))
        tracker.advanceMissing(950L, gapMs)
        assertEquals(MenuGesture.CONFIRM, tracker.active)
        assertEquals(progressBeforeFlicker, tracker.progress, 0.001f)

        // Recovery advances remaining ~200ms (flicker gap not credited, missing gap to active timestamp) -> wait until 1250L
        assertNull(tracker.advance(0, MenuGesture.CONFIRM, 1000L, holdMs, gapMs))
        assertEquals(MenuGesture.CONFIRM, tracker.advance(0, MenuGesture.CONFIRM, 1200L, holdMs, gapMs))

        // Sustained NEUTRAL > 220ms clears active hold and re-arms cleanly
        assertNull(tracker.advance(0, MenuGesture.NEUTRAL, 1300L, holdMs, gapMs))
        assertNull(tracker.advance(0, MenuGesture.NEXT, 1400L, holdMs, gapMs))
        assertNull(tracker.advance(0, MenuGesture.NEXT, 1600L, holdMs, gapMs))
        assertNull(tracker.advance(0, MenuGesture.NEUTRAL, 1700L, holdMs, gapMs))
        assertNull(tracker.advance(0, MenuGesture.NEUTRAL, 2000L, holdMs, gapMs))
        assertNull(tracker.active)
        assertEquals(0f, tracker.progress, 0.001f)
        assertTrue(tracker.armed)

        // Missing-pose gap longer than gapMs resets and disarms
        assertNull(tracker.advance(0, MenuGesture.NEXT, 2100L, holdMs, gapMs))
        assertFalse(tracker.isWithinGrace(2700L, gapMs))
        tracker.advanceMissing(2700L, gapMs)
        assertFalse(tracker.armed)
        assertNull(tracker.active)
    }

    @Test
    fun menuMotionPoseToleratesLowWristVisibilityAndMissingHips() {
        val raw = MutableList(33) { Landmark(0f, 0f, 0f) }
        raw[PoseLandmarks.LEFT_SHOULDER] = Landmark(0.42f, 0.40f, 0.90f)
        raw[PoseLandmarks.RIGHT_SHOULDER] = Landmark(0.58f, 0.40f, 0.90f)
        // Hips completely out of frame (vis = 0f), wrist visibility = 0.35f (< default 0.50f)
        raw[PoseLandmarks.RIGHT_WRIST] = Landmark(0.76f, 0.42f, 0.35f)
        raw[PoseLandmarks.LEFT_WRIST] = Landmark(0.42f, 0.62f, 0.35f)
        val tracked = TrackedPlayer(0, raw)
        val transform = FrameTransform(1920f, 1080f, 1280f, 960f, mirror = false)

        val pose = tracked.menuMotionPose(transform, visibility = 0.50f)
        assertEquals(MenuGesture.NEXT, pose?.menuGesture(0.45f))
    }

    @Test
    fun mainMenuStatusCueReflectsDetectionCenteringAndArming() {
        val noBody = mainMenuStatusCue(playersDetected = 0, controllerSlot = null, armed = false)
        assertTrue(noBody.text.contains("No body detected"))
        assertEquals(0xFFFBBF24.toInt(), noBody.dotColor)

        val offCenter = mainMenuStatusCue(playersDetected = 1, controllerSlot = null, armed = false)
        assertTrue(offCenter.text.contains("step into the center"))
        assertEquals(0xFF38BDF8.toInt(), offCenter.dotColor)

        val unarmed = mainMenuStatusCue(playersDetected = 1, controllerSlot = 0, armed = false)
        assertTrue(unarmed.text.contains("Lower your hands"))
        assertEquals(Palette.player(0), unarmed.dotColor)

        val ready = mainMenuStatusCue(playersDetected = 1, controllerSlot = 0, armed = true)
        assertTrue(ready.text.contains("Reach left or right"))
        assertEquals(0xFF4ADE80.toInt(), ready.dotColor)
    }

    @Test
    fun childCanStartBesideNeutralAdultDespiteWristOcclusionAndDownwardFlicker() {
        val adult = MenuCandidate(0, MenuGesture.NEUTRAL, 0f)
        val resting = MotionPose(
            Arm(Point(930f, 470f), Point(930f, 540f)),
            Arm(Point(990f, 470f), Point(990f, 540f)), Point(960f, 550f), 80f,
        )
        val raised = resting.copy(left = resting.left.copy(hand = Point(930f, 397f), elbow = Point(930f, 420f)))
        val hidden = raised.copy(left = raised.left.copy(hand = null))
        val balancing = raised.copy(right = resting.right.copy(hand = Point(1050f, 475f)))
        fun frame(time: Long, pose: MotionPose): Pair<Int, MenuGesture>? {
            val gesture = pose.menuGesture(0.45f, gestures.active.takeIf { gestures.playerSlot == 1 })!!
            return gestures.advanceCandidates(listOf(adult, MenuCandidate(1, gesture, 80f)), time, 800, 450)
        }
        assertEquals(MenuGesture.NEUTRAL, hidden.menuGesture(0.45f))
        assertNull(frame(0, resting))
        assertNull(frame(100, raised))
        assertEquals(1, gestures.playerSlot)
        assertNull(frame(300, hidden))
        assertNull(frame(500, balancing))
        assertEquals(0.5f, gestures.progress, 0.001f)
        assertNull(frame(600, resting))
        assertNull(frame(900, resting))
        assertEquals(0.5f, gestures.progress, 0.001f)
        assertNull(frame(950, raised))
        assertEquals(1 to MenuGesture.CONFIRM, frame(1350, raised))
        assertNull(frame(1450, raised))
    }

    private fun sample(time: Long, pose: MenuGesture, slot: Int = 0) = gestures.advance(slot, pose, time, 800, 250)
}
