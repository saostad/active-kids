package com.activekids.game.motion

import com.activekids.settings.AppSettings
import com.activekids.settings.Soundtrack
import org.junit.Assert.*
import org.junit.Test

class SkyRelayPlaybackTest {
    @Test
    fun onlyTheIncludedCartridgeSplitsEffectsAndMusic() {
        val settings = AppSettings(soundOn = false, musicOn = true, musicVolumePercent = 65f)
        assertEquals(GenesisButtons.C, settings.skyRelayButtons())
        assertEquals(0f, settings.cartridgeGain(true))
        assertEquals(.65f, settings.cartridgeGain(false))
        val classic = settings.copy(soundtrack = Soundtrack.CLASSIC)
        assertEquals(0, classic.skyRelayButtons())
        assertEquals(.65f, classic.cartridgeGain(true))
        assertEquals(GenesisButtons.C, classic.copy(musicOn = false).skyRelayButtons())
    }

    @Test
    fun holdingStartThroughSaveRestoreDoesNotResumeTheSong() {
        val audio = SkyRelayPlayback()
        repeat(8) { audio.frame(GenesisButtons.START) }
        assertTrue(audio.paused)
        val state = byteArrayOf(4, 5, 6)
        val restored = SkyRelayPlayback()
        assertFalse(restored.restore(audio.save(state)) { false })
        assertFalse(restored.paused)
        assertTrue(restored.restore(audio.save(state)) { it.contentEquals(state) })
        restored.frame(GenesisButtons.START)
        assertTrue(restored.paused)
        restored.frame(0)
        restored.frame(GenesisButtons.START)
        assertFalse(restored.paused)
    }
}
