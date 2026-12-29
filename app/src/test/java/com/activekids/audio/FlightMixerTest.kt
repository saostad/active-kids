package com.activekids.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FlightMixerTest {
    private val cruising = FlightAudio(870f, 0f, 0f, 0f, surge = false, impactPan = null, pass = null)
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
    fun clusteredCrashesShareOnePannedThudAndTheNextCrashStillSounds() {
        val state = cruising.copy(impactPan = 1f)
        val single = mixer("impact").render(state, frames = 4)
        assertTrue(single[1] > single[0] && single[0] > 0)
        val together = mixer("impact")
        together.update(state)
        val start = together.render(state.copy(impactPan = -1f), frames = 2)
        val end = together.render(state.copy(impactPan = 0f), frames = 2)
        assertArrayEquals(single, start + end)
        assertArrayEquals(single, together.render(state, frames = 4))
    }

    @Test
    fun mutingImpactsLeavesTheEngineAndPassingSoundsAlone() {
        val withImpact = cruising.copy(impactPan = 0f, pass = 1f)
        val muted = FlightMixer(impactLevel = { 0f }) { shortArrayOf(8000, 4000, -4000, -8000) }
        val baseline = mixer("engine", "wind", "pass").render(withImpact.copy(impactPan = null))
        assertTrue(baseline.any { it != 0.toShort() })
        assertArrayEquals(baseline, muted.render(withImpact))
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
