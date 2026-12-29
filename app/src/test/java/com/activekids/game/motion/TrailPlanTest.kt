package com.activekids.game.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class TrailPlanTest {
    private fun plan(seed: Int, metresPerMs: Float = 0.0306f) = TrailPlan(seed, metresPerMs, 200f, 214f, 275f)
    private fun sections(seed: Int, metresPerMs: Float = 0.0306f) = plan(seed, metresPerMs).between(0f, 12_000f)

    @Test
    fun metroLookaheadStopsAtTheEndOfTheRequestedStretchEvenOnAPreparedRoad() {
        val rails = TrailPlan(4, .05f, 150f, 214f, 275f, TrailZone.SNOW_METRO)
        assertEquals(null, rails.after(0f, within = 300f) { !it.splits })
        val jump = rails.between(0f, 1800f).first { !it.splits }
        assertEquals(null, rails.after(0f, within = 300f) { !it.splits })
        assertEquals(jump, rails.after(0f, within = jump.start) { !it.splits })
    }

    @Test
    fun aRunShowsEveryKindOfRoadAndNeverTheSameTwiceInARow() {
        for (seed in 1..8) {
            val all = sections(seed)
            assertEquals(TrailSpecial.FORK, all.first().kind)
            assertEquals(TrailSpecial.entries.toSet(), all.take(12).map { it.kind }.toSet())
            assertTrue(all.zipWithNext().all { (a, b) -> a.kind != b.kind && b.start - a.end > 150f })
            // Two roads of a fork always offer different things.
            assertTrue(all.all { it.roads.values.toSet().size == it.roads.size })
            assertEquals(TrailRoadKind.entries.toSet(), all.flatMap { it.roads.values }.toSet())
        }
    }

    @Test
    fun everyRoadLeavesTheMainOneAndComesBackWithoutAStep() {
        for (seed in 1..4) for (section in sections(seed)) for (road in TrailRoad.entries) {
            if (road != TrailRoad.MAIN && road !in section.roads) continue
            var s = section.start - 3f
            while (s < section.end + 3f) {
                val where = "${section.kind} $road at ${s - section.start} of ${section.length}"
                assertTrue(where, abs(section.offset(road, s + 0.5f) - section.offset(road, s)) < 0.32f)
                assertTrue(where, abs(section.height(road, s + 0.5f) - section.height(road, s)) < 0.36f)
                s += 0.5f
            }
            assertEquals(0f, section.offset(road, section.end), 0f)
            assertEquals(0f, section.height(road, section.end), 0f)
        }
    }

    @Test
    fun roadsNeverLieOnTopOfEachOther() {
        for (seed in 1..4) for (section in sections(seed)) {
            if (section.kind != TrailSpecial.FORK && section.kind != TrailSpecial.TRIPLE) continue
            var s = section.start + 1f
            while (s < section.end - 1f) {
                val ground = TrailRoad.entries.filter { section.paved(it, s) }.map { road ->
                    val (left, right) = section.edges(road, s)
                    section.offset(road, s) + left to section.offset(road, s) + right
                }
                assertTrue(ground.isNotEmpty())
                assertTrue("${section.kind} at ${s - section.start}: $ground", ground.zipWithNext().all { (a, b) -> a.second <= b.first + 0.01f })
                s += 1.5f
            }
        }
    }

    @Test
    fun theSkyRoadClimbsOnlyOnceItStandsFreeOfTheRoadsBesideIt() {
        for (seed in 1..4) for (section in sections(seed).filter { it.kind == TrailSpecial.TRIPLE }) {
            var s = section.start
            while (s < section.end) {
                if (section.height(TrailRoad.MAIN, s) > 0.02f) {
                    val gap = section.offset(TrailRoad.RIGHT, s) + section.edges(TrailRoad.RIGHT, s).first - section.edges(TrailRoad.MAIN, s).second
                    assertTrue("$gap m apart at ${s - section.start}", gap > 0f)
                }
                s += 0.5f
            }
        }
    }

    @Test
    fun aJumpClearsTheHolesAndAFlightLandsOnTheRoad() {
        for (seed in 1..4) for (section in sections(seed)) {
            // Half a second in the air has to be longer than the hole.
            if (section.sky != null) assertTrue(section.gapHalf * 2f < 0.5f * 30.6f)
            if (section.kind != TrailSpecial.BIG_JUMP) continue
            val air = generateSequence(section.start) { it + 0.5f }.takeWhile { it < section.end }.filter { section.flying(TrailRoad.MAIN, it) }.toList()
            assertTrue(air.size * 0.5f in 36f..86f)
            assertTrue("${section.height(TrailRoad.MAIN, air.last())}", section.height(TrailRoad.MAIN, air.last()) in 0.5f..2f)
            assertTrue(air.maxOf { section.height(TrailRoad.MAIN, it) } > 5f)
            assertFalse(section.paved(TrailRoad.MAIN, air[air.size / 2]))
        }
    }

    @Test
    fun nothingBeginsAfterTheStop() {
        val plan = plan(3)
        plan.stop(2_000f)
        assertTrue(plan.between(0f, 20_000f).all { it.start <= 2_000f })
        assertEquals(null, plan.after(2_000f))
    }
}
