package com.activekids.game

import com.activekids.game.motion.Arm
import com.activekids.game.motion.MotionPose
import com.activekids.game.motion.Point
import com.activekids.game.motion.shoulderCenter
import com.activekids.pose.FrameTransform
import com.activekids.pose.PoseLandmarks
import com.activekids.pose.TrackedPlayer
import kotlin.math.abs
import kotlin.math.hypot

internal enum class MenuGesture { NEUTRAL, PREVIOUS, NEXT, CONFIRM, AMBIGUOUS }

private enum class HandIntent { NONE, UP, SIDE }

internal fun MotionPose.menuGesture(
    reachFraction: Float,
    currentActive: MenuGesture? = null,
    leftReachFraction: Float = reachFraction,
    rightReachFraction: Float = reachFraction,
): MenuGesture? {
    if (torsoHeight <= 1f) return null
    val enterDist = torsoHeight * reachFraction
    val shoulder = shoulderCenter

    val leftIntent = left.hand?.let {
        classifyHand(it, left.shoulder, -1f, shoulder, torsoHeight, enterDist, torsoHeight * leftReachFraction, currentActive)
    } ?: HandIntent.NONE
    val rightIntent = right.hand?.let {
        classifyHand(it, right.shoulder, +1f, shoulder, torsoHeight, enterDist, torsoHeight * rightReachFraction, currentActive)
    } ?: HandIntent.NONE

    // Once a wrist establishes the hold, a visibly raised elbow on an occluded arm
    // is still fresh evidence. An elbow alone cannot initiate a menu command.
    val occludedRaisedArm = currentActive == MenuGesture.CONFIRM && listOf(left, right).any { arm ->
        arm.hand == null && arm.elbow?.let { arm.shoulder.y - it.y > enterDist } == true
    }
    if (!occludedRaisedArm && left.hand == null && right.hand == null) return null
    val raised = occludedRaisedArm || leftIntent == HandIntent.UP || rightIntent == HandIntent.UP
    val reachLeft = leftIntent == HandIntent.SIDE
    val reachRight = rightIntent == HandIntent.SIDE
    return when {
        raised -> MenuGesture.CONFIRM
        reachLeft && reachRight -> MenuGesture.AMBIGUOUS
        reachLeft -> MenuGesture.PREVIOUS
        reachRight -> MenuGesture.NEXT
        else -> MenuGesture.NEUTRAL
    }
}

private fun classifyHand(
    hand: Point,
    ownShoulder: Point,
    sideSign: Float,
    shoulder: Point,
    torsoHeight: Float,
    enterDist: Float,
    sideEnterDist: Float,
    currentActive: MenuGesture?,
): HandIntent {
    val sideGesture = if (sideSign < 0f) MenuGesture.PREVIOUS else MenuGesture.NEXT
    val dxOut = (hand.x - ownShoulder.x) * sideSign
    val dyUpCenter = shoulder.y - hand.y
    val dyUpOwn = ownShoulder.y - hand.y

    val upDist = if (currentActive == MenuGesture.CONFIRM) enterDist * 0.72f else enterDist
    val sideDist = if (currentActive == sideGesture) sideEnterDist * 0.72f else sideEnterDist
    val upMaxX = if (currentActive == MenuGesture.CONFIRM) torsoHeight * 1.25f else torsoHeight
    val sideVertDown = if (currentActive == sideGesture) maxOf(enterDist * 1.6f, torsoHeight * 0.72f) else maxOf(enterDist * 1.35f, torsoHeight * 0.60f)
    val sideVertUp = if (currentActive == sideGesture) maxOf(enterDist * 1.25f, torsoHeight * 0.60f) else maxOf(enterDist, torsoHeight * 0.45f)

    val isUp = dyUpCenter > upDist && abs(hand.x - shoulder.x) < upMaxX
    val isSide = dxOut > sideDist &&
        hand.y >= ownShoulder.y - sideVertUp &&
        hand.y <= ownShoulder.y + sideVertDown

    return when {
        isUp && isSide -> when (currentActive) {
            MenuGesture.CONFIRM -> HandIntent.UP
            sideGesture -> HandIntent.SIDE
            else -> if (dyUpOwn >= dxOut) HandIntent.UP else HandIntent.SIDE
        }
        isUp -> HandIntent.UP
        isSide -> HandIntent.SIDE
        else -> HandIntent.NONE
    }
}

/**
 * Extracts an upper-body [MotionPose] specifically for the arcade menu, using lower wrist/torso
 * visibility thresholds and inferring torso height from shoulder width if hips drop out of frame.
 */
internal fun TrackedPlayer.menuMotionPose(transform: FrameTransform, visibility: Float): MotionPose? {
    val torsoVis = minOf(visibility, 0.35f)
    val handVis = minOf(visibility, 0.30f)

    fun point(index: Int, minVis: Float): Point? = landmarks.getOrNull(index)
        ?.takeIf { it.visibility >= minVis && it.x.isFinite() && it.y.isFinite() }
        ?.let { Point(transform.mapX(it.x), transform.mapY(it.y)) }

    val leftShoulder = point(PoseLandmarks.LEFT_SHOULDER, torsoVis) ?: return null
    val rightShoulder = point(PoseLandmarks.RIGHT_SHOULDER, torsoVis) ?: return null
    val shoulderMidX = (leftShoulder.x + rightShoulder.x) / 2f
    val shoulderMidY = (leftShoulder.y + rightShoulder.y) / 2f

    val leftHip = point(PoseLandmarks.LEFT_HIP, torsoVis)
    val rightHip = point(PoseLandmarks.RIGHT_HIP, torsoVis)
    val (hipCenter, torsoHeight) = when {
        leftHip != null && rightHip != null && ((leftHip.y + rightHip.y) / 2f) > shoulderMidY -> {
            val hy = (leftHip.y + rightHip.y) / 2f
            Point((leftHip.x + rightHip.x) / 2f, hy) to (hy - shoulderMidY)
        }
        leftHip != null && leftHip.y > shoulderMidY -> {
            Point(shoulderMidX, leftHip.y) to (leftHip.y - shoulderMidY)
        }
        rightHip != null && rightHip.y > shoulderMidY -> {
            Point(shoulderMidX, rightHip.y) to (rightHip.y - shoulderMidY)
        }
        else -> {
            val shoulderWidth = hypot(rightShoulder.x - leftShoulder.x, rightShoulder.y - leftShoulder.y)
            if (shoulderWidth <= 0f) return null
            val inferredTorso = shoulderWidth * 1.55f
            Point(shoulderMidX, shoulderMidY + inferredTorso) to inferredTorso
        }
    }
    if (torsoHeight <= 1f) return null

    val left = Arm(leftShoulder, point(PoseLandmarks.LEFT_WRIST, handVis), point(PoseLandmarks.LEFT_ELBOW, handVis))
    val right = Arm(rightShoulder, point(PoseLandmarks.RIGHT_WRIST, handVis), point(PoseLandmarks.RIGHT_ELBOW, handVis))
    // Sort by screen position so gestures work with either camera mirror setting.
    return if (leftShoulder.x <= rightShoulder.x) {
        MotionPose(left, right, hipCenter, torsoHeight)
    } else {
        MotionPose(right, left, hipCenter, torsoHeight)
    }
}

internal data class MenuCandidate(val slot: Int, val gesture: MenuGesture, val distanceFromCenter: Float, val player: TrackedPlayer? = null)

/** Progress comes from fresh pose timestamps. A neutral pose arms one command at a time. */
internal class MenuGestures {
    var playerSlot: Int? = null
        private set
    var armed = false
        private set
    var active: MenuGesture? = null
        private set
    var progress = 0f
        private set
    var confirmedPose: TrackedPlayer? = null
        private set
    private val neutralSlots = mutableSetOf<Int>()
    private var lastFrameMs: Long? = null
    private var heldMs = 0L
    private var lastActiveMs = 0L
    private var flickerStartMs: Long? = null
    private var repeatCooldownUntilMs = 0L
    private var lastRepeatedGesture: MenuGesture? = null

    fun reset() {
        neutralSlots.clear()
        resetOwnership()
    }

    private fun resetOwnership() {
        playerSlot = null
        lastFrameMs = null
        armed = false
        clearHold()
        clearRepeatCooldown()
    }

    fun isWithinGrace(frameMs: Long, gapMs: Long): Boolean =
        lastFrameMs?.let { frameMs - it <= gapMs } == true

    fun advanceMissing(frameMs: Long, gapMs: Long) {
        val last = lastFrameMs ?: return
        if (frameMs - last > gapMs) reset()
        else if (active != null && flickerStartMs == null) flickerStartMs = frameMs
    }

    fun advanceCandidates(
        observed: List<MenuCandidate>, frameMs: Long, holdMs: Long, gapMs: Long,
        centerRadius: Float = GameSpace.WIDTH * com.activekids.settings.AppSettings().menuCenterWidthPercent / 200f,
    ): Pair<Int, MenuGesture>? {
        if (lastFrameMs?.let { frameMs <= it } == true) return null
        if (lastFrameMs?.let { frameMs - it > gapMs } == true) reset()
        val candidates = observed.filter { it.distanceFromCenter <= centerRadius }
        if (observed.any { it.slot == playerSlot && it.distanceFromCenter > centerRadius }) resetOwnership()
        neutralSlots.retainAll(candidates.map { it.slot }.toSet())
        val current = candidates.firstOrNull { it.slot == playerSlot }
        val nearest = compareBy<MenuCandidate>({ it.distanceFromCenter }, { it.slot })
        val challenger = candidates.filter {
            it.slot != playerSlot && it.slot in neutralSlots &&
                it.gesture != MenuGesture.NEUTRAL && it.gesture != MenuGesture.AMBIGUOUS
        }.minWithOrNull(nearest)
        if (current == null && playerSlot != null && isWithinGrace(frameMs, gapMs) && active != null) {
            advanceMissing(frameMs, gapMs)
            return null
        }
        val candidate = if (active == null && (current == null || current.gesture == MenuGesture.NEUTRAL)) {
            challenger ?: current
        } else current
        val chosen = candidate ?: candidates.minWithOrNull(nearest)
        candidates.filter { it.gesture == MenuGesture.NEUTRAL }.forEach { neutralSlots += it.slot }
        if (chosen == null) {
            advanceMissing(frameMs, gapMs)
            return null
        }
        if (chosen.slot != playerSlot && chosen.slot in neutralSlots && chosen.gesture != MenuGesture.NEUTRAL) {
            resetOwnership()
            playerSlot = chosen.slot
            armed = true
        }
        val command = advance(chosen.slot, chosen.gesture, frameMs, holdMs, gapMs)
        if (active == MenuGesture.CONFIRM && chosen.gesture == MenuGesture.CONFIRM) confirmedPose = chosen.player
        if (command == null) return null
        neutralSlots -= chosen.slot
        return chosen.slot to command
    }

    fun advance(
        slot: Int,
        gesture: MenuGesture,
        frameMs: Long,
        holdMs: Long,
        gapMs: Long,
        flickerGraceMs: Long = DEFAULT_FLICKER_GRACE_MS,
        repeatCooldownMs: Long = DEFAULT_REPEAT_COOLDOWN_MS,
    ): MenuGesture? {
        val previousFrame = lastFrameMs
        if (slot != playerSlot || (previousFrame != null && frameMs - previousFrame > gapMs)) resetOwnership()
        if (lastFrameMs?.let { frameMs <= it } == true) return null
        playerSlot = slot
        lastFrameMs = frameMs
        if (gesture == MenuGesture.NEUTRAL) {
            if (active != null && armed) {
                val start = flickerStartMs ?: frameMs
                flickerStartMs = start
                val grace = if (active == MenuGesture.CONFIRM) gapMs else minOf(flickerGraceMs, gapMs)
                if (frameMs - start <= grace) {
                    return null
                }
            }
            armed = true
            clearHold()
            clearRepeatCooldown()
            return null
        }
        if (!armed || gesture == MenuGesture.AMBIGUOUS) {
            clearHold()
            return null
        }
        if (gesture != lastRepeatedGesture) {
            clearRepeatCooldown()
        } else if (frameMs < repeatCooldownUntilMs) {
            clearHold()
            return null
        }
        if (active != gesture) {
            active = gesture
            heldMs = 0L
            lastActiveMs = frameMs
            flickerStartMs = null
        } else if (flickerStartMs != null) {
            flickerStartMs = null
            lastActiveMs = frameMs
        } else {
            heldMs += (frameMs - lastActiveMs).coerceAtLeast(0L)
            lastActiveMs = frameMs
        }
        progress = (heldMs.toFloat() / holdMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
        if (progress < 1f) return null
        clearHold()
        if (gesture == MenuGesture.CONFIRM) {
            armed = false
            clearRepeatCooldown()
        } else {
            // Keep browsing armed so holding left/right continuously rotates smoothly around the carousel.
            armed = true
            lastRepeatedGesture = gesture
            repeatCooldownUntilMs = frameMs + repeatCooldownMs
        }
        return gesture
    }

    private fun clearHold() {
        confirmedPose = null
        active = null
        progress = 0f
        heldMs = 0L
        lastActiveMs = 0L
        flickerStartMs = null
    }

    private fun clearRepeatCooldown() {
        repeatCooldownUntilMs = 0L
        lastRepeatedGesture = null
    }

    companion object {
        const val DEFAULT_FLICKER_GRACE_MS = 220L
        const val DEFAULT_REPEAT_COOLDOWN_MS = 260L
    }
}

/**
 * True when both wrists cross in front of the chest in an "X" exit pose.
 * [MotionPose] orders shoulders so [MotionPose.left] is screen-left regardless of camera mirroring.
 */
internal fun MotionPose.isCrossedArmsExit(tolerance: Float = com.activekids.settings.AppSettings().exitPoseTolerancePercent / 100f): Boolean {
    val lh = left.hand ?: return false
    val rh = right.hand ?: return false
    if (torsoHeight <= 1f) return false
    val center = shoulderCenter
    val minY = center.y - torsoHeight * (0.18f + tolerance)
    val maxY = center.y + torsoHeight * (0.72f + tolerance)
    if (lh.y !in minY..maxY || rh.y !in minY..maxY) return false
    if (abs((lh.x + rh.x) * 0.5f - center.x) > torsoHeight * 0.48f) return false

    val crossing = (lh.x - rh.x) / torsoHeight
    if (crossing > 0f && crossing >= 0.12f - tolerance) return true
    if (abs(crossing) > tolerance) return false

    // Wrists can look stacked when the forearms cross toward the camera.
    val leftElbow = left.elbow ?: return false
    val rightElbow = right.elbow ?: return false
    return leftElbow.x < minOf(lh.x, rh.x) && rightElbow.x > maxOf(lh.x, rh.x) &&
        leftElbow.y > lh.y && rightElbow.y > rh.y && abs(lh.y - rh.y) > abs(lh.x - rh.x)
}

/**
 * Tracks a sustained crossed-arms "X" hold during active gameplay with a silent initial grace window
 * so accidental arm swings never interrupt play or flash UI.
 */
internal class ExitGestureTracker {
    var playerSlot: Int? = null
        private set
    var rawHolding = false
        private set
    var progress = 0f
        private set
    val isOverlayVisible: Boolean get() = progress > 0f && playerSlot != null

    private var holdStartMs = 0L
    private var lastMatchedMs = 0L
    private var lastSeenFrameMs = Long.MIN_VALUE

    fun reset() {
        playerSlot = null
        rawHolding = false
        progress = 0f
        holdStartMs = 0L
        lastMatchedMs = 0L
        lastSeenFrameMs = Long.MIN_VALUE
    }

    /**
     * Advances exit-hold state for one camera frame timestamp.
     * Returns `true` once [holdMs] has elapsed (after the silent [GRACE_MS] grace period).
     */
    fun advance(
        matchedSlot: Int?,
        frameMs: Long,
        holdMs: Long,
        gapMs: Long = DROPOUT_TOLERANCE_MS,
    ): Boolean {
        if (lastSeenFrameMs != Long.MIN_VALUE && frameMs <= lastSeenFrameMs) return false
        lastSeenFrameMs = frameMs

        if (matchedSlot == null) {
            if (rawHolding && frameMs - lastMatchedMs <= gapMs) return false
            reset()
            lastSeenFrameMs = frameMs
            return false
        }

        if (!rawHolding || (playerSlot != null && playerSlot != matchedSlot)) {
            playerSlot = matchedSlot
            rawHolding = true
            holdStartMs = frameMs
            lastMatchedMs = frameMs
            progress = 0f
            return false
        }

        lastMatchedMs = frameMs
        val heldFor = frameMs - holdStartMs
        if (heldFor < GRACE_MS) {
            progress = 0f
            return false
        }

        val visibleSpan = (holdMs - GRACE_MS).coerceAtLeast(250L)
        progress = ((heldFor - GRACE_MS).toFloat() / visibleSpan).coerceIn(0.01f, 1f)
        if (progress < 1f) return false

        reset()
        lastSeenFrameMs = frameMs
        return true
    }

    companion object {
        const val GRACE_MS = 600L
        const val DROPOUT_TOLERANCE_MS = 350L
    }
}
