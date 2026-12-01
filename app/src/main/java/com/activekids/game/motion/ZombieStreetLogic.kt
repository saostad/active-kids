package com.activekids.game.motion

import kotlin.math.ceil
import kotlin.math.sin
import kotlin.random.Random

internal data class StreetWalker(val id: Int, val side: Int, val costume: Int, val born: Long, val travel: Long) {
    val arrives get() = born + travel

    // Perspective projection accelerates the last few steps into the glass.
    fun depth(time: Long): Float {
        val t = ((time - born).toFloat() / travel).coerceIn(0f, 1f)
        return t / (3f - 2f * t)
    }

    fun x(time: Long): Float {
        val z = depth(time)
        val sway = sin((time - born) / 190f) * (4f + 13f * z)
        return 960f + side * (470f + 180f * sin(z * Math.PI.toFloat()) - 150f * z) + sway
    }

    fun feet(time: Long) = 615f + 730f * depth(time)
    fun height(time: Long) = 108f + 1120f * depth(time)
    fun chest(time: Long) = feet(time) - height(time) * 0.60f
}

internal data class StreetPulse(val fired: Long, val arrives: Long, val target: StreetWalker?, val x: Float, val y: Float)

internal class ZombieStreetLogic(
    private val approachMs: Long,
    private val intervalMs: Long,
    private val pulseMs: Long,
    private val protectionMs: Long,
    private val roundMs: Long,
    private val finalSpeed: Float,
    private val random: Random = Random.Default,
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

    fun nearest(side: Int) = walkers.firstOrNull { it.side == side }

    fun fire(side: Int) {
        val target = nearest(side)
        // The pulse moves from the player to the alley while the walker moves toward the player.
        val delay = if (target == null) pulseMs else ceil(
            (target.arrives - now).toDouble() * pulseMs / (target.travel + pulseMs)
        ).toLong()
        val contactTime = now + delay
        pulses += StreetPulse(now, contactTime, target, target?.x(contactTime) ?: (960f + side * 470f),
            target?.chest(contactTime) ?: 550f)
    }

    fun advance(
        dt: Long,
        onShot: (StreetPulse, Boolean) -> Unit = { _, _ -> },
        onContact: (StreetWalker, Boolean) -> Unit = { _, _ -> },
        onSpawn: (StreetWalker) -> Unit = {},
    ) {
        val end = now + dt
        while (true) {
            val eventTime = minOf(nextSpawn, pulses.minOfOrNull { it.arrives } ?: Long.MAX_VALUE,
                walkers.minOfOrNull { it.arrives } ?: Long.MAX_VALUE)
            if (eventTime > end) break
            now = eventTime
            pulses.removeAll { pulse ->
                if (pulse.arrives != now) return@removeAll false
                val hit = pulse.target != null && walkers.remove(pulse.target)
                if (hit) cleared++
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
            if (nextSpawn == now) {
                val speed = 1f + (finalSpeed - 1f) * (now.toFloat() / roundMs).coerceIn(0f, 1f)
                lastSide = if (nextId % 2 == 0) if (random.nextBoolean()) 1 else -1 else -lastSide
                val walker = StreetWalker(nextId++, lastSide, random.nextInt(6), now, (approachMs / speed).toLong())
                walkers += walker
                onSpawn(walker)
                nextSpawn += (intervalMs / speed).toLong()
            }
        }
        now = end
    }
}
