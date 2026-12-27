package com.activekids.game.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.random.Random

class TrailCourseTest {
    private fun plan(seed: Int = 1, first: Float = 300f, every: Float = 200f) = TrailPlan(seed, 0.03f, first, every, 270f)

    private fun nodes(seed: Int, from: Float, count: Int, plan: TrailPlan = plan(seed)): List<FloatArray> {
        val course = TrailCourse(Random(seed), plan).apply { restart(from) }
        val first = (from / TrailCourse.STEP).toInt()
        val part = FloatArray(TrailCourse.NODES * TrailCourse.NODE_FLOATS)
        return (0 until count).map { i ->
            course.copyNodes(first + i, part)
            part.copyOf(TrailCourse.NODE_FLOATS)
        }
    }

    private fun FloatArray.at(i: Int) = floatArrayOf(this[i], this[i + 1], this[i + 2])
    private fun dot(a: FloatArray, b: FloatArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
    private fun distance(a: FloatArray, b: FloatArray) = sqrt((0..2).sumOf { ((a[it] - b[it]) * (a[it] - b[it])).toDouble() }).toFloat()

    @Test
    fun theRoadIsUnbrokenAndItsFramesStaySquare() {
        for (seed in 1..6) nodes(seed, 0f, 2_400).zipWithNext().forEachIndexed { i, (a, b) ->
            val where = "seed $seed, ${i * TrailCourse.STEP} m"
            assertEquals(where, TrailCourse.STEP, distance(a.at(0), b.at(0)), 0.06f)
            assertTrue("The land jumps at $where", distance(a.at(12), b.at(12)) < 1.7f)
            for (v in listOf(4, 8)) assertEquals(where, 1f, dot(a.at(v), a.at(v)), 0.01f)
            assertEquals(where, 0f, dot(a.at(4), a.at(8)), 0.01f)
            assertTrue("The road kinks at $where", dot(a.at(8), b.at(8)) > 0.98f)
            // Up, right and the way ahead make one frame: nothing on the road is mirrored.
            val r = a.at(4)
            val u = a.at(8)
            val ahead = floatArrayOf(r[1] * u[2] - r[2] * u[1], r[2] * u[0] - r[0] * u[2], r[0] * u[1] - r[1] * u[0])
            assertTrue("Runs backward at $where", dot(ahead, FloatArray(3) { b[it] - a[it] }) > TrailCourse.STEP * 0.93f)
        }
    }

    @Test
    fun aLoopGoesUpsideDownAndComesOutBesideItself() {
        val plan = plan()
        val loop = checkNotNull(plan.after(0f) { it.kind == TrailSpecial.LOOP })
        val road = nodes(2, loop.start - 15f, 90, plan)
        assertTrue(road.any { it[9] < -0.95f })
        val top = road.maxOf { it[1] } - road.first()[1]
        assertTrue("$top m high", top in 24f..38f)
        assertEquals(road.first()[1], road[80][1], 0.5f)
        // Where the way out crosses the way in, there is a road's width between them.
        val start = road[10]
        val out = road.subList(50, 80).minBy { abs(it[1] - start[1]) + abs(dot(FloatArray(3) { i -> it[i] - start[i] }, floatArrayOf(-start[6], 0f, start[4]))) }
        assertTrue(abs(dot(FloatArray(3) { out[it] - start[it] }, start.at(4))) > 7.9f)
        // The land stays level below it.
        assertTrue(road.take(75).all { abs(it[13] - road.first()[13]) < 0.6f })
    }

    @Test
    fun startingLaterInTheCourseWorks() {
        val course = TrailCourse(Random(3), plan()).apply { restart(5_400f) }
        val out = FloatArray(TrailCourse.NODES * TrailCourse.NODE_FLOATS)
        course.copyNodes(3_600 - 8, out)
        assertTrue(out.all { it.isFinite() })
        assertEquals(null, plan(every = 0f).near(350f, 10f, 10f))
    }
}
