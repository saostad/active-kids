package com.activekids.game.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class StreetCameraTest {
    @Test fun bothRoutesMovePastFixedObjectsAtTheConfiguredSpeed() {
        for (speed in listOf(.6f, 2.4f, 4.2f)) {
            val camera = StreetCamera(speed, 445f)
            val left = camera.x(-5f, 12f)
            val right = camera.x(5f, 12f)
            val floor = camera.y(0f, 12f)
            val ceiling = camera.y(5f, 12f)
            camera.moveTo(1000)
            val z = 12f - speed
            assertEquals(speed.toDouble(), camera.distance, 1e-6)
            assertTrue(camera.x(-5f, z) < left && camera.x(5f, z) > right)
            assertTrue(camera.y(0f, z) > floor && camera.y(5f, z) < ceiling)
        }
    }

    @Test fun displayCadenceAndRedrawingPausedFramesNeverChangeDistanceOrFootfall() {
        for (dt in listOf(8L, 16L, 40L)) {
            val camera = StreetCamera(2.4f, 509f)
            for (time in dt..120000L step dt) {
                val last = camera.distance
                camera.moveTo(time)
                assertEquals(dt * .0024, camera.distance - last, .000001)
                assertTrue(abs(camera.sway) <= .035f && abs(camera.lift) <= .023f)
            }
            val post = camera.x(4.2f, 8f)
            val tile = camera.y(0f, 6f)
            repeat(30) { camera.moveTo(120000L) }
            assertEquals(288.0, camera.distance, .0001)
            assertEquals(post, camera.x(4.2f, 8f), 0f)
            assertEquals(tile, camera.y(0f, 6f), 0f)
        }
    }
}
