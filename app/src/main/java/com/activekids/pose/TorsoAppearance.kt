package com.activekids.pose

import kotlin.math.abs
import kotlin.math.hypot

/** Frame-local shirt colors. Kept in memory for matching, with no image or face stored. */
class TorsoAppearance private constructor(private val colors: IntArray) {
    internal fun difference(other: TorsoAppearance): Float =
        colors.indices.sumOf { abs(colors[it] - other.colors[it]) } / (255f * colors.size)

    internal fun blend(other: TorsoAppearance, weight: Float): TorsoAppearance {
        val w = weight.coerceIn(0f, 1f)
        val inv = 1f - w
        return TorsoAppearance(IntArray(colors.size) { i ->
            (colors[i] * inv + other.colors[i] * w).toInt().coerceIn(0, 255)
        })
    }

    internal companion object {
        fun sample(
            landmarks: List<Landmark>,
            minVisibility: Float,
            pixelAt: (Float, Float) -> Int,
        ): TorsoAppearance? {
            val torsoVis = minOf(minVisibility, 0.30f)
            fun visible(index: Int): Landmark? =
                landmarks.getOrNull(index)?.takeIf {
                    it.visibility >= torsoVis && it.x in 0f..1f && it.y in 0f..1f
                }

            val leftShoulder = visible(PoseLandmarks.LEFT_SHOULDER) ?: return null
            val rightShoulder = visible(PoseLandmarks.RIGHT_SHOULDER) ?: return null
            val visibleLeftHip = visible(PoseLandmarks.LEFT_HIP)
            val visibleRightHip = visible(PoseLandmarks.RIGHT_HIP)
            // A partially or fully hidden waist (e.g. dark pants or furniture) still gives a usable upper-shirt patch.
            val inferredDrop = hypot(rightShoulder.x - leftShoulder.x, rightShoulder.y - leftShoulder.y) * 1.15f
            val leftHip = when {
                visibleLeftHip != null -> visibleLeftHip
                visibleRightHip != null -> visibleRightHip.copy(
                    x = visibleRightHip.x + leftShoulder.x - rightShoulder.x,
                    y = visibleRightHip.y + leftShoulder.y - rightShoulder.y,
                )
                inferredDrop > 0.02f -> leftShoulder.copy(y = (leftShoulder.y + inferredDrop).coerceAtMost(0.99f))
                else -> return null
            }
            val rightHip = when {
                visibleRightHip != null -> visibleRightHip
                visibleLeftHip != null -> leftHip.copy(
                    x = leftHip.x + rightShoulder.x - leftShoulder.x,
                    y = leftHip.y + rightShoulder.y - leftShoulder.y,
                )
                else -> rightShoulder.copy(y = (rightShoulder.y + inferredDrop).coerceAtMost(0.99f))
            }
            if ((leftShoulder.x - rightShoulder.x) * (leftHip.x - rightHip.x) <= 0f) return null

            // Sample inside the torso at three heights, away from the arms and waist.
            val channels = Array(3) { IntArray(9) }
            var sample = 0
            for (v in listOf(0.25f, 0.45f, 0.65f)) {
                val lx = leftShoulder.x + (leftHip.x - leftShoulder.x) * v
                val ly = leftShoulder.y + (leftHip.y - leftShoulder.y) * v
                val rx = rightShoulder.x + (rightHip.x - rightShoulder.x) * v
                val ry = rightShoulder.y + (rightHip.y - rightShoulder.y) * v
                for (u in listOf(0.30f, 0.50f, 0.70f)) {
                    val x = lx + (rx - lx) * u
                    val y = ly + (ry - ly) * u
                    if (x !in 0f..1f || y !in 0f..1f) return null
                    val color = pixelAt(x, y)
                    channels[0][sample] = color ushr 16 and 255
                    channels[1][sample] = color ushr 8 and 255
                    channels[2][sample] = color and 255
                    sample++
                }
            }
            // Middle quartiles reduce the effect of a single occluding pixel or patterned shirt.
            val colors = channels.flatMap {
                it.sort()
                listOf(it[2], it[4], it[6])
            }.toIntArray()
            return TorsoAppearance(colors)
        }
    }
}
