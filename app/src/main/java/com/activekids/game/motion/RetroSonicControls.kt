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
 * - Jump -> B (Up for Ultimate Mortal Kombat 3), on push-off or foot lift ([SegaJumpDetector]).
 * - In a fight, [KombatControls] maps punches to A and kicks to C.
 * - Sit down (`AppSettings.segaSitDepthPercent`) -> D-Pad DOWN (rolls while moving; auto-pulses B when stationary to charge Spin Dash)
 * - Raise either hand high (same check as [TrailDashLogic]) -> START button
 */
internal class RetroSonicControls(private val defaults: AppSettings = AppSettings()) {
    private var elapsedMs = 0L
    private var calibrated = false
    private var startX = GameSpace.WIDTH * 0.5f
    private var startLean = 0f
    private val motion = BodyMotion()
    private val jump = SegaJumpDetector()
    private val combat = KombatControls()
    private val picker = KombatPicker()
    private var onGrid = false

    fun strike(action: KombatStrike) = combat.tap(action)
    val kickHeight get() = combat.kickHeight

    private var jumpStartedAtMs = -JUMP_HOLD_MS
    private var jumpButtonHeld = false
    private var jumpHeldDurationMs = 0L
    private var lane = TrailLane.CENTER
    private var lastDirection = 0
    private var pulsePhase = 0f
    private var ducking = false

    private var crouchDurationMs = 0L
    private var spinDashCycleMs = 0L

    private var waitForLoweredHand = true
    private var handUpMs = 0L
    private var startPulseMs = 0L
    private var startCooldownMs = 0L
    private var externalStartPulseMs = 0L

    fun reset() {
        elapsedMs = 0L
        calibrated = false
        startX = GameSpace.WIDTH * 0.5f
        startLean = 0f
        motion.reset()
        jump.reset()
        combat.reset()
        picker.reset()
        onGrid = false
        jumpStartedAtMs = -JUMP_HOLD_MS
        jumpButtonHeld = false
        jumpHeldDurationMs = 0L
        lane = TrailLane.CENTER
        lastDirection = 0
        pulsePhase = 0f
        ducking = false
        crouchDurationMs = 0L
        spinDashCycleMs = 0L
        waitForLoweredHand = true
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
        kombat: Boolean = false,
        choosingFighter: Boolean = false,
    ): RetroSonicInputState {
        val dt = dtMs.coerceIn(0L, 120L)
        elapsedMs += dt
        if (externalStartPulseMs > 0L) externalStartPulseMs = (externalStartPulseMs - dt).coerceAtLeast(0L)
        if (startPulseMs > 0L) startPulseMs = (startPulseMs - dt).coerceAtLeast(0L)
        if (startCooldownMs > 0L) startCooldownMs = (startCooldownMs - dt).coerceAtLeast(0L)

        val grid = kombat && choosingFighter
        if (grid != onGrid) {
            picker.reset()
            combat.reset()
            onGrid = grid
        }
        if (pose == null) {
            combat.reset()
            picker.reset()
            lane = TrailLane.CENTER
            lastDirection = 0
            pulsePhase = 0f
            jumpButtonHeld = false
            jumpHeldDurationMs = 0L
            ducking = false
            crouchDurationMs = 0L
            spinDashCycleMs = 0L
            waitForLoweredHand = true
            handUpMs = 0L
            motion.clearMotion()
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
        // A fighter can start from guard. Require a hand above the entire punching range for START.
        val guard = if (kombat) pose.torsoHeight *
            (settings.mechanics.segaPunchBandPercent + settings.mechanics.segaPunchTravelPercent) / 100f else 0f
        val reachingUp = (pose.left.hand != null && pose.left.hand.y < pose.left.shoulder.y - guard) ||
            (pose.right.hand != null && pose.right.hand.y < pose.right.shoulder.y - guard)

        if (!calibrated) {
            startX = hipCenter.x
            startLean = pose.lean
            // Reaching up to start can move the whole body. Settle on the first relaxed pose.
            calibrated = !reachingUp
        }

        motion.update(dt, pose, settings.bodyMotionTuning, airborne = jumpButtonHeld || jump.airborne)
        val takeoff = jump.takeoff(
            elapsedMs, pose, pose.torsoHeight.coerceAtLeast(60f),
            aboveStanding = motion.aboveStanding(pose),
            buttonHeld = jumpButtonHeld, gettingUp = motion.gettingUp, pushingOff = motion.takeoff,
            settling = motion.settling, settings = settings,
        )
        if (takeoff) {
            jumpStartedAtMs = elapsedMs
            jumpButtonHeld = true
            jumpHeldDurationMs = 0L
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

        ducking = motion.sitting && !jumpDuckGuard

        // Only steps steer on the ground. Keep the centre fixed at the relaxed starting stance,
        // so balancing with the shoulders cannot start a run or reverse a deliberate step.
        val stepDistance = (if (ducking) settings.runnerStepPercent else settings.segaStepPercent) / 100f
        val stance = (hipCenter.x - startX) / (motion.torso * stepDistance)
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
        // Small sway during initial calibration must not bias one direction on the fighter grid.
        val neutralLean = settings.mechanics.segaSelectLeanPercent * settings.segaCenterReturnPercent / 10_000f
        val gridTilt = if (abs(startLean) <= neutralLean) pose.lean else tilt
        val pick = if (grid && !ducking && !airborneAfterTrigger && calibrated && pose.measuredTorso)
            picker.update(gridTilt, stance, pose.captureMs ?: elapsedMs, settings) else 0
        val movingLeft = if (grid) pick == GenesisButtons.LEFT else lane == TrailLane.LEFT || (nudging && tilt < 0f)
        val movingRight = if (grid) pick == GenesisButtons.RIGHT else lane == TrailLane.RIGHT || (nudging && tilt > 0f)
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
        val spinDashCharging = autoSpinDash && !kombat &&
            ducking &&
            moveIntensity < SPINDASH_MAX_MOVE_INTENSITY &&
            crouchDurationMs >= settings.segaSpinDashDelayMs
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
        val anyHandUp = if (kombat) reachingUp else (pose.left.hand != null && pose.left.hand.y < handThreshold) ||
            (pose.right.hand != null && pose.right.hand.y < handThreshold)
        // A hand still raised after joining or resuming must not immediately pause the console.
        if (!anyHandUp && (pose.left.hand != null || pose.right.hand != null)) waitForLoweredHand = false
        if (anyHandUp && !waitForLoweredHand && !ducking && !airborneAfterTrigger && startCooldownMs <= 0L) {
            handUpMs += dt
            if (handUpMs >= requiredHoldMs) {
                waitForLoweredHand = true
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
        if (kombat) {
            if (airborneAfterTrigger) mask = mask or GenesisButtons.UP
            mask = mask or combat.update(elapsedMs, pose, settings.mechanics, takeoff,
                starting = !calibrated || startPulsing, selecting = grid)
        } else if (airborneAfterTrigger || spinDashTapB) mask = mask or GenesisButtons.B
        if (startPulsing) mask = mask or GenesisButtons.START

        return RetroSonicInputState(
            buttonMask = mask,
            directionDuty = if (grid) 1f else duty,
            nudging = nudging,
            movingLeft = movingLeft,
            movingRight = movingRight,
            moveIntensity = if (grid && pick != 0) 1f else moveIntensity,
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
        val mask = combat.buttonsForFrame(input.buttonMask)
        if (onGrid) return picker.consume(mask)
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
        const val SPINDASH_PERIOD_MS = 180L
        const val SPINDASH_TAP_ON_MS = 70L
        const val START_HOLD_MS = 1_500L
        const val START_PULSE_MS = 180L
        const val START_COOLDOWN_MS = 2_500L
        private const val SPINDASH_MAX_MOVE_INTENSITY = 0.65f
        private const val LANDING_DUCK_GUARD_MS = 220L
        private const val AIR_CONTROL_TAIL_MS = 340L
        private const val MIN_AIR_CONTROL_MS = 420L
        private const val MAX_AIR_CONTROL_MS = 720L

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
