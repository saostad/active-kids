package com.activekids.game

import com.activekids.audio.SoundFx.Music
import com.activekids.game.motion.TrailStage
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
    GameKind.PEARL_QUEST to Tracks(Music.SONG_PEARL_QUEST_FA, Music.SONG_PEARL_QUEST_EN, Music.BREAK_PEARL_QUEST),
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

internal fun GameKind?.musicBoostPercent(settings: AppSettings): Int =
    if (this == GameKind.TRAIL_DASH) settings.mechanics.runnerMusicBoostPercent else 0

internal fun GameKind.levelScore(settings: AppSettings, instrumental: Music): List<Music> {
    val vocal = songs(settings)?.single()
    if (this != GameKind.TRAIL_DASH) return listOfNotNull(vocal, instrumental)

    // The act leads the list to identify the course. The jukebox varies the opening on each replay.
    if (vocal != null) return listOf(instrumental, vocal) + Music.DASH_RACES

    // Classic draws only from the old score. Keep this world together, then visit the same
    // act in the following worlds, wrapping at the end of World Tour.
    val acts = Music.DASH_ACTS
    val start = acts.indexOf(instrumental)
    require(start >= 0)
    val world = start / TrailStage.ACTS * TrailStage.ACTS
    val siblings = acts.subList(world, world + TrailStage.ACTS) - instrumental
    val albumSize = Music.DASH_RACES.size + 2
    val guests = List(albumSize - TrailStage.ACTS) { i -> acts[(start + (i + 1) * TrailStage.ACTS) % acts.size] }
    return listOf(instrumental) + siblings + guests
}

/** PCM instruments and vocal language are independent. The director keeps rests in Freeze Dance
 * and the piano chart in charge of their own transport. */
private val chapterMusic = mapOf(
    Chapter.CORAL to listOf(Music.PEARL_QUEST_SUITE1),
    Chapter.AIRSHIP to listOf(Music.PEARL_QUEST_SUITE2),
    Chapter.OBSERVATORY to listOf(Music.PEARL_QUEST_SUITE3),
    Chapter.PEARLS to listOf(Music.BUBBLE_POP_SUITE1, Music.BUBBLE_POP_SUITE2),
    Chapter.FLAGS to listOf(Music.HORSE_JUMP_SUITE1, Music.HORSE_JUMP_SUITE2, Music.HORSE_JUMP_SUITE3, Music.HORSE_JUMP_SUITE4),
    Chapter.SWITCHBACK to listOf(Music.COASTER_RUSH_SUITE1, Music.COASTER_RUSH_SUITE2),
    Chapter.ORCHARD to listOf(Music.FRUIT_NINJA_SUITE1, Music.FRUIT_NINJA_SUITE2),
    Chapter.CROSSES to listOf(Music.SOCCER_GOALIE_SUITE1, Music.SOCCER_GOALIE_SUITE2),
    Chapter.BRIDGE to listOf(Music.FLOOR_IS_LAVA_SUITE1, Music.FLOOR_IS_LAVA_SUITE2),
    Chapter.WIND to listOf(Music.BALLOON_VOLLEY_SUITE1, Music.BALLOON_VOLLEY_SUITE2),
    Chapter.PAIRS to listOf(Music.ANIMAL_SAFARI_SUITE1, Music.ANIMAL_SAFARI_SUITE2),
    Chapter.SPOTLIGHT to listOf(Music.FREEZE_DANCE_SUITE1, Music.FREEZE_DANCE_SUITE2),
    Chapter.CHANNEL to listOf(Music.PENGUIN_PARADE_SUITE1, Music.PENGUIN_PARADE_SUITE2),
    Chapter.ORBIT to listOf(Music.METEOR_SHIELD_SUITE1, Music.METEOR_SHIELD_SUITE2),
    Chapter.ISLANDS to listOf(Music.DUCK_POND_SUITE1, Music.DUCK_POND_SUITE2),
    Chapter.HALL to listOf(Music.ZOMBIE_STREET_SUITE2),
    Chapter.ROOF to listOf(Music.ZOMBIE_STREET_SUITE1, Music.ZOMBIE_STREET_SUITE3),
    Chapter.MARKET to listOf(Music.ZOMBIE_STREET_SUITE4, Music.ZOMBIE_STREET_SUITE5),
    Chapter.TWINS to listOf(Music.DAWNWING_SUITE1, Music.DAWNWING_SUITE2),
)

internal val Chapter.instrumentals get() = chapterMusic[this]

/** Keep the start and finish gates. Stage changes and dance breaks are owned by the corresponding games. */
internal fun Game.roundPlaylist(settings: AppSettings): List<Music> = when {
    !musicActive -> emptyList()
    this is GameCampaign && kind != GameKind.FREEZE_DANCE && chapter?.instrumentals != null &&
        settings.soundtrack != com.activekids.settings.Soundtrack.CLASSIC -> checkNotNull(chapter?.instrumentals)
    kind == GameKind.TRAIL_DASH || kind == GameKind.DAWNWING || kind == GameKind.FREEZE_DANCE -> currentMusicPlaylist
    else -> kind.songs(settings) ?: currentMusicPlaylist
}
