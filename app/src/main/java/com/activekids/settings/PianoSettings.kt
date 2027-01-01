package com.activekids.settings

import com.activekids.i18n.AppLanguage
import com.activekids.i18n.tr

/**
 * Speed tiers for Magic Piano (inspired by Magic Tiles / Magic Level 9 difficulty levels).
 * Controls how fast tiles scroll down the 4 lanes, note tempo/density, hold tiles, and double chords.
 */
enum class PianoSpeedLevel(
    val level: Int,
    private val enLabel: String,
    private val faLabel: String,
    private val enShortLabel: String,
    private val faShortLabel: String,
    val stars: Int,
    val speedMultiplier: Float,
    val audioSpeed: Float,
    val fallSeconds: Float,
    val hitWindowScale: Float,
    val accentColor: Int,
    val allowHoldTiles: Boolean,
    val allowDoubleTiles: Boolean,
) {
    EASY(
        level = 1,
        enLabel = "Lv 1 · Easy",
        faLabel = "سطح ۱ · آسان",
        enShortLabel = "Easy",
        faShortLabel = "آسان",
        stars = 1,
        speedMultiplier = 0.62f,
        audioSpeed = 1.00f,
        fallSeconds = 3.20f,
        hitWindowScale = 1.55f,
        accentColor = 0xFF4ADE80.toInt(),
        allowHoldTiles = false,
        allowDoubleTiles = false,
    ),
    NORMAL(
        level = 2,
        enLabel = "Lv 2 · Normal",
        faLabel = "سطح ۲ · عادی",
        enShortLabel = "Normal",
        faShortLabel = "عادی",
        stars = 2,
        speedMultiplier = 0.88f,
        audioSpeed = 1.00f,
        fallSeconds = 2.45f,
        hitWindowScale = 1.25f,
        accentColor = 0xFF38BDF8.toInt(),
        allowHoldTiles = true,
        allowDoubleTiles = false,
    ),
    HARD(
        level = 3,
        enLabel = "Lv 3 · Hard",
        faLabel = "سطح ۳ · سخت",
        enShortLabel = "Hard",
        faShortLabel = "سخت",
        stars = 3,
        speedMultiplier = 1.15f,
        audioSpeed = 1.00f,
        fallSeconds = 1.85f,
        hitWindowScale = 1.00f,
        accentColor = 0xFFF59E0B.toInt(),
        allowHoldTiles = true,
        allowDoubleTiles = true,
    ),
    EXPERT(
        level = 4,
        enLabel = "Lv 4 · Expert",
        faLabel = "سطح ۴ · حرفه‌ای",
        enShortLabel = "Expert",
        faShortLabel = "حرفه‌ای",
        stars = 4,
        speedMultiplier = 1.45f,
        audioSpeed = 1.05f,
        fallSeconds = 1.40f,
        hitWindowScale = 0.88f,
        accentColor = 0xFFF43F5E.toInt(),
        allowHoldTiles = true,
        allowDoubleTiles = true,
    ),
    MASTER(
        level = 5,
        enLabel = "Lv 5 · Master",
        faLabel = "سطح ۵ · استاد",
        enShortLabel = "Master",
        faShortLabel = "استاد",
        stars = 5,
        speedMultiplier = 1.75f,
        audioSpeed = 1.12f,
        fallSeconds = 1.10f,
        hitWindowScale = 0.78f,
        accentColor = 0xFFA855F7.toInt(),
        allowHoldTiles = true,
        allowDoubleTiles = true,
    );

    val label: String get() = tr(enLabel, faLabel)
    val shortLabel: String get() = tr(enShortLabel, faShortLabel)

    fun offset(delta: Int): PianoSpeedLevel = entries[(ordinal + delta).mod(entries.size)]
}

/** Playable song catalog for Magic Piano. Each song carries its own melody/audio track, BPM, and visual theme. */
enum class PianoSong(
    val title: String,
    private val enArtist: String,
    private val faArtist: String,
    val baseBpm: Int,
    val recommendedSpeed: PianoSpeedLevel,
    val accentColor: Int,
    val secondaryColor: Int,
    val audioAssetPath: String? = null,
) {
    RAIN_FA(
        title = "بارون روی کلیدها",
        enArtist = "Active Kids · Persian",
        faArtist = "بچه‌های فعال · فارسی",
        baseBpm = 109,
        recommendedSpeed = PianoSpeedLevel.NORMAL,
        accentColor = 0xFF52E8FF.toInt(),
        secondaryColor = 0xFFFFDE76.toInt(),
        audioAssetPath = "magic_piano/music_kids_magic_piano_fa.ogg",
    ),
    RAIN_EN(
        title = "Raindrop Keys",
        enArtist = "Active Kids · English",
        faArtist = "بچه‌های فعال · انگلیسی",
        baseBpm = 106,
        recommendedSpeed = PianoSpeedLevel.NORMAL,
        accentColor = 0xFF52E8FF.toInt(),
        secondaryColor = 0xFFFFDE76.toInt(),
        audioAssetPath = "magic_piano/music_kids_magic_piano_en.ogg",
    ),
    GANGNAM_STYLE(
        title = "Gangnam Style",
        enArtist = "PSY",
        faArtist = "سای (PSY)",
        baseBpm = 132,
        recommendedSpeed = PianoSpeedLevel.NORMAL,
        accentColor = 0xFF00E5FF.toInt(),
        secondaryColor = 0xFFFFD60A.toInt(),
        audioAssetPath = "magic_piano/gangnam_style.mp3",
    ),
    ICONIC(
        title = "ICONIC",
        enArtist = "LE SSERAFIM · ILLIT · KATSEYE",
        faArtist = "LE SSERAFIM · ILLIT · KATSEYE",
        baseBpm = 107,
        recommendedSpeed = PianoSpeedLevel.NORMAL,
        accentColor = 0xFFC084FC.toInt(),
        secondaryColor = 0xFF38BDF8.toInt(),
        audioAssetPath = "magic_piano/iconic_hybe.mp3",
    ),
    NO_BATIDAO(
        title = "No Batidão",
        enArtist = "PHONKEX",
        faArtist = "PHONKEX",
        baseBpm = 130,
        recommendedSpeed = PianoSpeedLevel.NORMAL,
        accentColor = 0xFFFF2E63.toInt(),
        secondaryColor = 0xFF22D3EE.toInt(),
        audioAssetPath = "magic_piano/no_batidao.mp3",
    ),
    TWINKLE_STAR(
        title = "Twinkle Star",
        enArtist = "Classic Lullaby",
        faArtist = "لالایی کلاسیک",
        baseBpm = 94,
        recommendedSpeed = PianoSpeedLevel.EASY,
        accentColor = 0xFFFF6B9D.toInt(),
        secondaryColor = 0xFFFFB8D0.toInt(),
    ),
    ODE_TO_JOY(
        title = "Ode to Joy",
        enArtist = "Beethoven",
        faArtist = "بتهوون",
        baseBpm = 104,
        recommendedSpeed = PianoSpeedLevel.EASY,
        accentColor = 0xFF38BDF8.toInt(),
        secondaryColor = 0xFF7DD3FC.toInt(),
    ),
    FUR_ELISE(
        title = "Für Elise",
        enArtist = "Beethoven",
        faArtist = "بتهوون",
        baseBpm = 110,
        recommendedSpeed = PianoSpeedLevel.NORMAL,
        accentColor = 0xFFC084FC.toInt(),
        secondaryColor = 0xFFF472B6.toInt(),
    ),
    JINGLE_BELLS(
        title = "Jingle Bells",
        enArtist = "Holiday Hit",
        faArtist = "آهنگ شاد زمستانی",
        baseBpm = 118,
        recommendedSpeed = PianoSpeedLevel.NORMAL,
        accentColor = 0xFF60A5FA.toInt(),
        secondaryColor = 0xFFFDE047.toInt(),
    ),
    CANON_IN_D(
        title = "Canon in D",
        enArtist = "Pachelbel",
        faArtist = "پاخلبِل",
        baseBpm = 112,
        recommendedSpeed = PianoSpeedLevel.HARD,
        accentColor = 0xFFFB7185.toInt(),
        secondaryColor = 0xFFFDBA74.toInt(),
    ),
    TURKISH_MARCH(
        title = "Turkish March",
        enArtist = "Mozart",
        faArtist = "موتزارت",
        baseBpm = 128,
        recommendedSpeed = PianoSpeedLevel.EXPERT,
        accentColor = 0xFFE879F9.toInt(),
        secondaryColor = 0xFF22D3EE.toInt(),
    ),
    HUNGARIAN_DANCE(
        title = "Hungarian Dance",
        enArtist = "Brahms",
        faArtist = "برامس",
        baseBpm = 132,
        recommendedSpeed = PianoSpeedLevel.EXPERT,
        accentColor = 0xFFF59E0B.toInt(),
        secondaryColor = 0xFFFB7185.toInt(),
    ),
    MOUNTAIN_KING(
        title = "Mountain King",
        enArtist = "Grieg",
        faArtist = "گریگ",
        baseBpm = 122,
        recommendedSpeed = PianoSpeedLevel.MASTER,
        accentColor = 0xFF818CF8.toInt(),
        secondaryColor = 0xFF34D399.toInt(),
    ),
    STARLIGHT(
        title = "Starlight Steps",
        enArtist = "Active Kids · Instrumental",
        faArtist = "بچه‌های فعال · بی‌کلام",
        baseBpm = 120,
        recommendedSpeed = PianoSpeedLevel.NORMAL,
        accentColor = 0xFFAE7AFF.toInt(),
        secondaryColor = 0xFFFFD363.toInt(),
        audioAssetPath = "magic_piano/music_kids_magic_piano_suite1.ogg",
    );

    companion object {
        fun opening(language: AppLanguage?): PianoSong = when (language) {
            AppLanguage.PERSIAN -> RAIN_FA
            AppLanguage.ENGLISH -> RAIN_EN
            null -> NO_BATIDAO
        }
    }

    val artist: String get() = tr(enArtist, faArtist)

    fun offset(delta: Int): PianoSong = entries[(ordinal + delta).mod(entries.size)]
}
