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
    PUNCH(GenesisButtons.A), KICK(GenesisButtons.C)
}

/** Uses camera observations to recognize gestures and console frames to time each press. */
internal class KombatControls {
    private val left = Fist()
    private val right = Fist()
    private var kick: StreetKick? = null
    private var tuning: GameMechanics? = null
    private var lastCapture: Long? = null
    private var lastStrike: Long? = null
    private var manual: KombatStrike? = null
    private var button = 0
    private var framesLeft = 0

    fun reset() {
        left.reset()
        right.reset()
        kick?.reset()
        lastCapture = null
        lastStrike = null
        manual = null
        button = 0
        framesLeft = 0
    }

    fun tap(strike: KombatStrike) {
        manual = strike
    }

    fun update(now: Long, pose: MotionPose, rules: GameMechanics, takeoff: Boolean, starting: Boolean): Int {
        if (rules != tuning) {
            kick = StreetKick(rules.segaKickLiftPercent / 100f, rules.segaKickConfirmMs.toLong(), rules.segaStrikeWindowMs.toLong())
            tuning = rules
        }
        val at = pose.captureMs ?: now
        val last = lastCapture
        val requested = manual
        manual = null
        if (starting || !pose.measuredHip || pose.torsoHeight <= 0f) {
            reset()
            return 0
        }
        var strike = requested
        if (at != last) {
            if (last != null && (at < last || at - last > rules.segaStrikeWindowMs)) reset()
            lastCapture = at
            val frame = pose.takeoffSample ?: pose
            val a = left.advance(at, frame.left, frame.torsoHeight, rules)
            val b = right.advance(at, frame.right, frame.torsoHeight, rules)
            val foot = kick?.update(at, frame)
            // Consume a wind-up on takeoff, but never interpret the takeoff itself as an attack.
            if (!takeoff && strike == null) {
                strike = when {
                    foot != null -> KombatStrike.KICK
                    kick?.raisedFoot != null -> null // The balancing arm can extend before the foot is confirmed.
                    a || b -> KombatStrike.PUNCH
                    else -> null
                }
            }
        }
        if (strike != null && framesLeft == 0 &&
            (requested != null || lastStrike?.let { now - it >= rules.segaStrikeGapMs } != false)) {
            lastStrike = now
            button = strike.mask
            framesLeft = rules.segaStrikeFrames
        }
        return if (framesLeft > 0) button else 0
    }

    /** A frame without a new camera result can still be one of the frames of a tap. */
    fun buttonsForFrame(mask: Int): Int {
        val attacks = GenesisButtons.A or GenesisButtons.C
        if (mask and attacks == 0) return mask
        if (framesLeft == 0) return mask and attacks.inv()
        framesLeft--
        return mask
    }

    /** Look for an outward swing relative to the shoulder, or the elbow rising behind a front jab.
     * Each arm must fold again before it can strike. A lateral step moves shoulder and wrist together.
     */
    private class Fist {
        private data class Sample(val time: Long, val reach: Float, val height: Float, val elbow: Float?)
        private val recent = ArrayDeque<Sample>()
        private var extended = false

        fun reset() {
            recent.clear()
            extended = false
        }

        fun advance(time: Long, arm: Arm, torso: Float, rules: GameMechanics): Boolean {
            val hand = arm.hand
            if (hand == null) {
                reset()
                return false
            }
            val height = (hand.y - arm.shoulder.y) / torso
            val reach = abs(hand.x - arm.shoulder.x) / torso
            val elbow = arm.elbow?.let { (it.y - arm.shoulder.y) / torso }
            val band = rules.segaPunchBandPercent / 100f
            val travel = rules.segaPunchTravelPercent / 100f
            val full = rules.segaPunchReachPercent / 100f
            if (height < -(band + travel)) {
                reset()
                return false
            }
            while (recent.isNotEmpty() && time - recent.first().time > rules.segaStrikeWindowMs) recent.removeFirst()
            if (extended && (height > band || (reach < full && (elbow == null || elbow > travel)))) {
                extended = false
                recent.clear()
            }
            // Confirm an isolated wrist jump against the elbow or a second, distinct camera sample.
            val supported = (elbow != null && abs(elbow) <= band) ||
                recent.lastOrNull()?.let { it.reach >= full && abs(it.height) <= band } == true
            val hit = !extended && abs(height) <= band && recent.any { before ->
                val cross = supported && reach >= full && reach - before.reach >= travel
                val jab = elbow != null && before.elbow != null && before.height <= band &&
                    before.elbow - elbow >= travel && abs(elbow) <= band && abs(elbow - height) <= band &&
                    abs(hand.x - arm.elbow.x) / torso <= full
                cross || jab
            }
            if (hit) {
                recent.clear()
                extended = true
            } else if (!extended) recent.addLast(Sample(time, reach, height, elbow))
            return hit
        }
    }
}
