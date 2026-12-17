package com.activekids.game.motion

import com.activekids.game.GameSpace
import com.activekids.settings.AppSettings
import kotlin.math.abs

internal data class RetroSonicInputState(
    /** Requested buttons. [RetroSonicControls.buttonsForFrame] applies the pulse on a console frame. */
    val buttonMask: Int,
    val directionDuty: Float = 0f,
    val nudging: Boolean = false,
    val movingLeft: Boolean,
    val movingRight: Boolean,
    val moveIntensity: Float = 0f,
    val jumping: Boolean,
    val crouching: Boolean,
    val spinDashCharging: Boolean,
    val startPulsing: Boolean,
    val startHoldProgress: Float = 0f,
    val stance: Float = 0f,
    val centerRadius: Float = 0f,
    val calibrated: Boolean,
)

/**
 * Translates full-body camera poses into Sega Genesis 3-button inputs:
 * - Step left / right to walk or run. Lean during a jump for a small correction from the centre.
 * - Jump (recent torso and foot lift) -> B button (`AppSettings.segaJumpRisePercent`)
 * - Sit on the floor (or squat when selected) -> D-Pad DOWN (rolls while moving; auto-pulses B when stationary to charge Spin Dash)
 * - Raise either hand high (same check as [TrailDashLogic]) -> START button
 */
internal class RetroSonicControls(private val defaults: AppSettings = AppSettings()) {
    private var elapsedMs = 0L
    private var calibrated = false
    private var startX = GameSpace.WIDTH * 0.5f
    private var startLean = 0f
    private var baselineY = 0f
    private var baselineShoulderY = 0f
    private var baselineKneeSpan = Float.NaN
    private var torsoHeight = 200f

    private var prevHipY = Float.NaN
    private var prevShoulderY = Float.NaN
    private var poseDtMs = 0L
    private val jump = SegaJumpDetector()

    private var jumpStartedAtMs = -JUMP_HOLD_MS
    private var jumpButtonHeld = false
    private var jumpHeldDurationMs = 0L
    private val feet = FootLiftTracker(FOOT_LIFT_FRACTION, FOOT_CONFIRM_MS)
    val sitCalibrated: Boolean get() = calibrated && (feet.standingFloorY.isFinite() || baselineKneeSpan.isFinite())
    private var lane = TrailLane.CENTER
    private var lastDirection = 0
    private var pulsePhase = 0f
    private var ducking = false
    private var sitRiseUntilMs = 0L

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
        startLean = 0f
        baselineY = 0f
        baselineShoulderY = 0f
        baselineKneeSpan = Float.NaN
        torsoHeight = 200f
        prevHipY = Float.NaN
        prevShoulderY = Float.NaN
        poseDtMs = 0L
        jump.reset()
        jumpStartedAtMs = -JUMP_HOLD_MS
        jumpButtonHeld = false
        jumpHeldDurationMs = 0L
        feet.reset()
        lane = TrailLane.CENTER
        lastDirection = 0
        pulsePhase = 0f
        ducking = false
        sitRiseUntilMs = 0L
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
        settings: AppSettings = defaults,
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
            lastDirection = 0
            pulsePhase = 0f
            jumpButtonHeld = false
            jumpHeldDurationMs = 0L
            ducking = false
            sitRiseUntilMs = 0L
            crouchDurationMs = 0L
            spinDashCycleMs = 0L
            handUpMs = 0L
            prevHipY = Float.NaN
            prevShoulderY = Float.NaN
            poseDtMs = 0L
            jump.reset()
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
                calibrated = calibrated,
            )
        }

        val hipCenter = pose.hipCenter
        val shoulderY = pose.shoulderCenter.y
        val poseTorso = pose.torsoHeight.coerceAtLeast(60f)

        val reachingUp = (pose.left.hand != null && pose.left.hand.y < pose.left.shoulder.y) ||
            (pose.right.hand != null && pose.right.hand.y < pose.right.shoulder.y)

        if (!calibrated) {
            startX = hipCenter.x
            startLean = pose.lean
            baselineY = hipCenter.y
            baselineShoulderY = shoulderY
            baselineKneeSpan = Float.NaN
            torsoHeight = poseTorso
            prevHipY = hipCenter.y
            prevShoulderY = shoulderY
            poseDtMs = 0L
            feet.reset()
            // Reaching up to start can raise the whole body. Settle on the first relaxed pose.
            calibrated = !reachingUp
        }

        val torso = torsoHeight.coerceAtLeast(1f)
        // A new sample can have exactly the same coordinates as the previous one.
        // Use camera spacing for velocity so a long standstill doesn't dilute takeoff.
        poseDtMs += dt
        val poseMoved = !prevHipY.isFinite() || !prevShoulderY.isFinite() ||
            abs(hipCenter.y - prevHipY) >= 0.01f || abs(shoulderY - prevShoulderY) >= 0.01f
        val hipUpVel: Float
        val shoulderUpVel: Float
        if (poseMoved && prevHipY.isFinite() && prevShoulderY.isFinite() && poseDtMs > 0L) {
            val dtSec = ((pose.sampleIntervalMs ?: poseDtMs) / 1000f).coerceIn(0.030f, 0.15f)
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

        // 1. Jump from the player's current position. Keep the standing floor for Down separate.
        val baseY = baselineY
        val liftAboveBase = (baseY - hipCenter.y) / torso
        feet.update(
            nowMs = elapsedMs,
            dtMs = dt,
            pose = pose,
            torso = torso,
            standingStill = !jumpButtonHeld && !ducking && !jump.airborne && abs(upVel) < 0.40f && abs(liftAboveBase) < 0.14f,
        )
        val feetVisible = feet.feetVisible(elapsedMs)
        // Uncrossing legs can move both ankles up in the picture. Start the jump history
        // afresh on the first upright frame so the next real hop can fire immediately.
        val aboveStanding = minOf(baseY - hipCenter.y, baselineShoulderY - shoulderY)
        val floorDrop = feet.floorDropFraction * torso
        val gettingUp = settings.segaFloorSit && (ducking || elapsedMs < sitRiseUntilMs)
        // The player may finish standing closer to the camera. Let the guard expire
        // after a takeoff window without upward movement even if the floor is hidden.
        if (!gettingUp || aboveStanding + floorDrop >= -torso * settings.segaJumpRisePercent / 100f) {
            sitRiseUntilMs = 0L
        } else if (ducking || upVel > 0f) {
            sitRiseUntilMs = elapsedMs + settings.segaJumpWindowMs
        }
        val takeoff = jump.takeoff(
            elapsedMs, pose, poseTorso,
            aboveStanding = aboveStanding, floorDrop = floorDrop,
            buttonHeld = jumpButtonHeld, wasDucking = ducking || gettingUp, settings = settings,
        )
        if (takeoff) {
            jumpStartedAtMs = elapsedMs
            jumpButtonHeld = true
            jumpHeldDurationMs = 0L
            ducking = false
            feet.consumeLift()
        }

        // B has to be released between hops for the console to see a new press.
        if (jumpButtonHeld) {
            val jumpElapsed = elapsedMs - jumpStartedAtMs
            if (jumpElapsed >= JUMP_HOLD_MS || (jumpElapsed >= MIN_JUMP_HOLD_MS && !jump.airborne)) {
                jumpButtonHeld = false
            } else {
                jumpHeldDurationMs = jumpElapsed
            }
        }

        val airborneAfterTrigger = jumpButtonHeld
        val jumpDuckGuard = airborneAfterTrigger || (elapsedMs - jumpStartedAtMs) in 0L until LANDING_DUCK_GUARD_MS

        val hipDrop = (hipCenter.y - baseY) / torso
        val shoulderDrop = (shoulderY - baselineShoulderY) / torso
        val leftKnee = pose.leftLeg?.knee
        val rightKnee = pose.rightLeg?.knee
        val leftKneeSpan = leftKnee?.let { (it.y - pose.leftLeg.hip.y) / torso }
        val rightKneeSpan = rightKnee?.let { (it.y - pose.rightLeg.hip.y) / torso }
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

        val wasDucking = ducking
        val torsoDrop = minOf(hipDrop, shoulderDrop)
        val downPosture = if (settings.segaFloorSit) {
            val gap = settings.segaFloorGapPercent / 100f
            // Folded legs can slide towards the camera. Only subtract shared ankle motion
            // as camera movement when the knees cannot independently confirm the sit.
            val folded = bothKneesVisible && kneeSpan <= gap && kneeCompression > 0f
            val seatedDrop = if (folded) torsoDrop else torsoDrop - feet.floorDropFraction
            val floorLimit = feet.standingFloorY - torso * gap
            val seated = when {
                // Crossed legs can obscure both hips. Require actual knees down at the
                // calibrated floor as well as low shoulders, never a projected hip alone.
                !pose.measuredHip -> folded &&
                    minOf(leftKnee.y, rightKnee.y, shoulderY + torso) >= floorLimit
                feet.standingFloorY.isFinite() -> hipCenter.y >= floorLimit && (!bothKneesVisible || kneeSpan <= gap)
                else -> folded
            }
            sitCalibrated && seated && seatedDrop >= settings.segaSitDropPercent / 100f
        } else {
            val bodyDrop = torsoDrop - feet.floorDropFraction
            val minimumDrop = settings.segaSquatMinimumPercent / 100f
            val deepSquat = bodyDrop >= settings.segaSquatDepthPercent / 100f
            val bentKnees = kneeCompression >= settings.segaSquatKneePercent / 100f
            bodyDrop >= minimumDrop && (deepSquat || bentKnees || wasDucking)
        }
        val maxDuckUpVel = if (wasDucking) SQUAT_EXIT_UP_VEL else SQUAT_ENTER_UP_VEL
        // Sitting is a held position. A little upward tracking jitter is not a release.
        ducking = downPosture && (settings.segaFloorSit || upVel < maxDuckUpVel) && !jumpDuckGuard

        // Smooth standing baseline & torso adaptation when standing upright.
        // Adapt upward freely when feet are planted (standing taller / stepping back),
        // but freeze downward adaptation as soon as hips/shoulders lower or knees bend
        // so slow or partial squats are never swallowed by baseline drift.
        val feetPlanted = feetVisible && !feet.liftedRecently(elapsedMs)
        val maxUpwardDriftAdapt = if (feetPlanted) 0.35f else 0.14f
        val kneesStraight = !bothKneesVisible || kneeCompression < 0.08f
        val uprightLowered = hipDrop < 0.06f && shoulderDrop < 0.08f && kneesStraight
        val steppedCloserUpright = hipDrop < 0.12f && shoulderDrop < 0.05f && kneesStraight && poseTorso >= torsoHeight * 0.96f
        val canAdaptStanding = !reachingUp && !airborneAfterTrigger && !ducking && abs(upVel) < 0.40f && (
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

        // Only steps steer on the ground. Keep the centre fixed at the relaxed starting stance,
        // so balancing with the shoulders cannot start a run or reverse a deliberate step.
        val stepDistance = (if (ducking) settings.runnerStepPercent else settings.segaStepPercent) / 100f
        val stance = (hipCenter.x - startX) / (torsoHeight * stepDistance)
        val enter = settings.segaCenterPercent / 100f
        val release = enter * settings.segaCenterReturnPercent / 100f
        lane = when {
            stance <= -enter -> TrailLane.LEFT
            stance >= enter -> TrailLane.RIGHT
            lane == TrailLane.LEFT && stance <= -release -> TrailLane.LEFT
            lane == TrailLane.RIGHT && stance >= release -> TrailLane.RIGHT
            else -> TrailLane.CENTER
        }

        // A lean from centre sends short taps in the air. It never latches the walking direction.
        val airWindowMs = (jumpHeldDurationMs + AIR_CONTROL_TAIL_MS).coerceIn(MIN_AIR_CONTROL_MS, MAX_AIR_CONTROL_MS)
        val inJumpArc = airborneAfterTrigger ||
            (jumpHeldDurationMs > 0L && elapsedMs - jumpStartedAtMs in 0L until airWindowMs)
        val tilt = pose.lean - startLean
        val nudging = inJumpArc && lane == TrailLane.CENTER && !ducking && pose.measuredTorso &&
            abs(tilt) >= settings.segaJumpLeanPercent / 100f
        val movingLeft = lane == TrailLane.LEFT || (nudging && tilt < 0f)
        val movingRight = lane == TrailLane.RIGHT || (nudging && tilt > 0f)
        val nudgeDuty = settings.segaJumpNudgePercent / 100f
        val moveIntensity = when {
            nudging -> nudgeDuty
            lane == TrailLane.CENTER -> 0f
            else -> ((abs(stance) - release) / (1f - release)).coerceIn(0f, 1f)
        }
        // Leave more room for precise taps near centre, reaching a solid press at a full step.
        val minimumDuty = if (inJumpArc) nudgeDuty else settings.segaWalkPercent / 100f
        val duty = when {
            nudging -> nudgeDuty
            lane == TrailLane.CENTER -> 0f
            else -> minimumDuty + (1f - minimumDuty) * moveIntensity * moveIntensity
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
            if (movingLeft) mask = mask or GenesisButtons.LEFT
            if (movingRight) mask = mask or GenesisButtons.RIGHT
        }
        if (ducking) mask = mask or GenesisButtons.DOWN
        if (airborneAfterTrigger || spinDashTapB) mask = mask or GenesisButtons.B
        if (startPulsing) mask = mask or GenesisButtons.START

        return RetroSonicInputState(
            buttonMask = mask,
            directionDuty = duty,
            nudging = nudging,
            movingLeft = movingLeft,
            movingRight = movingRight,
            moveIntensity = moveIntensity,
            jumping = airborneAfterTrigger,
            crouching = ducking,
            spinDashCharging = spinDashCharging,
            startPulsing = startPulsing,
            startHoldProgress = startHoldProgress,
            stance = stance.coerceIn(-1f, 1f),
            centerRadius = if (lane == TrailLane.CENTER) enter else release,
            calibrated = calibrated,
        )
    }

    /** Consume exactly one pulse per emulated frame, even when a display tick runs zero or two. */
    fun buttonsForFrame(input: RetroSonicInputState): Int {
        val mask = input.buttonMask
        val direction = mask and (GenesisButtons.LEFT or GenesisButtons.RIGHT)
        if (direction == 0 || direction != lastDirection || input.directionDuty >= 1f) {
            lastDirection = direction
            pulsePhase = 0f
            return mask
        }
        pulsePhase += input.directionDuty
        if (pulsePhase < 1f) return mask and direction.inv()
        pulsePhase -= 1f
        return mask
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
        private const val SQUAT_ENTER_UP_VEL = 0.70f
        private const val SQUAT_EXIT_UP_VEL = 1.35f
        private const val MIN_STANDING_KNEE_SPAN = 0.25f
        private const val SPINDASH_MAX_MOVE_INTENSITY = 0.65f
        private const val LANDING_DUCK_GUARD_MS = 220L
        private const val AIR_CONTROL_TAIL_MS = 340L
        private const val MIN_AIR_CONTROL_MS = 420L
        private const val MAX_AIR_CONTROL_MS = 720L
        private const val FOOT_LIFT_FRACTION = 0.06f
        private const val FOOT_CONFIRM_MS = 240L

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
