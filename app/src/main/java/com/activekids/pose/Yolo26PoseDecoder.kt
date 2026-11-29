package com.activekids.pose

import kotlin.math.max
import kotlin.math.min

internal data class LetterboxInfo(
    val inputSize: Int,
    val scale: Float,
    val padX: Float,
    val padY: Float,
    val uprightWidth: Int,
    val uprightHeight: Int,
) {
    companion object {
        fun compute(uprightWidth: Int, uprightHeight: Int, inputSize: Int = DEFAULT_INPUT_SIZE): LetterboxInfo {
            val w = uprightWidth.coerceAtLeast(1)
            val h = uprightHeight.coerceAtLeast(1)
            val scale = min(inputSize.toFloat() / w, inputSize.toFloat() / h)
            val scaledW = w * scale
            val scaledH = h * scale
            return LetterboxInfo(
                inputSize = inputSize,
                scale = scale,
                padX = (inputSize - scaledW) / 2f,
                padY = (inputSize - scaledH) / 2f,
                uprightWidth = w,
                uprightHeight = h,
            )
        }

        const val DEFAULT_INPUT_SIZE = 640
    }
}

/**
 * Decodes Ultralytics YOLO-Pose LiteRT output tensors (both NMS-free `[1, N, 57]` and raw
 * `[1, 56, N]` layouts, with normalized or pixel coordinates) into BlazePose 33-point [Landmark] lists.
 */
object Yolo26PoseDecoder {
    private const val COCO_KEYPOINTS = 17
    private const val BLAZEPOSE_LANDMARKS = 33
    private const val NMS_FREE_ROW = 57 // x1, y1, x2, y2, score, classId, 17 * (x, y, vis)
    private const val RAW_STRIDE = 56   // cx, cy, w, h, score, 17 * (x, y, vis)

    /** Rotates normalized coordinates [x, y] from raw bitmap space into upright clockwise-rotated space. */
    fun rotateNormalized(x: Float, y: Float, rotationDegrees: Int): Pair<Float, Float> =
        when (((rotationDegrees % 360) + 360) % 360) {
            90 -> (1f - y) to x
            180 -> (1f - x) to (1f - y)
            270 -> y to (1f - x)
            else -> x to y
        }

    internal fun decode(
        output: FloatArray,
        outputShape: IntArray,
        letterbox: LetterboxInfo,
        minConfidence: Float,
        maxPlayers: Int,
        iouThreshold: Float = 0.45f,
    ): List<List<Landmark>> {
        if (output.isEmpty() || maxPlayers <= 0) return emptyList()
        val dims = if (outputShape.size == 3 && outputShape[0] == 1) {
            outputShape[1] to outputShape[2]
        } else if (outputShape.size == 2) {
            outputShape[0] to outputShape[1]
        } else {
            return emptyList()
        }

        val (d1, d2) = dims
        return when {
            d2 == NMS_FREE_ROW -> decodeNmsFree(output, d1, letterbox, minConfidence, maxPlayers)
            d1 == RAW_STRIDE -> decodeRaw(output, anchors = d2, transposed = false, letterbox, minConfidence, maxPlayers, iouThreshold)
            d2 == RAW_STRIDE -> decodeRaw(output, anchors = d1, transposed = true, letterbox, minConfidence, maxPlayers, iouThreshold)
            else -> emptyList()
        }
    }

    private data class Candidate(
        val x1: Float,
        val y1: Float,
        val x2: Float,
        val y2: Float,
        val score: Float,
        val rowOffset: Int,
    )

    private fun decodeNmsFree(
        output: FloatArray,
        rows: Int,
        letterbox: LetterboxInfo,
        minConfidence: Float,
        maxPlayers: Int,
    ): List<List<Landmark>> {
        if (output.size < rows * NMS_FREE_ROW) return emptyList()
        val hits = ArrayList<Candidate>(maxPlayers.coerceAtLeast(4))
        for (i in 0 until rows) {
            val base = i * NMS_FREE_ROW
            val score = output[base + 4]
            val cls = output[base + 5]
            if (score < minConfidence || cls > 0.5f) continue
            hits += Candidate(output[base], output[base + 1], output[base + 2], output[base + 3], score, base)
        }
        hits.sortByDescending { it.score }

        val scaleToPx = detectCoordScale(output, hits, kptStart = 6, stride = 1, letterbox.inputSize)
        return hits.take(maxPlayers).map { c ->
            cocoToBlazePose { kIdx ->
                val o = c.rowOffset + 6 + kIdx * 3
                val px = output[o] * scaleToPx
                val py = output[o + 1] * scaleToPx
                val vis = output[o + 2].coerceIn(0f, 1f)
                unletterbox(px, py, vis, letterbox)
            }
        }
    }

    private fun decodeRaw(
        output: FloatArray,
        anchors: Int,
        transposed: Boolean,
        letterbox: LetterboxInfo,
        minConfidence: Float,
        maxPlayers: Int,
        iouThreshold: Float,
    ): List<List<Landmark>> {
        if (output.size < RAW_STRIDE * anchors) return emptyList()
        fun at(ch: Int, a: Int): Float = if (transposed) output[a * RAW_STRIDE + ch] else output[ch * anchors + a]

        val candidates = ArrayList<Candidate>()
        for (a in 0 until anchors) {
            val score = at(4, a)
            if (score < minConfidence) continue
            val cx = at(0, a)
            val cy = at(1, a)
            val w = at(2, a)
            val h = at(3, a)
            candidates += Candidate(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f, score, a)
        }
        if (candidates.isEmpty()) return emptyList()
        candidates.sortByDescending { it.score }

        val kept = ArrayList<Candidate>(maxPlayers)
        for (cand in candidates) {
            if (kept.none { iou(it, cand) > iouThreshold }) {
                kept += cand
                if (kept.size >= maxPlayers) break
            }
        }

        // Detect normalized vs pixel coords from candidate boxes & keypoints
        var maxVal = 0f
        for (c in kept) {
            maxVal = max(maxVal, max(max(c.x2, c.y2), max(at(5, c.rowOffset), at(6, c.rowOffset))))
        }
        val scaleToPx = if (maxVal <= 2.5f) letterbox.inputSize.toFloat() else 1f

        return kept.map { c ->
            cocoToBlazePose { kIdx ->
                val ch = 5 + kIdx * 3
                val px = at(ch, c.rowOffset) * scaleToPx
                val py = at(ch + 1, c.rowOffset) * scaleToPx
                val vis = at(ch + 2, c.rowOffset).coerceIn(0f, 1f)
                unletterbox(px, py, vis, letterbox)
            }
        }
    }

    private fun detectCoordScale(
        output: FloatArray,
        candidates: List<Candidate>,
        kptStart: Int,
        stride: Int,
        inputSize: Int,
    ): Float {
        var maxVal = 0f
        for (c in candidates) {
            maxVal = max(maxVal, max(c.x2, c.y2))
            for (k in 0 until COCO_KEYPOINTS) {
                val idx = c.rowOffset + (kptStart + k * 3) * stride
                if (idx + 1 < output.size) {
                    maxVal = max(maxVal, max(output[idx], output[idx + 1]))
                }
            }
        }
        return if (maxVal <= 2.5f) inputSize.toFloat() else 1f
    }

    private fun unletterbox(px: Float, py: Float, vis: Float, lb: LetterboxInfo): Landmark {
        val nx = ((px - lb.padX) / lb.scale / lb.uprightWidth).coerceIn(0f, 1f)
        val ny = ((py - lb.padY) / lb.scale / lb.uprightHeight).coerceIn(0f, 1f)
        return Landmark(nx, ny, vis)
    }

    private inline fun cocoToBlazePose(readKeypoint: (Int) -> Landmark): List<Landmark> {
        val coco = Array(COCO_KEYPOINTS) { readKeypoint(it) }
        val result = Array(BLAZEPOSE_LANDMARKS) { Landmark(0.5f, 0.5f, 0f) }

        // Direct anatomical mapping from COCO-17 to MediaPipe BlazePose 33 topology
        result[PoseLandmarks.NOSE] = coco[0]
        result[2] = coco[1] // LEFT_EYE
        result[5] = coco[2] // RIGHT_EYE
        result[7] = coco[3] // LEFT_EAR
        result[8] = coco[4] // RIGHT_EAR
        result[PoseLandmarks.LEFT_SHOULDER] = coco[5]
        result[PoseLandmarks.RIGHT_SHOULDER] = coco[6]
        result[PoseLandmarks.LEFT_ELBOW] = coco[7]
        result[PoseLandmarks.RIGHT_ELBOW] = coco[8]
        result[PoseLandmarks.LEFT_WRIST] = coco[9]
        result[PoseLandmarks.RIGHT_WRIST] = coco[10]
        result[PoseLandmarks.LEFT_HIP] = coco[11]
        result[PoseLandmarks.RIGHT_HIP] = coco[12]
        result[PoseLandmarks.LEFT_KNEE] = coco[13]
        result[PoseLandmarks.RIGHT_KNEE] = coco[14]
        result[PoseLandmarks.LEFT_ANKLE] = coco[15]
        result[PoseLandmarks.RIGHT_ANKLE] = coco[16]

        // Synthesize distal hand/foot landmarks so hand & kick hitboxes behave like BlazePose 33
        result[PoseLandmarks.LEFT_INDEX] = extrapolateTip(coco[7], coco[9], 0.22f)
        result[PoseLandmarks.RIGHT_INDEX] = extrapolateTip(coco[8], coco[10], 0.22f)
        result[PoseLandmarks.LEFT_HEEL] = coco[15]
        result[PoseLandmarks.RIGHT_HEEL] = coco[16]
        result[PoseLandmarks.LEFT_FOOT_INDEX] = extrapolateTip(coco[13], coco[15], 0.15f)
        result[PoseLandmarks.RIGHT_FOOT_INDEX] = extrapolateTip(coco[14], coco[16], 0.15f)
        return result.toList()
    }

    private fun extrapolateTip(proximal: Landmark, distal: Landmark, fraction: Float): Landmark {
        if (proximal.visibility <= 0.05f) return distal
        val nx = (distal.x + (distal.x - proximal.x) * fraction).coerceIn(0f, 1f)
        val ny = (distal.y + (distal.y - proximal.y) * fraction).coerceIn(0f, 1f)
        return Landmark(nx, ny, min(proximal.visibility, distal.visibility))
    }

    private fun iou(a: Candidate, b: Candidate): Float {
        val ix1 = max(a.x1, b.x1)
        val iy1 = max(a.y1, b.y1)
        val ix2 = min(a.x2, b.x2)
        val iy2 = min(a.y2, b.y2)
        val inter = max(0f, ix2 - ix1) * max(0f, iy2 - iy1)
        if (inter <= 0f) return 0f
        val areaA = max(0f, a.x2 - a.x1) * max(0f, a.y2 - a.y1)
        val areaB = max(0f, b.x2 - b.x1) * max(0f, b.y2 - b.y1)
        val union = areaA + areaB - inter
        return if (union <= 0f) 0f else inter / union
    }
}
