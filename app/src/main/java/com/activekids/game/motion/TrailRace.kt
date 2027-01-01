package com.activekids.game.motion

import com.activekids.game.GameKind
import com.activekids.game.HeartPool
import com.activekids.settings.GameDifficulty
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import com.activekids.settings.AppSettings
import kotlin.math.abs
import kotlin.random.Random

/** Start, checkpoint and finish share a single distance scale. A resumed jet starts at local zero. */
internal class RaceCourse(val length: Float, val offset: Float = 0f, val flying: Boolean = false) {
    val finish = length - offset
    fun progress(distance: Float) = ((distance + offset) / length).coerceIn(0f, 1f)
    fun remaining(distance: Float) = (finish - distance).coerceAtLeast(0f)
    companion object {
        fun ground(actMs: Long, rate: Float) = RaceCourse(actMs * rate)
        fun flight(actMs: Long, startMs: Long, rules: AppSettings): RaceCourse {
            val rate = rules.jetSpeedKmh / 3600f
            return RaceCourse(actMs * rate, startMs * rate, flying = true)
        }
    }
}


internal interface TrailRacer {
    val slot: Int
    val character: TrailCharacter
    val computer: TrailComputer?
    val distance: Float
    val momentum: TrailMomentum
    val points: Int
    val out: Boolean
    val away: Boolean
    var finishTimeMs: Double?
    val running get() = !out && !away
    val racing get() = running && finishTimeMs == null
    val blastProgress: Float get() = when (this) {
        is TrailRun -> if (runner.knockedBy?.explosive == true) runner.knockPhase else 1f
        is TrailFlightRun -> blastPhase
        else -> 1f
    }
    val draftSide: Float get() = when (this) {
        is TrailRun -> runner.visualLaneOffset * TrailWorld.LANE / TrailSection.LANE_LINE
        is TrailFlightRun -> race.position / JetstreamRace.WING_RADIUS
        else -> 0f
    }
    fun samePath(other: TrailRacer) = when (this) {
        is TrailRun -> other is TrailRun && trail.road == other.trail.road && piloting == other.piloting &&
            trail.flying == other.trail.flying && (trail.jumpProgress < 1f) == (other.trail.jumpProgress < 1f) && !runner.ducking &&
            !other.runner.ducking && runner.knockedMs <= 0L && other.runner.knockedMs <= 0L
        is TrailFlightRun -> other is TrailFlightRun && race.road == other.race.road &&
            race.sector == other.race.sector && moves.airborne == other.moves.airborne && moves.diving == other.moves.diving
        else -> false
    }
    val tag get() = if (computer == null) AppLocale.playerTag(slot) else tr("CPU", "ربات") + AppLocale.num(slot)
}

internal class TrailRace<R : TrailRacer>(
    private val rules: AppSettings, private val seed: Int, private val durationMs: Long, val course: RaceCourse,
    private val boardingMs: Long = 0L,
    private val difficulty: GameDifficulty = rules.difficultyFor(GameKind.TRAIL_DASH.name),
    private val leadCharacter: TrailCharacter = TrailCharacter.DASH,
) {
    val humans = linkedMapOf<Int, R>()
    val banter = TrailBanter(rules, course.flying, seed)
    val computers = linkedMapOf<Int, R>()
    private var humanSlots = emptySet<Int>()
    var places: List<R> = emptyList()
        private set

    // A missing person's run remains theirs, including its hearts and inventory. Only fill unclaimed slots.
    fun fill(create: (Int, TrailComputer) -> R, retire: (Int) -> Unit) {
        if (humans.isEmpty() || humanSlots == humans.keys) return
        humanSlots = humans.keys.toSet()
        val wanted = TrailCharacter.entries.indices.filter { it !in humanSlots }
            .take((rules.runnerRaceSize - humans.size).coerceAtLeast(0))
        for (slot in computers.keys - wanted.toSet()) {
            computers.remove(slot)
            targetedUntil[slot] = 0L
            aimedAt[slot] = 0
            lastOpponent.remove(slot)
            lastOpponent.values.removeAll { it == slot }
            if (lastVictim == slot) lastVictim = null
            retire(slot)
        }
        for (slot in wanted) computers.getOrPut(slot) {
            create(slot, TrailComputer(slot, rules, seed, durationMs, boardingMs, difficulty, leadCharacter.forRunner(slot), course.flying))
        }
    }

    // Only launches change target history. An opponent first duels another computer, then
    // switches rivals. Never send two consecutive computer shots at the same person in a pack.
    private val lastOpponent = mutableMapOf<Int, Int>()
    private var lastVictim: Int? = null
    private var launches = 0
    private val aimedAt = IntArray(TrailCharacter.entries.size)
    private val targetedUntil = LongArray(TrailCharacter.entries.size)
    // A human has one shared cooldown across all opponents, even after a successful dodge.
    private val traffic = TrailTraffic.density(rules)
    private val targetRest = maxOf((rules.runnerThrowSeconds + rules.runnerKnockSafeSeconds) * 1000f,
        rules.runnerThrowEverySeconds * 1000f * GameDifficulty.HARD.goalMultiplier / difficulty.goalMultiplier)
    private val practiceMs = minOf(rules.hazardPracticeSeconds * 1000L, durationMs / 2)
    private var timeMs = 0L
    val racingMs get() = (timeMs - boardingMs).coerceAtLeast(0L)

    private val before = FloatArray(TrailCharacter.entries.size)
    val humanFinish get() = places.firstOrNull { it.computer == null && it.running && it.finishTimeMs != null }

    /** Snapshot after joining, before moving. Compare actual crossing times even within a single tick. */
    fun advance(dtMs: Long) {
        val ahead = places.firstOrNull { it.running }?.distance ?: 0f
        fun prepare(racer: R) {
            before[racer.slot] = racer.distance
            if (!racer.racing) return
            val row = if (racer is TrailFlightRun) rules.jetSpacingMeters
                else rules.runnerSpacingSeconds * rules.runnerSpeedKmh / 3.6f
            racer.momentum.trailing = minOf(course.finish, ahead) - racer.distance > row
        }
        humans.values.forEach(::prepare)
        computers.values.forEach(::prepare)
        timeMs += dtMs
    }

    /** Look up the nearest rider on this branch before anyone moves. A split road,
     * a different flight sector or a lost player immediately breaks the match. */
    fun draft(active: List<R>, dtMs: Long) {
        if (rules.mechanics.runnerDraftSeconds == 0f) return
        for (racer in active) {
            if (!racer.racing) continue
            val jet = racer is TrailFlightRun
            val speed = if (jet) rules.jetSpeedKmh else rules.runnerSpeedKmh.toFloat()
            val gap = rules.mechanics.runnerDraftGap * speed / 3.6f
            val side = racer.draftSide
            var nearest: R? = null
            var closest = gap
            var stillAhead = false
            for (other in active) {
                if (other === racer || !other.racing) continue
                val ahead = other.distance - racer.distance
                if (ahead <= 0f || ahead > gap || !racer.samePath(other)) continue
                if (other === racer.momentum.following) stillAhead = true
                if (ahead <= closest && abs(side - other.draftSide) < 1f) {
                    closest = ahead
                    nearest = other
                }
            }
            racer.momentum.follow(dtMs, nearest, side, stillAhead)
        }
    }

    fun crossLine(dtMs: Long) {
        fun check(racer: R) {
            if (!racer.racing || racer.distance < course.finish) return
            val start = before[racer.slot]
            if (racer.distance <= start) return
            val fraction = ((course.finish - start).toDouble() / (racer.distance - start)).coerceIn(0.0, 1.0)
            racer.finishTimeMs = timeMs - dtMs + fraction * dtMs
        }
        humans.values.forEach(::check)
        computers.values.forEach(::check)
        standings()
        banter.afterStep(places, racingMs, humanFinish != null)
    }

    fun target(from: R, open: List<R>): R? {
        // Let racers settle after a sector change and see the flag on the last straight.
        val cruising = if (from is TrailFlightRun) rules.jetSpeedKmh else rules.runnerSpeedKmh.toFloat()
        val windup = rules.runnerThrowSeconds * cruising / 3.6f
        if (from.computer != null && (course.remaining(from.distance) <= windup ||
                abs(from.distance + course.offset - course.length / 2f) <= windup)) return null
        val candidates = if (from.computer == null) open else {
            val previous = lastOpponent[from.slot]
            val pack = computers.values.any { it !== from && it.racing }
            val field = places.count { it.racing }
            // Keep distant exchanges between rivals. Only challenge a human in
            // the same group, within the distance covered during a dodge.
            val close = cruising * TrailIncoming.LOCK_MS / 3600f * (traffic / 100f)
            // An opening duel must actually launch at a rival, even if all bots are
            // currently protected. A failed lookup cannot funnel a volley at a child.
            val available = open.filter { other ->
                other !== from && other.racing && (other.computer != null ||
                    timeMs >= targetedUntil[other.slot] && (!pack || previous != null && !inPractice() &&
                        other.slot != lastVictim && abs(other.distance - from.distance) <= close &&
                        aimedAt[other.slot] * field < launches))
            }
            val varied = available.filter { it.slot != previous }.ifEmpty { available }
            // Prefer a duel on this branch when opponents take different roads.
            val nearby = varied.filter { other ->
                when {
                    from is TrailRun && other is TrailRun -> from.trail.road == other.trail.road && from.piloting == other.piloting
                    from is TrailFlightRun && other is TrailFlightRun -> from.race.road == other.race.road
                    else -> false
                }
            }.ifEmpty { varied }
            // Return a rival's fire when possible. Rotation still rules out a
            // repeating pair, and this preference never bypasses human cover.
            if (traffic == 100) nearby else nearby.filter {
                it.computer != null && lastOpponent[it.slot] == from.slot
            }.ifEmpty { nearby }
        }
        return candidates.filter { it.distance >= from.distance }.minByOrNull { it.distance }
            ?: candidates.maxByOrNull { it.distance }
    }

    fun launched(from: R, to: R) {
        from.momentum.spend()
        val controller = from.computer ?: return
        controller.launched()
        launches++
        aimedAt[to.slot]++
        lastOpponent[from.slot] = to.slot
        lastVictim = to.slot
        // The eleven opponents share one rest period per human. Increasing the
        // pack's fire rate never shortens the window between attacks on a person.
        val pressure = computers.values.count { it.racing }.coerceAtLeast(1)
        targetedUntil[to.slot] = timeMs + (targetRest * kotlin.math.sqrt(pressure.toFloat())).toLong()
    }

    // An intercepted bomb still detonates in practice. It cannot penalize the child.
    fun inPractice() = timeMs < practiceMs

    fun standings() {
        places = (humans.values + computers.values).sortedWith(order)
    }

    fun rank(racer: R): Int = if (!racer.running || places.size <= 1) 0 else rankOf(places, racer)

    companion object {
        // Points, pickups and excess distance in the last frame never break a tie.
        private val order = compareBy<TrailRacer>({ !it.running }, { it.out },
            { it.finishTimeMs ?: Double.POSITIVE_INFINITY }, { if (it.finishTimeMs == null) -it.distance else 0f })
        fun rankOf(places: List<TrailRacer>, racer: TrailRacer) = 1 + places.count { order.compare(it, racer) < 0 }
    }
}

/**
 * One controller per opponent. It reads the approaching hazards and produces movement only.
 * Steering, takeoff, contact, pickups, boost and throws go through the same simulation as a person.
 */
internal class TrailComputer(
    private val slot: Int, private val rules: AppSettings, seed: Int, durationMs: Long, boardingMs: Long = 0L,
    difficulty: GameDifficulty = rules.difficultyFor(GameKind.TRAIL_DASH.name),
    private val character: TrailCharacter = TrailCharacter.DASH,
    flying: Boolean = false,
) {
    private val decisions = Random(seed xor (slot + 1).shl(16))
    private val defense = Random(seed xor (slot + 1).shl(20))
    private var threat: Any? = null
    private var spotted = false
    private val pool = HeartPool(rules.mistakeLimit)
    private val practiceMs = minOf(rules.hazardPracticeSeconds * 1000L, durationMs / 2)
    private var clock = 0L
    // Change the throttle, never the course seed, wall positions, race clock or collision rules.
    private val slowdown = 1f - rules.runnerComputerPacePercent / 100f
    private val cruise = when (difficulty) {
        GameDifficulty.EASY -> 1f - 2f * slowdown
        GameDifficulty.MEDIUM -> 1f - slowdown
        GameDifficulty.HARD -> 1f
    }
    // Spread a large pack around its chosen pace. No rubber banding or shared decisions.
    private val grid = if (flying) TrailLane.classic else TrailLane.course(rules.mechanics.runnerLanes)
    private val radius = grid.size / 2
    private val spread = if (rules.runnerRaceSize > TrailLane.classic.size + 1)
        (slot - rules.runnerRaceSize / 2f) / (rules.runnerRaceSize / 2f) else 0f
    val pace = (cruise + (1f - cruise) * spread).coerceAtMost(1f)
    private val effort = difficulty.goalMultiplier / GameDifficulty.HARD.goalMultiplier
    private val accuracy = rules.runnerComputerSkill * kotlin.math.sqrt(effort)
    private val style = rules.runnerStylePercent / 100f
    private fun affinity(tactic: TrailCharacter.Tactic) = if (character.tactic == tactic) style else 0f
    private val stride = rules.runnerStrideSeconds * 1000f / difficulty.goalMultiplier /
        (1f + style * (character.cadence - 1f))
    private val duel = rules.runnerRaceSize > 2
    private val interval = if (duel) rules.mechanics.runnerDuelSeconds else rules.runnerThrowEverySeconds.toFloat()
    // Spend part of the freed obstacle time on duels. Human target cooldown,
    // practice protection and the children's ammo settings remain independent.
    private val roadShare = if (duel) TrailTraffic.density(rules) / 100f else 1f
    private val pressure = (1f + roadShare) / 2f
    // Duelists pay for the shorter reload by watching the road less carefully.
    // The other tactics, weapon defence and the actual hit rules do not change.
    private val attention = accuracy * (1f - (1f - roadShare) * affinity(TrailCharacter.Tactic.DUEL))
    private val opening = (interval * 1000L / effort).toLong()
    private val reload = (opening * pressure).toLong()
    private var chasePickup = false
    private val boostChance = effort * effort * rules.jetBoostPercent / 100f
    private var boost = false
    private val jumpTime = rules.runnerJumpSeconds * 1000f
    private var step = 0f
    private var nextDecision = 0L
    private var target = 0f
    private var lastRow = Long.MIN_VALUE
    private var correct = true
    // Larger fields launch in rows. The distance to the first hazard bounds the grid.
    val row = if (rules.runnerRaceSize <= TrailLane.classic.size + 1) 0 else slot / grid.size
    private val preferredSide = (slot % grid.size).let { column ->
        val sign = if (column % 2 == 1) -1f else 1f
        sign * ((column + 1) / 2) / radius
    }
    // In a full grid even the back row gets to release a first weapon
    // before the front row's projectile arrives. Small fields keep their pace.
    private val volley = if (rules.runnerRaceSize > grid.size && pressure < 1f)
        minOf(opening, (rules.runnerThrowSeconds * 1000f).toLong()) else opening
    private var nextKick = boardingMs + volley * slot / rules.runnerRaceSize
    private var lateCorrection = false
    private var kickUntil = 0L
    private var previousPower = false
    val hearts get() = pool.remaining
    val canHeal get() = hearts in 1 until rules.mistakeLimit

    fun settle(dtMs: Long, mistakes: Int) {
        clock += dtMs
        pool.advance(mistakes, clock, rules.heartRecoveryMs, clock >= practiceMs)
    }

    // A roll belongs to an encounter, not a frame, so a faster screen offers no extra attempts.
    private fun readRow(id: Long, flying: Boolean = false) {
        if (id == lastRow) return
        lastRow = id
        val succeeds = decisions.nextInt(100) < attention
        lateCorrection = if (flying) !succeeds && decisions.nextInt(100) < attention else succeeds && decisions.nextFloat() > effort
        correct = succeeds && !lateCorrection
        chasePickup = decisions.nextFloat() < effort + (1f - effort) * affinity(TrailCharacter.Tactic.COLLECT)
        boost = correct && decisions.nextFloat() < boostChance * (1f + affinity(TrailCharacter.Tactic.SPRINT))
    }

    // A mistimed kick during a jump did not spend the weapon.
    fun launched() {
        // Spread shots within one stride. A high grid slot must not wait
        // several extra seconds every time it uses one weapon from its pack.
        val stagger = if (duel) slot.toFloat() / rules.runnerRaceSize else slot.toFloat()
        nextKick = clock + reload + (stride * stagger * (1f - affinity(TrailCharacter.Tactic.DUEL))).toLong()
    }

    // React once per projectile. Re-rolling every frame would make a miss almost impossible.
    private fun notices(shot: Any): Boolean {
        if (shot !== threat) {
            threat = shot
            spotted = defense.nextInt(100) < accuracy * rules.mechanics.runnerDodgePercent / 100f
        }
        return spotted
    }

    private fun kick(ready: Boolean, breaking: Boolean = false): Boolean {
        if ((breaking || ready && clock >= nextKick) && (kickUntil == 0L || clock >= kickUntil + stride)) {
            kickUntil = clock + (stride / 2).toLong()
        }
        return clock < kickUntil
    }

    fun run(run: TrailRun, dtMs: Long): MotionPose {
        val trail = run.trail
        val runner = run.runner
        fun until(at: Long) = (at - trail.courseMs) / trail.courseRate
        val row = trail.obstacles.firstOrNull { it.arrivesAtMs > trail.courseMs && trail.onPath(it.road, it.arrivesAtMs) }
        if (row != null) readRow(row.arrivesAtMs)
        val time = row?.let { until(it.arrivesAtMs) } ?: Float.POSITIVE_INFINITY
        val shot = trail.incoming.minByOrNull { it.arrivesAtMs }?.takeIf { until(it.arrivesAtMs) <= TrailIncoming.LOCK_MS && notices(it) }
        val fork = trail.aim?.first
        val toFork = fork?.let { (it.start - run.distance) * 3600f / rules.runnerSpeedKmh / trail.courseRate }
        val near = rules.runnerObstacleCueSeconds * 1000f
        if (clock >= nextDecision) {
            nextDecision = clock + (stride * .5f).toLong()
            val item = trail.trackItems.firstOrNull { until(it.arrivesAtMs) in 0f..near && trail.onPath(it.road, it.arrivesAtMs) }
            val coin = trail.coins.firstOrNull { until(it.arrivesAtMs) in 0f..near && trail.onPath(it.road, it.arrivesAtMs) }
            // Every lane has a box in a supply row. Keep racing for the nearest one
            // instead of having the entire field follow the first box in the list.
            val pick = if (chasePickup && correct) {
                if (item?.kind == TrailTrackItemKind.THROW) runner.lane else item?.lane ?: coin?.lane
            } else null
            target = when {
                toFork != null && toFork in 0f..near && fork.kind != TrailSpecial.HIGH_ROAD ->
                    when {
                        affinity(TrailCharacter.Tactic.EXPLORE) > 0f && fork.sky != null -> checkNotNull(fork.sky).ordinal - 1f
                        preferredSide == 0f && fork.kind == TrailSpecial.FORK -> -1f
                        else -> preferredSide
                    }
                row != null && time < maxOf(jumpTime, stride * 2) -> {
                    val blocked = trail.obstacles.filter { it.arrivesAtMs == row.arrivesAtMs && it.road == row.road }
                    val open = trail.lanes.filter { lane -> blocked.none { it.blocks(lane) } }
                    val lane = when {
                        !correct -> row.lane
                        open.isEmpty() -> runner.lane
                        pick in open -> checkNotNull(pick)
                        else -> open.minBy { abs(it.offset.toFloat() / radius - step) }
                    }
                    lane.offset.toFloat() / radius
                }
                pick != null -> pick.offset.toFloat() / radius
                else -> preferredSide
            }
        }
        if (shot?.kind == TrailThrow.BOMB) target = if (shot.lane.offset < 0) 1f else -1f
        val turn = dtMs / stride
        step += (target - step).coerceIn(-turn, turn)
        val obstacle = row?.takeIf { (correct || lateCorrection && time <= jumpTime * effort / 2) && time <= jumpTime / 2 }?.let {
            trail.obstacles.firstOrNull { o -> o.arrivesAtMs == it.arrivesAtMs && o.road == it.road && o.blocks(runner.lane) }?.kind
        }
        val dodge = shot?.takeIf { until(it.arrivesAtMs) <= jumpTime / 2 }?.kind?.escape ?: obstacle
        val jump = dodge == TrailObstacleKind.GAP || dodge == TrailObstacleKind.LOG ||
            (fork?.kind == TrailSpecial.HIGH_ROAD && toFork != null && toFork in 0f..jumpTime / 2)
        val use = runner.heldPowerUp != null && !previousPower
        previousPower = use
        // The pose helper also makes exaggerated test steps. In five-lane play a
        // half step must land exactly at the inside lane, not overshoot it.
        val travel = if (radius == 1) step else step * rules.runnerStepPercent / (100f + rules.runnerStepPercent)
        return pose(side = travel, up = jump, down = !jump && dodge == TrailObstacleKind.VINE, hand = use,
            boost = run.piloting && boost && hearts > 1,
            kick = kick(runner.heldThrow != null && trail.hasTarget && !jump && !runner.ducking))
    }

    fun fly(run: TrailFlightRun): MotionPose {
        val race = run.race
        val gate = race.checkpoint
        readRow(gate.toLong(), flying = true)
        val shot = run.moves.incoming?.takeIf { it.leftMs <= TrailIncoming.LOCK_MS && notices(it) }
        // A pilot who misread the approach can still recover inside the action window.
        // The late turn consumes time at normal steering speed and can miss the pickup line.
        if (race.actionTime && lateCorrection) correct = true
        val steering = when {
            shot?.kind == TrailThrow.BOMB -> if (shot.aim > 0f) -1f else 1f
            // A clear flyover is a chance to line up, not to steer around a
            // missing pillar. Keep a pilot's preferred side unless evading.
            race.openRow -> preferredSide
            !correct -> race.position
            race.triple && preferredSide == 0f -> 0f
            race.entry != null -> if (preferredSide == 0f) -1f else preferredSide
            race.obstacle == 0f -> if ((gate / 2 + slot) % 2 == 0) 1f else -1f
            else -> -kotlin.math.sign(race.obstacle)
        }
        val action = race.trick?.takeIf { correct && !race.activated && race.actionTime && shot == null }
        val up = shot?.kind == TrailThrow.BALL || action == FlightTrick.CLIMB || action == FlightTrick.RELAY
        val down = shot?.kind == TrailThrow.ROCKET || action == FlightTrick.DIVE
        val fire = kick(run.moves.held != null && run.moves.ready && race.trick != FlightTrick.BREAK && !up && !down,
            action == FlightTrick.BREAK)
        val accelerate = gate > 1 && boost && race.fuel > 0f && hearts > 1
        return pose(lean = steering * race.fullLean * (race.skimStart + 1f) / 2f, up = up,
            down = down, kick = fire, boost = accelerate)
    }

    /** A normalized body in game space. Never submitted to the camera tracker or the human roster. */
    fun pose(side: Float = 0f, lean: Float = 0f, up: Boolean = false, down: Boolean = false,
             kick: Boolean = false, hand: Boolean = false, boost: Boolean = false): MotionPose {
        val torso = 220f
        val x = 960f + side * torso * (1f + rules.runnerStepPercent / 100f)
        val rise = if (up) torso * (rules.runnerJumpPercent / 100f + .25f) else 0f
        val drop = if (down) torso * (rules.runnerDuckPercent / 100f + .24f) else 0f
        val y = 650f - rise + drop
        fun arm(sign: Float): Arm {
            val shoulder = Point(x + torso * (lean + sign * .3f), y - torso)
            val reach = if (boost) 1f + rules.jetArmReachPercent / 100f else .1f
            val wristY = if (hand) shoulder.y - torso else if (boost) shoulder.y else y
            return Arm(shoulder, Point(shoulder.x + sign * torso * reach, wristY))
        }
        fun leg(sign: Float): Leg {
            val foot = if (kick && sign > 0) torso * (rules.runnerKickPercent / 100f + .2f) else 0f
            val ankle = Point(x + sign * 50f, y + torso * 1.4f - drop - foot)
            return Leg(Point(x + sign * 40f, y), Point(x + sign * 45f, (y + ankle.y) / 2), ankle)
        }
        return MotionPose(arm(-1f), arm(1f), Point(x, y), torso, leg(-1f), leg(1f))
    }
}
