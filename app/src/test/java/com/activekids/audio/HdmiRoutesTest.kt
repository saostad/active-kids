package com.activekids.audio

import com.activekids.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HdmiRoutesTest {
    private val requests = mutableListOf<Pair<String, Int?>>()
    private val failures = mutableListOf<Boolean>()
    private val routes = HdmiRoutes<String, Int>(
        request = { player, device -> requests += player to device; player != "refused" },
        reportMismatch = { failures += it },
    )

    @Test
    fun `a connected TV is preferred for every new game sound by default`() {
        assertTrue(AppSettings().preferHdmiAudio)
        routes.update(AppSettings().preferHdmiAudio, 10)
        routes.attach("Sega")
        routes.attach("music")
        routes.attach("effect")
        routes.update(true, 10)
        assertEquals(listOf("Sega" to 10, "music" to 10, "effect" to 10), requests)
    }

    @Test
    fun `plug unplug and settings changes reroute live tracks only`() {
        routes.update(true, null)
        routes.attach("Sega")
        routes.attach("voice")
        assertTrue(requests.isEmpty())
        routes.update(true, 11)
        routes.detach("voice")
        routes.update(true, null)
        routes.update(true, 12)
        routes.update(false, 12)
        routes.attach("piano")
        routes.update(false, 13)
        assertEquals(listOf("Sega" to 11, "voice" to 11, "Sega" to null, "Sega" to 12, "Sega" to null), requests)
    }

    @Test
    fun `a finished cue returning to the idle speaker is not a routing failure`() {
        var playing = true
        routes.update(true, 9)
        routes.attach("cue") { playing }
        routes.observed("cue", 9)
        playing = false
        routes.observed("cue", 2)
        assertTrue(failures.isEmpty())
        playing = true
        routes.observed("cue", 2)
        assertEquals(listOf(true), failures)
    }

    @Test
    fun `Android can accept a preference but continue playing on the speaker`() {
        routes.update(true, 9)
        routes.attach("Sega")
        routes.observed("Sega", null) // No playback yet.
        assertTrue(failures.isEmpty())
        routes.observed("Sega", 2)
        routes.observed("Sega", 2)
        routes.attach("voice")
        routes.observed("voice", 9)
        assertEquals(listOf(true), failures)
        routes.observed("Sega", 9)
        assertEquals(listOf(true, false), failures)
        routes.attach("refused")
        routes.detach("refused")
        routes.observed("refused", 2)
        assertEquals(listOf(true, false, true, false), failures)
    }
}
