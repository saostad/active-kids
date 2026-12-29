package com.activekids.game.motion

import kotlin.math.abs

/** Parallel trails lead to the safe openings. Both alternatives at the same
 * distance share a pickup, so a fork never pays twice. Distances are fractions
 * of one row. The renderer and swept pickup test use this same layout. */
internal data class FlightRings(val lane: Float, val both: Boolean) {
    fun touches(x: Float, lift: Float, size: Float): Boolean {
        val dx = (if (both) abs(x) else x) - lane
        val radius = RADIUS + 2.96f * size
        val height = RADIUS + .65f * size
        val horizontal = dx * 12f / radius
        val vertical = lift / height
        return horizontal * horizontal + vertical * vertical <= 1f
    }

    companion object {
        const val RADIUS = 1.13f
        const val COUNT = 3
        const val FIRST = .58f
        const val STEP = .16f
        fun at(index: Int) = FIRST + STEP * index

        fun on(race: JetstreamRace): FlightRings? {
            if (race.trick != null) return null
            if (race.triple) return FlightRings(0f, false)
            val middle = (1f + race.obstacleRadius - abs(race.obstacle)) * .5f
            return FlightRings(if (race.obstacle > 0f) -middle else middle, race.obstacle == 0f)
        }
    }
}
