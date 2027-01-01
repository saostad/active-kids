package com.activekids.game.motion

import com.activekids.settings.AppSettings

/** Indices into each packed Blender sheet. One clock for TV, phone and paused redraws. */
internal class StreetAnimation(settings: AppSettings) {
    val fallMs = (settings.mechanics.zombieFallSeconds * 1000).toLong()
    private val strideMs = settings.mechanics.zombieStrideSeconds * 1000f
    private val approachMs = settings.zombieApproachSeconds * 1000f

    companion object {
        const val WALK = 24
        const val HIT = 12
        const val FALL = 12
        const val FALL_START = WALK + HIT
        const val COLUMNS = 9
        const val FALL_COLUMNS = 6
        const val ROWS = FALL_START / COLUMNS + FALL / FALL_COLUMNS

        fun strideFrame(age: Long, period: Float) = ((age % period) * WALK / period).toInt().coerceIn(0, WALK - 1)
    }

    fun fallFrame(since: Long) =
        FALL_START + (since.coerceIn(0L, fallMs) * FALL / fallMs).toInt().coerceAtMost(FALL - 1)

    // A close-range finish sends the defeated actor back into the scene. Keep its floor
    // contact and shadow on the same perspective ray, clear of the ammunition cards.
    fun fallScale(since: Long, feet: Float, horizon: Float, hudTop: Float): Float {
        if (feet <= hudTop) return 1f
        val t = (since.toFloat() / fallMs).coerceIn(0f, 1f)
        return 1f - (feet - hudTop) / (feet - horizon) * t * (2f - t)
    }

    fun frame(walker: StreetWalker, now: Long): Int {
        if (walker.staggered(now)) {
            return WALK + (walker.recoveryProgress(now) * HIT).toInt().coerceAtMost(HIT - 1)
        }
        // Tie cadence to approach speed, including the slower heavy and later, faster waves.
        // Leave world travel to the simulation. The final bracing pose leads into a fresh step.
        val period = strideMs * walker.travel / approachMs
        return strideFrame(walker.strideAge(now), period)
    }
}
