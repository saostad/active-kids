package com.activekids.game.motion

import com.activekids.game.GameSpace
import com.activekids.settings.AppSettings
import kotlin.math.abs

internal data class RetroSonicInputState(
    val buttonMask: Int,
    val movingLeft: Boolean,
    val movingRight: Boolean,
    val moveIntensity: Float = 0f,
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
    private var baselineKneeSpan = Float.NaN
    private var torsoHeight = 200f

    private var prevHipY = Float.NaN
    private var prevShoulderY = Float.NaN
    private var poseDtMs = 0L
    private var crouchTroughY = Float.NaN
    private var crouchTroughMs = -10_000L

    private var jumpStartedAtMs = -JUMP_HOLD_MS
    private var jumpButtonHeld = false
    private var jumpHeldDurationMs = 0L
    private var jumpArmed = true
    private val feet = FootLiftTracker(FOOT_LIFT_FRACTION, FOOT_CONFIRM_MS)
    private var lastBodyTakeoffMs = NO_TAKEOFF
    private var lane = TrailLane.CENTER
    private var movePulseAccum = 0f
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
        baselineKneeSpan = Float.NaN
        torsoHeight = 200f
        prevHipY = Float.NaN
        prevShoulderY = Float.NaN
        poseDtMs = 0L
        crouchTroughY = Float.NaN
        crouchTroughMs = -10_000L
        jumpStartedAtMs = -JUMP_HOLD_MS
        jumpButtonHeld = false
        jumpHeldDurationMs = 0L
        jumpArmed = true
        feet.reset()
        lastBodyTakeoffMs = NO_TAKEOFF
        lane = TrailLane.CENTER
        movePulseAccum = 0f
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
        autoSpinDash: Boolean = true,
    ): RetroSonicInputState {
        val dt = dtMs.coerceIn(0L, 120L)
        elapsedMs += dt
        if (externalStartPulseMs > 0L) externalStartPulseMs = (externalStartPulseMs - dt).coerceAtLeast(0L)
        if (startPulseMs > 0L) startPulseMs = (startPulseMs - dt).coerceAtLeast(0L)
        if (startCooldownMs > 0L) startCooldownMs = (startCooldownMs - dt).coerceAtLeast(0L)

        if (pose == null) {
            lane = TrailLane.CENTER
            movePulseAccum = 0f
            jumpButtonHeld = false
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
                moveIntensity = 0f,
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
            baselineKneeSpan = Float.NaN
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
        val airborne = jumpButtonHeld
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
            jumpButtonHeld = true
            jumpHeldDurationMs = 0L
            jumpArmed = false
            ducking = false
            crouchTroughY = Float.NaN
            lastBodyTakeoffMs = NO_TAKEOFF
            feet.consumeLift()
        } else if ((liftAboveBase < jumpFraction * 0.32f && upVel <= 0.35f) || (jProg >= 0.65f && upVel < -0.25f)) {
            jumpArmed = true
        }

        // Variable jump height: hold B for at least MIN_JUMP_HOLD_MS (crisp short hop), then keep holding
        // up to JUMP_HOLD_MS only while the player stays elevated or rising so small hops stay short.
        if (jumpButtonHeld) {
            val jumpElapsed = elapsedMs - jumpStartedAtMs
            if (jumpElapsed >= JUMP_HOLD_MS) {
                jumpButtonHeld = false
            } else if (jumpElapsed >= MIN_JUMP_HOLD_MS) {
                val stillAscending = upVel > 0.12f
                val stillElevated = liftAboveBase >= jumpFraction * 0.48f ||
                    (feetVisible && feet.liftFraction >= FOOT_LIFT_FRACTION * 0.75f)
                if (!stillAscending && !stillElevated) {
                    jumpButtonHeld = false
                }
            }
            if (jumpButtonHeld) {
                jumpHeldDurationMs = jumpElapsed
            }
        }

        val airborneAfterTrigger = jumpButtonHeld
        val jumpDuckGuard = airborneAfterTrigger || (elapsedMs - jumpStartedAtMs) in 0L until LANDING_DUCK_GUARD_MS

        val hipDrop = (hipCenter.y - baseY) / torso
        val shoulderDrop = (shoulderY - baselineShoulderY) / torso
        val leftKneeSpan = pose.leftLeg?.knee?.let { (it.y - pose.leftLeg.hip.y) / torso }
        val rightKneeSpan = pose.rightLeg?.knee?.let { (it.y - pose.rightLeg.hip.y) / torso }
        val bothKneesVisible = leftKneeSpan != null && rightKneeSpan != null
        // Use maxOf (the straighter leg) so lifting one knee or stepping never triggers a squat.
        val kneeSpan = if (leftKneeSpan != null && rightKneeSpan != null) {
            maxOf(leftKneeSpan, rightKneeSpan)
        } else {
            Float.NaN
        }
        if (bothKneesVisible && !baselineKneeSpan.isFinite() && !airborneAfterTrigger &&
            kneeSpan > MIN_STANDING_KNEE_SPAN && hipDrop < 0.08f && shoulderDrop < 0.08f
        ) {
            baselineKneeSpan = kneeSpan
        }
        val kneeCompression = if (bothKneesVisible && baselineKneeSpan.isFinite() && baselineKneeSpan > MIN_STANDING_KNEE_SPAN) {
            ((baselineKneeSpan - kneeSpan) / baselineKneeSpan).coerceIn(-0.5f, 1.5f)
        } else {
            0f
        }

        // 2. Multi-signal squat / duck detection with hysteresis:
        //    - Hip drop catches classic upright squats.
        //    - Shoulder drop (+ small hip drop) catches forward-leaning squats & ducks where hips push back.
        //    - Two-knee compression catches perspective-foreshortened squats even when camera angle limits hip Y drop.
        val wasDucking = ducking
        val squatPosture = if (wasDucking) {
            hipDrop >= SQUAT_HIP_EXIT ||
                (shoulderDrop >= SQUAT_SHOULDER_COMBO_EXIT && hipDrop >= 0.03f) ||
                (shoulderDrop >= SQUAT_SHOULDER_SOLO_EXIT && hipDrop >= 0f) ||
                (bothKneesVisible && kneeCompression >= SQUAT_KNEE_EXIT && maxOf(hipDrop, shoulderDrop) >= 0.05f)
        } else {
            hipDrop >= SQUAT_HIP_ENTER ||
                (shoulderDrop >= SQUAT_SHOULDER_COMBO_ENTER && hipDrop >= 0.06f) ||
                (shoulderDrop >= SQUAT_SHOULDER_SOLO_ENTER && hipDrop >= 0.02f) ||
                (bothKneesVisible && kneeCompression >= SQUAT_KNEE_ENTER && maxOf(hipDrop, shoulderDrop) >= 0.08f)
        }
        val maxDuckUpVel = if (wasDucking) SQUAT_EXIT_UP_VEL else SQUAT_ENTER_UP_VEL
        ducking = squatPosture && upVel < maxDuckUpVel && !jumpDuckGuard

        // Smooth standing baseline & torso adaptation when standing upright.
        // Adapt upward freely when feet are planted (standing taller / stepping back),
        // but freeze downward adaptation as soon as hips/shoulders lower or knees bend
        // so slow or partial squats are never swallowed by baseline drift.
        val feetPlanted = feetVisible && !feet.liftedRecently(elapsedMs)
        val maxUpwardDriftAdapt = if (feetPlanted) 0.35f else 0.14f
        val kneesStraight = !bothKneesVisible || kneeCompression < 0.08f
        val uprightLowered = hipDrop < 0.06f && shoulderDrop < 0.08f && kneesStraight
        val steppedCloserUpright = hipDrop < 0.12f && shoulderDrop < 0.05f && kneesStraight && poseTorso >= torsoHeight * 0.96f
        val canAdaptStanding = !airborneAfterTrigger && !ducking && abs(upVel) < 0.40f && (
            (liftAboveBase >= 0f && liftAboveBase < maxUpwardDriftAdapt && shoulderDrop < 0.08f) ||
                uprightLowered ||
                steppedCloserUpright
            )
        if (canAdaptStanding) {
            val baseAlpha = if (hipDrop > 0f) {
                (dt / 4000f).coerceIn(0f, 0.025f)
            } else {
                (dt / 1800f).coerceIn(0f, 0.05f)
            }
            baselineY = baseY + (hipCenter.y - baseY) * baseAlpha
            baselineShoulderY += (shoulderY - baselineShoulderY) * baseAlpha
            val torsoAlpha = (dt / 1500f).coerceIn(0f, 0.08f)
            torsoHeight += (poseTorso - torsoHeight) * torsoAlpha
            if (bothKneesVisible && kneeSpan > MIN_STANDING_KNEE_SPAN) {
                val kneeAlpha = if (baselineKneeSpan.isFinite() && kneeSpan > baselineKneeSpan) {
                    (dt / 1500f).coerceIn(0f, 0.08f)
                } else {
                    (dt / 2400f).coerceIn(0f, 0.04f)
                }
                baselineKneeSpan = if (baselineKneeSpan.isFinite()) {
                    baselineKneeSpan + (kneeSpan - baselineKneeSpan) * kneeAlpha
                } else {
                    kneeSpan
                }
            }
        }

        // 3. Proportional step + lean steering:
        //    - Small lean/step enters a precision walk / air-nudge zone (pulsed D-pad duty cycle)
        //      so players can jump accurately onto nearby monitors and ledges.
        //    - Full step/lean past `fullRun` holds LEFT/RIGHT 100% solid for full Sonic speed.
        val hipShift = (hipCenter.x - startX) / torsoHeight.coerceAtLeast(1f)
        val step = hipShift * 0.60f
        // Ignore sideways torso lean while squatting so body wobble during a squat doesn't trigger LEFT/RIGHT.
        val tilt = if (ducking) 0f else pose.lean * 0.68f
        val shift = if (abs(step) >= abs(tilt)) step else tilt
        val fullRun = stepFraction * 0.60f
        val nudgeEnter = fullRun * NUDGE_ENTER_RATIO
        val nudgeRelease = nudgeEnter * 0.68f
        val prevLane = lane
        lane = when (lane) {
            TrailLane.LEFT -> if (shift > -nudgeRelease) TrailLane.CENTER else TrailLane.LEFT
            TrailLane.RIGHT -> if (shift < nudgeRelease) TrailLane.CENTER else TrailLane.RIGHT
            TrailLane.CENTER -> when {
                shift <= -nudgeEnter -> TrailLane.LEFT
                shift >= nudgeEnter -> TrailLane.RIGHT
                else -> TrailLane.CENTER
            }
        }
        val movingLeft = lane == TrailLane.LEFT
        val movingRight = lane == TrailLane.RIGHT

        val moveIntensity = if (lane == TrailLane.CENTER) {
            0f
        } else {
            val mag = abs(shift)
            if (mag >= fullRun) {
                1f
            } else {
                val frac = ((mag - nudgeRelease) / (fullRun - nudgeRelease).coerceAtLeast(0.01f)).coerceIn(0f, 1f)
                (0.15f + frac * 0.84f).coerceIn(0.15f, 0.99f)
            }
        }

        // Convert moveIntensity into a smooth D-pad pulse duty cycle.
        // In the air Sonic has 2x acceleration and zero air friction, so use a gentler duty curve
        // during a jump arc than on the ground (where ground friction equals acceleration).
        val airWindowMs = (jumpHeldDurationMs + AIR_CONTROL_TAIL_MS).coerceIn(MIN_AIR_CONTROL_MS, MAX_AIR_CONTROL_MS)
        val inJumpArc = airborneAfterTrigger || (elapsedMs - jumpStartedAtMs) in 0L until airWindowMs
        val duty = when {
            lane == TrailLane.CENTER -> 0f
            moveIntensity >= 0.99f -> 1f
            inJumpArc -> {
                val t = ((moveIntensity - 0.15f) / 0.84f).coerceIn(0f, 1f)
                AIR_MIN_DUTY + t * (AIR_MAX_NUDGE_DUTY - AIR_MIN_DUTY)
            }
            else -> {
                val t = ((moveIntensity - 0.15f) / 0.84f).coerceIn(0f, 1f)
                GROUND_MIN_DUTY + t * (GROUND_MAX_NUDGE_DUTY - GROUND_MIN_DUTY)
            }
        }

        val dpadPulseOn = when {
            lane == TrailLane.CENTER -> {
                movePulseAccum = 0f
                false
            }
            duty >= 0.99f -> {
                movePulseAccum = 1f
                true
            }
            else -> {
                if (lane != prevLane) {
                    // Instant response on the first frame entering a direction.
                    movePulseAccum = 1f
                } else {
                    movePulseAccum += duty * (dt / FRAME_MS_60HZ)
                }
                if (movePulseAccum >= 1f) {
                    movePulseAccum = (movePulseAccum - 1f).coerceIn(0f, 0.99f)
                    true
                } else {
                    false
                }
            }
        }

        // 4. Spin Dash auto-charge when ducking stationary (or lightly off-center) in ROMs that support it;
        //    roll cleanly without B pulses when running or in games without Spin Dash (e.g. Sonic 1, Aladdin).
        if (ducking) {
            crouchDurationMs += dt
        } else {
            crouchDurationMs = 0L
            spinDashCycleMs = 0L
        }
        val spinDashCharging = autoSpinDash &&
            ducking &&
            moveIntensity < SPINDASH_MAX_MOVE_INTENSITY &&
            crouchDurationMs >= SPINDASH_DELAY_MS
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
        // Suppress LEFT/RIGHT while squatting: Sonic 1/2/3 ignore DOWN for both rolling and crouching
        // whenever LEFT or RIGHT is held simultaneously on the D-pad.
        if (!ducking) {
            if (movingLeft && dpadPulseOn) mask = mask or GenesisButtons.LEFT
            if (movingRight && dpadPulseOn) mask = mask or GenesisButtons.RIGHT
        }
        if (ducking) mask = mask or GenesisButtons.DOWN
        if (airborneAfterTrigger || spinDashTapB) mask = mask or GenesisButtons.B
        if (startPulsing) mask = mask or GenesisButtons.START

        return RetroSonicInputState(
            buttonMask = mask,
            movingLeft = movingLeft,
            movingRight = movingRight,
            moveIntensity = moveIntensity,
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
        const val MIN_JUMP_HOLD_MS = 70L
        const val SPINDASH_DELAY_MS = 120L
        const val SPINDASH_PERIOD_MS = 180L
        const val SPINDASH_TAP_ON_MS = 70L
        const val START_HOLD_MS = 1_500L
        const val START_PULSE_MS = 180L
        const val START_COOLDOWN_MS = 2_500L
        private const val SQUAT_HIP_ENTER = 0.14f
        private const val SQUAT_HIP_EXIT = 0.09f
        private const val SQUAT_SHOULDER_COMBO_ENTER = 0.20f
        private const val SQUAT_SHOULDER_COMBO_EXIT = 0.14f
        private const val SQUAT_SHOULDER_SOLO_ENTER = 0.26f
        private const val SQUAT_SHOULDER_SOLO_EXIT = 0.19f
        private const val SQUAT_KNEE_ENTER = 0.24f
        private const val SQUAT_KNEE_EXIT = 0.15f
        private const val SQUAT_ENTER_UP_VEL = 0.70f
        private const val SQUAT_EXIT_UP_VEL = 1.35f
        private const val MIN_STANDING_KNEE_SPAN = 0.25f
        private const val SPINDASH_MAX_MOVE_INTENSITY = 0.65f
        private const val LANDING_DUCK_GUARD_MS = 220L
        private const val AIR_CONTROL_TAIL_MS = 340L
        private const val MIN_AIR_CONTROL_MS = 420L
        private const val MAX_AIR_CONTROL_MS = 720L
        private const val NUDGE_ENTER_RATIO = 0.48f
        private const val GROUND_MIN_DUTY = 0.58f
        private const val GROUND_MAX_NUDGE_DUTY = 0.92f
        private const val AIR_MIN_DUTY = 0.22f
        private const val AIR_MAX_NUDGE_DUTY = 0.82f
        private const val FRAME_MS_60HZ = 16.667f
        private const val FOOT_LIFT_FRACTION = 0.06f
        private const val FOOT_CONFIRM_MS = 240L
        private const val NO_TAKEOFF = Long.MIN_VALUE

        /**
         * Returns true for Sega Sonic titles that have the DOWN + B Spin Dash move.
         * Sonic 1 (Genesis/SMS/GG), Sonic 2 (8-bit GG/SMS), and non-Sonic games do not have
         * Spin Dash — pulsing B while holding DOWN in those games causes an unwanted jump/attack.
         */
        internal fun supportsSpinDash(rom: GenesisRomInfo?): Boolean {
            if (rom == null) return false
            val norm = "${rom.title} ${rom.fileName}"
                .lowercase()
                .replace(Regex("[^a-z0-9]+"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (!norm.contains("sonic") && !norm.contains("knuckles")) return false
            if (norm.contains("spinball") || norm.contains("mean bean")) return false
            if (norm.contains("spindash") || norm.contains("spin dash")) return true
            val ext = rom.fileName.substringAfterLast('.', "").lowercase()
            val is8Bit = ext == "gg" || ext == "sms" || ext == "sg" ||
                norm.contains("game gear") || norm.endsWith(" gg") || norm.contains(" gg ") ||
                norm.contains("master system") || norm.endsWith(" sms") || norm.contains(" sms ")
            return when {
                norm.contains("knuckles") -> true
                norm.contains(" 3") || norm.contains("iii") -> true
                norm.contains("chaos") || norm.contains("triple trouble") || norm.contains("blast") -> true
                norm.contains("sonic cd") -> true
                !is8Bit && (norm.contains(" 2") || norm.contains("ii")) -> true
                else -> false
            }
        }
    }
}
