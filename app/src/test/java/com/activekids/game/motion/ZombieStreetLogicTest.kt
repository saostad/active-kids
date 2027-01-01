package com.activekids.game.motion

import com.activekids.game.GameKind
import com.activekids.game.GameSummary
import com.activekids.game.ObjectiveLogic
import com.activekids.game.RoundResult
import com.activekids.game.roundGoal
import com.activekids.settings.AppSettings
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class ZombieStreetLogicTest {
    private fun street() = ZombieStreetLogic(6000, 1700, 400, 3000, 30000, 1f, Random(17))

    @Test fun zombieStreetKeepsTheRoundAfterAProlongedTrackingPause() {
        val objective = ObjectiveLogic(GameKind.ZOMBIE_STREET.roundGoal(AppSettings()))
        val playing = GameSummary("Playing", 60, listOf(2), 1)
        objective.advance(playing, 100L)
        repeat(200) { objective.advance(playing.copy(phase = "Waiting for player"), 100L) }
        assertNull(objective.result)
        assertNull(objective.returnSecondsLeft)
        objective.advance(playing.copy(scores = listOf(3)), 100L)
        assertEquals(3, objective.points)
    }

    @Test fun zombieStreetCanUseTheConfiguredReturnTimerWhenEnabled() {
        val settings = AppSettings(zombieTrackingTimeoutEnabled = true, playerReturnSeconds = 6)
        val objective = ObjectiveLogic(GameKind.ZOMBIE_STREET.roundGoal(settings))
        val playing = GameSummary("Playing", 60, listOf(2), 1)
        objective.advance(playing, 100L)
        val waiting = playing.copy(phase = "Waiting for player")
        objective.advance(waiting, 5_999L)
        assertEquals(1L, objective.returnSecondsLeft)
        assertNull(objective.result)
        objective.advance(waiting, 1L)
        assertEquals(RoundResult.PLAYER_LEFT, objective.result)
    }

    private fun aim(side: Int) = StreetAim.from(StreetAim.CENTER, side.toFloat(), 0.38f)

    private fun bonusStreet(every: Int = 1) =
        ZombieStreetLogic(6000, 1700, 400, 3000, 30000, 1f, Random(17), bonusEveryBreaks = every, shieldHitsPerPickup = 2)

    /** Shoots the four opening zombies until the first supply break opens. */
    private fun clearOpeningWave(s: ZombieStreetLogic) {
        s.advance(5100)
        while (!s.supplyBreak) {
            val target = s.walkers.minByOrNull { it.arrives } ?: break
            s.fire(aim(target.side))
            s.advance(400)
        }
    }

    @Test fun shieldFromASupplyBreakBlocksTheNextHitsBeforeAnyHeartIsLost() {
        val s = bonusStreet()
        clearOpeningWave(s)
        assertTrue(s.supplyBreak)
        assertEquals(StreetBonus.SHIELD, s.bonus)
        assertEquals(-checkNotNull(s.supplySide), s.bonusSide)
        assertNull("standing in the middle must not collect it", s.claimBonus(StreetAim.CENTER))
        assertEquals(StreetBonus.SHIELD, s.claimBonus(StreetAim.LEFT_ALLEY))
        assertNull(s.bonus)
        assertEquals(2, s.shieldHits)
        val impactsBefore = s.impacts
        var blocks = 0
        var hits = 0
        // Let the next wave walk in untouched: the shield takes the first two, then hearts are at risk again.
        repeat(300) { s.advance(100, onBlock = { blocks++ }, onContact = { _, damaged -> if (damaged) hits++ }) }
        assertEquals(2, blocks)
        assertEquals(0, s.shieldHits)
        assertTrue(hits > 0)
        assertEquals(impactsBefore + hits, s.impacts)
    }

    @Test fun contactsDuringPracticeCannotProtectAgainstTheFirstRealAttack() {
        val s = street()
        s.heartsAtRisk = false
        val damage = mutableListOf<Boolean>()
        s.advance(6000, onContact = { _, damaged -> damage += damaged })
        assertEquals(listOf(false), damage)
        assertEquals(0, s.impacts)
        s.heartsAtRisk = true
        s.advance(1700, onContact = { _, damaged -> damage += damaged })
        assertEquals(listOf(false, true), damage)
        assertEquals(1, s.impacts)
    }

    @Test fun aSecondPulseCannotDefeatTheSameTargetTwice() {
        val s = street()
        s.advance(0)
        val vanished = s.walkers.single()
        s.fire(aim(0))
        s.fire(aim(0))
        val hits = mutableListOf<StreetHit>()
        s.advance(500, onShot = { _, hit -> hits += hit })
        assertEquals(listOf(StreetHit.DEFEAT, StreetHit.MISS), hits)
        assertEquals(1, s.cleared)
        assertEquals(0, vanished.health)
    }

    @Test fun anExpiredHeartCannotBeClaimedWhenThePoolHasAlreadyRecovered() {
        val s = bonusStreet()
        s.heartsMissing = true
        s.advance(15000)
        assertEquals(StreetBonus.HEART, s.bonus)
        val impacts = s.impacts
        val side = checkNotNull(s.bonusSide)
        s.heartsMissing = false
        assertNull(s.claimBonus(StreetAim.CENTER + side * 470f))
        assertEquals(impacts, s.impacts)
        assertNull(s.bonus)
        assertNull(s.bonusSide)
    }

    @Test fun warmUpContactsDoNotUseUpTheShield() {
        val s = bonusStreet()
        clearOpeningWave(s)
        s.claimBonus(StreetAim.LEFT_ALLEY)
        s.heartsAtRisk = false
        var blocks = 0
        repeat(300) { s.advance(100, onBlock = { blocks++ }) }
        assertEquals(0, blocks)
        assertEquals(2, s.shieldHits)
        assertEquals(0, s.impacts)
    }

    @Test fun heartDropsOnlyWhileAHeartIsMissingAndGivesOneBack() {
        val s = bonusStreet()
        s.advance(5100)
        s.heartsMissing = true
        while (!s.supplyBreak) s.advance(100)
        val lost = s.impacts
        assertTrue(lost > 0)
        assertEquals(StreetBonus.HEART, s.bonus)
        assertNull("the crate side must not collect the heart", s.claimBonus(StreetAim.CENTER - checkNotNull(s.bonusSide) * 470f))
        assertEquals(StreetBonus.HEART, s.claimBonus(StreetAim.CENTER + checkNotNull(s.bonusSide) * 470f))
        assertEquals(lost - 1, s.impacts)
    }

    @Test fun bonusFrequencyFollowsTheSettingAndZeroTurnsItOff() {
        val off = ZombieStreetLogic(6000, 1700, 400, 3000, 30000, 1f, Random(17))
        clearOpeningWave(off)
        assertNull(off.bonus)
        val everyOther = bonusStreet(every = 2)
        clearOpeningWave(everyOther)
        assertTrue(everyOther.supplyBreak)
        assertNull("the first break is skipped when drops come every second break", everyOther.bonus)
    }

    @Test fun lowerImpactCountRestoresASharedHeartAndOnlyMissingHeartsAreEligible() {
        val objective = ObjectiveLogic(GameKind.ZOMBIE_STREET.roundGoal(AppSettings()))
        val limit = AppSettings().mistakeLimit
        val playing = GameSummary("Playing", 60, listOf(0), 0)
        objective.advance(playing, 31_000L)
        assertEquals(emptySet<Int>(), objective.heartRecoveryEligible(listOf(0)))
        objective.advance(playing.copy(mistakes = 1), 100L)
        assertEquals(limit - 1, objective.remainingMistakes)
        assertEquals(setOf(0), objective.heartRecoveryEligible(listOf(0)))
        objective.advance(playing.copy(mistakes = 0), 100L)
        assertEquals(limit, objective.remainingMistakes)
        assertEquals(emptySet<Int>(), objective.heartRecoveryEligible(listOf(0)))
    }

    @Test fun aChildOrAdultCanPointAcrossTheStreetFromEitherStanceWithEitherHand() {
        for (size in listOf(95f, 230f)) for (useLeft in listOf(true, false)) {
            val controls = DuckControls(.38f, .28f, .2f, .22f)
            for (stance in listOf(430f, 1490f)) for (side in listOf(-1, 1)) {
                fun arm(x: Float, active: Boolean) = Arm(Point(x, 420f),
                    if (active) Point(x + side * size * .55f, 420f) else Point(x, 420f + size))
                fun leg(offset: Float) = Leg(Point(stance + offset, 420f + size), null, Point(stance + offset, 420f + 2 * size))
                val pose = MotionPose(arm(stance - size / 3, useLeft), arm(stance + size / 3, !useLeft),
                    Point(stance, 420f + size), size, leg(-size / 3), leg(size / 3))
                assertNull(controls.update(pose))
                val aim = StreetAim.from(stance, controls.horizontalReach, .38f)
                assertEquals(stance, aim.stanceX, .01f)
                assertEquals(side, aim.side)
            }
        }
    }

    @Test fun sightTracksStraightAheadAndKeepsAnAlleyThroughMinorWristDrift() {
        assertEquals(420f, StreetAim.from(420f, 0f, .38f).sightX, .01f)
        assertEquals(1500f, StreetAim.from(1500f, 0f, .38f).sightX, .01f)
        val entered = StreetAim.from(960f, -.22f, .38f)
        assertEquals(-1, entered.side)
        assertEquals(-1, StreetAim.from(960f, -.17f, .38f, entered.side, .1f).side)
        assertEquals(0, StreetAim.from(960f, -.10f, .38f, entered.side, .1f).side)
        assertNull(StreetAim.from(420f, null, .38f, entered.side, .1f).side)
    }

    @Test fun movingAcrossTheRoomCannotMoveAShotAlreadyInFlight() {
        val s = street()
        s.advance(0)
        val target = s.walkers.single()
        val across = if (target.side < 0) 1480f else 440f
        fun centerFrom(x: Float) = StreetAim(x, StreetAim.CENTER, 0)
        val aim = centerFrom(across)
        val sight = s.sight(aim)
        val muzzle = StreetGun(across, sight.x, sight.y).tip
        s.fire(aim)
        val first = s.pulses.single()
        assertEquals(muzzle, first.origin)
        assertTrue(muzzle.x > across)
        s.fire(centerFrom(1920f - across))
        assertNotEquals(first.origin, s.pulses.last().origin)
        s.fire(StreetAim.from(across, null, .38f))
        assertEquals(2, s.pulses.size)
        s.advance(first.arrives)
        assertEquals(1, s.cleared)
    }

    @Test fun bothAlleysSendWalkersAndOnlyForegroundContactCostsAHeart() {
        val s = street()
        s.advance(5999)
        assertEquals(setOf(-1, 0, 1), s.walkers.map { it.side }.toSet())
        assertEquals(0, s.impacts)
        val first = s.walkers.first()
        assertTrue(first.height(s.now) > 1080f)
        assertTrue(first.feet(s.now) > 1080f)
        s.advance(1)
        assertEquals(1, s.impacts)
        s.advance(1700)
        assertEquals(1, s.impacts)
        s.advance(1700)
        assertEquals(2, s.impacts)
    }

    @Test fun lightMustReachTheAimedWalkerAndScoresItOnlyOnce() {
        val s = street()
        s.advance(0)
        val first = s.walkers.single()
        s.fire(aim(1))
        s.advance(400)
        assertEquals(0, s.cleared)
        s.fire(aim(first.side))
        s.fire(aim(first.side))
        val pulse = s.pulses.first()
        assertEquals(first.x(pulse.arrives), pulse.x, 0.001f)
        assertEquals(first.chest(pulse.arrives), pulse.y, 0.001f)
        s.advance(pulse.arrives - s.now - 1)
        assertEquals(0, s.cleared)
        s.advance(1)
        assertEquals(1, s.cleared)
        s.advance(first.arrives - s.now)
        assertEquals(0, s.impacts)
    }

    @Test fun frameRateDoesNotChangeContactsAndProtectsAgainstHeartPiling() {
        val smooth = street()
        repeat(1000) { smooth.advance(16) }
        val slow = street()
        slow.advance(16000)
        assertEquals(smooth.walkers, slow.walkers)
        assertEquals(smooth.impacts, slow.impacts)
    }

    @Test fun accuratePlayerWinsAndIdlePlayerCanLoseTheRound() {
        val settings = AppSettings(roundSeconds = 30, hazardPracticeSeconds = 0, mistakeLimit = 2)
        fun play(aim: Boolean): RoundResult? {
            val s = street()
            val objective = ObjectiveLogic(GameKind.ZOMBIE_STREET.roundGoal(settings))
            repeat(300) {
                if (aim && s.pulses.isEmpty()) s.walkers.firstOrNull()?.let { s.fire(aim(it.side)) }
                s.advance(100)
                val left = ((30000 - s.now + 999) / 1000).toInt()
                objective.advance(GameSummary("Playing", left, listOf(s.cleared), s.impacts), 100)
            }
            return objective.result
        }
        assertEquals(RoundResult.WON, play(true))
        assertEquals(RoundResult.TOO_MANY_MISTAKES, play(false))
    }
    @Test fun indoorGroupHasRunnerAndHeavyAndOnlyClearedGroupOpensSupplyBreak() {
        val s = ZombieStreetLogic(6000, 1700, 400, 3000, 30000, 1f, Random(17), indoors = true)
        s.advance(5100)
        val heavy = s.walkers.last()
        assertEquals(StreetRole.HEAVY, heavy.role)
        val runner = s.walkers.single { it.role == StreetRole.RUNNER }
        assertTrue(runner.travel < s.walkers.first().travel)
        assertFalse(s.supplyBreak)
        for (walker in s.walkers.filter { it != heavy }.sortedBy { it.arrives }) {
            s.fire(aim(walker.side))
            s.advance(400)
        }
        assertEquals(3, s.cleared)
        val firstShot = checkNotNull(s.fire(aim(heavy.side)))
        s.advance(firstShot.arrives - s.now)
        assertEquals(1, heavy.health)
        val position = heavy.depth(s.now)
        s.advance(100)
        assertEquals(position, heavy.depth(s.now), 0.0001f)
        assertTrue(heavy.staggered(s.now))
        assertFalse(s.supplyBreak)
        s.fire(aim(heavy.side))
        s.advance(400)
        assertEquals(4, s.cleared)
        assertTrue(s.supplyBreak)
        assertFalse(s.claimSupply(490f))
        assertTrue(s.claimSupply(1430f))
        assertFalse(s.claimSupply(1430f))
    }

    @Test fun centerOpensSmallAndLaterWavesStackBothSides() {
        val s = street()
        s.advance(0)
        val center = s.walkers.single()
        assertEquals(0, center.side)
        assertTrue(center.height(0) < 100f)
        assertTrue(center.height(2400) > center.height(0))
        s.advance(17300)
        assertEquals(2, s.wave)
        s.advance(3000)
        for (lane in listOf(-1, 1)) {
            val column = s.walkers.filter { it.side == lane }.sortedBy { it.row }
            assertEquals(2, column.size)
            assertTrue(column[0].depth(s.now) > column[1].depth(s.now))
            assertTrue(kotlin.math.abs(column[0].x(s.now) - column[1].x(s.now)) > 20f)
            assertEquals(column[0], s.nearest(lane))
        }
    }

    @Test fun closeKicksPushAWalkerBackAndDefeatItInTwoHits() {
        val s = street()
        s.advance(0)
        val walker = s.walkers.single()
        assertNull(s.kick(0, 1200, 2, 250))
        s.advance(walker.arrives - s.now - 100L)
        assertNull(s.kick(-1, 1200, 2, 250))

        val beforeKick = walker.arrives
        val depthAtContact = walker.depth(s.now)
        val point = Point(walker.x(s.now), walker.chest(s.now))
        val kick = checkNotNull(s.kick(0, 1200, 2, 250))
        assertEquals(StreetHit.STAGGER, kick.hit)
        assertEquals(point, kick.point)
        assertEquals(depthAtContact, walker.depth(s.now), 0.0001f)
        assertEquals(beforeKick + 850L, walker.arrives)
        s.advance(125)
        assertTrue(walker.depth(s.now) < depthAtContact)
        val halfwayDepth = walker.depth(s.now)
        s.advance(125)
        assertTrue(walker.depth(s.now) < halfwayDepth)
        assertEquals(0, s.impacts)
        assertEquals(StreetHit.DEFEAT, s.kick(0, 1200, 2, 250)?.hit)
        assertEquals(1, s.cleared)
        assertTrue(s.pulses.isEmpty())
        assertEquals(0, s.impacts)
    }

    @Test fun twoKicksDefeatAFullHealthHeavyAndOpenTheSupplyBreak() {
        val s = street()
        s.advance(5100)
        val heavy = s.walkers.last()
        for (walker in s.walkers.dropLast(1).sortedBy { it.arrives }) {
            val shot = checkNotNull(s.fire(aim(walker.side)))
            s.advance(shot.arrives - s.now)
        }
        assertEquals(2, heavy.health)
        s.advance(heavy.approachRemaining(s.now) - 100L)
        assertEquals(StreetHit.STAGGER, s.kick(heavy.side, 1200, 2, 250)?.hit)
        assertEquals(1, heavy.health)
        assertEquals(StreetHit.DEFEAT, s.kick(heavy.side, 1200, 2, 250)?.hit)
        var supplied = 0
        s.advance(0, onSupply = { supplied++ })
        assertTrue(s.supplyBreak)
        assertEquals(1, supplied)
        assertEquals(4, s.cleared)
        assertEquals(0, s.impacts)
    }

    @Test fun oneShotAndOneKickDefeatAHeavyInEitherOrder() {
        fun heavy() = StreetWalker(0, 0, 0, 0, 5000, role = StreetRole.HEAVY)
        val shotFirst = heavy()
        assertEquals(StreetHit.STAGGER, shotFirst.strike(4000, 600))
        assertEquals(StreetHit.DEFEAT, shotFirst.kick(4200, 600, 2, 250))
        val kickFirst = heavy()
        assertEquals(StreetHit.STAGGER, kickFirst.kick(4000, 600, 2, 250))
        assertEquals(StreetHit.DEFEAT, kickFirst.strike(4200, 600))
    }

    @Test fun kickRejectsUnevenStanceHipMovementAndSingleFrameSpikes() {
        val kick = StreetKick(.22f, 80, 450)
        val pose = MotionPose(
            Arm(Point(900f, 400f), Point(900f, 400f)), Arm(Point(1020f, 400f), null),
            Point(960f, 600f), 200f, Leg(Point(900f, 600f), null, Point(900f, 835f)),
            Leg(Point(1020f, 600f), null, Point(1020f, 885f)),
        )
        val lifted = pose.copy(leftLeg = pose.leftLeg!!.copy(ankle = Point(900f, 755f)))
        val hopped = lifted.copy(rightLeg = pose.rightLeg!!.copy(ankle = Point(1020f, 805f)))
        val hipsMoved = pose.copy(hipCenter = Point(1050f, 600f))
        val aim = DuckControls(.38f, .28f, .2f, .22f)
        assertNull(aim.update(pose, aimOnly = true))
        assertNull(aim.update(hipsMoved, aimOnly = true))
        assertNotNull(aim.horizontalReach)

        assertNull(kick.update(0, pose))
        assertNull(kick.update(80, hipsMoved))
        assertTrue(kick.ready)
        assertNull(kick.update(110, lifted))
        assertNull(kick.update(150, pose))
        assertNull(kick.update(180, lifted))
        assertNull(kick.update(220, hopped))
        assertNull(kick.update(260, hopped))
        assertNull(kick.update(300, pose))
        assertNull(kick.update(380, pose))
        assertNull(kick.update(410, lifted))
        assertNull(kick.update(450, lifted))
        assertEquals(StreetKick.Foot.LEFT, kick.update(490, lifted))
        assertNull(kick.update(590, lifted))
        assertNull(kick.update(620, pose))
        assertNull(kick.update(700, pose))
        assertNull(kick.update(730, lifted))
        assertEquals(StreetKick.Foot.LEFT, kick.update(810, lifted))
    }

    private fun standingPose() = MotionPose(
        Arm(Point(900f, 400f), Point(900f, 400f)), Arm(Point(1020f, 400f), null),
        Point(960f, 600f), 200f, Leg(Point(900f, 600f), Point(900f, 720f), Point(900f, 835f)),
        Leg(Point(1020f, 600f), Point(1020f, 720f), Point(1020f, 835f)),
    )

    @Test fun aDeliberateHipBumpFiresOnlyOnceUntilRecenteredInBothDirections() {
        val pose = standingPose()
        for (side in listOf(-1, 1)) {
            val fire = StreetHipShot(.30f, 80, 450)
            val bump = pose.copy(hipCenter = Point(960f + side * 70f, 600f))
            assertFalse(fire.update(0, pose))
            assertFalse(fire.update(15, bump))
            assertFalse(fire.update(94, bump))
            assertTrue(fire.update(95, bump))
            assertFalse(fire.update(195, bump))
            assertFalse(fire.update(295, bump))
            assertFalse(fire.update(305, pose))
            assertFalse(fire.update(330, bump))
            assertTrue(fire.update(410, bump))
        }
    }

    @Test fun hipShotsRejectWalkingKickingOcclusionAndLateSamples() {
        val pose = standingPose()
        val bump = pose.copy(hipCenter = Point(1040f, 600f))
        for (frame in listOf(
            bump.copy(leftLeg = null), bump.copy(measuredHip = false),
            bump.copy(leftLeg = pose.leftLeg!!.copy(ankle = Point(900f, 755f))),
            bump.copy(rightLeg = pose.rightLeg!!.copy(ankle = Point(1100f, 835f))),
        )) {
            val fire = StreetHipShot(.30f, 80, 450)
            assertFalse(fire.update(0, pose))
            assertFalse(fire.update(20, bump))
            assertFalse(fire.update(70, frame))
            assertFalse(fire.update(110, bump))
            assertFalse(fire.update(140, pose))
            assertFalse(fire.update(160, bump))
            assertFalse(fire.update(790, bump))
        }
    }

    @Test fun aStandardWaveHasDifferentOutfitsAndTheHotelStaffStayIndoors() {
        for (indoors in listOf(false, true)) {
            val s = ZombieStreetLogic(6000, 1700, 400, 3000, 60000, 1f, Random(3), indoors = indoors)
            val members = mutableMapOf<Int, MutableSet<Int>>()
            s.advance(55000, onSpawn = { walker ->
                val costumes = members.getOrPut(s.wave) { mutableSetOf() }
                assertTrue("Duplicate in wave ${s.wave}", costumes.add(walker.costume))
                if (!indoors) assertTrue(walker.costume in 0..5)
            })
            assertTrue(members.size >= 3)
            assertEquals(6, members.getValue(2).size)
            if (indoors) assertTrue(members.getValue(2).containsAll(setOf(6, 7)))
        }
    }

    @Test fun warningAndActualSpawnShareEveryLaneInBothLevels() {
        for (indoors in listOf(true, false)) for (size in listOf(4, 6, 8)) {
            val field = ZombieStreetLogic(6000, 1700, 400, 3000, 60000, 1.4f, Random(23),
                indoors = indoors, waveSize = size)
            val warned = mutableSetOf<Int>()
            repeat(1800) {
                val lane = field.incomingLane(850)
                field.advance(33, onSpawn = { walker ->
                    if (lane != null) {
                        assertEquals(lane, walker.side)
                        warned += walker.side
                    }
                })
            }
            assertTrue(warned.containsAll(listOf(-1, 1)))
        }
    }

    @Test fun frontKickCountsWhenTheKickingAnkleDropsOutButTheKneeRises() {
        val kick = StreetKick(.22f, 80, 450)
        val pose = standingPose()
        // Foot points at the camera: the ankle is untracked, only the knee shows the lift.
        val frontKick = pose.copy(rightLeg = pose.rightLeg!!.copy(knee = Point(1020f, 640f), ankle = null, foot = null))
        assertNull(kick.update(0, pose))
        assertNull(kick.update(80, pose))
        assertTrue(kick.ready)
        assertNull(kick.update(110, frontKick))
        assertEquals(StreetKick.Foot.RIGHT, kick.update(190, frontKick))
    }

    @Test fun aFastKickWithKneeAndAnkleEvidenceCanFitInOneSlowCameraSample() {
        for (interval in listOf(84L, 91L, 117L)) {
            val kick = StreetKick(.22f, 80, 450)
            val pose = standingPose().copy(sampleIntervalMs = interval)
            val lifted = pose.copy(rightLeg = pose.rightLeg!!.copy(
                knee = Point(1020f, 670f), ankle = Point(1020f, 750f)))
            kick.update(0, pose)
            kick.update(interval, pose)
            val events = listOf(lifted, pose, lifted, lifted, lifted, pose, lifted, pose)
                .mapIndexedNotNull { n, sample -> kick.update((n + 2) * interval, sample) }
            assertEquals("Camera interval $interval", List(3) { StreetKick.Foot.RIGHT }, events)
        }
    }

    @Test fun aSingleNoisyAnkleAtLowFrameRateCannotFire() {
        val kick = StreetKick(.22f, 80, 450)
        val pose = standingPose().copy(sampleIntervalMs = 100)
        val glitch = pose.copy(leftLeg = pose.leftLeg!!.copy(ankle = Point(900f, 700f)))
        for ((i, sample) in listOf(pose,pose,glitch,pose,glitch,pose).withIndex()) {
            assertNull(kick.update(i * 100L, sample))
        }
    }

    @Test fun repeatedAndAlternatingKicksReArmWithoutWaiting() {
        val kick = StreetKick(.22f, 80, 450)
        val pose = standingPose()
        val left = pose.copy(leftLeg = pose.leftLeg!!.copy(knee = Point(900f, 650f), ankle = Point(900f, 760f)))
        val right = pose.copy(rightLeg = pose.rightLeg!!.copy(knee = Point(1020f, 650f), ankle = Point(1020f, 760f)))
        assertNull(kick.update(0, pose))
        assertNull(kick.update(80, pose))
        assertNull(kick.update(100, left))
        assertEquals(StreetKick.Foot.LEFT, kick.update(180, left))
        // One frame back down re-arms the same foot.
        assertNull(kick.update(200, pose))
        assertTrue(kick.ready)
        assertNull(kick.update(220, left))
        assertEquals(StreetKick.Foot.LEFT, kick.update(300, left))
        // Switching straight to the other foot re-arms without a both-feet-down pause.
        assertNull(kick.update(320, right))
        assertEquals(StreetKick.Foot.RIGHT, kick.update(400, right))
    }

    @Test fun kickReArmsAfterTheFootLandsOffItsOldSpot() {
        val kick = StreetKick(.22f, 80, 450)
        val pose = standingPose()
        val lifted = pose.copy(leftLeg = pose.leftLeg!!.copy(ankle = Point(900f, 760f)))
        // Lands a step farther back: higher on screen than before, but well below kick height.
        val steppedBack = pose.copy(leftLeg = pose.leftLeg!!.copy(ankle = Point(900f, 805f)))
        val rightKick = steppedBack.copy(rightLeg = pose.rightLeg!!.copy(ankle = Point(1020f, 760f)))
        assertNull(kick.update(0, pose))
        assertNull(kick.update(80, pose))
        assertNull(kick.update(100, lifted))
        assertEquals(StreetKick.Foot.LEFT, kick.update(180, lifted))
        assertNull(kick.update(200, steppedBack))
        assertNull(kick.update(240, steppedBack))
        assertFalse(kick.ready)
        assertNull(kick.update(320, steppedBack))
        assertTrue(kick.ready)
        assertNull(kick.update(340, rightKick))
        assertEquals(StreetKick.Foot.RIGHT, kick.update(420, rightKick))
    }
    @Test fun staggerPoseSnapsBackHoldsAndEasesOutBeforeWalkingAgain() {
        val walker = StreetWalker(0, 0, 0, 0, 5000)
        assertEquals(0f, walker.stagger(900), 0f)
        assertEquals(StreetHit.STAGGER, walker.kick(1000, 600, 2, 250))
        assertEquals(0f, walker.stagger(1000), 0f)
        assertEquals(1f, walker.stagger(1200), 0f)
        assertTrue(walker.stagger(1550) in 0f..1f && walker.stagger(1550) < 1f)
        assertEquals(0f, walker.stagger(1600), 0f)
    }
}
