package com.activekids.game.motion

import com.activekids.settings.GameMechanics
import kotlin.math.abs

/** The overseas cartridge header is also used for ROMs imported from a ZIP with an arbitrary name. */
internal val GenesisRomInfo.isKombat: Boolean
    get() = !isPractice && fileName.substringAfterLast('.').lowercase() in combatFormats &&
        kombatTitle.containsMatchIn("$title $fileName".replace('_', ' '))

private val combatFormats = setOf("md", "bin", "gen", "smd")
private val kombatTitle = Regex("""\b(?:ultimate\s+mortal\s+kombat\s*3|umk3)\b""", RegexOption.IGNORE_CASE)

internal enum class KombatStrike(val mask: Int) {
    PUNCH(GenesisButtons.A), KICK(GenesisButtons.C), UPPERCUT(GenesisButtons.X)
}

/** Recognize movement on new camera samples only. A separate console clock delivers complete presses. */
internal class KombatControls {
    private val left = Fist()
    private val right = Fist()
    private val kick = Kick()
    val kickHeight get() = kick.height
    private var lastCapture: Long? = null
    private var lastStrike: Long? = null
    private var manual: KombatStrike? = null
    private var queued: KombatStrike? = null
    private var queuedAt = 0L
    private var button = 0
    private var framesLeft = 0
    private var crouchFrames = 0
    private var release = false

    fun reset() {
        left.reset()
        right.reset()
        kick.reset()
        lastCapture = null
        lastStrike = null
        manual = null
        queued = null
        button = 0
        framesLeft = 0
        crouchFrames = 0
        release = false
    }

    fun tap(strike: KombatStrike) {
        manual = strike
    }

    fun update(now: Long, pose: MotionPose, rules: GameMechanics, takeoff: Boolean, starting: Boolean,
               selecting: Boolean): Int {
        if (starting || !pose.measuredHip || pose.torsoHeight <= 0f) {
            reset()
            return 0
        }
        val at = pose.captureMs ?: now
        val last = lastCapture
        val requested = manual
        manual = null
        var strike = requested
        if (at != last) {
            if (last != null && (at < last || at - last > rules.segaStrikeWindowMs)) reset()
            lastCapture = at
            val frame = pose.takeoffSample ?: pose
            val a = left.advance(at, frame.left, frame.torsoHeight, rules)
            val b = right.advance(at, frame.right, frame.torsoHeight, rules)
            val foot = kick.advance(at, frame, rules)
            if (!takeoff && strike == null) {
                strike = when {
                    foot -> KombatStrike.KICK
                    kick.confirming -> null
                    a == KombatStrike.UPPERCUT || b == KombatStrike.UPPERCUT -> KombatStrike.UPPERCUT
                    else -> a ?: b
                }
            }
        }
        // Keep one follow-up, with a real button-up frame between successive strikes.
        if (strike != null) {
            queued = if (selecting && strike == KombatStrike.UPPERCUT) KombatStrike.PUNCH else strike
            queuedAt = now
        }
        if (now - queuedAt > rules.segaStrikeWindowMs) queued = null
        val next = queued
        val ready = requested != null || lastStrike?.let { now - it >= rules.segaStrikeGapMs } != false
        if (next != null && framesLeft == 0 && !release && ready) {
            lastStrike = now
            button = next.mask
            framesLeft = rules.segaStrikeFrames
            crouchFrames = if (next == KombatStrike.UPPERCUT) rules.segaUppercutFrames else 0
            queued = null
        }
        return if (framesLeft > 0) button else 0
    }

    /** The six-button cartridge needs Down before X. Suppress steering during the short sequence. */
    fun buttonsForFrame(mask: Int): Int {
        val base = mask and (GenesisButtons.A or GenesisButtons.C or GenesisButtons.X).inv()
        if (release || framesLeft == 0) {
            release = false
            return base
        }
        if (crouchFrames > 0) {
            crouchFrames--
            return GenesisButtons.DOWN
        }
        framesLeft--
        release = framesLeft == 0
        return if (button == GenesisButtons.X) GenesisButtons.DOWN or GenesisButtons.X else base or button
    }

    /** Match the wrist to its own shoulder. A brief occlusion must not erase the wind-up. */
    private class Fist {
        private data class Sample(val time: Long, val x: Float, val y: Float, val elbow: Float?)
        private val recent = ArrayDeque<Sample>()
        private var extended = false
        private var peak = 0f
        private var highestElbow: Float? = null

        fun reset() {
            recent.clear()
            extended = false
            peak = 0f
            highestElbow = null
        }

        fun advance(time: Long, arm: Arm, torso: Float, rules: GameMechanics): KombatStrike? {
            while (recent.isNotEmpty() && time - recent.first().time > rules.segaStrikeWindowMs) recent.removeFirst()
            val hand = arm.hand ?: return null
            val y = (hand.y - arm.shoulder.y) / torso
            val x = (hand.x - arm.shoulder.x) / torso
            val reach = abs(x)
            val elbow = arm.elbow?.let { (it.y - arm.shoulder.y) / torso }
            val sensitivity = rules.segaStrikeSensitivityPercent.toFloat()
            val band = rules.segaPunchBandPercent * sensitivity / 10_000f
            val travel = rules.segaPunchTravelPercent / sensitivity
            val full = rules.segaPunchReachPercent / sensitivity
            val rise = rules.segaUppercutRisePercent / 100f
            if (extended) {
                peak = maxOf(peak, reach)
                if (elbow != null) highestElbow = minOf(highestElbow ?: elbow, elbow)
                val folded = reach < full && elbow != null && elbow - checkNotNull(highestElbow) >= travel
                if (y <= band && !folded && peak - reach < travel) return null
                reset()
            }
            val previous = recent.lastOrNull()
            val upper = elbow != null && y <= 0f && y >= -band && reach <= band &&
                elbow - y >= travel && recent.any { before ->
                    before.elbow != null && before.y - y >= rise && before.y >= travel &&
                        before.elbow - elbow >= travel / 2 && abs(x - before.x) < rise
                }
            // A lateral flick needs supporting elbow motion or two distinct extended observations.
            val supported = (elbow != null && abs(elbow) <= band) ||
                (previous != null && abs(previous.x) >= full && abs(previous.y) <= band)
            val punch = !upper && abs(y) <= band && recent.any { before ->
                // A slow reach already outside guard must not turn its last few centimetres into a strike.
                val cross = supported && reach >= full && abs(x - before.x) >= travel &&
                    (abs(before.x) < full || x * before.x < 0 || reach - abs(before.x) >= full)
                val jab = elbow != null && before.elbow != null && abs(before.y) <= band &&
                    before.elbow - elbow >= travel && abs(elbow) <= band && abs(elbow - y) <= band &&
                    abs(hand.x - arm.elbow.x) / torso <= full && abs(before.y - y) < travel
                cross || jab
            }
            if (upper || punch) {
                recent.clear()
                extended = true
                peak = reach
                highestElbow = elbow
                return if (upper) KombatStrike.UPPERCUT else KombatStrike.PUNCH
            }
            if (y < -band) recent.clear() else recent.addLast(Sample(time, x, y, elbow))
            return null
        }
    }

    /** The other leg is the reference for this frame, so motion toward the camera cancels out.
     * A visible knee and ankle can confirm each other. Either alone needs a second observation.
     */
    private class Kick {
        private var spent = 0
        private var candidate = 0
        private var raisedAt = 0L
        private var grounded = false
        val confirming get() = candidate != 0
        var height: Float? = null
            private set

        fun reset() {
            spent = 0
            height = null
            grounded = false
            candidate = 0
        }

        fun advance(time: Long, pose: MotionPose, rules: GameMechanics): Boolean {
            val l = pose.leftLeg
            val r = pose.rightLeg
            val threshold = pose.torsoHeight * rules.segaKickLiftPercent / rules.segaStrikeSensitivityPercent
            fun difference(a: Point?, b: Point?) = if (a == null || b == null) null else b.y - a.y
            val ankle = difference(l?.ankle ?: l?.foot, r?.ankle ?: r?.foot)
            val knee = difference(l?.knee, r?.knee)
            if (ankle == null && knee == null) {
                height = null
                candidate = 0
                return false
            }
            val feet = ankle ?: 0f
            val knees = knee ?: 0f
            val lift = if (abs(feet) >= abs(knees)) feet else knees
            height = (abs(lift) / threshold).coerceIn(0f, 1f)
            if (abs(lift) < threshold) {
                if (abs(lift) < threshold / 2) {
                    grounded = true
                    spent = 0
                }
                candidate = 0
                return false
            }
            val side = if (lift > 0f) 1 else -1
            if (!grounded || side == spent) return false
            if (candidate != side) {
                candidate = side
                raisedAt = time
            }
            val raised = if (side > 0) l else r
            val extended = raised?.ankle?.let { abs(it.x - raised.hip.x) >= threshold } == true
            val corroborated = extended && feet * side >= threshold && knees * side >= threshold
            if (!corroborated && (time == raisedAt || time - raisedAt < rules.segaKickConfirmMs)) return false
            spent = side
            candidate = 0
            return true
        }
    }
}
