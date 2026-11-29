package com.activekids.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class SoundSamplesTest {
    @Test
    fun everyCueHasAudibleSamplesAndCleanEndpoints() {
        for (cue in SoundFx.Sfx.entries) {
            val samples = SoundSamples.render(cue)
            assertTrue(cue.name, samples.size >= SoundSamples.SAMPLE_RATE / 20)
            assertTrue(cue.name, samples.any { abs(it.toInt()) > 2000 })
            assertEquals(cue.name, 0, samples.first().toInt())
            assertTrue(cue.name, abs(samples.last().toInt()) < 100)
        }
    }

    @Test
    fun majorEventsUseDistinctCues() {
        val inputs = listOf(SoundFx.Sfx.TICK, SoundFx.Sfx.GO, SoundFx.Sfx.POP, SoundFx.Sfx.BOING,
            SoundFx.Sfx.HIT, SoundFx.Sfx.JUMP, SoundFx.Sfx.FINISH, SoundFx.Sfx.LOSS)
        val samples = inputs.map(SoundSamples::render)
        samples.forEachIndexed { index, sample ->
            for (other in samples.take(index)) assertFalse(sample.contentEquals(other))
        }
    }
}
