package com.activekids.game.motion

/** A reload hop requires both ankles and is consumed until the player lands. */
internal class StreetReloadJump(
    private val minLiftFraction: Float,
    private val tuning: BodyMotionTuning = DEFAULT_BODY_MOTION_TUNING,
) {
    private val body = BodyMotion()
    // Only the current lift is used, so the tracker does not need a confirmation window.
    private val feet = FootLiftTracker(minLiftFraction, confirmMs = 0L)

    var airborne = false
        private set

    fun reset() {
        body.reset()
        feet.reset()
        airborne = false
    }

    fun update(now: Long, dt: Long, pose: MotionPose): Boolean {
        if (pose.leftLeg?.ankle == null || pose.rightLeg?.ankle == null) {
            reset()
            return false
        }
        body.update(dt, pose, tuning, airborne)
        feet.update(now, dt, pose, pose.torsoHeight, standingStill = !airborne)
        if (airborne) {
            if (feet.liftFraction < minLiftFraction / 2f &&
                body.aboveStanding(pose) < pose.torsoHeight * minLiftFraction / 2f && body.riseSpeed <= 0f) airborne = false
            return false
        }
        // A raised knee can pull the hips up. Reload only when both feet actually leave the ground.
        if (feet.bothFeetLift < minLiftFraction || body.gettingUp && !body.takeoff) return false
        airborne = true
        return true
    }
}
