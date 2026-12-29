package com.activekids.game.motion

import com.activekids.settings.GameDifficulty
import com.activekids.settings.AppSettings
import kotlin.random.Random
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JetstreamRaceTest {
    private val rules = AppSettings(jetSpeedKmh = 720f, jetSpacingMeters = 500f, jetBoostSeconds = 1f, jetBoostPercent = 40f)
    private fun race() = JetstreamRace(rules, Random(3))

    @Test
    fun harvestRewardsDuckingAndTheReefRewardsJumpingForTheLastPickup() {
        for (move in listOf(false, true)) {
            val farm = JetstreamRace(rules, Random(3), FlightRoute.SLALOM)
            farm.sector = RallySector.FARMS
            farm.advance(2500, -farm.fullLean * .65f, false, height = if (move) FlightTrick.DIVE.lift else 0f)
            assertEquals(if (move) 3 else 0, farm.totalRings)

            val reef = JetstreamRace(rules, Random(3), FlightRoute.STATION)
            reef.sector = RallySector.REEF
            val lean = reef.fullLean * .75f
            reef.advance(2000, lean, false)
            assertEquals(2, reef.totalRings)
            reef.advance(500, lean, false, height = if (move) FlightTrick.CLIMB.lift else 0f)
            assertEquals(if (move) 3 else 2, reef.totalRings)
        }
    }

    @Test
    fun lateJoinersSeeTheSamePickupHeightsAndCheckpointsNeverMoveVisibleGold() {
        fun pilot() = JetstreamRace(rules, Random(3), FlightRoute.SLALOM)
        val first = pilot()
        first.advance(1600, -first.fullLean * .65f, false)
        first.sector = RallySector.FARMS
        assertEquals(null, first.rings?.bonusMove)
        first.advance(3700, -first.fullLean * .65f, false)
        assertEquals(FlightTrick.DIVE, first.rings?.bonusMove)
        val second = pilot()
        second.joinAt(first)
        assertEquals(first.rings, second.rings)
        assertEquals(0, second.totalRings)
    }

    @Test
    fun pickupPlanesAreSweptOnceOnEitherSideAndJoiningDoesNotBackfillThem() {
        for (side in listOf(-1f, 1f)) {
            val pilot = race()
            val late = race()
            val target = pilot.fullLean * .75f * side
            pilot.advance(1900, target, false)
            assertEquals(2, pilot.totalRings)
            late.joinAt(pilot)
            pilot.advance(0, -target, false)
            assertEquals(2, pilot.totalRings)
            pilot.advance(600, target, false)
            late.advance(600, target, false)
            assertEquals(3, pilot.totalRings)
            assertEquals(1, pilot.sets)
            assertEquals(1, pilot.score)
            assertEquals(1, late.totalRings)
            assertEquals(0, late.sets)
            val stalled = race()
            stalled.advance(2500, target, false)
            assertEquals(pilot.totalRings, stalled.totalRings)
            val high = race()
            high.advance(2500, target, false, height = FlightTrick.CLIMB.lift)
            assertEquals(0, high.totalRings)
        }
    }

    @Test
    fun onlyAnArmedCleanJumpEarnsFreeBoostAndItStopsBeforeTheNextRings() {
        for (enabled in listOf(true, false)) for (spread in listOf(true, false)) {
            val jet = JetstreamRace(rules.copy(jetRollSeconds = if (enabled) 1f else 0f), Random(4))
            jet.advance(2500, jet.fullLean * .8f, false)
            jet.advance(1800, 0f, false)
            jet.respond(jumping = true, ducking = false, kicked = false, targeted = false)
            jet.advance(5, 0f, spread)
            jet.advance(695, 0f, false)
            assertEquals(2, jet.score)
            assertEquals(enabled && spread, jet.rolling)
            val fuel = jet.fuel
            val start = jet.distance
            jet.advance(500, 0f, false)
            if (enabled && spread) {
                assertTrue(jet.boosting)
                assertTrue(jet.arcHeight > 3f)
                assertTrue(abs(jet.spin) in 3f..3.3f)
                val spin = jet.spin
                jet.advance(0, jet.fullLean, true)
                assertEquals(spin, jet.spin, 0f)
                assertEquals(start + 140f, jet.distance, .01f)
            } else {
                assertFalse(jet.boosting)
                assertEquals(0f, jet.spin, 0f)
            }
            assertEquals(fuel, jet.fuel, .001f)
            jet.advance(500, 0f, false)
            assertFalse(jet.rolling)
            assertEquals(0f, jet.arcHeight, 0f)
            assertTrue(jet.sincePass < FlightRings.FIRST * rules.jetSpacingMeters)
        }
    }

    @Test
    fun fasterHardPresetAppliesToOldCruiseSettingsWithoutRewritingThem() {
        val stage = TrailStage(TrailZone.JETSTREAM, 3)
        val tuned = stage.flightSettings(rules, GameDifficulty.HARD)
        val race = JetstreamRace(tuned, Random(3))
        assertEquals(900f, race.speed, .01f)
        race.advance(100, 0f, true)
        assertEquals(1260f, race.speed, .01f)
        assertEquals(35f, race.distance, .001f)
        assertEquals(720f, rules.jetSpeedKmh, 0f)
    }

    @Test
    fun passedOutcropContinuesBehindPilotAndFreezesDuringPause() {
        val race = race()
        race.advance(2500, race.fullLean * .8f, false)
        val side = race.obstacle
        assertTrue(side != 0f)
        race.advance(1600, 0f, false)
        race.respond(jumping = true, ducking = false, kicked = false, targeted = false)
        race.advance(925, 0f, false)
        assertEquals(side, race.passedObstacle, 0f)
        assertEquals(5f, race.sincePass, .001f)
        assertEquals(0f, race.obstacle, 0f)
        race.advance(0, race.fullLean, true)
        assertEquals(5f, race.sincePass, .001f)
    }

    @Test
    fun crossingOnTheLastFrameCountsRegardlessOfFrameRate() {
        val race = race()
        repeat(156) { race.advance(16, .8f * race.fullLean, false) }
        race.advance(4, .8f * race.fullLean, false)
        assertEquals(500f, race.distance, 0f)
        assertEquals(1, race.score)
        assertEquals(2, race.checkpoint)
    }

    @Test
    fun tankDepletionSplitsALongFrameAndPausedTimeDoesNotDrainFuel() {
        val race = race()
        race.advance(500, 0f, true)
        assertEquals(1008f, race.speed, .01f)
        race.advance(0, race.fullLean, false)
        assertEquals(.5f, race.fuel, .001f)
        assertEquals(0f, race.position, 0f)
        assertTrue(race.boosting)
        race.advance(700, 0f, true)
        assertEquals(320f, race.distance, .01f)
        assertEquals(720f, race.speed, .01f)
        assertEquals(0f, race.fuel, 0f)
    }

    @Test
    fun onlyTheTimeInsideTheSkimBandRefillsTheTank() {
        val race = JetstreamRace(rules.copy(jetSkimPercent = 60f, jetSteerSpeed = 3f, jetRechargeSeconds = 1f), Random(3))
        race.advance(1000, 0f, true)
        race.advance(100, 0f, false)
        assertEquals(0f, race.fuel, 0f)
        race.advance(700, race.fullLean * .9f, false)
        assertTrue(race.skimming)
        assertEquals(.5f, race.fuel, .001f)
        race.advance(100, race.fullLean * .9f, true)
        assertEquals(.4f, race.fuel, .001f)
    }

    @Test
    fun aWallImpactCutsBoostAtTheContactTime() {
        val race = JetstreamRace(rules.copy(jetSteerSpeed = 4f), Random(1))
        race.advance(500, race.fullLean, true)
        // 250 ms at 280 m/s, then 250 ms at 200 m/s.
        assertEquals(120f, race.distance, .001f)
        assertEquals(1, race.hits)
        race.advance(50, race.fullLean * .8f, true)
        assertTrue(race.skimming)
        assertFalse(race.charging)
        race.advance(50, race.fullLean * .8f, false)
        assertTrue(race.charging)
    }

    @Test
    fun holdingAgainstAWallIsOneCrashUntilThePilotPullsAway() {
        val race = race()
        repeat(50) { race.advance(20, race.fullLean, false) }
        assertEquals(1, race.hits)
        assertEquals(0f, race.fuel, 0f)
        race.advance(400, 0f, false)
        race.advance(400, -race.fullLean, false)
        assertEquals(2, race.hits)
        race.advance(700, -.8f * race.fullLean, false)
        assertEquals(0, race.score)
    }

    @Test
    fun aNearMissFillsTheTankButAnImpactCannotBeDodgedAfterCrossing() {
        val narrow = race()
        narrow.advance(2200, narrow.fullLean * .55f, true)
        assertEquals(1, narrow.nearMisses)
        assertEquals(1, narrow.score)
        assertEquals(0, narrow.hits)
        assertEquals(.90f, narrow.fuel, .001f)

        val late = race()
        late.advance(2490, 0f, false)
        late.advance(550, late.fullLean * .8f, false)
        assertEquals(.8f, late.position, .001f)
        assertEquals(1, late.hits)
        assertEquals(0, late.score)
        assertEquals(2, late.checkpoint)
    }

    @Test
    fun boostNeedsBothHandsExtendedPastTheirOwnShoulders() {
        val race = race()
        val pose = MotionPose(Arm(Point(800f, 300f), Point(620f, 320f)),
            Arm(Point(1050f, 300f), Point(1230f, 320f)), Point(925f, 550f), 250f)
        assertTrue(race.armsOut(pose))
        assertFalse(race.armsOut(pose.copy(left = pose.left.copy(hand = null))))
        assertFalse(race.armsOut(pose.copy(right = pose.right.copy(hand = Point(1100f, 500f)))))
        assertFalse(JetstreamRace(rules.copy(jetArmReachPercent = 90f)).armsOut(pose))
    }

    @Test
    fun shortFlightEndsBetweenGatesAtTheConfiguredCruiseDistance() {
        val stage = TrailStage.FIRST_FLIGHT
        val slow = rules.copy(jetSpeedKmh = 480f, jetSpacingMeters = 800f)
        assertEquals(2000f, RaceCourse.flight(15000L, 0L, stage.flightSettings(slow, GameDifficulty.MEDIUM)).finish, .001f)
    }

    @Test
    fun noseHitsBeforeTheCentreAndDoesNotScoreTwiceOnAStalledFrame() {
        for (tick in listOf(8L, 16L, 33L, 2500L)) {
            val jet = race()
            repeat(2500 / tick.toInt() + 1) { if (jet.hits == 0) jet.advance(tick, 0f, false) }
            val impact = checkNotNull(jet.impact)
            assertEquals(FlightMaterial.ROCK, impact.material)
            assertEquals(0f, impact.wing, 0f)
            if (tick < 100) assertTrue(jet.remaining > 0f)
            assertTrue(jet.slowed)
            jet.advance(1000, 0f, false)
            assertEquals(1, jet.hits)
            assertEquals(0, jet.score)
        }
    }

    @Test
    fun sameLineClearsWithShortWingsButClipsTheLeftWingOnALargerPlane() {
        fun fly(size: Float): JetstreamRace {
            val jet = JetstreamRace(rules.copy(jetSizePercent = size))
            jet.advance(2500, jet.fullLean * .47f, false)
            return jet
        }
        assertEquals(1, fly(40f).score)
        val large = fly(100f)
        assertEquals(1, large.hits)
        assertTrue(checkNotNull(large.impact).wing < 0f)
        val headOn = race()
        headOn.advance(2500, 0f, false)
        assertTrue(checkNotNull(headOn.impact).impulse > checkNotNull(large.impact).impulse)
    }

    @Test
    fun forkLocksUntilMergeAndOnlyTheChosenObstacleCanHitThePilot() {
        val jet = race()
        fun approach(row: Int, lean: Float) {
            repeat(350) { if (jet.checkpoint == row) jet.advance(16, lean * jet.fullLean, false) }
            assertEquals(row + 1, jet.checkpoint)
        }
        for (row in 1..6) approach(row, .8f)
        assertEquals(TrailSpecial.FORK, jet.entry?.section?.kind)
        approach(7, -.8f)
        assertEquals(TrailRoad.LEFT, jet.road)
        assertEquals(FlightTrick.DIVE, jet.trick)
        val before = jet.score
        repeat(350) {
            if (jet.checkpoint == 8) {
                jet.respond(jumping = false, ducking = true, kicked = false, targeted = false)
                jet.advance(16, jet.fullLean * .7f, false)
            }
        }
        assertEquals(before + 1, jet.score)
        assertEquals(TrailRoad.LEFT, jet.bridge?.road)
        approach(9, .8f)
        assertEquals(null, jet.bridge)
        for (row in 10..12) approach(row, .8f)
        assertTrue(jet.triple)
        approach(13, 0f)
        assertEquals(TrailRoad.MAIN, jet.road)
        val fork = checkNotNull(jet.branch)
        assertEquals(FlightTrick.CLIMB, jet.trick)
        assertTrue(fork.y(jet.road, fork.span) > 0f)
        assertFalse(fork.section.paved(jet.road, fork.span))
        assertTrue(fork.section.paved(TrailRoad.LEFT, fork.span))
        val hits = jet.hits
        approach(14, -.8f)
        assertEquals(hits + 1, jet.hits)
    }
}
