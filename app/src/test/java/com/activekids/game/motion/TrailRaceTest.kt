package com.activekids.game.motion

import com.activekids.game.GameKind
import com.activekids.game.GameSummary
import com.activekids.game.HeartPool
import com.activekids.game.ObjectiveLogic
import com.activekids.game.RoundResult
import com.activekids.game.roundGoal
import com.activekids.game.effectiveFor
import com.activekids.game.HintBudget
import com.activekids.settings.AppSettings
import com.activekids.settings.GameDifficulty
import com.activekids.settings.SettingSpecs
import com.activekids.settings.validationErrors
import org.junit.Assert.*
import org.junit.Test

class TrailRaceTest {
    private val rules = AppSettings(maxPlayers = 1, jetBoardingSeconds = 0f, runnerRaceSize = 3)
    private val assets = TrailDashAssets.load(null)
    private val pose = MotionPose(
        Arm(Point(890f, 425f), Point(870f, 590f)), Arm(Point(1030f, 425f), Point(1050f, 590f)),
        Point(960f, 645f), 220f, Leg(Point(920f, 645f), Point(910f, 800f), Point(900f, 950f)),
        Leg(Point(1000f, 645f), Point(1010f, 800f), Point(1020f, 950f)),
    )
    private val solo = mapOf(0 to pose)
    private val duo = solo + (1 to pose.copy(hipCenter = Point(1400f, 645f)))
    private val actMs = TrailStage.actSeconds(rules) * 1000L
    private fun ground(s: AppSettings, stage: TrailStage = TrailStage.FIRST, seed: Int = 7, start: Long = 0L) =
        TrailParty(TrailRound(s, stage, actMs, start, seed, assets) {}, TrailCharacter.NOVA)

    private fun air(s: AppSettings, stage: TrailStage = TrailStage.FIRST_FLIGHT, seed: Int = 7, start: Long = 0L) =
        TrailFlightParty(s, s.difficultyFor(GameKind.TRAIL_DASH.name), stage, actMs, start, TrailCharacter.NOVA,
            assets, HintBudget(0), {}, seed = seed)

    private fun TrailParty.tick(poses: Map<Int, MotionPose> = solo, dt: Long = 20L) {
        if (gather(poses, dt)) advance(dt, poses)
    }
    private fun TrailFlightParty.tick(poses: Map<Int, MotionPose> = solo, dt: Long = 20L) {
        if (gather(poses, dt)) advance(dt, poses)
    }

    @Test
    fun settingsFillOneToTwelvePlacesWithoutChangingTheCameraCap() {
        assertEquals(12, AppSettings().runnerRaceSize)
        val size = SettingSpecs.runnerRaceSize
        assertTrue(size in SettingSpecs.trailDash && size in SettingSpecs.all)
        assertTrue(SettingSpecs.runnerComputerSkill in SettingSpecs.all)
        for (bad in listOf(0, 13)) assertTrue(rules.copy(runnerRaceSize = bad).validationErrors().isNotEmpty())
        for (number in 1..12) {
            val s = size.write(rules, number.toFloat())
            assertEquals(1, s.maxPlayers)
            val ground = ground(s)
            val air = air(s)
            ground.tick(emptyMap())
            air.tick(emptyMap())
            assertTrue(ground.race.places.isEmpty() && air.field.places.isEmpty())
            ground.tick()
            air.tick()
            for (grid in listOf(ground.race, air.field)) {
                assertEquals(setOf(0), grid.humans.keys)
                assertEquals(number - 1, grid.computers.size)
                assertEquals(number, grid.places.map { it.character }.distinct().size)
                assertEquals(TrailCharacter.NOVA, grid.humans.getValue(0).character)
                assertEquals(1, TrailRace.rankOf(grid.places, grid.places.first()))
            }
            assertEquals(1, ground.screens.count)
            assertEquals(1, air.screens.count)
        }
    }

    @Test
    fun aHumanTakesPriorityWithFreshStateAndNoShotsCreditedToTheOldOccupant() {
        val s = rules.copy(maxPlayers = 4)
        val ground = ground(s)
        val air = air(s)
        repeat(300) { ground.tick(); air.tick() }
        val first = ground.runs.getValue(0)
        val pilot = air.runs.getValue(0)
        first.trail.receive(TrailThrow.BALL, 1, first.trail.course, 0f)
        pilot.moves.incoming = FlightShot(1, TrailThrow.ROCKET, 1000L, 0f)
        ground.tick(duo)
        air.tick(duo)
        assertTrue(first.trail.incoming.none { it.by == 1 })
        assertNotEquals(1, pilot.moves.incoming?.by)
        for (grid in listOf(ground.race, air.field)) {
            assertEquals(setOf(0, 1), grid.humans.keys)
            assertEquals(setOf(2), grid.computers.keys)
            assertEquals(0, grid.humans.getValue(1).points)
            assertEquals(3, grid.places.size)
        }
        assertEquals(2, ground.screens.count)
        assertEquals(2, air.screens.count)
        repeat(52) { ground.tick(); air.tick() }
        assertTrue(ground.runs.getValue(1).away && air.runs.getValue(1).away)
        val runnerAt = ground.runs.getValue(1).distance
        val jetAt = air.runs.getValue(1).distance
        repeat(30) { ground.tick(); air.tick() }
        assertEquals(runnerAt, ground.runs.getValue(1).distance, 0f)
        assertEquals(jetAt, air.runs.getValue(1).distance, 0f)
        val party = duo + (2 to pose) + (3 to pose)
        ground.tick(party)
        air.tick(party)
        assertTrue(ground.race.computers.isEmpty() && air.field.computers.isEmpty())
        assertEquals(4, ground.screens.count)
        assertEquals(4, air.screens.count)
        assertSame(first, ground.runs.getValue(0))
        assertSame(pilot, air.runs.getValue(0))
    }

    @Test
    fun noPeopleFreezesBothRacesAndComputerProgressCannotFinishForAPerson() {
        val ground = ground(rules)
        val air = air(rules)
        repeat(1200) { ground.tick(); air.tick() }
        val runners = ground.race.places.map { it.distance }
        val jets = air.field.places.map { it.distance }
        assertTrue(ground.race.computers.values.all { it.points > 0 })
        assertTrue(air.field.computers.values.all { it.points > 0 })
        assertNull(ground.race.humanFinish)
        assertNull(air.field.humanFinish)
        repeat(300) { ground.tick(emptyMap()); air.tick(emptyMap()) }
        assertEquals(runners, ground.race.places.map { it.distance })
        assertEquals(jets, air.field.places.map { it.distance })
        assertFalse(ground.anyoneSeen || air.anyoneSeen)
        ground.eliminate(setOf(0))
        air.eliminate(setOf(0))
        assertFalse(ground.anyoneSeen || air.anyoneSeen)
        assertTrue(ground.race.places.last().out && air.field.places.last().out)
    }

    @Test
    fun humanBoostWinsInBothModesAndEarlyTiesHaveNoInventedLead() {
        val ground = ground(rules.copy(runnerComputerPacePercent = 100))
        val air = air(rules.copy(jetBoardingSeconds = 4f))
        ground.tick()
        assertTrue(ground.race.places.all { ground.race.rank(it) == 1 })
        val human = ground.runs.getValue(0)
        human.runner.heldPowerUp = TrailPowerUp.TURBO_BOOST
        human.trail.triggerPowerUp(0)
        repeat(50) { ground.tick() }
        assertEquals(1, ground.race.rank(human))
        assertTrue(ground.race.places.drop(1).all { ground.race.rank(it) > 1 })
        repeat(200) { air.tick() }
        val pilot = air.runs.getValue(0)
        val armsOut = pose.copy(left = Arm(pose.left.shoulder, Point(550f, 425f)),
            right = Arm(pose.right.shoulder, Point(1370f, 425f)))
        repeat(50) { air.tick(mapOf(0 to armsOut)) }
        assertEquals(1, air.field.rank(pilot))
        assertNull(pilot.moves.incoming)
        assertTrue(air.field.computers.values.all { it.moves.loadNumber == 1 && it.moves.held != null })
    }

    @Test
    fun computerEliminationDoesNotCloseAHumanSeat() {
        val s = rules.copy(hazardPracticeSeconds = 0, mistakeLimit = 1, runnerComputerSkill = 0, maxPlayers = 2)
        val air = air(s)
        repeat(200) { air.tick() }
        assertTrue(air.field.computers.getValue(1).out)
        assertTrue(air.anyoneSeen)
        air.tick(duo)
        assertTrue(air.runs.getValue(1).running)
        assertEquals(0, air.runs.getValue(1).race.hits)
        assertFalse(air.field.computers.containsKey(1))
    }

    @Test
    fun fourRacersHaveFourDistinctStartingSilhouettes() {
        val party = ground(rules.copy(runnerRaceSize = 4))
        party.tick()
        val runners = party.picture!!.tiles.single().frame!!.runners
        assertEquals(4, runners.size)
        assertTrue(SettingSpecs.runnerSizePercent in SettingSpecs.all)
        for (body in runners) assertEquals(.9f * TrailWorld.BODY, body.place[3], .00001f)
        val original = ground(rules.copy(runnerSizePercent = 100))
        original.tick()
        for (body in original.picture!!.tiles.single().frame!!.runners) assertEquals(TrailWorld.BODY, body.place[3], .00001f)
        val gaps = runners.map { it.place[0] }.sorted().zipWithNext { x, y -> y - x }
        assertTrue("Overlapping runners $gaps", gaps.all { it > .85f })
    }

    @Test
    fun difficultyControlsBothCruisingSpeedsAndPilotsCompeteWithOneAnother() {
        val paces = GameDifficulty.entries.map { difficulty ->
            val s = rules.copy(hazardPracticeSeconds = 0).withDifficulty(GameKind.TRAIL_DASH.name, difficulty)
            val ground = ground(s)
            val air = air(s)
            repeat(50) { ground.tick(); air.tick() }
            val runner = ground.race.computers.getValue(1)
            val pilot = air.field.computers.getValue(1)
            val pace = runner.distance / ground.runs.getValue(0).distance
            val jetPace = pilot.distance / air.runs.getValue(0).distance
            val target = ground.race.computers.getValue(2)
            val open = listOf(ground.runs.getValue(0), target)
            assertSame(target, ground.race.target(runner, open))
            ground.race.launched(runner, target)
            assertSame(open.first(), ground.race.target(runner, open))
            ground.race.launched(runner, open.first())
            assertNull(ground.race.target(target, listOf(open.first())))
            var duel = false
            repeat(600) {
                air.tick()
                if (air.field.computers.values.any { it.moves.incoming?.by in air.field.computers.keys }) duel = true
            }
            assertTrue("No computer duel on $difficulty", duel)
            pace to jetPace
        }
        assertTrue(paces.zipWithNext().all { (a, b) -> a.first < b.first && a.second < b.second })
        assertEquals(1f, paces.last().first, .001f)
        assertEquals(1f, paces.last().second, .001f)
    }

    @Test
    fun wholeCourseAndFinishStayFixedAndAllCheckpointsHaveAPosition() {
        for (index in 0 until TrailStage.COUNT) {
            val stage = TrailStage.at(index)
            val map = if (stage.isFlight) TrailMapRoute.flight(stage, rules, actMs, 0)
                else TrailMapRoute.ground(ground(rules, stage).round)
            assertTrue(map.path.all { it.isFinite() && kotlin.math.abs(it) < TrailMapRoute.BOX_X })
            assertTrue(map.forks.any { it > 0 })
            assertTrue(map.y(0f) > map.y(.5f) && map.y(.5f) > map.y(1f))
            assertEquals(0f, map.progress(0f), 0f)
            assertEquals(1f, map.progress(map.course.finish), .001f)
            assertTrue(map.progress(map.course.finish / 2) == .5f)
        }
        val resumed = TrailMapRoute.flight(TrailStage.FIRST_FLIGHT, rules, actMs, actMs/2)
        assertEquals(.5f, resumed.progress(0f), .001f)
        val party = ground(rules.copy(runnerRaceSize = 4, runnerComputerPacePercent = 100))
        val route = TrailMapRoute.ground(party.round)
        party.tick()
        val racers = party.race.places
        val focus = checkNotNull(TrailMapRoute.focus(racers))
        route.placeMarkers(racers, focus)
        val original = route.xs.copyOf()
        route.placeMarkers(racers.reversed(), focus)
        assertArrayEquals(original, route.xs, .001f)
        assertEquals(route.anchorsX[focus.slot], route.xs[focus.slot], .001f)
        assertEquals(route.anchorsY[focus.slot], route.ys[focus.slot], .001f)
    }

    @Test fun aSoloJumpCanCheerAtTakeoffButNeverOnLaterFrames() {
        val settings = rules.copy(runnerRaceSize = 1)
        val heard = mutableSetOf<String>()
        for (seed in 1..24) {
            val party = ground(settings, seed = seed)
            val driver = TrailComputer(0, settings, seed, actMs)
            val calls = mutableListOf<String>()
            party.race.banter.speak = { line, voice ->
                val run = party.runs.getValue(0)
                assertEquals(run.trail.elapsedMs, run.runner.jumpStartedAtMs)
                assertEquals(run.character.racerVoice, voice)
                assertTrue(line.name.startsWith("JUMP_"))
                calls.add(line.name)
            }
            for (step in 0..80) party.tick(mapOf(0 to driver.pose(up = step in 22..32)))
            assertTrue(calls.size <= 1)
            heard += calls.firstOrNull() ?: "quiet"
        }
        assertTrue("Some jumps must stay quiet", "quiet" in heard)
        assertTrue("Expected more than one jump cheer across races: $heard", heard.size > 2)
    }

    @Test
    fun twelveRacersCanChallengeThePlayerOnTheRoadAndInTheSkyWithoutTalkingOverEachOther() {
        val s = rules.copy(runnerRaceSize = 12, hazardPracticeSeconds = 0)
        val ground = ground(s)
        val flight = air(s)
        val races = listOf(ground.race, flight.field)
        val heard = races.associateWith { mutableListOf<Long>() }
        for (race in races) race.banter.speak = { _, _ -> heard.getValue(race).add(race.racingMs) }
        repeat(1200) { ground.tick(dt = 50); flight.tick(dt = 50) }
        for ((race, times) in heard) {
            assertTrue("No interaction in flying=${race.course.flying}", times.isNotEmpty())
            assertTrue(times.zipWithNext().all { it.second - it.first >= s.mechanics.runnerChatSeconds * 1000L })
        }
    }

    @Test
    fun fullPackRacesWithOneCameraAndThinsAsHumansJoin() {
        val s = rules.copy(runnerRaceSize = 12, maxPlayers = 4)
        val ground = ground(s)
        val air = air(s)
        val groundMap = TrailMapRoute.ground(ground.round)
        val airMap = TrailMapRoute.flight(TrailStage.FIRST_FLIGHT, s, actMs, 0)
        repeat(600) { tick ->
            ground.tick(dt = 50)
            air.tick(dt = 50)
            if (tick % 20 != 0) return@repeat
            for (field in listOf(ground.race, air.field)) {
                val focus = checkNotNull(TrailMapRoute.focus(field.places))
                val map = if (focus is TrailRun) groundMap else airMap
                map.placeMarkers(field.places, focus)
                val active = field.places.filter { it.running }
                for (r in active) {
                    assertTrue(map.radius[r.slot] > 0)
                    for (other in active) if (r !== other) {
                        val d = kotlin.math.hypot(map.xs[r.slot] - map.xs[other.slot], map.ys[r.slot] - map.ys[other.slot])
                        assertTrue(d >= map.radius[r.slot] + map.radius[other.slot])
                    }
                }
            }
        }
        assertEquals(1, ground.screens.count)
        assertEquals(1, air.screens.count)
        val four = duo + (2 to pose) + (3 to pose)
        ground.tick(four)
        air.tick(four)
        for (field in listOf(ground.race, air.field)) {
            assertEquals(12, field.places.map { it.character }.distinct().size)
            assertEquals(4, field.humans.size)
            assertEquals(8, field.computers.size)
        }
    }

    @Test
    fun aProtectedRivalCannotRedirectTheOpeningShotAtTheChild() {
        val pack = ground(rules.copy(runnerRaceSize = 12, hazardPracticeSeconds = 0))
        pack.tick()
        val child = pack.runs.getValue(0)
        val shooter = pack.race.computers.getValue(1)
        val rival = pack.race.computers.getValue(2)
        assertNull(pack.race.target(shooter, listOf(child)))
        assertSame(rival, pack.race.target(shooter, listOf(child, rival)))
        val runner = shooter.runner
        val weapon = checkNotNull(runner.heldThrow)
        val reserve = runner.reserve
        runner.spendThrow()
        runner.returnThrow(weapon)
        assertEquals(weapon, runner.heldThrow)
        assertEquals(reserve, runner.reserve)
        assertEquals(0, runner.throwsMade)
    }

    @Test
    fun computerThrowsGoToOtherComputersEvenWithOneChildRacing() {
        val failures = mutableListOf<String>()
        for (difficulty in GameDifficulty.entries) {
            val field = rules.copy(runnerRaceSize = 12).withDifficulty(GameKind.TRAIL_DASH.name, difficulty)
                .effectiveFor(GameKind.TRAIL_DASH)
            val groundTargets = IntArray(field.runnerRaceSize)
            val flightTargets = IntArray(field.runnerRaceSize)
            val groundHits = IntArray(field.runnerRaceSize)
            val flightHits = IntArray(field.runnerRaceSize)
            val runningWeapons = IntArray(TrailThrow.entries.size)
            val flyingWeapons = IntArray(TrailThrow.entries.size)
            val runningAttackers = mutableSetOf<Int>()
            val flyingAttackers = mutableSetOf<Int>()
            var seenOnRoad = false
            var seenInFlight = false
            for (seed in listOf(7,19,53)) {
                val ground = ground(field, seed = seed)
                val air = air(field, seed = seed)
                val recipients = mutableMapOf<FlightShot, Int>()
                val throws = mutableSetOf<TrailIncoming>()
                repeat(1200) {
                    ground.tick(dt = 50)
                    air.tick(dt = 50)
                    for (runner in ground.race.places) {
                        for (shot in runner.trail.incoming) if (throws.add(shot)) {
                            assertNotEquals(runner.slot, shot.by)
                            groundTargets[runner.slot]++
                            if (runner.computer != null) runningAttackers += shot.by
                        }
                        if (runner.computer != null && !seenOnRoad && runner.thrown(ground.runs.getValue(0)).isNotEmpty()) {
                            seenOnRoad = true
                        }
                        if (runner.running) for (e in runner.trail.events) if (e.type == TrailEventType.KNOCKED) {
                            groundHits[runner.slot]++
                            if (runner.computer != null) {
                                assertTrue(runner.runner.knockedMs > 0)
                                runningWeapons[checkNotNull(e.throwable).ordinal]++
                            }
                        }
                    }
                    for (pilot in air.field.places) {
                        val shot = pilot.moves.incoming
                        if (shot != null && shot !in recipients) {
                            assertNotEquals(pilot.slot, shot.by)
                            if (pilot.computer != null) flyingAttackers += shot.by
                            recipients[shot] = pilot.slot
                            flightTargets[pilot.slot]++
                        }
                    }
                    if (!seenInFlight && air.picture?.tiles?.single()?.flight?.shots?.any { it.source != null && it.target != null } == true) {
                        seenInFlight = true
                    }
                }
                for ((shot, slot) in recipients) if (shot.result == TrailAttack.Result.HIT) {
                    flightHits[slot]++
                    if (slot != 0) flyingWeapons[shot.kind.ordinal]++
                }
            }
            println("Duels $difficulty: ground ${runningWeapons.toList()} flight ${flyingWeapons.toList()}")
            assertTrue("Other racers' shots were hidden", seenOnRoad && seenInFlight)
            assertEquals((1 until field.runnerRaceSize).toSet(), runningAttackers)
            assertEquals((1 until field.runnerRaceSize).toSet(), flyingAttackers)
            for (hits in listOf(runningWeapons, flyingWeapons)) {
                assertTrue("Every weapon should hit other bots on $difficulty: ${hits.toList()}", hits.all { it > 0 })
            }
            for ((mode,targets,hits) in listOf(Triple("road",groundTargets,groundHits),Triple("flight",flightTargets,flightHits))) {
                println("audit $difficulty $mode total=${targets.sum()} player=${targets[0]} hits=${hits.sum()} humanHits=${hits[0]} perSeat=${targets.toList()}")
                if (targets.drop(1).any { it == 0 }) failures += "$difficulty $mode missed a rival"
                if (targets[0] * field.runnerRaceSize > targets.sum()) failures += "$difficulty $mode targeted the child too often"
                if (hits.drop(1).sum() <= hits[0]) failures += "$difficulty $mode computers evaded too many shots"
            }
        }
        assertTrue(failures.toString(), failures.isEmpty())
    }

    @Test
    fun bothKindsOfRivalRaceForAFullAct() {
        for (i in listOf(0, 1, 2, 12, 24, 25, 26)) {
            val stage = TrailStage.at(i)
            val air = if (stage.isFlight) air(rules, stage) else null
            val ground = if (!stage.isFlight) ground(rules, stage) else null
            var jumps = 0
            var ducks = 0
            var kicks = 0
            var boosts = 0
            val dt = 50L
            val idleHearts = HeartPool(rules.mistakeLimit)
            repeat((actMs/dt).toInt()) { tick ->
                val previousHits = ground?.runs?.get(0)?.runner?.collisions ?: air?.runs?.get(0)?.race?.hits ?: 0
                idleHearts.advance(previousHits, tick * dt, rules.heartRecoveryMs, tick * dt >= rules.hazardPracticeSeconds * 1000L)
                if (air != null) {
                    air.tick(dt = dt)
                    for (r in air.field.computers.values) {
                        if (r.moves.airborne) jumps++
                        if (r.moves.diving) ducks++
                        if (r.moves.incoming != null || r.race.activated && r.race.trick == FlightTrick.BREAK) kicks++
                        if (r.race.boosting) boosts++
                    }
                } else if (ground != null) {
                    ground.tick(dt = dt)
                    for (r in ground.race.computers.values) {
                        if (r.runner.jumpProgress(r.trail.elapsedMs) < 1f) jumps++
                        if (r.runner.ducking) ducks++
                        if (r.trail.events.any { it.type == TrailEventType.THROWN }) kicks++
                        if (r.boosting) boosts++
                    }
                }
            }
            val grid = air?.field ?: checkNotNull(ground).race
            assertTrue("No movement in ${stage.label}", jumps > 0 && ducks > 0 && kicks > 0 && boosts > 0)
            for (bot in grid.computers.values) {
                assertEquals(bot.computer!!.hearts == 0, bot.out)
                if (bot.out) assertNull(bot.finishTimeMs)
            }
            // Party simulations do not have ObjectiveGame to retire the stationary human.
            // Require a real win against that player only if they survived the course.
            if (idleHearts.remaining > 0 && grid.computers.values.any { it.running }) {
                assertNotNull("Standing still won ${stage.label}", grid.places.first().computer)
            }
            assertTrue(grid.computers.values.all { it.distance > 0f && it.points > 0 })
        }
    }

    @Test
    fun aRaceCanRunPastCruiseTimeAndOnlyTheFirstPlaceWins() {
        val spec = GameKind.TRAIL_DASH.roundGoal(rules).copy(race = true, playFullRound = false)
        for (place in 1..3) {
            val logic = ObjectiveLogic(spec)
            val snapshot = GameSummary("Playing", 0, listOf(99999), objective = 99999)
            logic.advance(snapshot, actMs * 2)
            assertNull(logic.result)
            assertFalse(logic.goalMet)
            logic.advance(snapshot.copy(scores = listOf(0), objective = 0), 16L, place)
            assertEquals(if (place == 1) RoundResult.WON else RoundResult.PLACED, logic.result)
        }
    }

    @Test
    fun firstAcrossWinsEvenIfAnotherRacerOvershootsFartherOrHasMorePoints() {
        class Entry(override val slot: Int, override var distance: Float, override val points: Int) : TrailRacer {
            override val character = TrailCharacter.NOVA
            override val momentum = TrailMomentum(rules)
            override val computer: TrailComputer? = null
            override var finishTimeMs: Double? = null
            override val out = false
            override val away = false
        }
        val field = TrailRace<Entry>(rules, 7, 1000L, RaceCourse(100f))
        val first = Entry(0,99f,0)
        val other = Entry(1,90f,100)
        field.humans[1] = other
        field.humans[0] = first
        field.advance(20)
        first.distance = 101f
        other.distance = 105f
        field.crossLine(20)
        assertSame(first, field.humanFinish)
        assertEquals(10.0, first.finishTimeMs!!, 0.0001)
        assertEquals(2, field.rank(other))
        other.finishTimeMs = first.finishTimeMs
        assertEquals(1, field.rank(other))
    }

    @Test
    fun bothModesEndAtTheHumanCrossingAndFreezeTheField() {
        val s = rules.copy(runnerRaceSize = 12, mistakeLimit = 10)
        val road = ground(s, start = actMs / 2)
        val flight = air(s, start = actMs / 2)
        for (i in 1..6000) {
            road.tick(dt = 50)
            flight.tick(dt = 50)
            if (road.race.humanFinish != null && flight.field.humanFinish != null) break
        }
        for (race in listOf(road.race, flight.field)) {
            val human = checkNotNull(race.humanFinish)
            assertTrue(human.distance >= race.course.finish)
            assertEquals(1f, race.course.progress(human.distance), 0f)
            assertEquals(0, human.slot)
            assertNotNull(race.places.first().finishTimeMs)
            val final = race.places.map { it.distance }
            road.tick(dt = 50)
            flight.tick(dt = 50)
            assertEquals(final, race.places.map { it.distance })
        }
    }

    @Test
    fun oneHeartKnockoutsCloseBotSeatsForTheRestOfTheRace() {
        val s = rules.copy(hazardPracticeSeconds = 0, mistakeLimit = 1, runnerRaceSize = 12,
            runnerComputerSkill = 1, runnerThrowEverySeconds = 0)
        val ground = ground(s)
        val air = air(s)
        repeat(600) { ground.tick(); air.tick() }
        for (grid in listOf(ground.race, air.field)) {
            val out = grid.computers.values.filter { it.out }
            assertTrue("No computer lost its last heart", out.isNotEmpty())
            val frozen = out.map { it.distance }
            repeat(300) { ground.tick(); air.tick() }
            for ((idx, racer) in out.withIndex()) {
                assertEquals(0, racer.computer!!.hearts)
                assertFalse(racer.racing)
                assertNull(racer.finishTimeMs)
                assertEquals(frozen[idx], racer.distance, 0f)
                assertTrue(racer !== grid.places.first())
            }
        }
    }

    @Test
    fun defaultPackTakesRealDamageAndRetiresOnBothCourses() {
        val s = rules.copy(runnerRaceSize = 12)
        val road = ground(s)
        val flight = air(s)
        repeat((actMs / 50).toInt()) {
            road.tick(dt = 50)
            flight.tick(dt = 50)
        }
        for ((name, field) in listOf("running" to road.race, "flying" to flight.field)) {
            val bots = field.computers.values
            println("$name hearts " + bots.map { it.computer!!.hearts })
            assertTrue(name, bots.any { it.computer!!.hearts < s.mistakeLimit })
            assertTrue(name, bots.any { it.out })
            assertTrue(name, bots.any { !it.out })
        }
    }
}
