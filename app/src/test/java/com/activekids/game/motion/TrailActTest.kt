package com.activekids.game.motion

import com.activekids.game.GameKind
import com.activekids.game.GameProgressRepository
import com.activekids.game.effectiveFor
import com.activekids.settings.AppSettings
import com.activekids.settings.GameDifficulty
import com.activekids.game.withDifficulty
import com.activekids.game.GameSummary
import com.activekids.game.ObjectiveLogic
import com.activekids.game.roundGoal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

/** Plays whole acts the way a child could: half a second to react, 400 ms for a side step, and now and then a mistake. */
class TrailActTest {
    private val settings = AppSettings()
    private val torso = 240f
    private val center = Point(950f, 690f)

    private inner class Act(
        val stage: TrailStage, checkpoint: Boolean = false, seed: Int = 5, val skill: Float = 0.85f, level: GameDifficulty = GameDifficulty.MEDIUM,
        val step: Long = 16L, base: AppSettings = settings,
    ) {
        val tuned = base.withDifficulty(GameKind.TRAIL_DASH, level).effectiveFor(GameKind.TRAIL_DASH)
        val seconds = TrailStage.actSeconds(base)
        val actMs = seconds * 1000L
        private val random = Random(seed)
        private val mpm = tuned.runnerSpeedKmh / 3_600f
        private val every = tuned.runnerSpecialSeconds * 1000f * mpm
        private val startMs = if (checkpoint) actMs / 2 else 0L
        val plan = TrailPlan(seed, mpm, (startMs + 3_000f) * mpm + every * 0.8f, every, tuned.runnerBranchSeconds * 1000f * mpm, stage.zone, stage.act, finish = actMs * mpm, lanes = TrailLane.course(tuned.mechanics.runnerLanes))
        val trail = TrailDashLogic(
            approachMs = (tuned.runnerApproachSeconds * 1000f).toLong(), spacingMs = (tuned.runnerSpacingSeconds * 1000f).toLong(),
            stepFraction = tuned.runnerStepPercent / 100f, jumpFraction = tuned.runnerJumpPercent / 100f, jumpMs = (tuned.runnerJumpSeconds * 1000f).toLong(),
            random = Random(seed), enableAdvancedFeatures = true, stage = stage, actMs = actMs, startMs = startMs,
            speedGain = tuned.runnerSpeedGainPercent / 100f, plan = plan, nearMissMs = tuned.runnerNearMissMs.toLong(),
            heartIntervalMs = tuned.runnerHeartIntervalSeconds * 1000L, heartProtectionMs = tuned.heartRecoveryMs,
            crossTrackExtraMs = (tuned.runnerCrossTrackExtraSeconds * 1000f).toLong(),
        ).apply { calibrate(center, torso) }
        val events = ArrayList<Pair<Long, TrailEvent>>()
        val roads = HashSet<TrailRoadKind>()
        /** The hearts, counted by the same rules as in a real round. */
        private val round = ObjectiveLogic(GameKind.TRAIL_DASH.roundGoal(base.withDifficulty(GameKind.TRAIL_DASH, level), actMs).copy(race = true))
        val hearts get() = checkNotNull(round.remainingMistakes)
        val won get() = trail.course >= actMs && hearts > 0
        private var x = 0f
        private var goalX = 0f
        private var decideAt = 0L
        private var jumpAt = Long.MIN_VALUE / 2
        private var duckUntil = 0L
        private var seen: Any? = null
        private var slip = false

        fun play(until: (Act) -> Boolean = { false }) {
            while (trail.course < actMs && !until(this)) tick()
        }

        private fun tick() {
            val now = trail.elapsedMs
            val course = trail.courseMs
            fun ahead(at: Long) = ((at - course) / trail.courseRate).toLong()
            val row = trail.obstacles.firstOrNull { it.arrivesAtMs > course && trail.onPath(it.road, it.arrivesAtMs) }
            val blocked = if (row == null) emptyList() else trail.obstacles.filter { it.arrivesAtMs == row.arrivesAtMs && it.road == row.road }
            // Whoever has to free animals goes for the animal, not for the coins beside it.
            val wanted = (trail.trackItems.filter { it.kind != TrailTrackItemKind.DASH_PAD }.map { Triple(it.lane, it.arrivesAtMs, it.road) } +
                trail.coins.map { Triple(it.lane, it.arrivesAtMs, it.road) })
                .filter { ahead(it.second) in 200L..1_500L && trail.onPath(it.third, it.second) }.minByOrNull { it.second }
            val rowSoon = row != null && ahead(row.arrivesAtMs) < 1_300L
            val target: Any? = if (rowSoon) row?.arrivesAtMs else wanted?.first
            if (target != seen) {
                seen = target
                decideAt = now + 450L
                slip = random.nextFloat() > skill
            }
            val fork = trail.aim?.first?.takeIf { it.start - course * plan.metresPerMs < 40f }
            fun reach(lane: TrailLane) = if (trail.lanes.size == 3) lane.offset.toFloat()
                else lane.offset * tuned.runnerStepPercent / 200f
            if (now >= decideAt && !slip) goalX = when {
                fork != null && fork.kind != TrailSpecial.HIGH_ROAD -> ((fork.start / 50f).toInt() % 3 - 1).toFloat().let { if (fork.kind == TrailSpecial.FORK && it == 0f) 1f else it }
                rowSoon -> {
                    val free = trail.lanes.filter { lane -> blocked.none { it.lane == lane } }
                    if (blocked.any { it.kind == TrailObstacleKind.GAP }) goalX
                    else reach(free.firstOrNull { it == wanted?.first } ?: free.minBy { abs(reach(it) - x) })
                }
                wanted != null -> reach(wanted.first)
                else -> goalX
            }
            x += (goalX - x).coerceIn(-step / 400f, step / 400f)
            val mine = blocked.firstOrNull { it.blocks(trail.lane) }
            if (skill > 0f && row != null && mine != null && ahead(row.arrivesAtMs) in 100L..260L && now - jumpAt > 700L) {
                if (mine.kind == TrailObstacleKind.LOG || mine.kind == TrailObstacleKind.GAP) jumpAt = now
                if (mine.kind == TrailObstacleKind.VINE) duckUntil = now + 500L
            }
            if (skill > 0f && now - jumpAt > 700L && trail.trackItems.any {
                    it.kind == TrailTrackItemKind.SPRING && it.lane == trail.lane &&
                        ahead(it.arrivesAtMs) in 100L..260L && trail.onPath(it.road, it.arrivesAtMs)
                }) jumpAt = now
            if (skill > 0f && fork?.kind == TrailSpecial.HIGH_ROAD && fork.start - course * plan.metresPerMs in 0f..9f && now - jumpAt > 700L) jumpAt = now
            val up = ((now - jumpAt) / 400f).let { if (it < 0f || it > 1f) 0f else kotlin.math.sin(it * Math.PI.toFloat()) * 0.45f }
            val down = if (now < duckUntil) 0.3f else 0f
            if (skill > 0f && trail.heldPowerUp != null && now % 2_000L < step) trail.triggerPowerUp()
            trail.runnersMissingHearts = round.heartRecoveryEligible(listOf(0))
            trail.advance(step, Point(center.x + x * torso, center.y - (up - down) * torso))
            for (e in trail.events) {
                events += now to e
                if (e.type == TrailEventType.ROAD_TAKEN) e.road?.let(roads::add)
            }
            val hits = trail.runners.sumOf { it.collisions }
            round.advance(GameSummary("Playing", 1, listOf(0), hits, mapOf(0 to hits), objective = 0), step)
        }

        fun count(type: TrailEventType) = events.count { it.second.type == type }
        val summary get() = "${stage.label} seed: ${trail.courseMs}/$actMs, ${count(TrailEventType.HIT)} hits, $hearts hearts left, roads $roads, " + TrailEventType.entries.filter { count(it) > 0 }.joinToString { "$it ${count(it)}" }
    }

    /** Rounding once put the next row back into the fork it had just left, and the round filled that fork until the memory was full. */
    @Test
    fun everyRoundGoesOnAfterItsForks() {
        for (seed in 1..150) {
            val act = Act(TrailStage(TrailZone.running[seed % TrailZone.running.size], 1 + seed % 2), seed = seed, skill = -1f, step = 50L).apply { play() }
            assertTrue(act.summary, act.trail.finishAt != null)
        }
    }

    @Test
    fun everyKindOfActCanBeWonAndIsNotWonByStandingStill() {
        for (zone in TrailZone.running) for (act in 1..3) for (level in GameDifficulty.entries) {
            val played = Act(TrailStage(zone, act), level = level).apply { play() }
            assertTrue(played.summary, played.won)
        }
        // And with the fewest hearts a family has set.
        for (act in 1..3) for (level in GameDifficulty.entries) {
            val few = Act(TrailStage(TrailZone.COPPER_MINE, act), level = level, base = settings.copy(mistakeLimit = 5, hazardPracticeSeconds = 10))
                .apply { play() }
            assertTrue(few.summary, few.won)
        }
        // Someone who does the wrong thing every other time still gets through on the middle setting.
        for (act in 1..3) {
            val slow = Act(TrailStage(TrailZone.SKY_SANCTUARY, act), skill = 0.5f).apply { play() }
            assertTrue(slow.summary, slow.won)
        }
        for (act in 1..3) {
            val idle = Act(TrailStage(TrailZone.EMERALD_COAST, act), skill = -1f).apply { play() }
            assertTrue(idle.summary, !idle.won)
        }
    }

    @Test
    fun threeLaneRacesRemainPlayableAfterChangingTheSetting() {
        val classic = settings.copy(mechanics = settings.mechanics.copy(runnerLanes = 3))
        for (zone in TrailZone.running) {
            val played = Act(TrailStage(zone, 1), base = classic).apply { play() }
            assertEquals(TrailLane.classic, played.trail.lanes)
            assertTrue(played.summary, played.won)
        }
    }

    @Test
    fun theShortestStormBeaconCanFinishFromTheCheckpoint() {
        val shortest = settings.copy(runnerZoneMinutes = 3)
        val round = Act(TrailStage(TrailZone.TIDAL_ISLES, 3), checkpoint = true, skill = 1f, base = shortest)
        round.play()
        assertTrue(round.summary, round.won)
        assertEquals(round.actMs, round.trail.finishAt)
    }

    @Test
    fun islandRoutesRequireBothMovesAndKeepTheirOwnProgress() {
        val progress = GameProgressRepository()
        val coast = TrailStage.FIRST_ISLAND
        assertEquals(27, coast.index)
        assertEquals(24, TrailStage.FIRST_FLIGHT.index)
        assertEquals(coast, progress.worldStart(coast.zone).stage)
        progress.finishTrailStage(coast, 2)
        assertEquals(coast.next, progress.trailStart.stage)
        assertEquals(TrailStage.FIRST, progress.worldStart(TrailZone.EMERALD_COAST).stage)
        assertEquals(TrailStage.FIRST_FLIGHT, progress.worldStart(TrailZone.JETSTREAM).stage)
        for (n in 1..3) {
            val act = Act(TrailStage(TrailZone.TIDAL_ISLES, n), skill = 0f)
            val moves = mutableSetOf<TrailObstacleKind>()
            act.play { play ->
                for (o in play.trail.obstacles) if (o.fullWidth) {
                    assertTrue(TrailLane.entries.all(o::blocks))
                    moves += o.kind
                }
                moves.size == 2
            }
            assertEquals(setOf(TrailObstacleKind.LOG, TrailObstacleKind.VINE), moves)
        }
    }

    @Test
    fun runningOverASpringCollectsTheWholeArcOnceAtEveryPace() {
        for (lanes in listOf(TrailLane.classic, TrailLane.wide)) for (step in listOf(8L, 16L, 33L)) {
            for (pace in listOf(.72f, 1f, 1.65f)) {
                val plan = TrailPlan(7, .03f, 800f, 0f, 250f, lanes = lanes)
                val trail = TrailDashLogic(2000, 1400, .55f, .25f, 600, Random(13),
                    enableAdvancedFeatures = true, plan = plan, paceScale = pace, obstaclePercent = 0)
                trail.calibrate(center, torso)
                while (trail.trackItems.none { it.kind == TrailTrackItemKind.SPRING }) {
                    check(trail.courseMs < 120_000)
                    trail.advance(step, center)
                }
                val pad = trail.trackItems.first { it.kind == TrailTrackItemKind.SPRING }
                val x = center.x + pad.lane.offset * .55f * torso / (lanes.size / 2)
                val arc = trail.coins.filter { it.elevated && it.lane == pad.lane &&
                    it.arrivesAtMs in pad.arrivesAtMs..pad.arrivesAtMs + TrailDashLogic.SPRING_MS }
                assertEquals(7, arc.size)
                var launches = 0
                var pickups = 0
                val end = pad.arrivesAtMs + TrailDashLogic.SPRING_MS
                while (trail.courseMs < end) {
                    val previous = trail.courseMs
                    trail.advance(step, Point(x, center.y))
                    launches += trail.events.count { it.type == TrailEventType.SPRING }
                    if (previous < pad.arrivesAtMs && trail.courseMs >= pad.arrivesAtMs) {
                        assertEquals(pad.lane, trail.lane)
                        assertEquals("lanes=${lanes.size} dt=$step pace=$pace", 1, launches)
                    }
                    if (arc.any { it.arrivesAtMs > previous && it.arrivesAtMs <= trail.courseMs }) {
                        assertTrue(trail.events.any { it.type == TrailEventType.COIN && it.lane == pad.lane })
                        val fraction = (trail.courseMs - pad.arrivesAtMs).toFloat() / TrailDashLogic.SPRING_MS
                        assertEquals(fraction, trail.jumpProgress, .002f)
                        pickups++
                    }
                }
                assertEquals(1, launches)
                assertEquals(7, pickups)
                assertTrue(trail.jumpProgress >= 1f)
            }
        }
    }

    @Test
    fun springNeedsTheRightLaneAndNeverRelaunchesAnEarlyJump() {
        for (auto in listOf(true, false)) for (jump in listOf(true, false)) for (match in listOf(true, false)) {
            val plan = TrailPlan(7, .03f, 800f, 0f, 250f)
            val trail = TrailDashLogic(2000, 1400, .55f, .25f, 600, Random(13),
                enableAdvancedFeatures = true, plan = plan, obstaclePercent = 0,
                jumpRules = settings.mechanics.copy(runnerAutoSpring = auto))
            trail.calibrate(center, torso)
            while (trail.trackItems.none { it.kind == TrailTrackItemKind.SPRING }) {
                check(trail.courseMs < 120_000)
                trail.advance(16, center)
            }
            val pad = trail.trackItems.first { it.kind == TrailTrackItemKind.SPRING }
            val lane = if (match) pad.lane else trail.lanes.first { it != pad.lane }
            var launches = 0
            var hops = 0
            val r = trail.runners.single()
            while (trail.courseMs < pad.arrivesAtMs + TrailDashLogic.SPRING_MS) {
                val early = jump && pad.arrivesAtMs - trail.courseMs in 10L..240L
                val before = r.jumpStartedAtMs
                trail.advance(16L, Point(center.x + lane.offset * torso, center.y - if (early) torso / 2 else 0f))
                if (r.jumpStartedAtMs != before) hops++
                launches += trail.events.count { it.type == TrailEventType.SPRING }
            }
            assertEquals(if (match && (auto || jump)) 1 else 0, launches)
            assertEquals(if (jump || auto && match) 1 else 0, hops)
            assertTrue(trail.jumpProgress >= 1f)
        }
    }

    @Test
    fun anActIsFullOfForksFlightsAndThingsThatHappen() {
        val act = Act(TrailStage(TrailZone.SKY_SANCTUARY, 1), step = 8L).apply { play() }
        // A run follows just one branch per fork. Check the roads actually offered by the course.
        val available = mutableSetOf<TrailRoadKind>()
        var at = 0f
        while (at < act.actMs * act.plan.metresPerMs) {
            val section = act.plan.after(at) ?: break
            available.addAll(section.roads.values)
            at = section.end
        }
        assertEquals(TrailRoadKind.entries.toSet(), available)
        assertTrue(act.summary, act.count(TrailEventType.ROAD_TAKEN) >= 6)
        for (type in listOf(TrailEventType.LAUNCH, TrailEventType.SPRING, TrailEventType.POT, TrailEventType.TURBO_READY)) assertTrue("$type: ${act.summary}", act.count(type) > 0)
        assertEquals(1, act.count(TrailEventType.CHECKPOINT))
        // Something new at least every few seconds.
        val times = act.events.map { it.first }
        assertTrue(times.zipWithNext().maxOf { (a, b) -> b - a } < 7_000L)
    }

    @Test
    fun theCheckpointStandsInTheMiddleOnAPlainRoadAndTheFinishAtTheEnd() {
        for (seed in 1..6) {
            val act = Act(TrailStage(TrailZone.EMERALD_COAST, 2), seed = seed)
            var stood: Long? = null
            var sightAhead = 0f
            act.play {
                it.trail.checkpointAt?.let { at ->
                    if (stood == null) sightAhead = (at - it.trail.courseMs) * it.plan.metresPerMs
                    assertTrue(stood == null || stood == at)
                    stood = at
                }
                false
            }
            assertEquals(1, act.count(TrailEventType.CHECKPOINT))
            assertEquals(act.actMs / 2, stood)
            assertTrue("The arch pops up $sightAhead m ahead", sightAhead > TrailWorld.VIEW_AHEAD)
            assertEquals(null, act.plan.at(checkNotNull(stood) * act.plan.metresPerMs))
            val finish = checkNotNull(act.trail.finishAt)
            assertEquals(null, act.plan.at(finish * act.plan.metresPerMs))
            assertEquals(act.actMs, finish)
            assertTrue(act.trail.courseMs - finish in 0..(act.step * 2))
        }
    }

    @Test
    fun aRoundFromTheCheckpointUsesTheSameLineAndDoesNotRepeatTheCheckpoint() {
        for (actNumber in 1..3) {
            val act = Act(TrailStage(TrailZone.EMERALD_COAST, actNumber), checkpoint = true)
            assertEquals(act.actMs / 2, act.trail.courseMs)
            act.play()
            assertTrue(act.trail.checkpointPassed)
            assertEquals(act.actMs, act.trail.finishAt)
            assertEquals(0, act.count(TrailEventType.CHECKPOINT))
        }
    }

    @Test
    fun theSideOfTheRunnerPicksTheRoadAndAJumpTheHighOne() {
        for (kind in listOf(TrailSpecial.FORK, TrailSpecial.TRIPLE, TrailSpecial.HIGH_ROAD)) for (side in -1..1) for (jump in listOf(false, true)) {
            val plan = TrailPlan(2, 0.03f, 150f, 200f, 270f)
            val fork = checkNotNull(plan.after(0f) { it.kind == kind })
            val start = (fork.start / 0.03f).toLong() - 3_000L
            val trail = TrailDashLogic(
                3000, 1800, 0.55f, 0.25f, 600, Random(3), enableAdvancedFeatures = true, stage = TrailStage.FIRST, actMs = 100_000_000L, startMs = start, plan = plan,
            )
            trail.calibrate(center, torso)
            while (trail.courseMs * 0.03f < fork.start + 6f) {
                val left = fork.start - trail.courseMs * 0.03f
                val lift = if (jump && left < 8f) 0.45f * torso else 0f
                trail.advance(16L, Point(center.x + side * torso * 0.8f, center.y - lift))
            }
            val expected = when (kind) {
                TrailSpecial.TRIPLE -> TrailRoad.entries[side + 1]
                TrailSpecial.HIGH_ROAD -> if (jump) fork.sky else TrailRoad.MAIN
                else -> if (side > 0) TrailRoad.RIGHT else TrailRoad.LEFT
            }
            assertEquals("$kind side $side jump $jump", expected, trail.road)
        }
    }

    @Test
    fun chooseAnyWorldAndContinueItsThreeActsWithIndependentStarsAndCheckpoints() {
        val progress = GameProgressRepository()
        val first = TrailStage.FIRST
        assertEquals(TrailStart(first), progress.trailStart)
        for (world in TrailZone.entries) {
            val start = progress.worldStart(world)
            assertEquals(TrailStart(TrailStage(world, 1)), start)
            progress.saveTrailStart(start.copy(checkpoint = true, done = world.ordinal + 1))
        }
        for (zone in TrailZone.entries.reversed()) {
            val start = progress.worldStart(zone)
            assertTrue(start.checkpoint)
            assertEquals(zone.ordinal + 1, start.done)
            for (act in 1..TrailStage.ACTS) {
                val stage = TrailStage(zone, act)
                assertEquals(stage, progress.worldStart(zone).stage)
                progress.finishTrailStage(stage, 3)
                assertFalse(progress.trailStart.checkpoint)
                assertEquals(0, progress.trailStart.done)
                assertEquals(3, progress.trailStars(stage))
                assertEquals(zone, progress.trailStart.stage.zone)
            }
            assertEquals(1, progress.worldStart(zone).stage.act)
            assertTrue(TrailStage(zone, 3).nextInWorld == null)
        }
        progress.finishTrailStage(first, 1)
        assertEquals("Stars are never lost", 3, progress.trailStars(first))
        assertEquals("3-2", TrailStage.at(7).label.map { if (it in '۰'..'۹') '0' + (it - '۰') else it }.joinToString(""))
    }
}
