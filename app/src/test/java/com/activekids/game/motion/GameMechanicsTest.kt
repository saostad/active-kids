package com.activekids.game.motion

import com.activekids.settings.AppSettings
import com.activekids.settings.PianoSong
import com.activekids.settings.PianoSpeedLevel
import com.activekids.settings.PianoTrack
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class GameMechanicsTest {
    private val settings = AppSettings()
    private val controller = TrailComputer(0, settings, 7, 60_000)
    private val pose = controller.pose()

    @Test
    fun callsStayOnTheSongGridAndChordsTakeOneBeat() {
        fun note(id: Int, lane: Int, at: Long) = ScheduledPianoTile(id, lane, at, 500, 0, 60 + lane, null, 1)
        val notes = listOf(note(0, 1, 500), note(1, 2, 500), note(2, 3, 1000), note(3, 0, 1400), note(4, 1, 2000))
        val echo = PianoEcho(notes, 2)
        assertEquals(notes.take(3), echo.calls)
        assertEquals(listOf(1, 2, 3), echo.responses.map { it.lane })
        assertEquals(listOf(1400L, 1400L, 2000L), echo.responses.map { it.arriveMs })
        assertTrue(echo.listening(1000))
        assertFalse(echo.listening(1400))
        assertEquals(notes, PianoEcho(notes, 0).responses)
        assertEquals(notes.take(1), PianoEcho(notes.take(1), 3).responses)
    }

    @Test
    fun aChildListeningToTheDemonstrationCannotMissNotes() {
        val piano = MagicPianoLogic(PianoTrack.fromBuiltIn(PianoSong.NO_BATIDAO), PianoSpeedLevel.NORMAL,
            1, 60_000, echoNotes = settings.mechanics.pianoEchoNotes)
        assertTrue(piano.echoEnabled)
        val firstReply = piano.chart.first().arriveMs
        assertEquals(0, piano.advance(firstReply - 1, emptyMap()).single())
        assertTrue(piano.events.any { it.type == MagicPianoEventType.CALL_NOTE })
        assertEquals(0, piano.mistakes)
        piano.advance(0, emptyMap())
        assertEquals(firstReply - 1, piano.timeMs)
        piano.advance(1000L, emptyMap())
        assertTrue(piano.mistakes > 0)
    }

    @Test
    fun aComboReachesTwoExtraFruitWithoutDetonatingTheCloserBomb() {
        fun swipe(links: Int): Int {
            val fruit = FruitNinjaLogic(chainLinks = links, random = Random(4))
            fun apple(id: Int, x: Float, y: Float) = FruitEntity(id, FruitKind.APPLE, x, y, 0f, 0f)
            val row = fruit.fruits as MutableList<FruitEntity>
            row += listOf(apple(1, 500f, 500f), apple(2, 800f, 500f), apple(3, 800f, 730f),
                apple(4, 800f, 950f), apple(5, 800f, 680f).copy(kind = FruitKind.BOMB),
                apple(6, 800f, 640f).copy(kind = FruitKind.PINATA), apple(7, 1020f, 970f))
            fun cut(x: Float) = fruit.advance(16, mapOf(0 to pose.copy(left = Arm(pose.left.shoulder, Point(x, 500f)),
                right = Arm(pose.right.shoulder, null)))).single()
            cut(270f)
            val score = cut(970f)
            assertEquals(2, fruit.events.count { it.type == FruitEventType.FRUIT_SLICED })
            assertEquals(links, fruit.events.count { it.type == FruitEventType.CHAIN_SLICE })
            assertTrue(fruit.fruits.any { it.kind == FruitKind.BOMB })
            assertTrue(fruit.fruits.any { it.kind == FruitKind.PINATA })
            assertTrue(fruit.fruits.any { it.id == 7 })
            return score
        }
        assertEquals(swipe(0) + 2 * FruitKind.APPLE.points, swipe(2))
    }

    @Test
    fun groundAndFlightRefillsKeepExtrasAndTheSelectedWeapon() {
        assertEquals(12, settings.runnerOpeningThrows)
        val runner = TrailRunner(0, 600L, .5f, 500L)
        val moves = FlightMoves(settings, 0)
        val flight = JetstreamRace(settings, Random(1))
        fun stock() {
            runner.topUp(settings.runnerOpeningThrows)
            moves.restock()
        }
        stock()
        repeat(4) {
            assertEquals(runner.heldThrow, moves.launch(flight).kind)
            runner.spendThrow()
        }
        val loaded = runner.heldThrow
        assertEquals(7, runner.reserve)
        assertEquals(7, moves.reserve)
        stock()
        assertEquals(11, runner.reserve)
        assertEquals(11, moves.reserve)
        assertEquals(loaded, runner.heldThrow)
        assertEquals(loaded, moves.held)
        runner.extraThrow()
        moves.extraThrow()
        stock()
        assertEquals(12, runner.reserve)
        assertEquals(12, moves.reserve)
        assertNull(FlightMoves(settings.copy(runnerThrowEverySeconds = 0), 0).apply { restock() }.held)
    }

    @Test
    fun onlyASideStepByTheFollowerReleasesTheBurst() {
        val round = TrailRound(settings, TrailStage.FIRST, 60_000, 0, 7, TrailDashAssets.load(null)) {}
        fun runner(slot: Int, start: Long) = TrailRun(slot, TrailCharacter.DASH, round, joinCourseMs = start).also {
            it.trail.calibrate(slot, pose)
        }
        val field = TrailRace<TrailRun>(settings, 7, 60_000L, round.course)
        val me = runner(0, 0)
        val ahead = runner(1, 300)
        val racers = listOf(ahead, me)
        val hold = (settings.mechanics.runnerDraftSeconds * 1000).toLong()
        field.draft(racers, hold)
        assertEquals(1f, me.momentum.draft, 0f)
        assertFalse(ahead.momentum.active)
        ahead.runner.visualLaneOffset = 1f
        field.draft(racers, 16)
        assertFalse(me.momentum.active)
        assertEquals(0f, me.momentum.draft, 0f)
        ahead.runner.visualLaneOffset = 0f
        field.draft(racers, hold)
        me.runner.visualLaneOffset = -1f
        field.draft(racers, 0)
        assertFalse(me.momentum.active)
        field.draft(racers, 16)
        assertTrue(me.momentum.active)
        assertEquals(0f, me.momentum.draft, 0f)
        assertFalse(ahead.momentum.active)
    }

    @Test
    fun particlesAreBoundedAndFreezeWithTheRace() {
        val effects = TrailEffects(settings)
        repeat(100) { effects.jet(TrailEffects.Kind.BLAST) }
        fun sample() = effects.flight(null, false, false, 0f)
        val first = sample()
        assertEquals(TrailEffects.FLOATS, first.size)
        effects.update(0)
        assertArrayEquals(first, sample(), 0f)
        effects.update(settings.mechanics.runnerEffectLifeMs.toLong())
        assertTrue(sample().isEmpty())
    }
}
