package com.activekids.game.motion

import kotlin.math.abs

/** Sideways sway over planted feet. Walking, occlusion, takeoff and kicking disarm it. */
internal class StreetHipShot(private val offset: Float, private val confirmMs: Long, private val gapMs: Long) {
    private var plantedAt: Pair<Point, Point>? = null
    private var lastFrame: Long? = null
    private var since: Long? = null
    private var direction = 0
    private var armed = false

    fun reset() {
        plantedAt = null
        lastFrame = null
        since = null
        direction = 0
        armed = false
    }

    fun update(now: Long, pose: MotionPose): Boolean {
        val left = pose.leftLeg?.ankle
        val right = pose.rightLeg?.ankle
        if (!pose.measuredHip || left == null || right == null || pose.torsoHeight <= 0f) {
            reset()
            return false
        }
        if (lastFrame?.let { now - it > gapMs } == true) reset()
        val threshold = pose.torsoHeight * offset
        val feet = plantedAt
        if (feet != null && maxOf(left.distanceTo(feet.first), right.distanceTo(feet.second)) >= threshold / 2f) reset()
        lastFrame = now
        val displacement = pose.hipCenter.x - (left.x + right.x) / 2f
        if (abs(displacement) < threshold / 2f) {
            plantedAt = left to right
            since = null
            direction = 0
            armed = true
            return false
        }
        if (!armed || abs(displacement) < threshold) {
            since = null
            return false
        }
        val side = if (displacement > 0f) 1 else -1
        if (direction != side || since == null) {
            direction = side
            since = now
            return false
        }
        if (now - checkNotNull(since) < confirmMs) return false
        reset()
        return true
    }
}
