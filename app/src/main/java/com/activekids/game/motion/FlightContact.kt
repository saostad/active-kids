package com.activekids.game.motion

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Effective mass relative to the jet. Anchored stone transfers nearly the
 * whole normal impulse. A light object yields and carries more of it away. */
internal enum class FlightMaterial(val mass: Float, val tint: Int) {
    ROCK(30f, 0xF59654), ICE(3f, 0x96F5FF), WOOD(1f, 0xDDA456),
    LEAVES(.24f, 0x77D449), ALLOY(8f, 0xFFB44C), FIELD(.65f, 0xFF4862)
}

internal data class FlightHit(
    val number: Int, val side: Float, val height: Float, val material: FlightMaterial,
    val impulse: Float, val wing: Float, val barrier: Boolean,
)

/** Collision boxes baked from the same solid primitives as the rendered meshes.
 * Sweep the nose, fuselage and both banks of the wing separately, including the
 * bank angle. Contact is reported once, even if several parts overlap. */
internal class FlightContact(private val scale: Float) {
    fun sweep(
        race: JetstreamRace, startX: Float, startZ: Float, endZ: Float, lift: Float, bank: Float, speed: Float,
    ): FlightHit? {
        val fork = race.branch
        val entry = race.entry
        if (entry?.triple == true) return null
        val type = race.trick
        val shape = (race.checkpoint - 1) % 4
        val sector = race.sector
        val boxes = parts[sector.ordinal]
        val width = race.obstacleRadius * 12f
        val origin = race.obstacle * 12f
        val low = if (origin > 0f) -12f else origin + width
        val high = if (origin < 0f) 12f else origin - width
        val x0 = if (fork == null) startX * 12f else startX * FlightFork.PLAY
        val x1 = if (fork == null) race.position * 12f else race.position * FlightFork.PLAY
        val dy = sin(bank) * scale
        val dx = cos(bank) * scale
        var first = Float.POSITIVE_INFINITY
        var contact: FlightHit? = null
        fun test(index: Int, center: Float, half: Float, barrier: Boolean) {
            val hull = boxes[index]
            val sw = if (!barrier && origin < 0f) -half / 5f else half / 5f
            val size = if (barrier) 1f else half / 5f
            var i = 0
            while (i < hull.size) {
                val a = center + hull[i] * sw
                val b = center + hull[i + 1] * sw
                val left = minOf(a,b)
                val right = maxOf(a,b)
                val bottom = hull[i + 2] * size
                val top = hull[i + 3] * size
                val front = hull[i + 4] * size
                val rear = hull[i + 5] * size
                i += 6
                if (left > maxOf(x0,x1) + 2.96f * scale || right < minOf(x0,x1) - 2.96f * scale) continue
                for (part in jet) {
                    val y = 2.59f + lift + part.side * dy
                    val h = part.height * scale + abs(dy) * part.radius
                    if (bottom > y + h || top < y - h) continue
                    val reach = part.forward * scale
                    if (endZ + front > reach || startZ + rear < part.back * scale) continue
                    val t0 = ((startZ + front - reach) / (startZ - endZ)).coerceAtLeast(0f)
                    val t1 = ((startZ + rear - part.back * scale) / (startZ - endZ)).coerceAtMost(1f)
                    val x = x0 + part.side * dx
                    val r = part.radius * dx
                    val delta = x1 - x0
                    val t = when {
                        delta > 0f -> maxOf(t0, (left - r - x) / delta)
                        delta < 0f -> maxOf(t0, (right + r - x) / delta)
                        else -> t0
                    }
                    if (t > t1 || t >= first) continue
                    val at = x + t * delta
                    if (at + r < left || at - r > right) continue
                    first = t
                    val mat = when (sector) {
                        RallySector.MESA -> if (barrier) FlightMaterial.WOOD else FlightMaterial.ROCK
                        RallySector.FROST -> if (index == 2 || index == 5) FlightMaterial.ALLOY else FlightMaterial.ICE
                        RallySector.FARMS -> if (index == 1 || index == 2) FlightMaterial.ALLOY else FlightMaterial.WOOD
                        RallySector.JUNGLE -> if (index == 2 || index == 5) FlightMaterial.LEAVES else if (index == 1) FlightMaterial.WOOD else FlightMaterial.ROCK
                        RallySector.REEF -> if (index == 1 || index == 2) FlightMaterial.ALLOY else FlightMaterial.ROCK
                        RallySector.SALVAGE -> FlightMaterial.ALLOY
                    }
                    val wing = part.side / 2.96f
                    val impulse = speed / 900f * mat.mass / (1f + mat.mass) * (1f - .55f * abs(wing))
                    contact = FlightHit(race.checkpoint, at.coerceIn(left,right) - (x0 + t * delta),
                        y.coerceIn(bottom,top), mat, impulse, wing, barrier)
                }
            }
        }
        if (fork == null) test(shape, origin, width, false)
        if (!race.bypassed && (type == FlightTrick.CLIMB || type == FlightTrick.DIVE)) {
            test(if (type == FlightTrick.CLIMB) 4 else 5, if (fork != null) 0f else (low + high) / 2f,
                if (fork != null) FlightFork.HALF else (high - low) / 2f, true)
        }
        return contact
    }

    private data class Part(val side: Float, val radius: Float, val height: Float, val forward: Float, val back: Float)
    companion object {
        private val parts = checkNotNull(FlightContact::class.java.getResourceAsStream("/jetstream/contact.bin")).use {
            val bytes = ByteBuffer.wrap(it.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
            Array(RallySector.entries.size) {
                Array(6) { FloatArray(bytes.short.toInt() * 6) { bytes.short.toFloat() / 128f } }
            }.also { check(!bytes.hasRemaining()) }
        }

        // Extents in interceptor.mesh model space, before Jet size and roll.
        private val jet = arrayOf(
            Part(0f, .18f, .15f, 3.85f, 2.1f), Part(0f, .60f, .65f, 2.59f, -2.06f),
            Part(-1.37f, .77f, .24f, 1.53f, -1.8f), Part(1.37f, .77f, .24f, 1.53f, -1.8f),
            Part(-2.55f, .41f, .20f, .72f, -1.65f), Part(2.55f, .41f, .20f, .72f, -1.65f),
        )
    }
}
