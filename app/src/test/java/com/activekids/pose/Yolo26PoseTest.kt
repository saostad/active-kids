package com.activekids.pose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Yolo26PoseTest {
    @Test
    fun decodesNmsFreeMultiPerson57RowTensorWithLetterboxAndSynthesizedDistalLimbs() {
        // Landscape 1280x720 letterboxed into 640x640 -> scale=0.5, padX=0, padY=140
        val lb = LetterboxInfo.compute(1280, 720, 640)
        assertEquals(0.5f, lb.scale, 1e-4f)
        assertEquals(0f, lb.padX, 1e-4f)
        assertEquals(140f, lb.padY, 1e-4f)

        val rows = 10
        val cols = 57
        val output = FloatArray(rows * cols)

        fun writePerson(row: Int, score: Float, offsetX: Float) {
            val base = row * cols
            output[base] = 100f + offsetX
            output[base + 1] = 180f
            output[base + 2] = 260f + offsetX
            output[base + 3] = 480f
            output[base + 4] = score
            output[base + 5] = 0f

            // COCO-17 keypoints in 640x640 pixel space inside active region (y in 140..500)
            val kpts = arrayOf(
                180f + offsetX to 200f, // 0 nose
                172f + offsetX to 192f, // 1 left_eye
                188f + offsetX to 192f, // 2 right_eye
                165f + offsetX to 195f, // 3 left_ear
                195f + offsetX to 195f, // 4 right_ear
                150f + offsetX to 250f, // 5 left_shoulder
                210f + offsetX to 250f, // 6 right_shoulder
                130f + offsetX to 300f, // 7 left_elbow
                230f + offsetX to 300f, // 8 right_elbow
                110f + offsetX to 350f, // 9 left_wrist
                250f + offsetX to 350f, // 10 right_wrist
                160f + offsetX to 340f, // 11 left_hip
                200f + offsetX to 340f, // 12 right_hip
                160f + offsetX to 410f, // 13 left_knee
                200f + offsetX to 410f, // 14 right_knee
                160f + offsetX to 480f, // 15 left_ankle
                200f + offsetX to 480f, // 16 right_ankle
            )
            for (k in kpts.indices) {
                val o = base + 6 + k * 3
                output[o] = kpts[k].first
                output[o + 1] = kpts[k].second
                output[o + 2] = 0.92f
            }
        }

        // Write 4 players + 1 low-confidence detection (row 4 below threshold)
        writePerson(0, 0.85f, 0f)
        writePerson(1, 0.91f, 120f)
        writePerson(2, 0.78f, 240f)
        writePerson(3, 0.65f, 340f)
        writePerson(4, 0.25f, 40f)

        val decoded = Yolo26PoseDecoder.decode(
            output = output,
            outputShape = intArrayOf(1, rows, cols),
            letterbox = lb,
            minConfidence = 0.50f,
            maxPlayers = 4,
        )
        assertEquals(4, decoded.size)
        assertEquals(33, decoded[0].size)

        // Highest-confidence person (row 1, offsetX = 120f) is first; shoulder x = (150+120)/0.5/1280 = 0.421875
        val pTop = decoded[0]
        assertEquals(270f / 640f, pTop[PoseLandmarks.LEFT_SHOULDER].x, 1e-3f)
        // Nose y = (200 - 140) / 0.5 / 720 = 120 / 720 = 1/6
        assertEquals(120f / 720f, pTop[PoseLandmarks.NOSE].y, 1e-3f)
        // Synthesized distal fingertips & toes sit past wrists & ankles
        assertTrue(pTop[PoseLandmarks.LEFT_INDEX].y > pTop[PoseLandmarks.LEFT_WRIST].y)
        assertTrue(pTop[PoseLandmarks.LEFT_FOOT_INDEX].y > pTop[PoseLandmarks.LEFT_ANKLE].y)
        assertTrue(pTop[PoseLandmarks.LEFT_INDEX].visibility >= 0.9f)
    }

    @Test
    fun decodesRaw56ChannelTensorAndAppliesNms() {
        val lb = LetterboxInfo.compute(640, 640, 640)
        val anchors = 4
        val output = FloatArray(56 * anchors)

        fun setAnchor(a: Int, cx: Float, cy: Float, w: Float, h: Float, score: Float) {
            output[0 * anchors + a] = cx
            output[1 * anchors + a] = cy
            output[2 * anchors + a] = w
            output[3 * anchors + a] = h
            output[4 * anchors + a] = score
            for (k in 0 until 17) {
                output[(5 + k * 3) * anchors + a] = cx
                output[(6 + k * 3) * anchors + a] = cy
                output[(7 + k * 3) * anchors + a] = 0.9f
            }
        }

        // Overlapping box around same person (should merge via NMS) + separate second person
        setAnchor(0, 200f, 300f, 100f, 200f, 0.88f)
        setAnchor(1, 204f, 302f, 98f, 198f, 0.76f)
        setAnchor(2, 480f, 300f, 100f, 200f, 0.82f)
        setAnchor(3, 100f, 100f, 50f, 50f, 0.10f)

        val decoded = Yolo26PoseDecoder.decode(
            output = output,
            outputShape = intArrayOf(1, 56, anchors),
            letterbox = lb,
            minConfidence = 0.50f,
            maxPlayers = 4,
        )
        assertEquals(2, decoded.size)
        assertEquals(200f / 640f, decoded[0][PoseLandmarks.NOSE].x, 1e-3f)
        assertEquals(480f / 640f, decoded[1][PoseLandmarks.NOSE].x, 1e-3f)

        // Also verify normalized 0..1 outputs (as emitted by Ultralytics LiteRT NCHW export on real frames)
        val normLb = LetterboxInfo.compute(810, 1080, 640) // scale=0.59259, padX=80, padY=0
        val normOut = FloatArray(56 * 2)
        normOut[0 * 2 + 0] = 0.3886f
        normOut[1 * 2 + 0] = 0.5876f
        normOut[2 * 2 + 0] = 0.1115f
        normOut[3 * 2 + 0] = 0.4299f
        normOut[4 * 2 + 0] = 0.8587f
        for (k in 0 until 17) {
            normOut[(5 + k * 3) * 2 + 0] = 0.3978f
            normOut[(6 + k * 3) * 2 + 0] = 0.4157f
            normOut[(7 + k * 3) * 2 + 0] = 0.9973f
        }
        val normDecoded = Yolo26PoseDecoder.decode(normOut, intArrayOf(1, 56, 2), normLb, 0.50f, 3)
        assertEquals(1, normDecoded.size)
        val expectedX = ((0.3978f * 640f - 80f) / normLb.scale) / 810f
        assertEquals(expectedX, normDecoded[0][PoseLandmarks.NOSE].x, 1e-3f)
        assertEquals(0.4157f, normDecoded[0][PoseLandmarks.NOSE].y, 1e-3f)
    }

    @Test
    fun smootherDampensStaticJitterWhileTrackingFastMotion() {
        val smoother = PoseSmoother()
        fun makePose(x: Float, y: Float) = List(33) { idx ->
            when (idx) {
                PoseLandmarks.LEFT_SHOULDER, PoseLandmarks.RIGHT_SHOULDER,
                PoseLandmarks.LEFT_HIP, PoseLandmarks.RIGHT_HIP,
                -> Landmark(x, y, 0.95f)
                PoseLandmarks.LEFT_WRIST -> Landmark(x - 0.1f, y, 0.95f)
                else -> Landmark(x, y, 0.95f)
            }
        }

        var prevOut = 0.5f
        val deltas = mutableListOf<Float>()
        for (i in 0 until 12) {
            val jitter = if (i % 2 == 0) 0.012f else -0.012f
            val out = smoother.smooth(listOf(makePose(0.5f + jitter, 0.5f)), i * 33L).single()
            if (i > 2) deltas += kotlin.math.abs(out[PoseLandmarks.LEFT_WRIST].x - prevOut)
            prevOut = out[PoseLandmarks.LEFT_WRIST].x
        }
        // Raw oscillation step is 0.024f; One-Euro filter should noticeably attenuate jitter
        assertTrue("Expected smoothed delta < 0.020f, got $deltas", deltas.average() < 0.020f)

        // During a directional jump (hips rising consistently by 0.075f across 2 frames), adaptive beta must respond rapidly.
        val jumpSmoother = PoseSmoother()
        jumpSmoother.smooth(listOf(makePose(0.5f, 0.70f)), 0L)
        jumpSmoother.smooth(listOf(makePose(0.5f, 0.70f)), 33L)
        jumpSmoother.smooth(listOf(makePose(0.5f, 0.65f)), 66L)
        val fJump2 = jumpSmoother.smooth(listOf(makePose(0.5f, 0.625f)), 99L).single()
        val trackedFraction = (0.70f - fJump2[PoseLandmarks.LEFT_HIP].y) / 0.075f
        assertTrue("Expected >50% jump tracking within 2 frames, got $trackedFraction", trackedFraction > 0.50f)
    }

    @Test
    fun smootherPreventsScaleMismatchedTrackSwapsAndDetectorProvidesCandidateHeadroom() {
        val smoother = PoseSmoother()
        fun makeSizedPose(x: Float, y: Float, torsoHeight: Float) = MutableList(33) { Landmark(x, y, 0.95f) }.apply {
            val halfW = (torsoHeight * 0.25f) / (16f / 9f)
            val halfH = torsoHeight * 0.5f
            set(PoseLandmarks.LEFT_SHOULDER, Landmark(x - halfW, y - halfH, 0.95f))
            set(PoseLandmarks.RIGHT_SHOULDER, Landmark(x + halfW, y - halfH, 0.95f))
            set(PoseLandmarks.LEFT_HIP, Landmark(x - halfW, y + halfH, 0.95f))
            set(PoseLandmarks.RIGHT_HIP, Landmark(x + halfW, y + halfH, 0.95f))
        }

        // Frame 1: track kid (0.16f) at x=0.35 and adult (0.34f) at x=0.65
        val f1 = smoother.smooth(listOf(makeSizedPose(0.35f, 0.5f, 0.16f), makeSizedPose(0.65f, 0.5f, 0.34f)), 100L)
        assertEquals(0.35f, f1[0][PoseLandmarks.NOSE].x, 1e-3f)

        // Frame 2: kid drops out while adult shifts slightly closer (0.48f, dist 0.13 from kid's spot and 0.17 from adult's spot).
        // Because of scale affinity, the adult must NOT snap onto the kid's filter track.
        val f2 = smoother.smooth(listOf(makeSizedPose(0.48f, 0.5f, 0.34f)), 133L)
        val outY = f2.single()[PoseLandmarks.RIGHT_HIP].y - f2.single()[PoseLandmarks.RIGHT_SHOULDER].y
        assertTrue("Adult track height should stay near 0.34f, got $outY", outY > 0.28f)

        // Verify candidate headroom, tracking confidence helpers, and downscaled MediaPipe inference size
        assertTrue(PoseTracker.mediaPipeCandidateLimit(2) >= 4)
        assertTrue(PoseTracker.yoloCandidateLimit(2) >= 6)
        assertTrue(PoseTracker.mediaPipePresenceConfidence(0.5f) < 0.5f)
        assertTrue(PoseTracker.mediaPipeTrackingConfidence(0.5f) < 0.5f)
        assertTrue(PoseTracker.yoloConfidence(0.5f) < 0.5f)
        assertEquals(512 to 384, PoseTracker.mediaPipeInputSize(1280, 960))
        assertEquals(512 to 288, PoseTracker.mediaPipeInputSize(1280, 720))
        assertEquals(480 to 360, PoseTracker.mediaPipeInputSize(480, 360))
    }
}
