package com.activekids.game.motion

/**
 * Confirms that a jump really left the floor. Hip and shoulder landmarks move when a player pumps
 * their arms (and the hip estimate follows the shoulders when hips are hard to see), so a jump only
 * counts when the feet rise above where they rest while standing.
 *
 * Lift is measured per ankle against its own standing baseline, as a fraction of torso height.
 * When both feet are visible, the higher foot must reach the threshold and the lower one at least
 * half of it (lifting one knee is not a jump, but one noisy ankle doesn't block a real hop).
 */
internal class FootLiftTracker(
    private val minLiftFraction: Float,
    private val confirmMs: Long,
) {
    private var leftBaseY = Float.NaN
    private var rightBaseY = Float.NaN
    private var lastFeetSeenMs = Long.MIN_VALUE
    private var lastLiftMs = Long.MIN_VALUE

    /** A foot first seen while seated must not move the standing floor. */
    var standingFloorY: Float = Float.NaN
        private set

    /** Current jump lift as a fraction of torso height (see class docs for the two-foot rule). */
    var liftFraction = 0f
        private set
    /** Actual lift of the lower foot, without the jump predictor's allowance for a noisy ankle. */
    var bothFeetLift = 0f
        private set

    /** Downward motion shared by both ankles, in torso heights. Excludes a single foot taking a step. */
    var floorDropFraction = 0f
        private set

    /** Highest [liftFraction] since the last [resetPeak]; used for diagnostics. */
    var peakLiftFraction = 0f
        private set

    fun resetPeak() {
        peakLiftFraction = 0f
    }

    fun reset() {
        leftBaseY = Float.NaN
        rightBaseY = Float.NaN
        standingFloorY = Float.NaN
        lastFeetSeenMs = Long.MIN_VALUE
        lastLiftMs = Long.MIN_VALUE
        liftFraction = 0f
        bothFeetLift = 0f
        floorDropFraction = 0f
    }

    /** True when at least one foot was seen within [confirmMs]; jumps cannot be confirmed otherwise. */
    fun feetVisible(nowMs: Long): Boolean = lastFeetSeenMs != Long.MIN_VALUE && nowMs - lastFeetSeenMs <= confirmMs

    /** True when the feet were off the floor within the last [confirmMs]. */
    fun liftedRecently(nowMs: Long): Boolean = lastLiftMs != Long.MIN_VALUE && nowMs - lastLiftMs <= confirmMs

    /** Consumes the current lift so one hop can't trigger two jumps. */
    fun consumeLift() {
        lastLiftMs = Long.MIN_VALUE
    }

    /**
     * Updates from [pose]. Baselines start from the first sighting of each foot and drift slowly
     * only while [standingStill] (so stepping closer or farther from the camera keeps working).
     */
    fun update(nowMs: Long, dtMs: Long, pose: MotionPose, torso: Float, standingStill: Boolean) {
        val leftY = pose.leftLeg?.let { it.ankle ?: it.foot }?.y
        val rightY = pose.rightLeg?.let { it.ankle ?: it.foot }?.y
        floorDropFraction = 0f
        if (leftY == null && rightY == null) {
            liftFraction = 0f
            bothFeetLift = 0f
            return
        }
        lastFeetSeenMs = nowMs
        if (leftY != null && !leftBaseY.isFinite()) leftBaseY = leftY
        if (rightY != null && !rightBaseY.isFinite()) rightBaseY = rightY

        val t = torso.coerceAtLeast(1f)
        val leftLift = leftY?.let { (leftBaseY - it) / t }
        val rightLift = rightY?.let { (rightBaseY - it) / t }
        bothFeetLift = if (leftLift != null && rightLift != null) minOf(leftLift, rightLift) else 0f
        if (leftLift != null && rightLift != null) {
            floorDropFraction = minOf(-leftLift, -rightLift).coerceAtLeast(0f)
        }
        liftFraction = when {
            leftLift != null && rightLift != null -> minOf(maxOf(leftLift, rightLift), 2f * minOf(leftLift, rightLift))
            else -> leftLift ?: rightLift ?: 0f
        }
        peakLiftFraction = maxOf(peakLiftFraction, liftFraction)
        if (liftFraction >= minLiftFraction) lastLiftMs = nowMs

        if (standingStill && liftFraction < minLiftFraction * 0.5f) {
            val alpha = (dtMs / 2400f).coerceIn(0f, 0.04f)
            if (leftY != null) leftBaseY += (leftY - leftBaseY) * alpha
            if (rightY != null) rightBaseY += (rightY - rightBaseY) * alpha
            val floor = if (leftY != null && rightY != null) maxOf(leftY, rightY) else leftY ?: rightY ?: return
            if (standingFloorY.isFinite()) standingFloorY += (floor - standingFloorY) * alpha
            else standingFloorY = floor
        }
    }
}
