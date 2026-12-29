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
 * under a loop. Where the road splits, the [TrailPlan] says how far each road is from this one. Coordinates are x right, y up and z forward at the start; distances are metres.
 */
internal class TrailCourse(private val random: Random, val plan: TrailPlan) {
    private var nodes = FloatArray(STORED * 1024)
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
    fun copyNodes(first: Int, out: FloatArray): Boolean {
        var hasGlass = false
        require(first >= firstNode) { "The road before node $firstNode is gone, asked for $first" }
        while (firstNode + count < first + NODES) extend()
        for (i in 0 until NODES) {
            val from = (first - firstNode + i) * STORED
            val to = i * NODE_FLOATS
            nodes.copyInto(out, to, from, from + STORED)
            val s = (first + i) * STEP
            plan.ribbons(s, out, to + RIBBONS)
            val here = plan.at(s)
            out[to + SPREAD] = here?.spread(s) ?: 0f
            val glass = plan.glassAt(s)
            out[to + GLASS] = glass
            val depth = if (glass > 0f) TrailSection.GORGE * (glass / plan.glass) else 0f
            out[to + GORGE] = maxOf(here?.gorge(s) ?: 0f, depth)
            if (glass > 0f) hasGlass = true
        }
        return hasGlass
    }

    /** Walk a separate copy of this act from its start without allocating renderer geometry. */
    fun outline(length: Float, east: FloatArray, north: FloatArray) {
        restart(0f)
        for (i in east.indices) {
            val node = (length / STEP * i / east.lastIndex).toInt()
            while (firstNode + count <= node) extend()
            val at = (node - firstNode) * STORED + GROUND
            east[i] = nodes[at]
            north[i] = nodes[at + 2]
        }
    }

    /** Drops the road far behind when the next [more] nodes would not fit. Only the stretch around the runner is ever used again. */
    private fun makeRoom(more: Int) {
        if ((count + more) * STORED <= nodes.size) return
        val drop = count - 2 * NODES
        nodes.copyInto(nodes, 0, drop * STORED, count * STORED)
        firstNode += drop
        count -= drop
    }

    private fun extend() {
        makeRoom((TrailSection.CORKSCREW_LENGTH / STEP).toInt() + 1)
        val s = (firstNode + count) * STEP
        val stunt = plan.near(s, STEP, 0f)?.takeIf { it.start >= s }
        if (stunt?.kind == TrailSpecial.LOOP) return appendLoop(stunt)
        if (stunt?.kind == TrailSpecial.CORKSCREW) return appendCorkscrew(stunt)

        // Bends and hills end before a stunt begins, so its frame starts level. A flight keeps straight on.
        val flight = plan.at(s)?.takeIf { it.kind == TrailSpecial.BIG_JUMP }
        // Only look as far ahead as the new bend or hill. A district may consist entirely of switches.
        fun roomFor(length: Float) = if (flight != null) 0f else
            plan.after(s, within = length) { !it.splits }?.let { it.start - s } ?: length
        if (s >= bendStart + bendLength) {
            bendStart = s
            bendLength = 170f + random.nextFloat() * 130f
            val room = roomFor(bendLength)
            bendAngle = (random.nextFloat() * 2f - 1f).let { if (it < 0f) it - 0.35f else it + 0.35f } * bendLength * MAX_BEND * 0.37f
            if (bendLength > room) bendAngle = 0f
            if (bendLength > room) bendLength = (if (flight != null) flight.end - s else room).coerceAtLeast(STEP)
        }
        if (s >= hillStart + hillLength) {
            y = hillBase
            hillStart = s
            hillLength = 90f + random.nextFloat() * 110f
            val room = roomFor(hillLength)
            hillHeight = if (random.nextFloat() < 0.65f) 4f + random.nextFloat() * 6f else -3f
            if (hillLength > room) hillHeight = 0f
            if (hillLength > room) hillLength = (if (flight != null) flight.end - s else room).coerceAtLeast(STEP)
        }
        val turn = bendAngle / bendLength * (1f - cos(TWO_PI * (s - bendStart) / bendLength))
        val along = (s - hillStart) / hillLength
        y = hillBase + hillHeight * (1f - cos(TWO_PI * along)) / 2f
        val slope = hillHeight * PI.toFloat() / hillLength * sin(TWO_PI * along)
        val flat = 1f / kotlin.math.sqrt(1f + slope * slope)
        val sinH = sin(heading)
        val cosH = cos(heading)
        // Leaning into the bend, like a race track.
        // Roads beside this one would rise and sink with it, so a fork is level.
        val roll = turn * BANKING * (1f - ((plan.near(s, 0f, 0f)?.spread(s) ?: 0f) / 6f).coerceAtMost(1f))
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
    private fun appendLoop(loop: TrailSection) {
        val steps = (loop.length / STEP).toInt()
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
        levelOut(start, steps, startX, startY, startZ)
    }

    /** The road rolls once around a line above it, like the inside of a screw. */
    private fun appendCorkscrew(screw: TrailSection) {
        val steps = (screw.length / STEP).toInt()
        val fx = sin(heading)
        val fz = cos(heading)
        val start = count
        val startX = x
        val startY = y
        val startZ = z
        var ahead = 0f
        for (i in 0 until steps) {
            val angle = TWO_PI * TrailSection.smooth(i / steps.toFloat())
            val sinA = sin(angle)
            val cosA = cos(angle)
            // Sideways and up from the line in the middle.
            val aside = -sinA * SCREW_RADIUS
            append(
                startX + fx * ahead + fz * aside, startY + SCREW_RADIUS * (1f - cosA), startZ + fz * ahead - fx * aside,
                cosA * fz, -sinA, -cosA * fx, sinA * fz, cosA, -sinA * fx, 0f, startY, 0f, fz, -fx,
            )
            val turn = (TWO_PI * TrailSection.smooth((i + 1) / steps.toFloat()) - angle) * SCREW_RADIUS
            ahead += kotlin.math.sqrt(STEP * STEP - turn * turn)
        }
        x = startX + fx * ahead
        z = startZ + fz * ahead
        levelOut(start, steps, startX, startY, startZ)
    }

    /** Lays the land straight below a stunt and goes on level after it. */
    private fun levelOut(start: Int, steps: Int, startX: Float, startY: Float, startZ: Float) {
        for (i in 0 until steps) {
            val at = (start + i) * STORED + GROUND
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
        var at = count * STORED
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
        private const val STORED = 20
        const val GLASS = 3 // Spare component of the first path texel.
        const val GROUND = 12
        /** How far the roads spread and how deep the gorge is, in the spare fourths of the land's two. */
        const val SPREAD = 15
        const val GORGE = 19
        /** Then a vec4 for each of the three roads. */
        const val RIBBONS = STORED
        const val NODE_FLOATS = STORED + TrailPlan.RIBBON_FLOATS
        const val BASE_HEIGHT = 7f
        /** The land folds over itself in bends tighter than this, per metre. */
        const val MAX_BEND = 1f / 210f
        const val LOOP_ASIDE = 12f
        const val LOOP_EASE = 0.2f
        const val SCREW_RADIUS = 4.5f
        const val BANKING = 34f
        private const val TWO_PI = 2f * PI.toFloat()
    }
}
