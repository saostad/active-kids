package com.activekids.game

import com.activekids.pose.Landmark
import com.activekids.pose.PoseLandmarks
import kotlin.math.abs

/** A floor line in the fixed camera's image, independent of a child's height.
 * A parent marks the desired distance on the floor. No photographs are saved. */
internal class FloorBoundary {
    private var startMs = 0L
    private var count = 0
    private var mean = 0f
    private var ready = false

    fun clear() {
        count = 0
        ready = false
    }

    fun observe(poses: List<List<Landmark>>, timestampMs: Long, visibility: Float) {
        val pose = poses.singleOrNull()
        val ankle = pose?.let { ankles(it, visibility, both = true) }
        val hip = pose?.getOrNull(PoseLandmarks.LEFT_HIP)?.takeIf { it.visibility >= visibility }
        val nose = pose?.getOrNull(PoseLandmarks.NOSE)?.takeIf { it.visibility >= visibility }
        if (ankle == null || hip == null || nose == null || !(nose.y < hip.y && hip.y < ankle)) {
            clear()
            return
        }
        if (count == 0 || abs(ankle - mean) > (hip.y - nose.y) * (1f - ProximityGuard.RESUME_HYSTERESIS_RATIO)) {
            startMs = timestampMs
            mean = ankle
            count = 0
        }
        count++
        mean += (ankle - mean) / count
        ready = timestampMs - startMs >= ProximityGuard.SAFE_CONFIRM_MS
    }

    fun readPercent(): Float? = if (ready) mean * 100f else null

    companion object {
        /** A missing head or cropped feet cannot establish that a child has stepped back. */
        fun observedHeight(pose: List<Landmark>, visibility: Float): Float? {
            fun visibleY(id: Int) = pose.getOrNull(id)?.takeIf {
                it.visibility >= visibility && it.x in 0f..1f && it.y in 0f..1f
            }?.y
            // A hand can cover the nose while both eyes are still in frame. Use the
            // higher eye for a conservative height. An incomplete pair proves nothing.
            val nose = pose.getOrNull(PoseLandmarks.NOSE) ?: return null
            val head = if (nose.visibility >= visibility) visibleY(PoseLandmarks.NOSE) ?: return null else minOf(
                visibleY(PoseLandmarks.LEFT_EYE) ?: return null,
                visibleY(PoseLandmarks.RIGHT_EYE) ?: return null,
            )
            val foot = ankles(pose, visibility) ?: return null
            return (foot - head).takeIf { it > 0f }
        }

        fun ankles(pose: List<Landmark>, visibility: Float, both: Boolean = false): Float? {
            fun foot(id: Int) = pose.getOrNull(id)?.takeIf {
                it.visibility >= visibility && it.x in 0f..1f && it.y in 0f..1f
            }?.y
            val left = foot(PoseLandmarks.LEFT_ANKLE)
            val right = foot(PoseLandmarks.RIGHT_ANKLE)
            if (left != null && right != null) return maxOf(left, right)
            return if (both) null else left ?: right
        }
    }
}
