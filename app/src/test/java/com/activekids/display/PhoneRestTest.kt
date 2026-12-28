package com.activekids.display

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneRestTest {
    private val rest = PhoneRest()
    private fun at(seconds: Int, onTv: Boolean = true, needed: Boolean = false) = rest.resting(seconds * 1_000L, onTv, 20, needed)

    @Test
    fun goesDarkOnlyWhenNobodyTouchedItForAWhile() {
        rest.wake(100_000L)
        assertFalse(at(119))
        assertTrue(at(120))
        rest.wake(130_000L)
        assertFalse(at(130))
        assertFalse(at(149))
        assertTrue(at(150))
    }

    @Test
    fun staysLitWithoutATvAndCountsFromTheMomentOneIsPluggedIn() {
        assertFalse(at(500, onTv = false))
        assertFalse(at(501))
        assertFalse(at(519))
        assertTrue(at(520))
        assertFalse("The TV was unplugged", at(521, onTv = false))
    }

    @Test
    fun staysLitWhileSomebodyUsesTheSettings() {
        assertFalse(at(500, needed = true))
        assertFalse(at(519))
        assertTrue(at(520))
    }
}
