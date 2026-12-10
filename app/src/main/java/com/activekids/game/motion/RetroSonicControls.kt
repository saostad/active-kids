package com.activekids.game.motion

import com.activekids.game.GameSpace
import com.activekids.settings.AppSettings
import kotlin.math.abs

internal data class RetroSonicInputState(
    val buttonMask: Int,
    val movingLeft: Boolean,
    val movingRight: Boolean,
    val jumping: Boolean,
    val crouching: Boolean,
    val spinDashCharging: Boolean,
    val startPulsing: Boolean,
    val startHoldProgress: Float = 0f,
    val playerNormX: Float,
    val centerNormX: Float,
    val calibrated: Boolean,
)

/**
 * Translates full-body camera poses into Sega Genesis 3-button inputs using the exact
 * same torso-normalized step/lean, velocity+crouch-spring jump, and duck detection
 * tuned in [TrailDashLogic]:
 * - Step or lean left / right -> D-Pad LEFT / RIGHT (`AppSettings.runnerStepPercent`)
 * - Jump (lift, fast takeoff, or crouch-spring) -> B button (`AppSettings.runnerJumpPercent`)
 * - Duck / squat -> D-Pad DOWN (rolls while moving; auto-pulses B when stationary to charge Spin Dash)
 * - Raise either hand high (same check as [TrailDashLogic]) -> START button
 */
internal class RetroSonicControls {
    private var elapsedMs = 0L
    private var calibrated = false
    private var startX = GameSpace.WIDTH * 0.5f
    private var baselineY = 0f
    private var baselineShoulderY = 0f
    private var torsoHeight = 200f

    private var prevHipY = Float.NaN
    private var prevShoulderY = Float.NaN
    private var poseDtMs = 0L
    private var crouchTroughY = Float.NaN
    private var crouchTroughMs = -10_000L

    private var jumpStartedAtMs = -JUMP_HOLD_MS
    private var jumpArmed = true
    private val feet = FootLiftTracker(FOOT_LIFT_FRACTION, FOOT_CONFIRM_MS)
    private var lastBodyTakeoffMs = NO_TAKEOFF
    private var lane = TrailLane.CENTER
    private var ducking = false

    private var crouchDurationMs = 0L
    private var spinDashCycleMs = 0L

    private var handUpMs = 0L
    private var startPulseMs = 0L
    private var startCooldownMs = 0L
    private var externalStartPulseMs = 0L

    fun reset() {
        elapsedMs = 0L
        calibrated = false
        startX = GameSpace.WIDTH * 0.5f
        baselineY = 0f
        baselineShoulderY = 0f
        torsoHeight = 200f
        prevHipY = Float.NaN
        prevShoulderY = Float.NaN
        poseDtMs = 0L
        crouchTroughY = Float.NaN
        crouchTroughMs = -10_000L
        jumpStartedAtMs = -JUMP_HOLD_MS
        jumpArmed = true
        feet.reset()
        lastBodyTakeoffMs = NO_TAKEOFF
        lane = TrailLane.CENTER
        ducking = false
        crouchDurationMs = 0L
        spinDashCycleMs = 0L
        handUpMs = 0L
        startPulseMs = 0L
        startCooldownMs = 0L
        externalStartPulseMs = 0L
    }

    /** Triggers a brief START press (e.g. from phone button). */
    fun pulseStart(durationMs: Long = START_PULSE_MS) {
        externalStartPulseMs = maxOf(externalStartPulseMs, durationMs)
    }

    fun update(
        dtMs: Long,
        pose: MotionPose?,
        stepFraction: Float = AppSettings().runnerStepPercent / 100f,
        jumpFraction: Float = AppSettings().runnerJumpPercent / 100f,
        startHoldMs: Long = START_HOLD_MS,
    ): RetroSonicInputState {
        val dt = dtMs.coerceIn(0L, 120L)
        elapsedMs += dt
        if (externalStartPulseMs > 0L) externalStartPulseMs = (externalStartPulseMs - dt).coerceAtLeast(0L)
        if (startPulseMs > 0L) startPulseMs = (startPulseMs - dt).coerceAtLeast(0L)
        if (startCooldownMs > 0L) startCooldownMs = (startCooldownMs - dt).coerceAtLeast(0L)

        if (pose == null) {
            lane = TrailLane.CENTER
            ducking = false
            crouchDurationMs = 0L
            spinDashCycleMs = 0L
            handUpMs = 0L
            prevHipY = Float.NaN
            prevShoulderY = Float.NaN
            poseDtMs = 0L
            lastBodyTakeoffMs = NO_TAKEOFF
            val startActive = externalStartPulseMs > 0L || startPulseMs > 0L
            return RetroSonicInputState(
                buttonMask = if (startActive) GenesisButtons.START else 0,
                movingLeft = false,
                movingRight = false,
                jumping = false,
                crouching = false,
                spinDashCharging = false,
                startPulsing = startActive,
                startHoldProgress = 0f,
                playerNormX = (startX / GameSpace.WIDTH).coerceIn(0f, 1f),
                centerNormX = (startX / GameSpace.WIDTH).coerceIn(0f, 1f),
                calibrated = calibrated,
            )
        }

        val hipCenter = pose.hipCenter
        val shoulderY = pose.shoulderCenter.y
        val poseTorso = pose.torsoHeight.coerceAtLeast(60f)

        if (!calibrated) {
            startX = hipCenter.x
            baselineY = hipCenter.y
            baselineShoulderY = shoulderY
            torsoHeight = poseTorso
            prevHipY = hipCenter.y
            prevShoulderY = shoulderY
            poseDtMs = 0L
            jumpArmed = true
            feet.reset()
            lastBodyTakeoffMs = NO_TAKEOFF
            calibrated = true
        }

        val torso = torsoHeight.coerceAtLeast(1f)
        // Accumulate dt across identical 60Hz display ticks between camera frames so velocity isn't 3x amplified.
        poseDtMs += dt
        val poseMoved = !prevHipY.isFinite() || !prevShoulderY.isFinite() ||
            abs(hipCenter.y - prevHipY) >= 0.01f || abs(shoulderY - prevShoulderY) >= 0.01f
        val hipUpVel: Float
        val shoulderUpVel: Float
        if (poseMoved && prevHipY.isFinite() && prevShoulderY.isFinite() && poseDtMs > 0L) {
            val dtSec = (poseDtMs / 1000f).coerceIn(0.030f, 0.15f)
            hipUpVel = (prevHipY - hipCenter.y) / (torso * dtSec)
            shoulderUpVel = (prevShoulderY - shoulderY) / (torso * dtSec)
            prevHipY = hipCenter.y
            prevShoulderY = shoulderY
            poseDtMs = 0L
        } else {
            hipUpVel = 0f
            shoulderUpVel = 0f
            if (!prevHipY.isFinite()) prevHipY = hipCenter.y
            if (!prevShoulderY.isFinite()) prevShoulderY = shoulderY
        }
        // Require BOTH hips and shoulders to rise together (blocks arm waves & single-landmark hip flicker).
        val upVel = minOf(hipUpVel, shoulderUpVel)

        // 1. Whole-body jump & foot-confirmed takeoff detection
        val baseY = baselineY
        if (hipCenter.y > baseY + torso * 0.05f) {
            if (!crouchTroughY.isFinite() || hipCenter.y > crouchTroughY || elapsedMs - crouchTroughMs > 280L) {
                crouchTroughY = hipCenter.y
            }
            crouchTroughMs = elapsedMs
        } else if (crouchTroughY.isFinite() && elapsedMs - crouchTroughMs > 280L) {
            crouchTroughY = Float.NaN
        }

        val liftAboveBase = (baseY - hipCenter.y) / torso
        val shoulderLift = (baselineShoulderY - shoulderY) / torso
        val springFromCrouch = if (crouchTroughY.isFinite() && elapsedMs - crouchTroughMs <= 280L) {
            (crouchTroughY - hipCenter.y) / torso
        } else {
            0f
        }

        val highEnough = liftAboveBase >= jumpFraction * 0.78f && shoulderLift >= jumpFraction * 0.55f
        val fastTakeoff = upVel >= 1.20f &&
            liftAboveBase >= minOf(jumpFraction * 0.45f, 0.11f) &&
            shoulderLift >= minOf(jumpFraction * 0.38f, 0.09f)
        // Require rising meaningfully above standing baseline so standing up from a Spin Dash crouch doesn't jump.
        val crouchSpringTakeoff = upVel >= 1.35f &&
            springFromCrouch >= 0.18f &&
            liftAboveBase >= 0.06f &&
            shoulderLift >= 0.05f
        val bodyJumpDetected = highEnough || fastTakeoff || crouchSpringTakeoff

        val jProg = (elapsedMs - jumpStartedAtMs).toFloat() / JUMP_HOLD_MS
        val airborne = jProg < 1f
        feet.update(
            nowMs = elapsedMs,
            dtMs = dt,
            pose = pose,
            torso = torso,
            standingStill = !airborne && !ducking && !bodyJumpDetected && abs(upVel) < 0.40f && abs(liftAboveBase) < 0.14f,
        )
        if (bodyJumpDetected && jumpArmed && lastBodyTakeoffMs == NO_TAKEOFF) {
            lastBodyTakeoffMs = elapsedMs
        }
        val bodyRoseRecently = lastBodyTakeoffMs != NO_TAKEOFF && elapsedMs - lastBodyTakeoffMs <= FOOT_CONFIRM_MS
        if (lastBodyTakeoffMs != NO_TAKEOFF && !bodyRoseRecently) {
            lastBodyTakeoffMs = NO_TAKEOFF
        }
        val feetVisible = feet.feetVisible(elapsedMs)
        val feetConfirmed = !feetVisible ||
            feet.liftedRecently(elapsedMs) ||
            (liftAboveBase >= jumpFraction * 1.15f && shoulderLift >= jumpFraction * 0.90f)
        val jumpDetected = if (feetVisible) bodyRoseRecently && feetConfirmed else bodyJumpDetected

        val canTriggerJump = !airborne || jProg >= 0.78f
        if (jumpDetected && jumpArmed && canTriggerJump) {
            jumpStartedAtMs = elapsedMs
            jumpArmed = false
            ducking = false
            crouchTroughY = Float.NaN
            lastBodyTakeoffMs = NO_TAKEOFF
            feet.consumeLift()
        } else if ((liftAboveBase < jumpFraction * 0.32f && upVel <= 0.35f) || (jProg >= 0.65f && upVel < -0.25f)) {
            jumpArmed = true
        }

        val airborneAfterTrigger = (elapsedMs - jumpStartedAtMs) < JUMP_HOLD_MS

        // 2. Exact TrailDashLogic duck detection (responsive 0.16 * torso hip drop)
        ducking = (hipCenter.y - baseY >= torso * 0.16f) && upVel < 0.70f && !airborneAfterTrigger

        // Smooth standing baseline & torso adaptation when standing upright (and wider when feet are visibly planted)
        val feetPlanted = feetVisible && !feet.liftedRecently(elapsedMs)
        val maxDriftAdapt = if (feetPlanted) 0.35f else 0.14f
        if (!airborneAfterTrigger && !ducking && abs(upVel) < 0.40f && abs(liftAboveBase) < maxDriftAdapt) {
            val baseAlpha = (dt / 1800f).coerceIn(0f, 0.05f)
            baselineY = baseY + (hipCenter.y - baseY) * baseAlpha
            baselineShoulderY += (shoulderY - baselineShoulderY) * baseAlpha
            val torsoAlpha = (dt / 1500f).coerceIn(0f, 0.08f)
            torsoHeight += (poseTorso - torsoHeight) * torsoAlpha
        }

        // 3. Exact TrailDashLogic step + lean steering (torso-normalized with hysteresis)
        val hipShift = (hipCenter.x - startX) / torsoHeight.coerceAtLeast(1f)
        val step = hipShift * 0.60f
        val tilt = pose.lean * 0.68f
        val shift = if (abs(step) >= abs(tilt)) step else tilt
        val enter = stepFraction * 0.60f
        val release = enter * 0.68f
        lane = when (lane) {
            TrailLane.LEFT -> if (shift > -release) TrailLane.CENTER else TrailLane.LEFT
            TrailLane.RIGHT -> if (shift < release) TrailLane.CENTER else TrailLane.RIGHT
            TrailLane.CENTER -> when {
                shift <= -enter -> TrailLane.LEFT
                shift >= enter -> TrailLane.RIGHT
                else -> TrailLane.CENTER
            }
        }
        val movingLeft = lane == TrailLane.LEFT
        val movingRight = lane == TrailLane.RIGHT

        // 4. Spin Dash auto-charge when ducking stationary; roll when ducking while moving
        if (ducking) {
            crouchDurationMs += dt
        } else {
            crouchDurationMs = 0L
            spinDashCycleMs = 0L
        }
        val spinDashCharging = ducking && !movingLeft && !movingRight && crouchDurationMs >= SPINDASH_DELAY_MS
        var spinDashTapB = false
        if (spinDashCharging) {
            val cyclePos = spinDashCycleMs % SPINDASH_PERIOD_MS
            spinDashTapB = cyclePos < SPINDASH_TAP_ON_MS
            spinDashCycleMs += dt
        } else {
            spinDashCycleMs = 0L
        }

        // 5. Either hand held high above shoulders for ~1.5s while standing (not jumping/ducking) -> START
        val requiredHoldMs = startHoldMs.coerceAtLeast(1_000L)
        val handThreshold = pose.shoulderCenter.y - pose.torsoHeight * 0.32f
        val anyHandUp = (pose.left.hand != null && pose.left.hand.y < handThreshold) ||
            (pose.right.hand != null && pose.right.hand.y < handThreshold)
        if (anyHandUp && !ducking && !airborneAfterTrigger && startCooldownMs <= 0L) {
            handUpMs += dt
            if (handUpMs >= requiredHoldMs) {
                startPulseMs = START_PULSE_MS
                startCooldownMs = START_COOLDOWN_MS
                handUpMs = 0L
            }
        } else {
            handUpMs = 0L
        }
        val startPulsing = externalStartPulseMs > 0L || startPulseMs > 0L
        val startHoldProgress = if (startPulsing) 1f else (handUpMs.toFloat() / requiredHoldMs.toFloat()).coerceIn(0f, 1f)

        var mask = 0
        if (movingLeft) mask = mask or GenesisButtons.LEFT
        if (movingRight) mask = mask or GenesisButtons.RIGHT
        if (ducking) mask = mask or GenesisButtons.DOWN
        if (airborneAfterTrigger || spinDashTapB) mask = mask or GenesisButtons.B
        if (startPulsing) mask = mask or GenesisButtons.START

        return RetroSonicInputState(
            buttonMask = mask,
            movingLeft = movingLeft,
            movingRight = movingRight,
            jumping = airborneAfterTrigger,
            crouching = ducking,
            spinDashCharging = spinDashCharging,
            startPulsing = startPulsing,
            startHoldProgress = startHoldProgress,
            playerNormX = (hipCenter.x / GameSpace.WIDTH).coerceIn(0f, 1f),
            centerNormX = (startX / GameSpace.WIDTH).coerceIn(0f, 1f),
            calibrated = calibrated,
        )
    }

    companion object {
        const val JUMP_HOLD_MS = 380L
        const val SPINDASH_DELAY_MS = 120L
        const val SPINDASH_PERIOD_MS = 180L
        const val SPINDASH_TAP_ON_MS = 70L
        const val START_HOLD_MS = 1_500L
        const val START_PULSE_MS = 180L
        const val START_COOLDOWN_MS = 2_500L
        private const val FOOT_LIFT_FRACTION = 0.06f
        private const val FOOT_CONFIRM_MS = 240L
        private const val NO_TAKEOFF = Long.MIN_VALUE
    }
}
