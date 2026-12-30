package com.activekids.game.motion

import com.activekids.pose.FrameTransform
import com.activekids.pose.Landmark
import com.activekids.pose.PoseSmoother
import com.activekids.pose.TrackedPlayer
import com.activekids.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

/**
 * Measures how long Trail Dash takes to follow a real side step, from the first movement of the body to
 * the runner being halfway into the next lane. Samples go through the same smoothing as the camera's.
 */
class TrailResponseTest {
    /** How often a pose arrives and how old it is by then. */
    private class Tracker(val name: String, val everyMs: Long, val delayMs: Long)

    private val trackers = listOf(Tracker("cool phone", 17, 50), Tracker("hot phone", 33, 80), Tracker("slow tracker", 66, 120))

    /** Project a knee dip, push, flight and landing through the real pose filter. Time zero
     * is the last instant with both feet planted. Include repeats at the screen rate. */
    @Test
    fun takeoffDoesNotWaitForTheSmoothedFeetAndOnlyFiresOnce() {
        val tx = FrameTransform(1920f, 1080f, 640f, 480f, false)
        val settings = AppSettings()
        fun playHop(every: Long, phase: Long, immediate: Boolean, dip: Float, lead: Int = settings.motionLeadMs): Int {
            val smoother = PoseSmoother(beta = settings.motionResponse)
            val trail = TrailDashLogic(60_000, 60_000, .55f, .25f, 600, enableAdvancedFeatures = true,
                motionTuning = settings.copy(motionLeadMs = lead).bodyMotionTuning)
            var previous: MotionPose? = null
            var due = -1000L + phase
            var jump: Int? = null
            for (time in -1000L..1200L step 8L) {
                if (previous == null || time >= due) {
                    val h = when {
                        time < -360 -> 0f
                        time < -160 -> -dip * minimumJerk((time + 360f) / 200f)
                        time < 0 -> -dip * (1f - ((time + 160f) / 160f) * ((time + 160f) / 160f))
                        time <= 400 -> TrailMotion.arc(time / 400f) * .41f
                        else -> 0f
                    }
                    val foot = maxOf(h, 0f)
                    val marks = List(33) { i ->
                        val y = when (i) {
                            11, 12 -> .40f - .2f * h
                            25, 26 -> .75f - .10f * (h + foot)
                            in 27..32 -> .90f - .20f * foot
                            else -> .60f - .20f * h
                        }
                        Landmark(if (i % 2 == 0) .55f else .45f, y, .95f)
                    }
                    val person = smoother.smooth(listOf(TrackedPlayer(0, marks)), time + 2000, keepTakeoff = immediate, captureAgeMs = 155L).single()
                    val pose = person.forTakeoff(checkNotNull(person.motionPose(tx, .5f)), tx, .5f)
                    if (previous == null) trail.calibrate(0, pose)
                    previous = pose
                    due += every
                }
                val runner = checkNotNull(trail.runner(0))
                val before = runner.jumpStartedAtMs
                trail.advance(8L, checkNotNull(previous))
                if (before != runner.jumpStartedAtMs) {
                    assertEquals("Duplicate takeoff", null, jump)
                    if (immediate) assertEquals(lead.toLong(), runner.hopLeadMs)
                    jump = time.toInt()
                }
            }
            return checkNotNull(jump) { "No jump at $every ms" }
        }
        // Intervals seen during a real TV race. Shift the shutter through the
        // entire takeoff, including a push with very little knee bend.
        for (lead in listOf(80, 120)) {
            val measured = mutableListOf<Int>()
            for (interval in listOf(67L, 84L, 100L, 117L)) for (dip in listOf(.31f, .18f, .095f)) {
                val delays = (0L until interval step 8).map { playHop(interval, it, true, dip, lead) }
                measured += delays
                assertTrue("Anticipated too early $delays", delays.min() >= -lead)
                assertTrue("Waited another camera frame $delays", delays.max() <= interval + 16L)
            }
            assertTrue("Late takeoffs at $lead ms", measured.average() <= if (lead == 80) 24.0 else 20.0)
            println("TV hops lead=$lead n=${measured.size} avg=${measured.average()} latest=${measured.max()} first=${measured.min()}")
        }
        for (tracker in trackers) for (dip in listOf(.31f, .18f)) {
            val delays = (0 until tracker.everyMs step 8L).map { phase ->
                playHop(tracker.everyMs, phase, true, dip)
            }
            println("Takeoff ${tracker.everyMs} ms, dip=$dip, min=${delays.min()}, mean=${delays.average()}, max=${delays.max()}")
            assertTrue("Delayed $delays", delays.max() <= tracker.everyMs + 8)
            assertTrue("Predicted too early", delays.min() >= -settings.motionLeadMs)
        }
    }

    /** A side step of [torsos] torso heights that takes [ms], as people really move: slow, fast, slow. */
    private class Step(val torsos: Float, val ms: Long)

    private val steps = listOf(Step(0.7f, 350), Step(0.9f, 450), Step(1.1f, 500), Step(1.4f, 600), Step(0.8f, 600))

    private fun minimumJerk(t: Float) = t.coerceIn(0f, 1f).let { it * it * it * (10f - 15f * it + 6f * it * it) }

    /** Plays [body] (hip offset in torso heights at a time) and reports the lane and position on screen. */
    private fun play(tracker: Tracker, untilMs: Long, seed: Int = 1, settings: AppSettings = AppSettings(), jitter: Float = 0.012f, lag: Float = 0.12f,
                     lanes: List<TrailLane> = TrailLane.classic, body: (Long) -> Float, seen: (Long, TrailLane, Float) -> Unit) {
        val random = Random(seed)
        val transform = FrameTransform(1920f, 1080f, 640f, 480f, false)
        val torso = 0.2f
        val smoother = PoseSmoother(beta = settings.motionResponse)
        val trail = TrailDashLogic(
            approachMs = 100_000L, spacingMs = 100_000L, stepFraction = settings.runnerStepPercent / 100f,
            jumpFraction = settings.runnerJumpPercent / 100f, jumpMs = 600L, random = random, enableAdvancedFeatures = true,
            plan = TrailPlan(seed, .03f, 0f, 0f, 0f, lanes = lanes),
        )
        fun sample(at: Long): MotionPose {
            fun noise() = (random.nextFloat() - 0.5f) * 2f * jitter * torso
            // Running on the spot: the hips sway and bob, and the shoulders follow a step a little later.
            val sway = 0.05f * sin(2f * PI.toFloat() * at / 640f)
            val bob = 0.03f * sin(4f * PI.toFloat() * at / 640f)
            val hips = 0.5f + (body(at) + sway) * torso * 480f / 640f
            val shoulders = 0.5f + (body((at - (lag * 500).toLong()).coerceAtLeast(0L)) + sway) * torso * 480f / 640f
            val marks = List(33) { index ->
                val side = if (index % 2 == 1) -0.05f else 0.05f
                val (x, y) = when (index) {
                    11, 12 -> shoulders to 0.4f
                    13, 14 -> shoulders to 0.5f
                    15, 16 -> shoulders to 0.55f
                    25, 26 -> hips to 0.76f
                    in 27..32 -> hips to 0.9f
                    else -> hips to 0.6f
                }
                Landmark(x + side + noise(), y + bob * torso + noise(), 0.95f)
            }
            val player = smoother.smooth(listOf(TrackedPlayer(0, marks)), at + 1_000L).single()
            return checkNotNull(player.motionPose(transform, 0.5f))
        }
        var pose = sample(0L)
        trail.calibrate(0, pose)
        var nextSample = tracker.everyMs
        var time = 0L
        while (time < untilMs) {
            time += PICTURE_MS
            while (nextSample + tracker.delayMs <= time) {
                pose = sample(nextSample)
                nextSample += tracker.everyMs
            }
            trail.advance(PICTURE_MS, pose)
            seen(time, trail.lane, trail.visualLaneOffset)
        }
    }

    /** [behindMs] is how far the runner is behind the body itself at the middle of the step. */
    private class Response(val firstMs: Long, val halfMs: Long, val behindMs: Long, val changes: Int)

    private fun respond(tracker: Tracker, step: Step, from: Int, to: Int, seed: Int): Response {
        val start = 2_400L
        val goal = if (to > from) 1 else -1
        var first = -1L
        var half = -1L
        var lane: TrailLane? = null
        var changes = 0
        play(tracker, start + 2_000L, seed, body = { at ->
            // Walk to the starting lane first.
            step.torsos * from * minimumJerk((at - 500f) / 600f) + step.torsos * (to - from) * minimumJerk((at - start) / step.ms.toFloat())
        }) { time, now, offset ->
            if (time <= start) {
                assertEquals("Lane before the step", from + 1, if (time > 1_400L) now.ordinal else from + 1)
                lane = now
                return@play
            }
            if (now != lane) changes++
            lane = now
            val moved = (offset - from) * goal
            if (first < 0 && moved >= 0.15f) first = time - start
            if (half < 0 && moved >= 0.5f * abs(to - from)) half = time - start
        }
        assertEquals("Lane after the step", to + 1, lane?.ordinal)
        return Response(first, half, half - step.ms / 2, changes)
    }

    private fun List<Response>.middle(pick: (Response) -> Long) = map(pick).sorted()[size / 2]

    @Test
    fun theRunnerMovesWithTheBody() {
        // Time to the middle of the next lane, on each phone, when stepping out and when stepping back.
        val limits = mapOf("cool phone" to (225L to 310L), "hot phone" to (270L to 345L), "slow tracker" to (335L to 395L))
        for (tracker in trackers) {
            val out = steps.flatMap { s -> (1..6).map { respond(tracker, s, 0, if (it % 2 == 0) 1 else -1, it) } }
            val back = steps.flatMap { s -> (1..6).map { respond(tracker, s, if (it % 2 == 0) 1 else -1, 0, it) } }
            val report = "${tracker.name}: out first ${out.middle { it.firstMs }} half ${out.middle { it.halfMs }} behind ${out.middle { it.behindMs }}" +
                " | back first ${back.middle { it.firstMs }} half ${back.middle { it.halfMs }} behind ${back.middle { it.behindMs }}"
            println("RESPONSE $report")
            val (outLimit, backLimit) = limits.getValue(tracker.name)
            assertTrue(report, out.middle { it.halfMs } <= outLimit && back.middle { it.halfMs } <= backLimit)
            assertTrue("One step is one lane change: $report", (out + back).all { it.changes == 1 })
        }
    }

    @Test
    fun crossingTheWholeTrackEndsInTheFarLane() {
        for (tracker in trackers) for (seed in 1..6) {
            val side = if (seed % 2 == 0) 1 else -1
            respond(tracker, Step(0.9f, 700), side, -side, seed)
        }
    }

    @Test
    fun runningOnTheSpotKeepsTheLane() {
        for (tracker in trackers) for (lane in listOf(-1, 0, 1)) for (seed in 1..5) {
            // Twice the usual sway, with an unsteady tracker.
            play(tracker, 12_000L, seed, jitter = 0.022f, body = { at ->
                0.85f * lane * minimumJerk((at - 300f) / 600f) + 0.06f * sin(2f * PI.toFloat() * at / 640f)
            }) { time, now, _ ->
                if (time > 1_400L) assertEquals("${tracker.name} at $time ms", lane + 1, now.ordinal)
            }
        }
    }

    @Test
    fun fiveLaneCentresStaySteadyWithRunningSwayAndOneFullStepReachesEitherEdge() {
        val full = AppSettings().runnerStepPercent / 100f
        for (tracker in trackers) for (lane in TrailLane.wide) for (seed in 1..5) {
            play(tracker, 5_000L, seed, lanes = TrailLane.wide, body = { at ->
                full * lane.offset / 2 * minimumJerk((at - 300f) / 600f)
            }) { time, now, offset ->
                if (time > 1_400L) {
                    assertEquals("${tracker.name} at $time ms", lane, now)
                    assertTrue("Left $lane at $offset", abs(offset - lane.offset) < .5f)
                }
            }
        }
    }

    @Test
    fun theRunnerGlidesEvenWhenTheTrackingJumps() {
        val steering = LaneSteering()
        val seen = (0..60).map { i ->
            steering.update(16L, if (i < 10) 0f else 240f, 0f, 0f, 200f, 16L, 0.55f, 120L)
            steering.offset
        }
        val moves = seen.zipWithNext { a, b -> b - a }
        assertTrue("$moves", moves.all { it in 0f..0.23f })
        assertEquals(1f, seen[10 + 8], 0.05f)
        assertEquals(1f, seen.last(), 0.001f)
    }

    @Test
    fun leaningSteersTooAndShouldersTrailingAStepDoNot() {
        fun steer(hip: (Long) -> Float, lean: (Long) -> Float): List<TrailLane> {
            val steering = LaneSteering()
            return (1L..60L).map {
                steering.update(16L, hip(it * 16L) * 200f, 0f, lean(it * 16L), 200f, 16L, 0.55f, 120L)
                steering.lane
            }
        }
        assertEquals(TrailLane.RIGHT, steer({ 0f }, { 0.5f * minimumJerk((it - 200f) / 400f) }).last())
        assertEquals(TrailLane.LEFT, steer({ 0f }, { -0.5f * minimumJerk((it - 200f) / 400f) }).last())
        // Hips go first; the shoulders are left behind and catch up.
        val step = { at: Float -> minimumJerk((at - 200f) / 450f) * 0.9f }
        val lanes = steer({ step(it.toFloat()) }, { step(it - 90f) - step(it.toFloat()) })
        assertTrue("$lanes", TrailLane.LEFT !in lanes && lanes.last() == TrailLane.RIGHT)
    }

    private companion object {
        /** A 120 Hz display. */
        const val PICTURE_MS = 8L
    }
}
