package com.activekids.game.motion

import com.activekids.settings.GameMechanics
import kotlin.math.abs

/** A takeoff belongs to one player and one landing. Measure a short rise together
 * with BodyMotion, never the distance from the first picture of the round. */
internal class TrailTakeoff {
    private class Sample(pose: MotionPose, var at: Long, val lowered: Float, val rising: Boolean = false) {
        val hip = pose.hipCenter.y
        val shoulder = pose.shoulderCenter.y
        val span = pose.left.shoulder.distanceTo(pose.right.shoulder)
        val hipSpan = pose.leftLeg?.hip?.let { left -> pose.rightLeg?.hip?.let { left.distanceTo(it) } }
        val knees = pose.leftLeg?.knee?.let { left ->
            pose.rightLeg?.knee?.let { right -> (left.y + right.y) / 2f }
        }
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
    private val rawBody = BodyMotion()
    private var lastCapture: Long? = null
    var source = "none"
        private set
    private var time = 0L
    private var locked = false
    private var groundedMs = 0L
    private var landedInTail = false
    private var peak: Sample? = null

    fun reset(pose: MotionPose? = null) {
        history.clear()
        lastCapture = pose?.captureMs
        rawBody.reset()
        locked = false
        landedInTail = false
        groundedMs = 0L
        peak = null
        if (pose != null && pose.measuredHip) {
            history.add(Sample(pose.takeoffSample ?: pose, time, 0f))
        }
    }

    fun update(dt: Long, pose: MotionPose, body: BodyMotion, tuning: BodyMotionTuning,
               height: Float, rules: GameMechanics, airborne: Boolean, pushOnly: Boolean = false, finishing: Boolean = false): Boolean {
        if (dt <= 0L) return false
        time += dt
        val fresh = pose.captureMs == null || pose.captureMs != lastCapture
        lastCapture = pose.captureMs
        if (!pose.measuredHip || (pose.sampleIntervalMs ?: 0L) > rules.runnerTakeoffWindowMs) {
            // A synthetic hip or a tracking gap cannot carry a push across two observations.
            history.clear()
            landedInTail = false
            groundedMs = 0L
            body.clearMotion()
            rawBody.clearMotion()
            return false
        }
        val input = pose.takeoffSample ?: pose
        val motion = if (pose.takeoffSample != null) {
            rawBody.update(dt, input, tuning, airborne)
            rawBody
        } else body
        val now = Sample(input, time, motion.lowered, motion.riseSpeed > 0f)
        val torso = motion.torso.coerceAtLeast(1f)
        val foot = rules.runnerFootLiftPercent / 100f
        val threshold = foot * torso
        if (!finishing) landedInTail = false
        if (locked || airborne && !landedInTail) {
            locked = true
            val high = peak
            if (high == null || now.hip < high.hip && now.shoulder < high.shoulder) peak = now
            val descended = high != null && minOf(now.hip - high.hip, now.shoulder - high.shoulder) >= threshold
            val landed = motion.aboveStanding(input) <= threshold &&
                (descended || abs(motion.riseSpeed) < tuning.takeoffSpeed)
            groundedMs = if (landed) groundedMs + dt else 0L
            history.clear()
            if ((!airborne || finishing && descended) && groundedMs >= rules.runnerLandingMs) {
                landedInTail = finishing
                locked = false
                peak = null
                groundedMs = 0L
                history.add(now)
            }
            return false
        }

        if (!fresh) return false
        // At 10–12 camera samples per second the whole upward motion can be split
        // across two observations. Keep both intervals even when the display is faster.
        val window = maxOf(rules.runnerTakeoffWindowMs.toLong(), (pose.sampleIntervalMs ?: 0L) * 2)
        while (history.isNotEmpty() && time - history.first().at > window) history.removeFirst()
        val last = history.lastOrNull()
        // Drawing the same camera result again does not create another rising edge.
        if (last != null && last.hip == now.hip && last.shoulder == now.shoulder &&
            last.left == now.left && last.right == now.right) {
            last.at = time
            return false
        }
        val standing = motion.aboveStanding(input)
        // With feet out of frame require more rise than the noise floor of
        // both body points, without demanding a full-height jump from a tall player.
        val strongRise = maxOf(foot, minOf(height, foot * kotlin.math.sqrt(2f))) * torso
        // A quick knee extension is visible while the ankles are still on the
        // floor. Camera intervals are often longer than the whole last push.
        // Use a continuous sample pair, independent of intervening display frames.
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
            if ((feet == null || feet > hips) && hips > shoulders && scaleShift > rise * foot) {
                // With cropped ankles, small vertical landmark errors can look like
                // perspective. Retreat also changes the apparent shoulder width.
                // Require a measured, steady span and a clear rise above standing.
                if (feet != null || !pose.measuredTorso || standing < threshold ||
                    rise < strongRise || scaleShift > threshold) continue
                val noise = rise / torso * foot
                val shrinkingHips = before.hipSpan == null || now.hipSpan == null ||
                    before.hipSpan - now.hipSpan > before.hipSpan * noise
                val shrinkingLegs = before.knees == null || now.knees == null ||
                    before.knees - now.knees > hips
                val shrinkingShoulders = before.span - now.span > before.span * noise
                if (before.span <= 0f || abs(before.span - now.span) >= before.span * foot ||
                    shrinkingShoulders && (shrinkingHips || shrinkingLegs)) continue
            }
            val extending = before.lowered >= foot && motion.lowered < before.lowered
            val plant = feet != null && abs(feet) < threshold && before.left != null && before.right != null &&
                now.left != null && now.right != null &&
                abs(before.left - now.left) < threshold && abs(before.right - now.right) < threshold
            val push = motion.takeoff && !motion.gettingUp && (extending ||
                plant && before.lowered > 0f && motion.lowered < before.lowered && standing >= 0f)
            // Fit a push from rest at the bottom of the dip. With constant
            // acceleration the speed at extension is 2*sqrt(rise*travel)/dt.
            // A real extension keeps both feet planted while knees rise with
            // the hips. Reject leans, receding bodies and a return from sitting.
            val projected = if (tuning.leadMs > 0 && pose.captureMs != null && plant && extending && !before.rising &&
                motion.riseSpeed > 0f && !motion.settling && !motion.gettingUp &&
                before.knees != null && now.knees != null && now.knees < before.knees &&
                scaleShift <= threshold && standing <= threshold && seconds > 0f) {
                val travel = rise + maxOf(0f, -standing)
                val speedAtExtension = 2f * kotlin.math.sqrt(rise * travel) / seconds
                // Only project the first push from rest. A slow return
                // from a squat is already rising in the preceding sample.
                speedAtExtension >= tuning.takeoffSpeed * torso &&
                    standing + 2f * rise / seconds * tuning.leadMs * .001f >= 0f
            } else false
            // A short, fast push can be visible before the 60 ms velocity history
            // crosses its threshold. Require leg extension, not a higher picture.
            val predicted = !motion.settling && !motion.gettingUp && extending && feet != null &&
                rise - feet >= threshold && fast && motion.riseSpeed > 0f &&
                standing + rise * tuning.leadMs / (seconds * 1000f) >= 0f
            val visible = before.hasFeet || now.hasFeet
            val bothFeet = before.left != null && before.right != null && now.left != null && now.right != null
            val lifted = feet != null && feet >= threshold && (bothFeet || fast || rise >= strongRise)
            val confirmed = if (!pose.measuredTorso) {
                // One shoulder or one hip can leave the picture for a taller player.
                // Never infer a takeoff from a synthetic hip or one lifted knee.
                bothFeet && lifted && !motion.gettingUp
            } else if (visible) {
                // A planted foot rules out a step. A real push from bent legs can
                // register before the first camera picture with both feet clear.
                push || predicted || projected || lifted && !motion.gettingUp
            } else {
                // With no legs in view require measured, rapid upper-body motion.
                val above = standing >= threshold && rise >= strongRise && scaleShift <= threshold
                !motion.gettingUp && (above || fast && (standing >= threshold || before.lowered >= foot && standing >= -threshold))
            }
            // Pilots also use the shared push-off command for climb gates.
            // Confirm small physical hops even if the gate needs an early input.
            val earlyClimb = pushOnly && motion.takeoff
            if (earlyClimb || confirmed && (!pushOnly || pose.sampleIntervalMs != null)) {
                source = when {
                    projected -> "extension"
                    predicted -> "push"
                    motion.takeoff -> "takeoff"
                    feet != null -> "feet"
                    else -> "torso"
                }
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
