package com.activekids.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FlightMixerTest {
    private val cruising = FlightAudio(870f, 0f, 0f, 0f, surge = false, impact = false, pass = null)
    private fun mixer(vararg audible: String) = FlightMixer { name ->
        if (name in audible) shortArrayOf(8000, 4000, -4000, -8000) else ShortArray(4)
    }

    private fun FlightMixer.render(state: FlightAudio, frames: Int = 8): ShortArray {
        update(state)
        return ShortArray(frames * 2).also(::mix)
    }

    @Test
    fun oddDeviceBufferAndShortWritesKeepBothChannelsTogether() {
        val block = ShortArray(flightBlockSamples(11)) { it.toShort() }
        val sent = ArrayList<Short>()
        writeStereoBlock(block) { offset, requested ->
            val n = minOf(4, requested - requested % 2)
            sent.addAll(block.slice(offset until offset + n))
            n
        }
        assertArrayEquals(ShortArray(10) { it.toShort() }, sent.toShortArray())
    }

    @Test(expected = IllegalStateException::class)
    fun failedWriteStopsInsteadOfSpinning() {
        writeStereoBlock(ShortArray(8)) { _, _ -> -6 }
    }

    @Test
    fun passIsPannedAndDoesNotRetriggerOnAnotherBuffer() {
        val mixer = mixer("pass")
        val samples = mixer.render(cruising.copy(pass = 1f))
        assertTrue(samples[1] > samples[0] && samples[0] > 0)
        assertTrue(samples.drop(8).all { it.toInt() == 0 })
        assertArrayEquals(ShortArray(16), mixer.render(cruising))
    }

    @Test
    fun skimOnlySoundsAtWallAndFollowsThePilot() {
        val mixer = mixer("skim")
        assertArrayEquals(ShortArray(16), mixer.render(cruising))
        val left = mixer.render(cruising.copy(bank = -.9f, skim = 1f))
        assertTrue(left[8] > left[9])
        val right = mixer.render(cruising.copy(bank = .9f, skim = 1f))
        assertTrue(right[14] > right[15]) // Negative sample, stronger magnitude on right.
    }

    @Test
    fun boostChangesEnginePitchAndSilenceBetweenMixesDoesNotAdvanceIt() {
        val steady = mixer("engine")
        val boosted = mixer("engine")
        assertArrayEquals(steady.render(cruising), boosted.render(cruising))
        val fast = boosted.render(cruising.copy(speed = 1218f, thrust = 1f))
        assertFalse(steady.render(cruising).contentEquals(fast))
        val resumed = mixer("engine")
        resumed.render(cruising)
        repeat(10) { resumed.update(cruising) }
        assertArrayEquals(fast, resumed.render(cruising.copy(speed = 1218f, thrust = 1f)))
    }
}
