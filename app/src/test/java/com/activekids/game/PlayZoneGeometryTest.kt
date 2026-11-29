package com.activekids.game

import com.activekids.pose.FrameTransform
import com.activekids.pose.Landmark
import com.activekids.pose.PoseLandmarks
import com.activekids.pose.TrackedPlayer
import com.activekids.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayZoneGeometryTest {
    private fun poseWithTorso(x: Float, y: Float, torsoHeight: Float): List<Landmark> =
        MutableList(33) { Landmark(x, y, 0f) }.apply {
            val halfW = (torsoHeight * 0.30f) / (16f / 9f)
            val halfH = torsoHeight * 0.5f
            set(PoseLandmarks.NOSE, Landmark(x, y - halfH * 1.4f, 1f))
            set(PoseLandmarks.LEFT_SHOULDER, Landmark(x - halfW, y - halfH, 1f))
            set(PoseLandmarks.RIGHT_SHOULDER, Landmark(x + halfW, y - halfH, 1f))
            set(PoseLandmarks.LEFT_HIP, Landmark(x - halfW, y + halfH, 1f))
            set(PoseLandmarks.RIGHT_HIP, Landmark(x + halfW, y + halfH, 1f))
        }

    @Test
    fun dividerCountAndExactCenterPositionsAcrossPlayerCounts() {
        val settings = AppSettings()
        val hdTransform = FrameTransform(GameSpace.WIDTH, GameSpace.HEIGHT, 1280f, 720f, mirror = true)
        val fourThreeTransform = FrameTransform(GameSpace.WIDTH, GameSpace.HEIGHT, 1280f, 960f, mirror = true)

        assertEquals(emptyList<Float>(), PlayZoneGeometry.computeLayout(settings, 1, hdTransform).dividerFractions)

        val twoPlayer = PlayZoneGeometry.computeLayout(settings, 2, hdTransform)
        assertEquals(listOf(0.5f), twoPlayer.dividerFractions)
        assertEquals(960f, twoPlayer.dividerAirX(0.5f), 1e-2f)
        assertEquals(960f, twoPlayer.dividerNearX(0.5f), 1e-2f)

        val twoPlayerFourThree = PlayZoneGeometry.computeLayout(settings, 2, fourThreeTransform)
        assertEquals(960f, twoPlayerFourThree.dividerAirX(0.5f), 1e-2f)
        assertEquals(960f, twoPlayerFourThree.dividerNearX(0.5f), 1e-2f)

        val threePlayer = PlayZoneGeometry.computeLayout(settings, 3, hdTransform)
        assertEquals(2, threePlayer.dividerFractions.size)
        assertEquals(1f / 3f, threePlayer.dividerFractions[0], 1e-4f)
        assertEquals(2f / 3f, threePlayer.dividerFractions[1], 1e-4f)

        val fourPlayer = PlayZoneGeometry.computeLayout(settings, 4, hdTransform)
        assertEquals(listOf(0.25f, 0.5f, 0.75f), fourPlayer.dividerFractions)
    }

    @Test
    fun depthLinesMoveMonotonicallyAndPreserveMinimumBandHeight() {
        val t = FrameTransform(GameSpace.WIDTH, GameSpace.HEIGHT, 1280f, 960f, mirror = true)
        val shallow = PlayZoneGeometry.computeLayout(AppSettings(detectionDepthPercent = 40), 2, t)
        val deep = PlayZoneGeometry.computeLayout(AppSettings(detectionDepthPercent = 85), 2, t)
        assertTrue("Lower detectionDepthPercent should pull farLineY closer to foreground", shallow.farLineY > deep.farLineY)

        val tightFront = PlayZoneGeometry.computeLayout(AppSettings(closestDepthPercent = 45), 2, t)
        val generousFront = PlayZoneGeometry.computeLayout(AppSettings(closestDepthPercent = 10), 2, t)
        assertTrue("Higher closestDepthPercent should push nearLineY back", tightFront.nearLineY < generousFront.nearLineY)

        val offFront = PlayZoneGeometry.computeLayout(AppSettings(closestDepthPercent = 0), 2, t)
        assertFalse(offFront.nearLimitEnabled)

        val extreme = PlayZoneGeometry.computeLayout(AppSettings(detectionDepthPercent = 15, closestDepthPercent = 50), 2, t)
        assertTrue(
            "Expected >= ${PlayZoneGeometry.MIN_BAND_PX}px band, got ${extreme.nearLineY - extreme.farLineY}",
            extreme.nearLineY - extreme.farLineY >= PlayZoneGeometry.MIN_BAND_PX - 1e-2f,
        )
    }

    @Test
    fun evaluatePlayerClassifiesDepthAndSideStatusesUnderMirroredAndUnmirrored4x3And16x9() {
        val settings = AppSettings(detectionDepthPercent = 65, closestDepthPercent = 20)
        for (mirror in listOf(true, false)) {
            for ((srcW, srcH) in listOf(1280f to 960f, 1280f to 720f)) {
                val transform = FrameTransform(GameSpace.WIDTH, GameSpace.HEIGHT, srcW, srcH, mirror)
                val aspect = srcW / srcH
                val layout = PlayZoneGeometry.computeLayout(settings, 2, transform)
                assertTrue(layout.farLeftX < layout.farRightX)
                assertTrue(layout.nearLeftX < layout.nearRightX)

                val goodMarker = PlayZoneGeometry.evaluatePlayer(
                    TrackedPlayer(0, poseWithTorso(0.42f, 0.52f, torsoHeight = 0.22f)),
                    layout,
                    settings,
                    transform,
                    aspect,
                )
                assertEquals(PlayerDepthStatus.GOOD, goodMarker.status)
                assertTrue(goodMarker.floorY in layout.farLineY..layout.nearLineY)

                val nearBack = PlayZoneGeometry.evaluatePlayer(
                    TrackedPlayer(0, poseWithTorso(0.50f, 0.50f, torsoHeight = settings.minPlayerTorsoHeight * 1.05f)),
                    layout,
                    settings,
                    transform,
                    aspect,
                )
                assertEquals(PlayerDepthStatus.NEAR_BACK_EDGE, nearBack.status)

                val tooClose = PlayZoneGeometry.evaluatePlayer(
                    TrackedPlayer(1, poseWithTorso(0.55f, 0.52f, torsoHeight = 0.42f)),
                    layout,
                    settings,
                    transform,
                    aspect,
                )
                assertEquals(PlayerDepthStatus.TOO_CLOSE, tooClose.status)

                val outsideSide = PlayZoneGeometry.evaluatePlayer(
                    TrackedPlayer(0, poseWithTorso(0.10f, 0.55f, torsoHeight = 0.22f)),
                    layout,
                    settings,
                    transform,
                    aspect,
                )
                assertEquals(PlayerDepthStatus.OUTSIDE_SIDE_ZONE, outsideSide.status)
            }
        }
    }

    @Test
    fun evaluateUntrackedPosesLabelsReasonsAndSkipsTrackedPlayers() {
        val settings = AppSettings(detectionDepthPercent = 65, closestDepthPercent = 20)
        val transform = FrameTransform(GameSpace.WIDTH, GameSpace.HEIGHT, 1280f, 960f, mirror = true)
        val trackedPose = poseWithTorso(0.45f, 0.52f, torsoHeight = 0.22f)
        val duplicateOfTracked = poseWithTorso(0.46f, 0.52f, torsoHeight = 0.22f)
        val kitchenPerson = poseWithTorso(0.55f, 0.42f, torsoHeight = 0.07f)
        val tooClosePerson = poseWithTorso(0.65f, 0.55f, torsoHeight = 0.42f)
        val cornerPerson = poseWithTorso(0.08f, 0.55f, torsoHeight = 0.22f)

        val untracked = PlayZoneGeometry.evaluateUntrackedPoses(
            rawPoses = listOf(duplicateOfTracked, kitchenPerson, tooClosePerson, cornerPerson),
            trackedPlayers = listOf(TrackedPlayer(0, trackedPose)),
            settings = settings,
            transform = transform,
            aspectRatio = 1280f / 960f,
        )

        assertEquals(listOf("TOO FAR (IGNORED)", "TOO CLOSE", "OUTSIDE ZONE"), untracked.map { it.reason })
    }
}
