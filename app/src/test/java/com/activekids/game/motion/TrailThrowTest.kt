package com.activekids.game.motion

import com.activekids.game.GameKind
import com.activekids.game.effectiveFor
import com.activekids.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

/** Friends who kick balls, rockets and bombs at each other. */
class TrailThrowTest {
    private val base = AppSettings(runnerOpeningThrows = 0, runnerRaceSize = 1).effectiveFor(GameKind.TRAIL_DASH)
    private val clearRoad = base.copy(runnerRaceSize = 2, mechanics = base.mechanics.copy(runnerObstaclePercent = 0))
    private val torso = 220f

    private fun TrailFrame.launchCount() = (actions.indices step TrailEffects.FLOATS).count {
        actions[it + 4] == TrailEffects.Kind.LAUNCHED.ordinal.toFloat()
    }

    /** [up] and [down] move the whole body, [foot] lifts one foot, all in torso heights. */
    private fun pose(slot: Int, lane: Float = 0f, up: Float = 0f, down: Float = 0f, foot: Float = 0f): MotionPose {
        val x = 400f + 400f * slot + lane * torso * 0.8f
        val y = 700f + (down - up) * torso
        fun leg(side: Float, lift: Float) = Leg(
            Point(x + side * 40f, y), Point(x + side * 45f, 700f + (0.75f - up - lift * 0.5f + down * 0.5f) * torso), Point(x + side * 50f, 700f + (1.4f - up - lift) * torso),
        )
        return MotionPose(
            left = Arm(Point(x - 60f, y - torso), Point(x - 80f, y - 40f)), right = Arm(Point(x + 60f, y - torso), Point(x + 80f, y - 40f)),
            hipCenter = Point(x, y), torsoHeight = torso, leftLeg = leg(-1f, 0f), rightLeg = leg(1f, foot),
        )
    }

    private inner class Match(stage: TrailStage = TrailStage.FIRST, val settings: AppSettings = base, checkpoint: Boolean = false, seed: Int = 5) {
        val actMs = TrailStage.actSeconds(settings) * 1000L
        val heard = mutableListOf<com.activekids.audio.SoundFx.Sfx>()
        val party = TrailParty(TrailRound(settings, stage, actMs, if (checkpoint) actMs / 2 else 0L, seed, TrailDashAssets.load(null), Random(seed)) { heard += it }, TrailCharacter.DASH)
        val events = ArrayList<TrailEvent>()

        fun step(vararg poses: MotionPose) {
            val seen = poses.withIndex().associate { it.index to it.value }
            if (party.gather(seen, 16L)) party.advance(16L, seen)
            for (run in party.runs.values) events += run.trail.events
        }
        fun play(ms: Long, players: Int = 2) = repeat((ms / 16L).toInt()) { step(*Array(players) { pose(it) }) }
        fun run(slot: Int) = party.runs.getValue(slot)
        fun runner(slot: Int) = run(slot).runner
        fun count(type: TrailEventType, slot: Int) = events.count { it.type == type && it.slot == slot }

        /** Brings [front] ahead of the others. */
        fun lead(front: Int, players: Int = 2) {
            runner(front).heldPowerUp = TrailPowerUp.TURBO_BOOST
            run(front).trail.triggerPowerUp(front)
            play(3_200L, players)
        }

        fun kick(slot: Int, kind: TrailThrow, players: Int = 2) {
            runner(slot).heldThrow = kind
            repeat(12) { step(*Array(players) { pose(it, foot = if (it == slot) 0.8f else 0f) }) }
            play(100L, players)
        }

        /** Nothing but the throw may hit or save the runner. */
        fun calm(slot: Int) {
            runner(slot).invulnerableMs = 0L
            runner(slot).shieldActive = false
            runner(slot).turboSmashMs = 0L
        }
    }

    @Test
    fun eachPhysicalLaneSelectsOnlyItsOwnPrizeWithTheSameFullStep() {
        val spec = com.activekids.settings.SettingSpecs.trailDash.single { it.key == "runnerLanes" }
        assertEquals(5, base.mechanics.runnerLanes)
        assertEquals(5f, spec.snap(4f), 0f)
        for (count in listOf(3, 5)) {
            val settings = spec.write(base, count.toFloat())
            val lanes = TrailLane.course(count)
            assertEquals(count, settings.mechanics.runnerLanes)
            for (lane in lanes) {
                val match = Match(settings = settings)
                match.play(96L)
                val trail = match.run(0).trail
                val boxes = trail.trackItems.filter { it.kind == TrailTrackItemKind.THROW }
                val row = boxes.filter { it.arrivesAtMs == boxes.first().arrivesAtMs }
                assertEquals(lanes, row.map { it.lane })
                val target = row.single { it.lane == lane }
                val step = lane.offset * settings.runnerStepPercent / (80f * (count / 2))
                repeat(200) {
                    if (trail.courseMs < target.arrivesAtMs) match.step(pose(0, lane = step), pose(1))
                }
                assertEquals("$count $lane", lane, match.runner(0).lane)
                assertEquals(lane.offset.toFloat(), match.runner(0).visualLaneOffset, .015f)
                val picked = match.events.single { it.type == TrailEventType.THROW_PICKUP && it.slot == 0 }
                assertEquals(lane, picked.lane)
                assertEquals(target.throwable, picked.throwable)
            }
        }
    }

    @Test
    fun fiveMysteryBoxesPerRowGiveOneRealWeaponWithoutDiscardingTheOldOne() {
        val m = Match(settings = base.copy(runnerOpeningThrows = 12))
        m.play(96L)
        val me = m.runner(0)
        val old = me.heldThrow
        val row = m.run(0).trail.trackItems.filter { it.kind == TrailTrackItemKind.THROW }
        val first = row.filter { it.arrivesAtMs == row.first().arrivesAtMs }
        assertEquals(TrailLane.entries.toSet(), first.map { it.lane }.toSet())
        assertEquals(TrailThrow.entries.toSet(), first.map { it.throwable }.toSet())
        val selected = first.single { it.lane == TrailLane.CENTER }
        repeat(200) {
            if (m.run(0).trail.courseMs < selected.arrivesAtMs) m.step(pose(0), pose(1))
        }
        assertEquals(1, m.count(TrailEventType.THROW_PICKUP, 0))
        assertEquals(12, me.reserve)
        assertEquals(selected.throwable, me.heldThrow)
        me.spendThrow()
        assertEquals(old, me.heldThrow)
        assertEquals(11, me.reserve)
        m.play(18_000L)
        assertTrue(m.count(TrailEventType.THROW_PICKUP, 0) >= 3)
    }

    @Test
    fun thingsToKickLieOnTheRoadOnlyForFriendsAndOnlyIfWanted() {
        fun kinds(players: Int, settings: AppSettings = base, seed: Int = 5): Set<TrailThrow> {
            val match = Match(settings = settings, seed = seed)
            val seen = HashSet<TrailThrow>()
            repeat(5_000) {
                match.play(16L, players)
                for (run in match.party.runs.values) for (item in run.trail.trackItems) if (item.kind == TrailTrackItemKind.THROW) seen += checkNotNull(item.throwable)
            }
            return seen
        }
        assertEquals(TrailThrow.entries.toSet(), kinds(2))
        assertEquals(emptySet<TrailThrow>(), kinds(1))
        assertEquals(emptySet<TrailThrow>(), kinds(2, base.copy(runnerThrowEverySeconds = 0)))
    }

    @Test
    fun everyWeaponSkimsTheRoadFromTheKickInBothViews() {
        for (kind in TrailThrow.entries) for (from in listOf(0, 1)) {
            val m = Match()
            m.play(250)
            m.lead(1)
            val source = m.run(from)
            val target = m.run(1 - from)
            val shot = target.trail.receive(kind, from, source.trail.course, 0f)
            var samples = 0
            repeat(240) {
                if (shot in target.trail.incoming) {
                    val model = target.show(shot)
                    for (item in target.thrown(source) + model) {
                        assertTrue("$kind $from at ${shot.ageMs} ms above the road: ${item.height}",
                            item.height in 0f..(.56f * item.size))
                        if (kind == TrailThrow.BOMB) assertTrue(item.height < .03f)
                    }
                    if (samples == 0) {
                        assertEquals(source.distance, model.at, .01f)
                        assertTrue("Clear the kicking foot", abs(model.side) in .2f..TrailWorld.LANE / 2)
                    }
                    samples++
                    m.step(pose(0), pose(1))
                }
            }
            assertTrue(samples > 20)
        }
    }

    @Test
    fun firstBodyInTheFiringLaneStopsBombsAndRockets() {
        for (count in listOf(3, 5)) for (kind in listOf(TrailThrow.BOMB, TrailThrow.ROCKET)) {
            val match = Match(settings = base.copy(runnerApproachSeconds = 6f,
                mechanics = base.mechanics.copy(runnerLanes = count, runnerBombRadius = 0f)))
            match.play(300, 4)
            // One runner just ahead in the next lane, two lined up in front.
            fun tick(kick: Boolean = false) {
                match.step(pose(0, foot = if (kick) .8f else 0f), pose(1), pose(2), pose(3, lane = 1f))
            }
            repeat(45) { i ->
                for (slot in 1..3) if (i == (slot - 1) * 16) {
                    match.runner(slot).heldPowerUp = TrailPowerUp.TURBO_BOOST
                    match.run(slot).trail.triggerPowerUp(slot)
                    match.calm(slot)
                }
                tick()
            }
            val front = match.run(2)
            val me = match.run(0)
            assertTrue(match.run(3).distance in me.distance..front.distance)
            assertTrue(front.distance < match.run(1).distance)
            assertSame(front, match.party.straightAhead(me, match.party.race.places))
            match.runner(0).heldThrow = kind
            repeat(12) { if (front.trail.incoming.isEmpty()) tick(true) }
            val shot = front.trail.incoming.single()
            val path = checkNotNull(shot.direct)
            val start = path.at
            match.party.advance(0, mapOf(0 to pose(0)))
            assertEquals(start, path.at, 0.0)
            var frames = 0
            while (shot in front.trail.incoming && frames < 120) {
                val model = front.show(shot)
                assertTrue("Overshot the first body", model.at <= front.distance)
                assertTrue("Overhead $kind at ${model.height}", model.height in 0f..1.3f)
                assertTrue("The shot must stay in the firing lane", abs(model.side) <= TrailSection.LANE_LINE)
                assertTrue(model.height <= .55f * model.size)
                frames++
                tick()
            }
            assertTrue(frames in 1 until 120)
            assertEquals(TrailAttack.Result.HIT, shot.result)
            assertSame(front, shot.trace?.target)
            assertTrue(path.at in front.previousCourse..front.trail.course)
            assertTrue(front.runner.knockedMs > 0L)
            for (other in listOf(0, 1, 3)) assertEquals(0, match.count(TrailEventType.KNOCKED, other))
            repeat(20) { tick() }
            val frame = checkNotNull(me.frame)
            assertTrue("$kind should lift the victim where the thrower sees it", frame.runners.any {
                it.character == front.character.ordinal && it.highlighted && it.place[1] > 1f && it.place[7] < 0f
            })
            assertEquals(1, frame.launchCount())
            // The target started with turbo. After the apex it must lose
            // ground even to the unboosted pursuer.
            repeat(30) { tick() }
            assertTrue("$kind on $count lanes", front.trail.courseRate < me.trail.courseRate)
            repeat(40) { tick() }
            assertEquals(0, checkNotNull(me.frame).launchCount())
        }
    }

    @Test
    fun aFasterThirdRunnerDetonatesTheBombOnceBeforeTheIntendedTarget() {
        val m = Match()
        m.play(500,3)
        m.kick(0,TrailThrow.BOMB,3)
        val shot = m.run(1).trail.incoming.single()
        m.runner(2).heldPowerUp = TrailPowerUp.TURBO_BOOST
        m.run(2).trail.triggerPowerUp(2)
        repeat(270) {
            for (slot in 0..2) m.calm(slot)
            m.step(pose(0),pose(1),pose(2))
        }
        assertEquals(1,m.count(TrailEventType.KNOCKED,2))
        assertEquals(0,m.count(TrailEventType.KNOCKED,1))
        assertEquals(0,m.count(TrailEventType.KNOCKED,0))
        assertEquals(1,m.count(TrailEventType.FRIEND_HIT,0))
        assertTrue(m.run(1).trail.incoming.isEmpty())
        assertEquals(TrailAttack.Result.HIT, shot.trace?.result)
        assertEquals(2, shot.trace?.target?.slot)
    }

    @Test
    fun oneBombLaunchesNearbyComputersAndTheyReallyLoseGround() {
        val s = base.copy(runnerRaceSize = 12, runnerComputerSkill = 0, runnerComputerPacePercent = 97,
            runnerSpeedGainPercent = 0, runnerApproachSeconds = 6f, runnerThrowSeconds = 1.6f,
            runnerThrowEverySeconds = 40, runnerZoneMinutes = 6)
        val m = Match(TrailStage(TrailZone.WORLD_TOUR, 1), s, seed = 17)
        m.play(440L, 1)
        m.kick(0, TrailThrow.BOMB, 1)
        val shot = checkNotNull(m.run(0).attacks?.current)
        repeat(240) {
            m.step(pose(0))
            if (shot.result != TrailAttack.Result.HIT) return@repeat
            val victims = (listOf(shot.target) + shot.alsoHit).map { it as TrailRun }
            assertTrue(victims.size > 1)
            assertTrue(victims.all { it.computer != null && it.runner.knockedMs > 0 })
            assertTrue(victims.distinct().size == victims.size)
            assertEquals(1, m.count(TrailEventType.FRIEND_HIT, 0))
            assertEquals(1, m.heard.count { it == com.activekids.audio.SoundFx.Sfx.TRAIL_BOMB })
            val before = victims.map { it.distance - m.run(0).distance }
            val snapshot = victims.map { it.blastProgress }
            m.party.advance(0, mapOf(0 to pose(0)))
            assertEquals(snapshot, victims.map { it.blastProgress })
            m.play(480L, 1)
            val screen = checkNotNull(m.run(0).frame)
            assertEquals(victims.size, screen.launchCount())
            val bodies = screen.runners
            for (victim in victims) {
                assertTrue(victim.trail.courseRate < m.run(0).trail.courseRate)
                assertTrue("The airborne bot must be visible", bodies.any {
                    it.character == victim.character.ordinal && it.place[1] > 1f && it.highlighted
                })
            }
            m.play(800L, 1)
            victims.forEachIndexed { i, v ->
                assertEquals(0L, v.runner.knockedMs)
                assertTrue(v.distance - m.run(0).distance < before[i] - TrailWorld.LANE)
            }
            return
        }
        fail("No robot took the blast")
    }

    @Test
    fun aBlastHonoursShieldsTheLauncherAndZeroRadius() {
        fun strike(radius: Float, shield: Boolean): Match {
            val s = base.copy(runnerSpeedGainPercent = 0, runnerApproachSeconds = 6f,
                runnerThrowSeconds = 1.6f, mechanics = base.mechanics.copy(runnerBombRadius = radius))
            val m = Match(settings = s)
            m.play(400, 3)
            m.kick(0, TrailThrow.BOMB, 3)
            m.runner(2).shieldActive = shield
            repeat(160) {
                m.step(pose(0),pose(1),pose(2))
                if (m.runner(1).knockedMs > 0L) return m
            }
            error("No detonation")
        }
        val group = strike(4.5f, false)
        assertTrue(group.runner(2).knockedMs > 0L)
        assertEquals(0L, group.runner(0).knockedMs)
        val defended = strike(4.5f, true)
        assertEquals(0L, defended.runner(2).knockedMs)
        assertFalse(defended.runner(2).shieldActive)
        assertEquals(0L, strike(0f, false).runner(2).knockedMs)
        assertEquals(0f, TrailMotion.blastForce(4.5f, 3f, 0f, 4f), 0f)
        assertTrue(TrailMotion.blastForce(4.5f, 0f, 0f, 2f) > TrailMotion.blastForce(4.5f, 0f, 0f, 4f))
    }

    @Test
    fun aShotReportDistinguishesShieldAndDodgeFromImpact() {
        for (expected in TrailAttack.Result.entries) {
            val m = Match()
            m.play(500)
            m.kick(0,TrailThrow.BALL)
            val shot = checkNotNull(m.run(0).attacks?.current)
            assertNull(shot.result)
            assertEquals(1, m.heard.count { it == TrailThrow.BALL.launchSound })
            val outcomes = TrailAttack.Result.entries.map { TrailThrow.BALL.impactSound(it) }
            assertFalse(m.heard.any { it in outcomes })
            val incoming = m.run(1).trail.incoming.single()
            while (incoming in m.run(1).trail.incoming) {
                m.calm(1)
                m.runner(1).shieldActive = expected == TrailAttack.Result.SHIELD
                val jump = expected == TrailAttack.Result.EVADED && incoming.arrivesAtMs - m.run(1).trail.courseMs < 300
                m.step(pose(0),pose(1,up=if (jump) .5f else 0f))
            }
            assertEquals(expected,shot.result)
            assertEquals(listOf(TrailThrow.BALL.impactSound(expected)), m.heard.filter { it in outcomes })
            val age = shot.shownMs
            m.run(0).attacks?.advance(0,m.party.runs.values)
            assertEquals(age,shot.shownMs)
            m.play(2500)
            assertNull(m.run(0).attacks?.current)
        }
    }

    @Test
    fun enteringAForkRestocksWithoutAnEndlessRefillInsideIt() {
        val m = Match(settings = base.copy(runnerOpeningThrows = 12, runnerThrowEverySeconds = 40))
        m.play(200)
        val runner = m.runner(0)
        repeat(6) { runner.spendThrow() }
        val firstFork = checkNotNull(m.party.round.plan(false).after(0f) { it.splits })
        repeat(1800) {
            m.step(pose(0), pose(1))
            if (m.run(0).distance >= firstFork.start) {
                assertEquals(11, runner.reserve)
                runner.spendThrow()
                m.step(pose(0), pose(1))
                assertEquals(10, runner.reserve)
                return
            }
        }
        fail("The opening fork was never reached")
    }

    @Test
    fun openingAmmunitionNeedsANewKickForEachThrow() {
        val m = Match(settings = base.copy(runnerOpeningThrows = 6, mechanics = base.mechanics.copy(runnerBoxSeconds = 0f)))
        m.play(180)
        assertEquals(5,m.runner(0).reserve)
        repeat(3) { index ->
            repeat(10) { m.step(pose(0,foot=.8f),pose(1)) }
            m.play(550)
            assertEquals(index + 1,m.count(TrailEventType.THROWN,0))
            assertEquals(4-index,m.runner(0).reserve)
        }
        m.play(300)
        assertEquals(2,m.runner(0).reserve)
    }

    @Test
    fun aKickKnocksTheFriendAheadDownWithoutTakingAHeart() {
        for (kind in TrailThrow.entries) {
            // Isolate a single throw. No new box should refill the empty hand in this test.
            val match = Match(settings = base.copy(mechanics = base.mechanics.copy(runnerBoxSeconds = 0f)))
            match.play(2_000L)
            match.lead(1)
            match.kick(0, kind)
            assertNull(match.runner(0).heldThrow)
            val thrown = match.run(1).trail.incoming.single()
            assertEquals(kind, thrown.kind)
            assertEquals(0, thrown.by)
            assertEquals("Not at the one who kicked", emptyList<TrailIncoming>(), match.run(0).trail.incoming)

            val gap = match.run(1).distance - match.run(0).distance
            val points = match.runner(0).bonusPoints
            var hearts = 0
            var fell = false
            for (i in 0 until 400) {
                if (!fell) match.calm(1)
                hearts = match.runner(1).collisions
                match.play(16L)
                if (match.count(TrailEventType.KNOCKED, 1) == 1) { fell = true; break }
            }
            assertTrue("$kind never hit", fell)
            assertEquals("A friend takes no heart", hearts, match.runner(1).collisions)
            assertEquals(1, match.count(TrailEventType.FRIEND_HIT, 0))
            assertTrue(match.runner(0).bonusPoints >= points + 5)
            // Both fall over in every picture, and the thrower gains ground.
            assertTrue(match.runner(1).knockedMs > 0L)
            match.play(1_500L)
            assertEquals(0L, match.runner(1).knockedMs)
            assertTrue("$kind", match.run(1).distance - match.run(0).distance < gap - 8f)
            assertEquals("Nothing harms somebody who just got up", hearts, match.runner(1).collisions)
        }
    }

    @Test
    fun everyKindIsDodgedWithItsOwnMovement() {
        for (kind in TrailThrow.entries) for (move in listOf("jump", "duck", "step", "nothing")) {
            val match = Match()
            match.play(2_000L)
            match.lead(1)
            val calls = mutableListOf<String>()
            match.party.race.banter.speak = { line, _ -> calls.add(line.name) }
            match.kick(0, kind)
            assertTrue(calls.isEmpty())
            for (i in 0 until 400) {
                val thrown = match.run(1).trail.incoming.firstOrNull() ?: break
                match.calm(1)
                val left = (thrown.arrivesAtMs - match.run(1).trail.courseMs) / match.run(1).trail.courseRate
                val mine = when {
                    move == "jump" && left < 300f -> pose(1, up = 0.4f)
                    move == "duck" && left < 400f -> pose(1, down = 0.35f)
                    // The last moment to step aside, once it does not follow any more.
                    move == "step" && left < 700f -> pose(1, lane = 1f)
                    else -> pose(1)
                }
                match.step(pose(0), mine)
            }
            val right = when (kind) { TrailThrow.BALL -> move == "jump"; TrailThrow.ROCKET -> move == "duck"; TrailThrow.BOMB -> move == "jump" } || move == "step"
            assertEquals("$kind, $move", if (right) 1 else 0, match.count(TrailEventType.DODGED, 1))
            assertEquals("$kind, $move", if (right) 0 else 1, match.count(TrailEventType.KNOCKED, 1))
            assertFalse("Cheered while dodging $kind", calls.any { it.startsWith("JUMP_") })
            assertEquals("$kind, $move", if (right) 0 else 1, calls.count { it.startsWith("HIT_") })
        }
    }

    @Test
    fun aBallFollowsWhoeverStepsAsideTooEarlyAndABombStays() {
        for (count in listOf(3, 5)) for (kind in TrailThrow.entries) {
            val match = Match(settings = clearRoad.copy(mechanics = clearRoad.mechanics.copy(runnerLanes = count)))
            match.play(2_000L)
            match.lead(1)
            // Launch from the neighbouring lane to exercise guided throws.
            // A straight shot now travels only as far as the first body.
            match.runner(0).heldThrow = kind
            repeat(30) { i -> match.step(pose(0, lane = -1f, foot = if (i >= 16) .8f else 0f), pose(1)) }
            assertNull(match.run(1).trail.incoming.single().direct)
            repeat(70) { match.step(pose(0), pose(1)) }
            val thrown = match.run(1).trail.incoming.single()
            assertEquals(1f, thrown.flown, 0f)
            repeat(20) { match.step(pose(0), pose(1, lane = 1f)) }
            assertEquals("$kind", if (kind == TrailThrow.BOMB) TrailLane.CENTER else if (count == 3) TrailLane.RIGHT else TrailLane.FAR_RIGHT, thrown.lane)
        }
    }

    @Test
    fun theOneInFrontKicksAtTheNextBehind() {
        // Space out the opening hazards. Impact protection would deliberately
        // exclude the nearest racer in the middle of the targeting check.
        val match = Match(settings = base.copy(runnerApproachSeconds = 6f, runnerSpacingSeconds = 4f))
        match.play(2_000L, 3)
        match.lead(2, 3)
        match.lead(1, 3)
        // From the front: 1, 2, 0 or 2, 1, 0.
        val order = match.party.runs.values.sortedByDescending { it.distance }.map { it.slot }
        for ((from, to) in listOf(order[0] to order[1], order[1] to order[0], order[2] to order[1])) {
            match.play(200L, 3)
            match.party.runs.values.forEach { match.calm(it.slot) }
            val before = match.run(to).trail.incoming.size
            match.kick(from, TrailThrow.BALL, 3)
            assertEquals("$order: $from at $to", before + 1, match.run(to).trail.incoming.size)
        }
    }

    @Test
    fun aShieldAndATurboHelpAgainstFriendsToo() {
        for (help in listOf("shield", "turbo")) {
            val match = Match()
            match.play(2_000L)
            match.lead(1)
            match.kick(0, TrailThrow.BOMB)
            while (match.run(1).trail.incoming.isNotEmpty()) {
                match.calm(1)
                if (help == "shield") match.runner(1).shieldActive = true else match.runner(1).turboSmashMs = 500L
                match.play(16L)
            }
            assertEquals(help, 0, match.count(TrailEventType.KNOCKED, 1))
            assertEquals(help, 0L, match.runner(1).knockedMs)
        }
    }

    /** Alone there is nobody to kick at. What is held waits for a friend. */
    @Test
    fun withoutATargetNothingIsWasted() {
        val match = Match()
        match.play(2_000L)
        match.play(1_500L, 1)
        match.kick(0, TrailThrow.ROCKET, 1)
        assertEquals(TrailThrow.ROCKET, match.runner(0).heldThrow)
        match.play(500L)
        match.kick(0, TrailThrow.ROCKET)
        assertNull(match.runner(0).heldThrow)
    }

    @Test
    fun aRocketClearsTheFirstHurdleForTheWholeRaceOnlyAtImpact() {
        for (width in listOf(3, 5)) {
            val match = Match(settings = base.copy(mechanics = base.mechanics.copy(runnerLanes = width)))
            match.play(480)
            val me = match.run(0)
            val other = match.run(1)
            val hurdle = checkNotNull(me.trail.rocketTarget(TrailLane.CENTER))
            assertTrue(hurdle in other.trail.obstacles)
            assertNull(me.trail.rocketTarget(TrailLane.LEFT)?.takeIf { it == hurdle })
            match.kick(0, TrailThrow.ROCKET)
            assertEquals(1, match.count(TrailEventType.THROWN, 0))
            assertTrue(hurdle in me.trail.obstacles)
            assertTrue(other.trail.incoming.isEmpty())
            val launched = checkNotNull(me.frame)
            val rocket = launched.meshes.indexOf(TrailThrow.ROCKET.mesh)
            assertTrue(rocket >= 0)
            val offset = launched.counts.take(rocket).sum() * TrailWorld.THING_FLOATS
            val gap = launched.things[offset + 2] - launched.view[16]
            assertTrue(gap > 0f && gap < hurdle.arrivesAtMs * match.party.round.metresPerMs - me.distance)
            assertEquals(0, match.heard.count { it == com.activekids.audio.SoundFx.Sfx.ROCKET_HIT })
            repeat(20) { match.party.advance(0, mapOf(0 to pose(0), 1 to pose(1))) }
            assertTrue(hurdle in me.trail.obstacles)
            var steps = 0
            while (hurdle in me.trail.obstacles && steps++ < 200) match.step(pose(0), pose(1))
            assertTrue(steps in 1..199 && me.trail.courseMs < hurdle.arrivesAtMs)
            assertTrue(me.trail.demolished(hurdle))
            assertFalse(hurdle in other.trail.obstacles)
            assertEquals(1, match.heard.count { it == com.activekids.audio.SoundFx.Sfx.ROCKET_HIT })
            for (run in listOf(me, other)) {
                val frame = checkNotNull(run.frame)
                assertTrue(TrailThrow.ROCKET.mesh !in frame.meshes)
                assertTrue((frame.actions.indices step TrailEffects.FLOATS).any { frame.actions[it + 4] == TrailEffects.Kind.BLAST.ordinal.toFloat() })
            }
            // A runner joining after the explosion generates the same row from the seed.
            match.play(96, 3)
            assertTrue(match.run(2).trail.demolished(hurdle))
            assertTrue(match.party.race.places.all { hurdle !in it.trail.obstacles })
            repeat(250) { if (me.trail.courseMs <= hurdle.arrivesAtMs) match.step(pose(0), pose(1), pose(2)) }
            assertTrue(me.trail.courseMs > hurdle.arrivesAtMs)
            assertEquals(0, match.count(TrailEventType.HIT, 0))
            assertEquals(0, match.count(TrailEventType.KNOCKED, 1))
            assertEquals(0, match.count(TrailEventType.FRIEND_HIT, 0))
        }
    }

    @Test
    fun rocketsCanBeSpentOnAHurdleWhileAloneButCannotFillAHole() {
        val m = Match()
        m.play(500, 1)
        val obstacle = checkNotNull(m.run(0).trail.rocketTarget(TrailLane.CENTER))
        assertTrue(obstacle.blocksRocket(TrailLane.CENTER))
        assertFalse(obstacle.blocksRocket(TrailLane.LEFT))
        assertTrue(obstacle.copy(fullWidth = true).blocksRocket(TrailLane.LEFT))
        assertFalse(obstacle.copy(kind = TrailObstacleKind.GAP).blocksRocket(TrailLane.CENTER))
        m.kick(0, TrailThrow.ROCKET, 1)
        m.play(2200, 1)
        assertTrue(m.run(0).trail.demolished(obstacle))
        assertEquals(1, m.count(TrailEventType.THROWN, 0))
        assertNull(m.runner(0).heldThrow)
    }

    @Test
    fun aGuidedRocketThatMeetsABarrierDoesNotHitTheRunnerBehindIt() {
        val m = Match()
        m.play(2000)
        val source = m.run(0)
        val target = m.run(1)
        val obstacle = checkNotNull(source.trail.rocketTarget(TrailLane.CENTER))
        val rocket = target.trail.receive(TrailThrow.ROCKET, 0, source.trail.course, 0f)
        rocket.trace = source.attacks?.fire(rocket.kind, target)
        repeat(300) { if (rocket in target.trail.incoming) m.step(pose(0), pose(1)) }
        assertTrue(source.trail.demolished(obstacle))
        assertTrue(rocket !in target.trail.incoming)
        assertNull(source.attacks?.current)
        assertNull(rocket.result)
        assertEquals(0, m.count(TrailEventType.KNOCKED, 1))
        assertEquals(0, m.count(TrailEventType.FRIEND_HIT, 0))
        assertEquals(1, m.heard.count { it == com.activekids.audio.SoundFx.Sfx.ROCKET_HIT })
        assertFalse(m.runner(1).knockedBy == TrailThrow.ROCKET)
    }

    @Test
    fun aCloserRunnerStillTakesTheRocketBeforeTheHurdle() {
        val m = Match()
        m.play(300)
        val target = m.run(1)
        target.runner.heldPowerUp = TrailPowerUp.TURBO_BOOST
        target.trail.triggerPowerUp(1)
        m.play(480)
        m.calm(1)
        val me = m.run(0)
        val hurdle = checkNotNull(me.trail.rocketTarget(TrailLane.CENTER))
        assertTrue(target.trail.course > me.trail.course && target.trail.course < hurdle.arrivesAtMs)
        m.kick(0, TrailThrow.ROCKET)
        repeat(80) { if (target.trail.incoming.isNotEmpty()) m.step(pose(0), pose(1)) }
        assertEquals(1, m.count(TrailEventType.KNOCKED, 1))
        assertEquals(1, m.count(TrailEventType.FRIEND_HIT, 0))
        assertFalse(me.trail.demolished(hurdle))
    }

    @Test
    fun aMissileStaysOnItsOwnBranchAndCannotDestroyAnAdjacentLane() {
        val match = Match()
        match.play(300, 1)
        val run = match.run(0)
        fun across(o: TrailObstacle, lane: TrailLane): TrailRocket.Contact? {
            val start = run.obstacleCourse(o, run.previousCourse) - 1
            val end = run.obstacleCourse(o, run.trail.course) + 1
            val shot = TrailIncoming(TrailThrow.ROCKET, 0, start, lane.offset.toFloat(), o.arrivesAtMs, lane,
                TrailIncoming.Direct(run.trail.road, run.trail.courseRate, start))
            return TrailRocket.firstObstacle(run, run, shot, start, end)
        }
        val centre = checkNotNull(run.trail.rocketTarget(TrailLane.CENTER))
        assertEquals(centre, across(centre, TrailLane.CENTER)?.obstacle)
        assertNull(across(centre, TrailLane.LEFT))
        repeat(3000) {
            match.step(pose(0))
            val remote = run.trail.obstacles.firstOrNull {
                it.road != TrailRoad.MAIN && it.kind != TrailObstacleKind.GAP && !run.trail.onPath(it.road, it.arrivesAtMs)
            }
            if (remote != null) {
                val contact = across(remote, remote.lane)
                assertTrue(contact == null || contact.obstacle.road != remote.road)
                return
            }
        }
        fail("The race never reached an obstacle on an unused fork")
    }

    @Test
    fun thirdActThrowsAreStillRacerAgainstRacer() {
        val match = Match(TrailStage(TrailZone.EMERALD_COAST, 3), settings = clearRoad, checkpoint = true)
        match.play(500L)
        match.kick(0, TrailThrow.ROCKET)
        assertTrue(match.run(1).trail.incoming.any { it.by == 0 && it.kind == TrailThrow.ROCKET })
    }

    /** What a friend kicks never asks for a jump and a duck at the same moment. */
    @Test
    fun aThrowKeepsAwayFromTheObstacles() {
        val match = Match()
        val rooms = ArrayList<Long>()
        val random = Random(3)
        repeat(60) {
            match.play(1_000L + random.nextLong(900L))
            val trail = match.run(1).trail
            trail.receive(TrailThrow.BALL, 0, trail.course - 500.0, 0f)
            val at = trail.incoming.last().arrivesAtMs
            rooms += trail.obstacles.filter { trail.onPath(it.road, it.arrivesAtMs) }.minOfOrNull { abs(it.arrivesAtMs - at) } ?: 9_999L
        }
        // This is a friend who kicks every second and a half, so now and then it is tight, but never at once.
        assertTrue("$rooms", rooms.all { it > 350L } && rooms.count { it < 450L } <= rooms.size / 10)
    }

    @Test
    fun aHitDoesNotStopTheClockOfTheActOrTheRoad() {
        val match = Match()
        match.play(2_000L)
        repeat(12) {
            match.calm(1)
            match.kick(0, TrailThrow.BALL)
            // Nothing on the road protects the runner in the meantime.
            repeat(300) {
                match.calm(1)
                match.play(16L)
            }
        }
        assertTrue("${match.count(TrailEventType.KNOCKED, 1)}", match.count(TrailEventType.KNOCKED, 1) >= 6)
        assertEquals(match.run(0).trail.elapsedMs, match.run(1).trail.elapsedMs)
        assertTrue(match.run(1).distance > match.run(0).distance * 0.7f)
        assertNotNull(match.party.picture)
    }
}
