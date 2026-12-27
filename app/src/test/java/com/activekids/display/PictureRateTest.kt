package com.activekids.display

import android.os.PowerManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PictureRateTest {
    private val phone = listOf(120.00001f, 60.000004f)

    /** Plays [seconds] on a phone that manages [able] pictures a second; returns the rate at each second. */
    private fun play(rate: PictureRate, seconds: IntRange, rates: List<Float> = phone, most: Int = 120, able: (Int) -> Int = { 120 }, heat: (Int) -> Int = { 0 }): List<Int> {
        var current = 60f
        return seconds.map { s ->
            current = rate.choose(s * 1_000L, rates, most, current, minOf(able(s), current.toInt()), heat(s))
            current.toInt()
        }
    }

    @Test
    fun takesTheFastestRateTheDisplayAndSettingsAllow() {
        assertEquals(setOf(120), play(PictureRate(), 0..60).toSet())
        assertEquals(setOf(60), play(PictureRate(), 0..60, most = 60).toSet())
        assertEquals(setOf(60), play(PictureRate(), 0..60, rates = listOf(60f, 59.9402f)).toSet())
        // A TV with only 50 Hz still gets a picture.
        assertEquals(setOf(50), play(PictureRate(), 0..10, rates = listOf(50f)).toSet())
    }

    @Test
    fun aPhoneThatCannotKeepUpGetsTheSteadyRateAndTriesAgainLater() {
        val rate = PictureRate()
        val seen = play(rate, 0..200, able = { 80 })
        assertEquals(120, seen.first())
        assertEquals(60, seen[12])
        assertEquals(setOf(60), seen.drop(12).toSet())
        assertEquals(PictureLimit.SLOW, rate.limit)
        assertEquals(120, play(rate, 201..400).last())
        assertNull(rate.limit)
    }

    @Test
    fun aShortStutterKeepsTheFastRate() {
        assertEquals(setOf(120), play(PictureRate(), 0..100, able = { if (it % 20 < 3) 70 else 120 }).toSet())
    }

    @Test
    fun aHotPhoneGetsTheSteadyRateUntilItHasCooledDown() {
        val rate = PictureRate()
        val seen = play(rate, 0..300, heat = { if (it in 50..100) PowerManager.THERMAL_STATUS_SEVERE else PowerManager.THERMAL_STATUS_LIGHT })
        assertEquals(120, seen[49])
        assertEquals(setOf(60), seen.subList(50, 155).toSet())
        assertEquals(120, seen[165])
    }
}
