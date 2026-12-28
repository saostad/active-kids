package com.activekids.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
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

    /** The player takes raw 16-bit samples. A cut that starts or ends in the middle of a wave clicks. */
    @Test
    fun trailDashRecordingsAreCleanAndLoudEnough() {
        fun peak(name: String): Int {
            val bytes = File("src/main/assets/trail_dash/sfx_$name.pcm").readBytes()
            assertEquals(name, 0, bytes.size % Short.SIZE_BYTES)
            val samples = ShortArray(bytes.size / Short.SIZE_BYTES)
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples)
            assertTrue(name, samples.size in SoundSamples.SAMPLE_RATE / 3..SoundSamples.SAMPLE_RATE * 3)
            assertEquals(name, 0, samples.first().toInt())
            assertEquals(name, 0, samples.last().toInt())
            // A bang that starts late is heard after its picture.
            val peak = samples.maxOf { abs(it.toInt()) }
            if (name !in setOf("rocket_fly", "bomb_fall")) {
                assertTrue(name, samples.indexOfFirst { abs(it.toInt()) > peak / 3 } < SoundSamples.SAMPLE_RATE / 50)
            }
            return peak
        }
        val loud = listOf("explosion", "rocket_hit", "ball_hit", "crash", "smash").map(::peak)
        assertTrue("$loud", loud.all { it > 24_000 } && loud.max() == loud.first())
        // What only announces a hit stays well below it.
        for (name in listOf("rocket_fly", "bomb_fall")) assertTrue(name, peak(name) in 8_000..18_000)
    }
}
