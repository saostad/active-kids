package com.activekids.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Handler
import android.os.HandlerThread
import com.activekids.core.NoticeCenter
import com.activekids.i18n.tr

/**
 * Plays the songs behind a game. Opening the next song waits up to 330 ms for Android's media service, which
 * froze the picture whenever a song ended, so the player and everything about it belong to a thread of their own.
 * The main thread calls the functions, some with every picture: they return at once and pass on only what is new.
 */
internal class BackgroundMusic(
    private val app: Context,
    private val attributes: AudioAttributes,
    private val output: GameAudioOutput,
    private val notices: NoticeCenter,
) {
    private val thread = HandlerThread("GameMusic").apply { start() }
    private val work = Handler(thread.looper)

    /** Whether music may be heard now. A song that ends while it may not must not start the next one. */
    @Volatile private var allowed = false
    @Volatile private var volume = 0f
    private var asked: List<SoundFx.Music> = emptyList()

    // From here on only the music thread.
    private val jukebox = MusicJukebox()
    private var player: MediaPlayer? = null
    private var running = false
    private var failed = false

    fun setPlaylist(playlist: List<SoundFx.Music>) {
        if (playlist == asked) return
        asked = playlist
        allowed = false
        work.post {
            if (jukebox.setPlaylist(playlist)) {
                dispose()
                failed = false
            }
        }
    }

    fun play() {
        if (allowed) return
        allowed = true
        work.post(::start)
    }

    fun pause() {
        if (!allowed) return
        allowed = false
        work.post {
            if (running) withPlayer(MediaPlayer::pause)
            running = false
        }
    }

    fun setVolume(level: Float) {
        if (level == volume) return
        volume = level
        work.post { withPlayer { it.setVolume(volume, volume) } }
    }

    /** Lets music try again after an error. */
    fun forgetError() {
        work.post {
            failed = false
            start()
        }
    }

    fun close() {
        allowed = false
        work.post(::dispose)
        thread.quitSafely()
    }

    private fun start() {
        val theme = jukebox.currentTrack ?: return
        if (running || failed || !allowed) return
        try {
            val current = player ?: checkNotNull(MediaPlayer.create(app, theme.resource, attributes, AudioManager.AUDIO_SESSION_ID_GENERATE)) {
                "Could not open background track"
            }.also(::prepare)
            current.setVolume(volume, volume)
            current.start()
            running = true
            notices.clear(ERROR)
        } catch (e: RuntimeException) {
            fail("Could not start ${theme.name}", e)
        }
    }

    /** The player reports back on the thread that made it. */
    private fun prepare(created: MediaPlayer) {
        player = created
        output.attach(created)
        created.isLooping = jukebox.activePlaylist.size <= 1
        created.setOnCompletionListener { source ->
            if (source !== player) return@setOnCompletionListener
            if (jukebox.onTrackCompleted(runCatching { source.duration }.getOrDefault(0))) {
                dispose()
                start()
            } else if (running && allowed) {
                withPlayer {
                    it.seekTo(0)
                    it.start()
                }
            }
        }
        created.setOnErrorListener { source, what, extra ->
            if (source === player) fail("Android playback error $what/$extra")
            true
        }
    }

    private fun dispose() {
        val old = player
        player = null
        running = false
        old?.let(output::release)
    }

    private fun withPlayer(action: (MediaPlayer) -> Unit) {
        val current = player ?: return
        try {
            action(current)
        } catch (e: RuntimeException) {
            fail("Could not update background playback", e)
        }
    }

    private fun fail(detail: String, error: RuntimeException? = null) {
        dispose()
        failed = true
        notices.error(ERROR, tr("Background music stopped. Start another round to retry.", "موسیقی پس‌زمینه متوقف شد. برای تلاش مجدد دور جدیدی شروع کنید."), "audio", detail, error)
    }

    private companion object {
        const val ERROR = "background-music"
    }
}
