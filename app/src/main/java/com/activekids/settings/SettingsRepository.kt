package com.activekids.settings

import android.content.Context
import android.content.SharedPreferences
import com.activekids.core.NoticeCenter
import com.activekids.i18n.AppLanguage
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Stores [AppSettings] in SharedPreferences. Bad stored values fall back to defaults, with a visible notice. */
class SettingsRepository(context: Context, private val notices: NoticeCenter) {
    private val prefs: SharedPreferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings

    /** Applies [transform] and saves. Returns a user-facing error message instead of saving when invalid. */
    fun update(transform: (AppSettings) -> AppSettings): String? {
        val old = _settings.value
        val updated = transform(old)
        val next = if (old.camera != updated.camera) updated.copy(closestFeetPercent = 0f) else updated
        next.validationErrors().firstOrNull()?.let { return it }
        if (!save(next)) return tr("Could not save settings. Try again.", "ذخیره تنظیمات ممکن نشد. دوباره تلاش کنید.")
        AppLocale.set(next.language)
        _settings.value = next
        return null
    }

    fun resetToDefaults(): String? = update { AppSettings(language = _settings.value.language) }

    private fun load(): AppSettings {
        val rawLimbMode = if (prefs.contains(KEY_LIMB_INPUT_MODE)) {
            readEnum(KEY_LIMB_INPUT_MODE, AppSettings().limbInputMode)
        } else {
            if (readBool(KEY_USE_FEET, true)) LimbInputMode.HANDS_FEET_BUTT else LimbInputMode.HANDS_ONLY
        }
        val buttModePromoted = prefs.getBoolean(KEY_BUTT_MODE_PROMOTED, false)
        val loadedLimbMode = if (!buttModePromoted && rawLimbMode == LimbInputMode.HANDS_AND_FEET) {
            prefs.edit()
                .putString(KEY_LIMB_INPUT_MODE, LimbInputMode.HANDS_FEET_BUTT.name)
                .putBoolean(KEY_BUTT_MODE_PROMOTED, true)
                .apply()
            LimbInputMode.HANDS_FEET_BUTT
        } else {
            rawLimbMode
        }
        val difficulties = buildMap {
            for (g in GoalSetting.entries) {
                val key = "$KEY_DIFFICULTY_PREFIX${g.name}"
                if (prefs.contains(key)) {
                    put(g.name, readEnum(key, GameDifficulty.MEDIUM))
                }
            }
        }
        val initialLanguage = AppLanguage.atStartup(
            saved = if (prefs.contains(KEY_LANGUAGE)) readEnum(KEY_LANGUAGE, AppLanguage.DEFAULT) else null,
            choiceIsCurrent = prefs.getBoolean(KEY_PERSIAN_DEFAULT_APPLIED, false),
        )
        prefs.edit().putString(KEY_LANGUAGE, initialLanguage.name).putBoolean(KEY_PERSIAN_DEFAULT_APPLIED, true).apply()
        AppLocale.set(initialLanguage)
        val soundtrack = readEnum(KEY_SOUNDTRACK, Soundtrack.APP)
        var s = AppSettings(
            language = initialLanguage,
            soundtrack = soundtrack,
            camera = readEnum(KEY_CAMERA, AppSettings().camera),
            resolution = readEnum(KEY_RESOLUTION, AppSettings().resolution),
            poseBackend = readEnum(KEY_POSE_BACKEND, AppSettings().poseBackend),
            model = readEnum(KEY_MODEL, AppSettings().model),
            processor = readEnum(KEY_PROCESSOR, AppSettings().processor),
            taekwondoBelt = readEnum(KEY_TAEKWONDO_BELT, AppSettings().taekwondoBelt),
            pianoSong = readEnum(KEY_PIANO_SONG, PianoSong.opening(soundtrack.language(initialLanguage))),
            pianoSpeedLevel = readEnum(KEY_PIANO_SPEED_LEVEL, AppSettings().pianoSpeedLevel),
            showCameraPicture = readBool(KEY_CAMERA_PICTURE, AppSettings().showCameraPicture),
            showSkeleton = readBool(KEY_SKELETON, AppSettings().showSkeleton),
            prioritizeSmallerBodies = readBool(KEY_PRIORITIZE_SMALLER_BODIES, AppSettings().prioritizeSmallerBodies),
            showPlayerDividerLines = readBool(KEY_SHOW_PLAYER_DIVIDER_LINES, AppSettings().showPlayerDividerLines),
            showDepthZoneGuides = readBool(KEY_SHOW_DEPTH_ZONE_GUIDES, AppSettings().showDepthZoneGuides),
            pauseWhenTooClose = readBool(KEY_PAUSE_WHEN_TOO_CLOSE, AppSettings().pauseWhenTooClose),
            phoneRestsOnTv = readBool(KEY_PHONE_RESTS_ON_TV, AppSettings().phoneRestsOnTv),
            fastDisplay = readBool(KEY_FAST_DISPLAY, AppSettings().fastDisplay),
            pauseWhenPlayerLeaves = readBool(KEY_PAUSE_WHEN_PLAYER_LEAVES, AppSettings().pauseWhenPlayerLeaves),
            mirrorView = readBool(KEY_MIRROR, AppSettings().mirrorView),
            limbInputMode = loadedLimbMode,
            gameDifficulties = difficulties,
            preferHdmiAudio = readBool(KEY_HDMI_AUDIO, AppSettings().preferHdmiAudio),
            soundOn = readBool(KEY_SOUND, AppSettings().soundOn),
            musicOn = readBool(KEY_MUSIC, AppSettings().musicOn),
            voiceCoachOn = readBool(KEY_VOICE_COACH, AppSettings().voiceCoachOn),
            exitGestureEnabled = readBool(KEY_EXIT_GESTURE_ENABLED, AppSettings().exitGestureEnabled),
            mechanics = GameMechanics().let { defaults ->
                defaults.copy(
                    runnerAutoSpring = readBool("runnerAutoSpring", defaults.runnerAutoSpring),
                    racerLanguage = readEnum(KEY_RACER_LANGUAGE, defaults.racerLanguage),
                )
            },
            zombieManualReload = readBool("zombieManualReload", AppSettings().zombieManualReload),
            zombieTrackingTimeoutEnabled = readBool("zombieTrackingTimeoutEnabled", AppSettings().zombieTrackingTimeoutEnabled),
            playFullRound = readBool(KEY_PLAY_FULL_ROUND, AppSettings().playFullRound),
        )
        for (spec in SettingSpecs.all) {
            val stored = if (spec == SettingSpecs.heartRecoverySeconds && !prefs.contains(spec.key)) {
                // Keep the longest saved protection window when combining the old game settings.
                LEGACY_HEART_RECOVERY_KEYS.mapNotNull { readNumber(spec, it) }.maxOrNull()
            } else {
                readNumber(spec, spec.key)
            }
            // Promote the original three-racer default once. A later choice of three stays three.
            if (spec == SettingSpecs.runnerRaceSize && stored == 3f && !prefs.contains(KEY_LARGE_RACE)) continue
            // Upgrade the previous starting pack once. Retain off and smaller custom packs.
            if (spec == SettingSpecs.runnerOpeningThrows && stored == 6f && !prefs.contains(KEY_START_PACK)) continue
            if (spec == SettingSpecs.closestDepthPercent && stored == 20f && !prefs.contains(KEY_FRONT_LINE)) continue
            if (stored != null) s = spec.write(s, stored)
        }
        // Seed new arm settings from the former shared reach on existing installs.
        if (!prefs.contains(SettingSpecs.menuLeftReach.key)) {
            s = s.copy(menuLeftReachPercent = s.menuReachPercent)
        }
        if (!prefs.contains(SettingSpecs.menuRightReach.key)) {
            s = s.copy(menuRightReachPercent = s.menuReachPercent)
        }
        return s
    }

    private fun readNumber(spec: NumberSpec, key: String): Float? {
        if (!prefs.contains(key)) return null
        val stored = try {
            prefs.getFloat(key, Float.NaN)
        } catch (e: ClassCastException) {
            Float.NaN
        }
        val problem = spec.validate(stored) ?: return stored
        notices.fallback(
            key = "settings-$key",
            userMessage = if (key == spec.key) {
                val default = AppLocale.digits(spec.format(spec.read(AppSettings())))
                tr(
                    "Saved setting “${spec.label}” was invalid, so the default ($default${spec.unit}) is used.",
                    "تنظیم ذخیره‌شده «${spec.label}» نامعتبر بود؛ مقدار پیش‌فرض ($default${spec.unit}) استفاده شد.",
                )
            } else {
                tr(
                    "An older “${spec.label}” value was invalid and was skipped.",
                    "یک مقدار قدیمی برای «${spec.label}» نامعتبر بود و نادیده گرفته شد.",
                )
            },
            area = "settings",
            attempted = "load $key",
            reason = problem,
            fallback = if (key == spec.key) "default" else "skip invalid legacy value",
        )
        return null
    }

    private fun save(s: AppSettings): Boolean {
        val editor = prefs.edit().putBoolean(KEY_LARGE_RACE, true).putBoolean(KEY_FRONT_LINE, true).putBoolean(KEY_START_PACK, true)
            .putString(KEY_LANGUAGE, s.language.name)
            .putString(KEY_CAMERA, s.camera.name)
            .putString(KEY_RESOLUTION, s.resolution.name)
            .putString(KEY_POSE_BACKEND, s.poseBackend.name)
            .putString(KEY_MODEL, s.model.name)
            .putString(KEY_PROCESSOR, s.processor.name)
            .putString(KEY_TAEKWONDO_BELT, s.taekwondoBelt.name)
            .putString(KEY_PIANO_SONG, s.pianoSong.name)
            .putString(KEY_PIANO_SPEED_LEVEL, s.pianoSpeedLevel.name)
            .putBoolean(KEY_CAMERA_PICTURE, s.showCameraPicture)
            .putBoolean(KEY_SKELETON, s.showSkeleton)
            .putBoolean(KEY_PRIORITIZE_SMALLER_BODIES, s.prioritizeSmallerBodies)
            .putBoolean(KEY_SHOW_PLAYER_DIVIDER_LINES, s.showPlayerDividerLines)
            .putBoolean(KEY_SHOW_DEPTH_ZONE_GUIDES, s.showDepthZoneGuides)
            .putBoolean(KEY_PHONE_RESTS_ON_TV, s.phoneRestsOnTv)
            .putBoolean(KEY_FAST_DISPLAY, s.fastDisplay)
            .putBoolean(KEY_PAUSE_WHEN_TOO_CLOSE, s.pauseWhenTooClose)
            .putBoolean(KEY_PAUSE_WHEN_PLAYER_LEAVES, s.pauseWhenPlayerLeaves)
            .putBoolean(KEY_MIRROR, s.mirrorView)
            .putBoolean(KEY_USE_FEET, s.useFeet)
            .putString(KEY_LIMB_INPUT_MODE, s.limbInputMode.name)
            .putBoolean(KEY_BUTT_MODE_PROMOTED, true)
            .putBoolean(KEY_HDMI_AUDIO, s.preferHdmiAudio)
            .putBoolean(KEY_SOUND, s.soundOn)
            .putBoolean(KEY_MUSIC, s.musicOn)
            .putString(KEY_SOUNDTRACK, s.soundtrack.name)
            .putString(KEY_RACER_LANGUAGE, s.mechanics.racerLanguage.name)
            .putBoolean(KEY_VOICE_COACH, s.voiceCoachOn)
            .putBoolean(KEY_EXIT_GESTURE_ENABLED, s.exitGestureEnabled)
            .putBoolean("runnerAutoSpring", s.mechanics.runnerAutoSpring)
            .putBoolean("zombieManualReload", s.zombieManualReload)
            .putBoolean("zombieTrackingTimeoutEnabled", s.zombieTrackingTimeoutEnabled)
            .putBoolean(KEY_PLAY_FULL_ROUND, s.playFullRound)
        for (g in GoalSetting.entries) {
            editor.putString("$KEY_DIFFICULTY_PREFIX${g.name}", s.difficultyFor(g.name).name)
        }
        SettingSpecs.all.forEach { editor.putFloat(it.key, it.read(s)) }
        val ok = editor.commit()
        if (!ok) {
            notices.error("settings-save", tr("Could not save settings.", "ذخیره تنظیمات ممکن نشد."), "settings", "SharedPreferences commit returned false")
        } else {
            notices.clear("settings-save")
        }
        return ok
    }

    private inline fun <reified E : Enum<E>> readEnum(key: String, default: E): E {
        val raw = try {
            prefs.getString(key, null)
        } catch (e: ClassCastException) {
            "<wrong type>"
        } ?: return default
        return enumValues<E>().firstOrNull { it.name == raw } ?: default.also {
            notices.fallback(
                key = "settings-$key",
                userMessage = tr(
                    "A saved setting ($key) was not recognized, so the default is used.",
                    "یک تنظیم ذخیره‌شده ($key) قابل شناسایی نبود؛ مقدار پیش‌فرض استفاده شد.",
                ),
                area = "settings",
                attempted = "load $key",
                reason = "unknown value \"$raw\"",
                fallback = default.name,
            )
        }
    }

    private fun readBool(key: String, default: Boolean): Boolean = try {
        prefs.getBoolean(key, default)
    } catch (e: ClassCastException) {
        notices.fallback(
            "settings-$key",
            tr(
                "A saved setting ($key) was unreadable, so the default is used.",
                "یک تنظیم ذخیره‌شده ($key) خوانا نبود؛ مقدار پیش‌فرض استفاده شد.",
            ),
            "settings", "load $key", "wrong type", default.toString(),
        )
        default
    }

    private companion object {
        val LEGACY_HEART_RECOVERY_KEYS = listOf(
            "runnerHeartProtectionSeconds", "fruitHeartProtectionSeconds", "zombieProtectionSeconds", "duckProtectionSeconds",
        )
        const val PREFS = "active_kids_settings"
        const val KEY_LARGE_RACE = "trailLargeRace"
        const val KEY_START_PACK = "sectionThrowsV1"
        const val KEY_FRONT_LINE = "frontLineV2"
        const val KEY_LANGUAGE = "language"
        const val KEY_PERSIAN_DEFAULT_APPLIED = "persianDefaultApplied"
        const val KEY_CAMERA = "camera"
        const val KEY_RESOLUTION = "resolution"
        const val KEY_POSE_BACKEND = "poseBackend"
        const val KEY_MODEL = "model"
        const val KEY_PROCESSOR = "processor"
        const val KEY_TAEKWONDO_BELT = "taekwondoBelt"
        const val KEY_PIANO_SONG = "pianoSong"
        const val KEY_PIANO_SPEED_LEVEL = "pianoSpeedLevel"
        const val KEY_CAMERA_PICTURE = "showCameraPicture"
        const val KEY_SKELETON = "showSkeleton"
        const val KEY_PRIORITIZE_SMALLER_BODIES = "prioritizeSmallerBodies"
        const val KEY_SHOW_PLAYER_DIVIDER_LINES = "showPlayerDividerLines"
        const val KEY_SHOW_DEPTH_ZONE_GUIDES = "showDepthZoneGuides"
        const val KEY_PAUSE_WHEN_TOO_CLOSE = "pauseWhenTooClose"
        const val KEY_PHONE_RESTS_ON_TV = "phoneRestsOnTv"
        const val KEY_FAST_DISPLAY = "fastDisplay"
        const val KEY_PAUSE_WHEN_PLAYER_LEAVES = "pauseWhenPlayerLeaves"
        const val KEY_MIRROR = "mirrorView"
        const val KEY_USE_FEET = "useFeet"
        const val KEY_LIMB_INPUT_MODE = "limbInputMode"
        const val KEY_BUTT_MODE_PROMOTED = "buttModePromoted"
        const val KEY_DIFFICULTY_PREFIX = "difficulty_"
        const val KEY_HDMI_AUDIO = "preferHdmiAudio"
        const val KEY_SOUND = "soundOn"
        const val KEY_MUSIC = "musicOn"
        const val KEY_SOUNDTRACK = "soundtrack"
        const val KEY_RACER_LANGUAGE = "racerLanguage"
        const val KEY_VOICE_COACH = "voiceCoachOn"
        const val KEY_EXIT_GESTURE_ENABLED = "exitGestureEnabled"
        const val KEY_PLAY_FULL_ROUND = "playFullRound"
    }
}
