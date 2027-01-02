package com.activekids.game.motion

import kotlin.random.Random

/** Layout of the joint table baked by tools/blender/trail_motion.py. */
internal enum class TrailLeap {
    FORWARD, BACK_RIGHT, BACK_LEFT, SIDE_RIGHT, SIDE_LEFT, FLIP;

    fun pose(phase: Float) = FIRST + ordinal * (STEPS + 1) + STEPS * phase.coerceIn(0f, 1f)

    companion object {
        private const val FIRST = TrailWorld.RUN_POSES + TrailWorld.BOOST_POSES + 3
        private const val STEPS = 20
        private const val RECOVERY_STEPS = 8
        private val recoveryStart = FIRST + entries.size * (STEPS + 1)
        val poseCount = recoveryStart + RECOVERY_STEPS + 1
        fun landing(phase: Float) = recoveryStart + RECOVERY_STEPS * phase.coerceIn(0f, 1f)
    }
}

/** Roll once at takeoff, independently of track generation, AI and the display's frame rate. */
internal class TrailJumpLooks(seed: Int, slot: Int, private val every: Int) {
    private val random = Random((seed.toLong() shl 32) or slot.toLong())
    private var untilLook = if (every > 0) random.nextInt(every) else 0
    private var last: TrailLeap? = null

    fun next(lane: Int, rivalOnRight: Boolean? = null): TrailLeap {
        if (every <= 0) return TrailLeap.FORWARD
        val right = if (lane == 0) random.nextBoolean() else lane < 0
        val pose = if (untilLook == 0) {
            // Vary the interval by one jump either way, keeping the configured mean.
            untilLook = if (every == 1) 0 else every - 1 + random.nextInt(-1, 2)
            val shoulder = when {
                lane != 0 -> right
                last == TrailLeap.BACK_RIGHT -> false
                last == TrailLeap.BACK_LEFT -> true
                else -> right
            }
            if (shoulder) TrailLeap.BACK_RIGHT else TrailLeap.BACK_LEFT
        } else {
            untilLook--
            val side = if (rivalOnRight ?: right) TrailLeap.SIDE_RIGHT else TrailLeap.SIDE_LEFT
            if (last != side && (rivalOnRight != null || last == TrailLeap.FORWARD || random.nextBoolean())) side
            else TrailLeap.FORWARD
        }
        last = pose
        return pose
    }
}
