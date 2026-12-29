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
        val armsUp = neutral.copy(left = neutral.left.copy(hand = Point(730f, 320f)))
        dance.advance(2000, initial.mapValues { armsUp })
        assertTrue(dance.advance(2000, initial).isEmpty())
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
    fun meteorCreditsTheFirstCrossingEvenWhenBothSamplesMissOrTheBaseIsReached() {
        val zone = mapOf(0 to (500f..500f))
        for (end in listOf(500L, 1000L)) {
            val field = MeteorShieldLogic(1000, 2000, 60f)
            val y = if (end == 500L) 440f else 933f
            field.advance(end - 50L, zone, mapOf(0 to listOf(Point(380f, y))))
            assertEquals(listOf(0), field.advance(50, zone, mapOf(0 to listOf(Point(620f, y)))))
            assertEquals(0, field.baseHits)
            assertTrue(field.events.single().point.y < MeteorShieldLogic.BASE_Y)
        }
    }

    @Test
    fun meteorDoesNotChargeAnAbsentPlayerOrPutEveryCrystalOnTheRight() {
        val zones = linkedMapOf(0 to (400f..400f), 1 to (1500f..1500f))
        val field = MeteorShieldLogic(1000, 1200, 60f, Random(7), enableSpecialMeteors = true)
        field.advance(100, zones, emptyMap())
        field.advance(900, mapOf(1 to zones.getValue(1)), emptyMap())
        assertEquals(0, field.baseHitsFor(0))
        val crystals = mutableSetOf<Int>()
        repeat(200) {
            field.advance(100, zones, emptyMap())
            field.meteors.filter { it.kind == MeteorKind.CRYSTAL }.forEach { crystals += it.slot }
        }
        assertEquals(setOf(0, 1), crystals)
    }

    @Test
    fun noIdleBlocksAndNoSwipesBetweenDifferentLimbs() {
        val zone = mapOf(0 to (500f..500f))
        val still = MeteorShieldLogic(1000, 1200, 60f, movePercent = 60f)
        repeat(300) {
            assertTrue(still.advance(100, zone, mapOf(0 to listOf(Point(500f, 440f)))).isEmpty())
        }
        assertEquals(25, still.baseHits)
        val field = MeteorShieldLogic(1000, 1200, 60f, movePercent = 60f)
        field.advance(450, zone, mapOf(0 to listOf(Point(380f, 440f), null)))
        assertTrue(field.advance(50, zone, mapOf(0 to listOf(null, Point(620f, 440f)))).isEmpty())
        assertEquals(listOf(0), field.advance(50, zone, mapOf(0 to listOf(null, Point(380f, 440f)))))
        assertEquals(1, field.events.single().limb)
        assertFalse(field.charged(0, 1))
    }

    @Test
    fun aCrystalIsOptionalAndCanOnlyHealTheDefenderWithARealLoss() {
        val zones = linkedMapOf(0 to (400f..400f), 1 to (1500f..1500f))
        for (eligible in listOf(setOf(0), setOf(1))) {
            val field = MeteorShieldLogic(1000, 1200, 60f, Random(5), enableSpecialMeteors = true)
            field.advance(6500, zones, emptyMap())
            val crystal = field.meteors.single { it.kind == MeteorKind.CRYSTAL }
            assertEquals(1, crystal.slot)
            val before = field.baseHitsFor(1)
            field.advance(0, zones, mapOf(1 to listOf(field.center(crystal))), eligible)
            assertEquals(1 in eligible, field.events.single().healed)
            assertEquals(2, field.events.single().points)
            assertEquals(before - if (1 in eligible) 1 else 0, field.baseHitsFor(1))
            assertEquals(field.baseHitsFor(0) + field.baseHitsFor(1), field.baseHits)
        }
        val missed = MeteorShieldLogic(1000, 1200, 60f, enableSpecialMeteors = true)
        missed.advance(7100, zones, emptyMap())
        assertEquals(5, missed.baseHits)
    }

    @Test
    fun visibleEdgeOfAChargedGuardCountsButReappearingAfterImpactDoesNot() {
        val zone = mapOf(0 to (500f..500f))
        val field = MeteorShieldLogic(1000, 1200, 60f)
        field.advance(450, zone, mapOf(0 to listOf(Point(650f, 452f))))
        assertEquals(listOf(0), field.advance(50, zone, mapOf(0 to listOf(Point(595f, 452f)))))
        val returning = MeteorShieldLogic(1000, 1200, 60f)
        returning.advance(800, zone, emptyMap())
        assertTrue(returning.advance(300, zone, mapOf(0 to listOf(Point(500f, 900f)))).isEmpty())
        assertEquals(1, returning.baseHits)
    }

    @Test
    fun meteorPresenceKeepsEnrolledSeatsAndUsesTheirPhysicalOrder() {
        val p0 = neutral.copy(hipCenter = Point(480f, 650f))
        val p1 = neutral.copy(hipCenter = Point(1440f, 650f))

        // 1. Solo player coasts up to 1499ms and drops at 1500ms.
        val solo = MeteorShieldPresence()
        solo.lockRolesIfEmpty(mapOf(0 to p0))
        assertTrue(solo.evaluate(emptyMap(), emptySet(), 1400L))
        assertNull(solo.resolvedPoses[0])
        assertFalse(solo.evaluate(emptyMap(), emptySet(), 100L))

        // 2. GameRoster owns reclaims. Another enrolled player never borrows an absent seat.
        val shifted = neutral.copy(hipCenter = Point(960f, 650f))
        assertTrue(solo.evaluate(mapOf(1 to shifted), emptySet(), 16L))
        assertNull(solo.resolvedPoses[0])
        assertEquals(shifted, solo.resolvedPoses[1])

        // 3. Two-player game continues when slot 1 departs while slot 0 remains, marks absent at 2500ms, and clears on return.
        val duo = MeteorShieldPresence()
        duo.lockRolesIfEmpty(mapOf(0 to p0, 1 to p1))
        assertTrue(duo.evaluate(mapOf(0 to p0), emptySet(), 1500L))
        assertTrue(duo.absentLongSlots.isEmpty())
        assertNull(duo.resolvedPoses[1])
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

        val reversed = MeteorShieldPresence()
        reversed.lockRolesIfEmpty(mapOf(0 to p1))
        reversed.evaluate(mapOf(0 to p1, 1 to p0), emptySet(), 16L)
        assertEquals(listOf(1, 0), reversed.roles)
        reversed.evaluate(mapOf(0 to p0, 1 to p1), emptySet(), 16L)
        assertEquals(listOf(1, 0), reversed.roles)
    }
}
