package com.activekids

import android.app.Application
import android.content.Context
import com.activekids.audio.SoundFx
import com.activekids.audio.YouTubeSongImporter
import com.activekids.core.NoticeCenter
import com.activekids.game.DisplayFont
import com.activekids.game.GameEngine
import com.activekids.game.MenuPreviewAssets
import com.activekids.game.GameProgressRepository
import com.activekids.settings.CustomPianoSongRepository
import com.activekids.settings.PlayStatsRepository
import com.activekids.settings.SettingsRepository

class ActiveKidsApp : Application() {
    internal val menuPreviews by lazy { MenuPreviewAssets(this) }
    lateinit var notices: NoticeCenter
        private set
    lateinit var settings: SettingsRepository
        private set
    lateinit var progress: GameProgressRepository
        private set
    lateinit var playStats: PlayStatsRepository
        private set
    lateinit var customPianoSongs: CustomPianoSongRepository
        private set
    lateinit var youtubeImporter: YouTubeSongImporter
        private set
    lateinit var sound: SoundFx
        private set
    lateinit var engine: GameEngine
        private set

    override fun onCreate() {
        super.onCreate()
        notices = NoticeCenter()
        DisplayFont.load(this)
        settings = SettingsRepository(this, notices)
        progress = GameProgressRepository(this)
        playStats = PlayStatsRepository(this)
        customPianoSongs = CustomPianoSongRepository(this)
        youtubeImporter = YouTubeSongImporter(customPianoSongs)
        sound = SoundFx(this, notices)
        engine = GameEngine(settings, sound, notices, progress, this, customPianoSongs, youtubeImporter, playStats)
    }
}

val Context.app: ActiveKidsApp get() = applicationContext as ActiveKidsApp
