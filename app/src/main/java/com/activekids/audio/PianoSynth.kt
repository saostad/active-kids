package com.activekids.audio

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

/**
 * Pure-Kotlin acoustic grand piano synthesizer for Magic Piano.
 *
 * Models a struck piano string with harmonic overtones, slight string inharmonicity,
 * a warm felt-hammer attack transient, and frequency-dependent natural decay.
 * Every rendered buffer starts at 0 and fades cleanly to near-zero to avoid pops.
 */
internal object PianoSynth {
    const val SAMPLE_RATE = SoundSamples.SAMPLE_RATE
    private const val PEAK_AMPLITUDE = 21_500.0
    private const val MIN_DURATION_MS = 180
    private const val MAX_DURATION_MS = 1_400

    /** Standard 12-TET frequency in Hz for [midiNote] (A4 = MIDI 69 = 440 Hz). */
    fun midiToHz(midiNote: Int): Double = 440.0 * 2.0.pow((midiNote - 69) / 12.0)

    /**
     * Renders a single acoustic piano note (and optional softer harmony note such as a bass octave
     * or chord fifth) as 16-bit mono PCM at [SAMPLE_RATE].
     */
    fun renderNote(
        midiNote: Int,
        durationMs: Int = 520,
        harmonyMidi: Int? = null,
    ): ShortArray {
        val clampedMs = durationMs.coerceIn(MIN_DURATION_MS, MAX_DURATION_MS)
        val length = (SAMPLE_RATE * clampedMs / 1000).coerceAtLeast(SAMPLE_RATE / 10)
        val mainHz = midiToHz(midiNote)
        val harmonyHz = harmonyMidi?.let(::midiToHz)
        // Higher notes decay a bit faster, lower notes sustain warmer — just like real piano strings.
        val registerDecay = 2.6 + ((midiNote - 60).coerceIn(-24, 24) / 24.0) * 1.1
        val attackSamples = (SAMPLE_RATE * 0.004).coerceAtLeast(12.0)
        val releaseSamples = (SAMPLE_RATE * 0.035).coerceAtLeast(64.0)
        val nyquist = SAMPLE_RATE * 0.46

        var seed = (midiNote.toLong() * 0x5E3779B97F4A7C15L) xor 0x51A7F3C9L

        return ShortArray(length) { index ->
            if (index == 0) return@ShortArray 0
            val sec = index.toDouble() / SAMPLE_RATE
            val remain = (length - 1 - index).toDouble()
            val attack = (index / attackSamples).coerceIn(0.0, 1.0)
            val release = (remain / releaseSamples).coerceIn(0.0, 1.0)
            val env = attack * release

            // Main melody voice: warm grand piano partials with slight upper-partial damping.
            var sample = pianoVoice(mainHz, sec, registerDecay, nyquist)

            // Subtle felt hammer thump during the first ~14ms so every tap feels crisp and percussive.
            if (sec < 0.018) {
                seed = seed * 6364136223846793005L + 1442695040888963407L
                val noise = (((seed ushr 33).toInt() % 2001) - 1000) / 1000.0
                val hammerEnv = exp(-sec * 240.0)
                sample += 0.14 * noise * hammerEnv
            }

            // Optional softer bass/chord accompaniment voice.
            if (harmonyHz != null) {
                sample = sample * 0.78 + pianoVoice(harmonyHz, sec, registerDecay * 0.78, nyquist) * 0.42
            }

            (sample * env * PEAK_AMPLITUDE)
                .toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
    }

    private fun pianoVoice(hz: Double, sec: Double, decayRate: Double, nyquist: Double): Double {
        val baseDecay = exp(-decayRate * sec)
        val p1 = sin(2.0 * PI * hz * sec) * baseDecay
        var sum = p1 * 0.62
        // 2nd harmonic (octave) — warm body
        val h2 = hz * 2.0006
        if (h2 < nyquist) {
            sum += sin(2.0 * PI * h2 * sec) * exp(-(decayRate * 1.35) * sec) * 0.25
        }
        // 3rd harmonic (octave + fifth) — piano brightness
        val h3 = hz * 3.0018
        if (h3 < nyquist) {
            sum += sin(2.0 * PI * h3 * sec) * exp(-(decayRate * 1.9) * sec) * 0.11
        }
        // 4th & 5th harmonics — crisp attack shimmer that fades rapidly
        val h4 = hz * 4.004
        if (h4 < nyquist) {
            sum += sin(2.0 * PI * h4 * sec) * exp(-(decayRate * 2.8) * sec) * 0.055
        }
        val h5 = hz * 5.008
        if (h5 < nyquist) {
            sum += sin(2.0 * PI * h5 * sec) * exp(-(decayRate * 3.8) * sec) * 0.025
        }
        return sum
    }
}
