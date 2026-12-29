package com.activekids.game.motion

import com.activekids.settings.AppSettings
import com.activekids.game.motion.FlightTrick.*
import kotlin.math.abs
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/** Alternate a steering choice with a bank-side obstacle and an action across
 * the remaining opening. Each act has its own sequence, shared by all seats. */
internal enum class FlightRoute(private vararg val actions: FlightTrick) {
    CANYON(CLIMB, DIVE, BREAK, DIVE, CLIMB, BREAK, CLIMB, DIVE),
    SLALOM(DIVE, BREAK, CLIMB, DIVE, CLIMB, BREAK, DIVE, CLIMB, BREAK),
    STATION(RELAY, BREAK, DIVE, CLIMB, BREAK, RELAY, DIVE, BREAK, CLIMB, DIVE);

    fun at(number: Int): FlightTrick? =
        if (number % 2 != 0) null else actions[(number / 2 - 1) % actions.size]
}

/** One clean pass earns a point. Positions are continuous, from the left wall (-1) to the right (+1). */
internal class JetstreamRace(
    private val rules: AppSettings, random: Random = Random.Default,
    val route: FlightRoute = FlightRoute.CANYON,
    private val paceScale: Float = 1f,
    gridRow: Int = 0,
    val finishMetres: Float = Float.POSITIVE_INFINITY,
    private val obstaclePercent: Int = 100,
) {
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
    private var traveled = minOf(spacing / 8, rules.jetSpeedKmh * rules.runnerStrideSeconds * 250.0) * gridRow
    private var lateral = 0.0
    val distance get() = (traveled / UNITS_PER_METER).toFloat()
    val position get() = lateral.toFloat()
    val fuel get() = (fuelMs / capacityMs).toFloat()
    // Keep the spin between rows. Even at maximum boost the aircraft must
    // level out before the first collectible. The camera never spins with it.
    private val rollDuration = minOf(rules.jetRollSeconds * 1000.0,
        spacing * FlightRings.FIRST / (rules.jetSpeedKmh * (1.0 + rules.jetBoostPercent / 100.0)))
    private var rollLeft = 0.0
    private var rollSide = 1f
    private var rollArmed = false
    val rolling get() = rollLeft > 0.0
    val rollFraction get() = if (rolling) (1.0 - rollLeft / rollDuration).toFloat() else 1f
    val spin get() = if (rolling) rollSide * 2f * PI.toFloat() * TrailSection.smooth(rollFraction) else 0f
    val arcHeight: Float get() {
        if (!rolling) return 0f
        val t = rollFraction
        // A short powered climb, then a smooth pull-out parallel to the course.
        val arc = sin(PI.toFloat() * t)
        return CLIMB.lift * (1f - TrailSection.smooth(t)) + 1.75f * arc * arc
    }
    var trickBoost = false
    val actionWindowMs get() = rules.jetActionWindowMs
    val boosting get() = !slowed && (rolling || trickBoost || throttle && fuelMs > 0)
    val skimming get() = abs(position) >= skimStart && abs(position) < 1f
    val charging get() = skimming && !rolling && !throttle && fuelMs < capacityMs
    val speed get() = rules.jetSpeedKmh * paceScale * when {
        slowed -> 1f - rules.jetBoostPercent / 100f
        boosting -> 1f + rules.jetBoostPercent / 100f
        else -> 1f
    }
    var checkpoint = 1
        private set
    private val plan = FlightPlan(rules, finishMetres)
    // Leave a clear run-in. No steering cues, barriers or pickups beyond the flag.
    val lastStraight get() = (checkpoint + .5f) * rules.jetSpacingMeters >= finishMetres
    private val contact = FlightContact(rules.jetSizePercent / 100f)
    var sector = when (route) {
        FlightRoute.CANYON -> RallySector.MESA
        FlightRoute.SLALOM -> RallySector.FROST
        FlightRoute.STATION -> RallySector.SALVAGE
    }
        set(value) {
            if (field == value) return
            field = value
            // A checkpoint restart opens directly in the second landscape.
            // In a live transition keep any pickups already in sight in place.
            if (traveled == 0.0) rings = FlightRings.on(this)
        }
    val entry get() = plan.entry(checkpoint)
    val branch get() = plan.entry(checkpoint - 1)
    var road = TrailRoad.MAIN
        private set
    // Leave switches and their branch actions intact. The time grid, fuel,
    // collectibles and finish stay at the same positions on an open row.
    val openRow get() = entry == null && branch == null &&
        !TrailTraffic.occupied(checkpoint - 1, obstaclePercent)
    var passedOpenRow = false
        private set
    val trick get() = if (lastStraight || openRow) null else branch?.action(road) ?: route.at(checkpoint)
    val triple get() = entry?.triple == true
    val bridge get(): FlightBridge? {
        entry?.let { return FlightBridge(it, -remaining * FlightPlan.SCALE, null) }
        branch?.let { return FlightBridge(it, sincePass * FlightPlan.SCALE, road) }
        val merging = plan.entry(checkpoint - 2) ?: return null
        val at = merging.span + sincePass * FlightPlan.SCALE
        return if (at < merging.section.end) FlightBridge(merging, at, road) else null
    }
    var impact: FlightHit? = null
        private set
    private var struck = false
    private var lift = 0f
    private var bank = 0f
    val arrivalMs get() = remaining * 3600f / speed
    val actionTime get() = arrivalMs <= rules.jetActionWindowMs
    var activated = false
        private set
    var bypassed = false
        private set

    /** One decision per pilot, scoped to this gate. A projectile takes priority
     * over a conflicting movement, without awarding a free stunt bonus. */
    fun respond(jumping: Boolean, ducking: Boolean, kicked: Boolean, targeted: Boolean) {
        val action = trick ?: return
        if (activated || bypassed) return
        if (targeted && actionTime) {
            bypassed = true
            return
        }
        activated = when (action) {
            CLIMB, RELAY -> actionTime && jumping
            DIVE -> actionTime && ducking
            BREAK -> kicked
        }
    }

    var passedObstacle = 0f
        private set
    val sincePass get() = rules.jetSpacingMeters - remaining
    var obstacle = obstacleAt(1)
        private set
    val remaining get() = ((checkpoint * spacing - traveled) / UNITS_PER_METER).toFloat()
    var rings = FlightRings.on(this)
        private set
    var ringCount = 0
        private set
    var totalRings = 0
        private set
    var sets = 0
        private set
    private var nextRing = 0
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
        passedOpenRow = other.passedOpenRow
        lateral = other.lateral
        road = other.road
        sector = other.sector
        // The visible row can still belong to the previous sector.
        rings = other.rings
        nextRing = 0
        while (nextRing < FlightRings.COUNT && sincePass >= rules.jetSpacingMeters * FlightRings.at(nextRing)) nextRing++
        // No time to react to a gate already in its final approach on joining.
        bypassed = trick != null && actionTime
        touchedWall = false
        wallLatched = false
    }

    fun refill() { fuelMs = capacityMs }

    fun tagged(durationMs: Long) {
        rollLeft = 0.0
        rollArmed = false
        dragMs = maxOf(dragMs, durationMs.toDouble())
        fuelMs = 0.0
    }

    fun armsOut(pose: MotionPose) = pose.wingsOut(rules)

    /** Split at obstacle crossings and tank depletion so a slow frame can't skip a collision. */
    fun advance(dtMs: Long, lean: Float, armsOut: Boolean, height: Float = if (activated) trick?.lift ?: 0f else 0f, roll: Float = 0f) {
        if (dtMs <= 0) return
        lift = height
        bank = roll
        impact = null
        throttle = armsOut
        if (activated && armsOut && (trick == CLIMB || trick == RELAY)) rollArmed = true
        val target = (lean / fullLean).coerceIn(-1f, 1f).toDouble()
        var left = dtMs.toDouble()
        while (left > 0) {
            val crossing = checkpoint * spacing
            val toObstacle = if (lastStraight) Double.POSITIVE_INFINITY else (crossing - traveled) / speed
            val toTarget = abs(target - lateral) * 1000.0 / rules.jetSteerSpeed
            val change = when {
                slowed -> dragMs
                trickBoost -> left
                rolling -> rollLeft
                boosting -> fuelMs
                else -> left
            }
            val step = minOf(left, toObstacle, change,
                if (abs(target) == 1.0 && lateral != target) toTarget else left)
            val previous = position
            val velocity = speed
            val from = traveled
            val before = remaining * FlightPlan.SCALE
            traveled += step * velocity
            steer(step, target, step >= toTarget)
            rollLeft = (rollLeft - step).coerceAtLeast(0.0)
            dragMs = (dragMs - step).coerceAtLeast(0.0)
            if (rings != null) collect(from, previous, target, velocity)
            val after = remaining * FlightPlan.SCALE
            if (!lastStraight && !openRow && !struck && before > after && after <= obstacleRadius * 12f + 3.85f * rules.jetSizePercent / 100f) {
                contact.sweep(this, previous, before, after, lift, bank, velocity)?.let(::strike)
            }
            left -= step
            if (step == toObstacle) {
                traveled = crossing
                passObstacle()
            }
        }
    }

    private fun collect(from: Double, previous: Float, target: Double, velocity: Float) {
        val trail = rings ?: return
        while (nextRing < FlightRings.COUNT) {
            val crossing = (checkpoint - 1 + FlightRings.at(nextRing).toDouble()) * spacing
            if (crossing > traveled) return
            nextRing++
            val reach = (crossing - from).coerceAtLeast(0.0) / velocity * rules.jetSteerSpeed / 1000.0
            val x = previous + (target - previous).coerceIn(-reach, reach)
            if (trail.touches(nextRing - 1, x.toFloat(), lift, rules.jetSizePercent / 100f)) {
                ringCount++
                totalRings++
            }
        }
    }

    private fun steer(ms: Double, target: Double, reached: Boolean) {
        val rate = rules.jetSteerSpeed / 1000.0
        val previous = lateral
        val travel = rate * ms
        lateral = if (reached) target
            else lateral + (target - lateral).coerceIn(-travel, travel)
        if (!rolling && !trickBoost && throttle) {
            fuelMs = (fuelMs - ms).coerceAtLeast(0.0)
        } else if (!rolling && !trickBoost) {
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
        rollLeft = 0.0
        rollArmed = false
        hits++
        streak = 0
        fuelMs = 0.0
    }

    private fun strike(hit: FlightHit) {
        struck = true
        impact = hit
        crash()
        dragMs = maxOf(dragMs, rules.runnerKnockSeconds * 1000.0 * hit.impulse)
    }

    private fun passObstacle() {
        val clearance = abs(position - obstacle) - obstacleRadius
        val blocked = trick != null && trick != RELAY && !activated && !bypassed
        if (!struck && blocked) {
            // A shield or a gap has no solid collider.
            strike(FlightHit(checkpoint, 0f, 2.59f, FlightMaterial.FIELD, speed / 1800f, 0f, true))
        }
        if (!openRow && !struck && !touchedWall) {
            score++
            streak++
            if (ringCount == FlightRings.COUNT) sets++
            if (rollArmed && !slowed && rollDuration > 0) {
                rollSide = if (obstacle > 0) 1f else -1f
                rollLeft = rollDuration
            }
            if (!triple && branch == null && clearance < WING_RADIUS) {
                nearMisses++
                fuelMs = capacityMs
            }
        }
        entry?.let { road = it.choose(position) }
        struck = false
        touchedWall = false
        passedOpenRow = openRow
        passedObstacle = obstacle
        activated = false
        rollArmed = false
        bypassed = false
        nextRing = 0
        ringCount = 0
        checkpoint++
        obstacle = obstacleAt(checkpoint)
        rings = FlightRings.on(this)
    }

    /** The ice slalom alternates offset islands and bank markers. The long
     * opening crosses the track each pair, while the other acts offer forks. */
    private fun obstacleAt(number: Int): Float {
        if (plan.entry(number) != null) return 0f
        val edge = maxOf(1f - obstacleRadius / 2, obstacleRadius + WING_RADIUS)
        if (route == FlightRoute.SLALOM) {
            val sign = if ((number - 1) % 4 < 2) 1f else -1f
            return sign * if (number % 2 == 1) obstacleRadius * .5f else edge
        }
        if (number % 2 == 1) return 0f
        return if (Random(courseSeed xor number).nextBoolean()) edge else -edge
    }

    /** An orbital gate is a power relay. Missing its altitude costs charge, never a heart. */
    fun missRelay() {
        fuelMs = (fuelMs - capacityMs * rules.jetRelayCostPercent / 100).coerceAtLeast(0.0)
    }

    companion object {
        private const val UNITS_PER_METER = 3600.0
        const val WING_RADIUS = .30f

        /** A goal must be reachable even at cruise speed, without assuming boost time. */
        fun cruisePasses(rules: AppSettings, durationMs: Long) =
            (durationMs * rules.jetSpeedKmh.toDouble() / UNITS_PER_METER / rules.jetSpacingMeters).toInt()
    }
}


internal fun MotionPose.wingsOut(rules: AppSettings): Boolean {
    val reach = torsoHeight * rules.jetArmReachPercent / 100f
    val l = left.hand ?: return false
    val r = right.hand ?: return false
    return l.x <= left.shoulder.x - reach && r.x >= right.shoulder.x + reach
}
