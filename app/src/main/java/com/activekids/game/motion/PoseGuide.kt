package com.activekids.game.motion

import android.graphics.Canvas
import android.graphics.Color
import com.activekids.game.Palette
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin

internal data class LimbMatchStatus(
    val leftArm: Boolean,
    val rightArm: Boolean,
    val leftLeg: Boolean,
    val rightLeg: Boolean,
    val torso: Boolean,
) {
    val matchedCount: Int
        get() = (if (leftArm) 1 else 0) + (if (rightArm) 1 else 0) +
            (if (leftLeg) 1 else 0) + (if (rightLeg) 1 else 0) + (if (torso) 1 else 0)
    val ratio: Float get() = matchedCount / 5f
    val allMatched: Boolean get() = leftArm && rightArm && leftLeg && rightLeg && torso
}

internal data class GuideLimb(val start: Point, val joint: Point, val end: Point) {
    fun mirrored() = GuideLimb(start.mirrored(), joint.mirrored(), end.mirrored())

    fun lerp(to: GuideLimb, t: Float): GuideLimb =
        GuideLimb(start.lerp(to.start, t), joint.lerp(to.joint, t), end.lerp(to.end, t))

    fun matches(start: Point, joint: Point?, end: Point?, tolerance: Float): Boolean {
        if (joint == null || end == null) return false
        return direction(this.start, this.joint, start, joint, tolerance) &&
            direction(this.joint, this.end, joint, end, tolerance)
    }

    /**
     * Forgiving stretch limb check: matches both anatomical segments when straight, or accepts
     * overall [start]->[end] direction with a gentle elbow/knee bend, and can tolerate an
     * out-of-frame wrist/ankle when [allowMissingEnd] is true.
     */
    internal fun matchesStretch(
        start: Point,
        joint: Point?,
        end: Point?,
        tolerance: Float,
        allowMissingEnd: Boolean = false,
    ): Boolean {
        if (joint == null) return false
        val upperOk = direction(this.start, this.joint, start, joint, tolerance)
        if (end == null) return allowMissingEnd && upperOk
        if (upperOk && direction(this.joint, this.end, joint, end, tolerance)) return true
        val overallOk = direction(this.start, this.end, start, end, tolerance * 0.92f)
        val relaxed = (tolerance * 1.35f).coerceAtMost(1.15f)
        return overallOk && (
            direction(this.start, this.joint, start, joint, relaxed) ||
                direction(this.joint, this.end, joint, end, relaxed)
            )
    }

    private fun direction(a: Point, b: Point, actualA: Point, actualB: Point, tolerance: Float): Boolean {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val ax = actualB.x - actualA.x
        val ay = actualB.y - actualA.y
        val expectedLength = hypot(dx, dy)
        val actualLength = hypot(ax, ay)
        return expectedLength > 1e-4f &&
            actualLength > 1e-4f &&
            hypot(dx / expectedLength - ax / actualLength, dy / expectedLength - ay / actualLength) <= tolerance
    }
}

internal data class PoseGuide(val leftArm: GuideLimb, val rightArm: GuideLimb, val leftLeg: GuideLimb, val rightLeg: GuideLimb) {
    fun mirrored() = PoseGuide(rightArm.mirrored(), leftArm.mirrored(), rightLeg.mirrored(), leftLeg.mirrored())

    fun lerp(to: PoseGuide, t: Float): PoseGuide = PoseGuide(
        leftArm.lerp(to.leftArm, t),
        rightArm.lerp(to.rightArm, t),
        leftLeg.lerp(to.leftLeg, t),
        rightLeg.lerp(to.rightLeg, t),
    )

    fun evaluateLimbs(pose: MotionPose, tolerance: Float): LimbMatchStatus {
        val left = pose.leftLeg
        val right = pose.rightLeg
        val guideLean = (leftArm.start.x + rightArm.start.x - leftLeg.start.x - rightLeg.start.x) / 2f
        val torsoOk = abs(guideLean - pose.lean) <= tolerance
        return LimbMatchStatus(
            leftArm = leftArm.matches(pose.left.shoulder, pose.left.elbow, pose.left.hand, tolerance),
            rightArm = rightArm.matches(pose.right.shoulder, pose.right.elbow, pose.right.hand, tolerance),
            leftLeg = left != null && leftLeg.matches(left.hip, left.knee, left.ankle, tolerance),
            rightLeg = right != null && rightLeg.matches(right.hip, right.knee, right.ankle, tolerance),
            torso = torsoOk,
        )
    }

    /**
     * Evaluates a calm hold-stretch with relaxed angular leeway so overhead arms, natural elbow bends,
     * and seated ground postures reliably turn all body segments green.
     */
    fun evaluateStretch(pose: MotionPose, tolerance: Float, seated: Boolean = false): LimbMatchStatus {
        val armTol = maxOf(tolerance * 2.15f, 0.66f).coerceAtMost(0.95f)
        val legTol = maxOf(tolerance * 2.25f, 0.72f).coerceAtMost(1.05f)
        val torsoTol = maxOf(tolerance * 2.0f, 0.55f).coerceAtMost(0.85f)
        val left = pose.leftLeg
        val right = pose.rightLeg
        val guideLean = (leftArm.start.x + rightArm.start.x - leftLeg.start.x - rightLeg.start.x) / 2f
        val torsoOk = abs(guideLean - pose.lean) <= torsoTol
        val leftOverhead = leftArm.end.y < leftArm.start.y - 0.35f
        val rightOverhead = rightArm.end.y < rightArm.start.y - 0.35f
        return LimbMatchStatus(
            leftArm = leftArm.matchesStretch(pose.left.shoulder, pose.left.elbow, pose.left.hand, armTol, allowMissingEnd = leftOverhead),
            rightArm = rightArm.matchesStretch(pose.right.shoulder, pose.right.elbow, pose.right.hand, armTol, allowMissingEnd = rightOverhead),
            leftLeg = left != null && if (seated) isSeatedLeg(left, pose.torsoHeight) else leftLeg.matchesStretch(left.hip, left.knee, left.ankle, legTol, allowMissingEnd = true),
            rightLeg = right != null && if (seated) isSeatedLeg(right, pose.torsoHeight) else rightLeg.matchesStretch(right.hip, right.knee, right.ankle, legTol, allowMissingEnd = true),
            torso = torsoOk,
        )
    }

    private fun isSeatedLeg(leg: Leg, torsoHeight: Float): Boolean {
        val knee = leg.knee ?: return false
        if (torsoHeight <= 1f) return false
        val kneeDrop = (knee.y - leg.hip.y) / torsoHeight
        val kneeSpread = abs(knee.x - leg.hip.x) / torsoHeight
        val ankle = leg.ankle ?: return kneeDrop <= 0.62f || kneeSpread >= 0.30f
        val ankleDrop = (ankle.y - leg.hip.y) / torsoHeight
        val ankleSpread = abs(ankle.x - leg.hip.x) / torsoHeight
        return kneeDrop <= 0.62f ||
            ankleDrop <= 1.18f ||
            (kneeSpread >= 0.28f && ankleDrop <= 1.38f) ||
            (ankleSpread >= 0.55f && ankleDrop <= 1.38f)
    }

    fun matches(pose: MotionPose, tolerance: Float): Boolean {
        if (pose.leftLeg == null || pose.rightLeg == null) return false
        return evaluateLimbs(pose, tolerance).allMatched
    }

    fun draw(
        canvas: Canvas,
        shapes: PartyCanvas,
        x: Float,
        y: Float,
        scale: Float,
        color: Int,
        status: LimbMatchStatus? = null,
        pulsePhase: Float = 0f,
    ) {
        fun place(point: Point) = Point(x + point.x * scale, y + point.y * scale)
        val matchedColor = 0xFF4ADE80.toInt()
        val pulse = 0.5f + 0.5f * sin(pulsePhase)
        val pendingColor = if (pulse > 0.5f) 0xFFFDE047.toInt() else color

        fun limbColor(ok: Boolean?): Int = when (ok) {
            true -> matchedColor
            false -> pendingColor
            null -> color
        }

        val limbs = listOf(
            leftArm to status?.leftArm,
            rightArm to status?.rightArm,
            leftLeg to status?.leftLeg,
            rightLeg to status?.rightLeg,
        )
        val torsoColor = limbColor(status?.torso)
        shapes.line(canvas, torsoColor, place(leftArm.start), place(rightArm.start), scale * 0.085f)
        shapes.line(canvas, torsoColor, place(leftLeg.start), place(rightLeg.start), scale * 0.085f)
        shapes.line(canvas, torsoColor, place(leftArm.start), place(leftLeg.start), scale * 0.085f)
        shapes.line(canvas, torsoColor, place(rightArm.start), place(rightLeg.start), scale * 0.085f)

        limbs.forEach { (limb, ok) ->
            val lc = limbColor(ok)
            shapes.line(canvas, lc, place(limb.start), place(limb.joint), scale * 0.09f)
            shapes.line(canvas, lc, place(limb.joint), place(limb.end), scale * 0.09f)
            shapes.circle(canvas, Color.WHITE, place(limb.joint), scale * 0.07f)
            shapes.circle(canvas, lc, place(limb.end), scale * 0.085f)
        }
        val neck = Point((leftArm.start.x + rightArm.start.x) / 2, (leftArm.start.y + rightArm.start.y) / 2)
        shapes.circle(canvas, Palette.bubble(0), place(neck.copy(y = neck.y - 0.36f)), scale * 0.21f)
    }

    companion object {
        private val shoulder = Point(-0.38f, -1f)
        private val hip = Point(-0.22f, 0f)
        private val stand = GuideLimb(hip, Point(-0.25f, 0.85f), Point(-0.28f, 1.7f))
        private val wings = GuideLimb(shoulder, Point(-0.81f, -1f), Point(-1.23f, -1f))
        private val raised = GuideLimb(shoulder, Point(-0.57f, -1.43f), Point(-0.63f, -1.9f))
        private val resting = GuideLimb(shoulder, Point(-0.50f, -0.52f), Point(-0.55f, -0.04f))
        private val cactus = GuideLimb(shoulder, Point(-0.87f, -1f), Point(-0.90f, -1.48f))
        private val squat = GuideLimb(hip, Point(-0.83f, 0.45f), Point(-0.88f, 1.22f))

        val HIGH = PoseGuide(raised, raised.mirrored(), stand, stand.mirrored())
        val WINGS = PoseGuide(wings, wings.mirrored(), stand, stand.mirrored())
        val REST = PoseGuide(resting, resting.mirrored(), stand, stand.mirrored())
        val WARRIOR = PoseGuide(
            wings, wings.mirrored(), GuideLimb(hip, Point(-1.05f, 0.37f), Point(-1.08f, 1.20f)),
            GuideLimb(hip.mirrored(), Point(0.74f, 0.60f), Point(1.28f, 1.20f)),
        )
        private val treeArm = GuideLimb(shoulder, Point(-0.53f, -0.65f), Point(-0.07f, -0.72f))
        val TREE = PoseGuide(
            treeArm, treeArm.mirrored(),
            GuideLimb(hip, Point(-0.66f, 0.63f), Point(0f, 1.08f)), stand.mirrored(),
        )
        val GODDESS = PoseGuide(cactus, cactus.mirrored(), squat, squat.mirrored())

        val TRIANGLE = PoseGuide(
            GuideLimb(Point(-0.55f, -0.92f), Point(-0.78f, -0.46f), Point(-0.95f, 0.05f)),
            GuideLimb(Point(0.22f, -1.06f), Point(0.26f, -1.52f), Point(0.28f, -1.98f)),
            GuideLimb(hip, Point(-0.58f, 0.68f), Point(-0.92f, 1.38f)),
            GuideLimb(hip.mirrored(), Point(0.58f, 0.68f), Point(0.92f, 1.38f)),
        )

        val CHAIR = PoseGuide(
            GuideLimb(shoulder, Point(-0.62f, -1.42f), Point(-0.72f, -1.86f)),
            GuideLimb(shoulder.mirrored(), Point(0.62f, -1.42f), Point(0.72f, -1.86f)),
            GuideLimb(hip, Point(-0.50f, 0.56f), Point(-0.34f, 1.32f)),
            GuideLimb(hip.mirrored(), Point(0.50f, 0.56f), Point(0.34f, 1.32f)),
        )

        val CRESCENT = PoseGuide(
            raised,
            raised.mirrored(),
            GuideLimb(hip, Point(-0.96f, 0.42f), Point(-0.96f, 1.22f)),
            GuideLimb(hip.mirrored(), Point(0.68f, 0.66f), Point(1.24f, 1.24f)),
        )

        val VICTORY_STAR = PoseGuide(
            GuideLimb(shoulder, Point(-0.80f, -1.32f), Point(-1.18f, -1.66f)),
            GuideLimb(shoulder.mirrored(), Point(0.80f, -1.32f), Point(1.18f, -1.66f)),
            GuideLimb(hip, Point(-0.52f, 0.72f), Point(-0.82f, 1.44f)),
            GuideLimb(hip.mirrored(), Point(0.52f, 0.72f), Point(0.82f, 1.44f)),
        )
    }
}

private fun Point.mirrored() = copy(x = -x)
private fun Point.lerp(to: Point, t: Float) = Point(x + (to.x - x) * t, y + (to.y - y) * t)
