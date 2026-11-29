package com.activekids.game.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class PartyGamesTest {
    private val neutral = MotionPose(
        left = Arm(Point(800f, 400f), Point(730f, 650f)),
        right = Arm(Point(1000f, 400f), Point(1070f, 650f)),
        hipCenter = Point(900f, 650f),
        torsoHeight = 250f,
    )

    @Test
    fun freezeAwardsOnlyPlayersWhoStayStillAndVisibleForTheWholeWindow() {
        val dance = FreezeDanceLogic(4000, 2000, 0.20f, 150)
        val initial = mapOf(0 to neutral, 1 to neutral, 2 to neutral)
        assertTrue(dance.advance(4000, initial).isEmpty())
        assertTrue(dance.freezing)
        val moved = neutral.copy(left = neutral.left.copy(hand = Point(620f, 650f)))
        dance.advance(900, mapOf(0 to neutral, 1 to moved))
        assertEquals(setOf(0), dance.stillPlayers)
        assertEquals(listOf(0), dance.advance(1100, initial))
        assertFalse(dance.freezing)
    }

    @Test
    fun penguinUsesTorsoLeanForSteeringAndFishAndSnowAreSeparate() {
        val center = PenguinParadeLogic(3000, 0.30f, 1f, Random(11))
        center.calibrate(0.10f)
        assertEquals(1, center.advance(3000, 0.10f))
        assertEquals(0f, center.position, 0.0001f)
        val banking = PenguinParadeLogic(3000, 0.30f, 1f, Random(11))
        banking.advance(0, 0f)
        val bankSide = banking.rows.first().bank
        assertEquals(0, banking.advance(3000, 0.30f * bankSide))
        assertEquals(bankSide.toFloat(), banking.position, 0.0001f)
        assertEquals(1, banking.snowbanks)
    }

    @Test
    fun meteorCanOnlyBeBlockedByItsAssignedDefender() {
        val meteors = MeteorShieldLogic(3000, 2000, 60f, Random(1))
        val zones = linkedMapOf(0 to (420f..420f), 1 to (1350f..1350f))
        meteors.advance(900, zones, emptyMap())
        val meteor = meteors.meteors.single()
        val point = meteors.center(meteor)
        assertTrue(meteors.advance(0, zones, mapOf(1 to listOf(point))).isEmpty())
        assertEquals(listOf(0), meteors.advance(0, zones, mapOf(0 to listOf(point))))
        meteors.advance(4100, zones, emptyMap())
        assertEquals(1, meteors.baseHits)
    }

    @Test
    fun meteorTracksPerSlotHitsAndClearsEliminatedSlotMeteors() {
        val meteors = MeteorShieldLogic(3000, 1500, 60f, Random(2))
        val zones = linkedMapOf(0 to (200f..700f), 1 to (1100f..1600f))
        meteors.advance(5_000, zones, emptyMap())
        assertTrue(meteors.baseHitsFor(0) >= 1)
        assertEquals(meteors.baseHits, meteors.baseHitsFor(0) + meteors.baseHitsFor(1))

        meteors.clearSlotMeteors(0)
        assertTrue(meteors.meteors.none { it.slot == 0 })
        val aliveOnlyZones = linkedMapOf(1 to (1100f..1600f))
        meteors.advance(2_000, aliveOnlyZones, emptyMap())
        assertTrue(meteors.meteors.none { it.slot == 0 })
    }

    @Test
    fun meteorAssetsLoadWithNullContextFallsBackSafelyToEmpty() {
        val loaded = MeteorShieldAssets.load(null)
        assertSame(MeteorShieldAssets.EMPTY, loaded)
        assertNull(loaded.nebula)
        assertNull(loaded.meteor)
        assertNull(loaded.station)
        assertNull(loaded.interceptor)
        assertNull(loaded.crystal)
    }

    @Test
    fun meteorPresenceHandlesGraceSlotShiftAndAbsentPartner() {
        val p0 = neutral.copy(hipCenter = Point(480f, 650f))
        val p1 = neutral.copy(hipCenter = Point(1440f, 650f))

        // 1. Solo player coasts up to 1499ms and drops at 1500ms.
        val solo = MeteorShieldPresence()
        solo.lockRolesIfEmpty(mapOf(0 to p0))
        assertTrue(solo.evaluate(emptyMap(), emptySet(), 1400L))
        assertEquals(p0, solo.resolvedPoses[0])
        assertFalse(solo.evaluate(emptyMap(), emptySet(), 100L))

        // 2. Solo player locked to role 0 whose tracker slot shifts to slot 1 stays active on role 0.
        val shifted = neutral.copy(hipCenter = Point(960f, 650f))
        assertTrue(solo.evaluate(mapOf(1 to shifted), emptySet(), 16L))
        assertEquals(shifted, solo.resolvedPoses[0])

        // 3. Two-player game continues when slot 1 departs while slot 0 remains, marks absent at 2500ms, and clears on return.
        val duo = MeteorShieldPresence()
        duo.lockRolesIfEmpty(mapOf(0 to p0, 1 to p1))
        assertTrue(duo.evaluate(mapOf(0 to p0), emptySet(), 1500L))
        assertTrue(duo.absentLongSlots.isEmpty())
        assertTrue(duo.evaluate(mapOf(0 to p0), emptySet(), 1000L))
        assertEquals(setOf(1), duo.absentLongSlots)
        assertTrue(duo.evaluate(mapOf(0 to p0, 1 to p1), emptySet(), 16L))
        assertTrue(duo.absentLongSlots.isEmpty())

        // 4. Eliminated slot 0 never fills in for missing active slot 1 -> waits out after 1500ms.
        assertTrue(duo.evaluate(mapOf(0 to p0), setOf(0), 1400L))
        assertFalse(duo.evaluate(mapOf(0 to p0), setOf(0), 100L))

        // 5. Dynamic mid-game P2 join expands roles from [0] -> [0, 1].
        val expanding = MeteorShieldPresence()
        expanding.lockRolesIfEmpty(mapOf(0 to p0))
        assertEquals(listOf(0), expanding.roles)
        assertTrue(expanding.evaluate(mapOf(0 to p0, 1 to p1), emptySet(), 16L))
        assertEquals(listOf(0, 1), expanding.roles)
    }

    @Test
    fun bothHalvesMustFitWhenACoopGateArrives() {
        val gates = ShapeGateLogic(4000, 0.30f)
        fun matching() = listOf(gates.shape(0).pose, gates.shape(1).pose)
        assertFalse(gates.advance(3999, matching()))
        assertFalse(gates.advance(1, listOf(gates.shape(0).pose, null)))
        assertEquals(false, gates.lastCleared)
        assertTrue(gates.advance(4000, matching()))
        assertEquals(true, gates.lastCleared)
    }
}
