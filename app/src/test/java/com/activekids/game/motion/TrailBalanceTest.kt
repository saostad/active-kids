package com.activekids.game.motion

import com.activekids.game.GameKind
import com.activekids.game.effectiveFor
import com.activekids.settings.AppSettings
import com.activekids.settings.GameDifficulty
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class TrailBalanceTest {
    private val assets = TrailDashAssets.load(null)
    private data class Count(val rows: Int, val obstacles: Int, val gaps: Int, val boxes: Int)

    // Count each approach only once, even when it stays visible for many
    // frames. All branches are included, including those the probe did not take.
    private fun ground(settings: AppSettings): Count {
        val duration = TrailStage.actSeconds(settings) * 1000L
        var rows = 0
        var obstacles = 0
        var gaps = 0
        var boxes = 0
        for (index in 0 until TrailStage.COUNT) {
            val stage = TrailStage.at(index)
            if (stage.isFlight) continue
            val seed = index + 17
            val round = TrailRound(settings, stage, duration, 0, seed, assets) {}
            val run = TrailRun(0, TrailCharacter.ORBIT, round)
            val trail = run.trail
            val pose = TrailComputer(0, settings, seed, duration).pose()
            trail.calibrate(0, pose)
            trail.rivals = true
            val seen = mutableSetOf<TrailObstacle>()
            val ammo = mutableSetOf<Pair<TrailRoad, Long>>()
            var time = 0L
            while (trail.courseMs < duration) {
                time += 80
                check(time < duration * 4) { "No progress on $stage" }
                trail.advance(80L, pose)
                seen += trail.obstacles
                for (item in trail.trackItems) if (item.kind == TrailTrackItemKind.THROW) ammo += item.road to item.arrivesAtMs
            }
            rows += seen.filter { it.kind != TrailObstacleKind.GAP }.distinctBy { it.road to it.arrivesAtMs }.size
            gaps += seen.count { it.kind == TrailObstacleKind.GAP }
            obstacles += seen.count { it.kind != TrailObstacleKind.GAP }
            boxes += ammo.size
        }
        return Count(rows, obstacles, gaps, boxes)
    }

    private fun flight(settings: AppSettings): Pair<Int, Int> {
        var rocks = 0
        var forks = 0
        for (act in 1..3) {
            val stage = TrailStage(TrailZone.JETSTREAM, act)
            val rules = stage.flightSettings(settings, GameDifficulty.MEDIUM)
            val race = JetstreamRace(rules, Random(17), stage.route, obstaclePercent = TrailTraffic.density(rules),
                finishMetres = TrailStage.actSeconds(settings) * rules.jetSpeedKmh / 3.6f)
            while (!race.lastStraight) {
                if (race.entry != null) forks++
                if (!race.openRow && !race.triple && race.branch == null) rocks++
                val n = race.checkpoint
                while (race.checkpoint == n) {
                    val before = race.distance
                    race.advance(80L, 0f, false)
                    check(race.distance > before) { "No flight progress on $stage" }
                }
            }
        }
        return rocks to forks
    }

    @Test
    fun anOpenFlightRowIsClearForLateJoinersAndDoesNotGiveAFreeDodge() {
        val rules = AppSettings(jetSpeedKmh = 720f, jetSpacingMeters = 500f)
        fun clear() = JetstreamRace(rules, Random(3), obstaclePercent = 0)
        val pilot = clear()
        val second = clear()
        val full = JetstreamRace(rules, Random(3), obstaclePercent = 100)
        pilot.advance(1200L, 0f, false)
        second.joinAt(pilot)
        for (racer in listOf(pilot, second)) {
            assertTrue(racer.openRow)
            racer.advance(1300L, 0f, false)
            assertTrue(racer.passedOpenRow)
            assertEquals(0, racer.hits)
            assertEquals(0, racer.nearMisses)
            assertEquals(0, racer.score)
            assertNull(racer.trick)
        }
        full.advance(2500L, 0f, false)
        assertTrue(full.hits > 0)
    }

    @Test
    fun theSameRowsOpenForEveryRacerAtAllSliderStops() {
        for (percent in 0..100 step 5) {
            assertEquals(percent, (0 until 100).count { TrailTraffic.occupied(it, percent) })
        }
    }

    @Test
    fun openRowsKeepTheHolesForksAndWeapons() {
        val settings = AppSettings(runnerZoneMinutes = 6).effectiveFor(GameKind.TRAIL_DASH)
        val road = ground(settings)
        val jet = flight(settings)
        val full = settings.copy(mechanics = settings.mechanics.copy(runnerObstaclePercent = 100))
        val before = ground(full)
        val airBefore = flight(full)
        println("Course totals $before air=$airBefore vs $road air=$jet")
        assertTrue(road.rows in 1 until before.rows * 3 / 5)
        assertTrue(road.obstacles in 1 until before.obstacles * 3 / 5)
        assertEquals(before.gaps, road.gaps)
        assertTrue(road.boxes >= before.boxes)
        assertTrue(jet.first in 1 until airBefore.first * 2 / 3)
        assertEquals(airBefore.second, jet.second)
        assertEquals(100, TrailTraffic.density(settings.copy(runnerThrowEverySeconds = 0)))
        assertEquals(100, TrailTraffic.density(settings.copy(runnerRaceSize = 1)))
    }
}
