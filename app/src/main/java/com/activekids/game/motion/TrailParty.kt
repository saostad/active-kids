package com.activekids.game.motion

import com.activekids.game.GameSpace

/**
 * Everybody in a round of Trail Dash: who is running, who has stepped out, who is in front, and which part of the
 * screen shows whom. Each has a [TrailRun] of their own.
 */
internal class TrailParty(val round: TrailRound, private val leadCharacter: TrailCharacter) {
    val race = TrailRace<TrailRun>(round.settings, round.seed, round.actMs - round.startMs, round.course, leadCharacter = leadCharacter)
    val runs = race.humans
    private val racers get() = runs.values + race.computers.values
    private class Bomb(val aimedAt: TrailRun, val shot: TrailIncoming, var remainingMs: Long)
    private val bombs = ArrayList<Bomb>()
    /** The players in the order they stand in, so everybody has the view on their own side. */
    private val order = ArrayList<Int>()
    private val stands = HashMap<Int, Float>()
    val screens = TrailScreens()
    var started = false
        private set
    private val lastPoses = LinkedHashMap<Int, MotionPose>()
    /** Who runs clearly in front. */
    var leader: Int? = null
        private set
    private var eliminated: Set<Int> = emptySet()

    val playing: List<TrailRun> get() = runs.values.filter { it.running }
    /** The leading human provides the starting position for late joins. */
    val first: TrailRun? get() = playing.maxByOrNull { it.trail.course } ?: runs.values.firstOrNull()

    /** The newest picture of the world, for every display to draw. Null until the round starts. */
    var picture: TrailPicture? = null
        private set
    var checkpointPassed = round.startMs > 0L
        private set

    /** Somebody runs and has been seen lately. */
    val anyoneSeen get() = runs.values.any { it.running && it.missingMs < TRACKING_GRACE_MS }

    fun eliminate(slots: Set<Int>) {
        val new = slots - eliminated
        eliminated = slots
        for ((slot, run) in runs) {
            run.trail.setEliminated(slots)
            if (slot in new) run.loseLastHeart()
        }
        race.standings()
    }

    private fun meet(slot: Int, pose: MotionPose, late: Boolean) {
        val ahead = first?.takeIf { late }
        val run = if (ahead == null) TrailRun(slot, leadCharacter.forRunner(slot), round)
        else TrailRun(slot, leadCharacter.forRunner(slot), round, ahead.trail.elapsedMs, ahead.trail.courseMs, ahead.trail.checkpointPassed)
        run.trail.calibrate(slot, pose)
        run.trail.runner(slot)?.eliminated = slot in eliminated
        runs[slot] = run
        if (!late) return
        run.begin()
        place(slot, pose)
    }

    /** Players keep their side of the screen; a new one goes between those they stand between. */
    private fun place(slot: Int, pose: MotionPose) {
        stands[slot] = pose.hipCenter.x
        order.remove(slot)
        order.add(order.indexOfFirst { (stands[it] ?: 0f) > pose.hipCenter.x }.takeIf { it >= 0 } ?: order.size, slot)
    }

    /** Notes who is there. False when the round has to wait. */
    fun gather(poses: Map<Int, MotionPose>, dtMs: Long): Boolean {
        if (!started) {
            if (poses.isEmpty()) return false
            for ((slot, pose) in poses) {
                lastPoses[slot] = pose
                val run = runs[slot]
                if (run == null) meet(slot, pose, late = false) else run.trail.calibrate(slot, pose)
                runs.getValue(slot).missingMs = 0L
            }
            val gone = runs.values.filter { it.slot !in poses }
            for (run in gone) {
                run.missingMs += dtMs
                if (run.missingMs > LEFT_BEFORE_START_MS) {
                    runs.remove(run.slot)
                    lastPoses.remove(run.slot)
                }
            }
            return true
        }

        val seen = poses.filterKeys { it !in eliminated }
        for ((slot, pose) in seen) {
            lastPoses[slot] = pose
            val run = runs[slot]
            if (run == null) {
                meet(slot, pose, late = true)
            } else {
                run.missingMs = 0L
                if (run.away) {
                    run.comeBack(pose, first?.trail?.elapsedMs ?: run.trail.elapsedMs)
                    place(slot, pose)
                }
            }
        }
        for (run in runs.values) {
            if (run.out || run.slot in seen) continue
            run.missingMs += dtMs
            // The others go on without them.
            if (!run.away && run.missingMs >= PLAYER_DROP_MS && seen.isNotEmpty()) run.away = true
        }
        return seen.isNotEmpty() || anyoneSeen
    }

    /** Moves everybody along. True when something happened that is worth the score sound. */
    fun advance(dtMs: Long, poses: Map<Int, MotionPose>): Boolean {
        if (race.humanFinish != null) return false
        if (!started) {
            started = true
            for (run in runs.values) place(run.slot, checkNotNull(lastPoses[run.slot]))
            runs.values.forEach { it.begin() }
        }
        val moving = runs.values.filter { it.running && (it.slot in poses || it.missingMs < TRACKING_GRACE_MS) }
        if (moving.isEmpty() || poses.isEmpty() || dtMs <= 0L) {
            runs.values.forEach { it.rest() }
            return false
        }
        race.fill({ slot, controller ->
            val own = TrailRound(round.settings, round.stage, round.actMs, round.startMs, round.seed,
                round.assets) {}
            val spacingMs = minOf(round.settings.runnerApproachSeconds / 4f, round.settings.runnerStrideSeconds / 2f) * 1000
            TrailRun(slot, leadCharacter.forRunner(slot), own,
                joinCourseMs = round.startMs + (controller.row * spacingMs).toLong(), computer = controller).also {
                it.trail.calibrate(slot, controller.pose())
            }
        }, { slot ->
            racers.forEach { it.trail.retireThrowsFrom(slot) }
            bombs.removeAll { it.shot.by == slot || it.aimedAt.slot == slot }
            if (leader == slot) leader = null
        })
        race.advance(dtMs)
        val opponents = race.computers.values.filter { it.racing }
        val active = moving + opponents
        for (run in runs.values) if (run.slot !in poses) run.momentum.clearDraft()
        race.draft(active.filter { it.computer != null || it.slot in poses }, dtMs)
        for (run in moving) run.attacks?.advance(dtMs, active)

        // Things to kick lie on the road only while somebody else runs along.
        for (run in active) run.trail.rivals = active.size > 1
        for (run in opponents) run.advance(dtMs, checkNotNull(run.computer).run(run, dtMs))
        for (run in moving) run.advance(dtMs, poses[run.slot] ?: lastPoses.getValue(run.slot))
        settleBombs(active, dtMs)
        passOnThrows(active)
        if (moving.any { it.trail.checkpointPassed }) checkpointPassed = true
        var scored = false
        for (run in runs.values) {
            if (run in moving) {
                scored = run.settle(dtMs) || scored
            } else {
                run.rest()
                run.idleMs += dtMs
                if (run.out) run.animate(dtMs)
            }
        }
        opponents.forEach { it.settle(dtMs) }
        race.crossLine(dtMs)
        followRace()
        show(dtMs)
        return scored
    }

    /** Things that were kicked go to a friend, and whoever hit gets the points. */
    private fun passOnThrows(moving: List<TrailRun>) {
        for (run in moving) for (ev in run.trail.events.toList()) {
            val kind = ev.throwable ?: continue
            when (ev.type) {
                TrailEventType.THROWN -> {
                    val to = target(run, moving)
                    if (to == null) {
                        run.runner.returnThrow(kind)
                        continue
                    }
                    val shot = to.trail.receive(kind, run.slot, run.trail.course, run.runner.visualLaneOffset)
                    shot.trace = run.attacks?.fire(kind, to)
                    shot.protectedLaunch = race.inPractice() && run.computer != null && to.computer == null
                    if (kind == TrailThrow.BOMB) {
                        shot.shared = true
                        bombs += Bomb(to, shot, (round.settings.runnerThrowSeconds * 1000).toLong())
                    }
                    if (run.computer == null || to.computer == null) round.cue(kind.launchSound)
                    race.launched(run, to)
                }
                TrailEventType.KNOCKED, TrailEventType.SHIELD_BLOCK, TrailEventType.DODGED -> {
                    val source = moving.firstOrNull { it !== run && it.slot == ev.friend }
                    // One result for the thrower. Each splashed racer still reacts independently.
                    if (ev.secondary && (run.computer != null || source?.computer == null)) continue
                    if (run.computer == null || source != null && source.computer == null) {
                        val outcome = when (ev.type) {
                            TrailEventType.KNOCKED -> TrailAttack.Result.HIT
                            TrailEventType.SHIELD_BLOCK -> TrailAttack.Result.SHIELD
                            else -> TrailAttack.Result.EVADED
                        }
                        round.cue(kind.impactSound(outcome))
                    }
                    if (ev.type == TrailEventType.KNOCKED && !ev.secondary) {
                        source?.hasHit(run, kind)
                        if (run.computer != null && source?.computer != null && kind != TrailThrow.BOMB) {
                            for (eye in runs.values) if (eye.running) eye.seeHit(run, kind)
                        }
                    }
                }
                else -> Unit
            }
        }
    }

    /** Pin a bomb to one piece of road on landing. Compare the fraction of the tick at
     * which each body crosses it. Iteration order must never give a person or bot priority. */
    private fun settleBombs(active: List<TrailRun>, dtMs: Long) {
        val iterator = bombs.iterator()
        while (iterator.hasNext()) {
            val bomb = iterator.next()
            val target = bomb.aimedAt
            val shot = bomb.shot
            if (shot.landingRoad == null) {
                if (target !in active) {
                    target.trail.removeBomb(shot)
                    iterator.remove()
                    continue
                }
                if (shot.flown < 1f) continue
                shot.landingRoad = target.trail.bombRoad(shot)
            }
            val victim = firstContact(active, shot)
            if (victim != null) {
                target.trail.removeBomb(shot)
                shot.trace?.target = victim
                val protected = race.inPractice() && victim.computer == null && shot.by in race.computers
                victim.trail.detonate(shot, protected)
                if (shot.result == TrailAttack.Result.HIT) {
                    for (run in runs.values) if (run.running) run.explode(shot)
                    splash(active, victim, shot)
                }
                iterator.remove()
                continue
            }
            if (target !in active || target.trail.course >= shot.arrivesAtMs) {
                if (shot in target.trail.incoming) target.trail.passBomb(shot)
                bomb.remainingMs -= dtMs
                if (bomb.remainingMs <= 0L || active.all { it.trail.course >= shot.arrivesAtMs }) {
                    shot.trace?.result = TrailAttack.Result.EVADED
                    iterator.remove()
                } else shot.ageMs += dtMs
            }
        }
    }

    private fun splash(active: List<TrailRun>, victim: TrailRun, shot: TrailIncoming) {
        val radius = round.settings.mechanics.runnerBombRadius
        if (radius <= 0f) return
        // Interpolate everyone to the instant of first contact. A long frame must not enlarge
        // the blast or miss someone who has already run a few metres past it.
        val at = shot.arrivesAtMs.toDouble()
        val contact = ((at - victim.previousCourse) / (victim.trail.course - victim.previousCourse)).coerceIn(0.0, 1.0)
        for (run in active) {
            if (run === victim || run.slot == shot.by || !run.trail.canBeSplashed()) continue
            if (run.trail.road != victim.trail.road || run.piloting != victim.piloting) continue
            if (race.inPractice() && run.computer == null && shot.by in race.computers) continue
            val along = run.previousCourse + (run.trail.course - run.previousCourse) * contact
            val force = TrailMotion.blastForce(radius, (run.runner.visualLaneOffset - shot.side) * TrailWorld.LANE,
                0f, ((along - at) * round.metresPerMs).toFloat())
            if (force > 0f && run.trail.splash(shot, force)) shot.trace?.alsoHit?.add(run)
        }
    }

    internal fun firstContact(active: List<TrailRun>, shot: TrailIncoming): TrailRun? {
        var victim: TrailRun? = null
        var earliest = Double.POSITIVE_INFINITY
        for (run in active) {
            // A kicked bomb cannot intercept its own launcher when two racers cross together.
            if (run.slot == shot.by) continue
            val start = run.previousCourse
            val end = run.trail.course
            if (start >= shot.arrivesAtMs || end < shot.arrivesAtMs || !run.trail.touchesBomb(shot)) continue
            val fraction = (shot.arrivesAtMs - start) / (end - start)
            if (fraction < earliest || fraction == earliest && run.slot < checkNotNull(victim).slot) {
                earliest = fraction
                victim = run
            }
        }
        return victim
    }

    /** The nearest friend ahead. Whoever leads the race kicks at the nearest one behind. Those who were just hit come last. */
    private fun target(from: TrailRun, active: List<TrailRun>): TrailRun? {
        val others = active.filter { it !== from }
        val open = others.filter { it.runner.invulnerableMs == 0L }
        return race.target(from, if (from.computer == null) open.ifEmpty { others } else open.filter { it.trail.incoming.isEmpty() })
    }

    /** Places in the race. Only a clear lead counts, or it would change hands with every step. */
    private fun followRace() {
        val running = race.places.filter { it.racing }
        val ahead = running.maxByOrNull { it.trail.course }
        val before = running.firstOrNull { it.slot == leader }
        if (running.size < 2 || ahead == null) {
            leader = null
        } else if (ahead !== before && ahead.distance - (before ?: running.minBy { it.trail.course }).distance > CLEAR_LEAD) {
            leader = ahead.slot
            if (before != null && ahead.computer == null) ahead.takeLead()
        }
    }

    fun rank(run: TrailRun) = when {
        race.computers.isNotEmpty() -> race.rank(run)
        leader == null || !run.running -> 0
        run.slot == leader -> 1
        else -> 2 + playing.count { it !== run && it.slot != leader && it.trail.course > run.trail.course }
    }

    private val patience = round.settings.runnerViewSeconds * 1000L

    private fun isShown(run: TrailRun) = run.running || run.idleMs < if (run.out) OUT_SHOWN_MS else patience

    private fun show(dtMs: Long) {
        val stay = order.filter { isShown(runs.getValue(it)) }
        screens.divide(stay.ifEmpty { order.take(1) }.take(com.activekids.game.GameKind.TRAIL_DASH.supportedPlayers))
        screens.advance(dtMs)
        val running = race.places.filter { it.racing }
        val tiles = screens.shown.mapNotNull { slot ->
            val at = screens.place(slot)
            if (at[2] < SMALLEST || at[3] < SMALLEST) return@mapNotNull null
            val run = runs.getValue(slot)
            run.resize(at[2] * GameSpace.WIDTH, at[3] * GameSpace.HEIGHT)
            val thrown = running.flatMapTo(ArrayList()) { it.thrown(run) }
            for (bomb in bombs) if (bomb.shot.landingRoad != null) thrown += run.show(bomb.shot)
            run.picture(if (run.running) dtMs else 0L, running, thrown)
            TrailPicture.Tile(checkNotNull(run.frame), at)
        }
        picture = TrailPicture(tiles)
    }

    companion object {
        private const val TRACKING_GRACE_MS = 1500L
        private const val PLAYER_DROP_MS = 1000L
        private const val LEFT_BEFORE_START_MS = 1200L
        /** How long the view of a player without hearts stays. */
        private const val OUT_SHOWN_MS = 2_600L
        /** Metres. */
        private const val CLEAR_LEAD = 3f
        /** Shares of the screen too narrow to draw. */
        const val SMALLEST = 0.03f
    }
}
