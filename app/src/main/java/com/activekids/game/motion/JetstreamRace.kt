package com.activekids.game.motion

import com.activekids.settings.AppSettings
import kotlin.math.abs
import kotlin.random.Random

/** One clean pass earns a point. Positions are continuous, from the left wall (-1) to the right (+1). */
internal class JetstreamRace(private val rules: AppSettings, random: Random = Random.Default) {
    // The same checkpoint must be on the same bank for every pilot, even a late join.
    private val courseSeed = random.nextInt()
    private var dragMs = 0.0
    val slowed get() = dragMs > 0
    val fullLean = rules.jetLeanPercent / 100f
    val skimStart = rules.jetSkimPercent / 100f
    val obstacleRadius = rules.jetObstaclePercent / 100f
    private val spacing = rules.jetSpacingMeters * UNITS_PER_METER
    private val capacityMs = rules.jetBoostSeconds * 1000.0
    private var fuelMs = capacityMs
    private var throttle = false
    private var touchedWall = false
    private var wallLatched = false
    // Keep km/h × milliseconds until display. Adding fractional meters each frame can leave
    // a checkpoint just beyond reach on the final tick.
    private var traveled = 0.0
    private var lateral = 0.0
    val distance get() = (traveled / UNITS_PER_METER).toFloat()
    val position get() = lateral.toFloat()
    val fuel get() = (fuelMs / capacityMs).toFloat()
    val boosting get() = !slowed && throttle && fuelMs > 0
    val skimming get() = abs(position) >= skimStart && abs(position) < 1f
    val charging get() = skimming && !throttle && fuelMs < capacityMs
    val speed get() = rules.jetSpeedKmh * when {
        slowed -> 1f - rules.jetBoostPercent / 100f
        boosting -> 1f + rules.jetBoostPercent / 100f
        else -> 1f
    }
    var checkpoint = 1
        private set
    var passedObstacle = 0f
        private set
    val sincePass get() = rules.jetSpacingMeters - remaining
    var obstacle = 0f
        private set
    val remaining get() = ((checkpoint * spacing - traveled) / UNITS_PER_METER).toFloat()
    var score = 0
        private set
    var hits = 0
        private set
    var streak = 0
        private set
    var nearMisses = 0
        private set

    /** Share the route, never the other pilot's score, fuel, damage or controls. */
    fun joinAt(other: JetstreamRace) {
        traveled = other.traveled
        checkpoint = other.checkpoint
        obstacle = other.obstacle
        passedObstacle = other.passedObstacle
        lateral = other.lateral
        touchedWall = false
        wallLatched = false
    }

    fun refill() { fuelMs = capacityMs }

    fun tagged() {
        dragMs = rules.runnerKnockSeconds * 1000.0
        fuelMs = 0.0
    }

    fun armsOut(pose: MotionPose): Boolean {
        val reach = pose.torsoHeight * rules.jetArmReachPercent / 100f
        val left = pose.left.hand ?: return false
        val right = pose.right.hand ?: return false
        return left.x <= pose.left.shoulder.x - reach && right.x >= pose.right.shoulder.x + reach
    }

    /** Split at obstacle crossings and tank depletion so a slow frame can't skip a collision. */
    fun advance(dtMs: Long, lean: Float, armsOut: Boolean) {
        if (dtMs <= 0) return
        throttle = armsOut
        val target = (lean / fullLean).coerceIn(-1f, 1f).toDouble()
        var left = dtMs.toDouble()
        while (left > 0) {
            val crossing = checkpoint * spacing
            val toObstacle = (crossing - traveled) / speed
            val toTarget = abs(target - lateral) * 1000.0 / rules.jetSteerSpeed
            val change = when {
                slowed -> dragMs
                boosting -> fuelMs
                else -> left
            }
            val step = minOf(left, toObstacle, change,
                if (abs(target) == 1.0 && lateral != target) toTarget else left)
            traveled += step * speed
            steer(step, target, step >= toTarget)
            dragMs = (dragMs - step).coerceAtLeast(0.0)
            left -= step
            if (step == toObstacle) {
                traveled = crossing
                passObstacle()
            }
        }
    }

    private fun steer(ms: Double, target: Double, reached: Boolean) {
        val rate = rules.jetSteerSpeed / 1000.0
        val previous = lateral
        val travel = rate * ms
        lateral = if (reached) target
            else lateral + (target - lateral).coerceIn(-travel, travel)
        if (throttle) {
            fuelMs = (fuelMs - ms).coerceAtLeast(0.0)
        } else {
            // Only credit time actually spent in either wall band, including a partial crossing.
            fun band(x: Double) = (abs(x) - skimStart).coerceAtLeast(0.0)
            val moving = abs(lateral - previous) / rate
            val inBand = if (previous * lateral < 0) band(previous) + band(lateral)
                else abs(band(previous) - band(lateral))
            val skimMs = inBand / rate + if (skimming) (ms - moving).coerceAtLeast(0.0) else 0.0
            fuelMs = minOf(capacityMs, fuelMs + capacityMs * skimMs / (rules.jetRechargeSeconds * 1000.0))
        }
        if (abs(position) < skimStart || previous * lateral < 0) wallLatched = false
        if (abs(position) >= 1f) {
            touchedWall = true
            if (!wallLatched) crash()
            wallLatched = true
        }
    }

    private fun crash() {
        hits++
        streak = 0
        fuelMs = 0.0
    }

    private fun passObstacle() {
        val clearance = abs(position - obstacle) - obstacleRadius
        if (clearance <= 0f) {
            crash()
        } else if (!touchedWall) {
            score++
            streak++
            if (clearance < WING_RADIUS) {
                nearMisses++
                fuelMs = capacityMs
            }
        }
        touchedWall = false
        passedObstacle = obstacle
        checkpoint++
        // Alternate central pinnacles with outcrops intruding from either bank.
        obstacle = when {
            checkpoint % 2 == 1 -> 0f
            Random(courseSeed xor checkpoint).nextBoolean() -> 1f - obstacleRadius / 2
            else -> obstacleRadius / 2 - 1f
        }
    }

    companion object {
        private const val UNITS_PER_METER = 3600.0
        const val WING_RADIUS = .30f

        /** A goal must be reachable even at cruise speed, without assuming boost time. */
        fun cruisePasses(rules: AppSettings, durationMs: Long) =
            (durationMs * rules.jetSpeedKmh.toDouble() / UNITS_PER_METER / rules.jetSpacingMeters).toInt()
    }
}
