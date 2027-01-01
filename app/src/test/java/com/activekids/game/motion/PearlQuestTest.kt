package com.activekids.game.motion

import com.activekids.game.Chapter
import com.activekids.game.GameKind
import com.activekids.game.roundGoal
import com.activekids.game.withDifficulty
import com.activekids.settings.AppSettings
import com.activekids.settings.GameDifficulty
import com.activekids.settings.PearlSettings
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.hypot
import kotlin.random.Random

class PearlQuestTest {
    private val settings = AppSettings(maxPlayers = 2, roundSeconds = 45)
    private val chapters = listOf(null) + Chapter.afterFirst(GameKind.PEARL_QUEST)

    private fun pose(guess: Int? = null, torso: Float = 180f, x: Float = 960f, y: Float = 680f): MotionPose {
        fun arm(side: Int) = Arm(Point(x + side * torso * .32f, y - torso),
            if (guess == null || (guess == 0) != (side < 0)) Point(x + side * torso * .2f, y)
            else Point(x + (guess - 1) * torso, y - torso))
        return MotionPose(arm(-1), arm(1), Point(x, y), torso)
    }

    private val idle = mapOf(0 to pose())

    private fun PearlQuest.question() {
        while (phase != PearlPhase.CHOOSE) advance(length - phaseMs, idle)
    }

    @Test fun theSamePearlTravelsUnderTheCupForEveryShuffle() {
        for (chapter in chapters) for (difficulty in GameDifficulty.entries) for (seed in 0..50) {
            val puzzle = PearlQuest(settings.withDifficulty(GameKind.PEARL_QUEST, difficulty), chapter, Random(seed))
            repeat(4) {
                var target = puzzle.answer
                var moved = false
                do {
                    if (puzzle.phase == PearlPhase.SHUFFLE) {
                        val at = puzzle.move.to[target]
                        moved = moved || at != target
                        target = at
                    }
                    puzzle.advance(puzzle.length.toLong(), idle)
                    assertEquals(target, puzzle.answer)
                } while (puzzle.phase != PearlPhase.CHOOSE)
                assertTrue(moved)
                assertNotEquals(target, puzzle.decoy)
                puzzle.advance(puzzle.rules.holdMs.toLong(), mapOf(0 to pose(target)))
                assertEquals(PearlPhase.REVEAL, puzzle.phase)
                puzzle.advance(puzzle.length.toLong(), idle)
            }
            assertEquals(4, puzzle.wins)
            assertEquals(4, puzzle.scores[0])
            assertEquals(0, puzzle.misses)
        }
    }

    @Test fun crossingsNeverPutTwoCupsAtTheSameTablePosition() {
        for (move in PearlMove.entries) {
            for (i in 0..100) {
                val t = i / 100f
                val places = List(3) { move.position(it, t, 1) }
                for (a in 0..1) for (b in a+1..2) {
                    val distance = hypot(places[a].lane - places[b].lane, places[a].depth - places[b].depth)
                    assertTrue("$move $t", distance > .65f)
                }
            }
        }
    }

    @Test fun aHeldHandAndWalkingPastCannotPlayTheNextPuzzle() {
        val game = PearlQuest(settings, null)
        val held = mapOf(0 to pose(1))
        game.advance(30_000, held)
        assertEquals(0, game.wins)
        assertTrue(game.misses > 0)
        assertNull(game.choices[0].locked)
    }

    @Test fun bothPlayersMayAnswerBeforeTheRevealAndOnlyOnePearlCounts() {
        for (both in listOf(true, false)) {
            val game = PearlQuest(settings, Chapter.AIRSHIP)
            val players = mapOf(0 to pose(), 1 to pose())
            while (game.phase != PearlPhase.CHOOSE) game.advance(game.length.toLong(), players)
            game.advance(450, mapOf(0 to pose(game.answer), 1 to pose()))
            assertEquals(PearlPhase.CHOOSE, game.phase)
            assertEquals(game.answer, game.choices[0].locked)
            val other = if (both) game.answer else (game.answer + 1) % 3
            game.advance(450, mapOf(0 to pose(), 1 to pose(other)))
            assertEquals(PearlPhase.REVEAL, game.phase)
            game.advance(game.rules.answerMs.toLong(), players)
            assertEquals(1, game.wins)
            assertArrayEquals(intArrayOf(1, if (both) 1 else 0), game.scores)
        }
    }

    @Test fun wrongChoiceAndTimeoutCostOneMissEachAndNeverScore() {
        val game = PearlQuest(settings, Chapter.OBSERVATORY)
        game.question()
        game.advance(500, mapOf(0 to pose(game.decoy)))
        assertFalse(game.won)
        game.question()
        assertEquals(1, game.misses)
        game.advance(game.rules.choiceMs.toLong() + game.rules.answerMs, idle)
        assertEquals(2, game.misses)
        assertEquals(0, game.scores.sum())
    }

    @Test fun handSelectionScalesWithBodyAndResetsOnChangeOrLostInput() {
        for (h in listOf(84f, 220f, 340f)) for (lane in 0..2) {
            val game = PearlQuest(settings, null)
            game.question()
            fun reach(at: Int) = mapOf(0 to pose(at, h, x = 580f, y = 810f))
            game.advance(370, reach((lane + 1) % 3))
            game.advance(220, reach(lane))
            val before = game.phaseMs
            game.advance(5000, emptyMap())
            assertEquals(before, game.phaseMs)
            game.advance(20, mapOf(1 to pose()))
            game.advance(300, reach(lane))
            assertNull(game.choices[0].locked)
            game.advance(120, reach(lane))
            assertEquals(lane, game.choices[0].locked)
        }
    }

    @Test fun difficultyCardsShowTheGoalForTheActualChapterLength() {
        for (level in GameDifficulty.entries) for (seconds in listOf(15, 45, 120, 300)) {
            val menu = settings.copy(roundSeconds = seconds).withDifficulty(GameKind.PEARL_QUEST, level)
            val levelSettings = menu.copy(roundSeconds = minOf(menu.roundSeconds, menu.mechanics.pearl.roundSeconds))
            assertEquals(GameKind.PEARL_QUEST.roundGoal(levelSettings), GameKind.PEARL_QUEST.roundGoal(menu))
        }
    }

    @Test fun shortestRoundCanBeWonEvenAtTheSlowestSettings() {
        val longest = PearlSettings(roundSeconds = 15, lookMs = 2200, coverMs = 700, answerMs = 2200,
            moves = 5, passMs = 1100, choiceMs = 9000, holdMs = 800)
        for (chapter in chapters) for (difficulty in GameDifficulty.entries) {
            val rules = settings.copy(roundSeconds = 15, mechanics = settings.mechanics.copy(pearl = longest))
                .withDifficulty(GameKind.PEARL_QUEST, difficulty)
            val game = PearlQuest(rules, chapter, Random(1))
            repeat(15000 / 40) {
                val pointing = game.phase == PearlPhase.CHOOSE && game.phaseMs > 400
                game.advance(40, if (pointing) mapOf(0 to pose(game.answer)) else idle)
            }
            assertTrue("$chapter $difficulty", game.wins >= GameKind.PEARL_QUEST.roundGoal(rules).target)
        }
    }
}
