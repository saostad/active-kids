package com.activekids.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSettingsTest {
    @Test
    fun movingThePlayAreaBackScalesBothEndsWithoutChangingCalibrationOrDisablingProtection() {
        val spec = SettingSpecs.zoneSetback
        assertTrue(spec in SettingSpecs.all)
        assertNotNull(spec.validate(-1f))
        assertNotNull(spec.validate(31f))
        for (depth in listOf(30, 65, 80, 100)) {
            val old = AppSettings(detectionDepthPercent = depth)
            val moved = spec.write(old, 15f)
            assertEquals(old.maxPlayerBodyHeight / 1.15f, moved.maxPlayerBodyHeight, .00001f)
            assertEquals(old.minPlayerTorsoHeight / 1.15f, moved.minPlayerTorsoHeight, .00001f)
            assertEquals(old.maxPlayerTorsoHeight / 1.15f, moved.maxPlayerTorsoHeight, .00001f)
            assertEquals(old, spec.write(moved, 0f))
            assertTrue(spec.write(old.copy(closestDepthPercent = 0), 15f).maxPlayerTorsoHeight.isInfinite())
            assertEquals(.78f, spec.write(old.copy(closestFeetPercent = .78f), 15f).closestFeetPercent, 0f)
        }
    }

    @Test
    fun defaultsAreValid() {
        assertEquals(emptyList<String>(), AppSettings().validationErrors())
    }

    @Test
    fun outOfRangeValuesAreRejected() {
        assertTrue(AppSettings(maxPlayers = 9).validationErrors().single().contains("Players at once"))
        assertNotNull(SettingSpecs.roundSeconds.validate(5f))
        assertNotNull(SettingSpecs.bubblesPerSecond.validate(Float.NaN))
        assertNull(SettingSpecs.bubblesPerSecond.validate(5f))
    }

    @Test
    fun trailImpactVolumeCanBeMutedWithoutChangingOtherSounds() {
        val settings = AppSettings()
        val volume = SettingSpecs.runnerImpactVolumePercent
        assertTrue(volume in SettingSpecs.trailDash)
        assertTrue(volume.read(settings) in 1f..99f)
        assertNull(volume.validate(0f))
        assertNull(volume.validate(100f))
        assertNotNull(volume.validate(-1f))
        assertNotNull(volume.validate(101f))
        assertEquals(settings.copy(runnerImpactVolumePercent = 0), volume.write(settings, 0f))
    }

    @Test
    fun defaultsSitInsideTheirRanges() {
        val d = AppSettings()
        SettingSpecs.all.forEach { spec ->
            val v = spec.read(d)
            assertTrue("${spec.key} default $v outside ${spec.min}..${spec.max}", v in spec.min..spec.max)
        }
    }

    @Test
    fun everyNumberSettingIsSaved() {
        val declared = SettingSpecs::class.java.methods.filter { it.returnType == NumberSpec::class.java && it.parameterCount == 0 }
            .map { it.invoke(SettingSpecs) as NumberSpec }
        assertTrue(declared.size > 20)
        assertEquals(emptyList<String>(), declared.map { it.key } - SettingSpecs.all.map { it.key }.toSet())
    }

    @Test
    fun snapRoundsToStepAndClamps() {
        assertEquals(1.2f, SettingSpecs.bubblesPerSecond.snap(1.23f), 1e-4f)
        assertEquals(300f, SettingSpecs.roundSeconds.snap(999f), 1e-4f)
        assertEquals(45f, SettingSpecs.roundSeconds.snap(50f), 1e-4f)
    }

    @Test
    fun specWriteRoundTrips() {
        SettingSpecs.all.forEach { spec ->
            val written = spec.write(AppSettings(), spec.max)
            assertEquals(spec.key, spec.max, spec.read(written), 1e-4f)
        }
    }

    @Test
    fun freezeDanceSensitivitySettingsAreForgivingAndWide() {
        val defaults = AppSettings()
        assertEquals(40f, defaults.freezeTolerancePercent, 1e-4f)
        assertEquals(0.75f, defaults.freezeReactionSeconds, 1e-4f)
        assertEquals(0.35f, defaults.freezeTrackingGraceSeconds, 1e-4f)
        assertEquals(2.5f, defaults.freezeSeconds, 1e-4f)

        val toleranceSpec = SettingSpecs.all.first { it.key == "freezeTolerancePercent" }
        assertNull(toleranceSpec.validate(22f))
        assertNull(toleranceSpec.validate(85f))
        assertNotNull(toleranceSpec.validate(90f))

        val reactionSpec = SettingSpecs.all.first { it.key == "freezeReactionSeconds" }
        assertNull(reactionSpec.validate(0f))
        assertNull(reactionSpec.validate(1.5f))
        assertNotNull(reactionSpec.validate(2f))
    }

    @Test
    fun poseBackendAndHeavyModelAndNpuOptionsExist() {
        val defaults = AppSettings()
        assertEquals(PoseBackend.MEDIAPIPE, defaults.poseBackend)
        assertTrue(PoseModel.entries.contains(PoseModel.HEAVY))
        assertTrue(Processor.entries.contains(Processor.NPU))
        assertEquals(
            setOf(PoseBackend.MEDIAPIPE, PoseBackend.YOLO26_LITERT),
            PoseBackend.entries.toSet(),
        )
    }

    @Test
    fun idleAutoCloseDefaultsToTenMinutesAndSupportsOffToThirtyMinutes() {
        val defaults = AppSettings()
        assertEquals(10, defaults.idleAutoCloseMinutes)
        assertEquals("Off", SettingSpecs.idleAutoCloseMinutes.display(0f))
        assertEquals("10 min", SettingSpecs.idleAutoCloseMinutes.display(10f))
        assertNull(SettingSpecs.idleAutoCloseMinutes.validate(0f))
        assertNull(SettingSpecs.idleAutoCloseMinutes.validate(30f))
        assertNotNull(SettingSpecs.idleAutoCloseMinutes.validate(-1f))
        assertNotNull(SettingSpecs.idleAutoCloseMinutes.validate(31f))
    }

    @Test
    fun detectionDepthDefaultsTo65AndMapsToMonotonicTorsoThreshold() {
        val defaults = AppSettings()
        assertEquals(65, defaults.detectionDepthPercent)
        assertEquals(0f, defaults.copy(detectionDepthPercent = 100).minPlayerTorsoHeight, 1e-4f)
        assertTrue(defaults.minPlayerTorsoHeight > 0.10f)
        assertTrue(
            defaults.copy(detectionDepthPercent = 35).minPlayerTorsoHeight >
                defaults.copy(detectionDepthPercent = 80).minPlayerTorsoHeight,
        )
        assertNull(SettingSpecs.detectionDepthPercent.validate(15f))
        assertNull(SettingSpecs.detectionDepthPercent.validate(100f))
        assertNotNull(SettingSpecs.detectionDepthPercent.validate(10f))
        assertNotNull(SettingSpecs.detectionDepthPercent.validate(105f))
    }

    @Test
    fun prioritizeSmallerBodiesDefaultsToTrue() {
        assertTrue(AppSettings().prioritizeSmallerBodies)
    }

    @Test
    fun playZoneGuidesAreActiveByDefaultAndClosestLimitValidatesCorrectly() {
        val defaults = AppSettings()
        assertTrue(defaults.showPlayerDividerLines)
        assertTrue(defaults.showDepthZoneGuides)
        assertEquals(40, defaults.closestDepthPercent)
        assertEquals("Off", SettingSpecs.closestDepthPercent.display(0f))
        assertEquals("20 %", SettingSpecs.closestDepthPercent.display(20f))

        assertEquals(Float.POSITIVE_INFINITY, defaults.copy(closestDepthPercent = 0).maxPlayerTorsoHeight)
        assertTrue(defaults.maxPlayerTorsoHeight > defaults.minPlayerTorsoHeight + 0.05f)
        assertTrue(
            defaults.copy(closestDepthPercent = 40).maxPlayerTorsoHeight <
                defaults.copy(closestDepthPercent = 15).maxPlayerTorsoHeight,
        )

        val extremeTight = defaults.copy(detectionDepthPercent = 15, closestDepthPercent = 50)
        assertTrue(extremeTight.maxPlayerTorsoHeight >= extremeTight.minPlayerTorsoHeight + 0.06f - 1e-4f)

        assertNull(SettingSpecs.closestDepthPercent.validate(0f))
        assertNull(SettingSpecs.closestDepthPercent.validate(50f))
        assertNotNull(SettingSpecs.closestDepthPercent.validate(-5f))
        assertNotNull(SettingSpecs.closestDepthPercent.validate(55f))
    }

    @Test
    fun playFullRoundDefaultsToTrue() {
        assertTrue(AppSettings().playFullRound)
    }

    @Test
    fun pauseWhenTooCloseDefaultsToTrue() {
        assertTrue(AppSettings().pauseWhenTooClose)
    }

    @Test
    fun universalGameRulesDefaultsAreEnabled() {
        val defaults = AppSettings()
        assertTrue(defaults.pauseWhenPlayerLeaves)
        assertTrue(defaults.showSkeleton)
        assertEquals(45, defaults.skeletonOpacityPercent)
    }
}
