package com.activekids.game.motion

import com.activekids.settings.AppSettings
import com.activekids.settings.Soundtrack

/** Only our cartridge reserves C for the melody switch. Imported games own the complete audio mix. */
internal fun AppSettings.skyRelayButtons(): Int =
    if (soundtrack == Soundtrack.CLASSIC && musicOn && musicVolumePercent > 0f) 0 else GenesisButtons.C

internal fun AppSettings.cartridgeGain(practice: Boolean): Float = when {
    !practice || skyRelayButtons() == 0 -> genesisGain
    soundOn -> effectsVolumePercent.coerceIn(0f, 100f) / 100f
    else -> 0f
}

/** START acts on its rising edge in the cartridge, once per emulated frame. */
internal class SkyRelayPlayback {
    var paused = false
        private set
    private var startDown = false

    fun frame(buttons: Int) {
        val down = buttons and GenesisButtons.START != 0
        if (down && !startDown) paused = !paused
        startDown = down
    }

    fun save(state: ByteArray): ByteArray = byteArrayOf(if (paused) 1 else 0, if (startDown) 1 else 0) + state

    fun restore(data: ByteArray, load: (ByteArray) -> Boolean): Boolean {
        if (data.size <= 2 || !load(data.copyOfRange(2, data.size))) return false
        paused = data[0] != 0.toByte()
        startDown = data[1] != 0.toByte()
        return true
    }
}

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
