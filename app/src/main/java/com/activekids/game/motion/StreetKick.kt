package com.activekids.game.motion

import kotlin.math.abs

/** A kick lifts one ankle away from its own resting height while the other stays planted. */
internal class StreetKick(private val liftFraction: Float, private val confirmMs: Long, private val gapMs: Long) {
    enum class Foot { LEFT, RIGHT }

    private var floor: Pair<Float, Float>? = null
    private var lastFrame: Long? = null
    private var quietSince: Long? = null
    private var raisedSince = 0L
    var ready = false
        private set
    var raisedFoot: Foot? = null
        private set

    fun reset() {
        floor = null
        lastFrame = null
        quietSince = null
        raisedFoot = null
        ready = false
    }

    fun progress(now: Long): Float =
        if (raisedFoot == null) 0f else ((now - raisedSince).toFloat() / confirmMs).coerceIn(0f, 1f)

    fun update(now: Long, pose: MotionPose): Foot? {
        val left = pose.leftLeg?.ankle?.y
        val right = pose.rightLeg?.ankle?.y
        if (left == null || right == null || pose.torsoHeight <= 0f) {
            reset()
            return null
        }
        if (lastFrame?.let { now - it > gapMs } == true) reset()
        lastFrame = now

        val resting = floor ?: (left to right).also { floor = it }
        val threshold = pose.torsoHeight * liftFraction
        val leftLift = resting.first - left
        val rightLift = resting.second - right
        val quiet = abs(leftLift) < threshold / 2f && abs(rightLift) < threshold / 2f
        if (quiet) {
            val since = quietSince ?: now.also { quietSince = it }
            if (!ready) floor = left to right
            ready = ready || now - since >= confirmMs
            raisedFoot = null
            return null
        }
        quietSince = null
        val foot = when {
            leftLift >= threshold && abs(rightLift) < threshold / 2f -> Foot.LEFT
            rightLift >= threshold && abs(leftLift) < threshold / 2f -> Foot.RIGHT
            else -> null
        }
        if (foot == null) {
            raisedFoot = null
            // Recalibrate after a step or a jump moves the supporting foot.
            if (abs(leftLift) >= threshold / 2f && abs(rightLift) >= threshold / 2f ||
                leftLift <= -threshold / 2f || rightLift <= -threshold / 2f
            ) {
                floor = left to right
                quietSince = now
                ready = false
            }
            return null
        }
        if (!ready) return null
        if (foot != raisedFoot) {
            raisedFoot = foot
            raisedSince = now
            return null
        }
        if (now - raisedSince < confirmMs) return null
        ready = false
        raisedFoot = null
        return foot
    }
}
