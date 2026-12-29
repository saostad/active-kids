package com.activekids.game.motion

import com.activekids.settings.GameMechanics
import kotlin.math.abs

/** A takeoff belongs to one player and one landing. Measure a short rise together
 * with BodyMotion, never the distance from the first picture of the round. */
internal class TrailTakeoff {
    private class Sample(pose: MotionPose, var at: Long, val lowered: Float) {
        val hip = pose.hipCenter.y
        val shoulder = pose.shoulderCenter.y
        val left = pose.leftLeg?.let { it.ankle ?: it.foot }?.y
        val right = pose.rightLeg?.let { it.ankle ?: it.foot }?.y
        val hasFeet = left != null || right != null

        fun footRise(now: Sample): Float? {
            val l = if (left != null && now.left != null) left - now.left else null
            val r = if (right != null && now.right != null) right - now.right else null
            return when {
                l != null && r != null -> minOf(l, r)
                left != null && right != null || now.left != null && now.right != null -> null
                else -> l ?: r
            }
        }
    }

    private val history = ArrayDeque<Sample>()
    private var time = 0L
    private var locked = false
    private var groundedMs = 0L
    private var peak: Sample? = null

    fun reset(pose: MotionPose? = null) {
        history.clear()
        locked = false
        groundedMs = 0L
        peak = null
        if (pose != null && pose.measuredTorso && pose.measuredHip) history.add(Sample(pose, time, 0f))
    }

    fun update(dt: Long, pose: MotionPose, body: BodyMotion, tuning: BodyMotionTuning,
               height: Float, rules: GameMechanics, airborne: Boolean, pushOnly: Boolean = false): Boolean {
        if (dt <= 0L) return false
        time += dt
        if (!pose.measuredTorso || !pose.measuredHip || (pose.sampleIntervalMs ?: 0L) > rules.runnerTakeoffWindowMs) {
            // A synthetic hip or a tracking gap cannot carry a push across two observations.
            history.clear()
            groundedMs = 0L
            body.clearMotion()
            return false
        }
        val now = Sample(pose, time, body.lowered)
        val torso = body.torso.coerceAtLeast(1f)
        val foot = rules.runnerFootLiftPercent / 100f
        val threshold = foot * torso
        if (locked || airborne) {
            locked = true
            val high = peak
            if (high == null || now.hip < high.hip && now.shoulder < high.shoulder) peak = now
            val descended = high != null && minOf(now.hip - high.hip, now.shoulder - high.shoulder) >= threshold
            val landed = body.aboveStanding(pose) <= threshold &&
                (descended || abs(body.riseSpeed) < tuning.takeoffSpeed)
            groundedMs = if (landed) groundedMs + dt else 0L
            history.clear()
            if (!airborne && groundedMs >= rules.runnerLandingMs) reset(pose)
            return false
        }

        while (history.isNotEmpty() && time - history.first().at > rules.runnerTakeoffWindowMs) history.removeFirst()
        val last = history.lastOrNull()
        // Drawing the same camera result again does not create another rising edge.
        if (last != null && last.hip == now.hip && last.shoulder == now.shoulder &&
            last.left == now.left && last.right == now.right) {
            last.at = time
            return false
        }
        val standing = body.aboveStanding(pose)
        for (before in history) {
            val hips = before.hip - now.hip
            val shoulders = before.shoulder - now.shoulder
            val rise = minOf(hips, shoulders)
            if (rise < threshold) continue
            // Perspective changes the length of the torso, a vertical translation keeps it.
            val scaleShift = abs(hips - shoulders)
            if (scaleShift > threshold && scaleShift >= rise / 2f) continue
            val seconds = maxOf(time - before.at, pose.sampleIntervalMs ?: 0L) * .001f
            val fast = rise >= torso * tuning.takeoffSpeed * seconds
            val feet = before.footRise(now)
            // On retreat from a high camera, the torso shrinks and the feet move
            // faster up the picture than the hips. A push-off extends the legs first.
            if (feet != null && feet > hips && hips > shoulders && scaleShift > rise * foot) continue
            val push = body.takeoff && !body.gettingUp && before.lowered >= foot && body.lowered < before.lowered
            val visible = before.hasFeet || now.hasFeet
            val confirmed = if (visible) {
                // A planted foot rules out a step. A real push from bent legs can
                // register before the first camera picture with both feet clear.
                push || (feet != null && feet >= threshold && (fast || rise >= height * torso))
            } else {
                // With no legs in view require measured, rapid upper-body motion.
                fast && !body.gettingUp && (standing >= threshold || before.lowered >= foot && standing >= -threshold)
            }
            if (body.takeoff && pushOnly || !pushOnly && confirmed) {
                history.clear()
                peak = now
                locked = true
                groundedMs = 0L
                return true
            }
        }
        history.addLast(now)
        return false
    }
}
