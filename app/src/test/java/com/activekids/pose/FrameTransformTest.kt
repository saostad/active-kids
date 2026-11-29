package com.activekids.pose

import org.junit.Assert.assertEquals
import org.junit.Test

class FrameTransformTest {
    @Test
    fun centerCropsA4by3CameraInto16by9() {
        // 640x480 into 1920x1080: scale 3 (fill width), 1440 tall, so 180 cropped top and bottom.
        val t = FrameTransform(1920f, 1080f, 640f, 480f, mirror = false)
        assertEquals(3f, t.scale, 1e-4f)
        assertEquals(0f, t.mapX(0f), 1e-3f)
        assertEquals(1920f, t.mapX(1f), 1e-3f)
        assertEquals(-180f, t.mapY(0f), 1e-3f)
        assertEquals(540f, t.mapY(0.5f), 1e-3f)
    }

    @Test
    fun mirrorFlipsHorizontallyOnly() {
        val t = FrameTransform(1920f, 1080f, 1280f, 720f, mirror = true)
        assertEquals(1920f - 0.25f * 1920f, t.mapX(0.25f), 1e-3f)
        assertEquals(0.25f * 1080f, t.mapY(0.25f), 1e-3f)
    }

    @Test
    fun uprightDimensionsSwapOnQuarterTurnsOnly() {
        fun dimsFor(rot: Int): Pair<Int, Int> {
            val w = 1280
            val h = 720
            val swapped = rot == 90 || rot == 270
            return (if (swapped) h else w) to (if (swapped) w else h)
        }
        assertEquals(1280 to 720, dimsFor(0))
        assertEquals(720 to 1280, dimsFor(90))
        assertEquals(1280 to 720, dimsFor(180))
        assertEquals(720 to 1280, dimsFor(270))

        val (x90, y90) = Yolo26PoseDecoder.rotateNormalized(0f, 1f, 90)
        assertEquals(0f, x90, 1e-4f)
        assertEquals(0f, y90, 1e-4f)

        val (x270, y270) = Yolo26PoseDecoder.rotateNormalized(1f, 0f, 270)
        assertEquals(0f, x270, 1e-4f)
        assertEquals(0f, y270, 1e-4f)
    }
}
