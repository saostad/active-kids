package com.activekids.game.motion

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/** Lateral separation of the three targets in the open aisle, in game coordinates. */
internal const val MARKET_AISLE = 555f

internal enum class StreetRole(val hits: Int) { WALKER(1), HEAVY(2), RUNNER(1), SHOPPER(0) }
internal enum class StreetHit { MISS, STAGGER, DEFEAT, SHOPPER, PROTECTED_SHOPPER }
internal enum class StreetBonus { HEART, SHIELD }
internal data class StreetKickContact(val walker: StreetWalker, val hit: StreetHit, val point: Point)

internal data class StreetWalker(val id: Int, val side: Int, val costume: Int, val born: Long, val travel: Long, val indoors: Boolean = false, val role: StreetRole = StreetRole.WALKER, val row: Int = 0,
    val leader: StreetWalker? = null,
    val market: Boolean = false,
) {
    val shopper get() = role == StreetRole.SHOPPER
    private var staggerUntil = born
    private var staggerStart = born
    private var pausedTravelMs = 0L
    private var recoilStart = born
    private var recoilMs = 0L
    private var kickRecoveryUntil = born
    private var shotDamage = 0
    var kickDamage = 0
        private set
    var goneAt = Long.MAX_VALUE
        private set
    var health = role.hits
        private set
    val arrives get() = born + travel + pausedTravelMs

    fun strike(at: Long, stun: Long): StreetHit {
        check(!shopper)
        shotDamage++
        health--
        if (health == 0) return StreetHit.DEFEAT
        stagger(at, stun)
        return StreetHit.STAGGER
    }

    fun kick(at: Long, stun: Long, kicksToDefeat: Int, knockbackMs: Long): StreetHit {
        check(!shopper)
        kickDamage++
        // Work in integer fractions of a shot so mixed attacks add up without rounding away kick damage.
        val damage = shotDamage * kicksToDefeat + kickDamage * role.hits
        val remaining = (role.hits * kicksToDefeat - damage).coerceAtLeast(0)
        health = (remaining + kicksToDefeat - 1) / kicksToDefeat
        if (health == 0) return StreetHit.DEFEAT

        recoilMs = unfinishedRecoil(at) + knockbackMs
        recoilStart = at
        pausedTravelMs += knockbackMs
        val recovery = maxOf(stun, recoilMs)
        kickRecoveryUntil = at + recovery
        stagger(at, recovery)
        return StreetHit.STAGGER
    }

    private fun unfinishedRecoil(at: Long) = (recoilMs - (at - recoilStart)).coerceIn(0L, recoilMs)

    fun stagger(at: Long, stun: Long) {
        if (at >= staggerUntil) staggerStart = at
        val until = maxOf(staggerUntil, at + stun)
        pausedTravelMs += until - maxOf(staggerUntil, at)
        staggerUntil = until
    }

    fun depart(at: Long) { goneAt = at }

    fun staggered(at: Long) = at in staggerStart until staggerUntil

    fun recoveryProgress(at: Long) = (at - staggerStart).toFloat() / (staggerUntil - staggerStart).coerceAtLeast(1L)

    fun strideAge(at: Long) = at - staggerUntil

    /** Recoil pose strength: snaps back fast, holds, then eases back into the walk before the stagger ends. */
    fun stagger(at: Long): Float {
        if (!staggered(at)) return 0f
        val p = recoveryProgress(at)
        return minOf(1f, p / .2f, (1f - p) / .35f).coerceIn(0f, 1f)
    }
    fun approachRemaining(at: Long) = arrives - maxOf(at, staggerUntil)
    fun kickDistance(at: Long) = approachRemaining(at) - if (at in recoilStart until kickRecoveryUntil) recoilMs else 0L

    // Perspective projection accelerates the last few steps into the glass.
    fun depth(time: Long): Float {
        val delay = pausedTravelMs - (staggerUntil - time).coerceIn(0L, pausedTravelMs) - unfinishedRecoil(time)
        val t = ((time - born - delay).toFloat() / travel).coerceIn(0f, 1f)
        return t / (3f - 2f * t)
    }

    private fun laneX(time: Long): Float {
        val z = depth(time)
        val sway = sin((time - born) / 190f) * (4f + 13f * z)
        // Shoppers and walkers approach down three lanes between the shelves.
        if (market) return StreetAim.CENTER + side * (MARKET_AISLE + 120f * sin(z * Math.PI.toFloat()) - 90f * z) + sway
        val doorwayOffset = if (indoors) 190f * (1f - z * 8f).coerceAtLeast(0f) else 0f
        return StreetAim.CENTER + side * (470f + doorwayOffset + 180f * sin(z * Math.PI.toFloat()) - 150f * z) + sway
    }

    fun x(time: Long): Float {
        val base = laneX(time)
        val front = leader ?: return base
        val at = minOf(time, front.goneAt)
        val direction = if (side == 0) 1 else if (row == 1) side else -side
        // Offset just enough for the trailing silhouette to peek around the lead zombie.
        val edge = front.laneX(at) + direction * front.height(at) * (if (indoors) .24f else .35f)
        val correction = ((edge - laneX(at)) * direction).coerceAtLeast(0f) * direction
        val release = (1f - (time - at) / (travel / 8f)).coerceAtLeast(0f)
        val x = base + correction * release
        if (!market) return x.coerceIn(180f, 1740f)
        // Keep the peek inside the aisle. Beyond the shelf edge the player would aim at
        // the next column, which can contain a shopper.
        val center = StreetAim.CENTER + side * MARKET_AISLE
        return x.coerceIn(center - MARKET_AISLE / 3, center + MARKET_AISLE / 3)
    }

    fun feet(time: Long): Float {
        val far = when {
            market -> if (side == 0) 610f else 690f
            side == 0 -> 546f
            indoors -> 716f
            else -> 615f
        }
        return far + ((if (shopper) 1020f else 1345f) - far) * depth(time)
    }

    fun height(time: Long): Float {
        val far = when {
            market -> if (side == 0) 174f else 255f
            side == 0 -> 68f
            indoors -> 218f
            else -> 108f
        }
        return far + ((if (shopper) 740f else 1228f) - far) * depth(time)
    }
    fun chest(time: Long) = feet(time) - height(time) * 0.60f
}

/** Camera mirroring has already been applied to both the stance and the pointing hand. */
internal data class StreetAim(val stanceX: Float, val sightX: Float, val side: Int?) {
    companion object {
        const val CENTER = 960f
        const val LEFT_ALLEY = 490f
        const val RIGHT_ALLEY = 1430f

        fun from(
            stanceX: Float, reach: Float?, fullReach: Float, previousSide: Int? = null, lockMargin: Float = 0f,
        ): StreetAim {
            val base = stanceX.coerceIn(0f, CENTER * 2f)
            val turn = ((reach ?: 0f) / fullReach).coerceIn(-1f, 1f)
            val alley = if (turn < 0) minOf(base, LEFT_ALLEY) else maxOf(base, RIGHT_ALLEY)
            val x = base + (alley - base) * abs(turn)
            val margin = (RIGHT_ALLEY - CENTER) * lockMargin
            val leftEdge = (CENTER + LEFT_ALLEY) / 2f + if (previousSide == -1) margin else 0f
            val rightEdge = (CENTER + RIGHT_ALLEY) / 2f - if (previousSide == 1) margin else 0f
            val side = when {
                reach == null -> null
                x < leftEdge -> -1
                x > rightEdge -> 1
                else -> 0
            }
            return StreetAim(base, x, side)
        }
    }
}

/** Position the first-person sprite and launch the tracer from the same barrel tip. */
internal class StreetGun(val baseX: Float, sightX: Float, sightY: Float) {
    val baseY = 1180f
    val length = 345f
    private val dx = sightX - baseX
    private val dy = sightY - baseY
    private val scale = length / hypot(dx, dy)
    val tip = Point(baseX + dx * scale, baseY + dy * scale)
    val rotation = Math.toDegrees(atan2(dx, -dy).toDouble()).toFloat()
}

internal data class StreetPulse(
    val fired: Long, val arrives: Long, val target: StreetWalker?, val origin: Point, val x: Float, val y: Float,
)

internal class ZombieStreetLogic(
    private val approachMs: Long,
    private val intervalMs: Long,
    private val pulseMs: Long,
    private val protectionMs: Long,
    private val roundMs: Long,
    private val finalSpeed: Float,
    private val random: Random = Random.Default,
    private val indoors: Boolean = false,
    private val waveSize: Int = 6,
    private val breakMs: Long = 4000L,
    holdoutMs: Long = 12000L,
    private val staggerMs: Long = 600L,
    /** A heart or shield appears every this many supply breaks; 0 turns bonus pickups off. */
    private val bonusEveryBreaks: Int = 0,
    /** Zombie hits one shield blocks. */
    private val shieldHitsPerPickup: Int = 0,
    private val rooftop: Boolean = false,
    private val market: Boolean = false,
) {
    val walkers = mutableListOf<StreetWalker>()
    val pulses = mutableListOf<StreetPulse>()
    var now = 0L
        private set
    var cleared = 0
        private set
    var impacts = 0
        private set
    private var protectedUntil = 0L
    private var nextSpawn = 0L
    private var nextId = 0
    private var firstSide = 1
    private var shoppingLane = 0
    val nextThreat get() = walkers.asSequence().filterNot { it.shopper }.minByOrNull { it.arrives }
    private var wavePosition = 0
    private val visitors = IntArray(6) { it }
    private val leaders = arrayOfNulls<StreetWalker>(3)
    var wave = 1
        private set
    val holdoutStart = roundMs - minOf(holdoutMs, roundMs / 3)
    val holdout get() = indoors && now >= holdoutStart
    private var waitingForClear = false
    var supplyUntil = 0L
        private set
    var supplySide: Int? = null
        private set
    val supplyBreak get() = now < supplyUntil
    /** Set from the round's heart pool: true while the player is missing at least one heart. */
    var heartsMissing = false
        set(value) {
            field = value
            if (!value && bonus == StreetBonus.HEART) {
                bonus = null
                bonusSide = null
            }
        }
    /** Set from the round: false during the warm-up, when contacts are free and must not use up the shield. */
    var heartsAtRisk = true
    var bonus: StreetBonus? = null
        private set
    var bonusSide: Int? = null
        private set
    var shieldHits = 0
        private set
    /** Supply breaks started this round; also names each crate and bonus for the helper-label budget. */
    var breaks = 0
        private set

    /**
     * Collects the waiting heart or shield when the player steps to its side. A heart lowers the impact
     * count, which the round's heart pool turns back into a heart; a shield tops up the blocking charges.
     */
    fun claimBonus(stanceX: Float): StreetBonus? {
        val side = bonusSide ?: return null
        val kind = bonus ?: return null
        if ((stanceX - StreetAim.CENTER) * side < (StreetAim.RIGHT_ALLEY - StreetAim.CENTER) / 2) return null
        bonus = null
        bonusSide = null
        when (kind) {
            StreetBonus.HEART -> if (impacts > 0) impacts--
            StreetBonus.SHIELD -> shieldHits = maxOf(shieldHits, shieldHitsPerPickup)
        }
        return kind
    }

    fun claimSupply(stanceX: Float): Boolean {
        val side = supplySide ?: return false
        if (!supplyBreak || (stanceX - StreetAim.CENTER) * side < (StreetAim.RIGHT_ALLEY - StreetAim.CENTER) / 2) return false
        supplySide = null
        return true
    }

    var shockAt: Long? = null
        private set
    val shockProgress get() = shockAt?.let { (now - it).toFloat() / staggerMs.coerceAtLeast(1L) } ?: 1f

    private fun lane(position: Int, paired: Boolean) = when {
        // Reserve an aisle for the whole wave. The sight cannot lock through a customer.
        market -> {
            val flank = if (position % 2 == 0) firstSide else -firstSide
            if (flank == shoppingLane) 0 else flank
        }
        rooftop -> when (position % 3) { 0 -> firstSide; 1 -> -firstSide; else -> 0 }
        paired -> if (position % 2 == 0) firstSide else -firstSide
        position == 0 || position == 5 -> 0
        position % 2 == 1 -> firstSide
        else -> -firstSide
    }

    /** Mid-wave warnings and spawns use the same lane. No extra random draw in the render pass. */
    fun incomingLane(warningMs: Long): Int? {
        if (wavePosition == 0 || waitingForClear || nextSpawn - now !in 1..warningMs || nextSpawn >= roundMs) return null
        return lane(wavePosition, wave > 1 && waveSize == 4)
    }

    fun nearest(side: Int) = walkers.asSequence().filter { it.side == side }.maxByOrNull { it.depth(now) }

    fun kickTarget(side: Int?, windowMs: Long): StreetWalker? = walkers.asSequence()
        .filter { it.side == side && it.kickDistance(now) in 1L..windowMs }
        .minByOrNull { it.arrives }

    fun kick(side: Int?, windowMs: Long, kicksToDefeat: Int, knockbackMs: Long): StreetKickContact? {
        val target = kickTarget(side, windowMs) ?: return null
        val contact = Point(target.x(now), target.chest(now))
        val hit = if (target.shopper) hitShopper(target)
            else target.kick(now, staggerMs, kicksToDefeat, knockbackMs)
        if (hit == StreetHit.DEFEAT) defeat(target)
        return StreetKickContact(target, hit, contact)
    }

    private fun loseHeart(): Boolean {
        if (!heartsAtRisk || now < protectedUntil) return false
        impacts++
        protectedUntil = now + protectionMs
        return true
    }

    // A shield blocks an attacker. It cannot be spent on a shopping mistake.
    private fun hitShopper(target: StreetWalker): StreetHit {
        target.depart(now)
        walkers.remove(target)
        return if (loseHeart()) StreetHit.SHOPPER else StreetHit.PROTECTED_SHOPPER
    }

    private fun defeat(target: StreetWalker) {
        target.depart(now)
        walkers.remove(target)
        if (rooftop && target.role == StreetRole.HEAVY) {
            shockAt = now
            walkers.forEach { it.stagger(now, staggerMs) }
        }
        cleared++
    }

    fun sight(aim: StreetAim): Point {
        val walker = aim.side?.let(::nearest)
        return if (walker == null) Point(aim.sightX, 550f) else Point(walker.x(now), walker.chest(now))
    }

    fun fire(aim: StreetAim): StreetPulse? {
        val side = aim.side ?: return null
        val target = nearest(side)
        val sight = sight(aim)
        val origin = StreetGun(aim.stanceX, sight.x, sight.y).tip
        // The pulse moves from the player to the alley while the walker moves toward the player.
        val delay = if (target == null) pulseMs else ceil(
            (target.arrives - now).toDouble() * pulseMs / (target.travel + pulseMs)
        ).toLong()
        val contactTime = now + delay
        val pulse = StreetPulse(now, contactTime, target, origin, target?.x(contactTime) ?: sight.x,
            target?.chest(contactTime) ?: sight.y)
        pulses += pulse
        return pulse
    }

    fun advance(
        dt: Long,
        onShot: (StreetPulse, StreetHit) -> Unit = { _, _ -> },
        onContact: (StreetWalker, Boolean) -> Unit = { _, _ -> },
        onSpawn: (StreetWalker) -> Unit = {},
        onSupply: () -> Unit = {},
        onBlock: (StreetWalker) -> Unit = {},
    ) {
        val end = now + dt
        startSupplyBreakIfCleared(onSupply)
        while (true) {
            val eventTime = minOf(nextSpawn, pulses.minOfOrNull { it.arrives } ?: Long.MAX_VALUE,
                walkers.minOfOrNull { it.arrives } ?: Long.MAX_VALUE)
            if (eventTime > end) break
            now = eventTime
            pulses.removeAll { pulse ->
                if (pulse.arrives != now) return@removeAll false
                val target = pulse.target
                val hit = if (target != null && target in walkers) {
                    if (target.shopper) hitShopper(target) else target.strike(now, staggerMs)
                } else StreetHit.MISS
                if (hit == StreetHit.DEFEAT && target != null) defeat(target)
                onShot(pulse, hit)
                true
            }
            walkers.removeAll { walker ->
                if (walker.arrives != now) return@removeAll false
                if (walker.shopper) {
                    walker.depart(now)
                    return@removeAll true
                }
                if (heartsAtRisk && now >= protectedUntil && shieldHits > 0) {
                    // The shield takes the hit instead of a heart.
                    shieldHits--
                    walker.depart(now)
                    onBlock(walker)
                    return@removeAll true
                }
                val damaged = loseHeart()
                walker.depart(now)
                onContact(walker, damaged)
                true
            }
            startSupplyBreakIfCleared(onSupply)
            if (nextSpawn == now) {
                val speed = 1f + (finalSpeed - 1f) * (now.toFloat() / roundMs).coerceIn(0f, 1f)
                if (wavePosition == 0) {
                    if (nextId > 0) wave++
                    leaders.fill(null)
                    visitors.shuffle(random)
                    firstSide = if (random.nextBoolean()) -1 else 1
                    if (market) {
                        // Rotate the reserved aisle without altering the enemy count, pace or score target.
                        shoppingLane = if (wave == 1) random.nextInt(-1, 2)
                            else (shoppingLane + firstSide + 1).mod(3) - 1
                        walkers += StreetWalker(nextId++, shoppingLane, (wave - 1) % 2, now,
                            (approachMs / speed).toLong(), role = StreetRole.SHOPPER, market = true)
                    }
                }
                val opening = wave == 1
                val size = if (opening) minOf(waveSize, 4) else waveSize
                val position = wavePosition
                val pairedSides = !opening && size == 4
                val side = lane(position, pairedSides)
                val row = when {
                    market || pairedSides -> position / 2
                    position <= 2 -> 0
                    position <= 5 -> 1
                    else -> 2
                }
                val role = when {
                    rooftop && position == 0 -> StreetRole.HEAVY
                    rooftop && side == 0 -> StreetRole.RUNNER
                    rooftop -> StreetRole.WALKER
                    position == size - 1 -> StreetRole.HEAVY
                    indoors && position == 1 -> StreetRole.RUNNER
                    else -> StreetRole.WALKER
                }
                val pace = when (role) {
                    StreetRole.HEAVY -> .85f
                    StreetRole.RUNNER -> 1.4f
                    StreetRole.WALKER -> 1f
                    StreetRole.SHOPPER -> error("Customers have their own aisle")
                }
                val travel = (approachMs / (speed * pace)).toLong() + row * intervalMs / 2
                // Assign the chapter cast without consuming another gameplay random number.
                // The bridge starts with a power operator, then two walkers per runner.
                // Rotate the ordinary workers so small waves also show the whole crew.
                val costume = when {
                    rooftop && role == StreetRole.HEAVY -> 8
                    rooftop && role == StreetRole.RUNNER -> 9 + (wave - 1 + position / 3) % 2
                    rooftop -> 11 + (position - 1 - position / 3 + wave - 1) % 5
                    market && role == StreetRole.HEAVY -> 23
                    market -> 16 + (position + wave - 1) % 7
                    !indoors -> visitors[position % visitors.size]
                    role == StreetRole.RUNNER -> 6
                    role == StreetRole.HEAVY -> 7
                    else -> visitors[maxOf(0, position - 1) % visitors.size]
                }
                val walker = StreetWalker(nextId++, side, costume, now, travel, indoors, role, row, leaders[side + 1], market)
                if (row == 0) leaders[side + 1] = walker
                walkers += walker
                supplySide = null
                onSpawn(walker)
                wavePosition++
                val cadence = if (opening) 1f else if (holdout) 3.6f else 3f
                nextSpawn += (intervalMs / (speed * cadence)).toLong()
                if (wavePosition == size) {
                    wavePosition = 0
                    nextSpawn = Long.MAX_VALUE
                    waitingForClear = true
                }
            }
        }
        now = end
    }

    private fun startSupplyBreakIfCleared(onSupply: () -> Unit) {
        if (!waitingForClear || walkers.isNotEmpty()) return
        waitingForClear = false
        nextSpawn = now + if (holdout) breakMs / 2 else breakMs
        supplyUntil = nextSpawn
        val crateSide = if (wave % 2 == 0) -1 else 1
        supplySide = crateSide
        breaks++
        if (bonusEveryBreaks > 0 && breaks % bonusEveryBreaks == 0) {
            // Opposite the ammo crate; it waits there until collected or replaced at a later break.
            bonus = if (heartsMissing) StreetBonus.HEART else StreetBonus.SHIELD
            bonusSide = -crateSide
        }
        onSupply()
    }
}
