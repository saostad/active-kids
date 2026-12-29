package com.activekids.game.motion

import com.activekids.settings.AppSettings

/** Decide by course row, not time, frame rate, current population or the driver's RNG.
 * All lanes in a row open together. Swapping alternate pairs avoids always removing
 * the same move when the route alternates between steering, climbing and diving. */
internal object TrailTraffic {
    fun density(rules: AppSettings) = if (rules.runnerRaceSize > 1 && rules.runnerThrowEverySeconds > 0)
        rules.mechanics.runnerObstaclePercent else 100

    fun occupied(index: Int, percent: Int): Boolean {
        val row = if (index and 2 == 0) index else index xor 1
        return (row.toLong() * percent) % 100 < percent
    }
}
