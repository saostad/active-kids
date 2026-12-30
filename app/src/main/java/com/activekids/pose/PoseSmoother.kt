package com.activekids.pose

import com.activekids.settings.AppSettings
import kotlin.math.PI
import kotlin.math.abs

/**
 * Multi-person One-Euro landmark smoother. Keeps static holds rock-solid (Freeze Dance, Yoga)
 * while preserving snappy responsiveness during fast kicks, punches, and wave-sweeps.
 */
class PoseSmoother(
    private val minCutoff: Float = 1.8f,
    var beta: Float = AppSettings().motionResponse,
    private val dCutoff: Float = 2.0f,
    private val expireMs: Long = 650L,
) {
    private class ScalarFilter {
        var initialized = false
        var prevX = 0f
        var prevDx = 0f

        fun filter(x: Float, dtSec: Float, minCutoff: Float, beta: Float, dCutoff: Float): Float {
            if (!initialized) {
                initialized = true
                prevX = x
                prevDx = 0f
                return x
            }
            val safeDt = dtSec.coerceIn(1e-3f, 0.25f)
            val dx = (x - prevX) / safeDt
            val alphaD = alpha(dCutoff, safeDt)
            val edx = prevDx + alphaD * (dx - prevDx)
            val cutoff = minCutoff + beta * abs(edx)
            val alphaX = alpha(cutoff, safeDt)
            val filtered = prevX + alphaX * (x - prevX)
            prevX = filtered
            prevDx = edx
            return filtered
        }

        private fun alpha(cutoff: Float, dtSec: Float): Float {
            val tau = 1f / (2f * PI.toFloat() * cutoff.coerceAtLeast(0.01f))
            return 1f / (1f + tau / dtSec)
        }
    }

    private class TrackState(var lastTsMs: Long) {
        val xFilters = Array(LANDMARK_COUNT) { ScalarFilter() }
        val yFilters = Array(LANDMARK_COUNT) { ScalarFilter() }
        var lastLandmarks: List<Landmark> = emptyList()
    }

    private val tracks = HashMap<Int, TrackState>()

    fun reset() {
        tracks.clear()
    }

    fun smooth(players: List<TrackedPlayer>, timestampMs: Long, keepTakeoff: Boolean = false, captureAgeMs: Long? = null): List<TrackedPlayer> {
        tracks.entries.removeIf { timestampMs - it.value.lastTsMs > expireMs }
        return players.map { player ->
            val track = if (player.isCoasting) tracks[player.trackId] else {
                tracks.getOrPut(player.trackId) { TrackState(timestampMs) }
            }
            val interval = track?.let { timestampMs - it.lastTsMs }?.takeIf { !player.isCoasting && it > 0L }
            val filtered = if (track == null || player.isCoasting) {
                track?.lastLandmarks ?: player.landmarks
            } else {
                val dtSec = ((timestampMs - track.lastTsMs).coerceAtLeast(1L)) / 1000f
                track.lastTsMs = timestampMs
                player.landmarks.mapIndexed { index, point ->
                    if (index !in 0 until LANDMARK_COUNT || point.visibility <= 0.05f) {
                        point
                    } else {
                        val x = track.xFilters[index].filter(point.x, dtSec, minCutoff, beta, dCutoff).coerceIn(0f, 1f)
                        val y = track.yFilters[index].filter(point.y, dtSec, minCutoff, beta, dCutoff).coerceIn(0f, 1f)
                        point.copy(x = x, y = y)
                    }
                }.also { track.lastLandmarks = it }
            }
            val live = keepTakeoff && !player.isCoasting
            player.copy(landmarks = filtered, sampleIntervalMs = interval,
                takeoffLandmarks = if (live) player.landmarks else null,
                captureMs = if (live) timestampMs else null,
                captureAgeMs = if (live) captureAgeMs else null)
        }
    }

    private companion object {
        const val LANDMARK_COUNT = 33
    }
}
