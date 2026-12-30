package com.activekids.game.motion

import com.activekids.pose.FrameTransform
import com.activekids.pose.PoseLandmarks
import com.activekids.pose.TrackedPlayer
import com.activekids.settings.LimbInputMode
import kotlin.math.hypot

internal data class Point(val x: Float, val y: Float) {
    fun distanceTo(other: Point): Float = hypot(x - other.x, y - other.y)
}

internal data class Arm(val shoulder: Point, val hand: Point?, val elbow: Point? = null)

internal data class Leg(val hip: Point, val knee: Point?, val ankle: Point?, val foot: Point? = ankle)

internal data class MotionPose(
    val left: Arm, val right: Arm, val hipCenter: Point, val torsoHeight: Float,
    val leftLeg: Leg? = null, val rightLeg: Leg? = null,
    val sampleIntervalMs: Long? = null,
    val measuredTorso: Boolean = true,
    /** At least one hip contributed to hipCenter, even if the other is occluded. */
    val measuredHip: Boolean = measuredTorso,
    val takeoffSample: MotionPose? = null,
    val captureMs: Long? = null,
    val captureAgeMs: Long? = null,
)

internal val MotionPose.hasFullBody get() =
    left.elbow != null && right.elbow != null && left.hand != null && right.hand != null &&
        leftLeg?.knee != null && leftLeg.ankle != null && rightLeg?.knee != null && rightLeg.ankle != null

internal val MotionPose.shoulderCenter: Point
    get() = Point((left.shoulder.x + right.shoulder.x) / 2f, (left.shoulder.y + right.shoulder.y) / 2f)

internal val MotionPose.lean: Float get() = (shoulderCenter.x - hipCenter.x) / torsoHeight

internal fun MotionPose.handPoints(): List<Point> = listOfNotNull(left.hand, right.hand)

internal fun MotionPose.footPoints(): List<Point> =
    listOfNotNull(leftLeg?.foot ?: leftLeg?.ankle, rightLeg?.foot ?: rightLeg?.ankle)

internal fun MotionPose.buttPoint(): Point = hipCenter

internal fun MotionPose.limbPoints(includeFeet: Boolean = true): List<Point> =
    if (includeFeet) handPoints() + footPoints() else handPoints()

internal fun MotionPose.limbPoints(mode: LimbInputMode): List<Point> = when (mode) {
    LimbInputMode.HANDS_FEET_BUTT -> handPoints() + footPoints() + buttPoint()
    LimbInputMode.HANDS_AND_FEET -> handPoints() + footPoints()
    LimbInputMode.HANDS_ONLY -> handPoints()
    LimbInputMode.FEET_ONLY -> footPoints()
    LimbInputMode.BUTT_ONLY -> listOf(buttPoint())
}

internal fun MotionPose.handsNear(point: Point, radius: Float): Boolean =
    left.hand?.distanceTo(point)?.let { it <= radius } == true ||
        right.hand?.distanceTo(point)?.let { it <= radius } == true

internal fun MotionPose.feetNear(point: Point, radius: Float): Boolean =
    footPoints().any { it.distanceTo(point) <= radius }

internal fun MotionPose.buttNear(point: Point, radius: Float): Boolean =
    hipCenter.distanceTo(point) <= radius

internal fun MotionPose.limbsNear(point: Point, radius: Float, includeFeet: Boolean = true): Boolean =
    handsNear(point, radius) || (includeFeet && feetNear(point, radius))

internal fun MotionPose.limbsNear(point: Point, radius: Float, mode: LimbInputMode): Boolean =
    (mode.usesHands && handsNear(point, radius)) ||
        (mode.usesFeet && feetNear(point, radius)) ||
        (mode.usesButt && buttNear(point, radius))

internal fun MotionPose.reachPoint(side: Int): Point {
    val shoulder = if (side < 0) left.shoulder else right.shoulder
    return Point(
        (shoulder.x + side * torsoHeight * 0.65f).coerceIn(135f, 1785f),
        (shoulder.y + torsoHeight * 0.25f).coerceIn(300f, 935f),
    )
}

internal fun TrackedPlayer.motionPose(transform: FrameTransform, visibility: Float): MotionPose? {
    fun point(index: Int): Point? = landmarks.getOrNull(index)
        ?.takeIf { it.visibility >= visibility && it.x.isFinite() && it.y.isFinite() }
        ?.let { Point(transform.mapX(it.x), transform.mapY(it.y)) }

    val leftShoulder = point(PoseLandmarks.LEFT_SHOULDER) ?: return null
    val rightShoulder = point(PoseLandmarks.RIGHT_SHOULDER) ?: return null
    val leftHip = point(PoseLandmarks.LEFT_HIP) ?: return null
    val rightHip = point(PoseLandmarks.RIGHT_HIP) ?: return null
    val hipCenter = Point((leftHip.x + rightHip.x) / 2f, (leftHip.y + rightHip.y) / 2f)
    val torsoHeight = hipCenter.y - (leftShoulder.y + rightShoulder.y) / 2f
    if (torsoHeight <= 0f) return null

    val left = Arm(leftShoulder, point(PoseLandmarks.LEFT_WRIST), point(PoseLandmarks.LEFT_ELBOW))
    val right = Arm(rightShoulder, point(PoseLandmarks.RIGHT_WRIST), point(PoseLandmarks.RIGHT_ELBOW))
    val leftAnkle = point(PoseLandmarks.LEFT_ANKLE)
    val rightAnkle = point(PoseLandmarks.RIGHT_ANKLE)
    val leftLeg = Leg(leftHip, point(PoseLandmarks.LEFT_KNEE), leftAnkle, point(PoseLandmarks.LEFT_FOOT_INDEX) ?: leftAnkle)
    val rightLeg = Leg(rightHip, point(PoseLandmarks.RIGHT_KNEE), rightAnkle, point(PoseLandmarks.RIGHT_FOOT_INDEX) ?: rightAnkle)
    // Sort by screen position so gestures work with either camera mirror setting.
    return if (leftShoulder.x <= rightShoulder.x) MotionPose(left, right, hipCenter, torsoHeight, leftLeg, rightLeg, sampleIntervalMs)
    else MotionPose(right, left, hipCenter, torsoHeight, rightLeg, leftLeg, sampleIntervalMs)
}

/**
 * Extracts a [MotionPose] that stays resilient when hip confidence dips below [visibility],
 * hips clip near the bottom edge, or a player turns briefly sideways (one shoulder drops out).
 */
internal fun TrackedPlayer.resilientMotionPose(
    transform: FrameTransform,
    visibility: Float,
    cachedTorsoHeight: Float? = null,
): MotionPose? {
    motionPose(transform, visibility)?.let { return it }
    motionPose(transform, minOf(visibility, 0.25f))?.let { return it }

    val fallbackVis = minOf(visibility, 0.20f)
    val handVis = minOf(visibility, 0.30f)
    fun pt(index: Int, minVis: Float = fallbackVis): Point? = landmarks.getOrNull(index)
        ?.takeIf { it.visibility >= minVis && it.x.isFinite() && it.y.isFinite() }
        ?.let { Point(transform.mapX(it.x), transform.mapY(it.y)) }

    val ls = pt(PoseLandmarks.LEFT_SHOULDER)
    val rs = pt(PoseLandmarks.RIGHT_SHOULDER)
    if (ls == null && rs == null) return null
    val leftShoulder = ls ?: rs!!
    val rightShoulder = rs ?: ls!!
    val shoulderMidX = (leftShoulder.x + rightShoulder.x) * 0.5f
    val shoulderMidY = (leftShoulder.y + rightShoulder.y) * 0.5f
    val shoulderWidth = hypot(rightShoulder.x - leftShoulder.x, rightShoulder.y - leftShoulder.y)

    val lh = pt(PoseLandmarks.LEFT_HIP)
    val rh = pt(PoseLandmarks.RIGHT_HIP)
    val (hipCenter, torsoHeight, measuredHip) = when {
        lh != null && rh != null && ((lh.y + rh.y) * 0.5f) - shoulderMidY > 20f -> {
            val hy = (lh.y + rh.y) * 0.5f
            Triple(Point((lh.x + rh.x) * 0.5f, hy), hy - shoulderMidY, true)
        }
        lh != null && lh.y - shoulderMidY > 20f -> {
            Triple(Point(shoulderMidX, lh.y), lh.y - shoulderMidY, true)
        }
        rh != null && rh.y - shoulderMidY > 20f -> {
            Triple(Point(shoulderMidX, rh.y), rh.y - shoulderMidY, true)
        }
        cachedTorsoHeight != null && cachedTorsoHeight > 20f -> {
            Triple(Point(shoulderMidX, shoulderMidY + cachedTorsoHeight), cachedTorsoHeight, false)
        }
        shoulderWidth >= 30f -> {
            val inferred = shoulderWidth * 1.55f
            Triple(Point(shoulderMidX, shoulderMidY + inferred), inferred, false)
        }
        else -> return null
    }

    val left = Arm(leftShoulder, pt(PoseLandmarks.LEFT_WRIST, handVis), pt(PoseLandmarks.LEFT_ELBOW, handVis))
    val right = Arm(rightShoulder, pt(PoseLandmarks.RIGHT_WRIST, handVis), pt(PoseLandmarks.RIGHT_ELBOW, handVis))
    val leftAnkle = pt(PoseLandmarks.LEFT_ANKLE)
    val rightAnkle = pt(PoseLandmarks.RIGHT_ANKLE)
    val leftLeg = Leg(lh ?: hipCenter, pt(PoseLandmarks.LEFT_KNEE), leftAnkle, pt(PoseLandmarks.LEFT_FOOT_INDEX) ?: leftAnkle)
    val rightLeg = Leg(rh ?: hipCenter, pt(PoseLandmarks.RIGHT_KNEE), rightAnkle, pt(PoseLandmarks.RIGHT_FOOT_INDEX) ?: rightAnkle)
    return if (leftShoulder.x <= rightShoulder.x) {
        MotionPose(left, right, hipCenter, torsoHeight, leftLeg, rightLeg, sampleIntervalMs, measuredTorso = false, measuredHip = measuredHip)
    } else {
        MotionPose(right, left, hipCenter, torsoHeight, rightLeg, leftLeg, sampleIntervalMs, measuredTorso = false, measuredHip = measuredHip)
    }
}

/** Only pair observations from the same tracked player. Coasting never creates a takeoff. */
internal fun TrackedPlayer.forTakeoff(filtered: MotionPose, transform: FrameTransform, visibility: Float): MotionPose {
    if (isCoasting) return filtered.copy(measuredTorso = false, measuredHip = false)
    val source = takeoffLandmarks ?: return filtered
    val measured = copy(landmarks = source).motionPose(transform, visibility)
    return filtered.copy(takeoffSample = measured, captureMs = captureMs, captureAgeMs = captureAgeMs)
}
