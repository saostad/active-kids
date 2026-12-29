package com.activekids.game.motion

import com.activekids.settings.AppSettings

/** A console frame may span several display refreshes. GameEngine already bounds each update. */
internal class GenesisFrameClock {
    private var fraction = 0.0

    fun advance(dtMs: Long, fps: Double): Int {
        fraction += dtMs.coerceAtLeast(0L) * fps
        val frames = (fraction / 1000.0).toInt()
        fraction -= frames * 1000.0
        return frames
    }

    fun reset() { fraction = 0.0 }
}

// A cartridge supplies one stereo mix. Only enabled audio channels contribute to its gain.
internal val AppSettings.genesisGain: Float
    get() = maxOf(if (musicOn) musicVolumePercent else 0f,
        if (soundOn) effectsVolumePercent else 0f).coerceIn(0f, 100f) / 100f

/** AudioTrack may accept only part of a stereo buffer in non-blocking mode. */
internal class GenesisAudioQueue {
    private val samples = ShortArray(4096 * 2)
    private var offset = 0
    private var end = 0

    fun reset() { offset = 0; end = 0 }

    inline fun pump(drain: (ShortArray) -> Int, write: (ShortArray, Int, Int) -> Int): Int {
        if (offset == end) {
            offset = 0
            end = drain(samples)
        }
        if (end == 0) return 0
        val accepted = write(samples, offset, end - offset)
        if (accepted > 0) offset += accepted
        return accepted
    }
}
