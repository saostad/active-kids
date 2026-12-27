package com.activekids.game.motion

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * The shape of the endless road: bends, hills and loops, generated ahead of the runner.
 *
 * Everything on the road is placed by its distance along it, its offset to the side and its height above it.
 * Each node holds the road's own frame and the frame of the land beside it. The land takes the straight way
 * under a loop. Coordinates are x right, y up and z forward at the start; distances are metres.
 */
internal class TrailCourse(private val random: Random, private val loops: TrailLoops) {
    private var nodes = FloatArray(NODE_FLOATS * 1024)
    private var count = 0
    private var firstNode = 0

    private var x = 0f
    private var y = BASE_HEIGHT
    private var z = 0f
    private var heading = 0f
    private var bendStart = 0f
    private var bendLength = 0f
    private var bendAngle = 0f
    private var hillStart = 0f
    private var hillLength = 0f
    private var hillHeight = 0f
    private var hillBase = BASE_HEIGHT

    /** Forgets everything and starts the road at [distance]. */
    fun restart(distance: Float) {
        firstNode = (distance / STEP).toInt() - KEEP_BEHIND
        count = 0
        x = 0f
        y = BASE_HEIGHT
        z = 0f
        heading = 0f
        hillBase = BASE_HEIGHT
        bendStart = firstNode * STEP
        hillStart = bendStart
        bendLength = 0f
        hillLength = 0f
    }

    /** Copies [NODES] nodes from [first] on for the vertex shaders. */
    fun copyNodes(first: Int, out: FloatArray) {
        require(first >= firstNode) { "The road before node $firstNode is gone, asked for $first" }
        while (firstNode + count < first + NODES) extend()
        nodes.copyInto(out, 0, (first - firstNode) * NODE_FLOATS, (first - firstNode + NODES) * NODE_FLOATS)
    }

    /** Drops the road far behind when the next [more] nodes would not fit. Only the stretch around the runner is ever used again. */
    private fun makeRoom(more: Int) {
        if ((count + more) * NODE_FLOATS <= nodes.size) return
        val drop = count - 2 * NODES
        nodes.copyInto(nodes, 0, drop * NODE_FLOATS, count * NODE_FLOATS)
        firstNode += drop
        count -= drop
    }

    fun loopAt(distance: Float) = loops.near(distance, 6f, 6f) != null

    private fun extend() {
        makeRoom((loops.length / STEP).toInt() + 1)
        val s = (firstNode + count) * STEP
        val loop = loops.startingIn(s, STEP)
        if (loop != null) return appendLoop()

        // Bends and hills end before a loop begins, so its frame starts level.
        val room = loops.nextStart(s) - s
        if (s >= bendStart + bendLength) {
            bendStart = s
            bendLength = 170f + random.nextFloat() * 130f
            bendAngle = (random.nextFloat() * 2f - 1f).let { if (it < 0f) it - 0.35f else it + 0.35f } * bendLength * MAX_BEND * 0.37f
            if (bendLength > room) bendAngle = 0f
            if (bendLength > room) bendLength = room.coerceAtLeast(STEP)
        }
        if (s >= hillStart + hillLength) {
            y = hillBase
            hillStart = s
            hillLength = 90f + random.nextFloat() * 110f
            hillHeight = if (random.nextFloat() < 0.65f) 4f + random.nextFloat() * 6f else -3f
            if (hillLength > room) hillHeight = 0f
            if (hillLength > room) hillLength = room.coerceAtLeast(STEP)
        }
        val turn = bendAngle / bendLength * (1f - cos(TWO_PI * (s - bendStart) / bendLength))
        val along = (s - hillStart) / hillLength
        y = hillBase + hillHeight * (1f - cos(TWO_PI * along)) / 2f
        val slope = hillHeight * PI.toFloat() / hillLength * sin(TWO_PI * along)
        val flat = 1f / kotlin.math.sqrt(1f + slope * slope)
        val sinH = sin(heading)
        val cosH = cos(heading)
        // Leaning into the bend, like a race track.
        val roll = turn * BANKING
        val sinR = sin(roll)
        val cosR = cos(roll)
        val ux = -slope * flat * sinH
        val uz = -slope * flat * cosH
        append(
            x, y, z,
            cosH * cosR - ux * sinR, -flat * sinR, -sinH * cosR - uz * sinR,
            ux * cosR + cosH * sinR, flat * cosR, uz * cosR - sinH * sinR,
            x, y, z, cosH, -sinH,
        )
        heading += turn * STEP
        x += sinH * flat * STEP
        z += cosH * flat * STEP
    }

    /** A full circle upward that also moves sideways, so the way out passes the way in. */
    private fun appendLoop() {
        val steps = (loops.length / STEP).toInt()
        val fx = sin(heading)
        val fz = cos(heading)
        val start = count
        val startX = x
        val startY = y
        val startZ = z
        var angle = 0f
        for (i in 0 until steps) {
            val t = i / steps.toFloat()
            // Curves in and out gently instead of slamming into a circle.
            val curve = minOf(t / LOOP_EASE, (1f - t) / LOOP_EASE, 1f) / (1f - LOOP_EASE)
            val sinA = sin(angle)
            val cosA = cos(angle)
            append(x, y, z, fz, 0f, -fx, -sinA * fx, cosA, -sinA * fz, 0f, startY, 0f, fz, -fx)
            val aside = LOOP_ASIDE / steps * (1f - cos(TWO_PI * t))
            x += cosA * fx * STEP + fz * aside
            y += sinA * STEP
            z += cosA * fz * STEP - fx * aside
            angle += TWO_PI * curve / steps
        }
        for (i in 0 until steps) {
            val at = (start + i) * NODE_FLOATS + GROUND
            val t = i / steps.toFloat()
            nodes[at] = startX + (x - startX) * t
            nodes[at + 2] = startZ + (z - startZ) * t
        }
        y = startY
        hillBase = startY
        val end = (firstNode + count) * STEP
        bendStart = end
        bendLength = 0f
        hillStart = end
        hillLength = 0f
    }

    private fun append(
        px: Float, py: Float, pz: Float, rx: Float, ry: Float, rz: Float, ux: Float, uy: Float, uz: Float,
        gx: Float, gy: Float, gz: Float, grx: Float, grz: Float,
    ) {
        var at = count * NODE_FLOATS
        fun put(a: Float, b: Float, c: Float) {
            nodes[at] = a
            nodes[at + 1] = b
            nodes[at + 2] = c
            at += 4
        }
        put(px, py, pz)
        put(rx, ry, rz)
        put(ux, uy, uz)
        put(gx, gy, gz)
        put(grx, 0f, grz)
        count++
    }

    companion object {
        const val STEP = 1.5f
        /** Nodes the shaders get at a time: the road from a little behind the camera to the horizon. */
        const val NODES = 128
        const val KEEP_BEHIND = 16
        /** Road position, right and up, then land position and right, each as a vec4. */
        const val NODE_FLOATS = 20
        const val GROUND = 12
        const val BASE_HEIGHT = 7f
        /** The land folds over itself in bends tighter than this, per metre. */
        const val MAX_BEND = 1f / 210f
        const val LOOP_ASIDE = 12f
        const val LOOP_EASE = 0.2f
        const val BANKING = 34f
        private const val TWO_PI = 2f * PI.toFloat()
    }
}

/** Loops at fixed places on the road: the first [first] metres in, then one [every] metres. None when [every] is 0. */
internal class TrailLoops(val first: Float, val every: Float, val length: Float) {
    fun nextStart(s: Float): Float =
        if (every <= 0f) Float.MAX_VALUE else if (s <= first) first else first + every * kotlin.math.ceil((s - first) / every)

    fun startingIn(s: Float, step: Float): Float? = nextStart(s).takeIf { it < s + step }

    /** The loop that covers [s] or begins within [before] metres of it, or ended less than [after] metres ago. */
    fun near(s: Float, before: Float, after: Float): Float? {
        if (every <= 0f) return null
        val start = nextStart(s - length - after)
        return start.takeIf { it <= s + before }
    }
}
