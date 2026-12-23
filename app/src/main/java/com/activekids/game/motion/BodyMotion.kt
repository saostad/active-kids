package com.activekids.game.motion

import com.activekids.settings.AppSettings
import kotlin.math.abs

/** The tuning for logic created without settings, such as in tests. */
internal val DEFAULT_BODY_MOTION_TUNING: BodyMotionTuning = AppSettings().bodyMotionTuning

internal val AppSettings.bodyMotionTuning: BodyMotionTuning
    get() = BodyMotionTuning(segaSitDepthPercent / 100f, motionLeadMs.toLong(), jumpTakeoffSpeed)

/** Tunables for [BodyMotion]. Edited in Settings → Tracking and Game rules → Sega Genesis. */
internal data class BodyMotionTuning(
    /** How much of the way from standing to the floor counts as sitting, 0..1. */
    val sitDepth: Float,
    /** Act on where the body will be this far ahead, to make up for camera and tracking time. */
    val leadMs: Long,
    /** Upward body speed that can only end in the air, in torso heights per second. */
    val takeoffSpeed: Float,
)

/**
 * Reads sitting and jumping from the player's own proportions, so it works for any height, distance
 * and camera position.
 *
 * **Sitting.** Three independent measures say how far the player is from standing (0) to the floor (1):
 * hips above the ankles, hips above the knees, and how far the whole torso dropped. The first two compare
 * the body with itself in the same picture, so moving the camera cannot change them. The middle value of
 * the three decides, which leaves no single hidden or misplaced body point able to press or block a sit.
 *
 * **Jumping.** A body moving up fast while the legs are already nearly straight has to leave the floor.
 * That is visible during the push, before the feet rise. Standing up slows down on the way and never
 * reaches that speed at full height.
 *
 * Standing height is learned continuously, but only from poses whose leg proportions are upright.
 */
internal class BodyMotion {
    private class Sample(val timeMs: Long, val hip: Float, val shoulder: Float)

    private var nowMs = 0L
    private val recent = ArrayDeque<Sample>()
    private var ankleRatio = DEFAULT_ANKLE_RATIO
    private var kneeRatio = DEFAULT_KNEE_RATIO
    private var standingHipY = Float.NaN
    private var standingShoulderY = Float.NaN
    private var standingAnkleY = Float.NaN
    private var bentMs = 0L
    private var lastHipY = Float.NaN
    private var lastShoulderY = Float.NaN
    private var sampleAgeMs = 0L
    private var reachedDepth = false
    private var downSinceMs = NEVER
    private var longSitUntilMs = NEVER

    /** Standing torso height in game pixels at the player's current distance. */
    var torso = 0f
        private set

    /** Whether the last pose showed a knee or ankle to measure the legs with. */
    var legsSeen = false
        private set

    /** 0 standing, 1 on the floor. */
    var lowered = 0f
        private set

    /** Hips and shoulders rising together, in torso heights per second. Negative while going down. */
    var riseSpeed = 0f
        private set
    var sitting = false
        private set

    /** True on the one update in which a takeoff became certain. */
    var takeoff = false
        private set

    /** Sitting, or on the way back up from a real sit. Uncrossing the legs lifts the ankles without a jump. */
    val gettingUp: Boolean get() = (sitting && nowMs - downSinceMs > LONG_SIT_MS) || (nowMs < longSitUntilMs && lowered > RISEN)

    /** Finding balance after getting up: only a clearly fast movement is a jump. */
    val settling: Boolean get() = nowMs < longSitUntilMs

    val anchored: Boolean get() = standingHipY.isFinite()

    /** How far hips and shoulders are above standing height, in game pixels. */
    fun aboveStanding(pose: MotionPose): Float =
        if (anchored) minOf(standingHipY - pose.hipCenter.y, standingShoulderY - pose.shoulderCenter.y) else 0f

    fun reset() {
        nowMs = 0L
        recent.clear()
        ankleRatio = DEFAULT_ANKLE_RATIO
        kneeRatio = DEFAULT_KNEE_RATIO
        standingHipY = Float.NaN
        standingShoulderY = Float.NaN
        standingAnkleY = Float.NaN
        bentMs = 0L
        torso = 0f
        downSinceMs = NEVER
        longSitUntilMs = NEVER
        clearMotion()
    }

    /** Tracking was lost. Keep what was learned about the body and forget the movement. */
    fun clearMotion() {
        recent.clear()
        lastHipY = Float.NaN
        lastShoulderY = Float.NaN
        sampleAgeMs = 0L
        lowered = 0f
        riseSpeed = 0f
        sitting = false
        reachedDepth = false
        takeoff = false
    }

    /** @param airborne true while the caller is still in a jump, which must not move the standing height. */
    fun update(dtMs: Long, pose: MotionPose, tuning: BodyMotionTuning, airborne: Boolean) {
        nowMs += dtMs
        sampleAgeMs += dtMs
        takeoff = false
        val hipY = pose.hipCenter.y
        val shoulderY = pose.shoulderCenter.y
        val poseTorso = pose.torsoHeight.coerceAtLeast(MIN_TORSO)
        if (torso <= 0f) torso = poseTorso

        val ankle = legSpan(pose) { it.ankle ?: it.foot }
        val knee = legSpan(pose) { it.knee }
        legsSeen = pose.measuredHip && (ankle != null || knee != null)
        val upright = isUpright(ankle, knee, poseTorso)
        if (!anchored && upright != false && !pose.reachingUp) {
            learnProportions(ankle, knee, poseTorso)
            anchor(hipY, shoulderY, poseTorso)
        }

        // Displays refresh faster than the camera. Only a new camera sample carries new motion.
        val fresh = !lastHipY.isFinite() || abs(hipY - lastHipY) >= 0.01f || abs(shoulderY - lastShoulderY) >= 0.01f
        if (fresh) {
            val stepMs = (pose.sampleIntervalMs ?: minOf(sampleAgeMs, UNKNOWN_SAMPLE_GAP_MS)).coerceIn(1L, MAX_SAMPLE_GAP_MS)
            // The body was still in the samples since the last change, so the movement started only now.
            val stillMs = sampleAgeMs - stepMs
            if (stillMs >= stepMs / 2) recent.lastOrNull()?.let { recent.addLast(Sample(it.timeMs + stillMs, it.hip, it.shoulder)) }
            measureSpeed(hipY, shoulderY, stepMs, pose.measuredHip)
            lastHipY = hipY
            lastShoulderY = shoulderY
            sampleAgeMs = 0L
        } else if (sampleAgeMs > STALE_SPEED_MS) {
            riseSpeed = 0f
        }

        measureLowered(hipY, shoulderY, ankle, knee, pose.measuredHip)
        updateSitting(tuning, airborne)
        if (fresh) takeoff = !airborne && willTakeOff(tuning, ankle, hipY, shoulderY)
        learnStanding(dtMs, pose, upright, ankle, knee, poseTorso, airborne)
    }

    /** The straighter visible leg: one raised knee or kicking foot is not sitting. */
    private inline fun legSpan(pose: MotionPose, joint: (Leg) -> Point?): Float? {
        val left = pose.leftLeg?.let(joint)?.let { it.y - pose.hipCenter.y }
        val right = pose.rightLeg?.let(joint)?.let { it.y - pose.hipCenter.y }
        return if (left != null && right != null) maxOf(left, right) else left ?: right
    }

    /** Compares the legs with the torso in the same picture. Null when the legs cannot be seen. */
    private fun isUpright(ankle: Float?, knee: Float?, poseTorso: Float): Boolean? {
        if (ankle == null && knee == null) return null
        // Before the first standing pose only general human proportions are known.
        val known = anchored
        val ankleOk = ankle?.let {
            val ratio = it / poseTorso
            if (known) ratio in ankleRatio * 0.86f..ankleRatio * 1.12f else ratio >= MIN_STANDING_ANKLE_RATIO
        }
        val kneeOk = knee?.let { it / poseTorso >= if (known) kneeRatio * 0.74f else MIN_STANDING_KNEE_RATIO }
        return ankleOk != false && kneeOk != false
    }

    private fun measureSpeed(hipY: Float, shoulderY: Float, stepMs: Long, measuredHip: Boolean) {
        val time = (recent.lastOrNull()?.timeMs ?: 0L) + stepMs
        // Always measure over the same time, whatever the camera's frame rate.
        val from = time - SPEED_SPAN_MS
        while (recent.size > 1 && recent[1].timeMs <= from) recent.removeFirst()
        riseSpeed = recent.firstOrNull()?.let { first ->
            val next = recent.getOrNull(1)
            val nextTime = next?.timeMs ?: time
            val t = if (first.timeMs >= from) 0f else (from - first.timeMs) / (nextTime - first.timeMs).toFloat()
            val span = (time - maxOf(first.timeMs, from)) / 1000f * torso
            val hip = (first.hip + ((next?.hip ?: hipY) - first.hip) * t - hipY) / span
            val shoulder = (first.shoulder + ((next?.shoulder ?: shoulderY) - first.shoulder) * t - shoulderY) / span
            // A hidden hip is only a copy of the shoulders and cannot confirm them.
            if (!measuredHip || hip * shoulder <= 0f) 0f else if (hip > 0f) minOf(hip, shoulder) else maxOf(hip, shoulder)
        } ?: 0f
        recent.addLast(Sample(time, hipY, shoulderY))
    }

    private fun measureLowered(hipY: Float, shoulderY: Float, ankle: Float?, knee: Float?, measuredHip: Boolean) {
        val leg = torso * ankleRatio
        val drop = if (anchored) minOf(hipY - standingHipY, shoulderY - standingShoulderY) / leg else null
        // Without a real hip the legs have nothing to be measured from.
        val byAnkle = ankle?.takeIf { measuredHip }?.let { 1f - it / leg }
        val byKnee = knee?.takeIf { measuredHip }?.let { 1f - it / (torso * kneeRatio) }
        lowered = when {
            byAnkle != null && byKnee != null && drop != null -> {
                val middle = maxOf(minOf(byAnkle, byKnee), minOf(maxOf(byAnkle, byKnee), drop))
                // Feet tucked up in the air look folded, but the body went up.
                if (drop < TUCK_DROP) minOf(middle, drop) else middle
            }
            byAnkle != null && byKnee != null -> minOf(byAnkle, byKnee)
            drop != null -> minOf(drop, byAnkle ?: byKnee ?: drop)
            else -> 0f
        }.coerceIn(-1f, 1.5f)
    }

    private fun updateSitting(tuning: BodyMotionTuning, airborne: Boolean) {
        val ahead = lowered - (riseSpeed / ankleRatio * tuning.leadMs / 1000f).coerceIn(-MAX_LEAD, MAX_LEAD)
        // With no legs in view there is only one measure left, so ask for a clearer one.
        val enter = tuning.sitDepth + if (legsSeen) 0f else UNCONFIRMED_MARGIN
        val wasSitting = sitting
        // A fast half squat can look like the start of a sit. Hold only what really got that low.
        val release = enter - if (reachedDepth) RELEASE_MARGIN else UNREACHED_MARGIN
        sitting = !airborne && ahead >= if (sitting) release else enter
        reachedDepth = sitting && (reachedDepth || lowered >= enter)
        if (sitting && !wasSitting) downSinceMs = nowMs
        if (nowMs < longSitUntilMs && lowered <= RISEN) longSitUntilMs = minOf(longSitUntilMs, nowMs + SETTLE_MS)
        if (!sitting && wasSitting && nowMs - downSinceMs > LONG_SIT_MS) longSitUntilMs = nowMs + RISING_MS
    }

    private fun willTakeOff(tuning: BodyMotionTuning, ankle: Float?, hipY: Float, shoulderY: Float): Boolean {
        if (recent.size < 2 || recent.last().timeMs - recent.first().timeMs < SPEED_SPAN_MS) return false
        val needed = tuning.takeoffSpeed * if (settling) RISING_FACTOR else 1f
        if (riseSpeed < needed || riseSpeed > MAX_HUMAN_SPEED) return false
        // Still accelerating or holding speed in the newest sample, unlike the end of standing up.
        val previous = recent[recent.size - 2]
        val step = (recent.last().timeMs - previous.timeMs) / 1000f * torso
        if (minOf(previous.hip - hipY, previous.shoulder - shoulderY) / step < needed * 0.75f) return false
        val height = when {
            ankle != null -> (ankle / torso - ankleRatio)
            anchored -> minOf(standingHipY - hipY, standingShoulderY - shoulderY) / torso
            else -> return false
        }
        // Right after a sit, wait for full height: springing up from the floor is fast until just before that.
        return height + (if (settling) 0f else riseSpeed * tuning.leadMs / 1000f) >= 0f
    }

    private fun learnStanding(
        dtMs: Long, pose: MotionPose, upright: Boolean?, ankle: Float?, knee: Float?, poseTorso: Float, airborne: Boolean,
    ) {
        if (!anchored || airborne || sitting || pose.reachingUp || abs(riseSpeed) > STILL_SPEED) return
        when (upright) {
            true -> {
                bentMs = 0L
                val blend = (dtMs / FOLLOW_MS).coerceIn(0f, 1f)
                standingHipY += (pose.hipCenter.y - standingHipY) * blend
                standingShoulderY += (pose.shoulderCenter.y - standingShoulderY) * blend
                // Leaning shortens the torso in the picture but not the legs, so they carry the scale.
                torso += ((ankle?.let { it / ankleRatio } ?: poseTorso) - torso) * (dtMs / SCALE_FOLLOW_MS).coerceIn(0f, 1f)
                ankle?.let { standingAnkleY = pose.hipCenter.y + it }
                learnProportions(ankle, knee, poseTorso, (dtMs / LEARN_MS).coerceIn(0f, 1f))
            }
            false -> {
                // Someone standing with other proportions than learned, such as a new player.
                bentMs += dtMs
                val standing = (ankle == null || ankle / poseTorso >= MIN_STANDING_ANKLE_RATIO) &&
                    (knee == null || knee / poseTorso >= MIN_STANDING_KNEE_RATIO)
                // Bent knees leave the feet where they were. If those moved too, it was the camera or a new spot.
                val moved = ankle == null || !standingAnkleY.isFinite() ||
                    abs(pose.hipCenter.y + ankle - standingAnkleY) > MOVED_FEET * torso
                if (standing && bentMs >= if (moved) RELEARN_MOVED_MS else RELEARN_MS) {
                    bentMs = 0L
                    learnProportions(ankle, knee, poseTorso)
                    anchor(pose.hipCenter.y, pose.shoulderCenter.y, poseTorso)
                }
            }
            null -> {
                // Only the torso is in view. Follow small shifts quickly and larger ones slowly.
                val drop = minOf(pose.hipCenter.y - standingHipY, pose.shoulderCenter.y - standingShoulderY) / (torso * ankleRatio)
                val follow = if (drop < 0.08f) FOLLOW_MS else if (drop < 0.3f) SLOW_FOLLOW_MS else return
                val blend = (dtMs / follow).coerceIn(0f, 1f)
                standingHipY += (pose.hipCenter.y - standingHipY) * blend
                standingShoulderY += (pose.shoulderCenter.y - standingShoulderY) * blend
                torso += (poseTorso - torso) * blend
            }
        }
    }

    private fun learnProportions(ankle: Float?, knee: Float?, poseTorso: Float, blend: Float = 1f) {
        if (ankle != null) {
            val seen = (ankle / poseTorso).coerceIn(MIN_STANDING_ANKLE_RATIO, MAX_ANKLE_RATIO)
            ankleRatio += (seen - ankleRatio) * blend
        }
        if (knee != null) {
            val seen = (knee / poseTorso).coerceIn(MIN_STANDING_KNEE_RATIO, MAX_KNEE_RATIO)
            kneeRatio += (seen - kneeRatio) * blend
        }
    }

    private fun anchor(hipY: Float, shoulderY: Float, poseTorso: Float) {
        standingHipY = hipY
        standingShoulderY = shoulderY
        torso = poseTorso
    }

    private val MotionPose.reachingUp: Boolean
        get() = left.hand?.let { it.y < left.shoulder.y } == true || right.hand?.let { it.y < right.shoulder.y } == true

    private companion object {
        const val NEVER = -100_000L
        const val MIN_TORSO = 20f

        // Human proportions, as vertical distance over torso height. Children sit at the low end.
        const val DEFAULT_ANKLE_RATIO = 1.4f
        const val DEFAULT_KNEE_RATIO = 0.75f
        const val MIN_STANDING_ANKLE_RATIO = 1.05f
        const val MAX_ANKLE_RATIO = 2.2f
        const val MIN_STANDING_KNEE_RATIO = 0.5f
        const val MAX_KNEE_RATIO = 1.2f

        const val TUCK_DROP = 0.15f
        const val UNCONFIRMED_MARGIN = 0.1f
        const val RELEASE_MARGIN = 0.12f
        const val UNREACHED_MARGIN = 0.03f
        const val MAX_LEAD = 0.2f

        const val SPEED_SPAN_MS = 60L
        const val UNKNOWN_SAMPLE_GAP_MS = 66L
        const val MAX_SAMPLE_GAP_MS = 250L
        const val STALE_SPEED_MS = 120L
        const val STILL_SPEED = 0.45f
        /** Faster than any jump: the tracker moved, not the player. */
        const val MAX_HUMAN_SPEED = 9f

        const val RISEN = 0.08f
        const val LONG_SIT_MS = 450L
        const val RISING_MS = 2_500L
        const val SETTLE_MS = 350L
        const val RISING_FACTOR = 1.3f

        const val FOLLOW_MS = 180f
        const val SCALE_FOLLOW_MS = 250f
        const val SLOW_FOLLOW_MS = 2_500f
        const val LEARN_MS = 3_000f
        const val RELEARN_MS = 1_200L
        const val RELEARN_MOVED_MS = 600L
        const val MOVED_FEET = 0.15f
    }
}
