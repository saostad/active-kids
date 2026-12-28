package com.activekids.game.motion

import com.activekids.game.GameSpace
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Everybody in a round of Trail Dash: who is running, who has stepped out, who is in front, and which part of the
 * screen shows whom. Each has a [TrailRun] of their own. The mission and the boss belong to all of them.
 */
internal class TrailParty(private val round: TrailRound, private val leadCharacter: TrailCharacter, private val doneBefore: Int = 0) {
    val runs = LinkedHashMap<Int, TrailRun>()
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
    /** The run that stands for all where they agree: the clock of the act and the strength of the boss. */
    val first: TrailRun? get() = playing.maxByOrNull { it.trail.course } ?: runs.values.firstOrNull()

    /** The newest picture of the world, for every display to draw. Null until the round starts. */
    var picture: TrailPicture? = null
        private set
    val missionDone: Int
        get() = if (round.stage?.mission == TrailMission.BOSS) runs.values.maxOfOrNull { it.trail.missionDone } ?: 0
        else doneBefore + runs.values.sumOf { it.trail.missionDone }
    /** What the act asks of everybody together: more with every friend, for as long as they run along. */
    var missionGoal = round.missionGoal
        private set
    /** [missionDone] as if one player had to do it alone, so it can be saved and carried on by any number of players. */
    val shareDone get() = (missionDone.toLong() * round.missionGoal / missionGoal.coerceAtLeast(1)).toInt()
    private val teamShare = round.settings.runnerTeamGoalPercent / 100.0
    /** Running time of everybody but one. */
    private var friendsMs = 0L
    /** What had been done at the checkpoint, once somebody has passed it. */
    var doneAtCheckpoint: Int? = doneBefore.takeIf { round.startMs > 0L }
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
    }

    private fun meet(slot: Int, pose: MotionPose, late: Boolean) {
        val ahead = first?.takeIf { late }
        val run = if (ahead == null) TrailRun(slot, leadCharacter.forRunner(slot), round)
        else TrailRun(slot, leadCharacter.forRunner(slot), round, ahead.trail.elapsedMs, ahead.trail.courseMs, ahead.trail.checkpointPassed)
        run.trail.calibrate(slot, pose)
        run.trail.runner(slot)?.eliminated = slot in eliminated
        ahead?.trail?.let { friend ->
            run.trail.bossHits = friend.bossHits
            repeat(friend.bossHitsTaken) { run.trail.hitElsewhere(friend.runners.first().slot) }
        }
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
        if (!started) {
            started = true
            for (run in runs.values) place(run.slot, checkNotNull(lastPoses[run.slot]))
            runs.values.forEach { it.begin() }
        }
        val moving = runs.values.filter { it.running && (it.slot in poses || it.missingMs < TRACKING_GRACE_MS) }
        if (moving.isEmpty()) return false

        // Things to kick lie on the road only while somebody else runs along.
        for (run in moving) run.trail.rivals = playing.size > 1
        for (run in moving) run.advance(dtMs, poses[run.slot] ?: lastPoses.getValue(run.slot))
        // Everybody fights the same boss.
        val hits = moving.associateWith { run -> run.trail.events.count { it.type == TrailEventType.BOSS_HURT } }
        for ((run, count) in hits) for (other in runs.values) if (other !== run) repeat(count) { other.trail.hitElsewhere(run.slot) }
        passOnThrows(moving)
        shareMission(dtMs)
        if (doneAtCheckpoint == null && moving.any { it.trail.checkpointPassed }) doneAtCheckpoint = shareDone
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
        followRace()
        show(dtMs)
        return scored
    }

    /** Things that were kicked go to a friend, and whoever hit gets the points. */
    private fun passOnThrows(moving: List<TrailRun>) {
        for (run in moving) for (ev in run.trail.events.toList()) {
            val kind = ev.throwable ?: continue
            when (ev.type) {
                TrailEventType.THROWN -> if (ev.friend != TrailDashLogic.BOSS) target(run)?.trail?.receive(kind, run.slot, run.trail.course, run.runner.visualLaneOffset)
                TrailEventType.KNOCKED -> moving.firstOrNull { it.slot == ev.friend }?.hasHit(run, kind)
                else -> Unit
            }
        }
    }

    /** The nearest friend ahead. Whoever leads the race kicks at the nearest one behind. Those who were just hit come last. */
    private fun target(from: TrailRun): TrailRun? {
        val others = playing.filter { it !== from }
        val open = others.filter { it.runner.invulnerableMs == 0L }.ifEmpty { others }
        return open.filter { it.trail.course >= from.trail.course }.minByOrNull { it.trail.course } ?: open.maxByOrNull { it.trail.course }
    }

    /** Fits the mission to how many run. A goal that was reached stays, and a boss that has come only gets stronger. */
    private fun shareMission(dtMs: Long) {
        // Whoever steps out for a moment still takes part.
        val friends = (runs.values.count { !it.out && isShown(it) } - 1).coerceAtLeast(0)
        friendsMs += friends * dtMs
        if (round.stage?.mission == TrailMission.BOSS) {
            val bosses = runs.values.mapNotNull { it.trail.boss }
            if (bosses.any { it.left == 0 }) return
            val strength = ceil(round.missionGoal * (1.0 + teamShare * friends)).toInt()
            missionGoal = if (bosses.isEmpty()) strength else maxOf(missionGoal, strength)
            for (run in runs.values) run.trail.bossHits = missionGoal
        } else if (missionDone < missionGoal) {
            val left = (round.actMs - (first?.trail?.elapsedMs ?: 0L)).coerceAtLeast(0L)
            missionGoal = (round.missionGoal * (1.0 + teamShare * (friendsMs + friends * left) / round.actMs)).roundToInt()
        }
    }

    /** Places in the race. Only a clear lead counts, or it would change hands with every step. */
    private fun followRace() {
        val running = playing
        val ahead = running.maxByOrNull { it.trail.course }
        val before = running.firstOrNull { it.slot == leader }
        if (running.size < 2 || ahead == null) {
            leader = null
        } else if (ahead !== before && ahead.distance - (before ?: running.minBy { it.trail.course }).distance > CLEAR_LEAD) {
            leader = ahead.slot
            if (before != null) ahead.takeLead()
        }
    }

    fun rank(run: TrailRun) = when {
        leader == null || !run.running -> 0
        run.slot == leader -> 1
        else -> 2 + playing.count { it !== run && it.slot != leader && it.trail.course > run.trail.course }
    }

    private val patience = round.settings.runnerViewSeconds * 1000L

    private fun isShown(run: TrailRun) = run.running || run.idleMs < if (run.out) OUT_SHOWN_MS else patience

    private fun show(dtMs: Long) {
        val stay = order.filter { isShown(runs.getValue(it)) }
        screens.divide(stay.ifEmpty { order.take(1) }.take(TrailCharacter.entries.size))
        screens.advance(dtMs)
        val running = playing
        val tiles = screens.shown.mapNotNull { slot ->
            val at = screens.place(slot)
            if (at[2] < SMALLEST || at[3] < SMALLEST) return@mapNotNull null
            val run = runs.getValue(slot)
            run.resize(at[2] * GameSpace.WIDTH, at[3] * GameSpace.HEIGHT)
            run.picture(if (run.running) dtMs else 0L, running, runs.values.flatMap { it.thrown(run) })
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
