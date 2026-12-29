package com.activekids.game.motion

import com.activekids.game.GameProgressRepository
import com.activekids.game.motion.TrailMomentum.Move
import com.activekids.settings.AppSettings
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class TrailMomentumTest {
    private val settings = AppSettings(runnerComboSeconds = 4f, runnerBurstSeconds = 1.5f)

    @Test
    fun oneActionCannotMaintainAChainAndOnlyMovingTimeConsumesIt() {
        val meter = TrailMomentum(settings)
        assertFalse(meter.earn(Move.SLIDE))
        meter.advance(3900)
        assertFalse(meter.earn(Move.SLIDE, precise = true))
        meter.advance(100)
        assertEquals(0, meter.charge)
        meter.earn(Move.JUMP, precise = true)
        meter.advance(0)
        assertEquals(2, meter.charge)
        assertTrue(meter.earn(Move.TURN))
        assertEquals(1500L, meter.burstMs)
        assertFalse(meter.spend())
        meter.advance(1499)
        assertTrue(meter.active)
        meter.advance(1)
        assertFalse(meter.active)
    }

    @Test
    fun aComebackStillRequiresActionsAndEarlySpendingPaysLess() {
        val m = TrailMomentum(settings)
        m.trailing = true
        m.advance(5000)
        assertEquals(0, m.charge)
        assertFalse(m.earn(Move.ROLL))
        assertEquals(2, m.charge)
        assertTrue(m.spend())
        assertTrue(m.burstMs in 1 until 1500L)
        m.crash()
        assertFalse(m.active)
        m.trailing = false
        m.earn(Move.JUMP)
        m.crash()
        assertFalse(m.spend())
        m.shortcut()
        assertEquals(1500L, m.burstMs)
        val off = TrailMomentum(settings.copy(runnerBurstSeconds = 0f))
        off.shortcut()
        assertFalse(off.active)
        assertFalse(off.earn(Move.DODGE, precise = true))
        assertEquals(0, off.charge)
    }

    @Test
    fun freeBurstMovesTheJetFasterWithoutSpendingFuelOrDisablingWallHits() {
        val fast = JetstreamRace(settings, Random(12))
        val cruise = JetstreamRace(settings, Random(12))
        fast.trickBoost = true
        cruise.advance(350, 0f, false)
        fast.advance(350, 0f, false)
        assertTrue(fast.distance > cruise.distance)
        assertEquals(1f, fast.fuel, .001f)
        fast.advance(800, fast.fullLean, false)
        assertEquals(1, fast.hits)
        assertEquals(0f, fast.fuel, .001f)
    }

    @Test
    fun aPaceMarkerFollowsMeasuredSplitsAndCannotAffectRaceOrder() {
        val repo = GameProgressRepository()
        fun race() = TrailPace(repo, "course", false, 60)
        val a = race()
        a.update(1000, .25f)
        a.update(4000, .50f)
        a.update(6000, 1f)
        assertNull(a.ghost)
        a.save()
        val b = race()
        b.update(1000, .15f)
        assertEquals(.25f, b.ghost!!, .001f)
        b.update(2500, .3f)
        assertEquals(.375f, b.ghost!!, .001f)
        b.update(2500, .6f)
        assertEquals(.3f, b.share, .001f)
        b.update(7000, 1f)
        b.save()
        assertEquals(6000, repo.trailPace("course")!!.last())
        val c = race()
        c.update(5800, 1f)
        assertNotNull(c.difference)
        c.save()
        assertEquals(5800, repo.trailPace("course")!!.last())
        val partial = TrailPace(repo, "checkpoint", true, 60)
        partial.update(500, .6f)
        partial.save()
        assertEquals(60, repo.trailPace("checkpoint")!!.lastIndex)
        val retry = TrailPace(repo, "checkpoint", true, 60)
        retry.update(250, .52f)
        assertEquals(.55f, retry.ghost!!, .001f)
    }
}
