package com.activekids.game.motion

import com.activekids.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** A child of real size kicks, runs, steps and jumps in front of cameras at different heights, angles and distances. */
class TrailKickTest {
    private class P3(val x: Float, val y: Float, val z: Float)

    /** Metres: y up from the floor, z away from the camera. */
    private class Camera(val height: Float, val tiltDownDegrees: Float, val distance: Float) {
        fun project(p: P3): Point {
            val tilt = Math.toRadians(tiltDownDegrees.toDouble()).toFloat()
            val z = p.z + distance
            val y = p.y - height
            val depth = z * cos(tilt) - y * sin(tilt)
            return Point(960f + 1450f * p.x / depth, 540f - 1450f * (y * cos(tilt) + z * sin(tilt)) / depth)
        }

        override fun toString() = "camera ${height}m high, tilted $tiltDownDegrees°, ${distance}m away"
    }

    /** Angles in degrees: thigh and shin forward from hanging down, and the whole leg out to the side. */
    private class LegAt(val thigh: Float = 0f, val shin: Float = thigh, val out: Float = 4f)

    private class Child(val stature: Float) {
        private val torso = stature * 0.27f
        private val part = stature * 0.23f
        private fun rad(d: Float) = d * PI.toFloat() / 180f

        fun pose(camera: Camera, left: LegAt = LegAt(), right: LegAt = LegAt(), x: Float = 0f, up: Float = 0f, down: Float = 0f, random: Random? = null): MotionPose {
            val hip = part * 2f + stature * 0.04f + up - down
            fun seen(p: P3) = camera.project(p).let { if (random == null) it else Point(it.x + (random.nextFloat() - 0.5f) * 8f, it.y + (random.nextFloat() - 0.5f) * 8f) }
            fun leg(side: Float, at: LegAt): Leg {
                val fold = if (down > 0f) Math.toDegrees(kotlin.math.acos((1f - down / (2f * part)).toDouble())).toFloat() else 0f
                fun next(from: P3, forward: Float) = P3(
                    from.x + side * part * sin(rad(at.out)), from.y - part * cos(rad(forward)) * cos(rad(at.out)), from.z - part * sin(rad(forward)),
                )
                val top = P3(x + side * 0.08f, hip, 0f)
                val knee = next(top, at.thigh + fold)
                return Leg(seen(top), seen(knee), seen(next(knee, at.shin - fold)))
            }
            fun arm(side: Float) = Arm(seen(P3(x + side * 0.13f, hip + torso, 0f)), seen(P3(x + side * 0.2f, hip, 0f)))
            val l = arm(-1f)
            val r = arm(1f)
            val h = seen(P3(x, hip, 0f))
            return MotionPose(l, r, h, h.y - (l.shoulder.y + r.shoulder.y) / 2f, leg(-1f, left), leg(1f, right))
        }
    }

    private val cameras = listOf(
        Camera(0.4f, -8f, 2.4f), Camera(0.8f, 0f, 2.6f), Camera(1.2f, 10f, 2.4f), Camera(1.7f, 22f, 2.6f), Camera(2.1f, 30f, 2.8f), Camera(1f, 5f, 3.8f),
    )
    private val children = listOf(Child(1.05f), Child(1.25f), Child(1.8f))

    private fun ease(t: Float) = t.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
    private fun between(a: LegAt, b: LegAt, t: Float) = LegAt(a.thigh + (b.thigh - a.thigh) * t, a.shin + (b.shin - a.shin) * t, a.out + (b.out - a.out) * t)

    /** Goes from one position to the next, each over its own milliseconds. */
    private fun moving(at: Long, vararg steps: Pair<Long, LegAt>): LegAt {
        var from = LegAt()
        var start = 0L
        for ((ms, to) in steps) {
            if (at < start + ms) return between(from, to, ease((at - start) / ms.toFloat()))
            start += ms
            from = to
        }
        return from
    }

    private val rest = LegAt()
    /** Lifts the knee, stretches the leg and puts it down; and a leg thrown out to the side. */
    private val kicks: Map<String, (Long) -> LegAt> = mapOf(
        "front kick" to { t -> moving(t, 180L to LegAt(80f, 5f), 130L to LegAt(82f, 62f), 150L to LegAt(70f, 0f), 180L to rest) },
        "low side kick" to { t -> moving(t, 220L to LegAt(0f, 0f, 48f), 100L to LegAt(0f, 0f, 48f), 220L to rest) },
        "high side kick" to { t -> moving(t, 220L to LegAt(0f, 0f, 65f), 80L to LegAt(0f, 0f, 65f), 250L to rest) },
        "football kick" to { t -> moving(t, 200L to LegAt(-20f, -75f), 180L to LegAt(55f, 45f, 12f), 240L to rest) },
    )

    /** Runs a whole logic, so a kick has to get along with jumping, ducking and steering. */
    private inner class Session(val camera: Camera, val child: Child, val everyMs: Long, seed: Int = 1) {
        private val random = Random(seed)
        val trail = TrailDashLogic(
            approachMs = 1_000_000L, spacingMs = 1_000_000L, stepFraction = AppSettings().runnerStepPercent / 100f, jumpFraction = AppSettings().runnerJumpPercent / 100f,
            jumpMs = 600L, enableAdvancedFeatures = true,
        ).apply {
            rivals = true
            calibrate(0, child.pose(camera))
        }
        val runner get() = checkNotNull(trail.runner(0))
        var throws = 0
        var jumps = 0
        val lanes = HashSet<TrailLane>()
        var ducked = false

        fun play(ms: Long, body: (Long) -> MotionPose) {
            var pose = body(0L)
            var next = 0L
            for (time in 0L until ms step 8L) {
                if (time >= next) {
                    pose = body(time).copy(sampleIntervalMs = everyMs)
                    next += everyMs
                }
                runner.heldThrow = TrailThrow.BALL
                val before = runner.jumpProgress(trail.elapsedMs)
                trail.advance(8L, pose)
                throws += trail.events.count { it.type == TrailEventType.THROWN }
                if (runner.jumpProgress(trail.elapsedMs) < before) jumps++
                lanes += runner.lane
                ducked = ducked || runner.ducking
            }
        }

        fun stand(ms: Long) = play(ms) { child.pose(camera, random = random) }
        fun kick(right: Boolean, leg: (Long) -> LegAt) = play(700L) { t -> child.pose(camera, left = if (right) rest else leg(t), right = if (right) leg(t) else rest, random = random) }
        /** [high] degrees of the thigh; the shin hangs back. */
        fun run(ms: Long, high: Float, heel: Float) = play(ms) { t ->
            fun leg(phase: Float) = maxOf(0f, sin(2f * PI.toFloat() * (t / 620f + phase))).let { LegAt(high * it, -heel * it) }
            child.pose(camera, leg(0f), leg(0.5f), random = random)
        }
    }

    private fun everywhere(test: (Camera, Child, Long, String) -> Unit) {
        for (camera in cameras) for (child in children) for (every in listOf(17L, 33L, 66L)) test(camera, child, every, "$camera, ${child.stature}m tall, a sample every $every ms")
    }

    @Test
    fun oneKickThrowsOnceAndIsNoJumpDuckOrStep() {
        for ((name, leg) in kicks) everywhere { camera, child, every, where ->
            // From up there a foot in front of the body is as low in the picture as the other one.
            if (name == "front kick" && camera.tiltDownDegrees > 25f) return@everywhere
            for (right in listOf(true, false)) {
                val session = Session(camera, child, every)
                session.stand(900L)
                assertEquals("Standing, $where", 0, session.throws)
                session.kick(right, leg)
                assertEquals("$name, $where", 1, session.throws)
                session.stand(400L)
                session.kick(!right, leg)
                session.stand(400L)
                assertEquals("Second $name, $where", 2, session.throws)
                assertEquals("$name jumped, $where", 0, session.jumps)
                assertEquals("$name changed the lane, $where", setOf(TrailLane.CENTER), session.lanes)
                assertTrue("$name ducked, $where", !session.ducked)
            }
        }
    }

    @Test
    fun runningSteppingJumpingAndDuckingAreNoKicks() = everywhere { camera, child, every, where ->
        val session = Session(camera, child, every)
        session.stand(600L)
        session.run(8_000L, high = 32f, heel = 22f)
        assertEquals("Running on the spot, $where", 0, session.throws)
        // Out and back again; one foot after the other.
        for ((from, to) in listOf(0f, 0.45f, 0f, -0.45f, 0f).zipWithNext()) {
            session.play(900L) { t ->
                val step = ease(t / 420f)
                val lift = maxOf(0f, sin(PI.toFloat() * t / 210f)) * if (t < 420L) 1f else 0f
                val first = LegAt(18f * lift, -14f * lift, 4f + 14f * lift)
                child.pose(camera, if (t < 210L) first else rest, if (t < 210L) rest else first, x = from + (to - from) * step)
            }
        }
        assertEquals("Side steps, $where", 0, session.throws)
        repeat(3) {
            session.play(900L) { t ->
                val crouch = maxOf(0f, sin(PI.toFloat() * t / 260f)) * if (t < 260L) 0.10f else 0f
                val up = maxOf(0f, sin(PI.toFloat() * (t - 260L) / 420f)) * if (t in 260L..680L) 0.16f else 0f
                child.pose(camera, up = up, down = crouch * child.stature)
            }
            session.play(1_200L) { t -> child.pose(camera, down = maxOf(0f, sin(PI.toFloat() * t / 1_200f)) * 0.2f * child.stature) }
        }
        assertEquals("Jumps and ducks, $where", 0, session.throws)
    }

    @Test
    fun aKickBetweenStepsStillCounts() {
        for (camera in cameras.take(3)) for (child in children) {
            val session = Session(camera, child, 33L)
            session.run(5_000L, high = 30f, heel = 20f)
            session.kick(true, kicks.getValue("high side kick"))
            assertEquals("$camera, ${child.stature}m", 1, session.throws)
        }
    }

    @Test
    fun withoutLegsInThePictureARaisedHandThrows() {
        val session = Session(cameras[1], children[1], 33L)
        fun half(up: Boolean) = session.child.pose(session.camera).let {
            it.copy(leftLeg = null, rightLeg = null, right = it.right.copy(hand = if (up) Point(it.right.shoulder.x, it.right.shoulder.y - it.torsoHeight * 0.6f) else it.right.hand))
        }
        session.play(1_000L) { half(up = false) }
        session.play(300L) { half(up = true) }
        assertEquals("The legs may be back in a moment", 0, session.throws)
        session.play(800L) { half(up = false) }
        session.play(400L) { half(up = true) }
        assertEquals(1, session.throws)
    }
}
