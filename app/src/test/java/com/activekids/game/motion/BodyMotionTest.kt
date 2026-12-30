package com.activekids.game.motion

import com.activekids.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Plays a child of real size in front of cameras at different heights, angles and distances.
 * Every camera must give the same answer, which is what a fixed picture position could never do.
 */
class BodyMotionTest {
    private class P3(val x: Float, val y: Float, val z: Float)

    /** Metres: [y] up from the floor, [z] away from the camera. */
    private class Camera(val height: Float, val tiltDownDegrees: Float, val distance: Float, val focal: Float = 1450f) {
        fun project(p: P3): Point {
            val tilt = Math.toRadians(tiltDownDegrees.toDouble()).toFloat()
            val z = p.z + distance
            val y = p.y - height
            val depth = z * cos(tilt) - y * sin(tilt)
            val up = y * cos(tilt) + z * sin(tilt)
            return Point(960f + focal * p.x / depth, 540f - focal * up / depth)
        }

        override fun toString() = "camera ${height}m high, tilted $tiltDownDegrees°, ${distance}m away"
    }

    /** [stature] in metres. Segment lengths follow average body proportions. */
    private class Child(val stature: Float) {
        val torso = stature * 0.27f
        val thigh = stature * 0.23f
        val shin = stature * 0.23f
        val ankle = stature * 0.04f
        val standingHip = thigh + shin + ankle

        /** [hip] height of the hips; [feet] height of the ankles above standing; legs fold forward when [seated]. */
        fun pose(camera: Camera, hip: Float = standingHip, feet: Float = 0f, lean: Float = 0f, footForward: Float = 0f, seated: Boolean = false, x: Float = 0f): MotionPose {
            val ankleY = ankle + feet
            val half = (hip - ankleY).coerceAtLeast(0.02f) / 2f
            val kneeForward = kotlin.math.sqrt(max(0f, thigh * thigh - half * half)) * if (seated) 0.6f else 1f
            fun leg(side: Float) = Leg(
                camera.project(P3(x + side * 0.08f, hip, 0f)),
                camera.project(P3(x + side * if (seated) 0.24f else 0.09f, ankleY + half, -kneeForward)),
                camera.project(P3(x + side * 0.09f, ankleY, -footForward)),
            )
            val shoulderY = hip + torso * cos(lean)
            val shoulderZ = -torso * sin(lean)
            fun arm(side: Float) = Arm(
                camera.project(P3(x + side * 0.13f, shoulderY, shoulderZ)),
                camera.project(P3(x + side * 0.2f, shoulderY - torso, shoulderZ)),
            )
            val left = arm(-1f)
            val right = arm(1f)
            val hipPoint = camera.project(P3(x, hip, 0f))
            val dy = hipPoint.y - (left.shoulder.y + right.shoulder.y) / 2f
            return MotionPose(left, right, hipPoint, dy.coerceAtLeast(20f), leg(-1f), leg(1f))
        }
    }

    private val cameras = listOf(
        Camera(0.4f, -8f, 2.4f), Camera(0.8f, 0f, 2.6f), Camera(1.2f, 10f, 2.4f),
        Camera(1.7f, 22f, 2.6f), Camera(2.1f, 30f, 2.8f), Camera(1f, 5f, 3.8f),
    )
    private val children = listOf(Child(1.05f), Child(1.25f), Child(1.8f))

    private class Session(val frameMs: Long, val settings: AppSettings = AppSettings()) {
        val controls = RetroSonicControls(settings)
        fun step(pose: MotionPose) = controls.update(frameMs, pose.copy(sampleIntervalMs = frameMs), autoSpinDash = false)

        /** Runs [ms] of movement; [at] gets 0..1. Returns the first time each state was on, or null. */
        fun play(ms: Long, at: (Float) -> MotionPose): Pair<Long?, Long?> {
            var down: Long? = null
            var jump: Long? = null
            val steps = (ms / frameMs).toInt()
            for (i in 1..steps) {
                val state = step(at(i / steps.toFloat()))
                if (state.crouching && down == null) down = i * frameMs
                if (state.jumping && jump == null) jump = i * frameMs
            }
            return down to jump
        }
    }

    private fun ease(t: Float) = t * t * (3f - 2f * t)

    private fun everywhere(frameTimes: List<Long> = listOf(16L, 33L, 66L), test: (Camera, Child, Long, String) -> Unit) {
        for (camera in cameras) for (child in children) for (frameMs in frameTimes) {
            test(camera, child, frameMs, "$camera, ${child.stature}m tall, a sample every $frameMs ms")
        }
    }

    private fun Child.sitTo(camera: Camera, t: Float): MotionPose {
        val e = ease(t)
        return pose(camera, hip = standingHip + (0.1f * stature - standingHip) * e, lean = 0.5f * sin(Math.PI.toFloat() * t), footForward = 0.2f * stature * e, seated = t > 0.6f)
    }

    @Test
    fun `sitting presses Down before the player reaches the floor from every camera position`() {
        everywhere { camera, child, frameMs, where ->
            val session = Session(frameMs)
            assertEquals(where, null to null, session.play(700L) { child.pose(camera) })
            val sitMs = 600L
            val (down, jump) = session.play(sitMs) { child.sitTo(camera, it) }
            assertTrue("Down came after ${down ?: "never"} of $sitMs ms: $where", down != null && down <= 460L)
            assertEquals("Sitting down is not a jump: $where", null, jump)
            repeat(40) { assertTrue("Down was released while seated: $where", session.step(child.sitTo(camera, 1f)).crouching) }
            val (_, rising) = session.play(800L) { child.sitTo(camera, 1f - it) }
            assertEquals("Standing up is not a jump: $where", null, rising)
            repeat(10) { assertEquals("Buttons left pressed after standing up: $where", 0, session.step(child.pose(camera)).buttonMask) }
        }
    }

    @Test
    fun `moving the camera during a round never holds Down and the next sit still counts`() {
        for (child in children) for (from in cameras) for (to in cameras) {
            if (from === to) continue
            val where = "from $from to $to, ${child.stature}m tall"
            val session = Session(33L)
            session.play(500L) { child.pose(from) }
            // Someone picks the phone up and puts it somewhere else within half a second.
            session.play(500L) {
                child.pose(Camera(
                    from.height + (to.height - from.height) * it, from.tiltDownDegrees + (to.tiltDownDegrees - from.tiltDownDegrees) * it,
                    from.distance + (to.distance - from.distance) * it,
                ))
            }
            session.play(300L) { child.pose(to) }
            repeat(30) { assertFalse("Down held while standing $where", session.step(child.pose(to)).crouching) }
            val (down, _) = session.play(600L) { child.sitTo(to, it) }
            assertTrue("Down came after ${down ?: "never"} ms $where", down != null && down <= 500L)
        }
    }

    @Test
    fun `a jump presses B by the time the feet leave the floor from every camera position`() {
        everywhere(listOf(16L, 33L)) { camera, child, frameMs, where ->
            val session = Session(frameMs)
            session.play(700L) { child.pose(camera) }
            val dip = child.stature * 0.12f
            // Bend for 240 ms, push for 160 ms, then fly.
            val (_, early) = session.play(240L) { child.pose(camera, hip = child.standingHip - dip * ease(it)) }
            assertEquals("Bending the knees is not a jump: $where", null, early)
            val launchSpeed = 2f * dip / 0.16f
            val (_, push) = session.play(160L) { child.pose(camera, hip = child.standingHip - dip * (1f - it * it)) }
            val (_, flight) = session.play(120L) {
                val t = it * 0.12f
                val height = launchSpeed * t - 4.9f * t * t
                child.pose(camera, hip = child.standingHip + height, feet = height)
            }
            val latency = push?.let { it - 160L } ?: flight
            // Feet still on the floor at 0 ms: the push-off itself has to press B.
            assertTrue("B came $latency ms after takeoff: $where", latency != null && latency <= 0L)
        }
    }

    private fun groundedMoves(child: Child, camera: Camera) =
        listOf<Pair<String, (Float) -> MotionPose>>(
            "half squat" to { t -> child.pose(camera, hip = child.standingHip - child.stature * 0.13f * sin(Math.PI.toFloat() * t)) },
            "bow" to { t -> child.pose(camera, lean = 1.2f * sin(Math.PI.toFloat() * t)) },
            "side step" to { t -> child.pose(camera, x = 0.4f * sin(Math.PI.toFloat() * t)) },
            "march" to { t ->
                val lift = child.stature * 0.12f * sin(Math.PI.toFloat() * t)
                val stand = child.pose(camera)
                stand.copy(leftLeg = child.pose(camera, feet = lift).leftLeg)
            },
        )

    @Test
    fun trailDoesNotPredictJumpsFromGroundedMovementsAtTvTrackingRates() {
        val settings = AppSettings(motionLeadMs = 120)
        everywhere(listOf(67L, 84L, 100L, 117L)) { camera, child, interval, where ->
            for ((name, move) in groundedMoves(child, camera)) for (duration in listOf(750, 900, 1200)) {
                val trail = TrailDashLogic(60_000, 60_000, .55f, .25f, 600, enableAdvancedFeatures = true,
                    motionTuning = settings.bodyMotionTuning)
                val rest = child.pose(camera)
                trail.calibrate(0, rest)
                val runner = checkNotNull(trail.runner(0))
                val start = runner.jumpStartedAtMs
                var frame = rest
                var due = 0L
                for (t in 0L..2200L step 16L) {
                    if (t >= due) {
                        val raw = if (due in 700..700 + duration) move((due - 700) / duration.toFloat()) else rest
                        val measured = raw.copy(sampleIntervalMs = interval)
                        frame = measured.copy(takeoffSample = measured, captureMs = due, captureAgeMs = 155)
                        due += interval
                    }
                    trail.advance(16, frame)
                    assertEquals("$name at $t ms, $where, ${runner.takeoff.source}", start, runner.jumpStartedAtMs)
                }
            }
        }
    }

    @Test
    fun `half squats bends and marching press nothing`() {
        everywhere(listOf(16L, 33L)) { camera, child, frameMs, where ->
            val moves = groundedMoves(child, camera)
            for ((name, move) in moves) {
                val session = Session(frameMs)
                session.play(700L) { child.pose(camera) }
                assertEquals("$name: $where", null to null, session.play(900L, move))
            }
        }
    }

    @Test
    fun `runner games jump on the push-off and ignore a moved camera`() {
        val child = children[1]
        val from = cameras[1]
        val horse = HorseJumpLogic(jumpFraction = 0.25f, fences = emptyList())
        val trail = TrailDashLogic(
            approachMs = 60_000L, spacingMs = 60_000L, stepFraction = 0.45f, jumpFraction = 0.25f, jumpMs = 600L, enableAdvancedFeatures = true,
        )
        var jumped = 0
        fun step(pose: MotionPose) {
            val sample = pose.copy(sampleIntervalMs = 33L)
            horse.advance(33L, sample)
            trail.advance(33L, sample)
            if (horse.didJumpThisStep) jumped++
        }
        horse.calibrate(child.pose(from))
        trail.calibrate(0, child.pose(from))
        repeat(20) { step(child.pose(from)) }
        val dip = child.stature * 0.12f
        for (i in 1..7) step(child.pose(from, hip = child.standingHip - dip * ease(i / 7f)))
        for (i in 1..5) step(child.pose(from, hip = child.standingHip - dip * (1f - (i / 5f) * (i / 5f))))
        assertEquals("Horse Jump must take off before the feet leave the floor", 1, jumped)
        assertTrue("Trail Dash must take off before the feet leave the floor", trail.jumpProgress < 1f)
        repeat(60) { step(child.pose(from)) }
        assertEquals(1, jumped)

        // The phone slips a little: everything moves down in the picture.
        val slipped = Camera(from.height + 0.12f, from.tiltDownDegrees - 1f, from.distance)
        repeat(60) {
            step(child.pose(slipped))
            assertFalse("A moved camera is not a duck", trail.ducking)
        }
    }

    /** Real phone intervals under load. A short hop costs a tall player much less
     * as a fraction of torso height. Cover the time of takeoff between camera samples. */
    @Test
    fun shortHopsWithALowCameraRateForChildrenAndAdults() {
        var misses = 0
        for (child in children) for (cropped in 0..2) {
            var missed = 0
            var count = 0
            for (camera in cameras) for (ms in listOf(67L, 83L, 100L, 117L)) for (phase in listOf(0L,ms/2)) {
                val trail = TrailDashLogic(60_000, 60_000, .55f, .25f, 600, enableAdvancedFeatures = true)
                fun frame(lift: Float): MotionPose {
                    val pose = child.pose(camera, hip = child.standingHip + lift, feet = lift).copy(sampleIntervalMs = ms)
                    return when (cropped) {
                        1 -> pose.copy(measuredTorso = false, measuredHip = true)
                        2 -> pose.copy(leftLeg = null, rightLeg = null)
                        else -> pose
                    }
                }
                trail.calibrate(0, frame(0f))
                val runner = checkNotNull(trail.runner(0))
                var hops = 0
                for (t in -ms * 8 + phase..1500L step ms) {
                    val y = .079f * TrailMotion.arc(t / 280f)
                    val start = runner.jumpStartedAtMs
                    trail.advance(ms, frame(y))
                    if (runner.jumpStartedAtMs != start) hops++
                }
                assertTrue("Duplicated a short hop", hops <= 1)
                if (hops == 0) missed++
                count++
            }
            println("Short hops height=${child.stature} crop=$cropped missed=$missed/$count")
            misses += missed
        }
        assertEquals(0, misses)
    }

    @Test
    fun noJumpWhenWalkingInEitherDirectionAtPhoneTrackingSpeeds() {
        var falseHops = 0
        for (child in children) for (camera in cameras) for (ms in listOf(67L,100L,117L)) for (crop in 0..2) {
            val trail = TrailDashLogic(60_000, 60_000, .55f, .25f, 600, enableAdvancedFeatures = true)
            trail.calibrate(0, child.pose(camera))
            val r = checkNotNull(trail.runner(0))
            for (t in -500L..3100L step ms) {
                val offset = if (t < 1300L) ease(t / 1300f) else 1f - ease((t - 1300L) / 1300f)
                val d = camera.distance + 1.15f * offset
                val p = child.pose(Camera(camera.height, camera.tiltDownDegrees, d)).copy(sampleIntervalMs = ms)
                val before = r.jumpStartedAtMs
                trail.advance(ms, when (crop) {
                    1 -> p.copy(leftLeg = null, rightLeg = null)
                    2 -> p.copy(leftLeg = p.leftLeg?.copy(ankle = null, foot = null),
                        rightLeg = p.rightLeg?.copy(ankle = null, foot = null))
                    else -> p
                })
                if (before != r.jumpStartedAtMs) {
                    falseHops++
                    println("Spurious $camera $ms $crop ${child.stature} $t")
                }
            }
        }
        assertEquals(0,falseHops)
    }

    @Test
    fun trailStepsInDepthDoNotJumpAndTwoHopsAtTheNewDistanceCountTwice() {
        var failures = 0
        var phantom = 0
        var cases = 0
        for (child in children) for (camera in cameras) for (ms in listOf(17L, 33L, 66L)) {
            val trail = TrailDashLogic(60_000, 60_000, .55f, .25f, 600, enableAdvancedFeatures = true)
            trail.calibrate(0, child.pose(camera))
            val runner = checkNotNull(trail.runner(0))
            var jumps = 0
            fun sample(pose: MotionPose) {
                val previous = runner.jumpStartedAtMs
                trail.advance(ms, pose.copy(sampleIntervalMs = ms))
                if (runner.jumpStartedAtMs != previous) jumps++
            }
            val far = Camera(camera.height, camera.tiltDownDegrees, camera.distance + 1.3f)
            repeat(18) { sample(child.pose(camera)) }
            for (i in 0L..1150L step ms) {
                val d = camera.distance + (far.distance - camera.distance) * ease(i / 1150f)
                sample(child.pose(Camera(camera.height, camera.tiltDownDegrees, d)))
            }
            repeat(24) { sample(child.pose(far)) }
            if (jumps > 0) println("Drift $camera at $ms for ${child.stature}: $jumps")
            phantom += jumps
            jumps = 0
            repeat(2) {
                for (i in 0L..1050L step ms) {
                    val up = if (i < 400L) .16f * sin(Math.PI.toFloat() * i / 400) else 0f
                    sample(child.pose(far, hip = child.standingHip + up, feet = up))
                }
            }
            if (jumps != 2) {
                println("Pair $camera at $ms for ${child.stature}: $jumps")
                failures++
            }
            cases++
        }
        println("Depth test cases=$cases falseJumps=$phantom incorrectPairs=$failures")
        assertEquals(0, phantom)
        assertEquals(0, failures)
    }

    @Test
    fun `a new player of another size is measured again`() {
        val camera = cameras[2]
        val session = Session(33L)
        session.play(700L) { Child(1.8f).pose(camera) }
        val child = Child(1.05f)
        session.play(1_500L) { child.pose(camera) }
        assertFalse(session.step(child.pose(camera)).crouching)
        assertTrue((session.play(600L) { child.sitTo(camera, it) }.first ?: 999L) <= 480L)
    }

    @Test
    fun `reacting ahead of time is a setting`() {
        fun downAt(leadMs: Int): Long {
            val session = Session(16L, AppSettings(motionLeadMs = leadMs))
            session.play(700L) { children[1].pose(cameras[1]) }
            return session.play(600L) { children[1].sitTo(cameras[1], it) }.first!!
        }
        assertTrue("${downAt(100)} should be earlier than ${downAt(0)}", downAt(100) < downAt(0))
    }
}
