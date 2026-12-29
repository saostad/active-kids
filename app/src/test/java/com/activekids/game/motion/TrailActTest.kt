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
        val stage: TrailStage, checkpoint: Boolean = false, done: Int = 0, seed: Int = 5, val skill: Float = 0.85f, level: GameDifficulty = GameDifficulty.MEDIUM,
        val step: Long = 16L, base: AppSettings = settings,
    ) {
        val tuned = base.withDifficulty(GameKind.TRAIL_DASH, level).effectiveFor(GameKind.TRAIL_DASH)
        val seconds = TrailStage.actSeconds(base)
        val goal = stage.goal(tuned, level, seconds)
        val actMs = seconds * 1000L
        private val random = Random(seed)
        private val mpm = tuned.runnerSpeedKmh / 3_600f
        private val every = tuned.runnerSpecialSeconds * 1000f * mpm
        private val startMs = if (checkpoint) actMs / 2 else 0L
        val plan = TrailPlan(seed, mpm, (startMs + 3_000f) * mpm + every * 0.8f, every, tuned.runnerBranchSeconds * 1000f * mpm, stage.zone, stage.act)
        val trail = TrailDashLogic(
            approachMs = (tuned.runnerApproachSeconds * 1000f).toLong(), spacingMs = (tuned.runnerSpacingSeconds * 1000f).toLong(),
            stepFraction = tuned.runnerStepPercent / 100f, jumpFraction = tuned.runnerJumpPercent / 100f, jumpMs = (tuned.runnerJumpSeconds * 1000f).toLong(),
            random = Random(seed), enableAdvancedFeatures = true, stage = stage, actMs = actMs, startMs = startMs, doneBefore = done,
            speedGain = tuned.runnerSpeedGainPercent / 100f, plan = plan, nearMissMs = tuned.runnerNearMissMs.toLong(),
            heartIntervalMs = tuned.runnerHeartIntervalSeconds * 1000L, heartProtectionMs = tuned.heartRecoveryMs,
            crossTrackExtraMs = (tuned.runnerCrossTrackExtraSeconds * 1000f).toLong(),
        ).apply { calibrate(center, torso) }
        val events = ArrayList<Pair<Long, TrailEvent>>()
        val roads = HashSet<TrailRoadKind>()
        /** The hearts, counted by the same rules as in a real round. */
        private val round = ObjectiveLogic(GameKind.TRAIL_DASH.roundGoal(base.withDifficulty(GameKind.TRAIL_DASH, level), actMs).copy(target = goal))
        val hearts get() = checkNotNull(round.remainingMistakes)
        val won get() = trail.missionDone >= goal && hearts > 0
        private var x = 0f
        private var goalX = 0f
        private var decideAt = 0L
        private var jumpAt = Long.MIN_VALUE / 2
        private var duckUntil = 0L
        private var seen: Any? = null
        private var slip = false

        fun play(until: (Act) -> Boolean = { false }) {
            while (trail.elapsedMs < actMs && !until(this)) tick()
        }

        private fun tick() {
            val now = trail.elapsedMs
            val course = trail.courseMs
            fun ahead(at: Long) = ((at - course) / trail.courseRate).toLong()
            val row = trail.obstacles.firstOrNull { it.arrivesAtMs > course && trail.onPath(it.road, it.arrivesAtMs) }
            val blocked = if (row == null) emptyList() else trail.obstacles.filter { it.arrivesAtMs == row.arrivesAtMs && it.road == row.road }
            // Whoever has to free animals goes for the animal, not for the coins beside it.
            val friend = trail.trackItems.firstOrNull { it.kind == TrailTrackItemKind.FRIEND && ahead(it.arrivesAtMs) in 200L..1_500L && trail.onPath(it.road, it.arrivesAtMs) }
            val wanted = friend?.let { Triple(it.lane, it.arrivesAtMs, it.road) } ?: (trail.trackItems.filter { it.kind != TrailTrackItemKind.DASH_PAD }.map { Triple(it.lane, it.arrivesAtMs, it.road) } +
                trail.coins.map { Triple(it.lane, it.arrivesAtMs, it.road) })
                .filter { ahead(it.second) in 200L..1_500L && trail.onPath(it.third, it.second) }.minByOrNull { it.second }
            val rowSoon = row != null && ahead(row.arrivesAtMs) < 1_300L && (friend == null || friend.arrivesAtMs > row.arrivesAtMs - 500L)
            val target: Any? = if (rowSoon) row?.arrivesAtMs else wanted?.first
            if (target != seen) {
                seen = target
                decideAt = now + 450L
                slip = random.nextFloat() > skill
            }
            val fork = trail.aim?.first?.takeIf { it.start - course * plan.metresPerMs < 40f }
            if (now >= decideAt && !slip) goalX = when {
                fork != null && fork.kind != TrailSpecial.HIGH_ROAD -> ((fork.start / 50f).toInt() % 3 - 1).toFloat().let { if (fork.kind == TrailSpecial.FORK && it == 0f) 1f else it }
                rowSoon -> {
                    val free = TrailLane.entries.filter { lane -> blocked.none { it.lane == lane } }
                    if (blocked.any { it.kind == TrailObstacleKind.GAP }) goalX
                    else (free.firstOrNull { it == wanted?.first } ?: free.minBy { abs(it.ordinal - 1f - x) }).ordinal - 1f
                }
                wanted != null -> wanted.first.ordinal - 1f
                else -> goalX
            }
            x += (goalX - x).coerceIn(-step / 400f, step / 400f)
            val mine = blocked.firstOrNull { it.blocks(trail.lane) }
            if (skill > 0f && row != null && mine != null && ahead(row.arrivesAtMs) in 100L..260L && now - jumpAt > 700L) {
                if (mine.kind == TrailObstacleKind.LOG || mine.kind == TrailObstacleKind.GAP) jumpAt = now
                if (mine.kind == TrailObstacleKind.VINE) duckUntil = now + 500L
            }
            if (skill > 0f && fork?.kind == TrailSpecial.HIGH_ROAD && fork.start - course * plan.metresPerMs in 0f..9f && now - jumpAt > 700L) jumpAt = now
            val up = ((now - jumpAt) / 400f).let { if (it < 0f || it > 1f) 0f else kotlin.math.sin(it * Math.PI.toFloat()) * 0.45f }
            val down = if (now < duckUntil) 0.3f else 0f
            if (trail.heldPowerUp != null && now % 2_000L < step) trail.triggerPowerUp()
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
        val summary get() = "${stage.label} seed: ${trail.missionDone}/$goal, ${count(TrailEventType.HIT)} hits, $hearts hearts left, roads $roads, " + TrailEventType.entries.filter { count(it) > 0 }.joinToString { "$it ${count(it)}" }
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
            val played = Act(TrailStage(zone, act), level = level).apply { play { it.stage.mission == TrailMission.BOSS && it.trail.missionDone >= it.goal } }
            assertTrue(played.summary, played.won)
        }
        // And with the fewest hearts a family has set.
        for (act in 1..3) for (level in GameDifficulty.entries) {
            val few = Act(TrailStage(TrailZone.COPPER_MINE, act), level = level, base = settings.copy(mistakeLimit = 5, hazardPracticeSeconds = 10))
                .apply { play { it.stage.mission == TrailMission.BOSS && it.trail.missionDone >= it.goal } }
            assertTrue(few.summary, few.won)
        }
        // Someone who does the wrong thing every other time still gets through on the middle setting.
        for (act in 1..3) {
            val slow = Act(TrailStage(TrailZone.SKY_SANCTUARY, act), skill = 0.5f).apply { play { it.stage.mission == TrailMission.BOSS && it.trail.missionDone >= it.goal } }
            assertTrue(slow.summary, slow.won)
        }
        for (act in 1..3) {
            val idle = Act(TrailStage(TrailZone.EMERALD_COAST, act), skill = -1f).apply { play() }
            assertTrue(idle.summary, idle.trail.missionDone < idle.goal)
        }
    }

    @Test
    fun theShortestStormBeaconCanFinishFromTheCheckpoint() {
        val shortest = settings.copy(runnerZoneMinutes = 3)
        val round = Act(TrailStage(TrailZone.TIDAL_ISLES, 3), checkpoint = true, skill = 1f, base = shortest)
        round.play()
        assertTrue(round.summary, round.won)
        assertEquals(shortest.runnerBossHits, round.count(TrailEventType.BOSS_HURT))
        assertEquals(1, round.count(TrailEventType.BOSS_DOWN))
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
    fun anActIsFullOfForksFlightsAndThingsThatHappen() {
        val act = Act(TrailStage(TrailZone.SKY_SANCTUARY, 1), step = 8L).apply { play() }
        assertEquals(TrailRoadKind.entries.toSet(), act.roads)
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
            val passed = act.events.single { it.second.type == TrailEventType.CHECKPOINT }.first
            assertTrue("$passed", abs(passed - act.actMs / 2) < 14_000L)
            assertTrue("The arch pops up $sightAhead m ahead", sightAhead > TrailWorld.VIEW_AHEAD)
            assertEquals(null, act.plan.at(checkNotNull(stood) * act.plan.metresPerMs))
            val finish = checkNotNull(act.trail.finishAt)
            assertEquals(null, act.plan.at(finish * act.plan.metresPerMs))
            assertTrue("${finish - act.trail.courseMs}", abs(finish - act.trail.courseMs) < 9_000L)
        }
    }

    @Test
    fun aRoundFromTheCheckpointKeepsWhatWasDone() {
        val act = Act(TrailStage(TrailZone.EMERALD_COAST, 1), checkpoint = true, done = 70)
        assertEquals(70, act.trail.missionDone)
        assertEquals(act.actMs / 2, act.trail.elapsedMs)
        act.play { it.trail.elapsedMs > it.actMs / 2 + 20_000L }
        assertTrue(act.trail.missionDone > 70)
        assertTrue(act.trail.checkpointPassed)
        assertEquals(70, act.trail.doneAtCheckpoint)
        assertEquals(0, act.count(TrailEventType.CHECKPOINT))
    }

    @Test
    fun theBossComesAfterTheCheckpointAndLeavesOneLaneOpen() {
        val act = Act(TrailStage(TrailZone.LANTERN_HARBOR, 3))
        act.play {
            if (it.trail.boss != null) it.trail.obstacles.groupBy { o -> o.arrivesAtMs }.values.forEach { row -> assertTrue(row.size <= 2) }
            it.trail.missionDone >= it.goal
        }
        val order = act.events.map { it.second.type }.filter { it in setOf(TrailEventType.CHECKPOINT, TrailEventType.BOSS_APPEARS, TrailEventType.BOSS_DOWN) }
        assertEquals(listOf(TrailEventType.CHECKPOINT, TrailEventType.BOSS_APPEARS, TrailEventType.BOSS_DOWN), order)
        assertEquals(settings.runnerBossHits, act.count(TrailEventType.BOSS_HURT))
    }

    @Test
    fun twoRunnersInOneLaneHitTheBossOnceWithOneOrb() {
        val trail = TrailDashLogic(
            3000, 1800, 0.55f, 0.25f, 600, Random(3), enableAdvancedFeatures = true, stage = TrailStage(TrailZone.EMERALD_COAST, 3), actMs = 240_000L, startMs = 120_000L,
            plan = TrailPlan(2, 0.03f, 5_000f, 0f, 270f),
        )
        var lane = 1
        var hits = 0
        while (hits < 3 && trail.elapsedMs < 240_000L) {
            trail.trackItems.firstOrNull { it.kind == TrailTrackItemKind.ORB }?.let { lane = it.lane.ordinal }
            val at = Point(center.x + (lane - 1) * torso * 0.8f, center.y)
            fun arm(side: Float) = Arm(Point(at.x + side * 90f, at.y - torso), Point(at.x + side * 130f, at.y))
            val pose = MotionPose(arm(-1f), arm(1f), at, torso)
            trail.advancePlayers(16L, mapOf(0 to pose, 1 to pose))
            val now = trail.events.count { it.type == TrailEventType.BOSS_HURT }
            assertTrue("$now hits at once", now <= 1)
            hits += now
        }
        assertEquals(3, hits)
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
