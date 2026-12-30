package com.activekids.game.motion

import com.activekids.pose.FrameTransform
import com.activekids.pose.Landmark
import com.activekids.pose.LetterboxInfo
import com.activekids.pose.PoseSmoother
import com.activekids.pose.TrackedPlayer
import com.activekids.pose.Yolo26PoseDecoder
import com.activekids.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/** Exercise landmark conversion and the gap between camera and display rates.
 * Both input formats describe the same short hop, not two model inferences. */
class TrailCameraSweepTest {
    private val transform = FrameTransform(1920f, 1080f, 1280f, 960f, false)
    private val letterbox = LetterboxInfo.compute(1280, 960, 640)
    private val indices = intArrayOf(0, 2, 5, 7, 8, 11, 12, 13, 14, 15, 16, 23, 24, 25, 26, 27, 28)

    private fun landmarks(t: Long, height: Float, yolo: Boolean, feet: Boolean, random: Random, dip: Boolean): List<Landmark> {
        val kneeDip = if (dip && t in -300L..0L) .075f * sin(-t * PI.toFloat() / 300f) else 0f
        val lift = .079f * TrailMotion.arc(t / 280f)
        val foot = .935f - lift / 2.2f
        val hip = foot - (height * .46f - kneeDip) / 2.2f
        val shoulder = hip - height * .27f / 2.2f
        val points = List(33) { i ->
            val y = when (i) {
                11, 12 -> shoulder
                23, 24 -> hip
                25, 26 -> (hip + foot) / 2
                in 27..32 -> foot
                else -> (hip + shoulder) / 2
            }
            val x = if (i % 2 == 0) .56f else .44f
            Landmark(x + (random.nextFloat() - .5f) * .003f, y + (random.nextFloat() - .5f) * .004f,
                if (feet || i < 27) .95f else 0f)
        }
        if (!yolo) return points
        val row = FloatArray(57)
        row[0] = 220f
        row[1] = 85f
        row[2] = 400f
        row[3] = 540f
        row[4] = .95f
        for ((k, i) in indices.withIndex()) {
            val p = points[i]
            row[6 + k * 3] = p.x * 640f
            row[7 + k * 3] = 80f + p.y * 480f
            row[8 + k * 3] = p.visibility
        }
        return Yolo26PoseDecoder.decode(row, intArrayOf(1, 1, 57), letterbox, .45f, 1).single()
    }

    @Test
    fun bothPoseFormatsWithSlowSamplesAndFastPictures() {
        for (lead in listOf(AppSettings().motionLeadMs, 120)) sweep(AppSettings(motionLeadMs = lead))
    }

    private fun sweep(settings: AppSettings) {
        for (yolo in listOf(true, false)) for (height in listOf(1.05f, 1.25f, 1.8f)) for (feet in listOf(true, false)) {
            for (every in listOf(67L, 83L, 100L, 117L)) for (phase in 0L until every step 8L)
                for (dt in listOf(8L, 16L)) for (dip in listOf(false, true)) {
                    val random = Random(phase.toInt())
                    val smoother = PoseSmoother(beta = settings.motionResponse)
                    val trail = TrailDashLogic(60000, 60000, .55f, .25f, 600, enableAdvancedFeatures = true,
                        motionTuning = settings.bodyMotionTuning,
                        plan = TrailPlan(1, .03f, 90f, 0f, 0f, lanes = TrailLane.wide))
                    var due = -1000L + phase
                    var pose: MotionPose? = null
                    var hops = 0
                    for (t in -1000L..1100L step dt) {
                        if (pose == null || t >= due) {
                            val marks = landmarks(t, height, yolo, feet, random, dip)
                            val person = smoother.smooth(listOf(TrackedPlayer(0, marks)), t + 2000L, keepTakeoff = true, captureAgeMs = 155L).single()
                            val live = person.forTakeoff(checkNotNull(person.motionPose(transform, .5f)), transform, .5f)
                            if (pose == null) trail.calibrate(0, live)
                            pose = live
                            due += every
                        }
                        val runner = checkNotNull(trail.runner(0))
                        val before = runner.jumpStartedAtMs
                        trail.advance(dt, pose)
                        if (before != runner.jumpStartedAtMs) hops++
                    }
                    assertEquals("lead=${settings.motionLeadMs} yolo=$yolo height=$height feet=$feet interval=$every phase=$phase dt=$dt dip=$dip", 1, hops)
                }
        }
    }
}
