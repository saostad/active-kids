package com.activekids.display

import android.os.PowerManager

/** Why a game shows fewer pictures than the display can. */
enum class PictureLimit { HOT, SLOW }

/**
 * Picks how many pictures a second to ask a display for: as many as it can show, as long as the phone keeps up.
 *
 * Uneven pictures look worse than fewer steady ones. When the phone gets hot, or can't fill the fast rate, the
 * game moves to the steady one and tries again later.
 */
internal class PictureRate {
    private var behind = 0
    private var settling = SETTLE_CHECKS
    private var waitUntilMs = 0L

    var limit: PictureLimit? = null
        private set

    /**
     * Call about once a second.
     *
     * @param rates what the display can do. @param most the limit from Settings.
     * @param current what the display does now. @param shown pictures finished in the last second.
     * @param heat a `PowerManager.THERMAL_STATUS_*`.
     */
    fun choose(nowMs: Long, rates: List<Float>, most: Int, current: Float, shown: Int, heat: Int): Float {
        val allowed = rates.filter { it <= most + SLACK }.ifEmpty { rates }
        val fast = allowed.max()
        val steady = allowed.filter { it <= STEADY_HZ + SLACK }.maxOrNull() ?: allowed.min()
        if (fast <= steady) {
            limit = null
            return fast
        }
        val running = limit == null && current > steady + SLACK
        if (!running) {
            behind = 0
            settling = SETTLE_CHECKS
        } else if (settling > 0) {
            settling--
        } else {
            behind = if (shown < current * ENOUGH) behind + 1 else 0
        }
        if (heat >= PowerManager.THERMAL_STATUS_MODERATE) {
            limit = PictureLimit.HOT
            waitUntilMs = nowMs + COOL_DOWN_MS
        } else if (behind >= BEHIND_CHECKS) {
            behind = 0
            limit = PictureLimit.SLOW
            waitUntilMs = nowMs + RETRY_MS
        } else if (nowMs >= waitUntilMs) {
            limit = null
        }
        return if (limit == null) fast else steady
    }

    private companion object {
        /** Displays report 59.94 or 120.00001. */
        const val SLACK = 1f
        const val STEADY_HZ = 60f
        const val ENOUGH = 0.85f
        /** Loading a game or changing the rate drops pictures for a moment. */
        const val SETTLE_CHECKS = 3
        const val BEHIND_CHECKS = 4
        const val COOL_DOWN_MS = 60_000L
        const val RETRY_MS = 300_000L
    }
}
