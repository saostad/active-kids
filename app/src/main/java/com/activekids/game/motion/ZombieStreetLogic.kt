package com.activekids.game.motion

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

internal enum class StreetEnemy(val hits: Int) { WALKER(1), HEAVY(2), RUNNER(1) }
internal enum class StreetHit { MISS, STAGGER, DEFEAT }

internal data class StreetWalker(val id: Int, val side: Int, val costume: Int, val born: Long, val travel: Long, val indoors: Boolean = false, val enemy: StreetEnemy = StreetEnemy.WALKER) {
    private var staggerStart = Long.MAX_VALUE
    private var staggerMs = 0L
    var health = enemy.hits
        private set
    val arrives get() = born + travel + staggerMs

    fun strike(at: Long, stun: Long): StreetHit {
        health--
        if (health == 0) return StreetHit.DEFEAT
        staggerStart = at
        staggerMs = stun
        return StreetHit.STAGGER
    }

    fun staggered(at: Long) = at >= staggerStart && at - staggerStart < staggerMs

    // Perspective projection accelerates the last few steps into the glass.
    fun depth(time: Long): Float {
        val delay = if (time < staggerStart) 0L else (time - staggerStart).coerceAtMost(staggerMs)
        val t = ((time - born - delay).toFloat() / travel).coerceIn(0f, 1f)
        return t / (3f - 2f * t)
    }

    fun x(time: Long): Float {
        val z = depth(time)
        val sway = sin((time - born) / 190f) * (4f + 13f * z)
        val doorwayOffset = if (indoors) 190f * (1f - z * 8f).coerceAtLeast(0f) else 0f
        return 960f + side * (470f + doorwayOffset + 180f * sin(z * Math.PI.toFloat()) - 150f * z) + sway
    }

    fun feet(time: Long) = if (indoors) 716f + 630f * depth(time) else 615f + 730f * depth(time)
    fun height(time: Long) = if (indoors) 218f + 1010f * depth(time) else 108f + 1120f * depth(time)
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
    private val waveSize: Int = 4,
    private val breakMs: Long = 4000L,
    holdoutMs: Long = 12000L,
    private val staggerMs: Long = 600L,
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
    private var lastSide = 1
    val holdoutStart = roundMs - minOf(holdoutMs, roundMs / 3)
    val holdout get() = indoors && now >= holdoutStart
    private var waitingForClear = false
    var supplyUntil = 0L
        private set
    var supplySide: Int? = null
        private set
    val supplyBreak get() = now < supplyUntil
    val wave get() = (nextId - 1).coerceAtLeast(0) / waveSize + 1

    fun claimSupply(stanceX: Float): Boolean {
        val side = supplySide ?: return false
        if (!supplyBreak || (stanceX - StreetAim.CENTER) * side < (StreetAim.RIGHT_ALLEY - StreetAim.CENTER) / 2) return false
        supplySide = null
        return true
    }

    fun nearest(side: Int) = walkers.asSequence().filter { it.side == side }.minByOrNull { it.arrives }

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
    ) {
        val end = now + dt
        while (true) {
            val eventTime = minOf(nextSpawn, pulses.minOfOrNull { it.arrives } ?: Long.MAX_VALUE,
                walkers.minOfOrNull { it.arrives } ?: Long.MAX_VALUE)
            if (eventTime > end) break
            now = eventTime
            pulses.removeAll { pulse ->
                if (pulse.arrives != now) return@removeAll false
                val target = pulse.target
                val hit = if (target != null && target in walkers) {
                    target.strike(now, staggerMs)
                } else StreetHit.MISS
                if (hit == StreetHit.DEFEAT) {
                    walkers.remove(target)
                    cleared++
                }
                onShot(pulse, hit)
                true
            }
            walkers.removeAll { walker ->
                if (walker.arrives != now) return@removeAll false
                val damaged = now >= protectedUntil
                if (damaged) {
                    impacts++
                    protectedUntil = now + protectionMs
                }
                onContact(walker, damaged)
                true
            }
            if (waitingForClear && walkers.isEmpty()) {
                waitingForClear = false
                nextSpawn = now + if (holdout) breakMs / 2 else breakMs
                supplyUntil = nextSpawn
                supplySide = if (nextId / waveSize % 2 == 0) -1 else 1
                onSupply()
            }
            if (nextSpawn == now) {
                val speed = 1f + (finalSpeed - 1f) * (now.toFloat() / roundMs).coerceIn(0f, 1f)
                lastSide = if (nextId % 2 == 0) if (random.nextBoolean()) 1 else -1 else -lastSide
                val position = nextId % waveSize
                val enemy = when {
                    position == waveSize - 1 -> StreetEnemy.HEAVY
                    indoors && position == 1 -> StreetEnemy.RUNNER
                    else -> StreetEnemy.WALKER
                }
                val pace = when (enemy) {
                    StreetEnemy.HEAVY -> .85f
                    StreetEnemy.RUNNER -> 1.4f
                    StreetEnemy.WALKER -> 1f
                }
                val walker = StreetWalker(nextId++, lastSide, random.nextInt(6), now,
                    (approachMs / (speed * pace)).toLong(), indoors, enemy)
                walkers += walker
                supplySide = null
                onSpawn(walker)
                nextSpawn += (intervalMs / (if (holdout) speed * 1.2f else speed)).toLong()
                if (nextId % waveSize == 0) {
                    nextSpawn = Long.MAX_VALUE
                    waitingForClear = true
                }
            }
        }
        now = end
    }
}
