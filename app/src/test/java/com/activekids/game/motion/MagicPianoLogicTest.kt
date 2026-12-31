package com.activekids.game.motion

import com.activekids.audio.PianoSynth
import com.activekids.game.GameKind
import com.activekids.game.GameSummary
import com.activekids.game.ObjectiveLogic
import com.activekids.game.RoundResult
import com.activekids.game.roundGoal
import com.activekids.settings.AppSettings
import com.activekids.settings.PianoSong
import com.activekids.settings.PianoSpeedLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class MagicPianoLogicTest {
    private fun poseWithHands(leftHand: Point, rightHand: Point): MotionPose = MotionPose(
        left = Arm(Point(840f, 440f), leftHand),
        right = Arm(Point(1080f, 440f), rightHand),
        hipCenter = Point(960f, 680f),
        torsoHeight = 240f,
    )

    @Test
    fun pianoSynthRendersAudibleClickFreeNotesAndChordsForEverySongNote() {
        val allNotes = PianoSong.entries
            .flatMap { MagicPianoLibrary.scoreFor(it) }
            .map { it.midiNote }
            .distinct()
        assertTrue("Songs should cover a rich musical pitch range", allNotes.size >= 14)

        for (midi in allNotes) {
            val samples = PianoSynth.renderNote(midi, 480)
            assertTrue("MIDI $midi too short", samples.size >= PianoSynth.SAMPLE_RATE / 5)
            assertEquals("MIDI $midi should start at zero", 0, samples.first().toInt())
            assertTrue("MIDI $midi should decay cleanly", abs(samples.last().toInt()) < 100)
            assertTrue("MIDI $midi should be audible", samples.any { abs(it.toInt()) > 3000 })
        }

        // Distinct pitches produce distinct waveforms, and harmony notes blend cleanly.
        val c4 = PianoSynth.renderNote(60, 480)
        val g4 = PianoSynth.renderNote(67, 480)
        val c4WithBass = PianoSynth.renderNote(60, 480, harmonyMidi = 48)
        assertFalse(c4.contentEquals(g4))
        assertFalse(c4.contentEquals(c4WithBass))
        assertEquals(0, c4WithBass.first().toInt())
        assertTrue(abs(c4WithBass.last().toInt()) < 100)
    }

    @Test
    fun allSongsAndSpeedLevelsGenerateValidMonotonicProgressivelyFasterCharts() {
        assertEquals(13, PianoSong.entries.size)
        assertEquals(5, PianoSpeedLevel.entries.size)

        for (song in PianoSong.entries) {
            var prevCount = 0
            var prevFallMs = Long.MAX_VALUE
            for (speed in PianoSpeedLevel.entries) {
                val chart = MagicPianoLibrary.buildChart(song, speed, 60_000L)
                assertTrue("${song.name} at ${speed.name} should spawn tiles", chart.size >= 20)
                assertTrue("${song.name} tile lanes must stay in 0..3", chart.all { it.lane in 0..3 })
                assertTrue("${song.name} arrival times monotonic", chart.zipWithNext().all { (a, b) -> a.arriveMs <= b.arriveMs })
                assertTrue("${song.name} first tile marked", chart.first().isFirstTile)
                assertEquals(1, chart.count { it.isFirstTile })

                // Higher speed levels fall faster and fit at least as many tiles in the same duration.
                assertTrue(
                    "${song.name} ${speed.name} fallMs ${chart.first().fallMs} should decrease from $prevFallMs",
                    chart.first().fallMs < prevFallMs,
                )
                assertTrue(
                    "${song.name} ${speed.name} count ${chart.size} should not shrink below $prevCount",
                    chart.size >= prevCount,
                )
                prevFallMs = chart.first().fallMs
                prevCount = chart.size

                if (!speed.allowHoldTiles) {
                    assertTrue("Easy speed should have no hold tiles", chart.all { it.holdMs == 0L })
                }
            }
        }
    }

    @Test
    fun tappingTilesAwardsPointsComboAndFeverWhileMissesIncrementMistakesAndResetStreak() {
        val logic = MagicPianoLogic(PianoSong.TWINKLE_STAR, PianoSpeedLevel.EASY, playerCount = 1, roundDurationMs = 60_000L)
        val idle = poseWithHands(Point(180f, 520f), Point(1740f, 520f))

        // Hit the first 10 tiles cleanly right at the hit line -> reaches Fever ×2!
        var totalScore = 0
        var feverSeen = false
        var hitCount = 0
        for (step in 0 until 900) {
            val upcoming = logic.tiles
                .filter { it.state == PianoTileState.FALLING }
                .minByOrNull { abs(logic.tileHeadY(it) - MagicPianoLogic.HIT_LINE_Y) }
            val pose = if (hitCount < 10 && upcoming != null && abs(upcoming.arriveMs - (logic.timeMs + 33L)) <= 20L) {
                val tx = MagicPianoLogic.laneCenterX(upcoming.lane)
                poseWithHands(Point(tx, MagicPianoLogic.HIT_LINE_Y), Point(1740f, 520f))
            } else {
                idle
            }
            val gained = logic.advance(33L, mapOf(0 to pose))
            totalScore += gained[0]
            if (logic.events.any { it.type == MagicPianoEventType.TILE_HIT }) hitCount++
            if (logic.events.any { it.type == MagicPianoEventType.FEVER_STARTED }) feverSeen = true
            if (hitCount >= 10 && logic.mistakes >= 1) break
        }

        assertEquals(10, hitCount)
        assertEquals(10, logic.perfectCount)
        assertTrue("10-hit streak should activate Magic Fever", feverSeen)
        assertTrue("10 perfect hits should score >= 30 points, got $totalScore", totalScore >= 30)
        assertEquals(10, logic.bestStreak)
        // After we stop tapping, an unhit tile falls past the line -> mistake recorded and streak resets.
        assertTrue("Missed tile should record a mistake", logic.mistakes >= 1)
        assertEquals(0, logic.streak)
    }

    @Test
    fun parkedHandsAndAStationaryBoundaryCannotPlayTheSong() {
        val logic = MagicPianoLogic(PianoSong.NO_BATIDAO, PianoSpeedLevel.NORMAL, 2, 30000)
        val hands = (0..3).map { Point(MagicPianoLogic.laneCenterX(it), MagicPianoLogic.HIT_LINE_Y) }
        val players = mapOf(0 to poseWithHands(hands[0], hands[1]), 1 to poseWithHands(hands[2], hands[3]))
        val points = (1..1500).sumOf { logic.advance(20, players).sum() }
        assertEquals(0, points)
        assertEquals(0, logic.bestStreak)
    }

    @Test
    fun theTailOfALongNoteIsNotAnotherKeyAndASecondPlayerCannotHoldForYou() {
        val logic = MagicPianoLogic(PianoSong.NO_BATIDAO, PianoSpeedLevel.NORMAL, 2, 30000)
        val first = logic.chart.first { it.holdMs > 0 }
        val off = Point(25f, 300f)
        val key = poseWithHands(Point(MagicPianoLogic.laneCenterX(first.lane), MagicPianoLogic.HIT_LINE_Y), off)
        val rest = poseWithHands(off, off)
        logic.advance(first.arriveMs - 20, mapOf(0 to rest))
        assertTrue(logic.advance(20, mapOf(0 to key)).sum() > 0)
        repeat(50) {
            assertEquals(0, logic.advance(16, mapOf(1 to key))[0])
            assertTrue(logic.events.none { it.type == MagicPianoEventType.HOLD_COMPLETE })
        }
        assertTrue(logic.tiles.none { it.id == first.id && it.state == PianoTileState.HOLDING })
    }

    @Test
    fun touchingTheTopOfTheFirstTileASecondEarlyDoesNotScore() {
        val logic = MagicPianoLogic(PianoSong.NO_BATIDAO, PianoSpeedLevel.NORMAL, 1, 30000)
        val first = logic.chart.first()
        val point = Point(MagicPianoLogic.laneCenterX(first.lane), 448f)
        assertEquals(0, logic.advance(first.arriveMs - 1000, mapOf(0 to poseWithHands(point, Point(90f, 600f)))).sum())
    }

    @Test
    fun aKeyBoundaryCanOnlyPlayOneNoteAndAPauseCannotAdvanceItsHold() {
        val game = MagicPianoLogic(PianoSong.NO_BATIDAO, PianoSpeedLevel.NORMAL, 1, 30000)
        val rest = Point(960f, 370f)
        val boundary = Point(MagicPianoLogic.laneLeftX(2), MagicPianoLogic.HIT_LINE_Y)
        game.advance(10, mapOf(0 to poseWithHands(rest, rest)))
        game.tiles.clear()
        for (lane in 1..2) game.tiles += PianoTile(lane, lane, 30, 1400, 500, 61, null, 1, false)
        val hold = mapOf(0 to poseWithHands(boundary, rest))
        assertEquals(3, game.advance(20, hold).sum())
        assertEquals(1, game.notesPlayed)
        assertEquals(2, game.events.single().lane)
        val value = game.tiles.last().holdProgress
        game.advance(0, emptyMap())
        assertEquals(value, game.tiles.last().holdProgress, 0f)
        game.advance(420, hold)
        assertEquals(0, game.events.count { it.type == MagicPianoEventType.HOLD_COMPLETE })
        assertEquals(2, game.advance(10, hold).sum())
        assertEquals(1, game.notesPlayed)
    }

    @Test
    fun duetOwnershipFollowsPhysicalOrderAndTheRemainingPlayerCanCoverBothSides() {
        val game = MagicPianoLogic(PianoSong.NO_BATIDAO, PianoSpeedLevel.NORMAL, 2, 30000)
        val rest = Point(960f, 400f)
        val left = poseWithHands(rest, rest).copy(hipCenter = Point(650f, 685f))
        val right = left.copy(hipCenter = Point(1220f, 685f))
        game.advance(50, mapOf(0 to right, 1 to left))
        assertEquals(1, game.owner(0))
        assertEquals(0, game.owner(3))
        game.advance(20, mapOf(0 to left, 1 to right))
        assertEquals(1, game.owner(0))
        game.advance(20, mapOf(1 to left))
        assertEquals(null, game.owner(3))
    }

    @Test
    fun independentTimingOffsetsAndFullMarkGoalsWorkOnAllSpeeds() {
        for (speed in PianoSpeedLevel.entries) {
            val game = MagicPianoLogic(PianoSong.NO_BATIDAO, speed, 1, 30000)
            game.advance(500, emptyMap())
            assertEquals((350 * speed.audioSpeed).toLong(), game.accompanimentPosition(150))
            assertEquals((600 * speed.audioSpeed).toLong(), game.accompanimentPosition(-100))
            for (song in PianoSong.entries) {
                val notes = MagicPianoLogic(song, speed, 1, 30000)
                val target = notes.noteTarget(100)
                assertEquals("$song $speed", 3, com.activekids.game.StarRating.compute(notes.chart.size, target, true))
            }
        }
    }

    @Test
    fun holdTileFillsProgressAndAwardsHoldBonusWhenHeld() {
        val logic = MagicPianoLogic(PianoSong.TWINKLE_STAR, PianoSpeedLevel.NORMAL, playerCount = 1, roundDurationMs = 60_000L)
        assertTrue("Normal chart should contain hold tiles", logic.chart.any { it.holdMs > 0L })

        var holdBonusEvents = 0
        repeat(1_200) {
            val active = logic.tiles
                .filter { it.state == PianoTileState.HOLDING || it.state == PianoTileState.FALLING }
                .minByOrNull { it.arriveMs }
            val pose = if (active != null && (active.state == PianoTileState.HOLDING || abs(logic.tileHeadY(active) - MagicPianoLogic.HIT_LINE_Y) <= 60f)) {
                val tx = MagicPianoLogic.laneCenterX(active.lane)
                val ty = MagicPianoLogic.HIT_LINE_Y
                poseWithHands(Point(tx, ty), Point(1740f, 520f))
            } else {
                poseWithHands(Point(180f, 520f), Point(1740f, 520f))
            }
            logic.advance(33L, mapOf(0 to pose))
            holdBonusEvents += logic.events.count { it.type == MagicPianoEventType.HOLD_COMPLETE }
        }
        assertTrue("Holding long tiles should award hold completion bonuses", holdBonusEvents >= 1)
    }

    @Test
    fun magicPianoCanBeWonThroughObjectiveLogicInSoloAndCooperativeDuo() {
        val settings = AppSettings(
            roundSeconds = 45,
            minimumWinSeconds = 0,
            hazardPracticeSeconds = 0,
            pianoSong = PianoSong.ODE_TO_JOY,
            pianoSpeedLevel = PianoSpeedLevel.NORMAL,
        )
        val goal = GameKind.MAGIC_PIANO.roundGoal(settings, 45_000L)
        assertTrue(goal.shared)
        assertNotEquals(null, goal.mistakeLimit)

        val logic = MagicPianoLogic(settings.pianoSong, settings.pianoSpeedLevel, playerCount = 2, roundDurationMs = 45_000L)
        val objective = ObjectiveLogic(goal)
        val scores = IntArray(2)
        var elapsed = 0L

        while (elapsed < 45_000L && objective.result == null) {
            val dt = 33L
            elapsed += dt
            val leftTile = logic.tiles.filter { it.lane <= 1 && (it.state == PianoTileState.FALLING || it.state == PianoTileState.HOLDING) }
                .minByOrNull { it.arriveMs }
            val rightTile = logic.tiles.filter { it.lane >= 2 && (it.state == PianoTileState.FALLING || it.state == PianoTileState.HOLDING) }
                .minByOrNull { it.arriveMs }

            val p1 = if (leftTile != null && (leftTile.state == PianoTileState.HOLDING || abs(logic.tileHeadY(leftTile) - MagicPianoLogic.HIT_LINE_Y) <= 75f)) {
                poseWithHands(Point(MagicPianoLogic.laneCenterX(leftTile.lane), MagicPianoLogic.HIT_LINE_Y), Point(180f, 520f))
            } else {
                poseWithHands(Point(180f, 520f), Point(180f, 520f))
            }
            val p2 = if (rightTile != null && (rightTile.state == PianoTileState.HOLDING || abs(logic.tileHeadY(rightTile) - MagicPianoLogic.HIT_LINE_Y) <= 75f)) {
                poseWithHands(Point(1740f, 520f), Point(MagicPianoLogic.laneCenterX(rightTile.lane), MagicPianoLogic.HIT_LINE_Y))
            } else {
                poseWithHands(Point(1740f, 520f), Point(1740f, 520f))
            }

            val gained = logic.advance(dt, mapOf(0 to p1, 1 to p2))
            scores[0] += gained[0]
            scores[1] += gained[1]

            val secondsLeft = ((45_000L - elapsed).coerceAtLeast(0L) + 999L) / 1000L
            objective.advance(
                GameSummary(
                    phase = if (secondsLeft == 0L) "Finished" else "Playing",
                    secondsLeft = secondsLeft.toInt(),
                    scores = scores.toList(),
                    mistakes = logic.mistakes,
                    objective = logic.notesPlayed,
                    streak = logic.streak,
                ),
                dt,
            )
        }

        assertEquals(RoundResult.WON, objective.result)
        assertTrue("Both P1 and P2 should contribute points in duet play", scores[0] > 0 && scores[1] > 0)
        assertEquals(0, logic.mistakes)
    }

    @Test
    fun magicPianoHeartRecoveryProtectsAgainstRapidConsecutiveMisses() {
        val settings = AppSettings(
            roundSeconds = 60,
            heartRecoverySeconds = 3,
            mistakeLimit = 4,
            pianoSpeedLevel = PianoSpeedLevel.HARD,
        )
        val goal = GameKind.MAGIC_PIANO.roundGoal(settings, 60_000L)
        val objective = ObjectiveLogic(goal)

        // First miss costs 1 heart and starts 3s heart recovery window.
        val hit1 = objective.advance(GameSummary("Playing", 58, listOf(0), mistakes = 1), 100L)
        assertTrue(hit1)
        assertEquals(3, objective.remainingMistakes)
        assertEquals(3L, objective.recoverySecondsLeft())

        // A second miss 500ms later is absorbed by the recovery window.
        val hit2 = objective.advance(GameSummary("Playing", 57, listOf(0), mistakes = 2), 500L)
        assertFalse(hit2)
        assertEquals(3, objective.remainingMistakes)

        // Advancing 3s later expires recovery, so a third miss costs another heart.
        val hit3 = objective.advance(GameSummary("Playing", 54, listOf(0), mistakes = 3), 3_000L)
        assertTrue(hit3)
        assertEquals(2, objective.remainingMistakes)

        // Higher speed levels tighten hearts and raise goal targets smoothly.
        val easyGoal = GameKind.MAGIC_PIANO.roundGoal(AppSettings(pianoSpeedLevel = PianoSpeedLevel.EASY))
        val masterGoal = GameKind.MAGIC_PIANO.roundGoal(AppSettings(pianoSpeedLevel = PianoSpeedLevel.MASTER))
        assertTrue(easyGoal.mistakeLimit!! > masterGoal.mistakeLimit!!)
        assertTrue(easyGoal.target < masterGoal.target)
    }

    @Test
    fun rainRecordingsFollowTheirOwnDownbeatsOnTheSecondLap() {
        val en = MagicPianoLibrary.buildChart(PianoSong.RAIN_EN, PianoSpeedLevel.NORMAL, 90_000L)
        val fa = MagicPianoLibrary.buildChart(PianoSong.RAIN_FA, PianoSpeedLevel.NORMAL, 90_000L)
        assertEquals(1540L, en.first().arriveMs)
        assertEquals(1866L, fa.first().arriveMs)
        assertTrue(en.any { it.arriveMs == 19_255L })
        assertTrue(en.any { it.arriveMs == 59_255L })
        assertTrue(en.none { it.arriveMs in 17_800L..19_100L })
        assertTrue(fa.any { it.arriveMs in 41_498L..41_500L })
    }

    @Test
    fun noBatidaoAudioSongHonorsSilentDropBreaksAndScalesDensityAcrossSpeedLevels() {
        assertEquals("magic_piano/no_batidao.mp3", PianoSong.NO_BATIDAO.audioAssetPath)
        assertEquals(PianoSong.NO_BATIDAO, PianoSong.opening(null))

        val normalChart = MagicPianoLibrary.buildChart(PianoSong.NO_BATIDAO, PianoSpeedLevel.NORMAL, 120_000L)
        assertTrue("No tiles should arrive during the 8.35–9.10s drop silence", normalChart.none { it.arriveMs in 8_350L..9_050L })
        assertTrue("A drop tile should hit right on the 9.27s drop", normalChart.any { it.arriveMs in 9_150L..9_450L })

        val easyCount = MagicPianoLibrary.buildChart(PianoSong.NO_BATIDAO, PianoSpeedLevel.EASY, 120_000L).size
        val hardCount = MagicPianoLibrary.buildChart(PianoSong.NO_BATIDAO, PianoSpeedLevel.HARD, 120_000L).size
        val masterCount = MagicPianoLibrary.buildChart(PianoSong.NO_BATIDAO, PianoSpeedLevel.MASTER, 120_000L).size
        assertTrue("Easy ($easyCount) < Normal (${normalChart.size}) < Hard ($hardCount) < Master ($masterCount)",
            easyCount < normalChart.size && normalChart.size < hardCount && hardCount < masterCount)
    }

    @Test
    fun iconicAudioSongHonorsQuietBreakAndScalesAcrossAllFiveSpeedLevels() {
        assertEquals("magic_piano/iconic_hybe.mp3", PianoSong.ICONIC.audioAssetPath)
        val normalChart = MagicPianoLibrary.buildChart(PianoSong.ICONIC, PianoSpeedLevel.NORMAL, 120_000L)
        assertTrue("No tiles should arrive during the 2.20–2.70s intro pause", normalChart.none { it.arriveMs in 2_180L..2_720L })
        assertTrue("A drop tile should land near the 6.03s main drop", normalChart.any { it.arriveMs in 5_750L..6_350L })

        val easyCount = MagicPianoLibrary.buildChart(PianoSong.ICONIC, PianoSpeedLevel.EASY, 120_000L).size
        val hardCount = MagicPianoLibrary.buildChart(PianoSong.ICONIC, PianoSpeedLevel.HARD, 120_000L).size
        val expertCount = MagicPianoLibrary.buildChart(PianoSong.ICONIC, PianoSpeedLevel.EXPERT, 120_000L).size
        val masterCount = MagicPianoLibrary.buildChart(PianoSong.ICONIC, PianoSpeedLevel.MASTER, 120_000L).size
        assertTrue(
            "Counts should climb monotonically: $easyCount < ${normalChart.size} < $hardCount < $expertCount < $masterCount",
            easyCount < normalChart.size && normalChart.size < hardCount && hardCount < expertCount && expertCount < masterCount,
        )
    }

    @Test
    fun gangnamStyleAudioSongHonorsBreakdownPausesAndDropsAcrossAllSpeedLevels() {
        assertEquals("magic_piano/gangnam_style.mp3", PianoSong.GANGNAM_STYLE.audioAssetPath)
        val normalChart = MagicPianoLibrary.buildChart(PianoSong.GANGNAM_STYLE, PianoSpeedLevel.NORMAL, 160_000L)
        assertTrue("No tiles during Chorus 1 vocal pause (66.0–67.2s)", normalChart.none { it.arriveMs in 66_000L..67_150L })
        assertTrue("Drop tile should hit right on Chorus 1 drop (68.69s)", normalChart.any { it.arriveMs in 68_450L..68_950L })
        assertTrue("No tiles during Chorus 2 vocal pause (147.8–149.0s)", normalChart.none { it.arriveMs in 147_800L..148_950L })
        assertTrue("Drop tile should hit right on Chorus 2 drop (150.51s)", normalChart.any { it.arriveMs in 150_250L..150_750L })

        val easyCount = MagicPianoLibrary.buildChart(PianoSong.GANGNAM_STYLE, PianoSpeedLevel.EASY, 120_000L).size
        val normal120 = MagicPianoLibrary.buildChart(PianoSong.GANGNAM_STYLE, PianoSpeedLevel.NORMAL, 120_000L).size
        val hardCount = MagicPianoLibrary.buildChart(PianoSong.GANGNAM_STYLE, PianoSpeedLevel.HARD, 120_000L).size
        val expertCount = MagicPianoLibrary.buildChart(PianoSong.GANGNAM_STYLE, PianoSpeedLevel.EXPERT, 120_000L).size
        val masterCount = MagicPianoLibrary.buildChart(PianoSong.GANGNAM_STYLE, PianoSpeedLevel.MASTER, 120_000L).size
        assertTrue(
            "Counts should climb monotonically: $easyCount < $normal120 < $hardCount < $expertCount < $masterCount",
            easyCount < normal120 && normal120 < hardCount && hardCount < expertCount && expertCount < masterCount,
        )
    }
}
