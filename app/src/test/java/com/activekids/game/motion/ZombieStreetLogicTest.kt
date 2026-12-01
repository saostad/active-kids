package com.activekids.game.motion

import com.activekids.game.GameKind
import com.activekids.game.GameSummary
import com.activekids.game.ObjectiveLogic
import com.activekids.game.RoundResult
import com.activekids.game.roundGoal
import com.activekids.settings.AppSettings
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class ZombieStreetLogicTest {
    private fun street() = ZombieStreetLogic(6000, 1700, 400, 3000, 30000, 1f, Random(17))

    @Test fun bothAlleysSendWalkersAndOnlyForegroundContactCostsAHeart() {
        val s = street()
        s.advance(5999)
        assertEquals(setOf(-1, 1), s.walkers.map { it.side }.toSet())
        assertEquals(0, s.impacts)
        val first = s.walkers.first()
        assertTrue(first.height(s.now) > 1080f)
        assertTrue(first.feet(s.now) > 1080f)
        s.advance(1)
        assertEquals(1, s.impacts)
        s.advance(1700)
        assertEquals(1, s.impacts)
        s.advance(1700)
        assertEquals(2, s.impacts)
    }

    @Test fun lightMustReachTheAimedWalkerAndScoresItOnlyOnce() {
        val s = street()
        s.advance(0)
        val first = s.walkers.single()
        s.fire(-first.side)
        s.advance(400)
        assertEquals(0, s.cleared)
        s.fire(first.side)
        s.fire(first.side)
        val pulse = s.pulses.first()
        assertEquals(first.x(pulse.arrives), pulse.x, 0.001f)
        assertEquals(first.chest(pulse.arrives), pulse.y, 0.001f)
        s.advance(pulse.arrives - s.now - 1)
        assertEquals(0, s.cleared)
        s.advance(1)
        assertEquals(1, s.cleared)
        s.advance(first.arrives - s.now)
        assertEquals(0, s.impacts)
    }

    @Test fun frameRateDoesNotChangeContactsAndProtectsAgainstHeartPiling() {
        val smooth = street()
        repeat(1000) { smooth.advance(16) }
        val slow = street()
        slow.advance(16000)
        assertEquals(smooth.walkers, slow.walkers)
        assertEquals(smooth.impacts, slow.impacts)
    }

    @Test fun accuratePlayerWinsAndIdlePlayerCanLoseTheRound() {
        val settings = AppSettings(roundSeconds = 30, hazardPracticeSeconds = 0, mistakeLimit = 2)
        fun play(aim: Boolean): RoundResult? {
            val s = street()
            val objective = ObjectiveLogic(GameKind.ZOMBIE_STREET.roundGoal(settings))
            repeat(300) {
                if (aim && s.pulses.isEmpty()) s.walkers.firstOrNull()?.let { s.fire(it.side) }
                s.advance(100)
                val left = ((30000 - s.now + 999) / 1000).toInt()
                objective.advance(GameSummary("Playing", left, listOf(s.cleared), s.impacts), 100)
            }
            return objective.result
        }
        assertEquals(RoundResult.WON, play(true))
        assertEquals(RoundResult.TOO_MANY_MISTAKES, play(false))
    }
}
