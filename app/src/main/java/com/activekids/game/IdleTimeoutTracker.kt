package com.activekids.game

import kotlin.math.ceil

internal data class IdleCheckResult(
    val shouldClose: Boolean,
    val warningSecondsLeft: Int?,
)

/** Tracks elapsed idle time when no game is actively playing so the app can release the camera cleanly. */
internal class IdleTimeoutTracker {
    private var idleSinceMs: Long? = null

    fun recordActivity(nowMs: Long) {
        idleSinceMs = nowMs
    }

    fun evaluate(nowMs: Long, isPlayingGame: Boolean, timeoutMinutes: Int): IdleCheckResult {
        if (timeoutMinutes <= 0 || isPlayingGame) {
            idleSinceMs = nowMs
            return IdleCheckResult(shouldClose = false, warningSecondsLeft = null)
        }
        val startMs = idleSinceMs ?: nowMs.also { idleSinceMs = it }
        val timeoutMs = timeoutMinutes * 60_000L
        val elapsedMs = (nowMs - startMs).coerceAtLeast(0L)
        if (elapsedMs >= timeoutMs) {
            return IdleCheckResult(shouldClose = true, warningSecondsLeft = 0)
        }
        val remainingMs = timeoutMs - elapsedMs
        val warningSeconds = if (remainingMs <= WARNING_WINDOW_MS) {
            ceil(remainingMs / 1000.0).toInt().coerceAtLeast(1)
        } else {
            null
        }
        return IdleCheckResult(shouldClose = false, warningSecondsLeft = warningSeconds)
    }

    private companion object {
        const val WARNING_WINDOW_MS = 30_000L
    }
}
