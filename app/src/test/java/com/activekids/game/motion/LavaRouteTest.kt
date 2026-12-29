package com.activekids.game.motion

import com.activekids.game.GameKind
import com.activekids.game.roundGoal
import com.activekids.settings.AppSettings
import com.activekids.settings.GameDifficulty
import com.activekids.settings.SettingSpecs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LavaRouteTest {
    private fun pose(x: Float, lift: Float = 0f) = MotionPose(
        Arm(Point(x - 90, 450 - lift), Point(x - 90, 600 - lift)),
        Arm(Point(x + 90, 450 - lift), Point(x + 90, 600 - lift)),
        Point(x, 690 - lift), 240f,
    )

    @Test
    fun allThreePlayersAlwaysHaveSeparateDestinationsAndBothDirections() {
        for (difficulty in GameDifficulty.entries) {
            val field = FloorIsLavaLogic(3, difficulty = difficulty)
            val routes = List(3) { mutableSetOf<Float>() }
            repeat(9) {
                field.advance(field.phaseRemainingMs, emptyMap())
                assertEquals(LavaPhase.WARNING, field.phase)
                val safe = field.safeStoneXs()
                for (zone in 0..2) {
                    val x = safe.filter { (it / 640f).toInt() == zone }
                    assertEquals("wave $it, zone $zone, safety=$safe", 1, x.size)
                    routes[zone].add(x.single())
                }
                field.advance(field.phaseRemainingMs, emptyMap())
                field.advance(field.phaseRemainingMs, emptyMap())
            }
            assertTrue(routes.all { it.size >= 2 })
        }
    }

    @Test
    fun standingStillCannotFarmSafeRoundsAndShields() {
        val field = FloorIsLavaLogic()
        val player = mapOf(0 to pose(960f))
        var points = 0
        repeat(600) { points += field.advance(50, player)[0] }
        assertEquals("Only the opening emerald", 2, points)
        assertEquals(0, field.magmaShieldCount)
    }

    @Test
    fun aMovingHipAloneIsNotAJump() {
        val field = FloorIsLavaLogic()
        val center = pose(960f)
        repeat(110) { tick ->
            val player = if (tick < 94) center else center.copy(hipCenter = Point(960f, 625f))
            field.advance(50, mapOf(0 to player))
        }
        assertEquals(1, field.collisions)
        assertEquals(0, field.eruptionsSurvived)
    }

    @Test
    fun standingWithBothFeetOnTheIslandCountsWhenLeaningOverTheEdge() {
        val field = FloorIsLavaLogic()
        field.advance(3000, emptyMap())
        val x = field.safeStoneXs().first()
        val lean = pose(x - 190f).copy(
            leftLeg = Leg(Point(x - 50, 695f), null, Point(x - 65, 955f)),
            rightLeg = Leg(Point(x + 50, 695f), null, Point(x + 65, 955f)),
        )
        assertTrue(field.playerStatus(0, lean).onSafeStone)
        assertFalse(field.playerStatus(0, lean).inDanger)
    }

    @Test
    fun guideNeverSendsAPlayerIntoTheNextPersonsSpace() {
        val stage = FloorIsLavaLogic(3)
        repeat(6) {
            stage.advance(stage.phaseRemainingMs, emptyMap())
            for (i in stage.dangerIndices) {
                val x = stage.stoneXs[i]
                val status = stage.playerStatus(0, pose(x))
                assertTrue(status.inDanger)
                assertEquals((x / 640f).toInt(), (status.nearestSafeX / 640f).toInt())
            }
            stage.advance(stage.phaseRemainingMs, emptyMap())
            stage.advance(stage.phaseRemainingMs, emptyMap())
        }
    }

    @Test
    fun oneTeamShieldCoversAllPlayersAtImpactAndSurvivesPractice() {
        val field = FloorIsLavaLogic(3)
        val ready = mapOf(0 to pose(210f), 1 to pose(1110f), 2 to pose(1410f))
        val safe = mapOf(0 to pose(510f), 1 to pose(810f), 2 to pose(1710f))
        field.advance(40, ready)
        field.advance(800, safe)
        field.advance(2060, safe)
        field.advance(1900, safe)
        field.advance(300, safe)
        assertEquals(1, field.magmaShieldCount)
        repeat(2) { wave ->
            field.heartsAtRisk = wave != 0
            field.advance(field.phaseRemainingMs, ready)
            field.advance(field.phaseRemainingMs, ready)
            val danger = field.dangerIndices.mapIndexed { slot, i -> slot to pose(field.stoneXs[i]) }.toMap()
            field.advance(field.phaseRemainingMs, danger)
            field.advance(300, danger)
            assertEquals(0, field.collisions)
            assertEquals(1 - wave, field.magmaShieldCount)
            if (wave == 1) assertEquals(3, field.events.count { it.type == LavaEventType.SHIELD_SAVED })
        }
    }

    @Test
    fun arrivalAfterTheImpactCannotCostAHeart() {
        val field = FloorIsLavaLogic(2)
        field.advance(5100, mapOf(0 to pose(610f)))
        field.advance(80, mapOf(0 to pose(610f), 1 to pose(960f)))
        assertEquals(0, field.collisions)
    }

    @Test
    fun sinkingMatchesTheWarningClockEvenWithLongerFrames() {
        fun sample(step: Long): List<Float> {
            val field = FloorIsLavaLogic()
            while (field.elapsedMs < 4860L) {
                field.advance(minOf(step, 4860L - field.elapsedMs), emptyMap())
            }
            return field.stoneSink.toList()
        }
        assertEquals(sample(8), sample(33))
        assertEquals(sample(16), sample(100))
    }

    @Test
    fun restingAtTheSamePlaceForAWholeRoundDoesNotWinAtAnyLevel() {
        for (difficulty in GameDifficulty.entries) {
            val options = AppSettings(roundSeconds = 30).withAllDifficulties(difficulty)
            val target = GameKind.FLOOR_IS_LAVA.roundGoal(options).target
            for (x in FloorIsLavaLogic().stoneXs) {
                val field = FloorIsLavaLogic(difficulty = difficulty)
                var score = 0
                repeat(600) { score += field.advance(50, mapOf(0 to pose(x)))[0] }
                assertTrue("$difficulty at $x: $score vs $target", score < target)
            }
        }
    }

    @Test
    fun riseTimeSettingControlsBothContactAndTheDisappearingIsland() {
        val spec = SettingSpecs.all.single { it.key == "lavaRiseMs" }
        assertTrue(spec.validate(0f) != null)
        for (value in listOf(100f, 260f, 300f)) {
            assertEquals(null, spec.validate(value))
            val settings = spec.write(AppSettings(), value)
            val field = FloorIsLavaLogic(impactMs = settings.lavaRiseMs.toLong())
            val player = mapOf(0 to pose(260f))
            field.advance(4800 + value.toLong() - 1, player)
            assertTrue(field.stoneSink.first() < 1f)
            assertEquals(0, field.collisions)
            field.advance(1, player)
            assertEquals(1f, field.stoneSink.first(), .00001f)
            assertEquals(1, field.collisions)
        }
    }

    @Test
    fun aPlayerWhoStartsLateCanWinBySteppingWithinTheirOwnZone() {
        for (difficulty in GameDifficulty.entries) {
            val field = FloorIsLavaLogic(3, difficulty = difficulty)
            val options = AppSettings(roundSeconds = 30).withAllDifficulties(difficulty)
            val target = GameKind.FLOOR_IS_LAVA.roundGoal(options).target
            val scores = IntArray(3)
            val feet = floatArrayOf(320f, 960f, 1600f)
            var phase = field.phase
            var timeInPhase = 0
            repeat(600) {
                if (field.phase != phase) {
                    phase = field.phase
                    timeInPhase = 0
                }
                val people = mutableMapOf<Int, MotionPose>()
                for (slot in 0..2) {
                    if (slot == 2 && field.elapsedMs < 2000L) continue
                    val pair = field.stoneXs.slice((slot * 2)..(slot * 2 + 1))
                    val destination = if (phase == LavaPhase.SAFE) {
                        field.gemStoneIndex?.let { field.stoneXs[it] }?.takeIf { it in pair }
                            ?: pair[(slot + field.wave) % 2]
                    } else pair.first { it in field.safeStoneXs() }
                    if (timeInPhase >= 500) feet[slot] += (destination - feet[slot]).coerceIn(-25f, 25f)
                    people[slot] = pose(feet[slot])
                }
                val add = field.advance(50, people)
                for (slot in 0..2) scores[slot] += add[slot]
                timeInPhase += 50
            }
            assertTrue("$difficulty ${scores.toList()} vs $target", scores.all { it >= target })
            assertEquals(0, field.collisions)
        }
    }
}
