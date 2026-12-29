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
    fun trailDashImpactsStartPromptlyAndFadeWithoutAClippedOrPiercingAttack() {
        fun recording(name: String): ShortArray {
            val bytes = File("src/main/assets/$name.pcm").readBytes()
            assertEquals(name, 0, bytes.size % Short.SIZE_BYTES)
            val samples = ShortArray(bytes.size / Short.SIZE_BYTES)
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples)
            assertEquals(name, 0, samples.first().toInt())
            assertEquals(name, 0, samples.last().toInt())
            return samples
        }
        val rate = SoundSamples.SAMPLE_RATE
        val impacts = listOf("ball_hit", "rocket_hit", "bomb_hit", "crash", "smash").map { "trail_dash/sfx_$it" } + "jetstream/impact"
        for (name in impacts) {
            val samples = recording(name)
            val peak = samples.maxOf { abs(it.toInt()) }
            assertTrue(name, samples.size in rate / 5..rate * 2 / 5)
            assertTrue("$name peak $peak", peak in 10_000..16_384)
            assertTrue(name, samples.indexOfFirst { abs(it.toInt()) > peak / 3 } in 0 until rate / 50)
            // Large sample-to-sample jumps bring back the harsh crack even at lower volume.
            val energy = samples.sumOf { it.toLong() * it }
            val edges = (1 until samples.size).sumOf {
                val jump = samples[it].toLong() - samples[it - 1]
                jump * jump
            }
            assertTrue("$name sharp edges", edges < energy / 12)
            assertTrue("$name lingering tail", samples.takeLast(rate / 20).all { abs(it.toInt()) < peak / 12 })
        }
        val shortCues = listOf("ball_fly", "rocket_fly", "bomb_fall", "guard", "pass")
        val signatures = shortCues.map { name ->
            val samples = recording("trail_dash/sfx_$name")
            assertTrue(name, samples.size in rate / 12..rate / 2)
            assertTrue(name, samples.maxOf { abs(it.toInt()) } in 2000..18000)
            samples.contentHashCode()
        }
        assertEquals(shortCues.size, signatures.distinct().size)
        // The source explosion and the flight warnings keep their own mix.
        for (name in listOf("explosion", "rocket_fly", "bomb_fall")) {
            val samples = recording("trail_dash/sfx_$name")
            assertTrue(name, samples.size in rate / 3..rate * 3)
            val peak = samples.maxOf { abs(it.toInt()) }
            if (name == "explosion") {
                assertTrue(name, peak > 24_000)
                assertTrue(name, samples.indexOfFirst { abs(it.toInt()) > peak / 3 } in 0 until rate / 50)
            } else assertTrue(name, peak in 8_000..18_000)
        }
    }
}
