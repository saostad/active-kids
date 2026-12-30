package com.activekids.game.motion

import com.activekids.game.GameKind
import com.activekids.game.GameSummary
import com.activekids.game.ObjectiveLogic
import com.activekids.game.RoundResult
import com.activekids.game.effectiveFor
import com.activekids.game.roundGoal
import com.activekids.game.withDifficulty
import com.activekids.settings.AppSettings
import com.activekids.settings.DawnSettings
import com.activekids.settings.GameDifficulty
import com.activekids.settings.SettingSpecs
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class DawnFlightTest {
    private val rules = DawnSettings()
    private fun pose(lane: Float = 0f, gap: Float = 1.4f, torso: Float = 210f): MotionPose {
        fun arm(side: Int) = Arm(Point(900f + side * .35f * torso, 390f),
            Point(900f + side * gap * torso / 2, 390f + torso * (.32f + lane * .55f)))
        return MotionPose(arm(-1), arm(1), Point(900f, 390f + torso), torso)
    }

    @Test
    fun aDeliberateClosureFiresOnceAndTrackingGapsForgetTheGesture() {
        for (size in listOf(116f, 225f, 345f)) {
            val f = DawnFlight(rules, 15_000, 1)
            val open = pose(torso = size)
            val closed = pose(gap = .2f, torso = size)
            fun step(p: MotionPose?) = f.advance(16, if (p == null) emptyMap() else mapOf(0 to p))
            step(closed)
            assertTrue(f.bolts.isEmpty())
            for (missing in listOf(null, open.copy(right = open.right.copy(hand = null)), open.copy(measuredTorso = false))) {
                step(open)
                step(missing)
                step(closed)
                assertTrue(f.bolts.isEmpty())
            }
            step(open)
            step(closed)
            assertEquals(f.dragons[0].nose, f.bolts.single().from, .001f)
            repeat(15) { step(closed) }
            assertEquals(1, f.bolts.size)
            step(open)
            step(closed)
            assertEquals(2, f.bolts.size)
        }
    }

    @Test
    fun sharedRescueUsesFirstContactEvenWhenASlowTickSpansTheWholeFlight() {
        val f = DawnFlight(rules, 30_000, 2)
        f.advance(320, mapOf(0 to pose(), 1 to pose()))
        f.advance(16, mapOf(0 to pose(gap = .2f), 1 to pose(gap = .2f)))
        assertEquals(2, f.bolts.size)
        val x = f.x(f.targets.first())
        val b = f.bolts.last()
        f.advance(0, emptyMap())
        assertEquals(336L, f.time)
        assertEquals(x, f.x(f.targets.first()), 0f)
        assertEquals(b.from, b.x(f.time, f.sparkSpeed), 0f)
        f.advance(1200, mapOf(0 to pose(), 1 to pose()))
        assertEquals(1, f.rescued)
        assertEquals(listOf(0, 1), f.dragons.map { it.saved })
        assertEquals(1, f.effects.count { it.kind == DawnFlight.Effect.FREE })
        assertTrue(f.sounds.contains(DawnFlight.Effect.FREE))
    }

    @Test
    fun aThornCostsOneTeamMistakeAndNeverHitsAGhost() {
        fun hit(leave: Boolean): DawnFlight {
            val f = DawnFlight(rules.copy(intro = 1, mines = 1), 30_000, 2)
            repeat(225) { i ->
                f.advance(32, if (leave && i > 100) mapOf(1 to pose(1f)) else mapOf(0 to pose(), 1 to pose()))
            }
            return f
        }
        val struck = hit(false)
        assertEquals(1, struck.mistakes)
        assertNotNull(struck.dragons[1].bumped)
        assertEquals(0, hit(true).mistakes)
    }

    @Test
    fun theMovingLockAndForgedPairHaveDifferentRules() {
        val f = DawnFlight(rules, 15_000, 1)
        f.advance(6016, mapOf(0 to pose()))
        val cage = f.targets.single { it.sky == DawnFlight.Sky.HOLLOW && !it.thorn }
        val start = f.y(cage)
        val lead = f.aimY(f.dragons[0], cage)
        assertTrue(abs(start - lead) > 10f)
        f.advance(0, emptyMap())
        assertEquals(start, f.y(cage), 0f)
        f.advance(750, mapOf(0 to pose()))
        assertTrue(abs(start - f.y(cage)) > 65f)
        f.advance(5266, mapOf(0 to pose()))
        val last = f.targets.last { !it.thorn }
        assertEquals(DawnFlight.Sky.FORGE, last.sky)
        assertEquals(2, last.seals)
        repeat(2) { strike ->
            val p = last.lane.toFloat()
            f.advance(360, mapOf(0 to pose(p)))
            f.advance(16, mapOf(0 to pose(p, .1f)))
            f.advance(790, mapOf(0 to pose(p)))
            assertEquals(1-strike, last.seals)
            assertEquals(strike, f.rescued)
        }
    }

    @Test
    fun movementCanWinEachDurationWithoutAutomaticWinsForStationaryPlayers() {
        var runs = 0
        for (level in GameDifficulty.entries) for (seconds in listOf(15, 30, 120)) {
            val config = AppSettings(roundSeconds = seconds).withDifficulty(GameKind.DAWNWING, level)
            val goal = GameKind.DAWNWING.roundGoal(config)
            val tuned = config.effectiveFor(GameKind.DAWNWING).mechanics.dawn
            assertTrue(goal.shared)
            for (step in listOf(8L, 16L, 33L, 67L)) for (moving in listOf(true,false)) {
                val obj = ObjectiveLogic(goal)
                val f = DawnFlight(tuned, seconds * 1000L, 1)
                val d = f.dragons[0]
                while (f.time < f.durationMs) {
                    val cage = f.targets.firstOrNull { !it.thorn && f.x(it) >= d.nose }
                    val age = f.time - (cage?.spawnMs ?: f.time)
                    val aim = if (cage != null && age > 420L) (f.aimY(d,cage) - DawnFlight.MID) / DawnFlight.LANE else 0f
                    val fire = age in 820L..1050L || age in 1520L..1820L
                    val dt = step.coerceAtMost(f.durationMs - f.time)
                    f.advance(dt, mapOf(0 to if (moving) pose(aim, if (fire) .1f else 1.35f) else pose()))
                    val timeLeft = ((f.durationMs - f.time + 999) / 1000).toInt()
                    obj.advance(GameSummary("Playing", timeLeft, listOf(d.saved), f.mistakes),dt)
                }
                assertEquals("$level $seconds s dt=$step $moving saved=${d.saved}/${goal.target}",
                    if (moving) RoundResult.WON else RoundResult.TIME_OUT, obj.result)
                if (!moving) assertEquals(0, f.rescued)
                runs++
            }
        }
        println("Dawnwing full rounds=$runs")
    }

    @Test
    fun theShortestRoundAlwaysOffersEveryWorldAndNoThornOnTheNextLock() {
        for (gap in listOf(2f, 3f, 4.25f, 5f)) for (travel in listOf(3f, 6.5f)) {
            val custom = rules.copy(spacing = gap, approach = travel, intro = 1, mines = 1)
            val f = DawnFlight(custom, 15_000, 1)
            val rows = mutableMapOf<Int, DawnFlight.Target>()
            val mines = mutableMapOf<Int, DawnFlight.Target>()
            repeat(150) {
                f.advance(100, mapOf(0 to pose()))
                for (obj in f.targets) (if (obj.thorn) mines else rows)[obj.id] = obj
            }
            assertEquals(DawnFlight.Sky.entries.toSet(), rows.values.map { it.sky }.toSet())
            assertEquals(DawnFlight.capacity(15_000L, custom), rows.size)
            assertEquals(rows.size - 1, mines.size)
            for ((id, mine) in mines) {
                assertNotEquals(rows.getValue(id).lane, mine.lane)
                rows[id + 1]?.let { assertNotEquals(it.lane, mine.lane) }
            }
        }
    }

    @Test
    fun lateJoinDoesNotStealTheOtherPilotsShotOrRestoreAStaleClap() {
        val f = DawnFlight(rules, 30_000, 2)
        f.advance(50, mapOf(0 to pose()))
        f.advance(50, mapOf(0 to pose(gap = .2f)))
        f.advance(850, mapOf(1 to pose(gap = .2f)))
        assertFalse(f.dragons[0].present)
        assertFalse(f.dragons[1].armed)
        assertEquals(listOf(1, 0), f.dragons.map { it.saved })
        assertTrue(f.bolts.isEmpty())
        f.advance(80, mapOf(0 to pose(gap = .2f), 1 to pose()))
        assertTrue(f.bolts.isEmpty())
        assertTrue(f.dragons[1].armed)
    }

    @Test
    fun aimAssistDoesNotInventAHatchlingWhenASparkMisses() {
        for (assist in listOf(0, 120)) {
            val f = DawnFlight(rules.copy(assist = assist), 30_000, 1)
            f.advance(600, mapOf(0 to pose(.5f)))
            f.advance(16, mapOf(0 to pose(.5f, .1f)))
            assertEquals(0, f.rescued)
            f.advance(1000, mapOf(0 to pose(.5f)))
            assertEquals(if (assist == 0) 0 else 1, f.rescued)
        }
    }

    @Test
    fun eachTuningHasASpecAndOpenHandsAreAlwaysWiderThanClosed() {
        val knobs = SettingSpecs.all.filter { it.key.startsWith("dawn") }
        assertTrue(knobs.isNotEmpty())
        for (knob in knobs) for (v in listOf(knob.min, knob.max)) {
            val settings = knob.write(AppSettings(), v)
            assertEquals(v, knob.read(settings), .001f)
            assertTrue(settings.mechanics.dawn.open > settings.mechanics.dawn.close)
        }
    }
}
