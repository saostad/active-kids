package com.activekids.game

import com.activekids.audio.SoundFx.Music
import com.activekids.i18n.AppLanguage
import com.activekids.settings.AppSettings

/** Prebuild both playlists off the frame loop. The same instrumental answers either language. */
private class Tracks(fa: Music, en: Music, interlude: Music? = null) {
    private val persian = listOfNotNull(fa, interlude)
    private val english = listOfNotNull(en, interlude)

    fun forLanguage(language: AppLanguage): List<Music> = when (language) {
        AppLanguage.PERSIAN -> persian
        AppLanguage.ENGLISH -> english
    }
}

// Magic Piano plays the chosen song through its beat-synchronized asset player.
private val albums = mapOf(
    GameKind.BUBBLE_POP to Tracks(Music.SONG_BUBBLE_POP_FA, Music.SONG_BUBBLE_POP_EN, Music.BREAK_BUBBLE_POP),
    GameKind.TRAIL_DASH to Tracks(Music.SONG_TRAIL_DASH_FA, Music.SONG_TRAIL_DASH_EN),
    GameKind.HORSE_JUMP to Tracks(Music.SONG_HORSE_JUMP_FA, Music.SONG_HORSE_JUMP_EN, Music.BREAK_HORSE_JUMP),
    GameKind.COASTER_RUSH to Tracks(Music.SONG_COASTER_RUSH_FA, Music.SONG_COASTER_RUSH_EN, Music.BREAK_COASTER_RUSH),
    GameKind.FRUIT_NINJA to Tracks(Music.SONG_FRUIT_NINJA_FA, Music.SONG_FRUIT_NINJA_EN, Music.BREAK_FRUIT_NINJA),
    GameKind.SOCCER_GOALIE to Tracks(Music.SONG_SOCCER_GOALIE_FA, Music.SONG_SOCCER_GOALIE_EN, Music.BREAK_SOCCER_GOALIE),
    GameKind.FLOOR_IS_LAVA to Tracks(Music.SONG_FLOOR_IS_LAVA_FA, Music.SONG_FLOOR_IS_LAVA_EN, Music.BREAK_FLOOR_IS_LAVA),
    GameKind.BALLOON_VOLLEY to Tracks(Music.SONG_BALLOON_VOLLEY_FA, Music.SONG_BALLOON_VOLLEY_EN, Music.BREAK_BALLOON_VOLLEY),
    GameKind.ANIMAL_SAFARI to Tracks(Music.SONG_ANIMAL_SAFARI_FA, Music.SONG_ANIMAL_SAFARI_EN, Music.BREAK_ANIMAL_SAFARI),
    GameKind.FREEZE_DANCE to Tracks(Music.SONG_FREEZE_DANCE_FA, Music.SONG_FREEZE_DANCE_EN),
    GameKind.PENGUIN_PARADE to Tracks(Music.SONG_PENGUIN_PARADE_FA, Music.SONG_PENGUIN_PARADE_EN, Music.BREAK_PENGUIN_PARADE),
    GameKind.METEOR_SHIELD to Tracks(Music.SONG_METEOR_SHIELD_FA, Music.SONG_METEOR_SHIELD_EN, Music.BREAK_METEOR_SHIELD),
    GameKind.TAEKWONDO_DOJO to Tracks(Music.SONG_TAEKWONDO_DOJO_FA, Music.SONG_TAEKWONDO_DOJO_EN, Music.BREAK_TAEKWONDO_DOJO),
    GameKind.DUCK_POND to Tracks(Music.SONG_DUCK_POND_FA, Music.SONG_DUCK_POND_EN, Music.BREAK_DUCK_POND),
    GameKind.ZOMBIE_STREET to Tracks(Music.SONG_ZOMBIE_STREET_FA, Music.SONG_ZOMBIE_STREET_EN, Music.BREAK_ZOMBIE_STREET),
    GameKind.RETRO_SONIC to Tracks(Music.SONG_RETRO_SONIC_FA, Music.SONG_RETRO_SONIC_EN, Music.BREAK_RETRO_SONIC),
    GameKind.DAWNWING to Tracks(Music.SONG_DAWNWING_FA, Music.SONG_DAWNWING_EN),
)

internal fun GameKind.songs(settings: AppSettings): List<Music>? {
    val language = settings.soundtrack.language(settings.language) ?: return null
    return albums[this]?.forLanguage(language)
}

internal fun GameKind.levelScore(settings: AppSettings, instrumental: Music): List<Music> =
    listOfNotNull(songs(settings)?.single(), instrumental)

/** Keep the start and finish gates. Stage changes and dance breaks are owned by the corresponding games. */
internal fun Game.roundPlaylist(settings: AppSettings): List<Music> = when {
    !musicActive -> emptyList()
    kind == GameKind.TRAIL_DASH || kind == GameKind.DAWNWING || kind == GameKind.FREEZE_DANCE -> currentMusicPlaylist
    else -> kind.songs(settings) ?: currentMusicPlaylist
}
