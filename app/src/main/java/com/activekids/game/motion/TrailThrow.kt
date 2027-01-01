package com.activekids.game.motion

import com.activekids.i18n.tr
import com.activekids.audio.SoundFx.Sfx
import kotlin.math.abs

/** What a player can pick up and kick at a friend. Each is dodged with a movement of its own, the same as the obstacle [escape]. */
internal enum class TrailThrow(private val enLabel: String, private val faLabel: String, val accentColor: Int, val mesh: String, val escape: TrailObstacleKind) {
    BALL("BALL", "توپ", 0xFFFF7A3C.toInt(), "throw_ball", TrailObstacleKind.LOG),
    ROCKET("ROCKET", "موشک", 0xFF4ADE80.toInt(), "throw_rocket", TrailObstacleKind.VINE),
    BOMB("BOMB", "بمب", 0xFFF472B6.toInt(), "throw_bomb", TrailObstacleKind.BOULDER);

    val explosive get() = this == BOMB || this == ROCKET
    val label: String get() = tr(enLabel, faLabel)
    val launchSound get() = when (this) {
        BALL -> Sfx.BALL_FLY
        ROCKET -> Sfx.ROCKET_FLY
        BOMB -> Sfx.BOMB_FALL
    }

    fun impactSound(result: TrailAttack.Result) = when (result) {
        TrailAttack.Result.EVADED -> Sfx.TRAIL_PASS
        TrailAttack.Result.SHIELD -> Sfx.TRAIL_GUARD
        TrailAttack.Result.HIT -> when (this) {
            BALL -> Sfx.BALL_HIT
            ROCKET -> Sfx.ROCKET_HIT
            BOMB -> Sfx.TRAIL_BOMB
        }
    }
}

/** Something a friend kicked at the runner. It flies over their head, lands ahead of them and is dodged like an obstacle. */
internal class TrailIncoming(
    val kind: TrailThrow,
    val by: Int,
    /** Where it was kicked: course milliseconds, lanes from the middle and the road. */
    val fromCourseMs: Double,
    val fromSide: Float,
    var arrivesAtMs: Long,
    lane: TrailLane,
    val direct: Direct? = null,
    val initialGap: Double = 0.0,
) {
    /** The shot and every runner use the same course coordinates. A fast
     * projectile can pass several bodies in a frame, so sweep the whole segment. */
    class Direct(var road: TrailRoad, val rate: Float, var at: Double) {
        var progress = 0f
        fun crossing(next: Double, before: Double, after: Double): Double? {
            val gap = before - at
            val closing = next - at - (after - before)
            if (gap < 0.0 || closing <= 0.0 || gap > closing) return null
            return gap / closing
        }
    }

    /** It follows the runner until shortly before it arrives. */
    var trace: TrailAttack? = null
    var result: TrailAttack.Result? = null
    var protectedLaunch = false
    var shared = false
    var landingRoad: TrailRoad? = null
    var lane = lane
        internal set
    /** Glides after [lane]: -1 left, 1 right. */
    var side = lane.offset.toFloat()
        internal set
    var ageMs = 0L
        internal set
    // The visible flight belongs to the shot even when a computer fired it
    // and nobody has an on-screen shot indicator.
    val backward get() = initialGap < 0.0
    var travel = 0f
        internal set
    var previousTravel = 0f
        internal set
    var previousSide = side
        internal set
    /** Fraction of the run to the drop point for a mine, or the end of the wind-up for other items. */
    val flown get() = direct?.progress ?: (ageMs / FLIGHT_MS).coerceAtMost(1f)

    companion object {
        const val FLIGHT_MS = 900f
        /** So long before it arrives it stops following. */
        const val LOCK_MS = 800L
    }
}

/**
 * Sees a kick: one foot high above the other. Both are measured in the same picture, so the camera's place does not matter.
 *
 * Children run on the spot while they play. Their steps lift a foot, too, so a kick has to go clearly higher than the
 * steps just before it.
 */
internal class TrailKick(private val liftFraction: Float) {
    private var last: Pair<Leg?, Leg?>? = null
    private var samples = 0
    private var highMs = 0L
    private var spent = false
    private var sinceKickMs = ONE_KICK_MS
    private var peak = 0f
    private var sinceStepMs = FORGET_MS
    private var usual = 0f

    /** How far one foot is above the other, in torso heights. */
    var lift = 0f
        private set
    /** How long no leg could be seen well enough. */
    var unseenMs = 0L
        private set

    fun update(dtMs: Long, pose: MotionPose, torso: Float): Boolean {
        val seen = measure(pose, torso)
        sinceStepMs += dtMs
        sinceKickMs += dtMs
        if (sinceStepMs > FORGET_MS) usual = 0f
        if (seen == null) {
            unseenMs += dtMs
            highMs = 0L
            samples = 0
            return false
        }
        unseenMs = 0L
        lift = seen
        followSteps()

        val needed = maxOf(liftFraction, minOf(usual * ABOVE_STEPS, HIGHEST))
        // Displays refresh faster than the camera, and one picture alone may be a mistake.
        val legs = pose.leftLeg to pose.rightLeg
        val fresh = legs != last
        last = legs
        if (lift < needed) {
            highMs = 0L
            samples = 0
            // The leg swings back before it swings forward, and both together are one kick.
            if (lift < liftFraction * 0.6f && sinceKickMs >= ONE_KICK_MS) spent = false
            return false
        }
        highMs += dtMs
        if (fresh) samples++
        if (spent || samples < 2 && highMs < STEADY_MS) return false
        spent = true
        sinceKickMs = 0L
        return true
    }

    /** Learns how high the feet go in ordinary running. */
    private fun followSteps() {
        peak = maxOf(peak, lift)
        if (peak < SMALLEST_STEP || lift > peak * 0.5f) return
        // One lone movement is no rhythm.
        if (sinceStepMs < RHYTHM_MS) usual += (peak - usual) * if (peak > usual) 0.4f else 0.6f
        sinceStepMs = 0L
        peak = 0f
    }

    private fun measure(pose: MotionPose, torso: Float): Float? {
        fun apart(joint: (Leg) -> Point?): Float? {
            val left = pose.leftLeg?.let(joint) ?: return null
            val right = pose.rightLeg?.let(joint) ?: return null
            return abs(left.y - right.y) / torso.coerceAtLeast(1f)
        }
        // A foot that points at the camera is often lost, but its knee goes up as well, about half as far.
        val ankles = apart { it.ankle }
        val knees = apart { it.knee }?.let { it * KNEE_SHARE }
        return if (ankles == null) knees else maxOf(ankles, knees ?: 0f)
    }

    private companion object {
        const val KNEE_SHARE = 1.5f
        const val ABOVE_STEPS = 1.6f
        /** Nobody has to kick higher than this, however high they run. */
        const val HIGHEST = 0.85f
        const val SMALLEST_STEP = 0.1f
        const val RHYTHM_MS = 800L
        const val FORGET_MS = 1_600L
        const val STEADY_MS = 90L
        const val ONE_KICK_MS = 600L
    }
}

internal fun MotionPose.throwHandRaised(height: Float): Boolean {
    val threshold = shoulderCenter.y - torsoHeight * height
    val leftUp = left.hand?.let { it.y < threshold } == true
    val rightUp = right.hand?.let { it.y < threshold } == true
    return leftUp || rightUp
}
