package com.activekids.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import com.activekids.R
import com.activekids.core.NoticeCenter
import com.activekids.settings.AppSettings
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/** Shuffled bag player for multi-track background music without back-to-back repeats. */
internal class MusicJukebox(private val random: Random = Random.Default) {
    var activePlaylist: List<SoundFx.Music> = emptyList()
        private set
    var currentTrack: SoundFx.Music? = null
        private set
    private var lastPlayed: SoundFx.Music? = null
    private val bag = ArrayDeque<SoundFx.Music>()
    private var completedLoops = 0

    /** Switches playlist when it changed; returns true when playback should load a new track. */
    fun setPlaylist(playlist: List<SoundFx.Music>): Boolean {
        if (playlist == activePlaylist) return false
        activePlaylist = playlist
        bag.clear()
        completedLoops = 0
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

/** Game audio shares Android's media volume and output route. All calls run on the main thread. */
class SoundFx(context: Context, private val notices: NoticeCenter) {
    enum class Sfx {
        STREET_SHOT, STREET_EMPTY, STREET_RELOAD, STREET_READY, STREET_STAGGER, STREET_DEFEAT,
        STREET_KICK_IMPACT, STREET_KICK_FINISH, STREET_PLAYER_IMPACT,
        BUBBLE_SHOT, POND_IMPACT, POP, TICK, GO, FINISH, LOSS, FREEZE,
        BROWSE, SELECT, SPARKLE, MATCH, CLEAR, COLLECT, SHIELD, UNLOCK, HIT, JUMP, MOVE,
        DANCE_BASS, DANCE_CHORD, DANCE_HIGH, BACKBEAT,
        COMBO_UP, POWERUP, FEVER, BOMB, PERFECT, STAR_AWARD, CLAP, WARNING,
        BOING, HOOFBEAT, WATER_SPLASH, WHOOSH, PADDLE, SLICE, PUNCH, ROAR, KICK, GLOVE_SAVE, WHISTLE,
        STONE_CRACK, LAVA_ERUPT, GEM_CHIME,
        DINO_STOMP, UFO_SMASH,
        BALLOON_BOUNCE, HOOP_CHIME, COOP_PING,
        SAFARI_SNAP, SAFARI_MASTER,
        GLIDER_RING, GLIDER_FLAP, GLIDER_THUNDER,
        SKI_CARVE, SKI_BIG_AIR, SKI_WIPEOUT,
        KAYAK_PADDLE, KAYAK_RING, KAYAK_BOULDER,
        COASTER_THRILL, COASTER_DOUBLE, COASTER_MISS,
        REEF_PEARL, REEF_CLAM, REEF_ZAP,
        TAEKWONDO_PADDLE, TAEKWONDO_BOARD_CRACK, TAEKWONDO_BLOCK, TAEKWONDO_DRUM,
    }

    enum class Music(internal val resource: Int, val title: String = "") {
        MIDNIGHT_ROAD(R.raw.music_zombie_1, "Midnight Road"),
        ALLEY_ECHO(R.raw.music_zombie_2, "Alley Echo"),
        FOG_SIGNAL(R.raw.music_zombie_3, "Fog Signal"),
        LAST_LANTERN(R.raw.music_zombie_4, "Last Lantern"),
        ARCADE(R.raw.music_arcade, "Arcade"),
        TRAIL(R.raw.music_trail, "Trail"),
        DREAM(R.raw.music_dream, "Dream"),
        YOGA_ZEN(R.raw.music_yoga_zen, "Zen Garden"),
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
        ZEN_BREEZE(R.raw.music_zen_breeze, "Zen Breeze");

        companion object {
            val MIDNIGHT_PLAYLIST = listOf(MIDNIGHT_ROAD, ALLEY_ECHO, FOG_SIGNAL, LAST_LANTERN)
            val FREEZE_DANCE_PLAYLIST = listOf(
                DANCE_DISCO, DANCE_POP, DANCE_TROPICAL, DANCE_ROBOT, DANCE_FIESTA,
            )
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
            val ZEN_PLAYLIST = listOf(
                YOGA_ZEN, ZEN_BREEZE, STARLIGHT_HOP, DREAM,
            )
            val WORKOUT_WARMUP_PLAYLIST = listOf(
                DANCE_TROPICAL, PIXEL_BOUNCE, DANCE_FIESTA, SKY_GLIDER,
            )
            val WORKOUT_CARDIO_PLAYLIST = listOf(
                TURBO_RUSH, DANCE_POP, DANCE_DISCO, DANCE_ROBOT, TRAIL,
            )
            val WORKOUT_STRENGTH_PLAYLIST = listOf(
                DOJO_PULSE, STUDIO_GROOVE, TURBO_RUSH, DANCE_ROBOT,
            )
        }
    }

    private enum class Channel { EFFECT, MUSIC }
    private data class Cue(val sound: Sfx, val channel: Channel)

    private val app = context.applicationContext
    private val manager = app.getSystemService(AudioManager::class.java)
    private val musicAttributes = attributes(AudioAttributes.CONTENT_TYPE_MUSIC)
    private val effectsAttributes = attributes(AudioAttributes.CONTENT_TYPE_SONIFICATION)
    private val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(musicAttributes)
        .setAcceptsDelayedFocusGain(true)
        .setWillPauseWhenDucked(true)
        .setOnAudioFocusChangeListener(::focusChanged, Handler(Looper.getMainLooper()))
        .build()

    private val cues = mutableMapOf<Cue, AudioTrack>()
    private val failedCues = mutableSetOf<Cue>()
    private var foreground = false
    private var focusRequested = false
    private var focused = false
    private var effectsGain = 0f
    private var musicGain = 0f
    private val jukebox = MusicJukebox()
    private var musicPlayer: MediaPlayer? = null
    private var musicRunning = false
    private var musicFailed = false
    private var musicPausedByGuard = false

    fun configure(settings: AppSettings) {
        val newEffectsGain = if (settings.soundOn) settings.effectsVolumePercent / 100f else 0f
        val newMusicGain = if (settings.musicOn) settings.musicVolumePercent / 100f else 0f
        if (newEffectsGain == effectsGain && newMusicGain == musicGain) return
        if ((newEffectsGain > 0f && effectsGain == 0f) || (newMusicGain > 0f && musicGain == 0f)) {
            failedCues.clear()
            musicFailed = false
        }
        effectsGain = newEffectsGain
        musicGain = newMusicGain
        cues.keys.toList().forEach { cue ->
            useCue(cue) { track ->
                if (gain(cue.channel) == 0f) stop(track)
                else check(track.setVolume(gain(cue.channel)) == AudioTrack.SUCCESS) { "Could not set cue volume" }
            }
        }
        if (musicGain == 0f) pauseMusic() else {
            withMusic { it.setVolume(musicGain, musicGain) }
            refreshMusic()
        }
        if (musicGain == 0f && effectsGain == 0f) abandonFocus()
    }

    fun setForeground(active: Boolean) {
        if (foreground == active) return
        foreground = active
        if (!active) {
            pauseMusic()
            stopCues()
            abandonFocus()
        }
    }

    fun play(sfx: Sfx) = playCue(Cue(sfx, Channel.EFFECT))
    fun playMusicCue(sfx: Sfx) = playCue(Cue(sfx, Channel.MUSIC))
    fun stopMusicCues() = stopCues(Channel.MUSIC)

    fun setMusicPaused(paused: Boolean) {
        if (musicPausedByGuard == paused) return
        musicPausedByGuard = paused
        if (paused) pauseMusic() else refreshMusic()
    }

    fun setBackgroundPlaylist(playlist: List<Music>) {
        if (jukebox.setPlaylist(playlist)) {
            disposeMusic()
            musicFailed = false
        }
        refreshMusic()
    }

    fun setBackgroundMusic(theme: Music?) = setBackgroundPlaylist(theme?.let(::listOf).orEmpty())

    fun stopRound() {
        musicPausedByGuard = false
        setBackgroundMusic(null)
        cues.values.forEach(AudioTrack::release)
        cues.clear()
        failedCues.clear()
    }

    fun release() {
        stopRound()
        abandonFocus()
    }

    private fun playCue(cue: Cue) {
        if (gain(cue.channel) <= 0f || cue in failedCues || !ensureFocus()) return
        try {
            val track = cues.getOrPut(cue) { buildCue(cue) }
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
        val theme = jukebox.currentTrack ?: return
        if (musicRunning || musicFailed || musicPausedByGuard || musicGain <= 0f || !ensureFocus()) return
        try {
            val player = musicPlayer ?: checkNotNull(MediaPlayer.create(app, theme.resource, musicAttributes,
                AudioManager.AUDIO_SESSION_ID_GENERATE)) { "Could not open background track" }.also { created ->
                musicPlayer = created
                created.isLooping = jukebox.activePlaylist.size <= 1
                created.setOnCompletionListener { source ->
                    if (source !== musicPlayer) return@setOnCompletionListener
                    val dur = runCatching { source.duration }.getOrDefault(0)
                    if (jukebox.onTrackCompleted(dur)) {
                        disposeMusic()
                        refreshMusic()
                    } else if (musicRunning && musicGain > 0f) {
                        withMusic {
                            it.seekTo(0)
                            it.start()
                        }
                    }
                }
                created.setOnErrorListener { source, what, extra ->
                    if (source === musicPlayer) musicFailed("Android playback error $what/$extra")
                    true
                }
            }
            player.setVolume(musicGain, musicGain)
            player.start()
            musicRunning = true
            notices.clear(MUSIC_ERROR)
        } catch (e: RuntimeException) {
            musicFailed("Could not start ${theme.name}", e)
        }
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
            notices.error(FOCUS_NOTICE, "Game audio couldn't start. Reopen Active Kids to retry.",
                "audio", "requestAudioFocus failed", e)
        }
        return focused
    }

    private fun focusChanged(change: Int) {
        if (!foreground || !focusRequested) return
        if (change == AudioManager.AUDIOFOCUS_GAIN) {
            focused = true
            notices.clear(FOCUS_NOTICE)
            refreshMusic()
        } else {
            focused = false
            pauseMusic()
            stopCues()
            focusNotice("Android audio focus changed ($change)")
        }
    }

    private fun focusNotice(reason: String) {
        notices.fallback(FOCUS_NOTICE, "Game audio is paused. Return to Active Kids when other audio has finished.",
            "audio", "play game audio", reason, "paused audio")
    }

    private fun abandonFocus() {
        val requested = focusRequested
        focusRequested = false
        focused = false
        if (requested) manager.abandonAudioFocusRequest(focusRequest)
    }

    private fun pauseMusic() {
        if (musicRunning) withMusic(MediaPlayer::pause)
        musicRunning = false
    }

    private fun disposeMusic() {
        val player = musicPlayer
        musicPlayer = null
        musicRunning = false
        player?.release()
    }

    private fun withMusic(action: (MediaPlayer) -> Unit) {
        val player = musicPlayer ?: return
        try {
            action(player)
        } catch (e: RuntimeException) {
            musicFailed("Could not update background playback", e)
        }
    }

    private fun musicFailed(detail: String, error: RuntimeException? = null) {
        disposeMusic()
        musicFailed = true
        notices.error(MUSIC_ERROR, "Background music stopped. Start another round to retry.", "audio", detail, error)
    }

    private fun stopCues(channel: Channel? = null) {
        cues.keys.filter { channel == null || it.channel == channel }.forEach { cue -> useCue(cue, ::stop) }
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
        cues.remove(cue)?.release()
        failedCues += cue
        notices.error(cueKey(cue), "A game sound couldn't play. Toggle its audio setting to retry.",
            "audio", "Cue ${cue.sound.name} failed", error, mapOf("channel" to cue.channel.name))
    }

    private fun stop(track: AudioTrack) {
        if (track.playState != AudioTrack.PLAYSTATE_STOPPED) track.stop()
    }

    private fun buildCue(cue: Cue): AudioTrack {
        val samples = assetPcmPath(cue.sound)?.let(::loadAssetPcm) ?: SoundSamples.render(cue.sound)
        val track = AudioTrack.Builder()
            .setAudioAttributes(if (cue.channel == Channel.MUSIC) musicAttributes else effectsAttributes)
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
        return track
    }

    private fun assetPcmPath(sfx: Sfx): String? = when (sfx) {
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
        Sfx.DINO_STOMP -> "dino_stomp/sfx_stomp.pcm"
        Sfx.UFO_SMASH -> "dino_stomp/sfx_ufo_smash.pcm"
        Sfx.BALLOON_BOUNCE -> "balloon_volley/sfx_bounce.pcm"
        Sfx.HOOP_CHIME -> "balloon_volley/sfx_hoop.pcm"
        Sfx.COOP_PING -> "balloon_volley/sfx_coop.pcm"
        Sfx.SAFARI_SNAP -> "animal_safari/sfx_snap.pcm"
        Sfx.SAFARI_MASTER -> "animal_safari/sfx_master.pcm"
        Sfx.GLIDER_RING -> "sky_glider/sfx_ring.pcm"
        Sfx.GLIDER_FLAP -> "sky_glider/sfx_flap.pcm"
        Sfx.GLIDER_THUNDER -> "sky_glider/sfx_thunder.pcm"
        Sfx.SKI_CARVE -> "alpine_ski/sfx_carve.pcm"
        Sfx.SKI_BIG_AIR -> "alpine_ski/sfx_big_air.pcm"
        Sfx.SKI_WIPEOUT -> "alpine_ski/sfx_wipeout.pcm"
        Sfx.KAYAK_PADDLE -> "river_kayak/sfx_paddle.pcm"
        Sfx.KAYAK_RING -> "river_kayak/sfx_rapids_ring.pcm"
        Sfx.KAYAK_BOULDER -> "river_kayak/sfx_boulder.pcm"
        Sfx.COASTER_THRILL -> "coaster_rush/sfx_thrill.pcm"
        Sfx.COASTER_DOUBLE -> "coaster_rush/sfx_double_thrill.pcm"
        Sfx.COASTER_MISS -> "coaster_rush/sfx_miss.pcm"
        Sfx.REEF_PEARL -> "reef_dive/sfx_pearl.pcm"
        Sfx.REEF_CLAM -> "reef_dive/sfx_clam.pcm"
        Sfx.REEF_ZAP -> "reef_dive/sfx_zap.pcm"
        Sfx.TAEKWONDO_PADDLE -> "taekwondo_dojo/sfx_paddle_snap.pcm"
        Sfx.TAEKWONDO_BOARD_CRACK -> "taekwondo_dojo/sfx_board_crack.pcm"
        Sfx.TAEKWONDO_BLOCK -> "taekwondo_dojo/sfx_block_parry.pcm"
        Sfx.TAEKWONDO_DRUM -> "taekwondo_dojo/sfx_buk_drum.pcm"
        else -> null
    }

    private fun loadAssetPcm(path: String): ShortArray? = try {
        app.assets.open(path).use { stream ->
            val bytes = stream.readBytes()
            val count = bytes.size / Short.SIZE_BYTES
            if (count <= 0) return null
            val out = ShortArray(count)
            ByteBuffer.wrap(bytes, 0, count * Short.SIZE_BYTES).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(out)
            out
        }
    } catch (_: IOException) {
        null
    }

    private fun gain(channel: Channel) = if (channel == Channel.MUSIC) musicGain else effectsGain
    private fun cueKey(cue: Cue) = "audio-${cue.channel.name}-${cue.sound.name}"

    private companion object {
        const val MUSIC_ERROR = "background-music"
        const val FOCUS_NOTICE = "audio-focus"

        fun attributes(contentType: Int) = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME).setContentType(contentType).build()
    }
}

internal object SoundSamples {
    const val SAMPLE_RATE = 22050
    private const val AMPLITUDE = 20000.0

    fun render(sfx: SoundFx.Sfx): ShortArray = when (sfx) {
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
        SoundFx.Sfx.BOMB -> chirp(210.0, 42.0, 240)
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
        SoundFx.Sfx.DINO_STOMP -> dinoStomp(195)
        SoundFx.Sfx.UFO_SMASH -> ufoSmash(180)
        SoundFx.Sfx.BALLOON_BOUNCE -> balloonBounce(150)
        SoundFx.Sfx.HOOP_CHIME -> hoopChime(220)
        SoundFx.Sfx.COOP_PING -> coopPing(175)
        SoundFx.Sfx.SAFARI_SNAP -> safariSnap(110)
        SoundFx.Sfx.SAFARI_MASTER -> safariMaster(210)
        SoundFx.Sfx.GLIDER_RING -> gliderRing()
        SoundFx.Sfx.GLIDER_FLAP -> gliderFlap(165)
        SoundFx.Sfx.GLIDER_THUNDER -> gliderThunder(220)
        SoundFx.Sfx.SKI_CARVE -> skiCarve(150)
        SoundFx.Sfx.SKI_BIG_AIR -> skiBigAir()
        SoundFx.Sfx.SKI_WIPEOUT -> skiWipeout(210)
        SoundFx.Sfx.KAYAK_PADDLE -> kayakPaddle(140)
        SoundFx.Sfx.KAYAK_RING -> kayakRing()
        SoundFx.Sfx.KAYAK_BOULDER -> kayakBoulder(200)
        SoundFx.Sfx.COASTER_THRILL -> coasterThrill()
        SoundFx.Sfx.COASTER_DOUBLE -> coasterDouble()
        SoundFx.Sfx.COASTER_MISS -> coasterMiss(200)
        SoundFx.Sfx.REEF_PEARL -> reefPearl()
        SoundFx.Sfx.REEF_CLAM -> reefClam()
        SoundFx.Sfx.REEF_ZAP -> reefZap(195)
        SoundFx.Sfx.TAEKWONDO_PADDLE -> snare(155)
        SoundFx.Sfx.TAEKWONDO_BOARD_CRACK -> tkdBoardCrack(240)
        SoundFx.Sfx.TAEKWONDO_BLOCK -> snare(140)
        SoundFx.Sfx.TAEKWONDO_DRUM -> chirp(110.0, 58.0, 320)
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

    private fun reefPearl(): ShortArray =
        sequence(783.99 to 50, 1174.66 to 90)

    private fun reefClam(): ShortArray =
        sequence(523.25 to 50, 783.99 to 50, 1046.50 to 50, 1567.98 to 90)

    private fun reefZap(ms: Int): ShortArray {
        val length = SAMPLE_RATE * ms / 1000
        var phase = 0.0
        return ShortArray(length) { index ->
            val t = index.toDouble() / length
            val freq = 340.0 * exp(-4.5 * t) + 110.0 + 35.0 * sin(2 * PI * 38.0 * t)
            phase += 2 * PI * freq / SAMPLE_RATE
            val env = minOf(1.0, t * 50.0) * (1.0 - t) * exp(-2.0 * t)
            (sin(phase) * env * AMPLITUDE).toInt().toShort()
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

    private fun kayakPaddle(ms: Int): ShortArray {
        val length = SAMPLE_RATE * ms / 1000
        var phase = 0.0
        var seed = 0x2B97C4F1L
        return ShortArray(length) { index ->
            val t = index.toDouble() / length
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val spray = (((seed ushr 33).toInt() % 2001) - 1000) / 1000.0
            phase += 2 * PI * (280.0 - 110.0 * t) / SAMPLE_RATE
            val env = minOf(1.0, t * 45.0) * (1.0 - t) * exp(-2.5 * t)
            ((0.64 * spray + 0.36 * sin(phase)) * env * AMPLITUDE).toInt().toShort()
        }
    }

    private fun kayakRing(): ShortArray =
        sequence(698.46 to 55, 880.0 to 55, 1174.66 to 95)

    private fun kayakBoulder(ms: Int): ShortArray {
        val length = SAMPLE_RATE * ms / 1000
        var phase = 0.0
        var seed = 0x91D3A72BL
        return ShortArray(length) { index ->
            val t = index.toDouble() / length
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val knock = (((seed ushr 33).toInt() % 2001) - 1000) / 1000.0
            phase += 2 * PI * (125.0 * exp(-6.0 * t) + 48.0) / SAMPLE_RATE
            val thump = sin(phase) * exp(-3.8 * t)
            val env = minOf(1.0, t * 55.0) * (1.0 - t)
            ((0.65 * thump + 0.35 * knock * exp(-4.2 * t)) * env * AMPLITUDE).toInt().toShort()
        }
    }

    private fun skiCarve(ms: Int): ShortArray {
        val length = SAMPLE_RATE * ms / 1000
        var phase = 0.0
        var seed = 0x52C9A4E1L
        return ShortArray(length) { index ->
            val t = index.toDouble() / length
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val snow = (((seed ushr 33).toInt() % 2001) - 1000) / 1000.0
            phase += 2 * PI * (480.0 + 420.0 * t) / SAMPLE_RATE
            val env = minOf(1.0, t * 40.0) * (1.0 - t)
            ((0.62 * snow * exp(-2.4 * t) + 0.38 * sin(phase)) * env * AMPLITUDE).toInt().toShort()
        }
    }

    private fun skiBigAir(): ShortArray =
        sequence(587.33 to 55, 783.99 to 55, 1046.50 to 95)

    private fun skiWipeout(ms: Int): ShortArray {
        val length = SAMPLE_RATE * ms / 1000
        var phase = 0.0
        var seed = 0x41F09C7BL
        return ShortArray(length) { index ->
            val t = index.toDouble() / length
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val slush = (((seed ushr 33).toInt() % 2001) - 1000) / 1000.0
            phase += 2 * PI * (145.0 * exp(-5.8 * t) + 46.0) / SAMPLE_RATE
            val thud = sin(phase) * exp(-3.6 * t)
            val env = minOf(1.0, t * 50.0) * (1.0 - t)
            ((0.62 * thud + 0.38 * slush * exp(-3.5 * t)) * env * AMPLITUDE).toInt().toShort()
        }
    }

    private fun gliderRing(): ShortArray =
        sequence(659.25 to 60, 880.0 to 60, 1174.66 to 95)

    private fun gliderFlap(ms: Int): ShortArray {
        val length = SAMPLE_RATE * ms / 1000
        var phase = 0.0
        var seed = 0x3A81F4D9L
        return ShortArray(length) { index ->
            val t = index.toDouble() / length
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val air = (((seed ushr 33).toInt() % 2001) - 1000) / 1000.0
            phase += 2 * PI * (240.0 + 360.0 * t) / SAMPLE_RATE
            val env = minOf(1.0, t * 28.0) * (1.0 - t) * exp(-2.2 * t)
            ((0.68 * air + 0.32 * sin(phase)) * env * AMPLITUDE).toInt().toShort()
        }
    }

    private fun gliderThunder(ms: Int): ShortArray {
        val length = SAMPLE_RATE * ms / 1000
        var phase = 0.0
        var seed = 0x71D4B82EL
        return ShortArray(length) { index ->
            val t = index.toDouble() / length
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val crackle = (((seed ushr 33).toInt() % 2001) - 1000) / 1000.0
            phase += 2 * PI * (135.0 * exp(-5.0 * t) + 52.0) / SAMPLE_RATE
            val rumble = sin(phase) * exp(-3.5 * t)
            val env = minOf(1.0, t * 55.0) * (1.0 - t)
            ((0.60 * rumble + 0.40 * crackle * exp(-4.8 * t)) * env * AMPLITUDE).toInt().toShort()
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

    private fun dinoStomp(ms: Int): ShortArray {
        val length = SAMPLE_RATE * ms / 1000
        var phase = 0.0
        var seed = 0x6D4A1F2BL
        return ShortArray(length) { index ->
            val t = index.toDouble() / length
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val crunch = (((seed ushr 33).toInt() % 2001) - 1000) / 1000.0
            phase += 2 * PI * (165.0 * exp(-7.2 * t) + 48.0) / SAMPLE_RATE
            val thud = sin(phase) * exp(-4.5 * t)
            val dust = crunch * exp(-10.5 * t)
            val env = minOf(1.0, t * 75.0) * (1.0 - t)
            ((0.76 * thud + 0.24 * dust) * env * AMPLITUDE).toInt().toShort()
        }
    }

    private fun ufoSmash(ms: Int): ShortArray {
        val length = SAMPLE_RATE * ms / 1000
        var phase = 0.0
        var seed = 0x91E37B2DL
        return ShortArray(length) { index ->
            val t = index.toDouble() / length
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val spark = (((seed ushr 33).toInt() % 2001) - 1000) / 1000.0
            val freq = 1480.0 * exp(-4.5 * t) + 210.0
            phase += 2 * PI * freq / SAMPLE_RATE
            val env = minOf(1.0, t * 65.0) * (1.0 - t) * exp(-2.2 * t)
            ((0.68 * sin(phase) + 0.32 * spark * exp(-6.0 * t)) * env * AMPLITUDE).toInt().toShort()
        }
    }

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
