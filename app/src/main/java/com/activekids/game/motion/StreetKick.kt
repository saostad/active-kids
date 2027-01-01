package com.activekids.game.motion

import com.activekids.pose.FrameTransform
import com.activekids.pose.PoseLandmarks
import com.activekids.pose.TrackedPlayer
import kotlin.math.abs

/** Keep the sight and torso smooth. Read each ankle and knee from the current camera frame,
 * using the same screen order as motionPose, including when the rear camera is mirrored. */
internal fun TrackedPlayer.streetPose(filtered: MotionPose, transform: FrameTransform, visibility: Float): MotionPose {
    val raw = takeoffLandmarks ?: landmarks
    fun point(index: Int) = raw.getOrNull(index)?.takeIf {
        it.visibility >= visibility && it.x in 0f..1f && it.y in 0f..1f
    }?.let { Point(transform.mapX(it.x), transform.mapY(it.y)) }
    val leftFirst = transform.mapX(landmarks[PoseLandmarks.LEFT_SHOULDER].x) <=
        transform.mapX(landmarks[PoseLandmarks.RIGHT_SHOULDER].x)
    fun leg(existing: Leg?, left: Boolean): Leg? {
        val knee = point(if (left) PoseLandmarks.LEFT_KNEE else PoseLandmarks.RIGHT_KNEE)
        val ankle = point(if (left) PoseLandmarks.LEFT_ANKLE else PoseLandmarks.RIGHT_ANKLE)
        return existing?.copy(knee = knee, ankle = ankle, foot = ankle)
    }
    return filtered.copy(leftLeg = leg(filtered.leftLeg, leftFirst), rightLeg = leg(filtered.rightLeg, !leftFirst),
        sampleIntervalMs = sampleIntervalMs, captureMs = captureMs, captureAgeMs = captureAgeMs)
}

/**
 * A kick lifts one leg away from its own resting position while the other stays planted.
 *
 * A leg counts as lifted when either its ankle or its knee rises far enough. Side kicks raise the ankle,
 * but a front kick points the foot at the camera: the ankle foreshortens or drops out of tracking while
 * the knee still rises clearly, so the knee keeps front kicks detectable.
 *
 * After the first calibration a kick re-arms as soon as the kicking leg comes back down, and a kick from
 * the other leg re-arms immediately, so fast repeated or alternating kicks each register.
 */
internal class StreetKick(private val liftFraction: Float, private val confirmMs: Long, private val gapMs: Long) {
    enum class Foot { LEFT, RIGHT }

    private data class LegSample(val ankle: Float?, val knee: Float?)

    private var rest: Pair<LegSample, LegSample>? = null
    private var previous: Pair<LegSample, LegSample>? = null
    private var lastFrame: Long? = null
    private var calmSince: Long? = null
    private var raisedSince = 0L
    private var calibrated = false
    private var spentFoot: Foot? = null
    var ready = false
        private set
    var raisedFoot: Foot? = null
        private set

    fun reset() {
        rest = null
        previous = null
        lastFrame = null
        calmSince = null
        raisedFoot = null
        spentFoot = null
        calibrated = false
        ready = false
    }

    fun progress(now: Long): Float =
        if (raisedFoot == null) 0f else ((now - raisedSince).toFloat() / confirmMs).coerceIn(0f, 1f)

    fun update(now: Long, pose: MotionPose): Foot? {
        val left = LegSample(pose.leftLeg?.ankle?.y, pose.leftLeg?.knee?.y)
        val right = LegSample(pose.rightLeg?.ankle?.y, pose.rightLeg?.knee?.y)
        // At least one planted ankle is needed; the kicking ankle may vanish mid-kick.
        if (pose.torsoHeight <= 0f || (left.ankle == null && right.ankle == null)) {
            reset()
            return null
        }
        val interval = pose.sampleIntervalMs ?: lastFrame?.let { now - it } ?: 0L
        if (interval > gapMs || lastFrame?.let { now - it > gapMs } == true) reset()
        lastFrame = now
        val last = previous
        previous = left to right

        val base = rest ?: if (left.ankle != null && right.ankle != null) (left to right).also { rest = it } else return null
        val threshold = pose.torsoHeight * liftFraction
        val leftLift = lift(left, base.first)
        val rightLift = lift(right, base.second)
        val leftPlanted = planted(left, base.first, threshold)
        val rightPlanted = planted(right, base.second, threshold)
        val foot = when {
            leftLift != null && leftLift >= threshold && rightPlanted -> Foot.LEFT
            rightLift != null && rightLift >= threshold && leftPlanted -> Foot.RIGHT
            else -> null
        }

        if (foot == null) {
            raisedFoot = null
            val lifted = (leftLift ?: 0f) >= threshold || (rightLift ?: 0f) >= threshold
            val quiet = leftPlanted && rightPlanted
            // A foot that lands a little off its old spot (a step, or a fast kick coming down) settles a new rest.
            val steady = last != null && steady(left, last.first, threshold) && steady(right, last.second, threshold)
            if (!quiet && (lifted || !steady)) {
                calmSince = null
                return null
            }
            val since = calmSince ?: now.also { calmSince = it }
            if (!quiet && now - since < confirmMs) return null
            if (!ready || !quiet) rest = merge(base, left to right)
            if (calibrated || now - since >= confirmMs) {
                ready = true
                calibrated = true
                spentFoot = null
            }
            return null
        }
        calmSince = null
        // The other leg is planted, so the leg that just kicked is already back down.
        if (!ready && calibrated && spentFoot != null && foot != spentFoot) ready = true
        if (!ready) return null
        if (foot != raisedFoot) {
            raisedFoot = foot
            raisedSince = now
        }
        // At 10–12 camera fps an entire kick can have just one high sample. Two
        // joints moving together can confirm it. One noisy point must still wait.
        val leg = if (foot == Foot.LEFT) left else right
        val standing = if (foot == Foot.LEFT) base.first else base.second
        val support = if (foot == Foot.LEFT) right else left
        val supported = support.ankle != null && leg.ankle != null && leg.knee != null &&
            standing.ankle != null && standing.knee != null &&
            minOf(standing.ankle - leg.ankle, standing.knee - leg.knee) >= threshold / 2f
        if (now - raisedSince + (if (supported) interval else 0L) < confirmMs) return null
        ready = false
        raisedFoot = null
        spentFoot = foot
        return foot
    }

    private fun lift(leg: LegSample, rest: LegSample): Float? {
        val ankle = if (leg.ankle != null && rest.ankle != null) rest.ankle - leg.ankle else null
        val knee = if (leg.knee != null && rest.knee != null) rest.knee - leg.knee else null
        return listOfNotNull(ankle, knee).maxOrNull()
    }

    private fun planted(leg: LegSample, rest: LegSample, threshold: Float): Boolean {
        val change = when {
            leg.ankle != null && rest.ankle != null -> leg.ankle - rest.ankle
            leg.ankle == null && leg.knee != null && rest.knee != null -> leg.knee - rest.knee
            else -> return false
        }
        return abs(change) < threshold / 2f
    }

    private fun steady(leg: LegSample, last: LegSample, threshold: Float): Boolean {
        if (leg.ankle == null) return false
        val ankle = last.ankle?.let { abs(leg.ankle - it) } ?: return false
        val knee = if (leg.knee != null && last.knee != null) abs(leg.knee - last.knee) else 0f
        return maxOf(ankle, knee) < threshold / 4f
    }

    private fun merge(old: Pair<LegSample, LegSample>, now: Pair<LegSample, LegSample>) =
        LegSample(now.first.ankle ?: old.first.ankle, now.first.knee ?: old.first.knee) to
            LegSample(now.second.ankle ?: old.second.ankle, now.second.knee ?: old.second.knee)
}
