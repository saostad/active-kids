package com.activekids

import android.app.Application
import android.content.Context
import com.activekids.audio.SoundFx
import com.activekids.core.NoticeCenter
import com.activekids.game.DisplayFont
import com.activekids.game.GameEngine
import com.activekids.game.MenuPreviewAssets
import com.activekids.game.GameProgressRepository
import com.activekids.settings.SettingsRepository

class ActiveKidsApp : Application() {
    internal val menuPreviews by lazy { MenuPreviewAssets(this) }
    lateinit var notices: NoticeCenter
        private set
    lateinit var settings: SettingsRepository
        private set
    lateinit var progress: GameProgressRepository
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
        sound = SoundFx(this, notices)
        engine = GameEngine(settings, sound, notices, progress, this)
    }
}

val Context.app: ActiveKidsApp get() = applicationContext as ActiveKidsApp
