package com.activekids.audio

import com.activekids.game.GameKind
import com.activekids.game.Chapter
import com.activekids.game.instrumentals
import com.activekids.game.motion.TrailStage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class MusicJukeboxTest {
    @Test
    fun allMusicTracksHaveTitlesDistinctResourcesAndGamesHaveMultiTrackPlaylists() {
        val dawn = SoundFx.Music.entries.filter { it.name.startsWith("DAWN_") }
        assertEquals(3, dawn.size)
        val album = SoundFx.Music.entries.filter { it.language != null || it.name.startsWith("BREAK_") }
        val scores = Chapter.entries.flatMap { it.instrumentals.orEmpty() }
        assertEquals(scores.size, scores.distinct().size)
        assertEquals(SoundFx.Music.entries.filter { "_SUITE" in it.name }.toSet(), scores.toSet())
        assertEquals(22 + TrailStage.COUNT + dawn.size + album.size + scores.size + SoundFx.Music.DASH_RACES.size, SoundFx.Music.entries.size)
        assertEquals(SoundFx.Music.entries.size, SoundFx.Music.entries.map { it.resource }.toSet().size)
        assertTrue(SoundFx.Music.entries.all { it.title.isNotBlank() })

        for (kind in GameKind.entries) {
            if (kind.backgroundMusic != null) {
                val pl = kind.backgroundPlaylist
                assertTrue("${kind.name} playlist should have >= 4 songs, got ${pl.size}", pl.size >= 4)
                assertEquals("${kind.name} playlist has duplicate tracks", pl.size, pl.toSet().size)
            } else {
                assertTrue(kind.backgroundPlaylist.isEmpty())
            }
        }
    }

    @Test
    fun everyTrailActHasItsOwnSignatureTheme() {
        val tracks = SoundFx.Music.DASH_ACTS
        assertEquals(TrailStage.COUNT, tracks.toSet().size)
        val player = MusicJukebox(Random(12))
        for (index in 0 until TrailStage.COUNT) {
            val track = tracks[index]
            val stage = TrailStage.at(index)
            assertEquals("DASH_${(stage.zone.ordinal + 1).toString().padStart(2, '0')}_${stage.act}", track.name)
            assertTrue(player.setPlaylist(listOf(track)))
            assertEquals(track, player.currentTrack)
            assertFalse(player.setPlaylist(listOf(track)))
        }
    }

    @Test
    fun flightScoreStaysDedicatedToFlightActs() {
        val tracks = SoundFx.Music.JETSTREAM_PLAYLIST
        assertTrue(tracks.size >= 4)
        assertTrue(tracks.none { it in SoundFx.Music.RUNNER_PLAYLIST })
        assertTrue(GameKind.entries.none { kind ->
            kind.backgroundPlaylist.any { it in tracks }
        })
    }

    @Test
    fun jukeboxIsIdempotentCoversPlaylistWithoutImmediateRepeatsAndRemembersAcrossStop() {
        val jukebox = MusicJukebox(Random(17))
        val playlist = SoundFx.Music.RUNNER_PLAYLIST

        assertTrue(jukebox.setPlaylist(playlist))
        assertFalse(jukebox.setPlaylist(playlist))

        val firstCycle = mutableListOf(checkNotNull(jukebox.currentTrack))
        repeat(playlist.size - 1) {
            assertTrue(jukebox.onTrackCompleted(24_000))
            val prev = firstCycle.last()
            val cur = checkNotNull(jukebox.currentTrack)
            assertNotEquals("Back-to-back repeat within cycle", prev, cur)
            firstCycle += cur
        }
        assertEquals(playlist.toSet(), firstCycle.toSet())

        // Cross-bag boundary avoids repeating the last track of the previous cycle.
        val endOfCycle = checkNotNull(jukebox.currentTrack)
        assertTrue(jukebox.onTrackCompleted(24_000))
        assertNotEquals(endOfCycle, jukebox.currentTrack)

        // Stopping between rounds clears currentTrack while remembering lastPlayed so restarting picks a fresh song.
        val beforeStop = checkNotNull(jukebox.currentTrack)
        assertTrue(jukebox.setPlaylist(emptyList()))
        assertNull(jukebox.currentTrack)
        assertTrue(jukebox.setPlaylist(playlist))
        assertNotEquals(beforeStop, jukebox.currentTrack)
    }

    @Test
    fun shortTracksLoopOnceLongTracksRotateImmediatelyAndSingleTrackNeverRotates() {
        val jukebox = MusicJukebox(Random(9))
        val playlist = SoundFx.Music.ARCADE_PLAYLIST
        jukebox.setPlaylist(playlist)
        val first = checkNotNull(jukebox.currentTrack)

        // Short < 20s track plays one extra loop before advancing.
        assertFalse(jukebox.onTrackCompleted(14_545))
        assertEquals(first, jukebox.currentTrack)
        assertTrue(jukebox.onTrackCompleted(14_545))
        val second = checkNotNull(jukebox.currentTrack)
        assertNotEquals(first, second)

        // Long >= 20s track rotates on first completion.
        assertTrue(jukebox.onTrackCompleted(24_000))
        assertNotEquals(second, jukebox.currentTrack)

        // Single-track playlist (e.g. Freeze Dance current deck track) never rotates internally.
        assertTrue(jukebox.setPlaylist(listOf(SoundFx.Music.DANCE_POP)))
        assertFalse(jukebox.onTrackCompleted(15_000))
        assertFalse(jukebox.onTrackCompleted(15_000))
        assertEquals(SoundFx.Music.DANCE_POP, jukebox.currentTrack)
    }
}
