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

class GroceryTest {
    private fun shop(seed: Int = 17, group: Int = 6, protection: Long = 3000) = ZombieStreetLogic(
        6000, 1700, 400, protection, 120000, 1f, Random(seed), market = true,
        waveSize = group, bonusEveryBreaks = 1, shieldHitsPerPickup = 2,
    ).also { it.advance(0) }

    private fun aim(side: Int) = StreetAim.from(StreetAim.CENTER, side.toFloat(), .38f)
    private val ZombieStreetLogic.customer get() = walkers.single { it.shopper }

    private fun ZombieStreetLogic.waitForSupply() {
        // The last heavy starts in the second row, behind the first two approaches.
        if (now < 5100) advance(5100 - now)
        advance(walkers.maxOf { it.arrives } - now)
        assertTrue(supplyBreak)
    }

    @Test fun pointingIsFreeAndOnlyFirstPulseOnTheCartCostsOneHeart() {
        for (seed in 1..20) {
            val game = shop(seed)
            val customer = game.customer
            val aim = aim(customer.side)
            assertSame(customer, game.nearest(customer.side))
            assertFalse(checkNotNull(game.nextThreat).shopper)
            assertEquals(Point(customer.x(0), customer.chest(0)), game.sight(aim))
            val shot = checkNotNull(game.fire(aim))
            game.fire(aim)
            game.advance(shot.arrives - 1)
            assertEquals(0, game.impacts)
            val results = mutableListOf<StreetHit>()
            game.advance(1, onShot = { _, hit -> results += hit })
            assertEquals(listOf(StreetHit.SHOPPER, StreetHit.MISS), results)
            assertEquals(1, game.impacts)
            assertEquals(0, game.cleared)
            assertNull(game.nearest(customer.side))
        }
    }

    @Test fun aCustomerDoesNotAttackOrAffectEnemyQuotaAndHasASeparateAisle() {
        val aisles = mutableSetOf<Int>()
        for (size in 3..8) for (seed in 1..12) {
            val game = shop(seed, group = size)
            val side = game.customer.side
            aisles += side
            val contacts = mutableListOf<StreetWalker>()
            game.advance(6000, onContact = { walker, _ -> contacts += walker })
            assertTrue(contacts.none { it.shopper })
            assertEquals(1, contacts.size)
            assertEquals(1, game.impacts)
            assertEquals(0, game.cleared)
            assertNull(game.nearest(side))
            game.waitForSupply()
            game.advance(game.supplyUntil - game.now)
            assertNotEquals(side, game.customer.side)
            assertEquals(1, game.customer.costume)
            val secondLane = game.customer.side
            game.advance(4300)
            assertEquals(size, game.walkers.count { !it.shopper })
            assertTrue(game.walkers.all { (it.side == secondLane) == it.shopper })
        }
        assertEquals(setOf(-1, 0, 1), aisles)
    }

    @Test fun crowdedRowsNeverDriftIntoAnotherAislesAimZone() {
        val game = shop(group = 8)
        repeat(2400) {
            game.advance(50)
            for (actor in game.walkers) {
                val projected = StreetAim.from(actor.x(game.now), 0f, .38f)
                assertEquals("Lost lane at ${game.now} ms, row ${actor.row}", actor.side, projected.side)
            }
        }
    }

    @Test fun normalZombieKillsLeaveShoppersAndHeartsIntact() {
        val game = shop()
        val shopper = game.customer
        val zombie = checkNotNull(game.nextThreat)
        game.fire(aim(zombie.side))
        game.advance(400)
        assertEquals(1, game.cleared)
        assertEquals(0, game.impacts)
        assertSame(shopper, game.customer)
        assertNull(game.nextThreat)
    }

    @Test fun closeKickOnShopperDoesNotScoreOrExtendRecovery() {
        val game = shop()
        val side = game.customer.side
        assertNull(game.kick(side, 1200, 2, 250))
        game.advance(5100)
        val contact = checkNotNull(game.kick(side, 1200, 2, 250))
        assertEquals(StreetHit.SHOPPER, contact.hit)
        assertEquals(0, game.cleared)
        assertEquals(1, game.impacts)
        val hits = mutableListOf<Boolean>()
        val thirdArrival = game.walkers.sortedBy { it.arrives }[2].arrives
        game.advance(thirdArrival - game.now, onContact = { _, lost -> hits += lost })
        assertEquals(listOf(false, false, true), hits)
        assertEquals(2, game.impacts)
    }

    @Test fun anAccidentalShotBypassesTheShieldButDoesNotConsumeIt() {
        val game = shop()
        game.heartsAtRisk = false
        game.waitForSupply()
        assertEquals(StreetBonus.SHIELD, game.claimBonus(if (game.bonusSide == -1) 0f else 1920f))
        game.heartsAtRisk = true
        game.advance(game.supplyUntil - game.now)
        game.fire(aim(game.customer.side))
        game.advance(400)
        assertEquals(1, game.impacts)
        assertEquals(2, game.shieldHits)
    }

    @Test fun warmupAndAnActiveRecoveryProtectAgainstACartHit() {
        val game = shop()
        game.heartsAtRisk = false
        game.fire(aim(game.customer.side))
        game.advance(400, onShot = { _, hit -> assertEquals(StreetHit.PROTECTED_SHOPPER, hit) })
        assertEquals(0, game.impacts)
        val protected = shop(protection = 12000)
        protected.waitForSupply()
        protected.advance(protected.supplyUntil - protected.now)
        protected.fire(aim(protected.customer.side))
        protected.advance(400, onShot = { _, hit -> assertEquals(StreetHit.PROTECTED_SHOPPER, hit) })
        assertEquals(1, protected.impacts)
    }

    @Test fun oneRemainingHeartEndsTheRoundOnCustomerImpact() {
        val game = shop()
        val objective = ObjectiveLogic(GameKind.ZOMBIE_STREET.roundGoal(AppSettings(
            hazardPracticeSeconds = 0, mistakeLimit = 1,
        )))
        game.fire(aim(game.customer.side))
        game.advance(400)
        val summary = GameSummary("Playing", 90, listOf(game.cleared), game.impacts)
        assertTrue(objective.advance(summary, 400))
        assertEquals(0, objective.remainingMistakes)
        assertEquals(RoundResult.TOO_MANY_MISTAKES, objective.result)
    }
}
