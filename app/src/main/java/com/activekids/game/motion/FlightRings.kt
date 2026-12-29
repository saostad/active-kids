package com.activekids.game.motion

import kotlin.math.abs

/** Parallel trails lead to the safe openings. Both alternatives at the same
 * distance share a pickup, so a fork never pays twice. Distances are fractions
 * of one row. The renderer and swept pickup test use this same layout. */
internal data class FlightRings(val lane: Float, val both: Boolean, val bonusMove: FlightTrick? = null) {
    val radius = if (bonusMove == FlightTrick.DIVE) RADIUS * .75f else RADIUS
    fun height(index: Int) = when (bonusMove) {
        FlightTrick.DIVE -> FlightTrick.DIVE.lift
        FlightTrick.CLIMB -> FlightTrick.CLIMB.lift * index * index / 5f
        else -> 0f
    }

    fun touches(index: Int, x: Float, lift: Float, size: Float): Boolean {
        val dx = (if (both) abs(x) else x) - lane
        val horizontal = dx * 12f / (radius + 2.96f * size)
        val vertical = (lift - height(index)) / (radius + .65f * size)
        return horizontal * horizontal + vertical * vertical <= 1f
    }

    companion object {
        const val RADIUS = 1.13f
        const val COUNT = 3
        const val FIRST = .58f
        const val STEP = .16f
        fun at(index: Int) = FIRST + STEP * index

        fun on(race: JetstreamRace): FlightRings? {
            if (race.lastStraight) return null
            if (race.trick != null) return null
            // Leave the three-way decision free of secondary movement cues.
            if (race.triple) return FlightRings(0f, false)
            val bonus = when {
                race.entry != null -> null
                race.sector == RallySector.FARMS -> FlightTrick.DIVE
                race.sector == RallySector.REEF -> FlightTrick.CLIMB
                else -> null
            }
            val middle = (1f + race.obstacleRadius - abs(race.obstacle)) * .5f
            return FlightRings(if (race.obstacle > 0f) -middle else middle, race.obstacle == 0f, bonus)
        }
    }
}
