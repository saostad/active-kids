package com.activekids.game.motion

import com.activekids.audio.FlightAudio
import com.activekids.audio.SoundFx
import com.activekids.game.GameProgressRepository
import com.activekids.game.HintBudget
import com.activekids.settings.AppSettings
import com.activekids.settings.GameDifficulty
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class TrailFlightTest {
    private val settings = AppSettings(runnerOpeningThrows = 0, runnerRaceSize = 1, jetBoardingSeconds = 3.6f, runnerZoneMinutes = 3, maxPlayers = 4)

    private fun pose(cx: Float = 960f, leanX: Float = 0f, armsOut: Boolean = false): MotionPose {
        val torso = 250f
        val hipY = 620f
        val shoulderY = hipY - torso
        val reach = if (armsOut) torso * 1.1f else torso * 0.35f
        val handY = if (armsOut) shoulderY else hipY
        return MotionPose(
            left = Arm(Point(cx - 80f + leanX, shoulderY), Point(cx - 80f + leanX - reach, handY)),
            right = Arm(Point(cx + 80f + leanX, shoulderY), Point(cx + 80f + leanX + reach, handY)),
            hipCenter = Point(cx, hipY),
            torsoHeight = torso,
            measuredTorso = true,
        )
    }

    private fun party(
        stage: TrailStage = TrailStage.FIRST_FLIGHT,
        checkpoint: Boolean = false,
        custom: AppSettings = settings,
        cued: MutableList<SoundFx.Sfx> = mutableListOf(),
        audio: (FlightAudio) -> Unit = {},
    ): TrailFlightParty {
        val actMs = TrailStage.actSeconds(custom) * 1000L
        return TrailFlightParty(
            settings = custom,
            difficulty = GameDifficulty.MEDIUM,
            stage = stage,
            actMs = actMs,
            startMs = if (checkpoint) actMs / 2 else 0L,
            leadCharacter = TrailCharacter.DASH,
            assets = TrailDashAssets.load(null),
            hints = HintBudget(3),
            cue = { cued += it },
            onFlightAudio = audio,
            seed = 7,
        )
    }

    private fun pilot(x: Float, kick: Boolean = false, rise: Float = 0f, boost: Boolean = false, lean: Float = 0f): MotionPose {
        val p = pose(x, lean, boost)
        fun arm(a: Arm) = a.copy(shoulder = a.shoulder.copy(y = a.shoulder.y - rise), hand = a.hand?.let { it.copy(y = it.y - rise) })
        fun leg(side: Float, up: Float) = Leg(Point(x + side, 620f - rise), Point(x + side, 790f - up / 2f), Point(x + side, 970f - up))
        return p.copy(left = arm(p.left), right = arm(p.right), hipCenter = Point(x, 620f - rise),
            leftLeg = leg(-50f, 0f), rightLeg = leg(50f, if (kick) 145f else 0f))
    }

    private fun TrailFlightParty.tick(vararg players: MotionPose, ms: Long = 20L) {
        val poses = players.indices.associateWith { players[it] }
        if (gather(poses, ms)) advance(ms, poses)
    }

    private fun TrailFlightParty.frame(index: Int) = checkNotNull(picture?.tiles?.get(index)?.flight)

    @Test
    fun aSoloPilotCanRaceAndKickAgainstTwoComputerJets() {
        val p = party(custom = settings.copy(maxPlayers = 1, runnerRaceSize = 3, jetBoardingSeconds = 0f))
        p.tick(pilot(960f))
        assertEquals(1, p.picture!!.tiles.size)
        assertEquals(2, p.frame(0).rivals.size)
        assertNotNull(p.runs.getValue(0).moves.held)
        repeat(6) { p.tick(pilot(960f, kick = true)) }
        assertTrue(p.frame(0).shots.any { !it.incoming })
    }

    @Test
    fun bridgeAndCheckpointReplenishADepletedFlightPackOnce() {
        val custom = settings.copy(jetBoardingSeconds = 0f, runnerOpeningThrows = 12, runnerRaceSize = 2,
            runnerThrowEverySeconds = 40)
        val p = party(custom = custom)
        val a = pilot(500f)
        val b = pilot(1400f)
        p.tick(a, b)
        val pilot = p.runs.getValue(0)
        val moves = pilot.moves
        var bridges = 0
        var midpoints = 0
        repeat(4000) {
            val gate = pilot.race.checkpoint
            val bridge = pilot.race.entry != null
            val halfway = pilot.race.finishMetres / 2f
            val before = pilot.race.distance < halfway
            while (moves.reserve > 2) moves.launch(pilot.race)
            p.tick(a, b)
            val crossed = bridge && gate != pilot.race.checkpoint
            val passed = before && pilot.race.distance >= halfway
            if (crossed || passed) {
                assertTrue(moves.reserve >= 11)
                if (crossed) bridges++
                if (passed) midpoints++
            } else assertTrue("Unrelated tick refilled a pack", moves.reserve < 11)
            if (midpoints > 0 && bridges > 0) return
        }
        fail("No bridge ($bridges) or halfway crossing ($midpoints)")
    }

    @Test
    fun linedUpJetReceivesTheShotWithoutWaitingForTheNextGate() {
        for (kind in listOf(TrailThrow.ROCKET, TrailThrow.BOMB)) {
            val p = party(custom = settings.copy(jetBoardingSeconds = 0f, jetSpacingMeters = 800f))
            val me = pilot(500f)
            val ahead = pilot(1400f)
            p.tick(me, ahead)
            repeat(12) { p.tick(me, pilot(1400f, boost = true)) }
            val source = p.runs.getValue(0)
            val target = p.runs.getValue(1)
            assertTrue(target.distance > source.distance)
            val calls = mutableListOf<String>()
            p.field.banter.speak = { line, _ -> calls.add(line.name) }
            source.moves.collect(kind)
            repeat(12) { if (target.moves.incoming == null) p.tick(pilot(500f, kick = true), ahead) }
            val shot = checkNotNull(target.moves.incoming)
            assertTrue(shot.direct)
            val outgoing = p.frame(0)
            val projectile = outgoing.shots.single()
            assertTrue(projectile.direct)
            val incoming = p.frame(1)
            val observed = incoming.shots.single()
            val sourceJet = checkNotNull(observed.source)
            val from = observed.copy(progress = 0f).position(incoming)
            assertEquals(sourceJet.z, from.z, .001f)
            assertTrue(abs(sourceJet.y - from.y) < 2f * sourceJet.size)
            val start = projectile.copy(progress = 0f).position(outgoing)
            assertEquals(13f, start.z, .001f)
            assertTrue(abs(start.y - outgoing.jetY) < 2f * outgoing.jetScale)
            val goal = checkNotNull(projectile.target)
            val end = projectile.copy(progress = 1f).position(outgoing)
            assertEquals(goal.x, end.x, .001f)
            assertEquals(goal.y, end.y, .001f)
            assertEquals(goal.z, end.z, .001f)
            assertTrue(shot.leftMs < settings.runnerThrowSeconds * 1000f)
            val remaining = shot.leftMs
            p.advance(0L, mapOf(0 to me, 1 to ahead))
            assertEquals(remaining, shot.leftMs)
            assertTrue(calls.isEmpty())
            repeat((remaining / 20L).toInt() + 1) { p.tick(me, ahead) }
            assertEquals(TrailAttack.Result.HIT, shot.result)
            assertTrue(calls.single().startsWith("HIT_"))
            assertTrue(target.race.slowed)
            assertFalse(source.race.slowed)
            assertTrue(target.blastPhase < 1f)
            repeat(4) { p.tick(me, ahead) }
            assertTrue(p.frame(1).lift > 0f)
            assertTrue(p.frame(0).rivals.any { it.slot == 1 && it.blastPhase < 1f })
        }
    }

    @Test
    fun aJetBombLiftsTheTargetAndAWingmanInBothPlayersViews() {
        val p = party(custom = settings.copy(jetBoardingSeconds = 0f, jetSpacingMeters = 800f))
        val people = arrayOf(pilot(400f), pilot(960f), pilot(1480f))
        p.tick(*people)
        val source = p.runs.getValue(0)
        val target = p.runs.getValue(1)
        val other = p.runs.getValue(2)
        val shot = FlightShot(0, TrailThrow.BOMB, 1200L, target.race.position)
        target.moves.incoming = shot
        shot.trace = checkNotNull(source.attacks).fire(shot.kind, target)
        repeat(100) { if (target.moves.incoming != null) p.tick(*people) }
        assertEquals(TrailAttack.Result.HIT, shot.trace?.result)
        assertEquals(listOf(other), shot.trace?.alsoHit)
        assertFalse(source.race.slowed)
        assertTrue(other.race.slowed)
        assertTrue(target.race.slowed)
        repeat(8) { p.tick(*people) }
        assertTrue(p.frame(1).lift > 0f)
        assertTrue(p.frame(2).lift > 0f)
        assertTrue(p.frame(1).bank != p.frame(0).bank)
        assertTrue(p.frame(0).rivals.any { it.slot == 1 && it.bank != 0f })
        assertTrue(target.distance < source.distance && other.distance < source.distance)
        val before = target.blastPhase
        p.advance(0, mapOf(0 to people[0], 1 to people[1], 2 to people[2]))
        assertEquals(before, target.blastPhase, 0f)
        repeat(56) { p.tick(*people) }
        assertEquals(1f, target.blastPhase, 0f)
        assertEquals(0f, p.frame(1).lift, 0f)
    }

    @Test
    fun flyingPastAProjectileAndBlockingItHaveDistinctSoundsAndNoImpact() {
        for (shield in listOf(false, true)) {
            val cues = mutableListOf<SoundFx.Sfx>()
            val p = party(custom = settings.copy(jetBoardingSeconds = 0f, jetSpacingMeters = 800f), cued = cues)
            val a = pilot(500f)
            val b = pilot(1400f)
            p.tick(a, b)
            val target = p.runs.getValue(1)
            val shot = FlightShot(0, TrailThrow.BOMB, 1200L, target.race.position)
            shot.protectedLaunch = shield
            target.moves.incoming = shot
            repeat(100) {
                val dodge = !shield && shot.leftMs in 1..TrailIncoming.LOCK_MS
                p.tick(a, if (dodge) pilot(1400f, lean = 100f) else b)
            }
            assertNull(target.moves.incoming)
            assertEquals(!shield, shot.evaded)
            val expected = if (shield) SoundFx.Sfx.TRAIL_GUARD else SoundFx.Sfx.TRAIL_PASS
            assertEquals(1, cues.count { it == expected })
            assertFalse(SoundFx.Sfx.TRAIL_BOMB in cues)
            assertEquals(0L, target.moves.protectedMs)
        }
    }

    @Test
    fun flyingThroughAQuestionBoxImmediatelyLoadsItOnce() {
        val p = party(custom = settings.copy(jetBoardingSeconds = 0f, runnerOpeningThrows = 12, runnerRaceSize = 2))
        val a = pilot(500f)
        val b = pilot(1400f)
        p.tick(a, b)
        assertNotNull(p.frame(0).boxes)
        val me = p.runs.getValue(0)
        val first = me.moves.held
        repeat(110) { if (!me.collectedBox) p.tick(a, b) }
        assertTrue(me.collectedBox)
        assertEquals(12, me.moves.reserve)
        assertEquals(first, me.moves.stowed.single())
        assertNull(p.frame(0).boxes)
        repeat(5) { p.tick(a, b) }
        assertFalse(me.collectedBox)
        assertEquals(12, me.moves.reserve)
        assertFalse(FlightBoxes.touches(1, 0f, 5f, .75f))
        assertFalse(FlightBoxes.touches(2, 0f, 0f, .75f))
    }

    @Test
    fun theFirstFlightVolleyDoesNotWaitForReloadAndShowsTheActualVictim() {
        val p = party(custom = settings.copy(jetBoardingSeconds = 0f, runnerRaceSize = 12, runnerOpeningThrows = 6,
            mechanics = settings.mechanics.copy(runnerBoxSeconds = 0f)))
        p.tick(pilot(960f))
        val run = p.runs.getValue(0)
        assertEquals(5,run.moves.reserve)
        repeat(8) { p.tick(pilot(960f, kick = true)) }
        val first = checkNotNull(run.attacks?.current)
        assertTrue(first.target.computer != null)
        assertEquals(4,run.moves.reserve)
        repeat(30) { p.tick(pilot(960f)) }
        repeat(8) { p.tick(pilot(960f, kick = true)) }
        assertEquals(3,run.moves.reserve)
        repeat(250) { p.tick(pilot(960f)) }
        assertNotNull(first.result)
    }

    @Test
    fun jetsPassEachOtherOnOneRouteAndOnlyEnrolledPilotsCanBeTargets() {
        val p = party(custom = settings.copy(jetBoardingSeconds = 0f))
        val a = pilot(500f)
        val b = pilot(1400f)
        p.tick(a)
        assertTrue(p.frame(0).rivals.isEmpty())
        assertNull(p.runs.getValue(0).moves.held)
        repeat(120) { p.tick(pilot(500f, lean = 80f)) }
        assertEquals(1, p.runs.values.sumOf { it.race.score })
        p.tick(a, b, ms = 500)
        assertEquals(p.frame(0).distance, p.frame(1).distance, .001f)
        assertEquals(p.frame(0).obstacle, p.frame(1).obstacle, 0f)
        assertEquals(0, p.runs.getValue(1).race.score)
        assertEquals(1, p.frame(0).rivals.single().slot)
        assertTrue(p.frame(0).rivals.single().x > p.frame(1).rivals.single().x)
        p.tick(a, pilot(1400f, boost = true), ms = 80)
        assertTrue(p.frame(0).rivals.single().z > 13f)
        repeat(10) { p.tick(pilot(500f, boost = true), b) }
        assertTrue(p.frame(0).rivals.single().z < 13f)
        repeat(8) { p.tick(pilot(500f, kick = true), b) }
        assertNotNull(p.runs.getValue(1).moves.incoming)
        p.tick(a)
        assertTrue(p.frame(0).rivals.isEmpty())
        assertTrue(p.frame(0).shots.isEmpty())
        p.eliminate(setOf(1))
        p.tick(a, b)
        assertTrue(p.frame(0).rivals.isEmpty())
        assertNull(p.runs.getValue(1).moves.incoming)
    }

    @Test
    fun aKickFliesOnBothScreensFreezesAndCostsSpeedButNoHeart() {
        val cues = mutableListOf<SoundFx.Sfx>()
        val p = party(custom = settings.copy(jetBoardingSeconds = 0f, jetSpacingMeters = 800f), cued = cues)
        val a = pilot(500f)
        val b = pilot(1400f)
        p.tick(a, b)
        repeat(6) { p.tick(pilot(500f, kick = true), b) }
        val target = p.runs.getValue(1)
        val shot = checkNotNull(target.moves.incoming)
        assertEquals(TrailThrow.BALL, shot.kind)
        assertEquals(1, cues.count { it == TrailThrow.BALL.launchSound })
        assertFalse(SoundFx.Sfx.BALL_HIT in cues)
        assertFalse(p.frame(0).shots.single().incoming)
        assertTrue(p.frame(1).shots.single().incoming)
        val frozen = p.picture
        val left = shot.leftMs
        p.advance(0, mapOf(0 to a, 1 to b))
        assertTrue(p.picture === frozen)
        assertEquals(left, shot.leftMs)
        val speed = target.race.speed
        repeat(124) { p.tick(a, b) }
        assertEquals(1, cues.count { it == SoundFx.Sfx.BALL_HIT })
        assertEquals(1, cues.count { it == SoundFx.Sfx.KICK })
        assertTrue(target.race.speed < speed)
        assertTrue(target.moves.protectedMs > 0)
        assertEquals(0, target.race.hits)
        assertEquals(1, p.runs.getValue(0).points)
        assertEquals(0, p.runs.values.sumOf { it.race.score })
    }

    @Test
    fun jumpDuckAndSideStepEachDodgeTheirOwnIncomingObject() {
        for (kind in TrailThrow.entries) {
            val p = party(custom = settings.copy(jetBoardingSeconds = 0f, jetSpacingMeters = 800f))
            val a = pilot(500f)
            val b = pilot(1400f)
            p.tick(a, b)
            val target = p.runs.getValue(1)
            val calls = mutableListOf<String>()
            p.field.banter.speak = { line, _ -> calls.add(line.name) }
            target.moves.incoming = FlightShot(0, kind, 2400, 0f)
            repeat(100) { p.tick(a, b) }
            repeat(20) { i ->
                val moving = when (kind) {
                    TrailThrow.BALL -> pilot(1400f, rise = minOf(100f, (i + 1) * 18f))
                    TrailThrow.ROCKET -> pilot(1400f, rise = -100f)
                    TrailThrow.BOMB -> pilot(1400f, lean = 70f)
                }
                p.tick(a, moving)
            }
            assertNull(target.moves.incoming)
            assertFalse("$kind", target.race.slowed)
            assertFalse(calls.any { it.startsWith("HIT_") })
            assertEquals("$kind", 1, target.points)
        }
    }

    @Test
    fun simulatedPilotsFollowTheirEnrolledSeatsWhenTheStarterStandsOnTheRight() {
        val p = party(custom = settings.copy(jetBoardingSeconds = 0f))
        val right = pilot(1350f)
        val left = pilot(570f)
        p.tick(right, left)
        assertEquals(1, p.debugSlotAt(576f))
        assertEquals(0, p.debugSlotAt(1344f))
        // A matching input must survive when one pilot pulls ahead.
        repeat(1000) {
            val a = p.runs.getValue(0)
            val b = p.runs.getValue(1)
            if (a.race.checkpoint < 8 || b.race.checkpoint < 8) {
                p.tick(pilot(1350f, lean = p.targetLean(0) * 250f), pilot(570f, lean = p.targetLean(1) * 250f))
            }
        }
        assertEquals(TrailRoad.RIGHT, p.runs.getValue(0).race.road)
        assertEquals(TrailRoad.LEFT, p.runs.getValue(1).race.road)
        assertEquals(FlightTrick.CLIMB, p.runs.getValue(0).race.trick)
        assertEquals(FlightTrick.DIVE, p.runs.getValue(1).race.trick)
    }

    @Test
    fun pickupsPlayAnAscendingSequenceAndRollLeavesTheHorizonStable() {
        val cues = mutableListOf<SoundFx.Sfx>()
        val p = party(custom = settings.copy(jetBoardingSeconds = 0f), cued = cues)
        p.tick(pilot(960f))
        val run = p.runs.getValue(0)
        repeat(160) {
            if (run.race.checkpoint == 1) p.tick(pilot(960f, lean = 78f))
        }
        val notes = listOf(SoundFx.Sfx.JET_RING_LOW, SoundFx.Sfx.JET_RING_MID, SoundFx.Sfx.JET_RING_HIGH)
        assertEquals(notes, cues.filter { it in notes })
        assertEquals(2, run.points)
        assertEquals(1, p.runs.values.sumOf { it.race.score })
        repeat(150) {
            if (run.race.checkpoint == 2) {
                val high = run.race.arrivalMs < 550f
                p.tick(pilot(960f, rise = if (high) 108f else 0f, boost = high))
            }
        }
        assertTrue(run.race.rolling)
        repeat(22) { p.tick(pilot(960f)) }
        val roll = p.frame(0)
        assertTrue(abs(roll.bank) > 2f)
        assertEquals(0f, roll.roll, .001f)
        assertTrue(roll.cameraLift > 0f && roll.cameraLift < roll.lift)
        p.tick(pilot(960f), ms = 0)
        assertTrue(roll === p.frame(0))
        repeat(35) { p.tick(pilot(960f)) }
        assertFalse(run.race.rolling)
        assertEquals(5, run.points)
        assertEquals(2, p.runs.values.sumOf { it.race.score })
        assertEquals(1, cues.count { it == SoundFx.Sfx.PERFECT })
    }

    @Test
    fun crossTrafficReachesItsMarkedLaneBeforeAnyPossibleContact() {
        val p = party(custom = settings.copy(jetBoardingSeconds = 0f))
        p.tick(pilot(960f))
        val view = p.frame(0)
        for (sector in listOf(RallySector.FROST, RallySector.FARMS, RallySector.SALVAGE)) {
            val approach = view.copy(sector = sector, gateNumber = 3, remaining = 75f, obstacle = -2.5f)
            val close = approach.copy(remaining = 11f)
            assertTrue(approach.trafficX < close.trafficX)
            assertEquals(close.obstacle, close.trafficX, 0f)
            assertEquals(approach.obstacle, approach.copy(sector = RallySector.MESA).trafficX, 0f)
        }
    }

    @Test
    fun steeringAloneCannotClearTheJumpDuckOrBreakGates() {
        val cues = mutableListOf<SoundFx.Sfx>()
        var impacts = 0
        val p = party(custom = settings.copy(jetBoardingSeconds = 0f), cued = cues,
            audio = { if (it.impactPan != null) impacts++ })
        p.tick(pilot(960f))
        val jet = p.runs.getValue(0)
        for (gate in 1..6) {
            repeat(150) {
                if (jet.race.checkpoint == gate) p.tick(pilot(960f, lean = if (gate % 2 == 1) 80f else 0f))
            }
            assertEquals(gate + 1, jet.race.checkpoint)
        }
        println("Steering only: " + p.runs.values.sumOf { it.race.score } + "/6 gates, " + jet.race.hits + " collisions")
        assertEquals(3, p.runs.values.sumOf { it.race.score })
        assertEquals(3, jet.race.hits)
        assertEquals(jet.race.hits, impacts)
        assertFalse(SoundFx.Sfx.BOMB in cues || SoundFx.Sfx.CRASH in cues)
    }

    @Test
    fun aSecondPilotsWallHitIsAudibleOnceEvenWhenHeldAgainstTheWall() {
        val cues = mutableListOf<SoundFx.Sfx>()
        var impacts = 0
        val p = party(custom = settings.copy(jetBoardingSeconds = 0f, jetSpacingMeters = 800f), cued = cues,
            audio = { if (it.impactPan != null) impacts++ })
        val first = pilot(500f)
        p.tick(first, pilot(1400f))
        repeat(70) { p.tick(first, pilot(1400f, lean = 220f)) }
        assertEquals(0, p.runs.getValue(0).race.hits)
        assertEquals(1, p.runs.getValue(1).race.hits)
        assertEquals(1, impacts)
        assertFalse(SoundFx.Sfx.BOMB in cues || SoundFx.Sfx.CRASH in cues)
    }

    @Test
    fun actionGatesRefillBoostAndRewardThePilotWithoutDoubleCountingTeamGates() {
        val p = party(custom = settings.copy(jetBoardingSeconds = 0f))
        val start = pilot(960f)
        p.tick(start)
        val run = p.runs.getValue(0)
        for (gate in 1..6) {
            val trick = run.race.trick
            assertEquals(trick, p.frame(0).trick)
            val points = run.points
            val rings = run.race.totalRings
            var ticks = 0
            while (run.race.checkpoint == gate && ++ticks < 240) {
                val ms = run.race.remaining * 3600f / run.race.speed
                val rise = when {
                    ms > 340f -> 0f
                    trick == FlightTrick.CLIMB -> minOf(110f, 340f - ms)
                    trick == FlightTrick.DIVE -> -100f
                    else -> 0f
                }
                p.tick(pilot(960f, rise = rise, kick = trick == FlightTrick.BREAK && ms < 800f,
                    boost = ms > 900f && ticks < 12, lean = if (trick == null) 80f else 0f))
            }
            assertEquals(gate + 1, run.race.checkpoint)
            assertEquals(gate, p.runs.values.sumOf { it.race.score })
            assertEquals("gate $gate", points + 2, run.points)
            assertEquals("pickup trail $gate", rings + if (trick == null) 3 else 0, run.race.totalRings)
            if (trick != null) assertEquals(1f, run.race.fuel, .001f)
        }
    }

    @Test
    fun kickTargetsTheBarrierOnceFreezesMidFlightAndLeavesTheOtherPilotAlone() {
        val cues = mutableListOf<SoundFx.Sfx>()
        val p = party(stage = TrailStage(TrailZone.JETSTREAM, 2),
            custom = settings.copy(jetBoardingSeconds = 0f), cued = cues)
        val a = pilot(500f)
        val b = pilot(1400f)
        p.tick(a, b)
        val jet = p.runs.getValue(0)
        repeat(600) { if (jet.race.checkpoint < 4) p.tick(a, b) }
        assertEquals(FlightTrick.BREAK, jet.race.trick)
        repeat(10) { p.tick(pilot(500f, kick = true), b) }
        val mid = p.frame(0)
        assertTrue(mid.breach > 0f && mid.breach < 1f)
        assertNotNull(jet.moves.held)
        assertNull(p.runs.getValue(1).moves.incoming)
        p.tick(a, b, ms = 0)
        assertTrue(mid === p.frame(0))
        repeat(170) { if (jet.race.checkpoint == 4) p.tick(pilot(500f, kick = true), b) }
        assertEquals(1, cues.count { it == SoundFx.Sfx.SMASH })
        assertEquals(1, cues.count { it == SoundFx.Sfx.KICK })
        assertEquals(1, jet.race.score)
        assertEquals(0, p.runs.getValue(1).race.score)
        assertEquals(0f, p.frame(0).breach, 0f)
    }

    @Test
    fun aConflictingThrowOpensOnlyTheCurrentBarrierAndDoesNotGiveTheBonus() {
        val race = JetstreamRace(settings.copy(jetSpeedKmh = 900f))
        race.advance(2000, race.fullLean * .8f, false)
        race.advance(1500, 0f, false)
        race.respond(jumping = false, ducking = false, kicked = false, targeted = true)
        assertTrue(race.bypassed)
        assertFalse(race.activated)
        race.advance(500, 0f, false)
        assertEquals(2, race.score)
        assertFalse(race.bypassed)
        race.advance(2000, race.fullLean * .8f, false)
        race.respond(jumping = true, ducking = false, kicked = false, targeted = false)
        race.advance(2000, 0f, false)
        assertEquals(1, race.hits)
    }

    @Test
    fun earlyJumpIsCarriedThroughTheGateButDoesNotAutoJumpTheNextOne() {
        for (tick in listOf(8L, 16L, 33L)) {
            val p = party(custom = settings.copy(jetBoardingSeconds = 0f))
            val neutral = pilot(960f)
            p.tick(neutral)
            val jet = p.runs.getValue(0)
            repeat((6000 / tick).toInt()) {
                if (jet.race.checkpoint == 1 || jet.race.arrivalMs > 900f) p.tick(neutral, ms = tick)
            }
            repeat((180 / tick).toInt()) { p.tick(pilot(960f, rise = minOf(110f, (it + 1) * tick * .85f)), ms = tick) }
            assertTrue(jet.race.activated)
            repeat((670 / tick).toInt()) { p.tick(neutral, ms = tick) }
            assertFalse(jet.moves.airborne)
            assertTrue("lift at $tick", p.frame(0).lift > 3f)
            repeat((500 / tick).toInt()) { p.tick(neutral, ms = tick) }
            assertEquals(1, jet.race.score)
            assertFalse(jet.race.activated)
            assertTrue(p.frame(0).lift < .1f)
        }
    }

    @Test
    fun shotsRespectTheWarningAndAvoidGateCrossingsEvenWhenBoostChanges() {
        val p = party(custom = settings.copy(jetBoardingSeconds = 0f))
        p.tick(pilot(500f), pilot(1400f))
        val target = p.runs.getValue(1)
        val shot = FlightShot(0, TrailThrow.ROCKET, 2400, 0f)
        target.moves.incoming = shot
        var elapsed = 0L
        while (target.moves.incoming != null && elapsed < 8000L) {
            val progress = shot.progress
            p.tick(pilot(500f), pilot(1400f, lean = 80f, boost = elapsed in 750..1900))
            assertTrue(shot.progress >= progress)
            elapsed += 20L
        }
        assertNull(target.moves.incoming)
        assertTrue(elapsed >= 2400L)
        assertTrue(target.race.sincePass in 125f..375f)
        assertTrue(target.race.slowed)
        assertEquals(0, target.race.hits)
    }

    @Test
    fun handFallbackIsEdgeTriggeredAndThrowsCanBeDisabled() {
        val a = pose(500f)
        val b = pose(1400f)
        val up = a.copy(left = a.left.copy(hand = Point(400f, 220f)))
        for (every in listOf(0, 1)) {
            val cues = mutableListOf<SoundFx.Sfx>()
            val p = party(custom = settings.copy(jetBoardingSeconds = 0f, runnerThrowEverySeconds = every), cued = cues)
            repeat(80) { p.tick(a, b) }
            repeat(450) { p.tick(up, b) }
            assertEquals(every, cues.count { it == SoundFx.Sfx.KICK })
        }
    }

    @Test
    fun cameraRejectsTrackingJitterWithoutDelayingTheJetOrDriftingOnPause() {
        for (tick in listOf(8L, 16L)) {
            val p = party(custom = settings.copy(jetBoardingSeconds = 0f))
            p.gather(mapOf(0 to pose()), tick)
            fun move(ms: Long, input: Float): RallyFrame {
                p.advance(ms, mapOf(0 to pose(leanX = input)))
                return checkNotNull(p.picture?.tiles?.single()?.flight)
            }
            // A stationary child with alternating tracking error on 31 Hz samples.
            val samples = List(128) { move(tick, if ((it * tick / 32) % 2 == 0L) 2f else -2f) }.takeLast(64)
            val cameraRange = samples.maxOf { it.cameraPosition } - samples.minOf { it.cameraPosition }
            val jetRange = samples.maxOf { it.position } - samples.minOf { it.position }
            assertTrue("camera range $cameraRange for jet range $jetRange at $tick ms", cameraRange < jetRange / 10)
            val step = move(tick, 80f)
            assertTrue(step.position > samples.last().position)
            assertEquals(step, move(0, -80f))
            val settled = move(500, 80f)
            assertEquals(.8f, settled.position, .001f)
            assertEquals(settled.position, settled.cameraPosition, .005f)
        }
    }

    @Test
    fun shouldersTrailingTheHipsDoNotSteerTheJetBackwards() {
        // The hips start a step before the shoulders. A lean by itself must still work.
        for (sampleMs in listOf(17L, 33L, 53L, 66L)) for (direction in listOf(-1f, 1f)) {
            val p = party(custom = settings.copy(jetBoardingSeconds = 0f))
            p.tick(pose())
            fun x(time: Long): Float {
                val t = (time / 450f).coerceIn(0f, 1f)
                return direction * 220f * t * t * (3f - 2f * t)
            }
            var first = 0L
            val positions = ArrayList<Float>()
            for (i in 1L..60L) {
                val time = i * 1000L / 60
                val sample = time / sampleMs * sampleMs
                val hip = x(sample)
                val lean = x(sample - 80L) - hip
                val pose = pose(960f + hip, lean).copy(sampleIntervalMs = sampleMs)
                p.tick(pose, ms = time - (i - 1L) * 1000L / 60)
                val frame = p.frame(0)
                positions += frame.jetX * direction
                if (first == 0L && positions.last() > .10f) first = time
            }
            println("Flight step sample=${sampleMs}ms direction=$direction first=${first}ms min=${positions.min()}")
            assertTrue("sample $sampleMs, reverse ${positions.min()}, first $first", positions.min() >= -.01f)
            assertTrue("sample $sampleMs, first $first", first in 1L..180L)
            assertTrue("sample $sampleMs, step ${positions.last()}", positions.last() > 1f)
        }
    }

    @Test
    fun intentionalLeanStillSteersAndReturningFromAStepDoesNotKickOutward() {
        val p = party(custom = settings.copy(jetBoardingSeconds = 0f))
        p.tick(pose())
        repeat(32) { p.tick(pose(1160f)) }
        val start = p.frame(0).jetX
        repeat(8) { i ->
            // On the way back the shoulders are still farther out than the hips.
            p.tick(pose(1160f - (i + 1) * 25f, minOf(i + 1, 2) * 25f), ms = 50)
            assertTrue(p.frame(0).jetX <= start + .01f)
        }
        repeat(12) { p.tick(pose(leanX = -70f)) }
        assertTrue(p.frame(0).jetX < -1f)
        val leanOnly = party(custom = settings.copy(jetBoardingSeconds = 0f, jetStepAssistPercent = 0f))
        leanOnly.tick(pose())
        repeat(6) { leanOnly.tick(pose(1170f)) }
        assertEquals(0f, leanOnly.frame(0).position, 0f)
    }

    @Test
    fun projectedJetDoesNotBounceBetweenNineteenHzSamples() {
        // Reproduce a slow sideways lean on a 60 Hz TV and a 120 Hz panel.
        // Check the actual camera-relative jet position, not only the camera filter.
        for (hz in listOf(60, 120)) {
            val p = party(custom = settings.copy(jetBoardingSeconds = 0f))
            p.tick(pose())
            var last = 0L
            var sample = -1L
            var input = 0f
            val xs = ArrayList<Float>()
            for (i in 1..hz) {
                val now = i * 1000L / hz
                if (now / 53L != sample) {
                    sample = now / 53L
                    input = minOf(70f, sample * 5f)
                }
                p.tick(pose(leanX = input).copy(sampleIntervalMs = 53L), ms = now - last)
                xs += p.frame(0).jetX
                last = now
            }
            val backtrack = xs.zipWithNext { a, b -> (a - b).coerceAtLeast(0f) }.sum()
            val peak = xs.max()
            assertTrue("$hz Hz peak $peak, backtrack $backtrack", backtrack < .02f)
            assertTrue("Must start responding on the first sample", xs[hz / 16] > 0f)
            assertEquals(2.45f * .7f, xs.last(), .04f)
        }
    }

    @Test
    fun oldAndNewWingspansAreMeasuredFromTheActualMesh() {
        val p = party(custom = settings.copy(jetBoardingSeconds = 0f))
        p.tick(pose())
        val frame = p.frame(0)
        val mesh = ByteBuffer.wrap(File("src/main/assets/jetstream/interceptor.mesh").readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        fun projectedWidth(scale: Float): Float {
            var min = 1f
            var max = 0f
            for (offset in 0 until mesh.limit() step 20) {
                val z = 13f + mesh.getFloat(offset + 8) * scale
                val u = .5f + flightLens(frame.thrust) * mesh.getFloat(offset) * scale / (2f * z)
                min = minOf(min, u)
                max = maxOf(max, u)
            }
            return max - min
        }
        assertTrue(projectedWidth(1f) in 0.26f..0.27f)
        assertTrue(projectedWidth(frame.jetScale) in 0.18f..0.20f)
        assertTrue(projectedWidth(frame.jetScale) < projectedWidth(1f) * .75f)
    }

    @Test
    fun pitchAndWingTrailsFreezeAndMissingHipsCannotSnapThePilotToTheOtherSide() {
        val p = party(custom = settings.copy(jetBoardingSeconds = 0f))
        p.tick(pilot(960f))
        repeat(16) { p.tick(pilot(960f, lean = 60f)) }
        val before = p.frame(0)
        val snapshot = before.wake.copyOf()
        repeat(3) { p.tick(pilot(600f).copy(measuredHip = false, measuredTorso = false)) }
        assertEquals(before.position, p.frame(0).position, .001f)
        repeat(6) { p.tick(pilot(960f, rise = (it + 1) * 18f)) }
        val up = p.frame(0)
        assertTrue(up.pitch > 0f && up.lift > 0f)
        assertTrue(snapshot.contentEquals(before.wake))
        assertTrue(up.wake.size == 4 * FlightWake.POINTS)
        assertEquals(up.distance, up.wake[2], .001f)
        p.tick(pilot(960f), ms = 0)
        assertTrue(up === p.frame(0))
        repeat(21) { p.tick(pilot(960f)) }
        assertTrue(p.frame(0).pitch < 0f)
    }

    @Test
    fun smoothingDoesNotChangeSteeringOrOutcomesAndKeepsTheJetInView() {
        val direct = settings.copy(jetBoardingSeconds = 0f, jetSteerSpeed = 6f, jetCameraSmoothingMs = 0f)
        val a = party(custom = direct)
        val b = party(custom = direct.copy(jetCameraSmoothingMs = 80f))
        for (p in listOf(a, b)) p.gather(mapOf(0 to pose()), 16L)
        repeat(400) { i ->
            val poses = mapOf(0 to pose(leanX = if (i % 80 < 40) 90f else -90f, armsOut = i % 100 < 50))
            a.advance(16L, poses)
            b.advance(16L, poses)
            val raw = checkNotNull(a.picture?.tiles?.single()?.flight)
            val smooth = checkNotNull(b.picture?.tiles?.single()?.flight)
            assertEquals(raw.position, raw.cameraPosition, 0f)
            assertEquals(raw.position, smooth.position, 0f)
            assertEquals(raw.remaining, smooth.remaining, 0f)
            assertTrue(abs(smooth.cameraPosition - smooth.position) <= .451f)
            assertEquals(a.runs.values.sumOf { it.race.score }, b.runs.values.sumOf { it.race.score })
            assertEquals(a.runs.getValue(0).race.hits, b.runs.getValue(0).race.hits)
        }
    }

    @Test
    fun sixEnvironmentsHaveIndependentTerrainAndThirtySixDistinctObstacleMeshes() {
        val stages = (1..3).map { TrailStage(TrailZone.JETSTREAM, it) }
        val sectors = stages.flatMap { listOf(it.flightSector(false), it.flightSector(true)) }
        assertEquals(6, sectors.distinct().size)
        assertEquals(RallySector.entries.toSet(), sectors.toSet())
        val terrain = mutableSetOf<Int>()
        val hazards = mutableSetOf<Int>()
        for (sector in sectors) {
            val root = File("src/main/assets/jetstream")
            assertTrue(terrain.add(root.resolve("${sector.asset}.mesh").readBytes().contentHashCode()))
            val bytes = root.resolve("${sector.asset}_hazards.mesh").readBytes()
            val mesh = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val counts = List(6) { mesh.int }
            assertEquals(mesh.remaining(), counts.sum() * 12)
            for ((index, vertices) in counts.withIndex()) {
                assertTrue(vertices > 0 && vertices % 3 == 0)
                val first = mesh.position()
                var min = Int.MAX_VALUE
                var max = Int.MIN_VALUE
                repeat(vertices) {
                    val x = mesh.short.toInt()
                    val y = mesh.short.toInt()
                    mesh.short
                    if (index == 4) assertTrue("Low barrier in $sector", y <= 3.6f * 128)
                    if (index == 5) assertTrue("Hanging barrier in $sector", y >= 2.04f * 128)
                    val flags = mesh.get().toInt()
                    if (flags and 2 != 0) {
                        // Rotating fins must remain inside the collision cylinder at every angle.
                        val h = y - 5 * 128
                        assertTrue("Rotor clips a safe gate in $sector", x*x + h*h <= 640*640)
                    }
                    min = minOf(min, x)
                    max = maxOf(max, x)
                    mesh.position(mesh.position() + 5)
                }
                assertTrue("$sector obstacle spans $min to $max", min in -640..-490 && max in 490..640)
                assertTrue("Repeated model in $sector", hazards.add(bytes.copyOfRange(first, mesh.position()).contentHashCode()))
            }
        }
        assertEquals(36, hazards.size)
    }

    @Test
    fun slalomAlternatesWideOpeningsAndStationBeamsOnlyAffectFuel() {
        val p = party(stage = TrailStage(TrailZone.JETSTREAM, 2), custom = settings.copy(jetBoardingSeconds = 0f))
        val neutral = pilot(960f)
        p.tick(neutral)
        val jet = p.runs.getValue(0)
        for (gate in 1..8) {
            val side = if ((gate - 1) % 4 < 2) 1f else -1f
            if (jet.race.entry == null) assertTrue(jet.race.obstacle * side > 0)
            val lean = if (gate % 2 == 1) -side * 78f else 0f
            repeat(150) {
                if (jet.race.checkpoint == gate) {
                    val move = jet.race.trick.takeIf { jet.race.arrivalMs < 500f }
                    val rise = when (move) {
                        FlightTrick.CLIMB -> 100f
                        FlightTrick.DIVE -> -100f
                        else -> 0f
                    }
                    p.tick(pilot(960f, lean = lean, rise = rise, kick = move == FlightTrick.BREAK))
                }
            }
            assertEquals(gate, jet.race.score)
            assertEquals(0, jet.race.hits)
        }
        for (cost in listOf(0f, 25f, 100f)) {
            val relay = party(stage = TrailStage(TrailZone.JETSTREAM, 3),
                custom = settings.copy(jetBoardingSeconds = 0f, jetRelayCostPercent = cost))
            relay.tick(neutral)
            val pilot = relay.runs.getValue(0)
            repeat(230) {
                relay.tick(if (pilot.race.checkpoint == 1) pose(960f, 82f) else neutral)
            }
            assertEquals(2, relay.runs.values.sumOf { it.race.score })
            assertEquals(0, pilot.race.hits)
            assertEquals(1f - cost / 100f, pilot.race.fuel, .001f)
        }
    }

    @Test
    fun allFoliageLayersHaveTexturesAndCompleteAtlasCoordinatesAcrossTheLoopSeam() {
        val layers = RallySector.entries.mapNotNull { it.vegetation }.toSet()
        assertEquals(setOf("riverbank", "orchard", "corals"), layers)
        for (name in RallySector.entries.map { it.asset } + layers) {
            val cutout = name in layers
            if (cutout) {
                val atlas = File("src/main/assets/jetstream/$name.webp").inputStream().use { it.readNBytes(21) }
                assertEquals("WEBPVP8X", atlas.copyOfRange(8, 16).decodeToString())
                assertTrue("$name needs an alpha channel", atlas[20].toInt() and 16 != 0)
            }
            val mesh = ByteBuffer.wrap(File("src/main/assets/jetstream/$name.mesh").readBytes()).order(ByteOrder.LITTLE_ENDIAN)
            val sections = List(26) { mesh.int }
            assertEquals(sections.take(10), sections.drop(16))
            assertEquals(sections.sum() * 8, mesh.remaining())
            val first = mesh.position()
            val corners = mutableSetOf<Int>()
            for (i in first until mesh.limit() step 8) {
                if ((mesh.get(i + 6).toInt() == 5) != cutout) {
                    throw AssertionError("Wrong material in $name at byte $i")
                }
                if (cutout) corners += mesh.get(i + 7).toInt()
            }
            if (cutout) {
                val start = if (name == "riverbank") 0 else 4
                assertEquals(name, (start..19).toSet(), corners)
            }
        }
    }

    @Test
    fun runwaysKeepTheirLaunchPadsWithoutLightHoopsAcrossTheFlightLine() {
        for (act in 1..TrailStage.ACTS) {
            val p = party(stage = TrailStage(TrailZone.JETSTREAM, act))
            repeat(12) {
                p.tick(pilot(960f), ms = 270)
                val meshes = checkNotNull(p.picture?.tiles?.single()?.frame).meshes
                assertTrue("act $act missing launch pad", "pad" in meshes)
                assertFalse("act $act has a runway hoop", meshes.any { it == "arch" || it == "z8b" || it == "z8d" })
            }
        }
    }

    @Test
    fun boardingRunsCharacterLeapsIntoJetAndHandsOffToCanyonFlight() {
        val cued = mutableListOf<SoundFx.Sfx>()
        val p = party(cued = cued)
        val p0 = pose()
        assertTrue(p.gather(mapOf(0 to p0), 16L))
        assertTrue(p.isBoarding)

        // Phase 1: sprinting down the runway toward the parked jet.
        repeat(40) { p.advance(16L, mapOf(0 to p0)) }
        assertTrue(p.isBoarding)
        val sprintTile = checkNotNull(p.picture?.tiles?.single())
        val sprintFrame = checkNotNull(sprintTile.frame)
        assertNull(sprintTile.flight)
        assertTrue("Jet mesh should be on runway", "jet_dash" in sprintFrame.meshes)
        assertEquals(listOf("dash"), sprintFrame.runners.map { it.mesh })

        // Pause freezes boarding cleanly.
        val frozenAt = p.boardingElapsedMs
        p.advance(0L, mapOf(0 to p0))
        assertEquals(frozenAt, p.boardingElapsedMs)

        // Phase 2: leaping in spin-ball arc into the cockpit.
        while (p.boardingProgress < 0.60f) p.advance(20L, mapOf(0 to p0))
        val leapFrame = checkNotNull(p.picture?.tiles?.single()?.frame)
        assertEquals(listOf("dash_ball"), leapFrame.runners.map { it.mesh })

        // Phase 3: seated inside jet, afterburners ignite and rocket upward.
        while (p.boardingProgress < 0.85f) p.advance(20L, mapOf(0 to p0))
        val liftoffFrame = checkNotNull(p.picture?.tiles?.single()?.frame)
        assertTrue("Runner should be inside cockpit during liftoff", liftoffFrame.runners.isEmpty())
        assertTrue(SoundFx.Sfx.JET_START in cued)
        assertTrue(SoundFx.Sfx.JET_LAUNCH in cued)

        // Handoff to live 3D canyon flight.
        while (p.isBoarding) p.advance(20L, mapOf(0 to p0))
        p.advance(20L, mapOf(0 to p0))
        val flightTile = checkNotNull(p.picture?.tiles?.single())
        assertNull(flightTile.frame)
        val flight = checkNotNull(flightTile.flight)
        assertEquals(RallySector.MESA, flight.sector)
        assertTrue("Takeoff flash fades after launch", flight.flash > 0f)
    }

    @Test
    fun multiplayerSplitScreenAndLateJoinKeepTheFinishAndSwitchSectorAtCheckpoint() {
        val p = party(custom = settings.copy(jetBoardingSeconds = 0f, runnerZoneMinutes = 1))
        val p0 = pose(cx = 640f)
        val p1 = pose(cx = 1280f)
        assertTrue(p.gather(mapOf(0 to p0, 1 to p1), 16L))
        assertFalse(p.isBoarding)

        repeat(20) { p.advance(20L, mapOf(0 to p0, 1 to p1)) }
        assertEquals(2, p.picture?.tiles?.size)
        val firstAccent = p.runs.getValue(0).accent
        val secondAccent = p.runs.getValue(1).accent
        assertTrue("Players fly distinct character colours", firstAccent != secondAccent)

        // Step sideways steers the plane even without leaning.
        p.advance(200L, mapOf(0 to pose(cx = 790f), 1 to p1))
        assertTrue("Side step should steer right", p.runs.getValue(0).race.position > 0.1f)

        // Advance past midpoint checkpoint (10 s for runnerZoneMinutes = 1 -> 20 s act).
        var elapsed = 0L
        while (!p.checkpointPassed && elapsed < 15_000L) {
            p.advance(100L, mapOf(0 to p0, 1 to p1))
            elapsed += 100L
        }
        assertTrue("Midpoint checkpoint should trigger", p.checkpointPassed)
        assertEquals(RallySector.JUNGLE, p.picture?.tiles?.first()?.flight?.sector)

        // Late-joining 3rd player slides in mid-flight without moving the finish.
        val finish = p.field.course.finish
        val p2 = pose(cx = 960f)
        assertTrue(p.gather(mapOf(0 to p0, 1 to p1, 2 to p2), 16L))
        p.advance(50L, mapOf(0 to p0, 1 to p1, 2 to p2))
        assertEquals(3, p.runs.size)
        assertEquals(finish, p.field.course.finish, 0f)
    }

    @Test
    fun checkpointStartSkipsBoardingAndEntersSecondSectorDirectly() {
        val p = party(stage = TrailStage(TrailZone.JETSTREAM, 2), checkpoint = true)
        assertFalse(p.isBoarding)
        assertTrue(p.checkpointPassed)
        val p0 = pose()
        assertTrue(p.gather(mapOf(0 to p0), 16L))
        p.advance(16L, mapOf(0 to p0))
        val flight = checkNotNull(p.picture?.tiles?.single()?.flight)
        assertEquals(RallySector.FARMS, flight.sector)
    }

    @Test
    fun flightAndGroundWorldsResumeIndependently() {
        val progress = GameProgressRepository()
        assertEquals(TrailStage.FIRST_FLIGHT, progress.worldStart(TrailZone.JETSTREAM).stage)
        assertEquals(1, progress.worldStart(TrailZone.SKY_SANCTUARY).stage.act)
        val ground = TrailStart(TrailStage.FIRST, checkpoint = true, done = 22)
        progress.saveTrailStart(ground)
        progress.finishTrailStage(TrailStage.FIRST_FLIGHT, 3)
        val next = TrailStage(TrailZone.JETSTREAM, 2)
        assertEquals(next, progress.worldStart(TrailZone.JETSTREAM).stage)
        assertEquals(ground, progress.worldStart(ground.stage.zone))
        assertEquals(0, progress.trailStars(TrailStage.FIRST))
    }
}
