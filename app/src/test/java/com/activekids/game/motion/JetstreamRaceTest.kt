package com.activekids.game.motion

import com.activekids.game.GameKind
import com.activekids.game.effectiveFor
import com.activekids.game.roundGoal
import com.activekids.game.withDifficulty
import com.activekids.settings.GameDifficulty
import com.activekids.settings.AppSettings
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JetstreamRaceTest {
    private val rules = AppSettings(jetSpeedKmh = 720f, jetSpacingMeters = 500f, jetBoostSeconds = 1f, jetBoostPercent = 40f)
    private fun race() = JetstreamRace(rules, Random(3))

    @Test
    fun fasterHardPresetAppliesToOldCruiseSettingsWithoutRewritingThem() {
        val kind = GameKind.JETSTREAM_RALLY
        val saved = rules.withDifficulty(kind, GameDifficulty.HARD)
        val race = JetstreamRace(saved.effectiveFor(kind), Random(3))
        assertEquals(900f, race.speed, .01f)
        race.advance(100, 0f, true)
        assertEquals(1260f, race.speed, .01f)
        assertEquals(35f, race.distance, .001f)
        assertEquals(720f, saved.jetSpeedKmh, 0f)
    }

    @Test
    fun passedOutcropContinuesBehindPilotAndFreezesDuringPause() {
        val race = race()
        race.advance(2500, race.fullLean * .8f, false)
        val side = race.obstacle
        assertTrue(side != 0f)
        race.advance(2525, 0f, false)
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
    fun shortestRoundCapsTheGoalToReachablePassesAndKeepsOneSeat() {
        val kind = GameKind.JETSTREAM_RALLY
        val slow = rules.copy(roundSeconds = 15, jetSpeedKmh = 480f, jetSpacingMeters = 800f, goalRates = mapOf(kind.name to 60))
        assertEquals(2, kind.roundGoal(slow).target)
        assertEquals(1, kind.playerLimit(4))
        assertTrue(kind.roundGoal(slow).mistakeLimit != null)
    }
}
