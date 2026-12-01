package com.activekids.game.motion

import com.activekids.settings.AppSettings
import org.junit.Assert.*
import org.junit.Test

class StreetAmmoTest {
    private val settings = AppSettings(zombieReserve = 4, zombieReloadSeconds = 1f, zombieReloadHold = .5f)

    @Test fun manualReloadTakesTimeAndTransfersOnlyMissingShells() {
        val ammo = StreetAmmo(settings, automatic = false, emergency = false)
        assertTrue(ammo.consume())
        assertNull(ammo.advance(499, handsLow = true))
        ammo.interruptHold()
        assertNull(ammo.advance(499, handsLow = true))
        assertEquals(StreetAmmo.Event.STARTED, ammo.advance(1, handsLow = true))
        assertFalse(ammo.consume())
        assertNull(ammo.advance(999, handsLow = false))
        assertEquals(1, ammo.loaded)
        assertEquals(StreetAmmo.Event.READY, ammo.advance(1, handsLow = false))
        assertEquals(2, ammo.loaded)
        assertEquals(3, ammo.spare)
    }

    @Test fun onlyEasyCreatesEmergencyShellsAndAutoReloadWorks() {
        val tinyReserve = settings.copy(zombieReserve = 0)
        val easy = StreetAmmo(tinyReserve, automatic = true, emergency = true)
        val hard = StreetAmmo(tinyReserve, automatic = false, emergency = false)
        for (ammo in listOf(easy, hard)) {
            assertTrue(ammo.consume())
            assertTrue(ammo.consume())
            assertFalse(ammo.consume())
            assertTrue(ammo.dry)
        }
        assertNull(hard.advance(2000, handsLow = true))
        assertEquals(StreetAmmo.Event.EMERGENCY, easy.advance(10, handsLow = false))
        assertEquals(StreetAmmo.Event.STARTED, easy.advance(10, handsLow = false))
        assertEquals(StreetAmmo.Event.READY, easy.advance(1000, handsLow = false))
        assertEquals(2, easy.loaded)
        assertEquals(0, easy.spare)
        hard.supply(6)
        assertEquals(6, hard.spare)
    }
}
