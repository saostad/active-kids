package com.activekids.game.motion

import com.activekids.settings.AppSettings

/**
 * Look back from the current pose so a hop can register on its first camera frame, even
 * after the player has moved to a different part of the floor. All times are game times.
 */
internal class SegaJumpDetector {
    private class Sample(val timeMs: Long, pose: MotionPose, val floorDrop: Float) {
        val hip = pose.hipCenter.y
        val shoulder = pose.shoulderCenter.y
        val left = pose.leftLeg?.let { it.ankle ?: it.foot }?.y
        val right = pose.rightLeg?.let { it.ankle ?: it.foot }?.y
        val measured = pose.measuredTorso

        fun riseTo(now: Sample) = minOf(hip - now.hip, shoulder - now.shoulder)

        fun footLiftTo(now: Sample): Float? {
            val l = if (left != null && now.left != null) left - now.left else null
            val r = if (right != null && now.right != null) right - now.right else null
            // A visible planted foot rules out a step, even if the other knee lifts high.
            return when {
                l != null && r != null -> minOf(l, r)
                now.left != null && now.right != null -> null
                else -> l ?: r
            }
        }
    }

    private val recent = ArrayDeque<Sample>()
    private var peak: Sample? = null
    val airborne: Boolean get() = peak != null

    fun reset() {
        recent.clear()
        peak = null
    }

    /** Returns true exactly once per takeoff. Keep the descent separate from button hold time. */
    fun takeoff(
        nowMs: Long,
        pose: MotionPose,
        torso: Float,
        aboveStanding: Float,
        floorDrop: Float,
        buttonHeld: Boolean,
        wasDucking: Boolean,
        settings: AppSettings,
    ): Boolean {
        // If tracking missed the descent, the end of the button hold also ends that hop.
        if (wasDucking || (airborne && !buttonHeld)) reset()
        val now = Sample(nowMs, pose, floorDrop)
        val rise = torso * settings.segaJumpRisePercent / 100f
        val footLift = torso * settings.segaJumpFootPercent / 100f
        peak?.let { high ->
            val fall = now.riseTo(high)
            val feetDescending = now.footLiftTo(high)?.let { it >= footLift } == true
            if (fall < rise && !(feetDescending && fall >= footLift)) {
                if (high.riseTo(now) > 0f) peak = now
                return false
            }
            // Start collecting the next hop from the descent, never from the previous takeoff.
            peak = null
        }

        while (recent.isNotEmpty() && nowMs - recent.first().timeMs > settings.segaJumpWindowMs) {
            recent.removeFirst()
        }
        if (!buttonHeld) {
            for (before in recent) {
                val bodyRise = before.riseTo(now)
                if (bodyRise < rise) continue
                val lift = before.footLiftTo(now)
                val jumped = if (lift != null) {
                    lift >= footLift
                } else {
                    // Motion blur can hide both feet. Check for a stronger, measured torso rise
                    // above standing height, accounting for a step closer before takeoff.
                    now.left == null && now.right == null && before.measured && now.measured &&
                        bodyRise >= rise + footLift && aboveStanding + before.floorDrop >= rise
                }
                if (jumped) {
                    peak = now
                    recent.clear()
                    return true
                }
            }
        }
        if (recent.lastOrNull()?.timeMs == nowMs) recent.removeLast()
        recent.addLast(now)
        return false
    }
}
