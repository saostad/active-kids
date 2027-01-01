package com.activekids.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaPlayer
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import com.activekids.R
import com.activekids.core.NoticeCenter
import com.activekids.i18n.AppLocale
import com.activekids.i18n.AppLanguage
import com.activekids.i18n.tr
import com.activekids.settings.AppSettings
import com.activekids.settings.RacerLanguage
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/** Keep headroom for coaching and audio-focus ducking by limiting the base mix first. */
internal fun boostedMusicGain(gain: Float, boostPercent: Int): Float =
    (gain * (1f + boostPercent / 100f)).coerceIn(0f, 1f)

/** Shuffled bag player for multi-track background music without back-to-back repeats. */
internal class MusicJukebox(private val random: Random = Random.Default) {
    var activePlaylist: List<SoundFx.Music> = emptyList()
        private set
    var currentTrack: SoundFx.Music? = null
        private set
    private var lastPlayed: SoundFx.Music? = null
    private val bag = ArrayDeque<SoundFx.Music>()
    private var completedLoops = 0
    // The menu, countdown and results all use an empty playlist. Keep the race history
    // through those stops so a succession of short retries still plays the whole album.
    private val racePlayed = mutableSetOf<SoundFx.Music>()

    /** Switches playlist when it changed; returns true when playback should load a new track. */
    fun setPlaylist(playlist: List<SoundFx.Music>): Boolean {
        if (playlist == activePlaylist) return false
        // A new sky can change the instrumental while the same opening song is still playing.
        val sameSong = playlist.firstOrNull()?.language != null && activePlaylist.firstOrNull() == playlist.first()
        val keepOpening = sameSong && currentTrack == playlist.first()
        activePlaylist = playlist
        bag.clear()
        completedLoops = 0
        if (keepOpening) {
            bag.addAll(playlist.drop(1))
            return false
        }
        if (sameSong && playlist.size > 1) {
            // Already in the instrumental section. Follow the new sky without replaying the intro.
            bag.addAll(playlist.drop(1))
        }
        if (playlist.isEmpty()) {
            currentTrack = null
            return true
        }
        drawNext(playlist)
        return true
    }

    /** Records completion of the current track; returns true when it rotates to a new song. */
    fun onTrackCompleted(durationMs: Int): Boolean {
        if (activePlaylist.size <= 1) return false
        val targetLoops = if (durationMs in 1..19_999) 2 else 1
        completedLoops++
        if (completedLoops < targetLoops) return false
        completedLoops = 0
        drawNext(activePlaylist)
        return true
    }

    private fun drawNext(playlist: List<SoundFx.Music>) {
        if (playlist.size > 1 && playlist.first() in SoundFx.Music.DASH_ACTS) {
            val act = playlist.first()
            racePlayed.retainAll(playlist)
            if (racePlayed.size == playlist.size) racePlayed.clear()
            val remaining = playlist.filterNot { it in racePlayed || it == lastPlayed }
            // Lead a fresh album with a new recording, then feature this course's own theme.
            val opening = if (racePlayed.isEmpty()) remaining.filter { it in SoundFx.Music.DASH_RACES } else emptyList()
            val next = when {
                opening.isNotEmpty() -> opening.random(random)
                act in remaining -> act
                else -> remaining.random(random)
            }
            racePlayed.add(next)
            currentTrack = next
            lastPlayed = next
            return
        }
        // The vocal comes first, followed by this level's own instrumental. Classic playlists shuffle.
        if (bag.isEmpty() && playlist.first().language != null) bag.addAll(playlist)
        if (bag.isEmpty()) {
            val fresh = playlist.shuffled(random).toMutableList()
            if (playlist.size > 1 && fresh.first() == lastPlayed) {
                fresh.add(fresh.removeAt(0))
            }
            bag.addAll(fresh)
        }
        val next = bag.removeFirst()
        currentTrack = next
        lastPlayed = next
    }
}

/**
 * Pure-Kotlin helpers for external audio tracks:
 * - Audio plays uninterrupted as the master clock (NEVER calling seekTo for drift, which causes audible rewinds).
 * - Visual tile timing smoothly nudges its per-frame dtMs to stay locked to the uninterrupted audio clock.
 */
internal object ExternalTrackSync {
    const val POSITION_SAMPLE_INTERVAL_MS = 250L
    const val SEEK_INFLIGHT_TIMEOUT_MS = 1_500L

    fun wrapPosition(targetPositionMs: Long, durationMs: Long, loopStartMs: Long): Long {
        val dur = durationMs.coerceAtLeast(1L)
        val safeLoopStart = loopStartMs.coerceIn(0L, (dur - 1_000L).coerceAtLeast(0L))
        val loopSpan = (dur - safeLoopStart).coerceAtLeast(1L)
        return if (safeLoopStart > 0L) {
            safeLoopStart + ((targetPositionMs - safeLoopStart).coerceAtLeast(0L) % loopSpan)
        } else {
            targetPositionMs.coerceAtLeast(0L) % dur
        }
    }

    /** True only when a looped track with a silent intro wrapped back to 0:00 and needs a single jump past the intro. */
    fun needsIntroLoopSkip(currentPosMs: Long, durationMs: Long, loopStartMs: Long): Boolean {
        val dur = durationMs.coerceAtLeast(1L)
        val safeLoopStart = loopStartMs.coerceIn(0L, (dur - 1_000L).coerceAtLeast(0L))
        return safeLoopStart > 500L && currentPosMs < safeLoopStart - 300L
    }

    /**
     * Smoothly adjusts visual [dtMs] so falling tiles stay beat-locked to the uninterrupted audio clock
     * without ever seeking or glitching the audio stream.
     */
    fun nudgeVisualDt(
        dtMs: Long,
        visualTrackPosMs: Long,
        audioTrackPosMs: Long?,
        audioSpeed: Float,
    ): Long {
        if (dtMs <= 0L || audioTrackPosMs == null) return dtMs
        val speed = audioSpeed.coerceIn(0.5f, 2.0f)
        val aheadGameMs = ((audioTrackPosMs - visualTrackPosMs) / speed).toLong()
        // Ignore tiny <25ms jitter and huge >2000ms loop-wrap jumps.
        if (kotlin.math.abs(aheadGameMs) !in 25L..2_000L) return dtMs
        val maxPull = (dtMs / 2L).coerceAtLeast(1L)
        val nudge = (aheadGameMs * 0.12f).toLong().coerceIn(-maxPull, maxPull)
        return (dtMs + nudge).coerceAtLeast(1L)
    }
}

/** Game audio shares Android's media volume and output route. All calls run on the main thread. */
class SoundFx(context: Context, private val notices: NoticeCenter) {
    enum class Sfx(internal val animalCall: String? = null) {
        STREET_SHOT, STREET_EMPTY, STREET_RELOAD, STREET_READY, STREET_STAGGER, STREET_DEFEAT,
        STREET_KICK_IMPACT, STREET_KICK_FINISH, STREET_PLAYER_IMPACT,
        BUBBLE_SHOT, POND_IMPACT, POP, TICK, GO, FINISH, LOSS, FREEZE,
        BROWSE, SELECT, SPARKLE, MATCH, CLEAR, COLLECT, SHIELD, UNLOCK, HIT, JUMP, MOVE,
        DANCE_BASS, DANCE_CHORD, DANCE_HIGH, BACKBEAT,
        COMBO_UP, POWERUP, FEVER, BOMB, PERFECT, STAR_AWARD, CLAP, WARNING,
        BOING, HOOFBEAT, WATER_SPLASH, WHOOSH, PADDLE, SLICE, PUNCH, ROAR, KICK, GLOVE_SAVE, WHISTLE,
        STONE_CRACK, LAVA_ERUPT, GEM_CHIME,
        BALLOON_BOUNCE, HOOP_CHIME, COOP_PING,
        SAFARI_SNAP, SAFARI_MASTER,
        SAFARI_EAGLE("eagle"), SAFARI_FROG("frog"), SAFARI_FLAMINGO("flamingo"),
        SAFARI_ELEPHANT("elephant"), SAFARI_GIRAFFE("giraffe"), SAFARI_CRAB("crab"),
        SAFARI_LION("lion"), SAFARI_MONKEY("monkey"), SAFARI_RABBIT("rabbit"),
        SAFARI_SEAL("seal"), SAFARI_OWL("owl"), SAFARI_CAT("cat"),
        SAFARI_DUCK("duck"), SAFARI_HORSE("horse"), SAFARI_COW("cow"),
        SAFARI_DOG("dog"), SAFARI_PARROT("parrot"), SAFARI_CHICKEN("chicken"),
        COASTER_THRILL, COASTER_DOUBLE, COASTER_MISS,
        JET_START, JET_LAUNCH, JET_WIN, JET_LOSS, JET_RING_LOW, JET_RING_MID, JET_RING_HIGH,
        TAEKWONDO_PADDLE, TAEKWONDO_BOARD_CRACK, TAEKWONDO_BLOCK, TAEKWONDO_DRUM,
        DAWN_SPARK, DAWN_CRACK, DAWN_FREE, DAWN_BUMP,
        PIANO_TAP, PIANO_MISS,
        ROCKET_HIT, ROCKET_FLY, BOMB_FALL, BALL_FLY, TRAIL_PASS, TRAIL_GUARD, BALL_HIT, CRASH, SMASH, TRAIL_BOMB, REEF_POP, REEF_PAIR, REEF_SPIKE,
    }

    enum class Music(internal val resource: Int, val title: String = "", val language: AppLanguage? = null) {
        SONG_PEARL_QUEST_FA(R.raw.music_kids_pearl_quest_fa, "سه تا جام", AppLanguage.PERSIAN),
        SONG_PEARL_QUEST_EN(R.raw.music_kids_pearl_quest_en, "Follow the Pearl", AppLanguage.ENGLISH),
        BREAK_PEARL_QUEST(R.raw.music_kids_pearl_quest_break, "Lantern Waltz"),
        PEARL_QUEST_SUITE1(R.raw.music_kids_pearl_quest_suite1, "Coral Carousel"),
        PEARL_QUEST_SUITE2(R.raw.music_kids_pearl_quest_suite2, "Kite Couriers"),
        PEARL_QUEST_SUITE3(R.raw.music_kids_pearl_quest_suite3, "Midnight Orrery"),
        BUBBLE_POP_SUITE1(R.raw.music_kids_bubble_pop_suite1, "Pearl Divers"),
        HORSE_JUMP_SUITE1(R.raw.music_kids_horse_jump_suite1, "Wildflower Cup"),
        COASTER_RUSH_SUITE1(R.raw.music_kids_coaster_rush_suite1, "Switchback"),
        FRUIT_NINJA_SUITE1(R.raw.music_kids_fruit_ninja_suite1, "Orchard Swing"),
        SOCCER_GOALIE_SUITE1(R.raw.music_kids_soccer_goalie_suite1, "Second Save"),
        FLOOR_IS_LAVA_SUITE1(R.raw.music_kids_floor_is_lava_suite1, "Basalt Steps"),
        BALLOON_VOLLEY_SUITE1(R.raw.music_kids_balloon_volley_suite1, "Trade Winds"),
        ANIMAL_SAFARI_SUITE1(R.raw.music_kids_animal_safari_suite1, "Night Expedition"),
        FREEZE_DANCE_SUITE1(R.raw.music_kids_freeze_dance_suite1, "Statue Club"),
        PENGUIN_PARADE_SUITE1(R.raw.music_kids_penguin_parade_suite1, "Ice Channel"),
        HORSE_JUMP_SUITE2(R.raw.music_kids_horse_jump_suite2, "River Crossing"),
        HORSE_JUMP_SUITE3(R.raw.music_kids_horse_jump_suite3, "Riders at Dusk"),
        COASTER_RUSH_SUITE2(R.raw.music_kids_coaster_rush_suite2, "Overbank"),
        FREEZE_DANCE_SUITE2(R.raw.music_kids_freeze_dance_suite2, "Flash Step"),
        METEOR_SHIELD_SUITE1(R.raw.music_kids_meteor_shield_suite1, "Fragment Orbit"),
        DUCK_POND_SUITE1(R.raw.music_kids_duck_pond_suite1, "Reed Islands"),
        ZOMBIE_STREET_SUITE1(R.raw.music_kids_zombie_street_suite1, "Rooftop Rescue"),
        DAWNWING_SUITE1(R.raw.music_kids_dawnwing_suite1, "Twin Suns"),
        ZOMBIE_STREET_SUITE2(R.raw.music_kids_zombie_street_suite2, "Elevator Shuffle"),
        DAWNWING_SUITE2(R.raw.music_kids_dawnwing_suite2, "Cloud Fleet"),
        BUBBLE_POP_SUITE2(R.raw.music_kids_bubble_pop_suite2, "Coral Clock"),
        FRUIT_NINJA_SUITE2(R.raw.music_kids_fruit_ninja_suite2, "Zest"),
        SOCCER_GOALIE_SUITE2(R.raw.music_kids_soccer_goalie_suite2, "Keeper of the Cup"),
        FLOOR_IS_LAVA_SUITE2(R.raw.music_kids_floor_is_lava_suite2, "Fire Bridges"),
        BALLOON_VOLLEY_SUITE2(R.raw.music_kids_balloon_volley_suite2, "Volley Bay"),
        ANIMAL_SAFARI_SUITE2(R.raw.music_kids_animal_safari_suite2, "Moon Tracks"),
        PENGUIN_PARADE_SUITE2(R.raw.music_kids_penguin_parade_suite2, "Snowdrift"),
        METEOR_SHIELD_SUITE2(R.raw.music_kids_meteor_shield_suite2, "Solar Array"),
        DUCK_POND_SUITE2(R.raw.music_kids_duck_pond_suite2, "Salt Marsh"),
        ZOMBIE_STREET_SUITE3(R.raw.music_kids_zombie_street_suite3, "Escape Ladder"),
        ZOMBIE_STREET_SUITE4(R.raw.music_kids_zombie_street_suite4, "Aisle Patrol"),
        ZOMBIE_STREET_SUITE5(R.raw.music_kids_zombie_street_suite5, "Checkout Dash"),
        HORSE_JUMP_SUITE4(R.raw.music_kids_horse_jump_suite4, "Horizon Derby"),
        SONG_BUBBLE_POP_FA(R.raw.music_kids_bubble_pop_fa, "جشن زیر آب", AppLanguage.PERSIAN),
        SONG_BUBBLE_POP_EN(R.raw.music_kids_bubble_pop_en, "Bubble Band", AppLanguage.ENGLISH),
        SONG_TRAIL_DASH_FA(R.raw.music_kids_trail_dash_fa, "شونه به شونه", AppLanguage.PERSIAN),
        SONG_TRAIL_DASH_EN(R.raw.music_kids_trail_dash_en, "Side by Side", AppLanguage.ENGLISH),
        SONG_HORSE_JUMP_FA(R.raw.music_kids_horse_jump_fa, "تق‌تق سم", AppLanguage.PERSIAN),
        SONG_HORSE_JUMP_EN(R.raw.music_kids_horse_jump_en, "Hoofbeats", AppLanguage.ENGLISH),
        SONG_COASTER_RUSH_FA(R.raw.music_kids_coaster_rush_fa, "روی ریل باد", AppLanguage.PERSIAN),
        SONG_COASTER_RUSH_EN(R.raw.music_kids_coaster_rush_en, "Ribbons of Rail", AppLanguage.ENGLISH),
        SONG_FRUIT_NINJA_FA(R.raw.music_kids_fruit_ninja_fa, "رنگی‌رنگی", AppLanguage.PERSIAN),
        SONG_FRUIT_NINJA_EN(R.raw.music_kids_fruit_ninja_en, "Summer Splash", AppLanguage.ENGLISH),
        SONG_SOCCER_GOALIE_FA(R.raw.music_kids_soccer_goalie_fa, "منم دروازه‌بان", AppLanguage.PERSIAN),
        SONG_SOCCER_GOALIE_EN(R.raw.music_kids_soccer_goalie_en, "Stadium Wave", AppLanguage.ENGLISH),
        SONG_FLOOR_IS_LAVA_FA(R.raw.music_kids_floor_is_lava_fa, "جزیرهٔ آبی", AppLanguage.PERSIAN),
        SONG_FLOOR_IS_LAVA_EN(R.raw.music_kids_floor_is_lava_en, "River of Red", AppLanguage.ENGLISH),
        SONG_BALLOON_VOLLEY_FA(R.raw.music_kids_balloon_volley_fa, "یه تیکه آفتاب", AppLanguage.PERSIAN),
        SONG_BALLOON_VOLLEY_EN(R.raw.music_kids_balloon_volley_en, "On the Breeze", AppLanguage.ENGLISH),
        SONG_ANIMAL_SAFARI_FA(R.raw.music_kids_animal_safari_fa, "رد پا", AppLanguage.PERSIAN),
        SONG_ANIMAL_SAFARI_EN(R.raw.music_kids_animal_safari_en, "Dancing Dots", AppLanguage.ENGLISH),
        SONG_FREEZE_DANCE_FA(R.raw.music_kids_freeze_dance_fa, "کفش ستاره‌ای", AppLanguage.PERSIAN),
        SONG_FREEZE_DANCE_EN(R.raw.music_kids_freeze_dance_en, "Starlight Shoes", AppLanguage.ENGLISH),
        SONG_PENGUIN_PARADE_FA(R.raw.music_kids_penguin_parade_fa, "روی یخ", AppLanguage.PERSIAN),
        SONG_PENGUIN_PARADE_EN(R.raw.music_kids_penguin_parade_en, "Coats of Snow", AppLanguage.ENGLISH),
        SONG_METEOR_SHIELD_FA(R.raw.music_kids_meteor_shield_fa, "سپر ماه", AppLanguage.PERSIAN),
        SONG_METEOR_SHIELD_EN(R.raw.music_kids_meteor_shield_en, "Silver Shield", AppLanguage.ENGLISH),
        SONG_TAEKWONDO_DOJO_FA(R.raw.music_kids_taekwondo_dojo_fa, "یه قدم جلوتر", AppLanguage.PERSIAN),
        SONG_TAEKWONDO_DOJO_EN(R.raw.music_kids_taekwondo_dojo_en, "One Step Braver", AppLanguage.ENGLISH),
        SONG_DUCK_POND_FA(R.raw.music_kids_duck_pond_fa, "پشت حباب", AppLanguage.PERSIAN),
        SONG_DUCK_POND_EN(R.raw.music_kids_duck_pond_en, "Lily Pad", AppLanguage.ENGLISH),
        SONG_ZOMBIE_STREET_FA(R.raw.music_kids_zombie_street_fa, "کفشای تابه‌تا", AppLanguage.PERSIAN),
        SONG_ZOMBIE_STREET_EN(R.raw.music_kids_zombie_street_en, "Midnight Slippers", AppLanguage.ENGLISH),
        SONG_RETRO_SONIC_FA(R.raw.music_kids_retro_sonic_fa, "پنج بلور", AppLanguage.PERSIAN),
        SONG_RETRO_SONIC_EN(R.raw.music_kids_retro_sonic_en, "Five Lights", AppLanguage.ENGLISH),
        SONG_DAWNWING_FA(R.raw.music_kids_dawnwing_fa, "تا لب خورشید", AppLanguage.PERSIAN),
        SONG_DAWNWING_EN(R.raw.music_kids_dawnwing_en, "Wing to Wing", AppLanguage.ENGLISH),
        BREAK_BUBBLE_POP(R.raw.music_kids_bubble_pop_break, "Reef Rhumba"),
        BREAK_HORSE_JUMP(R.raw.music_kids_horse_jump_break, "Orchard Run"),
        BREAK_COASTER_RUSH(R.raw.music_kids_coaster_rush_break, "Lift Hill"),
        BREAK_FRUIT_NINJA(R.raw.music_kids_fruit_ninja_break, "Citrus Samba"),
        BREAK_SOCCER_GOALIE(R.raw.music_kids_soccer_goalie_break, "Penalty Box"),
        BREAK_FLOOR_IS_LAVA(R.raw.music_kids_floor_is_lava_break, "Ember Hop"),
        BREAK_BALLOON_VOLLEY(R.raw.music_kids_balloon_volley_break, "Sea Breeze"),
        BREAK_ANIMAL_SAFARI(R.raw.music_kids_animal_safari_break, "Canopy"),
        BREAK_PENGUIN_PARADE(R.raw.music_kids_penguin_parade_break, "Ice Shuffle"),
        BREAK_METEOR_SHIELD(R.raw.music_kids_meteor_shield_break, "Orbital Drift"),
        BREAK_TAEKWONDO_DOJO(R.raw.music_kids_taekwondo_dojo_break, "Bamboo Court"),
        BREAK_DUCK_POND(R.raw.music_kids_duck_pond_break, "Water Lilies"),
        BREAK_ZOMBIE_STREET(R.raw.music_kids_zombie_street_break, "Crooked Lane"),
        BREAK_RETRO_SONIC(R.raw.music_kids_retro_sonic_break, "Island Relay"),
        MIDNIGHT_ROAD(R.raw.music_zombie_1, "Midnight Road"),
        ALLEY_ECHO(R.raw.music_zombie_2, "Alley Echo"),
        FOG_SIGNAL(R.raw.music_zombie_3, "Fog Signal"),
        LAST_LANTERN(R.raw.music_zombie_4, "Last Lantern"),
        ARCADE(R.raw.music_arcade, "Arcade"),
        TRAIL(R.raw.music_trail, "Trail"),
        REDSHIFT(R.raw.music_redshift, "Redshift"),
        AFTERIMAGE(R.raw.music_afterimage, "Afterimage"),
        OVERRUN(R.raw.music_overrun, "Overrun"),
        TERMINAL_ARC(R.raw.music_terminal_arc, "Terminal Arc"),
        DREAM(R.raw.music_dream, "Dream"),
        STUDIO_GROOVE(R.raw.music_studio_groove, "Studio Groove"),
        DANCE_DISCO(R.raw.music_dance_disco, "Disco Boogie"),
        DANCE_POP(R.raw.music_dance_pop, "Bubblegum Pop"),
        DANCE_TROPICAL(R.raw.music_dance_tropical, "Tropical Bounce"),
        DANCE_ROBOT(R.raw.music_dance_robot, "Robot Funk"),
        DANCE_FIESTA(R.raw.music_dance_fiesta, "Carnival Fiesta"),
        TURBO_RUSH(R.raw.music_turbo_rush, "Turbo Rush"),
        SKY_GLIDER(R.raw.music_sky_glider, "Sky Glider"),
        PIXEL_BOUNCE(R.raw.music_pixel_bounce, "Pixel Bounce"),
        STARLIGHT_HOP(R.raw.music_starlight_hop, "Starlight Hop"),
        DOJO_PULSE(R.raw.music_dojo_pulse, "Dojo Pulse"),
        DASH_RACE_1(R.raw.music_kids_trail_dash_race1, "Slipstream"),
        DASH_RACE_2(R.raw.music_kids_trail_dash_race2, "Sunset Switchback"),
        DASH_RACE_3(R.raw.music_kids_trail_dash_race3, "Jetstream Rally"),
        DASH_RACE_4(R.raw.music_kids_trail_dash_race4, "Pineapple Circuit"),
        DASH_RACE_5(R.raw.music_kids_trail_dash_race5, "Neon Overpass"),
        DASH_RACE_6(R.raw.music_kids_trail_dash_race6, "Brass on Wheels"),
        DASH_RACE_7(R.raw.music_kids_trail_dash_race7, "Skybound"),
        DASH_RACE_8(R.raw.music_kids_trail_dash_race8, "Prism Turbo"),
        DASH_01_1(R.raw.music_dash_01_1, "Sunlit Steps"),
        DASH_01_2(R.raw.music_dash_01_2, "Splash Patrol"),
        DASH_01_3(R.raw.music_dash_01_3, "Breaker Run"),
        DASH_02_1(R.raw.music_dash_02_1, "Sky Gardens"),
        DASH_02_2(R.raw.music_dash_02_2, "Wind Chimes"),
        DASH_02_3(R.raw.music_dash_02_3, "Vault of Air"),
        DASH_03_1(R.raw.music_dash_03_1, "Firefly Relay"),
        DASH_03_2(R.raw.music_dash_03_2, "Orchid Canopy"),
        DASH_03_3(R.raw.music_dash_03_3, "Wild Roots"),
        DASH_04_1(R.raw.music_dash_04_1, "Crystal Ridge"),
        DASH_04_2(R.raw.music_dash_04_2, "Northern Lights"),
        DASH_04_3(R.raw.music_dash_04_3, "Icefall"),
        DASH_05_1(R.raw.music_dash_05_1, "First Train"),
        DASH_05_2(R.raw.music_dash_05_2, "Roof Runner"),
        DASH_05_3(R.raw.music_dash_05_3, "Last Express"),
        DASH_06_1(R.raw.music_dash_06_1, "Paper Boats"),
        DASH_06_2(R.raw.music_dash_06_2, "Ember Parade"),
        DASH_06_3(R.raw.music_dash_06_3, "Harbor Lights"),
        DASH_07_1(R.raw.music_dash_07_1, "Copper Switch"),
        DASH_07_2(R.raw.music_dash_07_2, "Deep Dynamo"),
        DASH_07_3(R.raw.music_dash_07_3, "Furnace Heart"),
        DASH_08_1(R.raw.music_dash_08_1, "Ion Trail"),
        DASH_08_2(R.raw.music_dash_08_2, "Night Signal"),
        DASH_08_3(R.raw.music_dash_08_3, "Solar Flare"),
        DASH_09_1(R.raw.music_dash_09_1, "Canyon Spark"),
        DASH_09_2(R.raw.music_dash_09_2, "Cloud Chaser"),
        DASH_09_3(R.raw.music_dash_09_3, "Reentry"),
        DASH_10_1(R.raw.music_dash_10_1, "Salt Spray"),
        DASH_10_2(R.raw.music_dash_10_2, "Race the Tide"),
        DASH_10_3(R.raw.music_dash_10_3, "Beacon Rush"),
        DASH_11_1(R.raw.music_dash_11_1, "Skyline Relay"),
        DASH_11_2(R.raw.music_dash_11_2, "Altitude"),
        DASH_11_3(R.raw.music_dash_11_3, "Above the World"),
        DAWN_MEADOW(R.raw.music_dawn_meadow, "Windmill Dawn"),
        DAWN_HOLLOW(R.raw.music_dawn_hollow, "Glass Fireflies"),
        DAWN_FORGE(R.raw.music_dawn_forge, "The Copper Nest");

        companion object {
            val DASH_RACES = entries.slice(DASH_RACE_1.ordinal..DASH_RACE_8.ordinal)
            // One signature theme per act in stage order.
            val DASH_ACTS = entries.slice(DASH_01_1.ordinal..DASH_11_3.ordinal)
            val MIDNIGHT_PLAYLIST = listOf(MIDNIGHT_ROAD, ALLEY_ECHO, FOG_SIGNAL, LAST_LANTERN)
            val FREEZE_DANCE_PLAYLIST = listOf(
                DANCE_DISCO, DANCE_POP, DANCE_TROPICAL, DANCE_ROBOT, DANCE_FIESTA,
            )
            val JETSTREAM_PLAYLIST = listOf(REDSHIFT, AFTERIMAGE, OVERRUN, TERMINAL_ARC)
            val RUNNER_PLAYLIST = listOf(
                TURBO_RUSH, SKY_GLIDER, TRAIL, DANCE_POP, DANCE_ROBOT, PIXEL_BOUNCE, DANCE_DISCO,
            )
            val ARCADE_PLAYLIST = listOf(
                PIXEL_BOUNCE, ARCADE, SKY_GLIDER, DANCE_POP, DANCE_TROPICAL, DANCE_FIESTA, STARLIGHT_HOP,
            )
            val PARTY_PLAYLIST = listOf(
                STARLIGHT_HOP, DREAM, DANCE_TROPICAL, PIXEL_BOUNCE, DANCE_DISCO, SKY_GLIDER,
            )
            val GROOVE_PLAYLIST = listOf(
                DOJO_PULSE, STUDIO_GROOVE, TURBO_RUSH, DANCE_ROBOT, DANCE_DISCO, DANCE_FIESTA,
            )
        }
    }

    private enum class Channel { EFFECT, MUSIC, TRAIL_IMPACT, FRUIT_IMPACT }
    private data class Cue(val sound: Sfx, val channel: Channel)

    private val app = context.applicationContext
    private val manager = app.getSystemService(AudioManager::class.java)
    internal val output = GameAudioOutput(manager, notices)
    private val musicAttributes = attributes(AudioAttributes.CONTENT_TYPE_MUSIC)
    private val effectsAttributes = attributes(AudioAttributes.CONTENT_TYPE_SONIFICATION)
    private val voiceAttributes = attributes(AudioAttributes.CONTENT_TYPE_SPEECH)
    private val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(musicAttributes)
        .setAcceptsDelayedFocusGain(true)
        .setWillPauseWhenDucked(false)
        .setOnAudioFocusChangeListener(::focusChanged, Handler(Looper.getMainLooper()))
        .build()

    /**
     * Starting a sound waits for Android's audio service, 15 to 80 ms each time. On the main thread every coin
     * would freeze the picture that long, so everything from here to [pianoFailed] belongs to this thread alone.
     */
    private val cueThread = HandlerThread("GameCues", Process.THREAD_PRIORITY_AUDIO).apply { start() }
    private val cueWork = Handler(cueThread.looper)
    private val main = Handler(Looper.getMainLooper())
    private val cues = mutableMapOf<Cue, AudioTrack>()
    private val failedCues = mutableSetOf<Cue>()
    private data class PianoVoiceKey(val midiNote: Int, val bucketMs: Int, val harmonyMidi: Int?)
    private val pianoPcmCache = HashMap<PianoVoiceKey, ShortArray>()
    private val pianoTracks = LinkedHashMap<PianoVoiceKey, AudioTrack>(16, 0.75f, true)
    private var voicePlayer: MediaPlayer? = null
    private var pianoFailed = false
    private var foreground = false
    private var focusRequested = false
    private var focused = false
    private var audioDucked = false
    @Volatile private var effectsGain = 0f
    @Volatile private var impactLevel = 0f
    @Volatile private var fruitImpact = 0f
    @Volatile private var musicGain = 0f
    @Volatile private var voiceGain = 0f
    @Volatile private var reactionGain = 0f
    /** Counts spoken lines. A line that is no longer the latest must not start. */
    @Volatile private var voiceLine = 0
    private enum class Speaker { COACH, RACER, REACTION }
    private var speaker: Speaker? = null
    private val voiceSpeaking get() = speaker != null
    private fun volumeFor(who: Speaker?) = if (who == Speaker.REACTION) reactionGain else voiceGain
    private var racerLanguage = RacerLanguage.APP
    private var racerLines = 0
    private var lastVoiceAtMs = 0L
    private val music = BackgroundMusic(app, musicAttributes, output, notices)
    private var hasMusic = false
    private var playlistBoostPercent = 0
    private var flightAudio: JetstreamAudio? = null
    private var flightFailed = false
    private var musicPausedByGuard = false
    private var assetTrackPath: String? = null
    private var assetTrackPlayer: MediaPlayer? = null
    private var assetTrackPrepared = false
    private var assetTrackPreparing = false
    private var assetTrackRunning = false
    private var assetTrackFailed = false
    private var assetTrackSpeed = 1f
    private var assetTrackDurationMs = 1L
    private var assetTrackLastVol = -1f
    private var assetTrackSeeking = false
    private var assetTrackSeekStartedAtMs = 0L
    private var assetTrackLastSampleMs = 0L
    private var assetTrackObservedPosMs = -1L

    fun configure(settings: AppSettings) {
        output.configure(settings.preferHdmiAudio)
        if (racerLanguage != settings.mechanics.racerLanguage) {
            racerLanguage = settings.mechanics.racerLanguage
            racerLines = 0
        }
        val newEffectsGain = if (settings.soundOn) settings.effectsVolumePercent / 100f else 0f
        val newImpactLevel = settings.runnerImpactVolumePercent / 100f
        val newFruitImpact = settings.fruitImpactPercent / 100f
        val newMusicGain = if (settings.musicOn) settings.musicVolumePercent / 100f else 0f
        val newVoiceGain = if (settings.voiceCoachOn) settings.voiceVolumePercent / 100f else 0f
        val newReactionGain = newEffectsGain * settings.mechanics.runnerReactionPercent / 100f
        if (newEffectsGain == effectsGain && newImpactLevel == impactLevel && newFruitImpact == fruitImpact &&
            newMusicGain == musicGain && newVoiceGain == voiceGain && newReactionGain == reactionGain) return
        if ((newEffectsGain > 0f && effectsGain == 0f) || (newMusicGain > 0f && musicGain == 0f)) {
            cueWork.post {
                failedCues.clear()
                pianoFailed = false
            }
            music.forgetError()
            assetTrackFailed = false
        }
        if (newEffectsGain == 0f) flightAudio?.pause()
        effectsGain = newEffectsGain
        impactLevel = newImpactLevel
        fruitImpact = newFruitImpact
        musicGain = newMusicGain
        voiceGain = newVoiceGain
        reactionGain = newReactionGain
        val level = volumeFor(speaker)
        if (level <= 0f) {
            stopVoice()
        } else if (voiceSpeaking) {
            val line = voiceLine
            cueWork.post {
                if (line == voiceLine) try {
                    voicePlayer?.setVolume(level, level)
                } catch (e: IllegalStateException) {
                    reportVoiceError("Voice volume change failed", e)
                }
            }
        }
        cueWork.post {
            cues.keys.toList().forEach { cue ->
                useCue(cue) { track ->
                    if (gain(cue.channel) == 0f) stop(track)
                    else check(track.setVolume(gain(cue.channel)) == AudioTrack.SUCCESS) { "Could not set cue volume" }
                }
            }
            val pianoGain = pianoGain()
            pianoTracks.values.forEach { track ->
                runCatching {
                    if (pianoGain <= 0f) stop(track) else track.setVolume(pianoGain)
                }
            }
        }
        val trackVol = assetTrackGain()
        if (trackVol <= 0f) {
            pauseAssetTrack()
        } else if (assetTrackPrepared) {
            assetTrackPlayer?.let {
                runCatching {
                    it.setVolume(trackVol, trackVol)
                    assetTrackLastVol = trackVol
                }
            }
        }
        if (musicGain == 0f) music.pause() else {
            applyMusicVolume()
            refreshMusic()
        }
        if (musicGain == 0f && effectsGain == 0f && voiceGain == 0f) abandonFocus()
    }

    fun setForeground(active: Boolean) {
        if (foreground == active) return
        foreground = active
        if (!active) {
            music.pause()
            pauseAssetTrack()
            flightAudio?.pause()
            stopCues()
            stopPianoTracks()
            stopVoice()
            abandonFocus()
        }
    }

    fun play(sfx: Sfx) {
        val channel = when (sfx) {
            Sfx.ROCKET_FLY, Sfx.BOMB_FALL, Sfx.BALL_FLY, Sfx.TRAIL_PASS, Sfx.TRAIL_GUARD,
            Sfx.CRASH, Sfx.SMASH, Sfx.BALL_HIT, Sfx.ROCKET_HIT, Sfx.TRAIL_BOMB -> Channel.TRAIL_IMPACT
            Sfx.BOMB -> Channel.FRUIT_IMPACT
            else -> Channel.EFFECT
        }
        playCue(Cue(sfx, channel))
    }
    fun playMusicCue(sfx: Sfx) = playCue(Cue(sfx, Channel.MUSIC))
    fun stopMusicCues() = stopCues(Channel.MUSIC)

    /**
     * Plays a bilingual (English / Persian) neural voice cue from bundled assets.
     * Gently ducks background music while speaking and skips overlapping cues unless [interrupt] is true.
     */
    fun speak(
        cue: VoiceCue,
        interrupt: Boolean = false,
        minGapMs: Long = 0L,
        allowDuringPause: Boolean = false,
    ) {
        speakClip(cue.assetPath(AppLocale.current), interrupt, minGapMs, allowDuringPause, Speaker.COACH)
    }

    internal fun speakRacer(line: RacerLine, voice: RacerVoice): Boolean {
        val language = racerLanguage.language(AppLocale.current, racerLines)
        if (!speakClip(line.assetPath(language, voice), false, 0L, false, Speaker.RACER)) return false
        racerLines++
        return true
    }

    /** A short impact can replace a taunt, never a safety instruction or another player's reaction. */
    internal fun reactToHeartLoss(line: RacerLine, voice: RacerVoice): Boolean =
        speakClip(line.assetPath(AppLocale.current, voice), speaker == Speaker.RACER, 0L, false, Speaker.REACTION)

    private fun speakClip(path: String, interrupt: Boolean, minGapMs: Long, allowDuringPause: Boolean, who: Speaker): Boolean {
        if (volumeFor(who) <= 0f || !foreground) return false
        if (musicPausedByGuard && !allowDuringPause) return false
        if (!ensureFocus()) return false
        val now = SystemClock.uptimeMillis()
        if (!interrupt && voiceSpeaking) return false
        if (!interrupt && minGapMs > 0L && now - lastVoiceAtMs < minGapMs) return false
        stopVoice()
        val line = ++voiceLine
        speaker = who
        lastVoiceAtMs = now
        applyMusicVolume()
        cueWork.post { startVoice(path, line, who) }
        return true
    }

    /** On the cue thread, like all callbacks of the player it makes. */
    private fun startVoice(path: String, line: Int, who: Speaker) {
        if (line != voiceLine) return
        val player = MediaPlayer()
        voicePlayer = player
        fun ended(detail: String? = null, error: Exception? = null) {
            if (player === voicePlayer) {
                voicePlayer = null
                detail?.let { reportVoiceError(it, error) }
                main.post {
                    if (line == voiceLine) {
                        speaker = null
                        applyMusicVolume()
                    }
                }
            }
            output.release(player)
        }
        try {
            player.setAudioAttributes(voiceAttributes)
            app.assets.openFd(path).use { afd ->
                player.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            }
            val volume = volumeFor(who)
            player.setVolume(volume, volume)
            player.setOnCompletionListener { ended() }
            player.setOnErrorListener { _, what, extra ->
                ended("Voice playback failed $what/$extra")
                true
            }
            player.setOnPreparedListener { source ->
                if (source !== voicePlayer || line != voiceLine) return@setOnPreparedListener
                try {
                    source.start()
                    if (com.activekids.BuildConfig.DEBUG && who == Speaker.REACTION) {
                        android.util.Log.d("TrailReaction", "Playing $path")
                    }
                    notices.clear("voice-cue")
                } catch (e: IllegalStateException) {
                    ended("Voice playback failed", e)
                }
            }
            output.attach(player)
            player.prepareAsync()
        } catch (e: Exception) {
            ended("Voice playback failed", e)
        }
    }

    private fun reportVoiceError(detail: String, error: Exception? = null) {
        notices.error("voice-cue", tr("A voice clip couldn't play. Reopen the game to retry.",
            "صدای بازی پخش نشد. بازی را دوباره باز کنید."), "audio", detail, error)
    }

    fun stopVoice() {
        if (!voiceSpeaking) return
        speaker = null
        voiceLine++
        cueWork.post {
            voicePlayer?.let(output::release)
            voicePlayer = null
        }
        applyMusicVolume()
    }

    /** Plays a synthesized grand-piano note (with optional harmony) using a bounded LRU track pool. */
    fun playPianoNote(midiNote: Int, durationMs: Int = 520, harmonyMidi: Int? = null) {
        val vol = pianoGain()
        if (vol <= 0f || musicPausedByGuard || !ensureFocus()) return
        val bucketMs = when {
            durationMs >= 850 -> 1_050
            durationMs >= 620 -> 720
            else -> 480
        }
        cueWork.post { startPianoNote(PianoVoiceKey(midiNote, bucketMs, harmonyMidi), vol) }
    }

    private fun startPianoNote(key: PianoVoiceKey, vol: Float) {
        if (pianoFailed) return
        try {
            val track = pianoTracks[key] ?: run {
                while (pianoTracks.size >= MAX_PIANO_TRACKS) {
                    val oldest = pianoTracks.entries.iterator().next()
                    output.release(oldest.value)
                    pianoTracks.remove(oldest.key)
                }
                val samples = pianoPcmCache.getOrPut(key) { PianoSynth.renderNote(key.midiNote, key.bucketMs, key.harmonyMidi) }
                buildStaticTrack(samples, musicAttributes).also { pianoTracks[key] = it }
            }
            stop(track)
            check(track.reloadStaticData() == AudioTrack.SUCCESS) { "Could not rewind piano note" }
            check(track.setVolume(vol) == AudioTrack.SUCCESS) { "Could not set piano note volume" }
            track.play()
        } catch (e: RuntimeException) {
            pianoFailed = true
            releasePianoTracks()
            notices.error(PIANO_ERROR, tr("Piano audio couldn't play. Toggle sound settings to retry.", "صدای پیانو پخش نشد. تنظیم صدا را خاموش و روشن کنید."),
                "audio", "Piano note ${key.midiNote} failed", e)
        }
    }

    fun setMusicPaused(paused: Boolean) {
        if (musicPausedByGuard == paused) return
        musicPausedByGuard = paused
        if (paused) {
            if (speaker != Speaker.COACH) stopVoice()
            music.pause()
            pauseAssetTrack()
            flightAudio?.pause()
            stopPianoTracks()
        } else {
            refreshMusic()
        }
    }

    /** Asynchronously prepares a bundled asset track during countdown so playback starts with zero stutter. */
    fun preloadAssetTrack(assetPath: String) = ensureExternalTrackPrepared(assetPath, isFile = false)

    /** Asynchronously prepares a local cached audio file (e.g. YouTube song) during countdown. */
    fun preloadFileTrack(filePath: String) = ensureExternalTrackPrepared(filePath, isFile = true)

    /**
     * Plays an audio asset file (e.g. a bundled MP3 song for Magic Piano) uninterrupted as the master clock.
     * Returns the live observed audio position (ms) so gameplay tiles stay synced without ever seeking audio.
     */
    fun syncAssetTrack(assetPath: String, targetPositionMs: Long, playbackSpeed: Float = 1f): Long? =
        syncExternalTrack(sourceKey = assetPath, isFile = false, targetPositionMs = targetPositionMs, playbackSpeed = playbackSpeed, loopStartMs = 0L)

    /**
     * Plays a local cached audio file (e.g. an imported YouTube song) uninterrupted as the master clock.
     * Returns the live observed audio position (ms) relative to file start, or null before playback begins.
     */
    fun syncFileTrack(filePath: String, targetPositionMs: Long, playbackSpeed: Float = 1f, loopStartMs: Long = 0L): Long? =
        syncExternalTrack(sourceKey = filePath, isFile = true, targetPositionMs = targetPositionMs, playbackSpeed = playbackSpeed, loopStartMs = loopStartMs)

    /** Pauses the external track cleanly when gameplay temporarily holds for missing players. */
    fun pauseExternalTrack() = pauseAssetTrack()

    private fun ensureExternalTrackPrepared(sourceKey: String, isFile: Boolean) {
        val fullKey = if (isFile) "file:$sourceKey" else "asset:$sourceKey"
        if (assetTrackPath == fullKey && (assetTrackPrepared || assetTrackPreparing || assetTrackFailed)) return
        disposeAssetTrack()
        assetTrackPath = fullKey
        assetTrackFailed = false
        try {
            val mp = MediaPlayer()
            mp.setAudioAttributes(musicAttributes)
            if (isFile) {
                mp.setDataSource(sourceKey)
            } else {
                app.assets.openFd(sourceKey).use { afd ->
                    mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                }
            }
            mp.isLooping = true
            mp.setOnPreparedListener { source ->
                if (source !== assetTrackPlayer) return@setOnPreparedListener
                assetTrackPreparing = false
                output.attach(source)
                assetTrackPrepared = true
                assetTrackDurationMs = runCatching { source.duration.toLong() }.getOrDefault(1L).coerceAtLeast(1L)
                assetTrackLastVol = -1f
                assetTrackSpeed = 1f
            }
            mp.setOnSeekCompleteListener { source ->
                if (source === assetTrackPlayer) {
                    assetTrackSeeking = false
                }
            }
            mp.setOnErrorListener { source, what, extra ->
                if (source === assetTrackPlayer) {
                    disposeAssetTrack()
                    assetTrackFailed = true
                    notices.error(ASSET_TRACK_ERROR, tr("Song audio stopped. Restart the song to retry.", "پخش آهنگ متوقف شد. آهنگ را دوباره شروع کنید."),
                        "audio", "Track error $what/$extra")
                }
                true
            }
            assetTrackPlayer = mp
            assetTrackPreparing = true
            mp.prepareAsync()
        } catch (e: Exception) {
            disposeAssetTrack()
            assetTrackFailed = true
            notices.error(ASSET_TRACK_ERROR, tr("Could not load song audio.", "بارگذاری صدای آهنگ ممکن نشد."), "audio", "prepareAsync $fullKey failed", e)
        }
    }

    private fun syncExternalTrack(
        sourceKey: String,
        isFile: Boolean,
        targetPositionMs: Long,
        playbackSpeed: Float,
        loopStartMs: Long,
    ): Long? {
        val fullKey = if (isFile) "file:$sourceKey" else "asset:$sourceKey"
        if (assetTrackPath != fullKey) {
            ensureExternalTrackPrepared(sourceKey, isFile)
        }
        val vol = assetTrackGain()
        if (vol <= 0f || assetTrackFailed || musicPausedByGuard || !ensureFocus()) {
            pauseAssetTrack()
            return null
        }
        if (!assetTrackPrepared) {
            if (!assetTrackPreparing) ensureExternalTrackPrepared(sourceKey, isFile)
            return null
        }
        val player = assetTrackPlayer ?: return null
        try {
            val nowMs = SystemClock.uptimeMillis()
            val desiredSpeed = playbackSpeed.coerceIn(0.6f, 1.5f)
            val wrappedTarget = ExternalTrackSync.wrapPosition(targetPositionMs, assetTrackDurationMs, loopStartMs)

            if (kotlin.math.abs(vol - assetTrackLastVol) > 0.005f) {
                player.setVolume(vol, vol)
                assetTrackLastVol = vol
            }

            if (!assetTrackRunning) {
                // Only seek ONCE on initial start (if skipping intro) or resume after a genuine pause.
                if (wrappedTarget > 250L) {
                    assetTrackSeeking = true
                    assetTrackSeekStartedAtMs = nowMs
                    player.seekTo(wrappedTarget, MediaPlayer.SEEK_CLOSEST)
                }
                player.start()
                if (kotlin.math.abs(desiredSpeed - assetTrackSpeed) > 0.01f) {
                    runCatching {
                        player.playbackParams = player.playbackParams.setSpeed(desiredSpeed)
                        assetTrackSpeed = desiredSpeed
                    }
                }
                assetTrackRunning = true
                assetTrackLastSampleMs = nowMs
                assetTrackObservedPosMs = wrappedTarget
                notices.clear(ASSET_TRACK_ERROR)
                return null
            }

            if (kotlin.math.abs(desiredSpeed - assetTrackSpeed) > 0.01f) {
                runCatching {
                    player.playbackParams = player.playbackParams.setSpeed(desiredSpeed)
                    assetTrackSpeed = desiredSpeed
                }
            }

            // Never call seekTo() for drift while playing! Only sample MediaPlayer position at 4 Hz
            // so the falling piano tiles gently stay locked to the uninterrupted audio clock.
            if (assetTrackSeeking) {
                if (nowMs - assetTrackSeekStartedAtMs < ExternalTrackSync.SEEK_INFLIGHT_TIMEOUT_MS) {
                    return null
                }
                assetTrackSeeking = false
            }

            if (nowMs - assetTrackLastSampleMs >= ExternalTrackSync.POSITION_SAMPLE_INTERVAL_MS) {
                val pos = player.currentPosition.toLong()
                assetTrackLastSampleMs = nowMs
                assetTrackObservedPosMs = pos
                if (ExternalTrackSync.needsIntroLoopSkip(pos, assetTrackDurationMs, loopStartMs)) {
                    val safeLoopStart = loopStartMs.coerceIn(0L, (assetTrackDurationMs - 1_000L).coerceAtLeast(0L))
                    assetTrackSeeking = true
                    assetTrackSeekStartedAtMs = nowMs
                    player.seekTo(safeLoopStart, MediaPlayer.SEEK_CLOSEST)
                    return null
                }
                return pos
            }

            val basePos = assetTrackObservedPosMs
            if (basePos < 0L) return null
            val extrapolated = basePos + ((nowMs - assetTrackLastSampleMs) * desiredSpeed).toLong()
            return extrapolated.coerceAtMost(assetTrackDurationMs)
        } catch (e: Exception) {
            disposeAssetTrack()
            assetTrackFailed = true
            notices.error(ASSET_TRACK_ERROR, tr("Could not play song audio.", "پخش صدای آهنگ ممکن نشد."), "audio", "syncExternalTrack $fullKey failed", e)
            return null
        }
    }

    fun setBackgroundPlaylist(playlist: List<Music>, hold: Boolean = false, boostPercent: Int = 0) {
        playlistBoostPercent = boostPercent
        hasMusic = playlist.isNotEmpty() && !hold
        music.setPlaylist(playlist)
        if (hold) music.pause() else refreshMusic()
    }

    fun setBackgroundMusic(theme: Music?) = setBackgroundPlaylist(theme?.let(::listOf).orEmpty())

    internal fun prepareFlight() {
        if (effectsGain <= 0f || flightAudio != null || flightFailed) return
        try {
            val mixer = FlightMixer(impactLevel = { impactLevel }) { name -> readPcm("jetstream/$name.pcm") }
            flightAudio = JetstreamAudio(output, effectsAttributes, mixer) { source, error ->
                if (flightAudio === source) flightError(error)
            }
            notices.clear("jetstream-audio")
        } catch (e: IOException) {
            flightError(e)
        } catch (e: RuntimeException) {
            flightError(e)
        }
    }

    internal fun updateFlight(state: FlightAudio) {
        if (effectsGain <= 0f || musicPausedByGuard || !ensureFocus()) return
        prepareFlight()
        flightAudio?.update(state, if (audioDucked) effectsGain * .30f else effectsGain)
    }

    private fun flightError(error: Exception) {
        flightAudio?.close()
        flightAudio = null
        flightFailed = true
        notices.error("jetstream-audio",
            tr("Flight effects are unavailable. Restart Trail Dash to retry.",
                "صدای پرواز پخش نشد. «مسیر دویدن» را دوباره اجرا کنید."),
            "audio", "mix jetstream effects", error)
    }

    fun stopRound() {
        racerLines = 0
        flightAudio?.close()
        flightAudio = null
        flightFailed = false
        musicPausedByGuard = false
        setBackgroundMusic(null)
        disposeAssetTrack()
        assetTrackPath = null
        assetTrackFailed = false
        stopVoice()
        cueWork.post {
            cues.values.forEach(output::release)
            cues.clear()
            failedCues.clear()
            releasePianoTracks()
            pianoFailed = false
        }
    }

    fun release() {
        stopRound()
        cueThread.quitSafely()
        music.close()
        output.close()
        abandonFocus()
    }

    private fun playCue(cue: Cue) {
        if (gain(cue.channel) <= 0f || !ensureFocus()) return
        cueWork.post { startCue(cue) }
    }

    private fun startCue(cue: Cue) {
        if (cue in failedCues) return
        try {
            if (cue.sound.animalCall != null) {
                // Only the displayed animal should be heard. Release the previous card's native track.
                val previous = cues.keys.firstOrNull { it != cue && it.sound.animalCall != null }
                previous?.let { cues.remove(it)?.let(output::release) }
            }
            val track = cues.getOrPut(cue) { buildCue(cue) }
            // Restarting a thud halfway through a wave clicks when runners collide a frame apart.
            if (cue.channel == Channel.TRAIL_IMPACT && track.playState == AudioTrack.PLAYSTATE_PLAYING &&
                track.playbackHeadPosition < track.bufferSizeInFrames) return
            stop(track)
            check(track.reloadStaticData() == AudioTrack.SUCCESS) { "Could not rewind cue" }
            check(track.setVolume(gain(cue.channel)) == AudioTrack.SUCCESS) { "Could not set cue volume" }
            track.play()
            notices.clear(cueKey(cue))
        } catch (e: RuntimeException) {
            cueFailed(cue, e)
        }
    }

    private fun refreshMusic() {
        if (!hasMusic || musicPausedByGuard || musicGain <= 0f || !ensureFocus()) return
        applyMusicVolume()
        music.play()
    }

    private fun ensureFocus(): Boolean {
        if (!foreground) return false
        if (focusRequested) return focused
        focusRequested = true
        try {
            focused = manager.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            if (focused) notices.clear(FOCUS_NOTICE)
            else focusNotice("Android did not grant audio focus")
        } catch (e: RuntimeException) {
            notices.error(FOCUS_NOTICE, tr("Game audio couldn't start. Reopen Active Kids to retry.", "صدای بازی شروع نشد. برنامه را دوباره باز کنید."),
                "audio", "requestAudioFocus failed", e)
        }
        return focused
    }

    private fun focusChanged(change: Int) {
        if (!foreground || !focusRequested) return
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                focused = true
                audioDucked = false
                notices.clear(FOCUS_NOTICE)
                applyMusicVolume()
                refreshMusic()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                // Keep playing gently ducked during notification chimes instead of cutting out the song.
                focused = true
                audioDucked = true
                applyMusicVolume()
            }
            else -> {
                focused = false
                audioDucked = false
                music.pause()
                pauseAssetTrack()
                flightAudio?.pause()
                stopCues()
                stopPianoTracks()
                stopVoice()
                focusNotice("Android audio focus changed ($change)")
            }
        }
    }

    private fun focusNotice(reason: String) {
        notices.fallback(FOCUS_NOTICE, tr("Game audio is paused. Return to Active Kids when other audio has finished.", "صدای بازی متوقف شد. پس از پایان صدای دیگر به اکتیو کیدز برگردید."),
            "audio", "play game audio", reason, "paused audio")
    }

    private fun abandonFocus() {
        val requested = focusRequested
        focusRequested = false
        focused = false
        if (requested) manager.abandonAudioFocusRequest(focusRequest)
    }

    private fun effectiveMusicGain(): Float {
        var vol = boostedMusicGain(musicGain, playlistBoostPercent)
        if (audioDucked) vol *= 0.30f
        if (voiceSpeaking) vol *= 0.42f
        return vol
    }

    private fun applyMusicVolume() = music.setVolume(effectiveMusicGain())

    private fun stopCues(channel: Channel? = null) {
        cueWork.post { cues.keys.filter { channel == null || it.channel == channel }.forEach { cue -> useCue(cue, ::stop) } }
    }

    private fun useCue(cue: Cue, action: (AudioTrack) -> Unit) {
        val track = cues[cue] ?: return
        try {
            action(track)
        } catch (e: RuntimeException) {
            cueFailed(cue, e)
        }
    }

    private fun cueFailed(cue: Cue, error: RuntimeException) {
        cues.remove(cue)?.let(output::release)
        failedCues += cue
        notices.error(cueKey(cue), tr("A game sound couldn't play. Toggle its audio setting to retry.", "پخش یکی از صداهای بازی ممکن نشد. تنظیم صدا را خاموش و روشن کنید."),
            "audio", "Cue ${cue.sound.name} failed", error, mapOf("channel" to cue.channel.name))
    }

    private fun stop(track: AudioTrack) {
        if (track.playState != AudioTrack.PLAYSTATE_STOPPED) track.stop()
    }

    internal fun cueSamples(sound: Sfx): ShortArray = assetPcmPath(sound)?.let(::loadAssetPcm) ?: SoundSamples.render(sound)

    private fun buildCue(cue: Cue): AudioTrack {
        val samples = cueSamples(cue.sound)
        return buildStaticTrack(samples, if (cue.channel == Channel.MUSIC) musicAttributes else effectsAttributes)
    }

    private fun buildStaticTrack(samples: ShortArray, attributes: AudioAttributes): AudioTrack {
        val track = AudioTrack.Builder()
            .setAudioAttributes(attributes)
            .setAudioFormat(
                AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SoundSamples.SAMPLE_RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(samples.size * Short.SIZE_BYTES)
            .build()
        val written = track.write(samples, 0, samples.size)
        if (written != samples.size) {
            track.release()
            error("AudioTrack wrote $written of ${samples.size} samples")
        }
        output.attach(track, staticFrames = samples.size)
        return track
    }

    private fun pianoGain(): Float = maxOf(effectsGain, musicGain)

    private fun assetTrackGain(): Float {
        val base = maxOf(musicGain, effectsGain * 0.85f)
        return if (audioDucked) base * 0.30f else base
    }

    private fun pauseAssetTrack() {
        if (assetTrackRunning) {
            assetTrackPlayer?.let { runCatching { if (it.isPlaying) it.pause() } }
        }
        assetTrackRunning = false
    }

    private fun disposeAssetTrack() {
        val player = assetTrackPlayer
        assetTrackPlayer = null
        assetTrackPrepared = false
        assetTrackPreparing = false
        assetTrackRunning = false
        assetTrackSpeed = 1f
        assetTrackDurationMs = 1L
        assetTrackLastVol = -1f
        assetTrackSeeking = false
        assetTrackSeekStartedAtMs = 0L
        assetTrackLastSampleMs = 0L
        assetTrackObservedPosMs = -1L
        player?.let(output::release)
    }

    private fun stopPianoTracks() {
        cueWork.post { pianoTracks.values.forEach { track -> runCatching { stop(track) } } }
    }

    private fun releasePianoTracks() {
        pianoTracks.values.forEach(output::release)
        pianoTracks.clear()
    }

    private fun assetPcmPath(sfx: Sfx): String? = when (sfx) {
        Sfx.DAWN_SPARK -> "dawnwing/spark.pcm"
        Sfx.DAWN_CRACK -> "dawnwing/crack.pcm"
        Sfx.DAWN_FREE -> "dawnwing/free.pcm"
        Sfx.DAWN_BUMP -> "dawnwing/bump.pcm"
        Sfx.STREET_SHOT -> "zombie_street/shot.pcm"
        Sfx.STREET_EMPTY -> "zombie_street/empty.pcm"
        Sfx.STREET_RELOAD -> "zombie_street/reload.pcm"
        Sfx.STREET_READY -> "zombie_street/ready.pcm"
        Sfx.STREET_STAGGER -> "zombie_street/stagger.pcm"
        Sfx.STREET_DEFEAT -> "zombie_street/defeat.pcm"
        Sfx.SLICE -> "fruit_punch/sfx_slice.pcm"
        Sfx.PUNCH -> "fruit_punch/sfx_punch.pcm"
        Sfx.FEVER -> "fruit_punch/sfx_frenzy.pcm"
        Sfx.GLOVE_SAVE -> "soccer_goalie/sfx_glove_save.pcm"
        Sfx.STONE_CRACK -> "floor_is_lava/sfx_stone_crack.pcm"
        Sfx.GEM_CHIME -> "floor_is_lava/sfx_gem_chime.pcm"
        Sfx.BALLOON_BOUNCE -> "balloon_volley/sfx_bounce.pcm"
        Sfx.HOOP_CHIME -> "balloon_volley/sfx_hoop.pcm"
        Sfx.COOP_PING -> "balloon_volley/sfx_coop.pcm"
        Sfx.SAFARI_SNAP -> "animal_safari/sfx_snap.pcm"
        Sfx.SAFARI_MASTER -> "animal_safari/sfx_master.pcm"
        Sfx.JET_START -> "jetstream/start.pcm"
        Sfx.JET_LAUNCH -> "jetstream/launch.pcm"
        Sfx.JET_WIN -> "jetstream/win.pcm"
        Sfx.JET_LOSS -> "jetstream/loss.pcm"
        Sfx.COASTER_THRILL -> "coaster_rush/sfx_thrill.pcm"
        Sfx.COASTER_DOUBLE -> "coaster_rush/sfx_double_thrill.pcm"
        Sfx.COASTER_MISS -> "coaster_rush/sfx_miss.pcm"
        Sfx.TAEKWONDO_PADDLE -> "taekwondo_dojo/sfx_paddle_snap.pcm"
        Sfx.TAEKWONDO_BOARD_CRACK -> "taekwondo_dojo/sfx_board_crack.pcm"
        Sfx.TAEKWONDO_BLOCK -> "taekwondo_dojo/sfx_block_parry.pcm"
        Sfx.TAEKWONDO_DRUM -> "taekwondo_dojo/sfx_buk_drum.pcm"
        Sfx.BOMB, Sfx.TRAIL_BOMB -> "trail_dash/sfx_bomb_hit.pcm"
        Sfx.ROCKET_HIT -> "trail_dash/sfx_rocket_hit.pcm"
        Sfx.ROCKET_FLY -> "trail_dash/sfx_rocket_fly.pcm"
        Sfx.BALL_FLY -> "trail_dash/sfx_ball_fly.pcm"
        Sfx.TRAIL_PASS -> "trail_dash/sfx_pass.pcm"
        Sfx.TRAIL_GUARD -> "trail_dash/sfx_guard.pcm"
        Sfx.BOMB_FALL -> "trail_dash/sfx_bomb_fall.pcm"
        Sfx.BALL_HIT -> "trail_dash/sfx_ball_hit.pcm"
        Sfx.CRASH -> "trail_dash/sfx_crash.pcm"
        Sfx.SMASH -> "trail_dash/sfx_smash.pcm"
        else -> sfx.animalCall?.let { "animal_safari/call_$it.pcm" }
    }

    private fun readPcm(path: String): ShortArray = app.assets.open(path).use { stream ->
        val bytes = stream.readBytes()
        val count = bytes.size / Short.SIZE_BYTES
        if (count <= 0 || bytes.size % Short.SIZE_BYTES != 0) throw IOException("Invalid PCM length")
        val out = ShortArray(count)
        ByteBuffer.wrap(bytes, 0, count * Short.SIZE_BYTES).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(out)
        out
    }

    private fun loadAssetPcm(path: String): ShortArray? = try {
        readPcm(path)
    } catch (error: IOException) {
        notices.fallback("audio-asset-$path", tr("A game sound is using a simpler effect. Reinstall Active Kids to restore it.", "یکی از صداهای بازی از افکت ساده‌تری استفاده می‌کند. برای بازگردانی، برنامه را دوباره نصب کنید."),
            "audio", "Read $path", error.toString(), "synthesized cue")
        null
    }

    private fun gain(channel: Channel) = when (channel) {
        Channel.EFFECT -> effectsGain
        Channel.MUSIC -> musicGain
        Channel.TRAIL_IMPACT -> effectsGain * impactLevel
        Channel.FRUIT_IMPACT -> effectsGain * fruitImpact
    }
    private fun cueKey(cue: Cue) = "audio-${cue.channel.name}-${cue.sound.name}"

    private companion object {
        const val FOCUS_NOTICE = "audio-focus"
        const val PIANO_ERROR = "piano-audio"
        const val ASSET_TRACK_ERROR = "asset-track-audio"
        const val MAX_PIANO_TRACKS = 10

        fun attributes(contentType: Int) = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME).setContentType(contentType).build()
    }
}

internal object SoundSamples {
    const val SAMPLE_RATE = 22050
    private const val AMPLITUDE = 20000.0

    fun render(sfx: SoundFx.Sfx): ShortArray = when (sfx) {
        SoundFx.Sfx.DAWN_SPARK -> chirp(440.0, 125.0, 210)
        SoundFx.Sfx.DAWN_CRACK -> stoneCrack(160)
        SoundFx.Sfx.DAWN_FREE -> sequence(660.0 to 90, 830.0 to 90, 990.0 to 140)
        SoundFx.Sfx.DAWN_BUMP -> punch(155)
        SoundFx.Sfx.STREET_SHOT -> stoneCrack(240)
        SoundFx.Sfx.STREET_EMPTY -> snare(75)
        SoundFx.Sfx.STREET_RELOAD -> sequence(740.0 to 75, 410.0 to 85)
        SoundFx.Sfx.STREET_READY -> chirp(570.0, 900.0, 125)
        SoundFx.Sfx.STREET_STAGGER -> punch(185)
        SoundFx.Sfx.STREET_DEFEAT -> roar(380)
        SoundFx.Sfx.STREET_KICK_IMPACT -> streetImpact(kick(210), punch(110))
        SoundFx.Sfx.STREET_KICK_FINISH -> streetImpact(kick(240), roar(360))
        SoundFx.Sfx.STREET_PLAYER_IMPACT -> streetImpact(hoofbeat(240), snare(215))
        SoundFx.Sfx.BUBBLE_SHOT -> chirp(920.0, 82.0, 175)
        SoundFx.Sfx.POP -> chirp(1240.0, 310.0, 140)
        SoundFx.Sfx.REEF_POP -> droplet(398.0, 170)
        SoundFx.Sfx.REEF_PAIR -> droplet(532.0, 210)
        SoundFx.Sfx.REEF_SPIKE -> droplet(190.0, 205)
        SoundFx.Sfx.JET_RING_LOW -> chord(105, 659.25, 1318.51)
        SoundFx.Sfx.JET_RING_MID -> chord(105, 830.61, 1661.22)
        SoundFx.Sfx.JET_RING_HIGH -> chord(155, 987.77, 1975.53)
        SoundFx.Sfx.JET_START -> chirp(570.0, 550.0, 170)
        SoundFx.Sfx.JET_LAUNCH -> chirp(880.0, 1140.0, 350)
        SoundFx.Sfx.JET_WIN -> chirp(120.0, 480.0, 480)
        SoundFx.Sfx.JET_LOSS -> chirp(180.0, 60.0, 640)
        SoundFx.Sfx.TICK -> chord(125, 740.0, 1480.0)
        SoundFx.Sfx.GO -> sequence(659.25 to 95, 830.61 to 95, 1108.73 to 240)
        SoundFx.Sfx.FINISH -> sequence(523.25 to 110, 659.25 to 110, 783.99 to 110, 1046.50 to 420)
        SoundFx.Sfx.LOSS -> sequence(523.25 to 150, 440.0 to 160, 349.23 to 290)
        SoundFx.Sfx.FREEZE -> chirp(1080.0, 330.0, 260)
        SoundFx.Sfx.BROWSE -> chord(90, 540.0, 1080.0)
        SoundFx.Sfx.SELECT -> sequence(523.25 to 75, 783.99 to 125)
        SoundFx.Sfx.SPARKLE -> sequence(880.0 to 55, 1174.66 to 70, 1567.98 to 115)
        SoundFx.Sfx.MATCH -> chord(250, 587.33, 739.99, 880.0, 1174.66)
        SoundFx.Sfx.CLEAR -> chirp(590.0, 990.0, 155)
        SoundFx.Sfx.COLLECT -> sequence(650.0 to 60, 1070.0 to 110)
        SoundFx.Sfx.SHIELD -> chirp(1420.0, 250.0, 175)
        SoundFx.Sfx.UNLOCK -> sequence(430.0 to 75, 670.0 to 100)
        SoundFx.Sfx.HIT -> chirp(280.0, 79.0, 200)
        SoundFx.Sfx.JUMP -> chirp(350.0, 960.0, 160)
        SoundFx.Sfx.MOVE -> chirp(530.0, 385.0, 100)
        SoundFx.Sfx.DANCE_BASS -> chord(195, 130.81, 261.63, 523.25)
        SoundFx.Sfx.DANCE_CHORD -> chord(215, 392.0, 523.25, 659.25)
        SoundFx.Sfx.DANCE_HIGH -> chord(215, 440.0, 587.33, 783.99)
        SoundFx.Sfx.BACKBEAT -> chirp(190.0, 51.0, 95)
        SoundFx.Sfx.COMBO_UP -> sequence(587.33 to 55, 783.99 to 55, 1174.66 to 110)
        SoundFx.Sfx.POWERUP -> sequence(523.25 to 60, 659.25 to 60, 783.99 to 60, 1046.50 to 60, 1567.98 to 150)
        SoundFx.Sfx.FEVER -> sequence(659.25 to 65, 987.77 to 65, 1318.51 to 65, 1975.53 to 190)
        SoundFx.Sfx.BOMB -> kick(280)
        SoundFx.Sfx.ROCKET_HIT -> kick(245)
        SoundFx.Sfx.TRAIL_BOMB -> kick(300)
        SoundFx.Sfx.ROCKET_FLY -> whoosh(430)
        SoundFx.Sfx.BALL_FLY -> chirp(390.0, 210.0, 190)
        SoundFx.Sfx.TRAIL_PASS -> whoosh(230)
        SoundFx.Sfx.TRAIL_GUARD -> chord(260, 670.0, 1005.0)
        SoundFx.Sfx.BOMB_FALL -> chirp(590.0, 185.0, 500)
        SoundFx.Sfx.BALL_HIT -> kick(200)
        SoundFx.Sfx.CRASH -> kick(175)
        SoundFx.Sfx.SMASH -> kick(220)
        SoundFx.Sfx.PERFECT -> chord(220, 783.99, 987.77, 1174.66, 1567.98)
        SoundFx.Sfx.STAR_AWARD -> sequence(783.99 to 80, 1046.50 to 80, 1567.98 to 200)
        SoundFx.Sfx.CLAP -> chirp(1800.0, 680.0, 95)
        SoundFx.Sfx.WARNING -> sequence(880.0 to 70, 659.25 to 70)
        SoundFx.Sfx.BOING -> boing(230)
        SoundFx.Sfx.HOOFBEAT -> hoofbeat(165)
        SoundFx.Sfx.POND_IMPACT -> {
            val thud = kick(195)
            val splash = waterSplash(360)
            ShortArray(splash.size) { i ->
                (0.65 * thud.getOrElse(i) { 0 } + 0.55 * splash[i]).toInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
        }
        SoundFx.Sfx.WATER_SPLASH -> waterSplash(260)
        SoundFx.Sfx.WHOOSH -> whoosh(190)
        SoundFx.Sfx.PADDLE -> paddle(175)
        SoundFx.Sfx.SLICE -> slice(150)
        SoundFx.Sfx.PUNCH -> punch(165)
        SoundFx.Sfx.ROAR -> roar(320)
        SoundFx.Sfx.KICK -> kick(140)
        SoundFx.Sfx.GLOVE_SAVE -> gloveSave(155)
        SoundFx.Sfx.WHISTLE -> whistle(240)
        SoundFx.Sfx.STONE_CRACK -> stoneCrack(180)
        SoundFx.Sfx.LAVA_ERUPT -> lavaErupt(300)
        SoundFx.Sfx.GEM_CHIME -> gemChime(190)
        SoundFx.Sfx.BALLOON_BOUNCE -> balloonBounce(150)
        SoundFx.Sfx.HOOP_CHIME -> hoopChime(220)
        SoundFx.Sfx.COOP_PING -> coopPing(175)
        SoundFx.Sfx.SAFARI_SNAP -> safariSnap(110)
        SoundFx.Sfx.SAFARI_EAGLE, SoundFx.Sfx.SAFARI_FROG, SoundFx.Sfx.SAFARI_FLAMINGO,
        SoundFx.Sfx.SAFARI_ELEPHANT, SoundFx.Sfx.SAFARI_GIRAFFE, SoundFx.Sfx.SAFARI_CRAB,
        SoundFx.Sfx.SAFARI_LION, SoundFx.Sfx.SAFARI_MONKEY, SoundFx.Sfx.SAFARI_RABBIT,
        SoundFx.Sfx.SAFARI_SEAL, SoundFx.Sfx.SAFARI_OWL, SoundFx.Sfx.SAFARI_CAT,
        SoundFx.Sfx.SAFARI_DUCK, SoundFx.Sfx.SAFARI_HORSE, SoundFx.Sfx.SAFARI_COW,
        SoundFx.Sfx.SAFARI_DOG, SoundFx.Sfx.SAFARI_PARROT, SoundFx.Sfx.SAFARI_CHICKEN -> safariSnap(110)
        SoundFx.Sfx.SAFARI_MASTER -> safariMaster(210)
        SoundFx.Sfx.COASTER_THRILL -> coasterThrill()
        SoundFx.Sfx.COASTER_DOUBLE -> coasterDouble()
        SoundFx.Sfx.COASTER_MISS -> coasterMiss(200)
        SoundFx.Sfx.TAEKWONDO_PADDLE -> snare(155)
        SoundFx.Sfx.TAEKWONDO_BOARD_CRACK -> tkdBoardCrack(240)
        SoundFx.Sfx.TAEKWONDO_BLOCK -> snare(140)
        SoundFx.Sfx.TAEKWONDO_DRUM -> chirp(110.0, 58.0, 320)
        SoundFx.Sfx.PIANO_TAP -> chirp(1480.0, 740.0, 65)
        SoundFx.Sfx.PIANO_MISS -> chord(190, 146.83, 155.56)
    }

    private fun tkdBoardCrack(ms: Int): ShortArray {
        val length = SAMPLE_RATE * ms / 1000
        var seed = 0x5173A2B9L
        return ShortArray(length) { index ->
            val t = index.toDouble() / length
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val noise = (((seed ushr 33).toInt() % 2001) - 1000) / 1000.0
            val crack = sin(2 * PI * 920.0 * index / SAMPLE_RATE) * exp(-18.0 * t)
            val env = minOf(1.0, t * 70.0) * (1.0 - t) * exp(-6.5 * t)
            ((0.68 * noise + 0.32 * crack) * env * AMPLITUDE).toInt().toShort()
        }
    }

    private fun coasterThrill(): ShortArray =
        sequence(523.25 to 50, 783.99 to 50, 1046.50 to 90)

    private fun coasterDouble(): ShortArray =
        sequence(587.33 to 50, 880.0 to 50, 1174.66 to 50, 1567.98 to 80)

    private fun coasterMiss(ms: Int): ShortArray {
        val length = SAMPLE_RATE * ms / 1000
        var phase = 0.0
        return ShortArray(length) { index ->
            val t = index.toDouble() / length
            val freq = if (t < 0.5) 260.0 else 175.0
            phase += 2 * PI * freq / SAMPLE_RATE
            val env = minOf(1.0, t * 40.0) * (1.0 - t)
            (sin(phase) * env * AMPLITUDE).toInt().toShort()
        }
    }

    private fun safariSnap(ms: Int): ShortArray {
        val length = SAMPLE_RATE * ms / 1000
        var seed = 0x5B2E91C3L
        return ShortArray(length) { index ->
            val t = index.toDouble() / length
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val click = (((seed ushr 33).toInt() % 2001) - 1000) / 1000.0
            val tone = sin(2 * PI * 1450.0 * t) * exp(-18.0 * t)
            val env = minOf(1.0, t * 80.0) * (1.0 - t)
            ((0.62 * click * exp(-14.0 * t) + 0.38 * tone) * env * AMPLITUDE).toInt().toShort()
        }
    }

    private fun safariMaster(ms: Int): ShortArray =
        sequence(523.25 to 55, 659.25 to 55, 783.99 to 100)

    private fun balloonBounce(ms: Int): ShortArray {
        val length = SAMPLE_RATE * ms / 1000
        var phase = 0.0
        return ShortArray(length) { index ->
            val t = index.toDouble() / length
            val freq = 310.0 + 490.0 * sin(PI * minOf(1.0, t * 1.4))
            phase += 2 * PI * freq / SAMPLE_RATE
            val env = minOf(1.0, t * 50.0) * (1.0 - t) * exp(-2.8 * t)
            (sin(phase) * env * AMPLITUDE).toInt().toShort()
        }
    }

    private fun hoopChime(ms: Int): ShortArray =
        sequence(783.99 to 50, 987.77 to 50, 1174.66 to 50, 1567.98 to 70)

    private fun coopPing(ms: Int): ShortArray =
        sequence(659.25 to 60, 1046.50 to 115)

    private fun stoneCrack(ms: Int): ShortArray {
        val length = SAMPLE_RATE * ms / 1000
        var phase = 0.0
        var seed = 0x3F8A21C5L
        var lp = 0.0
        return ShortArray(length) { index ->
            val t = index.toDouble() / length
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val white = (((seed ushr 33).toInt() % 2001) - 1000) / 1000.0
            lp += 0.42 * (white - lp)
            val crunch = white - lp * 0.45
            phase += 2 * PI * (185.0 - 95.0 * t) / SAMPLE_RATE
            val env = minOf(1.0, t * 75.0) * (1.0 - t) * exp(-4.8 * t)
            ((0.55 * crunch + 0.45 * sin(phase)) * env * AMPLITUDE).toInt().toShort()
        }
    }

    private fun lavaErupt(ms: Int): ShortArray {
        val length = SAMPLE_RATE * ms / 1000
        var subPhase = 0.0
        var bubblePhase = 0.0
        var seed = 0x8C4E2719L
        var lp = 0.0
        return ShortArray(length) { index ->
            val t = index.toDouble() / length
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val white = (((seed ushr 33).toInt() % 2001) - 1000) / 1000.0
            lp += 0.18 * (white - lp)
            subPhase += 2 * PI * (92.0 + 48.0 * sin(PI * t)) / SAMPLE_RATE
            bubblePhase += 2 * PI * (240.0 + 520.0 * t + 90.0 * sin(2 * PI * 14.0 * t)) / SAMPLE_RATE
            val env = minOf(1.0, t * 28.0) * (1.0 - t) * exp(-1.8 * t)
            ((0.48 * sin(subPhase) + 0.34 * lp + 0.18 * sin(bubblePhase)) * env * AMPLITUDE).toInt().toShort()
        }
    }

    private fun gemChime(ms: Int): ShortArray =
        sequence(1046.50 to 45, 1318.51 to 45, 1567.98 to 45, 2093.00 to 55)

    private fun gloveSave(ms: Int): ShortArray {
        val length = SAMPLE_RATE * ms / 1000
        var phase = 0.0
        var seed = 0x51C39B2FL
        return ShortArray(length) { index ->
            val t = index.toDouble() / length
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val noise = (((seed ushr 33).toInt() % 2001) - 1000) / 1000.0
            val freq = 260.0 * exp(-8.0 * t) + 76.0
            phase += 2 * PI * freq / SAMPLE_RATE
            val body = sin(phase) * exp(-5.0 * t)
            val slap = noise * exp(-12.0 * t)
            val env = minOf(1.0, t * 70.0) * (1.0 - t)
            ((0.68 * body + 0.32 * slap) * env * AMPLITUDE).toInt().toShort()
        }
    }

    private fun whistle(ms: Int): ShortArray {
        val length = SAMPLE_RATE * ms / 1000
        var phase = 0.0
        return ShortArray(length) { index ->
            val t = index.toDouble() / length
            val peaMod = 1.0 + 0.22 * sin(2 * PI * 38.0 * t)
            val f = 2760.0 + 180.0 * sin(2 * PI * 24.0 * t)
            phase += 2 * PI * f / SAMPLE_RATE
            val env = minOf(1.0, t * 28.0) * (1.0 - t) * exp(-1.2 * t)
            (sin(phase) * peaMod * 0.78 * env * AMPLITUDE).toInt().toShort()
        }
    }

    private fun slice(ms: Int): ShortArray {
        val length = SAMPLE_RATE * ms / 1000
        var phase = 0.0
        var seed = 0x9E3779B9L
        return ShortArray(length) { index ->
            val t = index.toDouble() / length
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val noise = (((seed ushr 33).toInt() % 2001) - 1000) / 1000.0
            val freq = 1950.0 - 1450.0 * t
            phase += 2 * PI * freq / SAMPLE_RATE
            val pop = sin(phase) * exp(-6.5 * t)
            val env = minOf(1.0, t * 65.0) * (1.0 - t)
            ((0.45 * pop + 0.55 * noise * exp(-4.0 * t)) * env * AMPLITUDE).toInt().toShort()
        }
    }

    private fun punch(ms: Int): ShortArray {
        val length = SAMPLE_RATE * ms / 1000
        var phase = 0.0
        var seed = 0x7A2E9C3DL
        return ShortArray(length) { index ->
            val t = index.toDouble() / length
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val noise = (((seed ushr 33).toInt() % 2001) - 1000) / 1000.0
            val freq = 340.0 * exp(-6.8 * t) + 72.0
            phase += 2 * PI * freq / SAMPLE_RATE
            val thud = sin(phase) * exp(-4.8 * t)
            val snap = noise * exp(-9.5 * t)
            val env = minOf(1.0, t * 75.0) * (1.0 - t)
            ((0.72 * thud + 0.28 * snap) * env * AMPLITUDE).toInt().toShort()
        }
    }

    private fun roar(ms: Int): ShortArray {
        val length = SAMPLE_RATE * ms / 1000
        var phase = 0.0
        var seed = 0x41C64E6DL
        var lp = 0.0
        return ShortArray(length) { index ->
            val t = index.toDouble() / length
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val white = (((seed ushr 33).toInt() % 2001) - 1000) / 1000.0
            lp += 0.14 * (white - lp)
            val f = 145.0 - 52.0 * t + 14.0 * sin(2 * PI * 24.0 * t)
            phase += 2 * PI * f / SAMPLE_RATE
            val env = minOf(1.0, t * 18.0) * (1.0 - t) * exp(-1.5 * t)
            ((0.68 * sin(phase) + 0.32 * lp) * env * AMPLITUDE).toInt().toShort()
        }
    }

    private fun streetImpact(body: ShortArray, detail: ShortArray): ShortArray =
        ShortArray(maxOf(body.size, detail.size)) { i ->
            (0.82 * body.getOrElse(i) { 0 } + 0.55 * detail.getOrElse(i) { 0 }).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }

    private fun kick(ms: Int): ShortArray {
        val length = SAMPLE_RATE * ms / 1000
        var phase = 0.0
        return ShortArray(length) { index ->
            val t = index.toDouble() / length
            val f = 220.0 * exp(-7.5 * t) + 52.0
            phase += 2 * PI * f / SAMPLE_RATE
            val env = minOf(1.0, t * 70.0) * (1.0 - t) * exp(-6.0 * t)
            (sin(phase) * env * AMPLITUDE).toInt().toShort()
        }
    }

    private fun whoosh(ms: Int): ShortArray {
        val length = SAMPLE_RATE * ms / 1000
        var seed = 0x7E3A1B95L
        var lp = 0.0
        return ShortArray(length) { index ->
            val t = index.toDouble() / length
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val white = (((seed ushr 33).toInt() % 2001) - 1000) / 1000.0
            val cutoff = 0.08 + 0.35 * sin(PI * t)
            lp += cutoff * (white - lp)
            val env = sin(PI * t) * exp(-1.2 * t)
            (lp * env * 0.85 * AMPLITUDE).toInt().toShort()
        }
    }

    private fun paddle(ms: Int): ShortArray {
        val length = SAMPLE_RATE * ms / 1000
        var phase = 0.0
        var seed = 0x4D2C8A17L
        var lp = 0.0
        return ShortArray(length) { index ->
            val t = index.toDouble() / length
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val white = (((seed ushr 33).toInt() % 2001) - 1000) / 1000.0
            lp += 0.24 * (white - lp)
            phase += 2 * PI * (280.0 - 110.0 * t) / SAMPLE_RATE
            val env = minOf(1.0, t * 40.0) * (1.0 - t) * exp(-4.2 * t)
            ((0.58 * lp + 0.42 * sin(phase)) * env * AMPLITUDE).toInt().toShort()
        }
    }

    private fun hoofbeat(ms: Int): ShortArray {
        val length = SAMPLE_RATE * ms / 1000
        var phaseA = 0.0
        var phaseB = 0.0
        var seed = 0x51A7F3C9L
        return ShortArray(length) { index ->
            val t = index.toDouble() / length
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val clickNoise = (((seed ushr 33).toInt() % 2001) - 1000) / 1000.0
            val tap1 = if (t < 0.42) {
                val u = t / 0.42
                val freq = 320.0 - 175.0 * u
                phaseA += 2 * PI * freq / SAMPLE_RATE
                val env = minOf(1.0, u * 55.0) * (1.0 - u) * exp(-5.0 * u)
                (0.78 * sin(phaseA) + 0.22 * clickNoise * exp(-9.0 * u)) * env
            } else 0.0
            val tap2 = if (t >= 0.46) {
                val u = (t - 0.46) / 0.54
                val freq = 390.0 - 210.0 * u
                phaseB += 2 * PI * freq / SAMPLE_RATE
                val env = minOf(1.0, u * 55.0) * (1.0 - u) * exp(-5.2 * u)
                (0.76 * sin(phaseB) + 0.24 * clickNoise * exp(-9.0 * u)) * env
            } else 0.0
            ((tap1 * 0.92 + tap2 * 0.78) * AMPLITUDE).toInt().toShort()
        }
    }

    private fun waterSplash(ms: Int): ShortArray {
        val length = SAMPLE_RATE * ms / 1000
        var phase = 0.0
        var seed = 0x2468ACE1L
        var lp = 0.0
        return ShortArray(length) { index ->
            val t = index.toDouble() / length
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val white = (((seed ushr 33).toInt() % 2001) - 1000) / 1000.0
            lp += 0.34 * (white - lp)
            val spray = white - lp * 0.45
            val bubbleFreq = 460.0 + 980.0 * t + 140.0 * sin(2 * PI * 18.0 * t)
            phase += 2 * PI * bubbleFreq / SAMPLE_RATE
            val env = minOf(1.0, t * 42.0) * (1.0 - t) * exp(-2.9 * t)
            ((0.68 * spray + 0.32 * sin(phase)) * env * AMPLITUDE).toInt().toShort()
        }
    }

    private fun boing(ms: Int): ShortArray {
        val length = SAMPLE_RATE * ms / 1000
        var phase = 0.0
        return ShortArray(length) { index ->
            val t = index.toDouble() / length
            val freq = 195.0 + 360.0 * t + 75.0 * sin(2 * PI * 14.0 * t) * (1.0 - t)
            val env = minOf(1.0, t * 40.0) * (1.0 - t) * exp(-2.6 * t)
            val sample = (sin(phase) * env * AMPLITUDE).toInt().toShort()
            phase += 2 * PI * freq / SAMPLE_RATE
            sample
        }
    }

    private fun snare(ms: Int): ShortArray {
        val length = SAMPLE_RATE * ms / 1000
        var seed = 0x13572468L
        return ShortArray(length) { index ->
            val t = index.toDouble() / length
            seed = (seed * 6364136223846793005L + 1442695040888963407L)
            val noise = (((seed ushr 33).toInt() % 2001) - 1000) / 1000.0
            val body = sin(2 * PI * 185.0 * index / SAMPLE_RATE) * exp(-10.0 * t)
            val snap = minOf(1.0, t * 50.0) * (1.0 - t) * exp(-5.0 * t)
            ((0.55 * noise + 0.45 * body) * snap * AMPLITUDE).toInt().toShort()
        }
    }

    /** Short rising bubble resonance with a soft attack and no trailing click. */
    private fun droplet(hz: Double, ms: Int): ShortArray {
        val count = ms * SAMPLE_RATE / 1000
        return ShortArray(count) { i ->
            val t = i.toDouble() / count
            val phase = 2 * PI * hz * i / SAMPLE_RATE * (1 + .48 * t)
            val envelope = (1 - exp(-t * 54)) * exp(-t * 5) * (1 - t)
            ((sin(phase) + .12 * sin(phase * 2.03)) * envelope * AMPLITUDE * .65).toInt().toShort()
        }
    }

    private fun chirp(from: Double, to: Double, ms: Int): ShortArray {
        val length = SAMPLE_RATE * ms / 1000
        var phase = 0.0
        return ShortArray(length) { index ->
            val t = index.toDouble() / length
            phase += 2 * PI * (from + (to - from) * t) / SAMPLE_RATE
            (sin(phase) * minOf(1.0, t * 45) * (1 - t) * exp(-3 * t) * AMPLITUDE).toInt().toShort()
        }
    }

    private fun chord(ms: Int, vararg frequencies: Double): ShortArray {
        val length = SAMPLE_RATE * ms / 1000
        return ShortArray(length) { index ->
            val t = index.toDouble() / length
            val tone = frequencies.sumOf { sin(2 * PI * it * index / SAMPLE_RATE) } / frequencies.size
            (tone * minOf(1.0, t * 35) * (1 - t) * AMPLITUDE).toInt().toShort()
        }
    }

    private fun sequence(vararg notes: Pair<Double, Int>): ShortArray {
        val clips = notes.map { (frequency, ms) -> chord(ms, frequency, frequency * 2) }
        val result = ShortArray(clips.sumOf { it.size })
        var offset = 0
        for (clip in clips) {
            clip.copyInto(result, offset)
            offset += clip.size
        }
        return result
    }
}
