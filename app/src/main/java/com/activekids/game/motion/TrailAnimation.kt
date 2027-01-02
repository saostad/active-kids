package com.activekids.game.motion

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

        // Pick once at takeoff. In an outside lane, turn towards the course. In the centre
        // alternate shoulders. No calls into the race RNG, even for computer opponents.
        fun choose(index: Int, every: Int, lane: Int, rivalOnRight: Boolean? = null): TrailLeap {
            if (every <= 0) return FORWARD
            val across = if (lane == 0) index / every % 2 == 0 else lane < 0
            val beside = rivalOnRight ?: if (lane == 0) !across else across
            return when (index % every) {
                0 -> if (across) BACK_RIGHT else BACK_LEFT
                1 -> if (beside) SIDE_RIGHT else SIDE_LEFT
                else -> FORWARD
            }
        }
    }
}
