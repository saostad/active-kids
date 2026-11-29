package com.activekids.pose

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot

/**
 * Multi-person One-Euro landmark smoother. Keeps static holds rock-solid (Freeze Dance, Yoga)
 * while preserving snappy responsiveness during fast kicks, punches, and wave-sweeps.
 */
class PoseSmoother(
    private val minCutoff: Float = 1.8f,
    private val beta: Float = 9.0f,
    private val dCutoff: Float = 2.0f,
    private val maxMatchDist: Float = 0.25f,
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

    private class TrackState(var lastTsMs: Long, var center: Pair<Float, Float>, var size: Float) {
        val xFilters = Array(LANDMARK_COUNT) { ScalarFilter() }
        val yFilters = Array(LANDMARK_COUNT) { ScalarFilter() }
    }

    private val tracks = mutableListOf<TrackState>()

    fun reset() {
        tracks.clear()
    }

    fun smooth(poses: List<List<Landmark>>, timestampMs: Long, aspectRatio: Float = 16f / 9f): List<List<Landmark>> {
        tracks.removeAll { timestampMs - it.lastTsMs > expireMs }
        if (poses.isEmpty()) return emptyList()

        val centers = poses.map(::torsoCenter)
        val sizes = poses.map { PlayerTracker.apparentTorsoHeight(it, aspectRatio) }
        val assigned = HashMap<Int, TrackState>()
        val usedTracks = HashSet<TrackState>()

        val pairs = buildList {
            centers.forEachIndexed { idx, c ->
                val size = sizes[idx]
                tracks.forEach { t ->
                    val d = hypot(c.first - t.center.first, c.second - t.center.second)
                    if (d > maxMatchDist) return@forEach
                    val sizePenalty = if (size > 0.02f && t.size > 0.02f) {
                        val ratio = maxOf(size, t.size) / minOf(size, t.size)
                        if (ratio > MAX_SIZE_SWAP_RATIO && d > 0.08f) return@forEach
                        abs(size - t.size) * 0.6f
                    } else {
                        0f
                    }
                    add(Triple(idx, t, d + sizePenalty))
                }
            }
        }.sortedBy { it.third }

        for ((idx, track, _) in pairs) {
            if (idx !in assigned && track !in usedTracks) {
                assigned[idx] = track
                usedTracks += track
            }
        }

        return poses.mapIndexed { idx, lmList ->
            val center = centers[idx]
            val size = sizes[idx]
            val track = assigned[idx] ?: TrackState(timestampMs, center, size).also { tracks += it }
            val dtSec = ((timestampMs - track.lastTsMs).coerceAtLeast(1L)) / 1000f
            track.lastTsMs = timestampMs
            track.center = center
            if (track.size > 0.01f && size > 0.01f) {
                track.size = track.size * 0.7f + size * 0.3f
            } else {
                track.size = size
            }

            lmList.mapIndexed { lmIdx, lm ->
                if (lmIdx !in 0 until LANDMARK_COUNT || lm.visibility <= 0.05f) {
                    lm
                } else {
                    val sx = track.xFilters[lmIdx].filter(lm.x, dtSec, minCutoff, beta, dCutoff).coerceIn(0f, 1f)
                    val sy = track.yFilters[lmIdx].filter(lm.y, dtSec, minCutoff, beta, dCutoff).coerceIn(0f, 1f)
                    lm.copy(x = sx, y = sy)
                }
            }
        }
    }

    private fun torsoCenter(pose: List<Landmark>): Pair<Float, Float> {
        val torso = PoseLandmarks.TORSO.mapNotNull { pose.getOrNull(it)?.takeIf { lm -> lm.visibility > 0.1f } }
        val pts = torso.ifEmpty { pose.filter { it.visibility > 0.1f } }
        if (pts.isEmpty()) return 0.5f to 0.5f
        return pts.map { it.x }.average().toFloat() to pts.map { it.y }.average().toFloat()
    }

    private companion object {
        const val LANDMARK_COUNT = 33
        const val MAX_SIZE_SWAP_RATIO = 1.85f
    }
}
