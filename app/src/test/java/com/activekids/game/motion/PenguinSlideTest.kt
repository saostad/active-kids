package com.activekids.game.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sign
import kotlin.random.Random

class PenguinSlideTest {
    private fun slide(seed: Int = 33) = PenguinParadeLogic(2800, .30f, 1.5f, Random(seed), true)

    @Test
    fun driftingCameraNoiseCannotCarryAPenguinAcrossTheCourse() {
        val race = slide()
        race.calibrate(.13f)
        repeat(60) { race.advance(50, .14f) }
        assertEquals(0f, race.position, .001f)
    }

    @Test
    fun aLongFrameUsesThePositionAtTheInstantTheRowArrived() {
        val one = slide()
        val many = slide()
        one.advance(2700L, 0f)
        many.advance(2700L, 0f)
        val total = one.advance(500L, .30f)
        val small = (0 until 50).sumOf { many.advance(10L, .30f) }
        assertEquals(1, small)
        assertEquals(small, total)
        assertEquals(many.position, one.position, .001f)
    }

    @Test
    fun specialRowsMoveAroundAndStandingStillStopsAfterTheFirstFish() {
        for (seed in 0..24) {
            val race = slide(seed)
            var total = 0
            var previous: IceRow? = null
            repeat(600) {
                total += race.advance(50, 0f)
                val row = race.rows.firstOrNull()
                if (row != null && row != previous) {
                    assertTrue("Repeated target ${row.fish}", previous?.fish != row.fish)
                    if (row.kind == IceRowKind.GOLDEN_FISH) assertTrue(row.fish != 0)
                    previous = row
                }
            }
            assertEquals("Idle score for $seed", 1, total)
        }
    }

    @Test
    fun aBoostGivesFasterSteeringAndFreezesWithTheGame() {
        val race = slide()
        repeat(600) {
            val target = race.rows.firstOrNull()?.fish ?: 0
            val offset = target - race.position
            race.advance(40, if (abs(offset) < .06f) 0f else sign(offset) * .3f)
            if (race.boostActive) {
                val before = race.position
                val remaining = race.boostRemainingMs
                race.advance(0, .3f)
                assertEquals(remaining, race.boostRemainingMs)
                race.advance(100, if (before >= 0f) -.3f else .3f)
                assertTrue("Boost must affect steering", abs(before - race.position) > .151f)
                return
            }
        }
        error("No reachable boost")
    }

    @Test
    fun aPenguinHasToClearTheSnowByImpactTime() {
        fun cross(lead: Long): Pair<Int, Int> {
            val race = slide()
            val bank = race.rows.first().bank
            race.advance(2800 - lead, bank * .30f)
            val gain = race.advance(lead, 0f, takeoff = true)
            return race.snowbanks to gain
        }
        assertEquals(0 to 1, cross(300))
        assertEquals(1 to 0, cross(8))
        assertEquals(1 to 0, cross(595))
        assertEquals(1 to 0, cross(700))
    }

    @Test
    fun steeringRangeLeavesRoomToReactToEveryScoringRow() {
        for ((speed, travel) in listOf(.5f to 2000L, 1.5f to 2800L, 2.5f to 5000L)) {
            for (seed in 0..15) {
                val race = PenguinParadeLogic(travel, .30f, speed, Random(seed), true)
                var seen: IceRow? = null
                var react = 0
                repeat(1200) {
                    val row = race.rows.firstOrNull()
                    if (row != seen) {
                        seen = row
                        react = 450
                    }
                    val offset = (row?.fish ?: 0) - race.position
                    val lean = if (react > 0 || abs(offset) < .08f) 0f else .30f * sign(offset)
                    react -= 50
                    race.advance(50, lean)
                    assertEquals("$seed, $speed at $row", 0, race.snowbanks)
                    if (row != null && race.rows.firstOrNull() != row) {
                        assertTrue("$seed, $speed missed $row", race.events.isNotEmpty())
                    }
                }
            }
        }
    }
}
