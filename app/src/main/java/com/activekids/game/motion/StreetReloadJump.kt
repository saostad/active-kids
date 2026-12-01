package com.activekids.game.motion

/** A reload hop requires both ankles and is consumed until the player lands. */
internal class StreetReloadJump(private val minLiftFraction: Float) {
    // Only the current lift is used, so the tracker does not need a confirmation window.
    private val feet = FootLiftTracker(minLiftFraction, confirmMs = 0L)

    var airborne = false
        private set

    fun reset() {
        feet.reset()
        airborne = false
    }

    fun update(now: Long, dt: Long, pose: MotionPose): Boolean {
        if (pose.leftLeg?.ankle == null || pose.rightLeg?.ankle == null) {
            reset()
            return false
        }
        feet.update(now, dt, pose, pose.torsoHeight, standingStill = !airborne)
        if (airborne) {
            if (feet.liftFraction < minLiftFraction / 2f) airborne = false
            return false
        }
        if (feet.liftFraction < minLiftFraction) return false
        airborne = true
        return true
    }
}
