package com.activekids.audio

import com.activekids.audio.SoundFx.Music
import com.activekids.game.GameKind
import com.activekids.game.levelScore
import com.activekids.game.songs
import com.activekids.i18n.AppLanguage
import com.activekids.settings.AppSettings
import com.activekids.settings.PianoSong
import com.activekids.settings.Soundtrack
import org.junit.Assert.*
import org.junit.Test

class GameSongsTest {
    @Test
    fun everyGameHasDistinctEnglishAndPersianSongsAndOnlyItsOwnBacking() {
        val voices = mutableSetOf<Music>()
        val bridges = mutableSetOf<Music>()
        for (game in GameKind.entries) {
            assertNull(game.songs(AppSettings(soundtrack = Soundtrack.CLASSIC)))
            for (language in AppLanguage.entries) {
                val settings = AppSettings(language = language)
                val tracks = game.songs(settings)
                if (game == GameKind.MAGIC_PIANO) {
                    assertNull(tracks) // The synchronized chart player is the sole source.
                    val track = PianoSong.opening(language)
                    assertEquals(track, settings.pianoSong)
                    assertEquals("magic_piano/music_kids_magic_piano_${language.code}.ogg", track.audioAssetPath)
                    continue
                }
                val song = checkNotNull(tracks).first()
                assertEquals(language, song.language)
                assertEquals("SONG_${game.name}_${language.code.uppercase()}", song.name)
                assertTrue(voices.add(song))
                val manual = if (language == AppLanguage.ENGLISH) Soundtrack.ENGLISH else Soundtrack.PERSIAN
                for (ui in AppLanguage.entries) {
                    assertSame(tracks, game.songs(AppSettings(language = ui, soundtrack = manual)))
                }
                if (game in listOf(GameKind.FREEZE_DANCE, GameKind.DAWNWING, GameKind.TRAIL_DASH)) {
                    assertEquals(1, tracks.size)
                } else {
                    assertEquals(2, tracks.size)
                    assertEquals("BREAK_${game.name}", tracks.last().name)
                    bridges.add(tracks.last())
                    val player = MusicJukebox()
                    assertTrue(player.setPlaylist(tracks))
                    repeat(3) {
                        assertEquals(song, player.currentTrack)
                        assertTrue(player.onTrackCompleted(40_000))
                        assertEquals(tracks.last(), player.currentTrack)
                        assertTrue(player.onTrackCompleted(40_000))
                    }
                }
            }
        }
        assertEquals(Music.entries.filter { it.language != null }.toSet(), voices)
        assertEquals(14, bridges.size)
        assertEquals(PianoSong.RAIN_FA, AppSettings().pianoSong)
    }

    @Test
    fun newSkyKeepsVocalPositionAndPicksTheCorrectInstrumental() {
        val player = MusicJukebox()
        val fa = AppSettings()
        fun sky(music: Music) = GameKind.DAWNWING.levelScore(fa, music)
        assertTrue(player.setPlaylist(sky(Music.DAWN_MEADOW)))
        assertEquals(Music.SONG_DAWNWING_FA, player.currentTrack)
        assertFalse(player.setPlaylist(sky(Music.DAWN_HOLLOW)))
        assertTrue(player.onTrackCompleted(36_000))
        assertEquals(Music.DAWN_HOLLOW, player.currentTrack)
        assertTrue(player.setPlaylist(sky(Music.DAWN_FORGE)))
        assertEquals(Music.DAWN_FORGE, player.currentTrack)
        assertTrue(player.onTrackCompleted(26_000))
        assertEquals(Music.SONG_DAWNWING_FA, player.currentTrack)
    }

    @Test
    fun everyRaceScoreFollowsTheOpeningAndClassicStillLoopsItsAct() {
        val english = AppSettings(soundtrack = Soundtrack.ENGLISH)
        for (track in Music.DASH_ACTS) {
            val songs = GameKind.TRAIL_DASH.levelScore(english, track)
            assertEquals(listOf(Music.SONG_TRAIL_DASH_EN, track), songs)
            assertEquals(listOf(track), GameKind.TRAIL_DASH.levelScore(english.copy(soundtrack = Soundtrack.CLASSIC), track))
        }
    }
}
