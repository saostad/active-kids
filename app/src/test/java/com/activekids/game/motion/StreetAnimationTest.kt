package com.activekids.game.motion

import com.activekids.settings.AppSettings
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class StreetAnimationTest {
    @Test fun bridgeAndMarketHaveTheirOwnCrewsWithoutDuplicatesEvenAtEight() {
        for (size in 3..8) for (bridge in listOf(true, false)) {
            val game = ZombieStreetLogic(6000, 1000, 400, 3000, 180000, 1f, Random(3),
                rooftop = bridge, market = !bridge, waveSize = size)
            val waves = mutableMapOf<Int, MutableSet<Int>>()
            game.advance(150000, onSpawn = {
                val seen = waves.getOrPut(game.wave) { mutableSetOf() }
                assertTrue("Repeated outfit ${it.costume} in wave ${game.wave}", seen.add(it.costume))
                val expected = when (it.role) {
                    StreetRole.HEAVY -> if (bridge) 8..8 else 23..23
                    StreetRole.RUNNER -> 9..10
                    StreetRole.WALKER -> if (bridge) 11..15 else 16..22
                    StreetRole.SHOPPER -> error("Shoppers have separate art")
                }
                assertTrue("Wrong outfit ${it.costume} for ${it.role}", it.costume in expected)
            })
            assertEquals(size, waves[2]?.size)
            assertEquals(if (bridge) (8..15).toSet() else (16..23).toSet(), waves.values.flatten().toSet())
        }
    }

    @Test fun oneCompleteStrideAndOneWayRecoveryUseGameplayTimeOnly() {
        val settings = AppSettings()
        val animation = StreetAnimation(settings)
        val stride = (settings.mechanics.zombieStrideSeconds * 1000).toLong()
        val walker = StreetWalker(1, -1, 8, 500, (settings.zombieApproachSeconds * 1000).toLong(),
            role = StreetRole.HEAVY)
        val hitAt = walker.born + stride
        val gait = (walker.born until hitAt).map { animation.frame(walker, it) }.distinct()
        assertEquals((0 until StreetAnimation.WALK).toList(), gait)
        assertEquals(0, animation.frame(walker, hitAt))
        val arrival = walker.arrives
        assertEquals(StreetHit.STAGGER, walker.strike(hitAt, 600))
        val frames = (hitAt until hitAt + 600).map { time ->
            val frame = animation.frame(walker, time)
            assertEquals(frame, animation.frame(walker, time))
            frame
        }
        assertEquals((StreetAnimation.WALK until StreetAnimation.FALL_START).toList(), frames.distinct())
        assertEquals(frames.sorted(), frames)
        assertEquals(0, animation.frame(walker, hitAt + 600))
        assertEquals(arrival + 600, walker.arrives)
        assertEquals(StreetHit.DEFEAT, walker.strike(hitAt + 601, 600))
        val fall = (0L until animation.fallMs).map { animation.fallFrame(it) }.distinct()
        assertEquals((36..47).toList(), fall)
        assertEquals(fall.last(), animation.fallFrame(animation.fallMs + 300))
    }

    @Test fun cadenceScalesWithApproachAndSettingsWithoutReschedulingContacts() {
        val initial = AppSettings(zombieApproachSeconds = 6f)
        val regular = StreetAnimation(initial.copy(mechanics = initial.mechanics.copy(zombieStrideSeconds = 1f)))
        val slow = StreetAnimation(initial.copy(mechanics = initial.mechanics.copy(zombieStrideSeconds = 1.5f)))
        val walker = StreetWalker(2, 1, 17, 0, 6000)
        val runner = walker.copy(costume = 10, role = StreetRole.RUNNER, travel = 3000)
        assertEquals(6, regular.frame(walker, 250))
        assertEquals(12, regular.frame(runner, 250))
        assertEquals(4, slow.frame(walker, 250))
        assertEquals(6000L, walker.arrives)
        assertEquals(3000L, runner.arrives)
    }

    @Test fun closeDefeatsRecedeFromContactWithoutCrossingTheHudOrMovingDistantBodies() {
        val animation = StreetAnimation(AppSettings())
        val horizon = 445f
        val feet = 1275f
        val hud = 900f
        val scales = (0..animation.fallMs).map { animation.fallScale(it, feet, horizon, hud) }
        assertEquals(1f, scales.first(), 0f)
        assertEquals(scales.sortedDescending(), scales)
        assertEquals(hud, horizon + (feet - horizon) * scales.last(), .01f)
        assertEquals(1f, animation.fallScale(animation.fallMs, 700f, horizon, hud), 0f)
    }
}
