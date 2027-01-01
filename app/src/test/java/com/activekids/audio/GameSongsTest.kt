package com.activekids.audio

import com.activekids.audio.SoundFx.Music
import com.activekids.game.GameKind
import com.activekids.game.levelScore
import com.activekids.game.songs
import com.activekids.game.musicBoostPercent
import com.activekids.settings.SettingSpecs
import com.activekids.i18n.AppLanguage
import com.activekids.settings.AppSettings
import com.activekids.settings.PianoSong
import com.activekids.settings.Soundtrack
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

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
        assertEquals(15, bridges.size)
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
    fun everyRacePlaysTenDifferentTracksBeforeRepeatingEvenAcrossRetries() {
        for (mode in Soundtrack.entries) for (language in AppLanguage.entries) {
            val settings = AppSettings(language = language, soundtrack = mode)
            for (act in Music.DASH_ACTS) {
                val tracks = GameKind.TRAIL_DASH.levelScore(settings, act)
                assertEquals(10, tracks.size)
                assertEquals(10, tracks.distinct().size)
                assertTrue(act in tracks)
                assertEquals(listOfNotNull(mode.language(language)), tracks.mapNotNull { it.language })
                if (mode == Soundtrack.CLASSIC) assertTrue(tracks.all { it in Music.DASH_ACTS })
                val player = MusicJukebox(Random(act.ordinal))
                assertTrue(player.setPlaylist(tracks))
                var last: Music? = null
                repeat(3) {
                    val cycle = mutableListOf<Music>()
                    repeat(tracks.size) { i ->
                        val playing = checkNotNull(player.currentTrack)
                        assertNotEquals(last, playing)
                        assertFalse(player.setPlaylist(tracks.toList()))
                        assertEquals(playing, player.currentTrack)
                        cycle += playing
                        last = playing
                        if (i % 3 == 0) {
                            assertTrue(player.setPlaylist(emptyList()))
                            assertTrue(player.setPlaylist(tracks))
                        } else assertTrue(player.onTrackCompleted(40_000))
                    }
                    assertEquals(tracks.toSet(), cycle.toSet())
                    assertTrue(act in cycle.take(2))
                }
            }
        }
    }

    @Test
    fun trailMixKeepsSharedSongsInRotationAcrossStageChanges() {
        val player = MusicJukebox(Random(42))
        val shared = mutableSetOf<Music>()
        val settings = AppSettings()
        for (act in Music.DASH_ACTS) {
            val tracks = GameKind.TRAIL_DASH.levelScore(settings, act)
            player.setPlaylist(tracks)
            repeat(3) {
                val song = checkNotNull(player.currentTrack)
                assertTrue(song in tracks)
                if (song != act) {
                    assertTrue("Repeated $song before playing the full set", shared.add(song))
                    if (shared.size == tracks.size - 1) shared.clear()
                }
                if (it < 2) player.onTrackCompleted(40_000)
            }
            player.setPlaylist(emptyList())
        }
    }

    @Test
    fun raceMusicBoostIsSeparateFromMasterVolumeAndOtherGames() {
        val settings = AppSettings()
        val spec = SettingSpecs.runnerMusicBoostPercent
        assertTrue(spec in SettingSpecs.trailDash)
        assertEquals(15f, spec.read(settings), 0f)
        assertNotNull(spec.validate(-1f))
        assertNotNull(spec.validate(101f))
        assertEquals(0, GameKind.TRAIL_DASH.musicBoostPercent(spec.write(settings, 0f)))
        for (kind in GameKind.entries + null) {
            val boost = kind.musicBoostPercent(settings)
            val gain = boostedMusicGain(settings.musicVolumePercent / 100f, boost)
            assertEquals(if (kind == GameKind.TRAIL_DASH) .5175f else .45f, gain, .00001f)
            assertEquals(0f, boostedMusicGain(0f, boost), 0f)
            assertEquals(1f, boostedMusicGain(1f, boost), 0f)
        }
    }
}
