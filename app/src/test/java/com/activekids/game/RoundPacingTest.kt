package com.activekids.game

import com.activekids.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoundPacingTest {
    @Test
    fun oneSecondOfDisplayFramesAdvancesOneSecondOfGameTime() {
        for (hz in listOf(60, 90, 120)) {
            fun frame(i: Int) = i * 1_000_000_000L / hz
            assertEquals("$hz Hz", 1000L, (1..hz).sumOf { frameDeltaMs(frame(it - 1), frame(it)) })
        }
    }

    @Test
    fun defaultPlayFullRoundKeepsPlayingPastMinimumWinUntilTimerEnds() {
        val settings = AppSettings(roundSeconds = 75, minimumWinSeconds = 45)
        val goal = GameKind.TRAIL_DASH.roundGoal(settings)
        assertTrue(goal.playFullRound)
        assertEquals(75_000L, goal.earliestWinMs)
        val objective = ObjectiveLogic(goal)
        objective.advance(GameSummary("Get ready", settings.roundSeconds, listOf(0)), 3_000)
        objective.advance(GameSummary("Playing", 55, listOf(goal.target)), 20_000)
        assertTrue(objective.goalMet)
        assertNull(objective.result)
        objective.advance(GameSummary("Playing", 30, listOf(goal.target + 4)), 25_000)
        assertNull(objective.result)
        objective.advance(GameSummary("Playing", 10, listOf(goal.target + 9)), 20_000)
        assertNull(objective.result)
        objective.advance(GameSummary("Finished", 0, listOf(goal.target + 12)), 10_000)
        assertEquals(RoundResult.WON, objective.result)
    }

    @Test
    fun aQuickScoreDoesNotEndTheRoundAndCountdownTimeDoesNotCount() {
        val settings = AppSettings(playFullRound = false)
        val goal = GameKind.BUBBLE_POP.roundGoal(settings)
        val objective = ObjectiveLogic(goal)
        objective.advance(GameSummary("Get ready", settings.roundSeconds, listOf(0)), 3_000)
        objective.advance(GameSummary("Playing", 100, listOf(goal.target)), 20_000)
        assertNull(objective.result)
        assertEquals(25L, objective.winSecondsLeft)
        objective.advance(GameSummary("Playing", 75, listOf(goal.target + 1)), 25_000)
        assertEquals(RoundResult.WON, objective.result)
    }

    @Test
    fun practiceMistakesAreNeverChargedAfterTheWarmUp() {
        val settings = AppSettings(roundSeconds = 75, mistakeLimit = 4)
        val objective = ObjectiveLogic(GameKind.METEOR_SHIELD.roundGoal(settings))
        objective.advance(GameSummary("Playing", 46, listOf(0), mistakes = 12), 29_000)
        assertNull(objective.result)
        assertEquals(4, objective.remainingMistakes)
        objective.advance(GameSummary("Playing", 45, listOf(0), mistakes = 12), 1_000)
        assertEquals(4, objective.remainingMistakes)
        objective.advance(GameSummary("Playing", 44, listOf(0), mistakes = 13), 1_000)
        assertEquals(3, objective.remainingMistakes)
        assertEquals(3L, objective.recoverySecondsLeft())
    }

    @Test
    fun batchedAndRapidHitsCostOneHeartUntilRecoveryExpires() {
        val settings = AppSettings(mistakeLimit = 3, heartRecoverySeconds = 2)
        val objective = ObjectiveLogic(GameKind.SOCCER_GOALIE.roundGoal(settings))
        fun playing(mistakes: Int, dtMs: Long) =
            objective.advance(GameSummary("Playing", 60, listOf(0), mistakes = mistakes), dtMs)

        assertTrue(playing(3, 100))
        assertEquals(2, objective.remainingMistakes)
        assertEquals(2L, objective.recoverySecondsLeft())
        assertFalse(playing(5, 1_999))
        assertEquals(2, objective.remainingMistakes)
        assertEquals(1L, objective.recoverySecondsLeft())
        objective.advance(GameSummary("Waiting for player", 60, listOf(0), mistakes = 5), 5_000)
        assertEquals(1L, objective.recoverySecondsLeft())
        assertFalse(playing(5, 1))
        assertEquals(0L, objective.recoverySecondsLeft())
        assertTrue(playing(6, 1))
        assertEquals(1, objective.remainingMistakes)
    }

    @Test
    fun eachPlayerRecoversIndependentlyAndCanBeHitAtTheDeadline() {
        val settings = AppSettings(mistakeLimit = 3, hazardPracticeSeconds = 0, heartRecoverySeconds = 4)
        val objective = ObjectiveLogic(GameKind.METEOR_SHIELD.roundGoal(settings))
        fun playing(p1: Int, p2: Int, dtMs: Long) =
            objective.advance(GameSummary("Playing", 60, listOf(0, 0), playerMistakes = mapOf(0 to p1, 1 to p2)), dtMs)

        playing(1, 0, 100)
        playing(2, 1, 500)
        assertEquals(mapOf(0 to 2, 1 to 2), objective.playerRemainingMistakes)
        playing(3, 2, 3_500)
        assertEquals(mapOf(0 to 1, 1 to 2), objective.playerRemainingMistakes)
        playing(4, 3, 500)
        assertEquals(mapOf(0 to 1, 1 to 1), objective.playerRemainingMistakes)
    }

    @Test
    fun intentionallyShortRoundsStillEndAndCanBeWon() {
        val settings = AppSettings(roundSeconds = 15)
        val goal = GameKind.BUBBLE_POP.roundGoal(settings)
        assertEquals(15_000L, goal.earliestWinMs)
        assertEquals(7_500L, goal.practiceMs)
        val objective = ObjectiveLogic(goal)
        objective.advance(GameSummary("Playing", 3, listOf(goal.target)), 12_000)
        assertNull(objective.result)
        objective.advance(GameSummary("Finished", 0, listOf(goal.target)), 3_000)
        assertEquals(RoundResult.WON, objective.result)
    }

    @Test
    fun multiplayerEliminatesOnlyOutOfHeartsPlayerAndContinuesUntilAllOutOrRoundEnds() {
        val settings = AppSettings(roundSeconds = 75, mistakeLimit = 2, hazardPracticeSeconds = 0)
        val goal = GameKind.TRAIL_DASH.roundGoal(settings)
        val winRound = ObjectiveLogic(goal)
        winRound.advance(GameSummary("Playing", 74, listOf(0, 0), mistakes = 0, playerMistakes = mapOf(0 to 0, 1 to 0)), 1_000)
        winRound.advance(GameSummary("Playing", 63, listOf(1, 3), mistakes = 1, playerMistakes = mapOf(0 to 1, 1 to 0)), 11_000)
        // P1 loses the last heart while P2 still has both hearts.
        winRound.advance(GameSummary("Playing", 60, listOf(2, 5), mistakes = 2, playerMistakes = mapOf(0 to 2, 1 to 0)), 3_000)
        assertNull(winRound.result)
        assertEquals(setOf(0), winRound.eliminatedSlots)
        assertEquals(mapOf(0 to 0, 1 to 2), winRound.playerRemainingMistakes)
        // P2 continues scoring and finishes the round -> WON!
        winRound.advance(GameSummary("Finished", 0, listOf(2, goal.target + 4), mistakes = 3, playerMistakes = mapOf(0 to 2, 1 to 1)), 60_000)
        assertEquals(RoundResult.WON, winRound.result)

        // When P2 also loses all remaining hearts, the whole game ends with TOO_MANY_MISTAKES.
        val allOut = ObjectiveLogic(goal)
        allOut.advance(GameSummary("Playing", 74, listOf(0, 0), mistakes = 0, playerMistakes = mapOf(0 to 0, 1 to 0)), 1_000)
        allOut.advance(GameSummary("Playing", 63, listOf(1, 2), mistakes = 1, playerMistakes = mapOf(0 to 1, 1 to 0)), 11_000)
        allOut.advance(GameSummary("Playing", 60, listOf(1, 2), mistakes = 2, playerMistakes = mapOf(0 to 2, 1 to 0)), 3_000)
        assertNull(allOut.result)
        allOut.advance(GameSummary("Playing", 48, listOf(1, 2), mistakes = 3, playerMistakes = mapOf(0 to 2, 1 to 1)), 12_000)
        allOut.advance(GameSummary("Playing", 45, listOf(1, 3), mistakes = 4, playerMistakes = mapOf(0 to 2, 1 to 2)), 3_000)
        assertEquals(setOf(0, 1), allOut.eliminatedSlots)
        assertEquals(RoundResult.TOO_MANY_MISTAKES, allOut.result)
    }

    @Test
    fun soloPlayerWithPerPlayerMistakesEndsImmediatelyWhenOutOfHearts() {
        val settings = AppSettings(roundSeconds = 75, mistakeLimit = 1, hazardPracticeSeconds = 0)
        val objective = ObjectiveLogic(GameKind.TRAIL_DASH.roundGoal(settings))
        objective.advance(GameSummary("Playing", 74, listOf(0), mistakes = 1, playerMistakes = mapOf(0 to 1)), 1_000)
        assertEquals(setOf(0), objective.eliminatedSlots)
        assertEquals(RoundResult.TOO_MANY_MISTAKES, objective.result)
    }

    @Test
    fun crystalRepairRestoresAlivePlayerHeartButNeverRevivesEliminatedPlayer() {
        val settings = AppSettings(roundSeconds = 75, mistakeLimit = 3, hazardPracticeSeconds = 0)
        val objective = ObjectiveLogic(GameKind.METEOR_SHIELD.roundGoal(settings))
        objective.advance(GameSummary("Playing", 74, listOf(0, 0), mistakes = 0, playerMistakes = mapOf(0 to 0, 1 to 0)), 1_000)
        // P1 loses all three hearts. P2 loses two.
        objective.advance(GameSummary("Playing", 66, listOf(1, 2), mistakes = 2, playerMistakes = mapOf(0 to 1, 1 to 1)), 8_000)
        objective.advance(GameSummary("Playing", 63, listOf(1, 3), mistakes = 4, playerMistakes = mapOf(0 to 2, 1 to 2)), 3_000)
        objective.advance(GameSummary("Playing", 60, listOf(1, 4), mistakes = 5, playerMistakes = mapOf(0 to 3, 1 to 2)), 3_000)
        assertEquals(mapOf(0 to 0, 1 to 1), objective.playerRemainingMistakes)
        assertEquals(setOf(0), objective.eliminatedSlots)

        // Crystal repair reduces count on both slots: P2 heals to 2 hearts, eliminated P1 stays at 0 & eliminated.
        objective.advance(GameSummary("Playing", 55, listOf(1, 6), mistakes = 3, playerMistakes = mapOf(0 to 2, 1 to 1)), 5_000)
        assertEquals(mapOf(0 to 0, 1 to 2), objective.playerRemainingMistakes)
        assertEquals(setOf(0), objective.eliminatedSlots)
        assertNull(objective.result)
    }

    @Test
    fun effectiveTrackerMaxSlotsClampsToActiveGamePlayerLimit() {
        fun stubGame(scoreCount: Int, finished: Boolean = false) = object : Game {
            override val kind = GameKind.METEOR_SHIELD
            override val roundFinished = finished
            override fun update(
                dtMs: Long,
                players: List<com.activekids.pose.TrackedPlayer>,
                transform: com.activekids.pose.FrameTransform?,
                settings: AppSettings,
            ) {}
            override fun draw(canvas: android.graphics.Canvas) {}
            override fun summary() = GameSummary("Playing", 60, List(scoreCount) { 0 })
        }
        assertEquals(3, effectiveTrackerMaxSlots(3, null))
        assertEquals(2, effectiveTrackerMaxSlots(3, stubGame(2)))
        assertEquals(1, effectiveTrackerMaxSlots(3, stubGame(1)))
        assertEquals(2, effectiveTrackerMaxSlots(2, stubGame(4)))
        assertEquals(3, effectiveTrackerMaxSlots(3, stubGame(2, finished = true)))
    }

    @Test
    fun voluntarilyDepartedPartnerDoesNotBlockRoundEndingWhenRemainingPlayerOutOfHearts() {
        val settings = AppSettings(roundSeconds = 75, mistakeLimit = 3, hazardPracticeSeconds = 0)
        val objective = ObjectiveLogic(GameKind.TRAIL_DASH.roundGoal(settings))
        objective.advance(GameSummary("Playing", 74, listOf(0, 0), mistakes = 0, playerMistakes = mapOf(0 to 0, 1 to 0)), 1_000)

        // P2 departs voluntarily (no longer reported in playerMistakes) with 3 hearts remaining; P1 stays and takes 3 hits.
        objective.advance(GameSummary("Playing", 65, listOf(3, 0), mistakes = 1, playerMistakes = mapOf(0 to 1)), 9_000)
        objective.advance(GameSummary("Playing", 60, listOf(4, 0), mistakes = 2, playerMistakes = mapOf(0 to 2)), 5_000)
        assertNull(objective.result)
        assertEquals(1, objective.remainingMistakes)

        objective.advance(GameSummary("Playing", 50, listOf(4, 0), mistakes = 3, playerMistakes = mapOf(0 to 3)), 10_000)
        assertEquals(0, objective.remainingMistakes)
        assertEquals(RoundResult.TOO_MANY_MISTAKES, objective.result)
    }
}
