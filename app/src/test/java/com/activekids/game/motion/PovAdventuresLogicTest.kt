package com.activekids.game.motion

import com.activekids.settings.GameDifficulty
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun skyGliderSteersWithWingTiltLiftsWithArmsAndHealsOnStreak() {
        val logic = SkyGliderLogic(GameDifficulty.MEDIUM)
        logic.calibrate(neutralPose)

        // Bank right (right wrist lower than left wrist -> ry > ly)
        val bankRight = neutralPose.copy(
            left = Arm(Point(860f, 450f), Point(700f, 390f)),
            right = Arm(Point(1060f, 450f), Point(1220f, 540f)),
        )
        repeat(20) { logic.advance(33L, bankRight) }
        assertTrue("Expected gliderX > 0.25 when banking right, got ${logic.gliderX}", logic.gliderX > 0.25f)

        // Raise both wings overhead -> glider climbs toward top (-y)
        val climbPose = neutralPose.copy(
            left = Arm(Point(860f, 450f), Point(740f, 260f)),
            right = Arm(Point(1060f, 450f), Point(1180f, 260f)),
        )
        repeat(15) { logic.advance(33L, climbPose) }
        assertTrue("Expected gliderY < -0.25 when hands raised, got ${logic.gliderY}", logic.gliderY < -0.25f)

        // Snap wrists downward -> wing flap boost triggers WHOOSH
        val flapPose = neutralPose.copy(
            left = Arm(Point(860f, 450f), Point(740f, 520f)),
            right = Arm(Point(1060f, 450f), Point(1180f, 520f)),
        )
        logic.advance(40L, flapPose)
        assertTrue(logic.didFlapThisStep)
        assertTrue(logic.flapBoostMs > 0L)
    }

    @Test
    fun skyGliderGoldenThermalRingsTriggerTailwindBoostAndTrackTelemetry() {
        val logic = SkyGliderLogic(GameDifficulty.MEDIUM)
        logic.calibrate(neutralPose)

        val climbPose = neutralPose.copy(
            left = Arm(Point(860f, 450f), Point(740f, 240f)),
            right = Arm(Point(1060f, 450f), Point(1180f, 240f)),
        )
        repeat(15) { logic.advance(33L, climbPose) }
        val highAlt = logic.altitudeM

        val divePose = neutralPose.copy(
            left = Arm(Point(860f, 450f), Point(740f, 620f)),
            right = Arm(Point(1060f, 450f), Point(1180f, 620f)),
        )
        repeat(15) { logic.advance(33L, divePose) }
        val lowAlt = logic.altitudeM
        assertTrue("Expected higher altitude when climbing ($highAlt > $lowAlt)", highAlt > lowAlt)

        var sawGoldenRing = false
        var thermalTriggered = false
        var boostedAirspeed = 0
        var elapsed = 0L
        while (elapsed < 12_000L && !thermalTriggered) {
            val target = logic.nextRing()
            if (target?.isGolden == true) sawGoldenRing = true
            val dx = (target?.x ?: 0f) - logic.gliderX
            val tilt = (dx * 0.7f).coerceIn(-0.42f, 0.42f)
            val ty = (target?.y ?: 0f).coerceIn(-0.8f, 0.7f)
            val wBaseY = neutralPose.shoulderCenter.y + ty * neutralPose.torsoHeight * 0.65f
            val steerPose = neutralPose.copy(
                left = neutralPose.left.copy(hand = Point(neutralPose.shoulderCenter.x - neutralPose.torsoHeight * 0.9f, wBaseY - tilt * neutralPose.torsoHeight)),
                right = neutralPose.right.copy(hand = Point(neutralPose.shoulderCenter.x + neutralPose.torsoHeight * 0.9f, wBaseY + tilt * neutralPose.torsoHeight)),
            )
            logic.advance(33L, steerPose)
            elapsed += 33L
            if (logic.events.any { it.type == SkyGliderEventType.THERMAL_BOOST }) {
                thermalTriggered = true
                boostedAirspeed = logic.airspeedKmh
            }
        }
        assertTrue("Expected every 4th ring to spawn as golden thermal", sawGoldenRing)
        assertTrue("Expected steering through golden thermal ring to trigger THERMAL_BOOST", thermalTriggered)
        assertTrue(logic.thermalsCleared >= 1)
        assertTrue(logic.flapBoostMs > 0L)
        assertTrue("Expected boosted airspeed >= 82 km/h, got $boostedAirspeed", boostedAirspeed >= 82)
    }

    @Test
    fun alpineSkiCarvesCrouchesInTuckAndJumpsOverRamps() {
        val logic = AlpineSkiLogic(jumpFraction = 0.28f, jumpMs = 620L, difficulty = GameDifficulty.MEDIUM)
        logic.calibrate(neutralPose)

        // Lean left -> carves negative skierX
        val leanLeft = MotionPose(
            left = Arm(Point(790f, 450f), Point(700f, 560f)),
            right = Arm(Point(990f, 450f), Point(1080f, 560f)),
            hipCenter = Point(960f, 690f),
            torsoHeight = 240f,
        )
        repeat(15) { logic.advance(33L, leanLeft) }
        assertTrue("Expected skierX < -0.25, got ${logic.skierX}", logic.skierX < -0.25f)

        // Squat down -> enters speed tuck
        val tuckPose = neutralPose.copy(hipCenter = Point(960f, 750f))
        logic.advance(33L, tuckPose)
        assertTrue(logic.tucking)

        // Hop upward -> goes airborne and leaves tuck
        val jumpPose = neutralPose.copy(hipCenter = Point(960f, 610f))
        logic.advance(33L, jumpPose)
        assertTrue(logic.airborne)
        assertFalse(logic.tucking)
    }

    @Test
    fun alpineSkiTracksTricksBoostSpeedAndVerticalDrop() {
        val logic = AlpineSkiLogic(jumpFraction = 0.28f, jumpMs = 620L, difficulty = GameDifficulty.MEDIUM)
        logic.calibrate(neutralPose)

        val tuckPose = neutralPose.copy(hipCenter = Point(960f, 755f))
        val jumpPose = neutralPose.copy(hipCenter = Point(960f, 600f))

        var elapsed = 0L
        var landedTuck = false
        var landedBigAir = false
        while (elapsed < 14_000L && !(landedTuck && landedBigAir)) {
            val feat = logic.nextFeature()
            val desiredX = when (feat?.kind) {
                SkiFeatureKind.SLALOM_GATE -> feat.x
                SkiFeatureKind.ICE_HAZARD -> if (feat.x >= 0f) -0.65f else 0.65f
                else -> 0f
            }
            val leanShift = (desiredX - logic.skierX).coerceIn(-0.8f, 0.8f) * neutralPose.torsoHeight * 0.36f
            val baseForStep = when {
                feat?.kind == SkiFeatureKind.SNOW_RAMP && feat.progress > 0.84f -> jumpPose
                feat?.kind == SkiFeatureKind.TUCK_ZONE && feat.progress > 0.45f -> tuckPose
                else -> neutralPose
            }
            val stepPose = MotionPose(
                Arm(Point(baseForStep.left.shoulder.x + leanShift, baseForStep.left.shoulder.y), baseForStep.left.hand),
                Arm(Point(baseForStep.right.shoulder.x + leanShift, baseForStep.right.shoulder.y), baseForStep.right.hand),
                baseForStep.hipCenter,
                baseForStep.torsoHeight,
            )
            logic.advance(33L, stepPose)
            elapsed += 33L
            if (logic.events.any { it.type == SkiEventType.TUCK_BOOST }) landedTuck = true
            if (logic.events.any { it.type == SkiEventType.BIG_AIR }) landedBigAir = true
        }
        assertTrue("Expected TUCK_BOOST trick on tuck zone", landedTuck)
        assertTrue("Expected BIG_AIR trick on snow ramp", landedBigAir)
        assertTrue(logic.tricksLanded >= 2)
        assertTrue(logic.verticalDropM >= 60)
        assertTrue(logic.speedKmh >= 68)
    }

    @Test
    fun riverKayakSteersFromLeftAndRightStrokesAndRewardsTandemSync() {
        val logic = RiverKayakLogic(playerCount = 2, difficulty = GameDifficulty.MEDIUM)
        val highPaddlePose = neutralPose.copy(
            left = Arm(Point(860f, 450f), Point(740f, 380f)),
            right = Arm(Point(1060f, 450f), Point(1180f, 380f)),
        )
        logic.advance(33L, mapOf(0 to highPaddlePose, 1 to highPaddlePose))

        // Both players dip left paddles simultaneously -> boat steers right + SYNC PADDLE bonus
        val leftDipPose = neutralPose.copy(
            left = Arm(Point(860f, 450f), Point(740f, 560f)),
            right = Arm(Point(1060f, 450f), Point(1180f, 380f)),
        )
        val pts = logic.advance(40L, mapOf(0 to leftDipPose, 1 to leftDipPose))
        assertTrue("Expected tandem sync bonus points >= 2, got $pts", pts >= 2)
        assertTrue(logic.events.any { it.type == KayakEventType.SYNC_PADDLE })
        assertTrue("Expected left strokes to steer boat right (> 0), got ${logic.boatX}", logic.boatX > 0.1f)
        assertTrue(logic.surgeMs > 0L)
    }

    @Test
    fun riverKayakTracksStrokesRingsSyncSurgesAndTelemetry() {
        val logic = RiverKayakLogic(playerCount = 2, difficulty = GameDifficulty.MEDIUM)
        val readyPose = neutralPose.copy(
            left = Arm(Point(860f, 450f), Point(740f, 380f)),
            right = Arm(Point(1060f, 450f), Point(1180f, 380f)),
        )
        logic.advance(33L, mapOf(0 to readyPose, 1 to readyPose))
        val baseKnots = logic.knotsSpeed

        val leftDip = neutralPose.copy(
            left = Arm(Point(860f, 450f), Point(740f, 560f)),
            right = Arm(Point(1060f, 450f), Point(1180f, 380f)),
        )
        logic.advance(40L, mapOf(0 to leftDip, 1 to leftDip))
        assertEquals(2, logic.totalStrokes)
        assertEquals(1, logic.syncSurges)
        assertTrue("Expected knotsSpeed during co-op surge (${logic.knotsSpeed} > $baseKnots)", logic.knotsSpeed > baseKnots)

        // Advance through at least 4s to confirm distance & rapids ring clearing telemetry
        var elapsed = 0L
        while (elapsed < 7_000L && logic.ringsCleared == 0) {
            val feat = logic.nextFeature()
            val desiredX = if (feat?.kind == KayakFeatureKind.RIVER_BOULDER) {
                if (feat.x >= 0f) -0.65f else 0.65f
            } else {
                feat?.x ?: 0f
            }
            val leanShift = (desiredX - logic.boatX).coerceIn(-0.8f, 0.8f) * neutralPose.torsoHeight * 0.34f
            val steerPose = MotionPose(
                Arm(Point(neutralPose.left.shoulder.x + leanShift, neutralPose.left.shoulder.y), neutralPose.left.hand),
                Arm(Point(neutralPose.right.shoulder.x + leanShift, neutralPose.right.shoulder.y), neutralPose.right.hand),
                neutralPose.hipCenter,
                neutralPose.torsoHeight,
            )
            logic.advance(40L, mapOf(0 to steerPose, 1 to steerPose))
            elapsed += 40L
        }
        assertTrue("Expected distanceM >= 35, got ${logic.distanceM}", logic.distanceM >= 35)
        assertTrue("Expected rapids rings or gates cleared", logic.gatesCleared >= 1)
    }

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
        while (t < 4_300L) {
            val cue = logic.activeCue()
            val pose = if (cue != null && cue.msUntilTarget <= 350L) handsUp else neutralPose
            logic.advance(100L, mapOf(0 to pose, 1 to pose))
            t += 100L
            if (logic.isSlotClearedForCurrentCue(0) && logic.isSlotClearedForCurrentCue(1)) {
                clearedWhileWindow = true
            }
        }
        assertTrue("Expected both slots marked cleared during cue 1 window", clearedWhileWindow)
        assertEquals(1, logic.doubleThrills)
        assertTrue(logic.perfectCues >= 1)
        assertTrue(logic.thrillFlashMs > 0L)
        assertTrue("Expected thrill speed >= 48 MPH, got ${logic.speedMph}", logic.speedMph >= 48)
        assertTrue("Expected G-force >= 1.2G, got ${logic.gForceTenths}", logic.gForceTenths >= 12)
    }

    @Test
    fun reefDiveCollectsPearlsClamsAndZapsOnJellyfish() {
        val logic = ReefDiveLogic(playerCount = 1, difficulty = GameDifficulty.MEDIUM)
        val handsIdle = neutralPose.copy(
            left = Arm(Point(860f, 450f), Point(50f, 50f)),
            right = Arm(Point(1060f, 450f), Point(1870f, 50f)),
        )
        // Step 1 spawns initial pearls without accidental touch
        logic.advance(33L, mapOf(0 to handsIdle))
        val target = logic.items.first { it.kind != ReefItemKind.JELLYFISH }

        val reachPose = handsIdle.copy(
            right = Arm(Point(1060f, 450f), Point(target.x, target.y)),
        )
        val pts = logic.advance(33L, mapOf(0 to reachPose))
        assertTrue("Expected points > 0 when hand touches reef pearl/clam", pts[0] > 0)
        assertEquals(1, logic.treasuresCollected)

        // Advance until a jellyfish is active on screen, then touch it
        var jelly: ReefItem? = null
        var steps = 0
        while (jelly == null && steps < 80) {
            logic.advance(100L, mapOf(0 to handsIdle))
            jelly = logic.items.firstOrNull { it.kind == ReefItemKind.JELLYFISH }
            steps++
        }
        val j = checkNotNull(jelly)
        val zapPose = handsIdle.copy(left = Arm(Point(860f, 450f), Point(j.x, j.y)))
        logic.advance(16L, mapOf(0 to zapPose))
        assertEquals(1, logic.collisions)
        assertEquals(0, logic.streak)
    }

    @Test
    fun reefDiveTracksDepthPearlsClamsAndFeedbackTimers() {
        val logic = ReefDiveLogic(playerCount = 1, difficulty = GameDifficulty.MEDIUM)
        val handsIdle = neutralPose.copy(
            left = Arm(Point(860f, 450f), Point(50f, 50f)),
            right = Arm(Point(1060f, 450f), Point(1870f, 50f)),
        )

        var collectedPearl = false
        var collectedClam = false
        var zapped = false
        var steps = 0
        while ((!collectedPearl || !collectedClam || !zapped) && steps < 250) {
            logic.advance(100L, mapOf(0 to handsIdle))
            val desiredKind = when {
                !collectedPearl -> logic.items.firstOrNull { it.kind == ReefItemKind.PEARL }
                !collectedClam -> logic.items.firstOrNull { it.kind == ReefItemKind.GOLDEN_CLAM }
                else -> logic.items.firstOrNull { it.kind == ReefItemKind.JELLYFISH }
            }
            if (desiredKind != null) {
                val touchPose = handsIdle.copy(right = Arm(Point(1060f, 450f), Point(desiredKind.x, desiredKind.y)))
                logic.advance(16L, mapOf(0 to touchPose))
                when (desiredKind.kind) {
                    ReefItemKind.PEARL -> collectedPearl = true
                    ReefItemKind.GOLDEN_CLAM -> {
                        collectedClam = true
                        assertTrue("Expected clamFlashMs > 0 after clam pickup", logic.clamFlashMs > 0L)
                    }
                    ReefItemKind.JELLYFISH -> {
                        zapped = true
                        assertTrue("Expected zapFlashMs > 0 after jellyfish zap", logic.zapFlashMs > 0L)
                    }
                }
            }
            steps++
        }
        assertTrue("Expected pearl collected", collectedPearl)
        assertTrue("Expected clam collected", collectedClam)
        assertTrue("Expected jellyfish zapped", zapped)
        assertEquals(logic.treasuresCollected, logic.pearlsCollected + logic.clamsCollected)
        assertTrue("Expected realistic dive depth in 6..20m, got ${logic.depthM}", logic.depthM in 6..20)
    }
}
