package com.activekids.game.motion

import com.activekids.game.GameKind
import com.activekids.game.GameSummary
import com.activekids.game.ObjectiveLogic
import com.activekids.game.RoundResult
import com.activekids.game.roundGoal
import com.activekids.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class TrailDashLogicTest {
    private val center = Point(950f, 700f)
    private val left = Point(810f, 700f)
    private val right = Point(1090f, 700f)
    private val jumping = Point(950f, 630f)

    @Test
    fun losingAHeartProtectsOnlyThatRunnerForThreeSeconds() {
        val trail = TrailDashLogic(
            approachMs = 1000L, spacingMs = 1000L, stepFraction = 0.55f,
            jumpFraction = 0.25f, jumpMs = 600L, enableAdvancedFeatures = true,
            random = object : Random() {
                // Keep subsequent obstacles in the center lane.
                override fun nextBits(bitCount: Int) = 0
            },
        )
        val p1Base = Point(600f, 700f)
        val p2Base = Point(1300f, 700f)
        fun poseAt(hip: Point) = MotionPose(
            Arm(Point(hip.x - 60f, 500f), null), Arm(Point(hip.x + 60f, 500f), null), hip, 200f,
        )
        val bothCentered = mapOf(0 to poseAt(p1Base), 1 to poseAt(p2Base))
        bothCentered.forEach { (slot, pose) -> trail.calibrate(slot, pose) }

        fun hitSlots() = trail.events.filter { it.type == TrailEventType.HIT }.map { it.slot }

        trail.advancePlayers(1000L, bothCentered + (1 to poseAt(p2Base.copy(x = 1160f))))
        assertEquals(listOf(0), hitSlots())
        trail.advancePlayers(1000L, bothCentered)
        assertEquals(listOf(1), hitSlots())
        trail.advancePlayers(1000L, bothCentered)
        assertTrue(hitSlots().isEmpty())
        trail.advancePlayers(999L, bothCentered)
        assertEquals(1L, trail.invulnerableMs)
        assertEquals(listOf(1, 1), trail.runners.map { it.collisions })
        trail.advancePlayers(1L, bothCentered)
        assertEquals(listOf(0), hitSlots())
        assertEquals(listOf(2, 1), trail.runners.map { it.collisions })
    }

    @Test
    fun aHeartOnAnOpenSideLaneRepairsExactlyOneChargedHit() {
        val trail = TrailDashLogic(3000, 1800, 0.55f, 0.25f, 600,
            random = Random(8), enableAdvancedFeatures = true, heartIntervalMs = 6000)
        val objective = ObjectiveLogic(GameKind.TRAIL_DASH.roundGoal(AppSettings(hazardPracticeSeconds = 0)))
        trail.calibrate(center, 200f)
        repeat(30) { trail.advance(100, center) }
        assertEquals(1, trail.collisions)
        fun updateHearts() = objective.advance(GameSummary("Playing", 100, listOf(0), trail.collisions,
            playerMistakes = mapOf(0 to trail.collisions)), 100)
        updateHearts()
        val before = objective.playerRemainingMistakes.getValue(0)
        assertTrue(trail.trackItems.none { it.kind == TrailTrackItemKind.HEART })
        trail.runnersMissingHearts = setOf(0)
        var pickedUp = false
        repeat(100) {
            if (!pickedUp) {
                val obstacleTime = trail.obstacles.firstOrNull()?.arrivesAtMs
                val blocked = trail.obstacles.filter { it.arrivesAtMs == obstacleTime }.map { it.lane }
                val heart = trail.trackItems.firstOrNull { it.kind == TrailTrackItemKind.HEART }
                if (heart != null) {
                    assertTrue(heart.lane != TrailLane.CENTER)
                    assertTrue(trail.obstacles.none { it.arrivesAtMs == heart.arrivesAtMs && it.blocks(heart.lane) })
                }
                val position = when {
                    heart != null && (obstacleTime == null || heart.arrivesAtMs <= obstacleTime) ->
                        if (heart.lane == TrailLane.LEFT) left else right
                    TrailLane.CENTER !in blocked -> center
                    TrailLane.LEFT !in blocked -> left
                    else -> right
                }
                trail.advance(100, position)
                pickedUp = trail.events.any { it.type == TrailEventType.HEART_PICKUP }
                updateHearts()
            }
        }
        assertTrue(pickedUp)
        assertEquals(0, trail.collisions)
        assertEquals(before + 1, objective.playerRemainingMistakes[0])
    }

    @Test
    fun movingPastAnEdgeDoesNotShiftTheCalibratedCenter() {
        val trail = advancedCourse()
        trail.advance(50, center.copy(x = center.x + 440))
        assertEquals(TrailLane.RIGHT, trail.lane)
        repeat(5) {
            trail.advance(50, center)
            assertEquals(TrailLane.CENTER, trail.lane)
        }
        assertEquals(0f, trail.visualLaneOffset, 0.001f)
    }

    @Test
    fun smallStepAndLeanTogetherDoNotPullTheRunnerOutOfCenter() {
        val trail = advancedCourse()
        val pose = MotionPose(
            Arm(Point(1030f, 500f), null), Arm(Point(1150f, 500f), null),
            center.copy(x = 1010f), 200f,
        )
        trail.advance(50, pose)
        assertEquals(TrailLane.CENTER, trail.lane)
        assertTrue("The runner stays on its side of the line", trail.visualLaneOffset < 0.5f)
    }

    private fun advancedCourse() = TrailDashLogic(
        3000, 1800, 0.55f, 0.25f, 600, random = Random(1),
        enableAdvancedFeatures = true,
    ).apply { calibrate(center, 200f) }

    @Test
    fun oppositeSingleSafeLanesGetExtraTimeBetweenRows() {
        val trail = TrailDashLogic(
            approachMs = 3000L, spacingMs = 1250L, stepFraction = 0.55f,
            jumpFraction = 0.25f, jumpMs = 600L, random = Random(99), enableAdvancedFeatures = true,
            stage = TrailStage(TrailZone.STARLIGHT_CIRCUIT, 1), actMs = 240_000L, crossTrackExtraMs = 800L,
        )
        trail.calibrate(center, 200f)
        val rows = linkedMapOf<Long, Set<TrailLane>>()
        repeat(480) {
            trail.advance(250L, center)
            trail.obstacles.groupBy { it.arrivesAtMs }.forEach { (arrival, obstacles) ->
                rows[arrival] = trail.lanes.toSet() - obstacles.map { it.lane }.toSet()
            }
        }
        var extraGaps = 0
        var normalGaps = 0
        rows.entries.zipWithNext().forEach { (previous, next) ->
            val onlyBefore = previous.value.singleOrNull()
            val onlyAfter = next.value.singleOrNull()
            val opposite = (onlyBefore == TrailLane.LEFT && onlyAfter == TrailLane.RIGHT) ||
                (onlyBefore == TrailLane.RIGHT && onlyAfter == TrailLane.LEFT)
            val gap = next.key - previous.key
            if (opposite) {
                assertEquals(1850L, gap)
                extraGaps++
            } else {
                assertEquals(1050L, gap)
                normalGaps++
            }
        }
        assertTrue(extraGaps > 0)
        assertTrue(normalGaps > 0)
    }

    @Test
    fun obstacleCuesStartBeforeImpactAndDescribeTheRequiredMove() {
        val trail = advancedCourse()
        trail.advance(999L, center)
        val log = trail.obstacles.first()
        assertEquals(null, trail.obstacleCue(log))
        trail.advance(1L, center)
        assertEquals("↑ JUMP", trail.obstacleCue(log))
        assertEquals("↓ DUCK", trail.obstacleCue(log.copy(kind = TrailObstacleKind.VINE)))
        assertEquals("↔ DODGE", trail.obstacleCue(log.copy(kind = TrailObstacleKind.BOULDER)))
        trail.advance(2000L, center)
        assertEquals(null, trail.obstacleCue(log))
    }

    @Test
    fun characterPickerWrapsAndKeepsRunnersDistinct() {
        assertEquals(TrailCharacter.KITE, TrailCharacter.DASH.offset(-1))
        assertEquals(TrailCharacter.DASH, TrailCharacter.KITE.offset(1))
        for (choice in TrailCharacter.entries) {
            assertEquals(choice, choice.forRunner(0))
            assertEquals(TrailCharacter.entries.toSet(), (0 until 12).map(choice::forRunner).toSet())
        }
    }

    // Subsequent obstacles deliberately use the left lane and the non-jumpable kind.
    private fun course() = TrailDashLogic(
        approachMs = 3000,
        spacingMs = 1800,
        stepFraction = 0.55f,
        jumpFraction = 0.25f,
        jumpMs = 600,
        random = object : Random() {
            override fun nextBits(bitCount: Int) = 0
        },
    ).apply { calibrate(center, height = 200f) }

    @Test
    fun standingStillHitsTheFirstLogOnlyWhenItArrives() {
        val trail = course()
        assertEquals(0, trail.advance(2999, center))
        assertEquals(null, trail.outcome)
        assertTrue(trail.progress(trail.obstacles.first()) > 0.99f)
        assertEquals(0, trail.advance(1, center))
        assertEquals(TrailOutcome.HIT, trail.outcome)
    }

    @Test
    fun steppingEitherWayCanDodgeTheCenterLog() {
        for ((position, lane) in listOf(left to TrailLane.LEFT, right to TrailLane.RIGHT)) {
            val trail = course()
            trail.advance(2820, center)
            trail.advance(60, position)
            assertEquals(lane, trail.lane)
            assertEquals(1, trail.advance(120, position))
            assertEquals(TrailOutcome.CLEARED, trail.outcome)
        }
    }

    @Test
    fun aTimedHopClearsTheLogButAnEarlyHopExpiresEvenIfStillRaised() {
        val timed = course()
        timed.advance(2700, center)
        timed.advance(50, jumping)
        assertEquals(1, timed.advance(250, center))

        val early = course()
        early.advance(2000, center)
        early.advance(50, jumping)
        assertEquals(0, early.advance(950, jumping))
        assertEquals(TrailOutcome.HIT, early.outcome)
    }

    @Test
    fun jumpingCannotClearABoulderInTheSameLane() {
        val trail = course()
        trail.advance(3000, left)
        val next = trail.obstacles.first()
        assertEquals(TrailObstacleKind.BOULDER, next.kind)
        assertEquals(TrailLane.LEFT, next.lane)
        trail.advance(1500, left)
        trail.advance(50, left.copy(y = jumping.y))
        assertEquals(0, trail.advance(250, left.copy(y = jumping.y)))
        assertEquals(TrailOutcome.HIT, trail.outcome)
    }

    @Test
    fun theLastCountdownPoseDefinesTheCenterUntilTheRoundEnds() {
        val trail = course()
        trail.calibrate(left, height = 200f)
        trail.advance(50, left)
        assertEquals(TrailLane.CENTER, trail.lane)
        trail.calibrate(center, height = 200f)
        trail.advance(50, center)
        assertEquals(TrailLane.RIGHT, trail.lane)
    }

    @Test
    fun visualProgressRevealsDeeperUpcomingTrackWithoutChangingArrivalLogic() {
        val trail = TrailDashLogic(
            approachMs = 2000L,
            spacingMs = 1000L,
            stepFraction = 0.55f,
            jumpFraction = 0.25f,
            jumpMs = 600L,
            random = Random(5),
            enableAdvancedFeatures = true,
        )
        trail.calibrate(center, height = 200f)
        trail.advance(250L, center)
        val firstObs = trail.obstacles.first()
        val farObs = trail.obstacles.last()
        assertEquals(1750L, firstObs.arrivesAtMs - trail.elapsedMs)
        assertTrue(trail.visualProgress(firstObs.arrivesAtMs) > trail.progress(firstObs))
        assertTrue(farObs.arrivesAtMs - trail.elapsedMs > 2000L)
        assertEquals(0f, trail.progress(farObs), 0.001f)
        assertTrue(trail.visualProgress(farObs.arrivesAtMs) > 0f)
    }

    @Test
    fun leanSteeringWithHysteresisChangesLanesWithoutJitter() {
        val trail = TrailDashLogic(
            approachMs = 2400L, spacingMs = 1400L, stepFraction = 0.55f,
            jumpFraction = 0.25f, jumpMs = 600L, random = Random(1), enableAdvancedFeatures = true,
        )
        trail.calibrate(center, height = 200f)

        fun poseAt(hipX: Float, hipY: Float = 700f, shoulderX: Float = hipX, handY: Float = 660f) = MotionPose(
            left = Arm(Point(shoulderX - 60f, hipY - 200f), Point(shoulderX - 80f, handY)),
            right = Arm(Point(shoulderX + 60f, hipY - 200f), Point(shoulderX + 80f, handY)),
            hipCenter = Point(hipX, hipY),
            torsoHeight = 200f,
        )

        trail.advance(50L, poseAt(hipX = 950f, shoulderX = 1050f))
        assertEquals(TrailLane.RIGHT, trail.lane)

        trail.advance(50L, poseAt(hipX = 1030f, shoulderX = 1030f))
        assertEquals(TrailLane.RIGHT, trail.lane)

        trail.advance(50L, poseAt(hipX = 990f, shoulderX = 990f))
        assertEquals(TrailLane.CENTER, trail.lane)
    }

    @Test
    fun fastSideStepWithShoulderLagStillSteersImmediatelyWithoutSticking() {
        val trail = TrailDashLogic(
            approachMs = 2400L, spacingMs = 1400L, stepFraction = 0.55f,
            jumpFraction = 0.25f, jumpMs = 600L, random = Random(1), enableAdvancedFeatures = true,
        )
        trail.calibrate(center, height = 200f)

        // Hips step right +0.55*torso (+110px) while shoulders lag at +0.25*torso (+50px -> lean = -0.30).
        // Old lean*1.15f made shift = 0.55 - 0.345 = 0.205 and got stuck in CENTER; fixed positive weight responds immediately.
        val fastRightPose = MotionPose(
            left = Arm(Point(940f, 500f), Point(920f, 660f)),
            right = Arm(Point(1060f, 500f), Point(1080f, 660f)),
            hipCenter = Point(1060f, 700f),
            torsoHeight = 200f,
        )
        trail.advance(16L, fastRightPose)
        assertEquals(TrailLane.RIGHT, trail.lane)
        // The runner sets off in the same picture and glides across instead of appearing in the other lane.
        assertTrue(trail.visualLaneOffset in 0.01f..0.35f)
        repeat(4) { trail.advance(16L, fastRightPose) }
        assertTrue(trail.visualLaneOffset > 0.35f)
    }

    @Test
    fun goldenRingsBoostSpeedAndScatterOnUnshieldedHit() {
        val trail = TrailDashLogic(
            approachMs = 2000L, spacingMs = 1100L, stepFraction = 0.55f,
            jumpFraction = 0.25f, jumpMs = 600L, random = Random(7), enableAdvancedFeatures = true,
        )
        trail.calibrate(center, height = 200f)

        var maxRings = 0
        var sawRingSpeedBoost = false
        var sawScatter = false
        for (stepIdx in 0..140) {
            val dt = 100L
            val obs = trail.obstacles.filter { trail.progress(it) in 0.55f..0.95f }
            val ring = trail.coins.firstOrNull { !it.elevated && trail.coinProgress(it) in 0.5f..0.96f }
            val targetLane = when {
                maxRings >= 3 -> obs.firstOrNull()?.lane ?: trail.lane
                ring != null && obs.none { it.lane == ring.lane } -> ring.lane
                else -> trail.lanes.first { l -> obs.none { it.lane == l } }
            }
            val hx = 950f + targetLane.offset * 140f
            trail.advance(dt, Point(hx, 700f))
            if (trail.rings > maxRings) maxRings = trail.rings
            if (trail.rings >= 3 && trail.stumbleMs == 0L && trail.speedMultiplier > 1.0f) {
                sawRingSpeedBoost = true
            }
            val hit = trail.events.firstOrNull { it.type == TrailEventType.HIT }
            if (hit != null && hit.ringsLost > 0) {
                sawScatter = true
                assertTrue(trail.stumbleMs > 0L)
                break
            }
        }
        assertTrue("Expected at least 3 golden rings collected (got $maxRings)", maxRings >= 3)
        assertTrue("Expected rings to boost speedMultiplier > 1.0f", sawRingSpeedBoost)
        assertTrue("Expected unshielded collision to scatter collected rings", sawScatter)
    }

    @Test
    fun dashPadAndTurboBoostTriggerHighSpeedAndSmashObstacles() {
        val trail = TrailDashLogic(
            approachMs = 2000L, spacingMs = 1100L, stepFraction = 0.55f,
            jumpFraction = 0.25f, jumpMs = 600L, random = Random(12), enableAdvancedFeatures = true,
        )
        trail.calibrate(center, height = 200f)

        var sawDashPad = false
        var sawSmash = false
        for (i in 0..140) {
            val obs = trail.obstacles.filter { trail.progress(it) in 0.50f..0.95f }
            val pad = trail.trackItems.firstOrNull {
                it.kind == TrailTrackItemKind.DASH_PAD && trail.itemProgress(it) in 0.45f..0.96f
            }
            val box = trail.trackItems.firstOrNull {
                it.kind == TrailTrackItemKind.ITEM_BOX && trail.itemProgress(it) in 0.45f..0.96f
            }
            val targetLane = when {
                trail.turboSmashMs > 0L && obs.any { it.kind == TrailObstacleKind.BOULDER } ->
                    obs.first { it.kind == TrailObstacleKind.BOULDER }.lane
                pad != null -> pad.lane
                box != null -> box.lane
                else -> trail.lanes.first { l -> obs.none { it.lane == l } }
            }
            val hx = 950f + targetLane.offset * 140f
            val raiseHand = trail.heldPowerUp == TrailPowerUp.TURBO_BOOST
            val pose = MotionPose(
                left = Arm(Point(hx - 60f, 500f), Point(hx - 80f, 660f)),
                right = Arm(Point(hx + 60f, 500f), Point(hx + 80f, if (raiseHand) 390f else 660f)),
                hipCenter = Point(hx, 700f),
                torsoHeight = 200f,
            )
            trail.advance(100L, pose)
            if (trail.events.any { it.type == TrailEventType.BOOST_PAD }) {
                sawDashPad = true
                assertTrue(trail.boostMs > 0L)
                assertTrue(trail.speedMultiplier > 1.4f)
            }
            if (trail.events.any { it.type == TrailEventType.SMASH }) {
                sawSmash = true
            }
        }
        assertTrue("Expected player to hit a Dash Pad", sawDashPad)
        assertEquals(0, trail.collisions)
        if (!sawSmash && trail.heldPowerUp != null) {
            trail.triggerPowerUp()
        }
    }

    @Test
    fun itemBoxAndRaiseHandFireLightningZapAndMagnetShield() {
        val seeds = (1..20).toList()
        var testedZap = false
        var testedMagnet = false
        for (seed in seeds) {
            if (testedZap && testedMagnet) break
            val trail = TrailDashLogic(
                approachMs = 2000L, spacingMs = 1100L, stepFraction = 0.55f,
                jumpFraction = 0.25f, jumpMs = 600L, random = Random(seed), enableAdvancedFeatures = true,
            )
            trail.calibrate(center, height = 200f)

            for (stepIdx in 0..110) {
                val obs = trail.obstacles.filter { trail.progress(it) in 0.50f..0.95f }
                val box = trail.trackItems.firstOrNull {
                    it.kind == TrailTrackItemKind.ITEM_BOX && trail.itemProgress(it) in 0.45f..0.96f
                }
                val lane = box?.lane ?: trail.lanes.first { l -> obs.none { it.lane == l } }
                val hx = 950f + lane.offset * 140f
                val held = trail.heldPowerUp
                val raise = held != null
                val pose = MotionPose(
                    left = Arm(Point(hx - 60f, 500f), Point(hx - 80f, 660f)),
                    right = Arm(Point(hx + 60f, 500f), Point(hx + 80f, if (raise) 390f else 660f)),
                    hipCenter = Point(hx, 700f),
                    torsoHeight = 200f,
                )
                trail.advance(100L, pose)
                if (trail.events.any { it.type == TrailEventType.ZAP_BLAST }) {
                    assertTrue(trail.zapFlashMs > 0L)
                    assertTrue(trail.boostMs >= 1100L)
                    testedZap = true
                }
                if (trail.events.any { it.type == TrailEventType.POWERUP_USED && it.powerUp == TrailPowerUp.RING_MAGNET }) {
                    assertTrue(trail.magnetMs > 0L)
                    assertTrue(trail.shieldActive)
                    testedMagnet = true
                }
            }
        }
        assertTrue("Expected raise-hand activation of Lightning Zap from an Item Box", testedZap)
    }

    @Test
    fun multiLaneObstacleWavesAlwaysLeaveASolvablePath() {
        val trail = TrailDashLogic(
            approachMs = 2400L, spacingMs = 1200L, stepFraction = 0.55f,
            jumpFraction = 0.25f, jumpMs = 600L, random = Random(99), enableAdvancedFeatures = true,
        )
        trail.calibrate(center, height = 200f)

        val byArrival = mutableMapOf<Long, MutableSet<TrailLane>>()
        repeat(1200) {
            trail.obstacles.forEach { o ->
                byArrival.getOrPut(o.arrivesAtMs) { mutableSetOf() }.add(o.lane)
            }
            trail.advance(100L, center)
        }
        assertTrue(byArrival.size >= 40)
        for ((ts, lanesBlocked) in byArrival) {
            assertTrue("Row at $ts blocked all 3 lanes: $lanesBlocked", lanesBlocked.size < trail.lanes.size)
        }
    }

    @Test
    fun aSoloPlayerIsTheOnlyRunner() {
        val solo = TrailDashLogic(
            approachMs = 2000L, spacingMs = 1100L, stepFraction = 0.55f,
            jumpFraction = 0.25f, jumpMs = 600L, random = Random(3), enableAdvancedFeatures = true,
        )
        val p1Base = Point(600f, 700f)
        fun poseFor(base: Point, offsetX: Float = 0f, handY: Float = 660f) = MotionPose(
            left = Arm(Point(base.x + offsetX - 60f, 500f), Point(base.x + offsetX - 80f, 660f)),
            right = Arm(Point(base.x + offsetX + 60f, 500f), Point(base.x + offsetX + 80f, handY)),
            hipCenter = Point(base.x + offsetX, base.y),
            torsoHeight = 200f,
        )

        solo.calibrate(0, poseFor(p1Base))
        assertEquals(1, solo.runners.size)
        solo.advancePlayers(200L, mapOf(0 to poseFor(p1Base)))
        assertEquals(1, solo.runners.size)
    }

    @Test
    fun aLandingBounceAndRepeatedCameraFramesCannotRestartTheSameJump() {
        for (dt in listOf(8L, 16L)) {
            val trail = TrailDashLogic(60_000, 60_000, .55f, .25f, 600, enableAdvancedFeatures = true)
            val pilot = TrailComputer(0, AppSettings(), 7, 60_000)
            val rest = pilot.pose()
            val up = pilot.pose(up = true)
            trail.calibrate(0, rest)
            val runner = checkNotNull(trail.runner(0))
            var jumps = 0
            fun hold(ms: Long, pose: MotionPose) {
                repeat((ms / dt).toInt()) {
                    val last = runner.jumpStartedAtMs
                    trail.advance(dt, pose.copy(sampleIntervalMs = 32))
                    if (last != runner.jumpStartedAtMs) jumps++
                }
            }
            hold(320L, rest)
            hold(432L, up)
            hold(48L, rest)
            // One spurious upward sample on landing, repeated by the display.
            hold(48L, up)
            hold(400L, rest)
            assertEquals("One jump at $dt ms", 1, jumps)
            hold(200L, up)
            hold(900L, rest)
            assertEquals(2, jumps)
        }
    }

    @Test
    fun aSecondPushAfterLandingCanBeatTheEndOfTheAnimation() {
        val settings = AppSettings(motionLeadMs = 120)
        for (dt in listOf(8L, 16L)) {
            val trail = TrailDashLogic(60_000, 60_000, .55f, .25f, 600, enableAdvancedFeatures = true,
                motionTuning = settings.bodyMotionTuning)
            val player = TrailComputer(0, settings, 7, 60_000)
            trail.calibrate(0, player.pose())
            val runner = checkNotNull(trail.runner(0))
            val jumps = mutableListOf<Long>()
            for (t in 0L..2300L step 64L) {
                val raw = player.pose(up = t in 512L until 768L || t in 1024L until 1280L)
                val sample = raw.copy(captureMs = t, sampleIntervalMs = 64L, captureAgeMs = 155L, takeoffSample = raw)
                repeat((64L / dt).toInt()) { tick ->
                    val last = runner.jumpStartedAtMs
                    trail.advance(dt, sample)
                    if (last != runner.jumpStartedAtMs) jumps += t + tick * dt
                }
            }
            assertEquals(listOf(512L, 1024L), jumps)
        }
    }

    @Test
    fun estimatedHipsOrOneRaisedFootCannotLaunchARunner() {
        val pilot = TrailComputer(0, AppSettings(), 1, 60_000)
        val rest = pilot.pose()
        val raised = pilot.pose(up = true)
        val trail = TrailDashLogic(60_000, 60_000, .55f, .25f, 600, enableAdvancedFeatures = true)
        trail.calibrate(0, rest)
        for (suspect in listOf(
            raised.copy(measuredTorso = false, measuredHip = false),
            raised.copy(rightLeg = rest.rightLeg),
            raised.copy(leftLeg = rest.leftLeg, rightLeg = rest.rightLeg),
        )) {
            repeat(25) { trail.advance(33, rest) }
            repeat(3) {
                trail.advance(33, suspect)
                assertTrue("Unconfirmed movement registered as a jump", trail.jumpProgress >= 1f)
            }
        }
    }

    @Test
    fun fastTakeoffAndCrouchSpringTriggerJumpImmediatelyAndAdaptBaseline() {
        val trail = TrailDashLogic(
            approachMs = 2400L, spacingMs = 1400L, stepFraction = 0.55f,
            jumpFraction = 0.25f, jumpMs = 600L, random = Random(2), enableAdvancedFeatures = true,
        )
        fun poseAt(hipY: Float, shoulderY: Float = hipY - 200f) = MotionPose(
            left = Arm(Point(890f, shoulderY), Point(870f, hipY - 40f)),
            right = Arm(Point(1010f, shoulderY), Point(1030f, hipY - 40f)),
            hipCenter = Point(950f, hipY),
            torsoHeight = 200f,
        )

        trail.calibrate(0, poseAt(700f))
        trail.advance(33L, poseAt(700f))
        assertTrue(trail.jumpProgress >= 1f)

        // Rapid takeoff rising just 26px (13% of torso) in 33ms fires jump immediately without waiting for 50px apex!
        trail.advance(33L, poseAt(674f))
        assertTrue("Expected instant takeoff jump, progress=${trail.jumpProgress}", trail.jumpProgress < 1f)

        // While holding raised, jump does NOT re-trigger repeatedly after landing.
        trail.advance(650L, poseAt(645f))
        assertTrue("Expected no auto-repeat while still held high", trail.jumpProgress >= 1f)

        // Return to standing -> re-arms, then crouch (ducking == true) -> explode up -> jump fires & clears ducking!
        trail.advance(100L, poseAt(700f))
        trail.advance(100L, poseAt(745f)) // +45px crouch > 0.16*200
        assertTrue("Expected crouch to enter ducking", trail.ducking)
        trail.advance(33L, poseAt(702f)) // +43px upward spring in 33ms
        assertTrue("Expected crouch-spring takeoff to trigger jump", trail.jumpProgress < 1f)
        assertFalse("Expected jump to cancel ducking immediately", trail.ducking)

        // Complete jump and verify baselineY adapts slowly when grounded closer to camera (e.g. hip at 718f)
        trail.advance(700L, poseAt(702f))
        repeat(45) {
            trail.advance(33L, poseAt(718f))
        }
        val adaptedBase = checkNotNull(trail.runner(0)).baselineY
        assertTrue("Expected baselineY to adapt above 708f toward 718f, got $adaptedBase", adaptedBase > 708f)
    }

    @Test
    fun dashPadGrantsProtectiveTurboSmashAndFadeOutGraceWithoutLosingHearts() {
        val trail = TrailDashLogic(
            approachMs = 2000L,
            spacingMs = 1100L,
            stepFraction = 0.55f,
            jumpFraction = 0.25f,
            jumpMs = 600L,
            random = Random(12),
            enableAdvancedFeatures = true,
        )
        trail.calibrate(center, height = 200f)

        var sawDashPadBubble = false
        var sawSmash = false
        var sawExpiryGrace = false
        for (i in 0..160) {
            val obs = trail.obstacles.filter { trail.progress(it) in 0.45f..0.98f }
            val pad = trail.trackItems.firstOrNull {
                it.kind == TrailTrackItemKind.DASH_PAD && trail.itemProgress(it) in 0.40f..0.98f
            }
            val targetLane = when {
                trail.turboSmashMs > 0L && obs.isNotEmpty() -> obs.first().lane
                pad != null -> pad.lane
                else -> trail.lanes.first { l -> obs.none { it.lane == l } }
            }
            val hx = 950f + targetLane.offset * 140f
            val hadSmashBefore = trail.turboSmashMs > 0L
            trail.advance(100L, Point(hx, 700f))
            if (trail.events.any { it.type == TrailEventType.BOOST_PAD }) {
                assertTrue("Expected Dash Pad to activate turboSmashMs", trail.turboSmashMs >= 1500L)
                assertTrue("Expected protective bubble after Dash Pad", trail.hasProtectiveBubble)
                sawDashPadBubble = true
            }
            if (trail.events.any { it.type == TrailEventType.SMASH }) {
                sawSmash = true
            }
            if (hadSmashBefore && trail.turboSmashMs == 0L) {
                assertTrue("Expected fade-out grace invulnerability after bubble ends", trail.invulnerableMs >= 250L)
                sawExpiryGrace = true
                break
            }
        }
        assertTrue("Expected Dash Pad pickup", sawDashPadBubble)
        assertTrue("Expected Dash Pad protective bubble to smash obstacles", sawSmash)
        assertTrue("Expected bubble expiry grace window", sawExpiryGrace)
        assertEquals("Protected runner must not lose any hearts", 0, trail.collisions)
    }

    @Test
    fun magnetShieldBlocksObstacleWithoutReducingHeartsAndStreakAloneHasNoBubble() {
        var testedShieldBlock = false
        var testedStreakNoBubble = false
        for (seed in 1..30) {
            if (testedShieldBlock && testedStreakNoBubble) break
            val trail = TrailDashLogic(
                approachMs = 2000L,
                spacingMs = 1100L,
                stepFraction = 0.55f,
                jumpFraction = 0.25f,
                jumpMs = 600L,
                random = Random(seed),
                enableAdvancedFeatures = true,
            )
            trail.calibrate(center, height = 200f)

            for (step in 0..160) {
                val obs = trail.obstacles.filter { trail.progress(it) in 0.48f..0.98f }
                val box = trail.trackItems.firstOrNull {
                    it.kind == TrailTrackItemKind.ITEM_BOX && trail.itemProgress(it) in 0.42f..0.98f
                }
                val targetLane = when {
                    trail.shieldActive && obs.isNotEmpty() -> obs.first().lane
                    box != null && box.powerUp == TrailPowerUp.RING_MAGNET -> box.lane
                    else -> trail.lanes.first { l -> obs.none { it.lane == l } }
                }
                val hx = 950f + targetLane.offset * 140f
                val raise = trail.heldPowerUp == TrailPowerUp.RING_MAGNET
                val pose = MotionPose(
                    left = Arm(Point(hx - 60f, 500f), Point(hx - 80f, 660f)),
                    right = Arm(Point(hx + 60f, 500f), Point(hx + 80f, if (raise) 390f else 660f)),
                    hipCenter = Point(hx, 700f),
                    torsoHeight = 200f,
                )
                trail.advance(100L, pose)
                if (trail.turboActive && !trail.shieldActive && trail.turboSmashMs == 0L) {
                    assertFalse("5+ streak alone must not draw a protective bubble", trail.hasProtectiveBubble)
                    testedStreakNoBubble = true
                }
                if (trail.events.any { it.type == TrailEventType.SHIELD_BLOCK }) {
                    assertFalse("Shield consumes after blocking one hit", trail.shieldActive)
                    assertTrue("Blocked hit grants grace invulnerability", trail.invulnerableMs >= 1000L)
                    assertEquals("Shield block must not reduce hearts", 0, trail.collisions)
                    testedShieldBlock = true
                    break
                }
            }
        }
        assertTrue("Expected 5+ streak check without bubble", testedStreakNoBubble)
        assertTrue("Expected Ring Magnet shield to block an obstacle collision", testedShieldBlock)
    }

    @Test
    fun eliminatedRunnerStopsPlayingWhileSecondRunnerContinuesRacing() {
        val duo = TrailDashLogic(
            approachMs = 2000L,
            spacingMs = 1100L,
            stepFraction = 0.55f,
            jumpFraction = 0.25f,
            jumpMs = 600L,
            random = Random(3),
            enableAdvancedFeatures = true,
        )
        val p1Center = Point(600f, 700f)
        val p2Center = Point(1300f, 700f)
        fun poseFor(base: Point, offsetX: Float = 0f) = MotionPose(
            left = Arm(Point(base.x + offsetX - 60f, 500f), Point(base.x + offsetX - 80f, 660f)),
            right = Arm(Point(base.x + offsetX + 60f, 500f), Point(base.x + offsetX + 80f, 660f)),
            hipCenter = Point(base.x + offsetX, base.y),
            torsoHeight = 200f,
        )

        duo.calibrate(0, poseFor(p1Center))
        duo.calibrate(1, poseFor(p2Center))
        duo.advancePlayers(500L, mapOf(0 to poseFor(p1Center), 1 to poseFor(p2Center)))

        // Eliminate slot 0 (P1): no more collisions or points.
        duo.setEliminated(setOf(0))
        val frozenCollisions0 = checkNotNull(duo.runner(0)).collisions

        var p1EarnedAfterOut = 0
        var p2EarnedAfterOut = 0
        for (i in 0 until 60) {
            val obs = duo.obstacles.filter { duo.progress(it) in 0.48f..0.98f }
            val safeLane = duo.lanes.first { l -> obs.none { it.lane == l } }
            val shift2 = safeLane.offset * 120f
            val gained = duo.advancePlayers(
                100L,
                mapOf(
                    0 to poseFor(p1Center, 0f),
                    1 to poseFor(p2Center, shift2),
                ),
            )
            p1EarnedAfterOut += gained[0] ?: 0
            p2EarnedAfterOut += gained[1] ?: 0
        }

        val r0 = checkNotNull(duo.runner(0))
        val r1 = checkNotNull(duo.runner(1))
        assertTrue(r0.eliminated)
        assertFalse(r1.eliminated)
        assertEquals(0, p1EarnedAfterOut)
        assertTrue("Surviving P2 should keep scoring points", p2EarnedAfterOut > 0)
        assertEquals(frozenCollisions0, r0.collisions)
    }
}
