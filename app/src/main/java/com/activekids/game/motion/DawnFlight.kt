package com.activekids.game.motion

import com.activekids.settings.DawnSettings
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/** Game coordinates are shared by the guide dots, the airships and the collision test. */
internal class DawnFlight(val rules: DawnSettings, val durationMs: Long, val pilots: Int, private val twins: Boolean = false) {
    enum class Sky { MEADOW, HOLLOW, FORGE }
    enum class Effect { SHOT, CRACK, FREE, BUMP }
    class Flash(val kind: Effect, val x: Float, val y: Float, val slot: Int, val at: Long)
    class Dragon(val slot: Int) {
        val x = if (slot == 0) 230f else 475f
        var y = MID
        var climb = 0f
        var handL: Point? = null
        var handR: Point? = null
        var present = false
        var armed = false
        var fired: Long? = null
        var bumped: Long? = null
        var saved = 0
        val nose get() = x + SNOUT
    }

    class Target(
        val id: Int, val spawnMs: Long, val sky: Sky, val lane: Int, val thorn: Boolean, var seals: Int,
    ) {
        var struck: Long? = null
    }

    class Spark(val owner: Int, val from: Float, val level: Float, val born: Long, val slope: Float) {
        fun x(ms: Long, speed: Float) = from + (ms - born) * speed
        fun y(x: Float) = level + (x - from) * slope
    }

    val dragons = List(pilots) { Dragon(it) }
    val targets = mutableListOf<Target>()
    val bolts = mutableListOf<Spark>()
    val effects = mutableListOf<Flash>()
    val sounds = mutableSetOf<Effect>()
    private val count = capacity(durationMs, rules)
    // Spread any fractional interval across the course. Even the shortest
    // round gets a rescue in every realm and time for its last lock.
    private val spacing = durationMs / count
    val speed = (EXIT - ENTRY) / (rules.approach * 1000f)
    val sparkSpeed = rules.speed / 1000f
    var time = 0L
        private set
    var mistakes = 0
        private set
    var rescued = 0
        private set
    private var next = 0
    private var lastLane = 0
    private val previousY = FloatArray(pilots)
    val sky get() = skyAt(time)
    private fun skyAt(at: Long) = Sky.entries[(at * Sky.entries.size / durationMs).toInt().coerceAtMost(Sky.entries.lastIndex)]
    fun x(t: Target, at: Long = time) = ENTRY + speed * (at - t.spawnMs)
    fun y(t: Target, at: Long = time): Float {
        val mid = MID + t.lane * LANE
        if (t.thorn || (!twins && t.sky != Sky.HOLLOW)) return mid
        val angle = (at - t.spawnMs).toDouble() / spacing * 2 * PI
        val wave = sin(angle).toFloat()
        // Outer lanes sway inward only, so even the largest setting stays in reach.
        return mid + rules.drift * if (t.lane == 0) wave else -t.lane * abs(wave)
    }

    private fun nextLane(previous: Int, id: Int): Int {
        val step = if (Integer.bitCount(id) % 2 == 0) 1 else 2
        return (previous + 1 + step) % 3 - 1
    }

    private fun spawn() {
        val at = next * durationMs / count
        val realm = skyAt(at)
        // Teach a still lock first. The order then varies without a run of identical heights.
        val lane = if (next == 0) 0 else nextLane(lastLane, next)
        val seals = if (realm == Sky.FORGE) rules.seals else 1
        targets.add(Target(next, at, realm, lane, false, seals))
        // Rescue two at one crossing. A thorn and a companion never share a lane.
        if (twins) targets.add(Target(next, at, realm, nextLane(lane, next + 1), false, 1))
        if (rules.mines > 0 && next >= rules.intro && (next - rules.intro) % rules.mines == 0) {
            // A slow thorn can still be approaching when the next lock appears.
            // With lanes -1, 0, +1 the unused lane is the negative sum of the two.
            val freeLane = -lane - nextLane(lane, next + 1)
            targets.add(Target(next, at, realm, freeLane, true, 0))
        }
        lastLane = lane
        next++
    }

    /** Predicted centre when a spark from this snout will reach the moving lock. */
    fun aimY(dragon: Dragon, cage: Target): Float {
        val travel = (x(cage) - dragon.nose) / (sparkSpeed - speed)
        return y(cage, time + travel.coerceAtLeast(0f).toLong())
    }

    fun sight(d: Dragon): Target? = targets.firstOrNull {
        !it.thorn && x(it) >= d.nose && abs(aimY(d, it) - d.y) <= LOCK + rules.assist
    }

    private fun emit(kind: Effect, x: Float, y: Float, slot: Int, at: Long) {
        effects.add(Flash(kind, x, y, slot, at))
        sounds.add(kind)
    }

    private fun fire(d: Dragon) {
        val target = sight(d)
        val slope = if (target == null || rules.assist == 0) 0f else {
            val range = (x(target) - d.nose) * sparkSpeed / (sparkSpeed - speed)
            (aimY(d, target) - d.y) / range.coerceAtLeast(LOCK)
        }
        bolts.add(Spark(d.slot, d.nose, d.y, time, slope))
        d.fired = time
        emit(Effect.SHOT, d.nose, d.y, d.slot, time)
    }

    private fun command(d: Dragon, pose: MotionPose?, dt: Long) {
        val left = pose?.left?.hand
        val right = pose?.right?.hand
        d.present = pose != null
        d.handL = left
        d.handR = right
        if (pose == null || !pose.measuredTorso || left == null || right == null || pose.torsoHeight <= 0f) {
            d.armed = false
            d.climb = 0f
            return
        }
        val span = left.distanceTo(right) / pose.torsoHeight * 100f
        val handY = (left.y + right.y) / 2f
        val rise = (handY - pose.shoulderCenter.y) / pose.torsoHeight - rules.neutral / 100f
        val targetY = MID + LANE * (rise * 200f / rules.reach).coerceIn(-1f, 1f)
        val old = d.y
        d.y += (targetY - d.y) * (1f - exp(-dt.toFloat() / rules.response))
        d.climb = (d.y - old) / dt
        if (span >= rules.open) d.armed = true
        if (span <= rules.close && d.armed) {
            d.armed = false
            fire(d)
        }
    }

    fun advance(dt: Long, poses: Map<Int, MotionPose>) {
        sounds.clear()
        if (dt <= 0L || time >= durationMs) return
        val end = minOf(durationMs, time + dt)
        val before = time
        for (d in dragons) previousY[d.slot] = d.y
        time = end
        while (next < count && next * durationMs / count <= end) spawn()
        // A new closure is observed at the end of the interval, never before it.
        for (d in dragons) command(d, poses[d.slot], end - before)
        resolveBolts(before)
        val hazards = targets.iterator()
        while (hazards.hasNext()) {
            val target = hazards.next()
            val at = maxOf(before, target.spawnMs)
            val left = x(target, at)
            val right = x(target)
            val level = y(target)
            if (target.thorn) {
                var first = Float.POSITIVE_INFINITY
                var victim: Dragon? = null
                for (d in dragons) if (d.present) {
                    val f = firstDiscContact(left - d.x, level - previousY[d.slot], right - d.x, level - d.y, THORN + BODY) ?: continue
                    if (f < first) {
                        first = f
                        victim = d
                    }
                }
                if (victim != null) {
                    mistakes++
                    victim.bumped = end
                    emit(Effect.BUMP, left + first * (right - left), level, victim.slot, end)
                    hazards.remove()
                    continue
                }
            }
            if (right <= EXIT) {
                hazards.remove()
            }
        }
        effects.removeAll { time - it.at >= rules.effectMs }
    }

    /** Resolve the earliest relative contact, including simultaneous cooperative volleys.
     * A second spark can split a second seal but cannot rescue the same hatchling twice. */
    private fun resolveBolts(before: Long) {
        while (bolts.isNotEmpty()) {
            var earliest = Double.POSITIVE_INFINITY
            var cage: Target? = null
            var shot: Spark? = null
            for (bolt in bolts) for (target in targets) {
                if (target.thorn) continue
                val start = maxOf(before, bolt.born, target.spawnMs)
                val a = bolt.x(start, sparkSpeed)
                val b = bolt.x(time, sparkSpeed)
                val fraction = firstDiscContact(a - x(target, start), bolt.y(a) - y(target, start),
                    b - x(target), bolt.y(b) - y(target), LOCK) ?: continue
                val contact = start + fraction.toDouble() * (time - start)
                if (contact < earliest) {
                    earliest = contact
                    cage = target
                    shot = bolt
                }
            }
            if (shot == null || cage == null) break
            bolts.remove(shot)
            val stamp = earliest.toLong()
            cage.struck = stamp
            cage.seals--
            val released = cage.seals == 0
            if (released) {
                rescued++
                dragons[shot.owner].saved++
                targets.remove(cage)
            }
            emit(if (released) Effect.FREE else Effect.CRACK, x(cage, stamp), y(cage, stamp), shot.owner, stamp)
        }
        bolts.removeAll { it.x(time, sparkSpeed) > ENTRY }
    }

    companion object {
        // Rig pivots and authored sprite dimensions on the 1920 × 1080 game canvas.
        const val MID = 558f
        const val LANE = 270f
        const val ENTRY = 2020f
        const val EXIT = -110f
        const val SNOUT = 117f
        const val LOCK = 65f
        const val BODY = 46f
        const val THORN = 57f

        fun capacity(durationMs: Long, rules: DawnSettings): Int =
            (durationMs / (rules.spacing * 1000f).toLong()).toInt().coerceAtLeast(Sky.entries.size)
    }
}
