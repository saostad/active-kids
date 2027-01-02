package com.activekids.settings

import com.activekids.i18n.AppLanguage
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import java.util.Locale
import kotlin.math.roundToInt

enum class RacerLanguage(private val en: String, private val fa: String, private vararg val cycle: AppLanguage) {
    APP("App language", "زبان برنامه"),
    ENGLISH("English", "انگلیسی", AppLanguage.ENGLISH),
    PERSIAN("Persian", "فارسی", AppLanguage.PERSIAN),
    MIXED("2 English, 1 Persian", "۲ انگلیسی، ۱ فارسی", AppLanguage.ENGLISH, AppLanguage.ENGLISH, AppLanguage.PERSIAN);

    val label get() = tr(en, fa)
    fun language(app: AppLanguage, spoken: Int) = if (this == APP) app else cycle[spoken.mod(cycle.size)]
}

enum class Soundtrack(private val en: String, private val fa: String) {
    APP("App language", "زبان برنامه"),
    PERSIAN("Persian", "فارسی"),
    ENGLISH("English", "انگلیسی"),
    CLASSIC("Classic", "قبلی");

    val label get() = tr(en, fa)

    fun language(app: AppLanguage): AppLanguage? = when (this) {
        APP -> app
        PERSIAN -> AppLanguage.PERSIAN
        ENGLISH -> AppLanguage.ENGLISH
        CLASSIC -> null
    }
}

enum class CameraChoice(private val enLabel: String, private val faLabel: String) {
    REAR_WIDEST("Rear, widest (ultrawide)", "پشت، فوق‌عریض (اولتراواید)"),
    REAR("Rear, main", "پشت، اصلی"),
    FRONT("Front", "جلو");

    val label: String get() = tr(enLabel, faLabel)
}

enum class AnalysisResolution(private val enLabel: String, private val faLabel: String, val width: Int, val height: Int) {
    SD("640×480 (faster)", "۶۴۰×۴۸۰ (سریع‌تر)", 640, 480),
    HD("1280×720 (sharper on TV)", "۱۲۸۰×۷۲۰ (واضح‌تر روی تلویزیون)", 1280, 720);

    val label: String get() = tr(enLabel, faLabel)
}

enum class PoseBackend(private val enLabel: String, private val faLabel: String) {
    MEDIAPIPE("MediaPipe BlazePose (33-pt)", "MediaPipe BlazePose (۳۳ نقطه)"),
    YOLO26_LITERT("YOLO26-Pose LiteRT (Multi-player NPU)", "YOLO26-Pose LiteRT (چندنفره NPU)");

    val label: String get() = tr(enLabel, faLabel)
}

enum class PoseModel(private val enLabel: String, private val faLabel: String, val assetName: String) {
    LITE("Lite (fastest)", "سبک (سریع‌ترین)", "pose_landmarker_lite.task"),
    FULL("Full (more accurate)", "کامل (دقیق‌تر)", "pose_landmarker_full.task"),
    HEAVY("Heavy (highest accuracy)", "سنگین (بیشترین دقت)", "pose_landmarker_heavy.task");

    val label: String get() = tr(enLabel, faLabel)
}

enum class Processor(private val enLabel: String, private val faLabel: String) {
    NPU("NPU (Tensor / AI)", "NPU (تنسور / هوش مصنوعی)"),
    GPU("GPU", "GPU (پردازنده گرافیکی)"),
    CPU("CPU", "CPU (پردازنده مرکزی)");

    val label: String get() = tr(enLabel, faLabel)
}

enum class TaekwondoBelt(
    private val enLabel: String,
    private val faLabel: String,
    private val enShortLabel: String,
    private val faShortLabel: String,
    val accentColor: Int,
) {
    ALL_BELTS("All Belts (Full Dojo)", "همه کمربندها (دوجو کامل)", "All Belts", "همه", 0xFFF59E0B.toInt()),
    WHITE_BELT("White Belt — Basics", "کمربند سفید — پایه‌ها", "White", "سفید", 0xFFE2E8F0.toInt()),
    YELLOW_BELT("Yellow Belt — Core Kicks", "کمربند زرد — ضربات اصلی", "Yellow", "زرد", 0xFFFACC15.toInt()),
    BLUE_BELT("Blue Belt — Power Kicks", "کمربند آبی — ضربات قدرتی", "Blue", "آبی", 0xFF38BDF8.toInt());

    val label: String get() = tr(enLabel, faLabel)
    val shortLabel: String get() = tr(enShortLabel, faShortLabel)
}

enum class GameDifficulty(
    private val enLabel: String,
    private val faLabel: String,
    private val enShortLabel: String,
    private val faShortLabel: String,
    val accentColor: Int,
    val goalMultiplier: Float,
) {
    EASY("Easy", "آسان", "Easy", "آسان", 0xFF4ADE80.toInt(), 0.75f),
    MEDIUM("Medium", "متوسط", "Medium", "متوسط", 0xFF38BDF8.toInt(), 1.0f),
    HARD("Hard", "سخت", "Hard", "سخت", 0xFFFB7185.toInt(), 1.35f);

    val label: String get() = tr(enLabel, faLabel)
    val shortLabel: String get() = tr(enShortLabel, faShortLabel)

    fun offset(delta: Int): GameDifficulty = entries[(ordinal + delta).mod(entries.size)]
}

enum class LimbInputMode(
    private val enLabel: String,
    private val faLabel: String,
    private val enShortLabel: String,
    private val faShortLabel: String,
) {
    HANDS_FEET_BUTT("Hands, Feet & Butt", "دست، پا و نشیمنگاه", "All", "همه"),
    HANDS_AND_FEET("Hands & Feet", "دست و پا", "H + F", "دست+پا"),
    HANDS_ONLY("Hands Only", "فقط دست", "Hands", "دست"),
    FEET_ONLY("Feet Only", "فقط پا", "Feet", "پا"),
    BUTT_ONLY("Butt Only!", "فقط نشیمنگاه!", "Butt Only", "نشیمنگاه");

    val label: String get() = tr(enLabel, faLabel)
    val shortLabel: String get() = tr(enShortLabel, faShortLabel)

    val usesHands: Boolean get() = this == HANDS_FEET_BUTT || this == HANDS_AND_FEET || this == HANDS_ONLY
    val usesFeet: Boolean get() = this == HANDS_FEET_BUTT || this == HANDS_AND_FEET || this == FEET_ONLY
    val usesButt: Boolean get() = this == HANDS_FEET_BUTT || this == BUTT_ONLY
}

internal const val DEFAULT_BUBBLE_MOTION_PERCENT = 35
internal const val DEFAULT_BUBBLE_FRIEND_PERCENT = 50

data class PearlSettings(
    val roundSeconds: Int = 45,
    val moves: Int = 3,
    val passMs: Int = 800,
    val lookMs: Int = 1550,
    val coverMs: Int = 480,
    val choiceMs: Int = 5200,
    val holdMs: Int = 420,
    val answerMs: Int = 1450,
    val reach: Int = 64,
    val rise: Int = 62,
)

data class DawnSettings(
    val neutral: Int = 32,
    val effectMs: Int = 1250,
    val reach: Int = 110,
    val close: Int = 38,
    val open: Int = 85,
    val response: Int = 110,
    val spacing: Float = 3.0f,
    val approach: Float = 4.5f,
    val assist: Int = 120,
    val speed: Int = 1850,
    val mines: Int = 3,
    val seals: Int = 2,
    val drift: Int = 90,
    val intro: Int = 2,
)

/** Group related play options to keep AppSettings.copy below the JVM argument limit. */
data class GameMechanics(
    val zoneSetbackPercent: Int = 0,
    val runnerChatSeconds: Int = 5,
    val runnerLookEvery: Int = 3,
    val runnerJumpCheerPercent: Int = 25,
    val runnerReactionPercent: Int = 80,
    val runnerReactionEvery: Int = 2,
    val zombieKickBufferMs: Int = 300,
    val zombieStrideSeconds: Float = 1.15f,
    val zombieFallSeconds: Float = 0.48f,
    val racerLanguage: RacerLanguage = RacerLanguage.APP,
    val runnerPassMarginMs: Int = 30,
    val dawn: DawnSettings = DawnSettings(),
    val pearl: PearlSettings = PearlSettings(),
    val pianoEchoNotes: Int = 3,
    val segaStrikeSensitivityPercent: Int = 125,
    val segaSelectLeanPercent: Int = 11,
    val segaUppercutRisePercent: Int = 45,
    val segaUppercutFrames: Int = 6,
    val segaPunchReachPercent: Int = 48,
    val segaPunchBandPercent: Int = 34,
    val segaPunchTravelPercent: Int = 22,
    val segaKickLiftPercent: Int = 28,
    val segaKickConfirmMs: Int = 15,
    val segaStrikeWindowMs: Int = 200,
    val segaStrikeGapMs: Int = 120,
    val segaStrikeFrames: Int = 5,
    val segaStrikeLightMs: Int = 350,
    val runnerEffectsPercent: Int = 100,
    val runnerMusicBoostPercent: Int = 15,
    val runnerAutoSpring: Boolean = true,
    val runnerGlassPercent: Int = 75,
    val runnerLanes: Int = 5,
    val runnerObstaclePercent: Int = 45,
    val runnerDuelSeconds: Float = 3f,
    val runnerShotSpeedKmh: Int = 90,
    val runnerProjectilePercent: Int = 85,
    val runnerDodgePercent: Int = 60,
    val runnerBridgeLines: Int = 720,
    val runnerBridgeDetail: Int = 9,
    val runnerBoxSeconds: Float = 3f,
    val runnerFootLiftPercent: Int = 6,
    val runnerTakeoffWindowMs: Int = 150,
    val runnerLandingMs: Int = 90,
    val runnerBombRadius: Float = 4.5f,
    val runnerDraftSeconds: Float = 1f,
    val runnerDraftGap: Float = .55f,
    val runnerEffectLifeMs: Int = 500,
    val fruitChainReach: Int = 300,
    val fruitChainLinks: Int = 2,
)

/** Every tunable that changes how the app behaves. Defaults live here; the Settings screen edits them. */
data class AppSettings(
    val language: AppLanguage = AppLanguage.DEFAULT,
    val soundtrack: Soundtrack = Soundtrack.APP,
    val camera: CameraChoice = CameraChoice.REAR_WIDEST,
    val resolution: AnalysisResolution = AnalysisResolution.HD,
    val cameraFps: Int = 60,
    val cameraDarkIso: Int = 1600,
    val poseBackend: PoseBackend = PoseBackend.MEDIAPIPE,
    val model: PoseModel = PoseModel.FULL,
    val processor: Processor = Processor.GPU,
    val maxPlayers: Int = 3,
    val detectionDepthPercent: Int = 65,
    val closestDepthPercent: Int = 40,
    val closestFeetPercent: Float = 0f,
    val maxBodyHeightPercent: Int = 45,
    val proximityDelayMs: Int = 250,
    val proximityConfirmFrames: Int = 2,
    val playerJoinZonePercent: Int = 60,
    val pauseWhenTooClose: Boolean = true,
    val pauseWhenPlayerLeaves: Boolean = true,
    val prioritizeSmallerBodies: Boolean = true,
    val showPlayerDividerLines: Boolean = true,
    val showDepthZoneGuides: Boolean = true,
    val detectionConfidence: Float = 0.5f,
    val trackingConfidence: Float = 0.5f,
    val motionResponse: Float = 85f,
    val motionLeadMs: Int = 80,
    val jumpTakeoffSpeed: Float = 2f,
    val landmarkVisibility: Float = 0.5f,
    val playerLockPercent: Int = 75,
    val playerSignalGapSeconds: Float = 0.35f,
    val playerLossToleranceSeconds: Float = 2f,
    val roundSeconds: Int = 120,
    val playFullRound: Boolean = true,
    val minimumWinSeconds: Int = 45,
    val countdownSeconds: Int = 3,
    val bubblesPerSecond: Float = 1.2f,
    val bubbleSizePercent: Float = 9f,
    val handRadiusPercent: Float = 5f,
    val bubbleRiseSeconds: Float = 6f,
    val bubbleMotionPercent: Int = DEFAULT_BUBBLE_MOTION_PERCENT,
    val bubbleFriendPercent: Int = DEFAULT_BUBBLE_FRIEND_PERCENT,
    val poseTolerancePercent: Float = 30f,
    val taekwondoBelt: TaekwondoBelt = TaekwondoBelt.ALL_BELTS,
    val pianoWindowMs: Int = 190,
    val pianoScreenLeadMs: Int = 150,
    val pianoTvLeadMs: Int = 150,
    val pianoSong: PianoSong = PianoSong.opening(soundtrack.language(language)),
    val pianoSpeedLevel: PianoSpeedLevel = PianoSpeedLevel.NORMAL,
    val taekwondoRepsPerMove: Int = 4,
    val taekwondoDemoSeconds: Int = 5,
    val taekwondoHoldSeconds: Float = 3.5f,
    val taekwondoPracticeSeconds: Float = 30f,
    val runnerSizePercent: Int = 90,
    val runnerStylePercent: Int = 100,
    val runnerRaceSize: Int = 12,
    val runnerComboSeconds: Float = 5f,
    val runnerPerfectMs: Int = 120,
    val runnerBurstSeconds: Float = 1.5f,
    val runnerGhostOpacity: Int = 60,
    val runnerComputerSkill: Int = 90,
    val runnerComputerPacePercent: Int = 94,
    val runnerZoneMinutes: Int = 12,
    val runnerStrideSeconds: Float = 0.40f,
    val runnerApproachSeconds: Float = 3f,
    val runnerSpacingSeconds: Float = 1.8f,
    val runnerCrossTrackExtraSeconds: Float = 0.8f,
    val runnerObstacleCueSeconds: Float = 2f,
    val runnerStepPercent: Float = 55f,
    val runnerSteerLeadMs: Int = 120,
    val runnerSpeedKmh: Int = 110,
    val runnerSpeedGainPercent: Int = 60,
    val runnerSpecialSeconds: Int = 7,
    val runnerBranchSeconds: Int = 9,
    val runnerNearMissMs: Int = 550,
    val runnerTurboCharge: Int = 80,
    val runnerViewSeconds: Int = 10,
    val runnerThrowEverySeconds: Int = 9,
    val runnerOpeningThrows: Int = 12,
    val runnerKickPercent: Float = 35f,
    val runnerHandDelaySeconds: Float = 1.5f,
    val runnerHandHeightPercent: Float = 32f,
    val runnerThrowSeconds: Float = 2.4f,
    val runnerKnockSeconds: Float = 1.2f,
    val runnerStumbleSeconds: Float = .9f,
    val runnerGravity: Float = 16f,
    val runnerKnockSafeSeconds: Float = 3f,
    val runnerShakePercent: Int = 100,
    val runnerImpactVolumePercent: Int = 70,
    val trailDetailLines: Int = 1080,
    val maxPictureFps: Int = 120,
    val tvPreviewFps: Int = 15,
    /** While a TV shows the game the phone draws no round of its own and goes black when nobody touches it. */
    val phoneRestsOnTv: Boolean = true,
    val phoneRestSeconds: Int = 20,
    val fastDisplay: Boolean = true,
    val runnerHeartIntervalSeconds: Int = 22,
    val runnerJumpPercent: Float = 25f,
    val runnerDuckPercent: Float = 16f,
    val runnerJumpSeconds: Float = 0.6f,
    val segaStepPercent: Float = 45f,
    val segaCenterPercent: Float = 55f,
    val segaCenterReturnPercent: Float = 75f,
    val segaWalkPercent: Float = 55f,
    val segaJumpLeanPercent: Float = 20f,
    val segaJumpNudgePercent: Float = 15f,
    val segaJumpRisePercent: Float = 8f,
    val segaJumpFootPercent: Float = 4f,
    val segaJumpWindowMs: Int = 140,
    val segaSitDepthPercent: Float = 50f,
    val segaSpinDashDelayMs: Int = 200,
    val horseFenceCueSeconds: Float = 2.6f,
    val coasterDuckPercent: Int = 25,
    val horseFootLiftPercent: Float = 10f,
    val horseFootConfirmSeconds: Float = 0.4f,
    val horseFootVisibility: Float = 0.2f,
    val danceSeconds: Float = 4f,
    val danceMovePercent: Int = 60,
    val danceAudioLeadMs: Int = 120,
    val freezeSeconds: Float = 2.5f,
    val freezeReactionSeconds: Float = 0.75f,
    val freezeTolerancePercent: Float = 40f,
    val safariBendPercent: Int = 30,
    val safariStepSeconds: Float = 0.2f,
    val safariPhotoSeconds: Float = 1f,
    val safariPoseTolerancePercent: Float = 38f,
    val volleyAirTimeSeconds: Float = 3.4f,
    val volleyTopMarginPercent: Float = 3f,
    val volleyReturnsPerGoalPoint: Int = 3,
    val lavaRiseMs: Int = 260,
    val fruitSwipeDistance: Float = 18f,
    val fruitFlightSpeedPercent: Float = 100f,
    val fruitImpactPercent: Int = 50,
    val freezeTrackingGraceSeconds: Float = 0.35f,
    val jetSpeedKmh: Float = 870f,
    val jetSpacingMeters: Float = 500f,
    val jetBoostPercent: Float = 40f,
    val jetBoostSeconds: Float = 4f,
    val jetLeanPercent: Float = 40f,
    val jetCameraSmoothingMs: Float = 50f,
    val jetSizePercent: Float = 75f,
    val jetRollSeconds: Float = 1f,
    val jetActionWindowMs: Float = 1100f,
    val jetRelayCostPercent: Float = 25f,
    val jetStepAssistPercent: Float = 55f,
    val jetAttitudeMs: Float = 80f,
    val jetSteerSpeed: Float = 4.5f,
    val jetObstaclePercent: Float = 40f,
    val jetArmReachPercent: Float = 65f,
    val jetSkimPercent: Float = 65f,
    val jetRechargeSeconds: Float = 1.5f,
    val jetBoardingSeconds: Float = 3.6f,
    val penguinLeanPercent: Float = 30f,
    val penguinTravelSeconds: Float = 2.8f,
    val penguinSteerSpeed: Float = 1.5f,
    val penguinNeutralPercent: Float = 3f,
    val penguinBoostPercent: Float = 35f,
    val penguinBoostSeconds: Float = 3.5f,
    val meteorTravelSeconds: Float = 2.5f,
    val meteorSpacingSeconds: Float = 1.25f,
    val meteorRadiusPercent: Float = 7f,
    val meteorGuardPercent: Float = 60f,
    val zombieApproachSeconds: Float = 7f,
    val zombieIntervalSeconds: Float = 3.6f,
    val zombieFinalSpeed: Float = 1.4f,
    val zombiePulseSeconds: Float = 0.32f,
    val zombieAimLockPercent: Float = 10f,
    val zombieTrackingGrace: Float = 0.45f,
    val zombieStaggerSeconds: Float = 0.6f,
    val zombieManualReload: Boolean = false,
    val zombieTrackingTimeoutEnabled: Boolean = false,
    val zombieKickLiftPercent: Float = 22f,
    val zombieHipShiftPercent: Float = 30f,
    val zombieKickConfirmSeconds: Float = 0.08f,
    val zombieKickWindowSeconds: Float = 1.2f,
    val zombieKicksToDefeat: Int = 2,
    val zombieKickRecoilSeconds: Float = 0.25f,
    val zombieReserve: Int = 8,
    val zombieReloadSeconds: Float = 1.15f,
    val zombieReloadLiftPercent: Float = 10f,
    val zombieWaveSize: Int = 6,
    val zombieMarketPracticeSeconds: Int = 0,
    val zombieBreakSeconds: Float = 4f,
    val zombieCrateShells: Int = 7,
    val zombieWarningSeconds: Float = 0.85f,
    val zombieHoldoutSeconds: Int = 12,
    val zombieWalkSpeed: Float = 2.4f,
    val zombieShake: Float = 15f,
    val zombieBonusEveryBreaks: Int = 1,
    val zombieShieldHits: Int = 2,
    val duckShotsPerPass: Int = 3,
    val duckChainInterval: Int = 3,
    val duckTrafficInterval: Int = 3,
    val duckMaxBirds: Int = 3,
    val duckFinalSpeed: Float = 1.6f,
    val duckImpactShake: Float = 16f,
    val duckImpactScale: Float = 3f,
    val duckRollTurns: Float = 1f,
    val duckBalloonInterval: Int = 4,
    val duckFlightSeconds: Float = 4.5f,
    val duckHoldSeconds: Float = 0.45f,
    val duckKickPercent: Float = 20f,
    val duckBumpPercent: Float = 22f,
    val duckMiddlePercent: Float = 28f,
    val duckCenterPercent: Float = 38f,
    val goalRates: Map<String, Int> = emptyMap(),
    val mistakeLimit: Int = 8,
    val heartRecoverySeconds: Int = 3,
    val helperHintRepeats: Int = 3,
    val hazardPracticeSeconds: Int = 30,
    val playerReturnSeconds: Int = 8,
    val menuHoldSeconds: Float = 0.8f,
    val menuReachPercent: Float = 45f,
    val menuLeftReachPercent: Float = menuReachPercent,
    val menuRightReachPercent: Float = menuReachPercent,
    val menuCenterWidthPercent: Float = 40f,
    val menuGridNeutralSeconds: Float = 0.22f,
    val menuGridHoldSeconds: Float = 1.2f,
    val menuGridColumnPercent: Float = 38f,
    val menuGridRowPercent: Float = 28f,
    val menuGridAimTolerancePercent: Float = 10f,
    val menuGridScrollReachPercent: Float = 74f,
    val menuGridScrollHoldSeconds: Float = 0.75f,
    val menuGridScrollCooldownSeconds: Float = 0.45f,
    val exitPoseTolerancePercent: Float = 12f,
    val menuRaiseGraceSeconds: Float = 0.65f,
    val menuTrackingGraceSeconds: Float = 0.45f,
    val cameraBrightnessPercent: Int = 45,
    val showCameraPicture: Boolean = true,
    val showSkeleton: Boolean = true,
    val skeletonOpacityPercent: Int = 45,
    val sceneryOpacityPercent: Int = 65,
    val mirrorView: Boolean = true,
    val limbInputMode: LimbInputMode = LimbInputMode.HANDS_FEET_BUTT,
    val gameDifficulties: Map<String, GameDifficulty> = emptyMap(),
    val preferHdmiAudio: Boolean = true,
    val soundOn: Boolean = true,
    val musicOn: Boolean = true,
    val voiceCoachOn: Boolean = true,
    val musicVolumePercent: Float = 45f,
    val effectsVolumePercent: Float = 90f,
    val voiceVolumePercent: Float = 95f,
    val exitGestureEnabled: Boolean = true,
    val exitHoldSeconds: Float = 2.5f,
    val idleAutoCloseMinutes: Int = 10,
    val mechanics: GameMechanics = GameMechanics(),
) {
    val playerLossToleranceMs: Long get() = (playerLossToleranceSeconds * 1000).toLong()
    val heartRecoveryMs: Long get() = heartRecoverySeconds * 1000L

    val useFeet: Boolean get() = limbInputMode.usesFeet

    // At a fixed field of view apparent size varies inversely with camera distance.
    // Scale the original bounds together, including the minimum space between them.
    private val distanceScale get() = 1f + mechanics.zoneSetbackPercent / 100f
    private val baseTorsoMinimum get() = (100 - detectionDepthPercent).coerceAtLeast(0) * .34f / 100f
    val maxPlayerBodyHeight get() = maxBodyHeightPercent / 100f / distanceScale

    /** Minimum apparent torso height (fraction of frame height) required to track a person; 0 means unlimited depth. */
    val minPlayerTorsoHeight: Float
        get() = baseTorsoMinimum / distanceScale

    /** Maximum apparent torso height before warning a player that they are too close to the camera; +Inf when Off (0). */
    val maxPlayerTorsoHeight: Float
        get() = if (closestDepthPercent <= 0) {
            Float.POSITIVE_INFINITY
        } else {
            val raw = 0.43f - (closestDepthPercent / 100f) * 0.45f
            maxOf(raw, baseTorsoMinimum + 0.06f) / distanceScale
        }

    fun difficultyFor(gameName: String): GameDifficulty = gameDifficulties[gameName] ?: GameDifficulty.MEDIUM

    fun withDifficulty(gameName: String, difficulty: GameDifficulty): AppSettings =
        copy(gameDifficulties = gameDifficulties + (gameName to difficulty))

    fun withAllDifficulties(difficulty: GameDifficulty): AppSettings =
        copy(gameDifficulties = GoalSetting.entries.associate { it.name to difficulty })
}

/** Describes one numeric setting: its label, allowed range and how to read/write it. */
class NumberSpec(
    val key: String,
    private val enLabel: String,
    private val enHelp: String,
    val min: Float,
    val max: Float,
    val step: Float,
    private val enUnit: String = "",
    val decimals: Int = 0,
    private val enZeroLabel: String? = null,
    private val faLabel: String = enLabel,
    private val faHelp: String = enHelp,
    val read: (AppSettings) -> Float,
    val write: (AppSettings, Float) -> AppSettings,
) {
    val label: String get() = tr(enLabel, faLabel)
    val help: String get() = tr(enHelp, faHelp)
    val unit: String get() = if (AppLocale.isPersian) translateUnit(enUnit) else enUnit
    val zeroLabel: String? get() = enZeroLabel?.let { if (AppLocale.isPersian && it == "Off") "خاموش" else it }

    /** Number of in-between stops for a Material slider. */
    val sliderSteps: Int get() = ((max - min) / step).roundToInt() - 1

    fun validate(value: Float): String? = when {
        value.isNaN() || value.isInfinite() ->
            tr("$label must be a number", "$label باید یک عدد باشد")
        value < min - EPSILON || value > max + EPSILON ->
            tr(
                "$label must be between ${format(min)} and ${format(max)}$unit",
                "$label باید بین ${AppLocale.digits(format(min))} تا ${AppLocale.digits(format(max))}$unit باشد",
            )
        else -> null
    }

    fun snap(value: Float): Float = (min + ((value - min) / step).roundToInt() * step).coerceIn(min, max)

    fun format(value: Float): String = if (decimals == 0) value.roundToInt().toString() else String.format(Locale.US, "%.${decimals}f", value)

    fun display(value: Float): String {
        val zl = zeroLabel
        return if (zl != null && value <= EPSILON) zl else AppLocale.digits(format(value)) + unit
    }

    private companion object {
        const val EPSILON = 1e-4f

        fun translateUnit(en: String): String = when (en) {
            " %" -> " ٪"
            " s" -> " ثانیه"
            " ms" -> " میلی‌ثانیه"
            " min" -> " دقیقه"
            " px" -> " پیکسل"
            " /min" -> " در دقیقه"
            " km/h" -> " کیلومتر/ساعت"
            " m" -> " متر"
            " fps" -> " فریم/ث"
            " m/s" -> " متر/ث"
            " lanes/s" -> " لاین/ث"
            " breaks" -> " استراحت"
            " hits" -> " ضربه"
            " flights" -> " پرواز"
            " turns" -> " چرخش"
            " targets" -> " هدف"
            else -> en
        }
    }
}

data class SettingSectionSpec(
    val id: String,
    private val enTitle: String,
    private val faTitle: String,
    val specs: List<NumberSpec>,
) {
    val title: String get() = tr(enTitle, faTitle)
}

object SettingSpecs {
    val maxPlayers = NumberSpec(
        "maxPlayers",
        "Players at once",
        "How many people the camera tracks.",
        1f, 4f, 1f,
        faLabel = "تعداد بازیکنان هم‌زمان",
        faHelp = "حداکثر تعداد افرادی که دوربین به‌صورت هم‌زمان ردیابی می‌کند.",
        read = { it.maxPlayers.toFloat() }, write = { s, v -> s.copy(maxPlayers = v.roundToInt()) },
    )
    val zoneSetback = NumberSpec(
        "zoneSetbackPercent", "Move play area back",
        "Moves both camera distance limits farther by this percentage. A marked floor line stays fixed.",
        0f, 30f, 1f, enUnit = " %",
        faLabel = "عقب بردن محدودهٔ بازی",
        faHelp = "حد نزدیک و دور به همین درصد عقب می‌روند. خطی که روی زمین ثبت کرده‌اید ثابت می‌ماند.",
        read = { it.mechanics.zoneSetbackPercent.toFloat() },
        write = { s, v -> s.copy(mechanics = s.mechanics.copy(zoneSetbackPercent = v.roundToInt())) },
    )
    val detectionDepthPercent = NumberSpec(
        "detectionDepthPercent",
        "Detection depth range",
        "How far from the camera people are detected (the back line). Lower this to ignore people in the background (like the kitchen); 100% detects at any distance.",
        15f, 100f, 5f, enUnit = " %",
        faLabel = "محدوده عمق تشخیص",
        faHelp = "حداکثر فاصله تشخیص افراد از دوربین (خط عقب). با کاهش آن، افراد در پس‌زمینه (مثل آشپزخانه) نادیده گرفته می‌شوند؛ ۱۰۰٪ همه فاصله‌ها را تشخیص می‌دهد.",
        read = { it.detectionDepthPercent.toFloat() },
        write = { s, v -> s.copy(detectionDepthPercent = v.roundToInt()) },
    )
    val closestDepthPercent = NumberSpec(
        "closestDepthPercent",
        "Closest distance limit",
        "Larger values pause play farther from the camera. This estimates body size, not distance in metres. Off disables both limits.",
        0f, 50f, 5f, enUnit = " %", enZeroLabel = "Off",
        faLabel = "حداقل فاصله از تلویزیون",
        faHelp = "عدد بالاتر یعنی توقف در فاصلهٔ دورتر. این تخمین از روی اندازهٔ بدن است. خاموش هر دو محدودیت را غیرفعال می‌کند.",
        read = { it.closestDepthPercent.toFloat() },
        write = { s, v -> s.copy(closestDepthPercent = v.roundToInt()) },
    )
    val playerJoinZonePercent = NumberSpec(
        "playerJoinZonePercent",
        "New-player zone",
        "Width of the middle of the camera view where new players are picked up. People sitting at the sides are ignored until they step in. 100 % uses the whole view.",
        30f, 100f, 5f, enUnit = " %",
        faLabel = "ناحیه ورود بازیکن جدید",
        faHelp = "پهنای بخش میانی تصویر دوربین برای پذیرش بازیکنان جدید. افرادی که در کناره‌ها نشسته‌اند تا وارد نشوند نادیده گرفته می‌شوند. ۱۰۰٪ کل کادر را پوشش می‌دهد.",
        read = { it.playerJoinZonePercent.toFloat() },
        write = { s, v -> s.copy(playerJoinZonePercent = v.roundToInt()) },
    )
    val detectionConfidence = NumberSpec(
        "detectionConfidence",
        "Detection confidence",
        "Higher means fewer false people, but harder to detect.",
        0.1f, 0.9f, 0.05f, decimals = 2,
        faLabel = "اطمینان تشخیص فرد",
        faHelp = "مقدار بالاتر تشخیص اشتباه را کم می‌کند، اما تشخیص افراد را سخت‌تر می‌کند.",
        read = { it.detectionConfidence }, write = { s, v -> s.copy(detectionConfidence = v) },
    )
    val trackingConfidence = NumberSpec(
        "trackingConfidence",
        "Tracking confidence",
        "How sure tracking must be before re-detecting a person.",
        0.1f, 0.9f, 0.05f, decimals = 2,
        faLabel = "اطمینان ردیابی",
        faHelp = "میزان اطمینان لازم برای حفظ ردیابی پیش از تشخیص مجدد فرد.",
        read = { it.trackingConfidence }, write = { s, v -> s.copy(trackingConfidence = v) },
    )
    val motionResponse = NumberSpec(
        "motionResponse",
        "Motion response",
        "Higher values follow fast movements sooner. Lower values steady jittery tracking.",
        0f, 120f, 1f,
        faLabel = "سرعت واکنش به حرکت",
        faHelp = "مقدار بیشتر حرکت سریع را زودتر دنبال می‌کند. مقدار کمتر لرزش را کاهش می‌دهد.",
        read = { it.motionResponse }, write = { s, v -> s.copy(motionResponse = v) },
    )
    val cameraFps = NumberSpec(
        "cameraFps",
        "Camera frame rate",
        "Higher registers jumps and sits sooner. Lower it if the phone gets hot.",
        30f, 60f, 30f, enUnit = " fps",
        faLabel = "سرعت تصویر دوربین",
        faHelp = "مقدار بیشتر پرش و نشستن را زودتر ثبت می‌کند. اگر گوشی داغ می‌شود آن را کم کنید.",
        read = { it.cameraFps.toFloat() }, write = { s, v -> s.copy(cameraFps = v.roundToInt()) },
    )
    val cameraDarkIso = NumberSpec(
        "cameraDarkIso",
        "Dark room limit",
        "When the camera needs more light gain (ISO) than this, it slows down for a clearer picture. Lower it if tracking struggles in the evening.",
        200f, 6400f, 200f, enUnit = " ISO",
        faLabel = "حد تاریکی اتاق",
        faHelp = "اگر دوربین به حساسیت نوری (ISO) بیشتری نیاز داشته باشد، برای تصویر واضح‌تر کندتر می‌شود. اگر ردیابی در شب ضعیف است آن را کم کنید.",
        read = { it.cameraDarkIso.toFloat() }, write = { s, v -> s.copy(cameraDarkIso = v.roundToInt()) },
    )
    val motionLead = NumberSpec(
        "motionLeadMs",
        "Movement look-ahead",
        "Reacts to where a jump or sit is heading, to make up for camera delay. Lower it if moves register before they happen.",
        0f, 160f, 10f, enUnit = " ms",
        faLabel = "پیش‌بینی حرکت",
        faHelp = "به مسیر پرش یا نشستن زودتر واکنش می‌دهد تا تأخیر دوربین جبران شود. اگر حرکت‌ها زودتر از موعد ثبت می‌شوند، آن را کم کنید.",
        read = { it.motionLeadMs.toFloat() }, write = { s, v -> s.copy(motionLeadMs = v.roundToInt()) },
    )
    val jumpTakeoffSpeed = NumberSpec(
        "jumpTakeoffSpeed",
        "Jump push-off speed",
        "How fast the body must rise to count as a jump before the feet leave the floor, in torso heights per second. Raise it if standing up triggers jumps.",
        1.2f, 4f, 0.1f, decimals = 1,
        faLabel = "سرعت شروع پرش",
        faHelp = "سرعت بالا رفتن بدن (قد بالاتنه در ثانیه) برای ثبت پرش پیش از جدا شدن پاها از زمین. اگر بلند شدن پرش حساب می‌شود، آن را بیشتر کنید.",
        read = { it.jumpTakeoffSpeed }, write = { s, v -> s.copy(jumpTakeoffSpeed = v) },
    )
    val landmarkVisibility = NumberSpec(
        "landmarkVisibility",
        "Body-point visibility",
        "Hide hands/joints the model is less sure about than this.",
        0.1f, 0.9f, 0.05f, decimals = 2,
        faLabel = "وضوح نقاط بدن",
        faHelp = "مفاصل و دست‌هایی را که اطمینان مدل از آن‌ها کمتر از این مقدار باشد پنهان می‌کند.",
        read = { it.landmarkVisibility }, write = { s, v -> s.copy(landmarkVisibility = v) },
    )
    val roundSeconds = NumberSpec(
        "roundSeconds",
        "Round time limit",
        "How much playing time a round can last.",
        15f, 300f, 15f, enUnit = " s",
        faLabel = "مدت زمان هر دور",
        faHelp = "حداکثر زمان بازی در هر دور.",
        read = { it.roundSeconds.toFloat() }, write = { s, v -> s.copy(roundSeconds = v.roundToInt()) },
    )
    val countdownSeconds = NumberSpec(
        "countdownSeconds",
        "Countdown",
        "3-2-1 before the game starts.",
        0f, 10f, 1f, enUnit = " s",
        faLabel = "شمارش معکوس",
        faHelp = "شمارش ۳-۲-۱ پیش از شروع بازی.",
        read = { it.countdownSeconds.toFloat() }, write = { s, v -> s.copy(countdownSeconds = v.roundToInt()) },
    )
    val heartRecoverySeconds = NumberSpec(
        "heartRecoverySeconds",
        "Heart recovery time",
        "How long a player or team is protected after losing a heart.",
        2f, 8f, 1f, enUnit = " s",
        faLabel = "زمان محافظت پس از از دست دادن قلب",
        faHelp = "مدتی که بازیکن یا تیم پس از از دست دادن یک قلب در برابر ضربه بعدی محافظت می‌شود.",
        read = { it.heartRecoverySeconds.toFloat() },
        write = { s, v -> s.copy(heartRecoverySeconds = v.roundToInt()) },
    )
    val bubblesPerSecond = NumberSpec(
        "bubblesPerSecond",
        "Bubbles per second",
        "How quickly new bubbles appear.",
        0.2f, 5f, 0.1f, decimals = 1,
        faLabel = "حباب در ثانیه",
        faHelp = "سرعت ظاهر شدن حباب‌های جدید.",
        read = { it.bubblesPerSecond }, write = { s, v -> s.copy(bubblesPerSecond = v) },
    )
    val bubbleSizePercent = NumberSpec(
        "bubbleSizePercent",
        "Bubble size",
        "Bubble radius as a share of the screen height.",
        4f, 20f, 1f, enUnit = " %",
        faLabel = "اندازه حباب",
        faHelp = "شعاع حباب به نسبت ارتفاع صفحه.",
        read = { it.bubbleSizePercent }, write = { s, v -> s.copy(bubbleSizePercent = v) },
    )
    val handRadiusPercent = NumberSpec(
        "handRadiusPercent",
        "Hand reach",
        "How close a hand must be to pop (share of screen height). Bigger is easier.",
        2f, 15f, 1f, enUnit = " %",
        faLabel = "شعاع برخورد دست",
        faHelp = "فاصله لازم دست برای ترکاندن حباب (نسبت به ارتفاع صفحه). مقدار بزرگ‌تر آسان‌تر است.",
        read = { it.handRadiusPercent }, write = { s, v -> s.copy(handRadiusPercent = v) },
    )
    val bubbleRiseSeconds = NumberSpec(
        "bubbleRiseSeconds",
        "Bubble float time",
        "Seconds for a bubble to float from bottom to top. Bigger is slower.",
        2f, 15f, 0.5f, enUnit = " s", decimals = 1,
        faLabel = "زمان بالا رفتن حباب",
        faHelp = "تعداد ثانیه برای حرکت حباب از پایین به بالا. عدد بزرگ‌تر حرکت را آرام‌تر می‌کند.",
        read = { it.bubbleRiseSeconds }, write = { s, v -> s.copy(bubbleRiseSeconds = v) },
    )
    val poseTolerancePercent = NumberSpec(
        "poseTolerancePercent",
        "Pose tolerance",
        "How closely your arms and legs need to match the guide. Bigger is more forgiving.",
        15f, 45f, 5f, enUnit = " %",
        faLabel = "محدوده انعطاف حالت بدن",
        faHelp = "میزان دقت لازم برای تطبیق دست و پا با راهنما. مقدار بیشتر بخشنده‌تر است.",
        read = { it.poseTolerancePercent }, write = { s, v -> s.copy(poseTolerancePercent = v) },
    )
    val runnerApproachSeconds = NumberSpec(
        "runnerApproachSeconds",
        "Obstacle travel time",
        "How long obstacles take to reach you. Bigger is slower.",
        2f, 6f, 0.5f, enUnit = " s", decimals = 1,
        faLabel = "زمان رسیدن موانع",
        faHelp = "مدتی که طول می‌کشد موانع به شما برسند. عدد بزرگ‌تر سرعت را کم می‌کند.",
        read = { it.runnerApproachSeconds }, write = { s, v -> s.copy(runnerApproachSeconds = v) },
    )
    val runnerSpacingSeconds = NumberSpec(
        "runnerSpacingSeconds",
        "Obstacle spacing",
        "Time between obstacles.",
        1f, 4f, 0.2f, enUnit = " s", decimals = 1,
        faLabel = "فاصله بین موانع",
        faHelp = "فاصله زمانی بین ظاهر شدن موانع.",
        read = { it.runnerSpacingSeconds }, write = { s, v -> s.copy(runnerSpacingSeconds = v) },
    )
    val runnerStepPercent = NumberSpec(
        "runnerStepPercent",
        "Step distance",
        "How far you move sideways to change lanes, relative to torso height.",
        25f, 100f, 5f, enUnit = " %",
        faLabel = "فاصله گام جانبی",
        faHelp = "میزان حرکت به چپ و راست برای تغییر لاین نسبت به قد بالاتنه.",
        read = { it.runnerStepPercent }, write = { s, v -> s.copy(runnerStepPercent = v) },
    )
    val runnerJumpPercent = NumberSpec(
        "runnerJumpPercent",
        "Jump height",
        "How much your hips must rise to register a jump, relative to torso height.",
        10f, 50f, 5f, enUnit = " %",
        faLabel = "ارتفاع پرش",
        faHelp = "میزان بالا رفتن لگن نسبت به قد بالاتنه برای ثبت پرش.",
        read = { it.runnerJumpPercent }, write = { s, v -> s.copy(runnerJumpPercent = v) },
    )
    val runnerDuckPercent = NumberSpec(
        "runnerDuckPercent",
        "Duck depth",
        "How far your hips must drop to duck, relative to torso height.",
        10f, 40f, 2f, enUnit = " %",
        faLabel = "عمق خم شدن",
        faHelp = "میزان پایین آمدن لگن نسبت به قد بالاتنه برای ثبت خم شدن.",
        read = { it.runnerDuckPercent }, write = { s, v -> s.copy(runnerDuckPercent = v) },
    )
    val runnerJumpSeconds = NumberSpec(
        "runnerJumpSeconds",
        "In-game jump time",
        "How long the runner stays in the air after a hop.",
        0.3f, 1.2f, 0.1f, enUnit = " s", decimals = 1,
        faLabel = "مدت پرش در بازی",
        faHelp = "مدتی که دونده پس از هر پرش در هوا می‌ماند.",
        read = { it.runnerJumpSeconds }, write = { s, v -> s.copy(runnerJumpSeconds = v) },
    )
    val cameraBrightnessPercent = NumberSpec(
        "cameraBrightnessPercent",
        "Camera brightness",
        "How visible the camera picture is behind the game.",
        0f, 100f, 5f, enUnit = " %",
        faLabel = "روشنایی تصویر دوربین",
        faHelp = "میزان وضوح تصویر دوربین در پس‌زمینه بازی.",
        read = { it.cameraBrightnessPercent.toFloat() },
        write = { s, v -> s.copy(cameraBrightnessPercent = v.roundToInt()) },
    )
    val skeletonOpacityPercent = NumberSpec(
        "skeletonOpacityPercent",
        "Skeleton opacity",
        "How visible the player outlines are during a game.",
        15f, 85f, 5f, enUnit = " %",
        faLabel = "شفافیت اسکلت بازیکن",
        faHelp = "میزان نمایان بودن خطوط اسکلت بازیکنان هنگام بازی.",
        read = { it.skeletonOpacityPercent.toFloat() },
        write = { s, v -> s.copy(skeletonOpacityPercent = v.roundToInt()) },
    )

    val playerLossTolerance = NumberSpec(
        "playerLossToleranceSeconds",
        "Player tracking loss tolerance",
        "How long all players can be untracked before auto-pause asks for a raised hand. Increase this if quick movements interrupt play.",
        0.5f, 5f, 0.5f, enUnit = " s", decimals = 1,
        faLabel = "مهلت قطع ردیابی بازیکن",
        faHelp = "مدتی که همه بازیکنان می‌توانند از کادر خارج باشند پیش از آن‌که بازی متوقف شود. اگر حرکات سریع بازی را متوقف می‌کند آن را افزایش دهید.",
        read = { it.playerLossToleranceSeconds }, write = { s, v -> s.copy(playerLossToleranceSeconds = v) },
    )
    val closestFeet = NumberSpec(
        "closestFeetPercent", "Calibrated floor line", "Ankle position recorded at the front of the play area.",
        0f, 100f, .1f, enUnit = " %", decimals = 1, enZeroLabel = "Off",
        faLabel = "خط ثبت‌شده روی زمین", faHelp = "جای مچ پا در تصویر دوربین در مرز جلوی محل بازی.",
        read = { it.closestFeetPercent }, write = { s, v -> s.copy(closestFeetPercent = v) },
    )
    val maxBodyHeight = NumberSpec(
        "maxBodyHeightPercent", "Player height before calibration",
        "Maximum nose-to-ankle height in the camera view until a floor line is set. Lower values require more distance.",
        30f, 75f, 5f, enUnit = " %", faLabel = "اندازهٔ بازیکن پیش از ثبت خط",
        faHelp = "حداکثر قد از بینی تا مچ پا در تصویر، پیش از ثبت خط زمین. عدد کمتر یعنی فاصلهٔ بیشتر.",
        read = { it.maxBodyHeightPercent.toFloat() }, write = { s, v -> s.copy(maxBodyHeightPercent = v.roundToInt()) },
    )
    val proximityDelay = NumberSpec(
        "proximityDelayMs", "Step-back delay", "Time over the front line before play pauses.",
        0f, 550f, 50f, enUnit = " ms", faLabel = "تأخیر توقف", faHelp = "زمان بین رد شدن از خط جلو و توقف بازی.",
        read = { it.proximityDelayMs.toFloat() }, write = { s, v -> s.copy(proximityDelayMs = v.roundToInt()) },
    )
    val proximityConfirmFrames = NumberSpec(
        "proximityConfirmFrames", "Confirm brief warnings",
        "Fresh camera readings before a borderline warning appears. The pause delay stays the same.",
        1f, 5f, 1f, faLabel = "تأیید هشدار مرزی",
        faHelp = "تعداد تصویر تازه برای نمایش هشدار در نزدیکی مرز. زمان توقف بازی تغییر نمی‌کند.",
        read = { it.proximityConfirmFrames.toFloat() },
        write = { s, v -> s.copy(proximityConfirmFrames = v.roundToInt()) },
    )
    val playZone = listOf(zoneSetback, detectionDepthPercent, closestDepthPercent, maxBodyHeight, proximityDelay, proximityConfirmFrames, playerJoinZonePercent)
    val playerLock = NumberSpec(
        "playerLockPercent",
        "Player lock strength",
        "Higher values are more cautious when two people overlap. Each player keeps their seat for the round.",
        50f, 100f, 5f, enUnit = " %",
        faLabel = "قدرت قفل هویت بازیکن",
        faHelp = "مقدار بالاتر هنگام عبور دو نفر از جلوی هم محتاط‌تر عمل می‌کند تا جایگاه هر بازیکن حفظ شود.",
        read = { it.playerLockPercent.toFloat() }, write = { s, v -> s.copy(playerLockPercent = v.roundToInt()) },
    )
    val playerSignalGap = NumberSpec(
        "playerSignalGapSeconds",
        "Camera input grace",
        "How long a game uses the last confirmed pose while waiting for a camera frame. Zombie Street has its own delay.",
        0.15f, 0.6f, 0.05f, enUnit = " s",
        faLabel = "مهلت فریم دوربین",
        faHelp = "مدتی که بازی هنگام انتظار برای فریم جدید از آخرین حالت تأییدشده استفاده می‌کند. خیابان زامبی تنظیم جداگانه دارد.",
        read = { it.playerSignalGapSeconds }, write = { s, v -> s.copy(playerSignalGapSeconds = v) },
    )
    val tracking = listOf(maxPlayers, motionResponse, motionLead, jumpTakeoffSpeed, detectionConfidence, trackingConfidence, landmarkVisibility, playerLock, playerSignalGap)
    val minimumWinSeconds = NumberSpec(
        "minimumWinSeconds",
        "Earliest win",
        "Keep playing until this time, even if you hit the goal early. Short rounds cap this at their time limit.",
        0f, 120f, 5f, enUnit = " s",
        faLabel = "زودترین زمان پیروزی",
        faHelp = "حتی پس از رسیدن به هدف، بازی تا این زمان ادامه می‌یابد.",
        read = { it.minimumWinSeconds.toFloat() },
        write = { s, v -> s.copy(minimumWinSeconds = v.roundToInt()) },
    )
    val helperHintRepeats = NumberSpec(
        "helperHintRepeats",
        "Helper labels per object type",
        "How many objects of each kind show a helper label such as JUMP or DODGE before the labels stop. 0 hides them.",
        0f, 10f, 1f, enUnit = "",
        faLabel = "تعداد برچسب راهنما برای هر نوع شیء",
        faHelp = "برای چند شیء اول از هر نوع، برچسب راهنما (مثل بپر یا جاخالی) نمایش داده شود. عدد ۰ آن‌ها را مخفی می‌کند.",
        read = { it.helperHintRepeats.toFloat() },
        write = { s, v -> s.copy(helperHintRepeats = v.roundToInt()) },
    )
    val round = listOf(roundSeconds, minimumWinSeconds, countdownSeconds, heartRecoverySeconds, helperHintRepeats)
    val bubbleMotionPercent = NumberSpec(
        "bubbleMotionPercent", "Pop movement",
        "How far a limb must move as a percentage of hand reach. Zero allows stationary touches.",
        0f, 100f, 5f, enUnit = " %",
        faLabel = "حرکت برای ترکاندن",
        faHelp = "حداقل جابه‌جایی به درصد شعاع برخورد دست. با صفر، تماس بدون حرکت هم امتیاز دارد.",
        read = { it.bubbleMotionPercent.toFloat() }, write = { s, v -> s.copy(bubbleMotionPercent = v.roundToInt()) },
    )
    val bubbleFriendPercent = NumberSpec(
        "bubbleFriendPercent", "Extra bubbles per friend",
        "Extra bubbles for each additional player. The total stays within the maximum spawn rate.",
        0f, 100f, 5f, enUnit = " %",
        faLabel = "حباب اضافه برای هر دوست",
        faHelp = "با ورود هر بازیکن، سرعت تولید حباب تا سقف مجاز بیشتر می‌شود.",
        read = { it.bubbleFriendPercent.toFloat() }, write = { s, v -> s.copy(bubbleFriendPercent = v.roundToInt()) },
    )
    val bubblePop = listOf(bubblesPerSecond, bubbleSizePercent, handRadiusPercent, bubbleRiseSeconds, bubbleMotionPercent, bubbleFriendPercent)
    val runnerStrideSeconds = NumberSpec(
        "runnerStrideSeconds",
        "Running animation cycle",
        "Time for two animated steps at normal running speed.",
        0.25f, 0.8f, 0.05f, enUnit = " s", decimals = 2,
        faLabel = "چرخه انیمیشن دویدن",
        faHelp = "زمان دو گام انیمیشن در سرعت عادی دویدن.",
        read = { it.runnerStrideSeconds }, write = { s, v -> s.copy(runnerStrideSeconds = v) },
    )
    val runnerStylePercent = NumberSpec(
        "runnerStylePercent", "Character style", "How strongly each runner varies their stride and computer racing tactics.",
        0f, 100f, 5f, enUnit = " %", faLabel = "سبک شخصیت‌ها", faHelp = "میزان تفاوت گام‌ها و روش مسابقهٔ هر ربات.",
        read = { it.runnerStylePercent.toFloat() }, write = { s, v -> s.copy(runnerStylePercent = v.roundToInt()) },
    )
    val runnerSizePercent = NumberSpec(
        "runnerSizePercent", "Runner size", "Scales all runners on the course and runway.",
        70f, 110f, 5f, enUnit = " %",
        faLabel = "اندازهٔ دونده‌ها", faHelp = "اندازهٔ همهٔ دونده‌ها در مسیر و روی باند پرواز.",
        read = { it.runnerSizePercent.toFloat() }, write = { s, v -> s.copy(runnerSizePercent = v.roundToInt()) },
    )
    val runnerRaceSize = NumberSpec(
        "runnerRaceSize", "Racers on the course",
        "Computer racers fill open places in running and flying. Set 1 to turn them off. People can always join up to Players at once.",
        1f, 12f, 1f,
        faLabel = "تعداد شرکت‌کنندگان مسابقه",
        faHelp = "در دویدن و پرواز، رایانه جای خالی را پر می‌کند. با ۱ رقیب رایانه‌ای خاموش می‌شود. ورود بازیکنان تا سقف نفرات هم‌زمان آزاد است.",
        read = { it.runnerRaceSize.toFloat() }, write = { s, v -> s.copy(runnerRaceSize = v.roundToInt()) },
    )
    val runnerComputerPacePercent = NumberSpec(
        "runnerComputerPacePercent", "Computer pace", "Cruising speed on Medium. Easy doubles the slowdown. Hard runs at full pace.",
        75f, 100f, 1f, enUnit = " %",
        faLabel = "سرعت رقیب رایانه‌ای", faHelp = "سرعت عادی در حالت متوسط. در حالت آسان کاهش سرعت دو برابر است و در حالت سخت سرعت کامل است.",
        read = { it.runnerComputerPacePercent.toFloat() }, write = { s, v -> s.copy(runnerComputerPacePercent = v.roundToInt()) },
    )
    val runnerComputerSkill = NumberSpec(
        "runnerComputerSkill", "Computer skill",
        "Chance of reading a hazard correctly on Hard. Easy and Medium react later and make more mistakes.",
        0f, 100f, 5f, enUnit = " %",
        faLabel = "مهارت رقیب رایانه‌ای",
        faHelp = "احتمال انتخاب حرکت درست در حالت سخت. در حالت آسان و متوسط رقیب دیرتر واکنش نشان می‌دهد و بیشتر اشتباه می‌کند.",
        read = { it.runnerComputerSkill.toFloat() }, write = { s, v -> s.copy(runnerComputerSkill = v.roundToInt()) },
    )
    val runnerZoneMinutes = NumberSpec(
        "runnerZoneMinutes",
        "Course length at cruising speed",
        "Sets the distance for three races at cruising speed. Boosts and crashes change your finish time.",
        3f, 24f, 3f, enUnit = " min",
        faLabel = "طول مسیر با سرعت عادی",
        faHelp = "مسافت سه مسابقه بر اساس زمان حرکت با سرعت عادی. توربو و برخورد زمان رسیدن را تغییر می‌دهند.",
        read = { it.runnerZoneMinutes.toFloat() }, write = { s, v -> s.copy(runnerZoneMinutes = v.roundToInt()) },
    )
    val runnerSteerLeadMs = NumberSpec(
        "runnerSteerLeadMs",
        "Steering look-ahead",
        "Moves the runner to where your step is heading, to make up for camera delay. Lower it if lanes change by themselves.",
        0f, 200f, 10f, enUnit = " ms",
        faLabel = "پیش‌بینی چپ و راست",
        faHelp = "دونده را زودتر به سمتی می‌برد که قدم برمی‌دارید تا تأخیر دوربین جبران شود. اگر لاین خودبه‌خود عوض می‌شود آن را کم کنید.",
        read = { it.runnerSteerLeadMs.toFloat() },
        write = { s, v -> s.copy(runnerSteerLeadMs = v.roundToInt()) },
    )
    val runnerSpeedKmh = NumberSpec(
        "runnerSpeedKmh",
        "Running speed",
        "How fast the road goes by. The time to react to an obstacle stays the same.",
        60f, 180f, 10f, enUnit = " km/h",
        faLabel = "سرعت دویدن",
        faHelp = "سرعت گذشتن مسیر از زیر پای دونده. زمان واکنش به مانع‌ها تغییر نمی‌کند.",
        read = { it.runnerSpeedKmh.toFloat() }, write = { s, v -> s.copy(runnerSpeedKmh = v.roundToInt()) },
    )
    val runnerSpeedGainPercent = NumberSpec(
        "runnerSpeedGainPercent",
        "Boost strength",
        "How much boosts, coins and later levels speed up the run.",
        0f, 100f, 10f, enUnit = " %",
        faLabel = "قدرت شتاب",
        faHelp = "توربو، سکه‌ها و مرحله‌های بعدی چقدر دویدن را سریع‌تر کنند.",
        read = { it.runnerSpeedGainPercent.toFloat() }, write = { s, v -> s.copy(runnerSpeedGainPercent = v.roundToInt()) },
    )
    val runnerSpecialSeconds = NumberSpec(
        "runnerSpecialSeconds",
        "Road between surprises",
        "Plain road between two forks, jumps or loops.",
        4f, 30f, 1f, enUnit = " s",
        faLabel = "فاصله بخش‌های ویژه",
        faHelp = "بین دو چندراهی، پرش بزرگ یا حلقه چند ثانیه راه ساده باشد.",
        read = { it.runnerSpecialSeconds.toFloat() }, write = { s, v -> s.copy(runnerSpecialSeconds = v.roundToInt()) },
    )
    val runnerBranchSeconds = NumberSpec(
        "runnerBranchSeconds",
        "Length of side roads",
        "How long the roads of a fork stay apart.",
        7f, 16f, 1f, enUnit = " s",
        faLabel = "طول راه‌های فرعی",
        faHelp = "راه‌های یک چندراهی چند ثانیه از هم جدا بمانند.",
        read = { it.runnerBranchSeconds.toFloat() }, write = { s, v -> s.copy(runnerBranchSeconds = v.roundToInt()) },
    )
    val runnerNearMissMs = NumberSpec(
        "runnerNearMissMs",
        "Near miss window",
        "Leaving a lane this shortly before its obstacle arrives earns extra points. 0 turns it off.",
        0f, 1000f, 50f, enUnit = " ms",
        faLabel = "مهلت رد شدن مویی",
        faHelp = "اگر این‌قدر مانده به مانع از لاین آن بیرون بروید امتیاز اضافه می‌گیرید. صفر یعنی خاموش.",
        read = { it.runnerNearMissMs.toFloat() }, write = { s, v -> s.copy(runnerNearMissMs = v.roundToInt()) },
    )
    val runnerTurboCharge = NumberSpec(
        "runnerTurboCharge",
        "Style for a free turbo",
        "Coins, tricks and near misses fill the charge. Bigger takes longer; 0 turns it off.",
        0f, 200f, 10f,
        faLabel = "شارژ توربوی رایگان",
        faHelp = "سکه، حرکت نمایشی و رد شدن مویی شارژ را پر می‌کند. عدد بزرگ‌تر دیرتر پر می‌شود؛ صفر یعنی خاموش.",
        read = { it.runnerTurboCharge.toFloat() }, write = { s, v -> s.copy(runnerTurboCharge = v.roundToInt()) },
    )
    val runnerViewSeconds = NumberSpec(
        "runnerViewSeconds",
        "Keep a missing player's view",
        "How long the split screen waits for someone who stepped out before the others get their part.",
        2f, 60f, 1f, enUnit = " s",
        faLabel = "نگه داشتن تصویر بازیکن غایب",
        faHelp = "وقتی کسی از کادر بیرون می‌رود، بخش او از صفحه چند ثانیه می‌ماند و بعد به بقیه می‌رسد.",
        read = { it.runnerViewSeconds.toFloat() }, write = { s, v -> s.copy(runnerViewSeconds = v.roundToInt()) },
    )
    val runnerOpeningThrows = NumberSpec(
        "runnerOpeningThrows", "Starting throws", "Refill at the start, checkpoints and new sections. Zero keeps ordinary pickups and reloads.",
        0f, 24f, 1f, faLabel = "مهمات شروع مسابقه", faHelp = "موجودی شروع، ایستگاه میانی و ابتدای هر بخش. با صفر فقط مهمات عادی مسیر و پرواز می‌ماند.",
        read = { it.runnerOpeningThrows.toFloat() }, write = { s, v -> s.copy(runnerOpeningThrows = v.roundToInt()) },
    )
    val runnerThrowEverySeconds = NumberSpec(
        "runnerThrowEverySeconds",
        "Things to kick at friends",
        "Delay between automatic jet reloads and computer attacks. Zero disables throws and question boxes.",
        0f, 40f, 1f, enUnit = " s",
        faLabel = "چیزهای پرتابی",
        faHelp = "فاصلهٔ پرتاب ربات‌ها و بارگیری جت. با صفر، پرتاب و جعبه‌های سؤال خاموش می‌شوند.",
        read = { it.runnerThrowEverySeconds.toFloat() }, write = { s, v -> s.copy(runnerThrowEverySeconds = v.roundToInt()) },
    )
    val runnerKickPercent = NumberSpec(
        "runnerKickPercent",
        "Kick height",
        "How far one foot must be above the other to kick something away, relative to torso height.",
        15f, 80f, 1f, enUnit = " %",
        faLabel = "ارتفاع لگد",
        faHelp = "برای پرت کردن، یک پا چقدر باید از پای دیگر بالاتر برود (نسبت به طول بالاتنه).",
        read = { it.runnerKickPercent }, write = { s, v -> s.copy(runnerKickPercent = v) },
    )
    val runnerHandDelay = gameNumber(
        "runnerHandDelaySeconds", "Hand throw delay", "Time without visible legs before a raised hand can throw.",
        "تأخیر پرتاب با دست", "وقتی پاها دیده نمی‌شوند، بعد از چند ثانیه بتوانی با بالا بردن دست پرتاب کنی.",
        0f..4f, 0.1f, " s", { it.runnerHandDelaySeconds }, { s, v -> s.copy(runnerHandDelaySeconds = v) },
    )
    val runnerHandHeight = gameNumber(
        "runnerHandHeightPercent", "Hand raise height", "Height above the shoulders for throws and power-ups, relative to torso height.",
        "ارتفاع دست", "برای پرتاب یا استفاده از قدرت، دست به اندازهٔ چند درصد طول بالاتنه از شانه بالاتر برود.",
        10f..80f, 1f, " %", { it.runnerHandHeightPercent }, { s, v -> s.copy(runnerHandHeightPercent = v) },
    )
    val runnerThrowSeconds = NumberSpec(
        "runnerThrowSeconds",
        "Time to dodge a throw",
        "How long something a friend kicked is on its way.",
        1.6f, 5f, 0.1f, enUnit = " s", decimals = 1,
        faLabel = "فرصت جاخالی از پرتاب",
        faHelp = "چیزی که دوستت پرت کرده چند ثانیه در راه باشد.",
        read = { it.runnerThrowSeconds }, write = { s, v -> s.copy(runnerThrowSeconds = v) },
    )
    val runnerStumbleSeconds = NumberSpec(
        "runnerStumbleSeconds", "Stumble time", "How long a runner slows down after hitting an obstacle.",
        .3f, 1.8f, .1f, enUnit = " s", faLabel = "زمان لغزش", faHelp = "زمان کاهش سرعت دونده پس از برخورد با مانع.",
        read = { it.runnerStumbleSeconds }, write = { s, v -> s.copy(runnerStumbleSeconds = v) },
    )
    val runnerGravity = NumberSpec(
        "runnerGravity", "Object gravity", "Downward acceleration of scattered coins and loose obstacles.",
        10f, 30f, 1f, enUnit = " m/s²", faLabel = "جاذبهٔ اشیا", faHelp = "شتاب سقوط سکه‌ها و اشیای پرتاب‌شده.",
        read = { it.runnerGravity }, write = { s, v -> s.copy(runnerGravity = v) },
    )
    val runnerKnockSeconds = NumberSpec(
        "runnerKnockSeconds",
        "Hit duration",
        "How long a runner tumbles or a jet slows down after a friend's hit. No heart is lost.",
        0.5f, 3f, 0.1f, enUnit = " s", decimals = 1,
        faLabel = "مدت اثر ضربه",
        faHelp = "بعد از ضربهٔ دوستت، دونده چند ثانیه زمین بخورد یا سرعت جت کم شود. قلب کم نمی‌شود.",
        read = { it.runnerKnockSeconds }, write = { s, v -> s.copy(runnerKnockSeconds = v) },
    )
    val runnerKnockSafeSeconds = NumberSpec(
        "runnerKnockSafeSeconds",
        "Safe after a friend's hit",
        "How long nothing can harm the runner after getting up.",
        1f, 10f, 0.5f, enUnit = " s", decimals = 1,
        faLabel = "ایمنی بعد از ضربه دوست",
        faHelp = "بعد از بلند شدن چند ثانیه هیچ چیز به دونده آسیب نزند.",
        read = { it.runnerKnockSafeSeconds }, write = { s, v -> s.copy(runnerKnockSafeSeconds = v) },
    )
    val runnerShakePercent = NumberSpec(
        "runnerShakePercent",
        "Impact shake",
        "How much the picture shakes at explosions and crashes. Zero turns it off.",
        0f, 200f, 10f, enUnit = " %",
        faLabel = "لرزش برخورد",
        faHelp = "تصویر هنگام انفجار و برخورد چقدر بلرزد. عدد صفر آن را خاموش می‌کند.",
        read = { it.runnerShakePercent.toFloat() }, write = { s, v -> s.copy(runnerShakePercent = v.roundToInt()) },
    )
    val runnerMusicBoostPercent = NumberSpec(
        "runnerMusicBoostPercent",
        "Race music boost",
        "Raises music above the main setting in running and flight. Zero keeps the main volume.",
        0f, 100f, 5f, enUnit = " %",
        faLabel = "تقویت موسیقی مسابقه",
        faHelp = "صدای موسیقی دویدن و پرواز را نسبت به تنظیم اصلی بیشتر می‌کند. با صفر، همان صدای اصلی پخش می‌شود.",
        read = { it.mechanics.runnerMusicBoostPercent.toFloat() },
        write = { s, v -> s.copy(mechanics = s.mechanics.copy(runnerMusicBoostPercent = v.roundToInt())) },
    )
    val runnerReaction = NumberSpec(
        "runnerReactionPercent", "Heart loss reactions", "Volume of the racer's reaction when a heart is lost. Zero mutes it.",
        0f, 100f, 5f, enUnit = " %", enZeroLabel = "Off",
        faLabel = "صدای کم شدن قلب", faHelp = "بلندی صدای آخ و اوخ بازیکن هنگام از دست دادن قلب. صفر خاموشش می‌کند.",
        read = { it.mechanics.runnerReactionPercent.toFloat() },
        write = { s, v -> s.copy(mechanics = s.mechanics.copy(runnerReactionPercent = v.roundToInt())) },
    )
    val runnerReactionEvery = NumberSpec(
        "runnerReactionEvery", "Spoken reactions", "Say a phrase every N hearts lost. Zero keeps only the short sounds.",
        0f, 6f, 1f, enZeroLabel = "Short sounds only",
        faLabel = "جمله بعد از ضربه", faHelp = "هر چند قلب یک جمله بگوید. با صفر فقط صدای کوتاه آخ و اوخ می‌ماند.",
        read = { it.mechanics.runnerReactionEvery.toFloat() },
        write = { s, v -> s.copy(mechanics = s.mechanics.copy(runnerReactionEvery = v.roundToInt())) },
    )
    val runnerChat = NumberSpec(
        "runnerChatSeconds", "Racer voices", "Minimum time between cheers and challenges. Zero turns both off.",
        0f, 20f, 1f, enUnit = " s", enZeroLabel = "Off",
        faLabel = "کل‌کل بازیکن‌ها", faHelp = "کمترین فاصله بین کل‌کل و شادی پرش. صفر هر دو را خاموش می‌کند.",
        read = { it.mechanics.runnerChatSeconds.toFloat() },
        write = { s, v -> s.copy(mechanics = s.mechanics.copy(runnerChatSeconds = v.roundToInt())) },
    )
    val runnerPassMargin = NumberSpec(
        "runnerPassMarginMs", "Clear pass", "Lead at cruising speed before a racer calls out. Higher values ignore close ties.",
        10f, 150f, 10f, enUnit = " ms",
        faLabel = "اختلاف سبقت", faHelp = "اختلاف زمانی لازم برای شنیدن صدای سبقت در سرعت معمولی.",
        read = { it.mechanics.runnerPassMarginMs.toFloat() },
        write = { s, v -> s.copy(mechanics = s.mechanics.copy(runnerPassMarginMs = v.roundToInt())) },
    )
    val runnerImpactVolumePercent = NumberSpec(
        "runnerImpactVolumePercent",
        "Impact volume",
        "Crashes and hits in running and flight, relative to Effects volume. Zero mutes them.",
        0f, 100f, 5f, enUnit = " %",
        faLabel = "صدای برخوردها",
        faHelp = "بلندی صدای ضربه و تصادف در دویدن و پرواز نسبت به صدای افکت‌ها. صفر آن را قطع می‌کند.",
        read = { it.runnerImpactVolumePercent.toFloat() }, write = { s, v -> s.copy(runnerImpactVolumePercent = v.roundToInt()) },
    )
    val trailDetailLines = NumberSpec(
        "trailDetailLines",
        "3D picture detail",
        "Lines in the Trail Dash picture. Lower it if the phone gets hot.",
        540f, 1080f, 180f, enUnit = "p",
        faLabel = "کیفیت تصویر سه‌بعدی",
        faHelp = "تعداد خط‌های تصویر «مسیر دویدن». اگر گوشی داغ می‌شود آن را کم کنید.",
        read = { it.trailDetailLines.toFloat() }, write = { s, v -> s.copy(trailDetailLines = v.roundToInt()) },
    )
    val maxPictureFps = NumberSpec(
        "maxPictureFps",
        "Pictures per second",
        "The most the screen may show. A display that can't do 120, or a hot phone, shows 60.",
        60f, 120f, 60f, enUnit = " fps",
        faLabel = "تعداد تصویر در ثانیه",
        faHelp = "بیشترین تعدادی که صفحه نشان می‌دهد. صفحه‌ای که از ۱۲۰ پشتیبانی نمی‌کند یا گوشی داغ، ۶۰ نشان می‌دهد.",
        read = { it.maxPictureFps.toFloat() }, write = { s, v -> s.copy(maxPictureFps = v.roundToInt()) },
    )
    val tvPreviewFps = NumberSpec(
        "tvPreviewFps",
        "Phone preview while on TV",
        "How often the phone's own picture is redrawn while a TV shows the game. Lower keeps the phone cooler and the TV quicker.",
        5f, 60f, 5f, enUnit = " fps",
        faLabel = "پیش‌نمایش گوشی هنگام پخش روی تلویزیون",
        faHelp = "وقتی بازی روی تلویزیون است تصویر خود گوشی چند بار در ثانیه تازه شود. مقدار کمتر گوشی را خنک‌تر و تلویزیون را سریع‌تر نگه می‌دارد.",
        read = { it.tvPreviewFps.toFloat() }, write = { s, v -> s.copy(tvPreviewFps = v.roundToInt()) },
    )
    val phoneRestSeconds = NumberSpec(
        "phoneRestSeconds",
        "Phone goes dark after",
        "Counts from the last touch on the phone. A touch or a new message lights it up again.",
        5f, 120f, 5f, enUnit = " s",
        faLabel = "تاریک شدن گوشی پس از",
        faHelp = "از آخرین لمس گوشی حساب می‌شود. با لمس صفحه یا یک پیام تازه دوباره روشن می‌شود.",
        read = { it.phoneRestSeconds.toFloat() }, write = { s, v -> s.copy(phoneRestSeconds = v.roundToInt()) },
    )
    val runnerHeartIntervalSeconds = NumberSpec(
        "runnerHeartIntervalSeconds",
        "Heart pickup interval",
        "How often a recovery heart appears in an open side lane.",
        10f, 60f, 1f, enUnit = " s",
        faLabel = "فاصله ظاهر شدن قلب",
        faHelp = "هر چند ثانیه یک قلب بازیابی در مسیر باز کناری ظاهر شود.",
        read = { it.runnerHeartIntervalSeconds.toFloat() },
        write = { s, v -> s.copy(runnerHeartIntervalSeconds = v.roundToInt()) },
    )
    val runnerCrossTrackExtraSeconds = NumberSpec(
        "runnerCrossTrackExtraSeconds",
        "Extra time to cross the road",
        "Extra time between rows when their only open lanes are on opposite sides.",
        0.4f, 1.6f, 0.1f, enUnit = " s", decimals = 1,
        faLabel = "زمان اضافه عبور عرضی",
        faHelp = "زمان اضافی بین دو ردیف مانع وقتی مسیرهای باز در دو سمت مخالف هستند.",
        read = { it.runnerCrossTrackExtraSeconds }, write = { s, v -> s.copy(runnerCrossTrackExtraSeconds = v) },
    )
    val runnerObstacleCueSeconds = NumberSpec(
        "runnerObstacleCueSeconds",
        "Obstacle warning time",
        "How early to show jump, duck, and dodge cues on approaching obstacles.",
        1f, 3f, 0.1f, enUnit = " s", decimals = 1,
        faLabel = "زمان هشدار مانع",
        faHelp = "چقدر زودتر راهنمای پرش، خم شدن و جاخالی روی موانع نزدیک‌شونده نمایش داده شود.",
        read = { it.runnerObstacleCueSeconds }, write = { s, v -> s.copy(runnerObstacleCueSeconds = v) },
    )
    val trailDash = listOf(
        gameNumber("runnerObstaclePercent", "Race obstacles", "Share of regular obstacles in armed races. Lower values leave more time for duels. Keep 100% for the original course.",
            "تراکم موانع مسابقه", "درصد موانع معمولی در مسابقه با سلاح. با کاهش آن، ربات‌ها بیشتر با هم درگیر می‌شوند. ۱۰۰٪ چیدمان قبلی را برمی‌گرداند.",
            0f..100f, 5f, " %", { it.mechanics.runnerObstaclePercent.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(runnerObstaclePercent = v.roundToInt())) }),
        gameNumber("runnerLanes", "Running lanes", "Three or five. A full step still reaches the outside lane.",
            "تعداد لاین‌های دویدن", "سه یا پنج. با همان یک قدم به کنارهٔ مسیر می‌رسی.",
            3f..5f, 2f, "", { it.mechanics.runnerLanes.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(runnerLanes = if (v < 4f) 3 else 5)) }),
        gameNumber("runnerLookEvery", "Look-back interval", "Average jumps between looks at the camera. Zero keeps runners facing forward.",
            "فاصلهٔ نگاه به دوربین", "به‌طور میانگین هر چند پرش یک بار به دوربین نگاه کند. صفر یعنی همیشه رو به جلو.",
            0f..6f, 1f, "", { it.mechanics.runnerLookEvery.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(runnerLookEvery = v.roundToInt())) }),
        gameNumber("runnerJumpCheerPercent", "Jump cheer chance", "Chance of a cheer on your jump when racer voices are free.",
            "احتمال شادی پرش", "وقتی نوبت کل‌کل نیست، با چه احتمالی موقع پرش صدا بدهد.",
            0f..100f, 5f, "%", { it.mechanics.runnerJumpCheerPercent.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(runnerJumpCheerPercent = v.roundToInt())) }),
        runnerRaceSize, runnerComputerSkill, runnerComputerPacePercent, runnerSizePercent, runnerStylePercent, runnerZoneMinutes,
        runnerChat, runnerReaction, runnerReactionEvery, runnerPassMargin, runnerSpeedKmh, runnerSpeedGainPercent, runnerSpecialSeconds, runnerBranchSeconds,
        runnerNearMissMs, runnerTurboCharge, runnerViewSeconds,
        runnerOpeningThrows, runnerThrowEverySeconds, runnerKickPercent, runnerHandDelay, runnerHandHeight, runnerThrowSeconds, runnerKnockSeconds, runnerKnockSafeSeconds, runnerStumbleSeconds, runnerGravity,
        runnerShakePercent, runnerImpactVolumePercent, runnerMusicBoostPercent, runnerHeartIntervalSeconds, runnerApproachSeconds,
        runnerSpacingSeconds, runnerCrossTrackExtraSeconds, runnerObstacleCueSeconds, runnerStepPercent,
        runnerSteerLeadMs, runnerJumpPercent, runnerJumpSeconds, runnerDuckPercent, runnerStrideSeconds,
        gameNumber("runnerDraftSeconds", "Follow to pass", "Follow a rival, then step aside for a boost. Zero disables drafting.",
            "شتاب سبقت", "پشت رقیب بمان و با یک قدم به کنار سبقت بگیر. صفر یعنی خاموش.", 0f..3f, .25f, " s",
            { it.mechanics.runnerDraftSeconds }, { s, v -> s.copy(mechanics = s.mechanics.copy(runnerDraftSeconds = v)) }),
        gameNumber("runnerDraftGap", "Following distance", "Largest gap in seconds of cruising speed for a slipstream.",
            "فاصلهٔ سبقت", "بیشترین فاصله از رقیب جلویی بر حسب ثانیه با سرعت عادی.", .15f..1f, .05f, " s",
            { it.mechanics.runnerDraftGap }, { s, v -> s.copy(mechanics = s.mechanics.copy(runnerDraftGap = v)) }),
        gameNumber("runnerFootLiftPercent", "Foot lift", "Rise of both feet relative to torso height. Raise it if steps count as hops.",
            "بلند شدن پاها", "میزان بالا آمدن هر دو پا نسبت به قد بالاتنه. اگر قدم زدن پرش حساب می‌شود بیشترش کن.",
            3f..15f, 1f, " %", { it.mechanics.runnerFootLiftPercent.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(runnerFootLiftPercent = v.roundToInt())) }),
        gameNumber("runnerTakeoffWindowMs", "Takeoff window", "Compare recent body positions over this interval to recognize a jump.",
            "زمان تشخیص پرش", "بازهٔ مقایسهٔ حرکت بدن و پاها برای تشخیص پرش.",
            90f..240f, 10f, " ms", { it.mechanics.runnerTakeoffWindowMs.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(runnerTakeoffWindowMs = v.roundToInt())) }),
        gameNumber("runnerLandingMs", "Landing time", "Time back on the ground before another jump can register.",
            "زمان فرود", "مدت برگشت به زمین تا پرش بعدی پذیرفته شود.",
            50f..250f, 10f, " ms", { it.mechanics.runnerLandingMs.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(runnerLandingMs = v.roundToInt())) }),
        gameNumber("runnerBridgeLines", "Storm resolution", "Maximum height for the storm scene. Lower it for smoother racing. The instruments stay sharp.",
            "وضوح طوفان", "حداکثر ارتفاع تصویر روی پل طوفانی. برای حرکت روان‌تر عدد را کم کن. وضوح نقشه و نشانگرها ثابت می‌ماند.",
            540f..1080f, 90f, " px", { it.mechanics.runnerBridgeLines.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(runnerBridgeLines = v.roundToInt())) }),
        gameNumber("runnerShotSpeedKmh", "Direct shot speed", "Extra speed for bombs and rockets when a rival is straight ahead.",
            "سرعت شلیک مستقیم", "سرعت اضافهٔ بمب و موشک وقتی رقیب در همان لاین جلوتر است.",
            30f..180f, 10f, " km/h", { it.mechanics.runnerShotSpeedKmh.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(runnerShotSpeedKmh = v.roundToInt())) }),
        gameNumber("runnerProjectilePercent", "Projectile size", "Scale balls, rockets and bombs on the track and in flight.",
            "اندازهٔ پرتابه‌ها", "اندازهٔ توپ، موشک و بمب در دویدن و پرواز.",
            60f..110f, 5f, " %", { it.mechanics.runnerProjectilePercent.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(runnerProjectilePercent = v.roundToInt())) }),
        gameNumber("runnerDuelSeconds", "Robot duels", "Base interval at full obstacle density. Robots fire sooner on open courses, and less often on Easy.",
            "درگیری ربات‌ها", "فاصلهٔ پایهٔ حمله‌ها به ثانیه. در مسیر خلوت زودتر و در حالت آسان دیرتر شلیک می‌کنند.",
            1f..12f, .5f, " s", { it.mechanics.runnerDuelSeconds }, { s, v -> s.copy(mechanics = s.mechanics.copy(runnerDuelSeconds = v)) }),
        gameNumber("runnerDodgePercent", "Robot dodging", "How much of their skill robots use to spot incoming weapons.",
            "جاخالی ربات‌ها", "درصد مهارتی که ربات‌ها برای دیدن سلاح پرتاب‌شده به کار می‌گیرند.",
            0f..100f, 5f, " %", { it.mechanics.runnerDodgePercent.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(runnerDodgePercent = v.roundToInt())) }),
        gameNumber("runnerBoxSeconds", "Question box rows", "Aim for this interval between rows of mystery weapons. Zero hides the rows.",
            "ردیف جعبه‌های سؤال", "فاصلهٔ زمانی تقریبی بین ردیف‌های سلاح. با صفر ردیف‌ها حذف می‌شوند.",
            0f..12f, 1f, " s", { it.mechanics.runnerBoxSeconds }, { s, v -> s.copy(mechanics = s.mechanics.copy(runnerBoxSeconds = v)) }),
        gameNumber("runnerBombRadius", "Bomb radius", "Nearby racers on the same path also tumble. Zero affects only the first contact.",
            "شعاع انفجار بمب", "رقیب‌های نزدیک در همان مسیر هم به هوا پرتاب می‌شوند. با صفر فقط نفر اول ضربه می‌خورد.",
            0f..8f, .5f, " m", { it.mechanics.runnerBombRadius }, { s, v -> s.copy(mechanics = s.mechanics.copy(runnerBombRadius = v)) }),
        gameNumber("runnerBridgeDetail", "Storm bridge detail", "World Tour’s coastal bridge. Zero is clear weather, nine adds all lighting and rain effects.",
            "جزئیات پل طوفانی", "پل ساحلی دور دنیا. صفر هوای صاف و ۹ همهٔ جلوه‌های نور و باران است.",
            0f..9f, 1f, "", { it.mechanics.runnerBridgeDetail.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(runnerBridgeDetail = v.roundToInt())) }),
        gameNumber("runnerGlassPercent", "Glass transparency", "See through the bridges in World Tour. Zero keeps the whole road solid.",
            "شفافیت پل شیشه‌ای", "نمای زیر پل‌های دور دنیا. با صفر، تمام مسیر مات می‌شود.", 0f..100f, 5f, " %",
            { it.mechanics.runnerGlassPercent.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(runnerGlassPercent = v.roundToInt())) }),
        gameNumber("runnerEffectsPercent", "Action effects", "Light, spray and sparks on turns, tricks, boosts and contact.",
            "شدت جلوه‌های حرکت", "نور، ذرات و جرقه‌ها هنگام پیچیدن، پرش، شتاب و برخورد.", 0f..100f, 5f, " %",
            { it.mechanics.runnerEffectsPercent.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(runnerEffectsPercent = v.roundToInt())) }),
        gameNumber("runnerEffectLifeMs", "Effect duration", "How long particles linger after contact. Does not affect movement or recovery.",
            "زمان جلوه‌ها", "ماندگاری ذرات بعد از برخورد و فرود. سرعت حرکت و بازیابی تغییر نمی‌کند.", 250f..800f, 50f, " ms",
            { it.mechanics.runnerEffectLifeMs.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(runnerEffectLifeMs = v.roundToInt())) }),
        gameNumber("runnerComboSeconds", "Time between tricks", "Link different moves before the chevrons fade.",
            "فرصت حرکت بعدی", "پیش از محو شدن فلش‌ها، یک حرکت متفاوت انجام بده.", 2f..10f, .5f, " s",
            { it.runnerComboSeconds }, { s, v -> s.copy(runnerComboSeconds = v) }),
        gameNumber("runnerPerfectMs", "Perfect timing", "Width of the timing window for an extra charge.",
            "زمان‌بندی دقیق", "طول بازه‌ای که حرکت به‌موقع شارژ بیشتری می‌دهد.", 40f..300f, 20f, " ms",
            { it.runnerPerfectMs.toFloat() }, { s, v -> s.copy(runnerPerfectMs = v.roundToInt()) }),
        gameNumber("runnerBurstSeconds", "Trick boost", "Speed burst for a full chain. Zero turns trick boosts off.",
            "توربوی حرکتی", "مدت توربو با کامل شدن زنجیرهٔ حرکت‌ها. صفر یعنی خاموش.", 0f..3f, .25f, " s",
            { it.runnerBurstSeconds }, { s, v -> s.copy(runnerBurstSeconds = v) }),
        gameNumber("runnerGhostOpacity", "Best pace marker", "Opacity of your best race on the map. Zero turns recording and display off.",
            "نشانگر بهترین رکورد", "شفافیت رکورد شخصی روی نقشه. صفر یعنی توقف ثبت و نمایش.", 0f..100f, 5f, " %",
            { it.runnerGhostOpacity.toFloat() }, { s, v -> s.copy(runnerGhostOpacity = v.roundToInt()) }),
    )
    private fun gameNumber(
        key: String,
        label: String,
        help: String,
        faLabel: String,
        faHelp: String,
        range: ClosedFloatingPointRange<Float>,
        step: Float,
        unit: String,
        read: (AppSettings) -> Float,
        write: (AppSettings, Float) -> AppSettings,
    ) = NumberSpec(
        key, label, help, range.start, range.endInclusive, step, enUnit = unit,
        decimals = if (step < 1f) 2 else 0, faLabel = faLabel, faHelp = faHelp, read = read, write = write,
    )

    val partyGames = listOf(
        SettingSectionSpec("Sega Genesis", "Sega Genesis", "سگا جنسیس", listOf(
            gameNumber("segaStepPercent", "Side step distance", "Distance from your starting position for full speed, as a percentage of torso height. Lower for smaller steps.",
                "فاصله گام جانبی", "فاصله از نقطه شروع برای رسیدن به حداکثر سرعت به درصدی از قد بالاتنه. برای گام‌های کوچک‌تر این مقدار را کم کنید.",
                15f..90f, 5f, " %", { it.segaStepPercent }, { s, v -> s.copy(segaStepPercent = v) }),
            gameNumber("segaCenterPercent", "Center zone", "How far you can sway before walking, as a percentage of the full-speed step. Increase to stay still more easily.",
                "محدوده وسط", "درصدی از گام با سرعت کامل که می‌توانید بدون حرکت در بازی به طرفین جابه‌جا شوید. برای ثابت ماندن آسان‌تر، آن را بیشتر کنید.",
                25f..80f, 5f, " %", { it.segaCenterPercent }, { s, v -> s.copy(segaCenterPercent = v) }),
            gameNumber("segaCenterReturnPercent", "Return to center", "How far from the middle steering stops, as a percentage of the center zone. Higher releases sooner.",
                "بازگشت به وسط", "فاصله از وسط برای توقف حرکت به درصدی از محدوده وسط. مقدار بیشتر باعث توقف زودتر می‌شود.",
                50f..95f, 5f, " %", { it.segaCenterReturnPercent }, { s, v -> s.copy(segaCenterReturnPercent = v) }),
            gameNumber("segaWalkPercent", "Walking strength", "How often the direction button is pressed for the smallest step. Increase if walking stalls.",
                "قدرت راه رفتن", "درصد زمان فشار دکمه جهت در کوچک‌ترین گام. اگر حرکت متوقف می‌شود، آن را بیشتر کنید.",
                50f..85f, 5f, " %", { it.segaWalkPercent }, { s, v -> s.copy(segaWalkPercent = v) }),
            gameNumber("segaJumpLeanPercent", "Lean to aim a jump", "How far to tilt your shoulders to either side during a jump, as a percentage of torso height.",
                "خم شدن برای جهت پرش", "میزان خم شدن شانه‌ها به طرفین هنگام پرش به درصدی از قد بالاتنه.",
                10f..50f, 5f, " %", { it.segaJumpLeanPercent }, { s, v -> s.copy(segaJumpLeanPercent = v) }),
            gameNumber("segaJumpNudgePercent", "Jump steering strength", "How often to press the direction button for a lean in midair. Lower for closer landings.",
                "قدرت هدایت پرش", "درصد زمان فشار دکمه جهت هنگام خم شدن در هوا. برای فرود نزدیک‌تر، آن را کم کنید.",
                5f..50f, 5f, " %", { it.segaJumpNudgePercent }, { s, v -> s.copy(segaJumpNudgePercent = v) }),
            gameNumber("segaJumpRisePercent", "Jump height", "How far hips and shoulders must rise together, as a percentage of torso height. Lower for smaller hops.",
                "ارتفاع پرش", "حداقل بالا رفتن هم‌زمان لگن و شانه‌ها به درصدی از قد بالاتنه. برای پرش‌های کوچک‌تر این مقدار را کم کنید.",
                4f..24f, 1f, " %", { it.segaJumpRisePercent }, { s, v -> s.copy(segaJumpRisePercent = v) }),
            gameNumber("segaJumpFootPercent", "Foot lift", "How far feet must rise, as a percentage of torso height. Increase if steps trigger jumps.",
                "ارتفاع بلند شدن پا", "حداقل بالا رفتن پاها به درصدی از قد بالاتنه. اگر با قدم برداشتن پرش ثبت می‌شود، این مقدار را بیشتر کنید.",
                2f..12f, 1f, " %", { it.segaJumpFootPercent }, { s, v -> s.copy(segaJumpFootPercent = v) }),
            gameNumber("segaJumpWindowMs", "Takeoff window", "How far back to compare body and foot movement. Increase for slower takeoffs.",
                "بازه شروع پرش", "مدت زمانی که حرکت بدن و پاها در آن مقایسه می‌شود. برای پرش‌های آهسته‌تر این مقدار را بیشتر کنید.",
                80f..260f, 20f, " ms", { it.segaJumpWindowMs.toFloat() }, { s, v -> s.copy(segaJumpWindowMs = v.roundToInt()) }),
            gameNumber("segaSitDepthPercent", "How low to sit", "How far down from standing to the floor presses Down. Lower reacts sooner; higher ignores half squats.",
                "عمق نشستن", "چند درصد از فاصله ایستادن تا زمین باید پایین برود تا دکمه پایین زده شود. مقدار کمتر زودتر واکنش می‌دهد و مقدار بیشتر نیم‌خیز را نادیده می‌گیرد.",
                30f..80f, 5f, " %", { it.segaSitDepthPercent }, { s, v -> s.copy(segaSitDepthPercent = v) }),
            gameNumber("segaSpinDashDelayMs", "Spin Dash delay", "How long to sit before Spin Dash starts charging. Lower charges sooner.",
                "تأخیر چرخش سریع", "مدت نشستن پیش از شروع شارژ چرخش سریع سونیک. مقدار کمتر زودتر شارژ می‌کند.",
                100f..600f, 50f, " ms", { it.segaSpinDashDelayMs.toFloat() }, { s, v -> s.copy(segaSpinDashDelayMs = v.roundToInt()) }),
            gameNumber("segaStrikeSensitivityPercent", "Strike sensitivity", "Higher values recognize shorter punches and lower kicks.",
                "حساسیت ضربه", "با مقدار بالاتر، مشت کوتاه‌تر و لگد پایین‌تر هم ثبت می‌شود.",
                80f..155f, 5f, " %", { it.mechanics.segaStrikeSensitivityPercent.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(segaStrikeSensitivityPercent = v.roundToInt())) }),
            gameNumber("segaSelectLeanPercent", "Fighter select lean", "Lean to move one fighter. Return upright before the next move.",
                "میزان خم شدن برای انتخاب مبارز", "برای یک خانه جابه‌جایی کمی کج شو، سپس به وسط برگرد.",
                6f..30f, 1f, " %", { it.mechanics.segaSelectLeanPercent.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(segaSelectLeanPercent = v.roundToInt())) }),
            gameNumber("segaUppercutRisePercent", "Uppercut rise", "Raise a bent arm quickly from chest to chin. Lower for a shorter stroke.",
                "ارتفاع آپرکات", "مشت را با آرنج خم از سینه تا چانه بالا بیاور. با مقدار کمتر حرکت کوتاه‌تری کافی است.",
                30f..85f, 5f, " %", { it.mechanics.segaUppercutRisePercent.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(segaUppercutRisePercent = v.roundToInt())) }),
            gameNumber("segaUppercutFrames", "Uppercut preparation", "Console frames to crouch before the high punch.",
                "آماده‌سازی آپرکات", "تعداد فریم‌های پایین رفتن پیش از مشت به بالا.",
                6f..12f, 1f, "", { it.mechanics.segaUppercutFrames.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(segaUppercutFrames = v.roundToInt())) }),
            gameNumber("segaPunchReachPercent", "Punch reach", "Sideways reach relative to torso height.",
                "برد مشت", "دور شدن مشت از شانه نسبت به قد بالاتنه.",
                30f..85f, 2f, " %", { it.mechanics.segaPunchReachPercent.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(segaPunchReachPercent = v.roundToInt())) }),
            gameNumber("segaPunchBandPercent", "Punch height range", "Vertical distance from the shoulder for a punch.",
                "محدودهٔ ارتفاع مشت", "فاصلهٔ عمودی مشت از شانه نسبت به قد بالاتنه.",
                20f..60f, 2f, " %", { it.mechanics.segaPunchBandPercent.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(segaPunchBandPercent = v.roundToInt())) }),
            gameNumber("segaPunchTravelPercent", "Punch motion", "Wrist extension or elbow lift needed for a jab.",
                "دامنهٔ حرکت مشت", "مقدار حرکت مچ یا بالا آمدن آرنج برای مشت مستقیم.",
                10f..40f, 2f, " %", { it.mechanics.segaPunchTravelPercent.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(segaPunchTravelPercent = v.roundToInt())) }),
            gameNumber("segaKickLiftPercent", "Kick height", "Lift one ankle or knee while the other foot stays planted.",
                "ارتفاع لگد", "یک مچ پا یا زانو را بالا بیاور و پای دیگر را روی زمین نگه دار.",
                15f..55f, 1f, " %", { it.mechanics.segaKickLiftPercent.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(segaKickLiftPercent = v.roundToInt())) }),
            gameNumber("segaKickConfirmMs", "Kick confirmation", "How long a raised foot must be visible across camera samples.",
                "تأیید لگد", "فاصلهٔ زمانی لازم بین دو تصویر از پای بالا آمده.",
                0f..80f, 5f, " ms", { it.mechanics.segaKickConfirmMs.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(segaKickConfirmMs = v.roundToInt())) }),
            gameNumber("segaStrikeWindowMs", "Punch window", "Time allowed for a punch from guard to extension.",
                "زمان حرکت مشت", "مهلت باز شدن دست برای زدن مشت.",
                100f..350f, 10f, " ms", { it.mechanics.segaStrikeWindowMs.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(segaStrikeWindowMs = v.roundToInt())) }),
            gameNumber("segaStrikeGapMs", "Strike spacing", "Minimum time between two motion commands.",
                "فاصلهٔ ضربه‌ها", "کمترین زمان میان دو ضربهٔ حرکتی.",
                60f..300f, 10f, " ms", { it.mechanics.segaStrikeGapMs.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(segaStrikeGapMs = v.roundToInt())) }),
            gameNumber("segaStrikeLightMs", "Strike indicator", "Time the button stays lit after the console receives a strike.",
                "نمایش ضربه", "مدت روشن ماندن دکمه پس از ارسال ضربه به سگا.",
                100f..700f, 50f, " ms", { it.mechanics.segaStrikeLightMs.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(segaStrikeLightMs = v.roundToInt())) }),
            gameNumber("segaStrikeFrames", "Button press frames", "Console frames to hold A or C per strike.",
                "فریم‌های فشردن دکمه", "مدت نگه داشتن دکمهٔ مشت یا لگد بر حسب فریم سگا.",
                2f..8f, 1f, "", { it.mechanics.segaStrikeFrames.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(segaStrikeFrames = v.roundToInt())) }),
        )),
        SettingSectionSpec("Horse Jump", "Horse Jump", "پرش با اسب", listOf(
            gameNumber("horseFenceCueSeconds", "Fence cue time", "How long the fence cue appears before takeoff and the result stays after a jump.",
                "زمان راهنمای مانع", "مدت نمایش راهنمای مانع پیش از پرش و نمایش نتیجه پس از پرش.",
                1f..4f, 0.2f, " s", { it.horseFenceCueSeconds }, { s, v -> s.copy(horseFenceCueSeconds = v) }),
            gameNumber("horseFootLiftPercent", "Feet off the ground", "How high both feet must rise for a jump to count (% of torso height). Stops arm-pumping from counting as a jump.",
                "ارتفاع بلند شدن پاها", "حداقل ارتفاع بلند شدن هر دو پا برای ثبت پرش (درصد قد بالاتنه). از ثبت تکان دادن دست به‌جای پرش جلوگیری می‌کند.",
                4f..30f, 1f, " %", { it.horseFootLiftPercent }, { s, v -> s.copy(horseFootLiftPercent = v) }),
            gameNumber("horseFootConfirmSeconds", "Takeoff matching time", "How far apart the body rising and the feet lifting may be and still count as one jump.",
                "زمان تطبیق پرش", "حداکثر فاصله زمانی بین بالا رفتن بدن و بلند شدن پاها برای ثبت یک پرش.",
                0.1f..0.6f, 0.05f, " s", { it.horseFootConfirmSeconds }, { s, v -> s.copy(horseFootConfirmSeconds = v) }),
            gameNumber("horseFootVisibility", "Foot tracking confidence", "How sure the camera must be about the ankles to measure a jump. Feet blur mid-jump, so this is lower than the general body-point setting.",
                "اطمینان ردیابی پا", "میزان اطمینان دوربین به مچ پاها برای سنجش پرش. هنگام پرش پاها کمی تار می‌شوند، پس این مقدار کمتر است.",
                0.05f..0.9f, 0.05f, "", { it.horseFootVisibility }, { s, v -> s.copy(horseFootVisibility = v) }),
        )),
        SettingSectionSpec("Coaster Rush", "Coaster Rush", "ترن هوایی", listOf(
            gameNumber("coasterDuckPercent", "Duck depth", "How far to lower your hips relative to standing leg height.",
                "عمق نشستن", "میزان پایین آمدن لگن نسبت به قد پا در حالت ایستاده.",
                15f..55f, 5f, " %", { it.coasterDuckPercent.toFloat() }, { s, v -> s.copy(coasterDuckPercent = v.roundToInt()) }),
        )),
        SettingSectionSpec("Animal Safari", "Animal Safari", "سافاری حیوانات", listOf(
            gameNumber("safariBendPercent", "Knee bend", "Depth of the frog and crab crouch, relative to standing leg length.",
                "عمق نشستن", "میزان خم شدن زانو برای قورباغه و خرچنگ نسبت به طول پا در حالت ایستاده.",
                15f..55f, 5f, " %", { it.safariBendPercent.toFloat() }, { s, v -> s.copy(safariBendPercent = v.roundToInt()) }),
            gameNumber("safariStepSeconds", "Movement step time", "How long each part of a two-step gesture must match.",
                "زمان هر مرحله حرکت", "مدتی که هر بخش از یک حرکت دومرحله‌ای باید تطبیق داشته باشد.",
                0.1f..0.5f, 0.05f, " s", { it.safariStepSeconds }, { s, v -> s.copy(safariStepSeconds = v) }),
            gameNumber("safariPhotoSeconds", "Photo viewing time", "Time to enjoy a successful photo before meeting the next animal.",
                "زمان نمایش عکس", "مدت نمایش عکس موفق پیش از رفتن به حیوان بعدی.",
                0.5f..3f, 0.25f, " s", { it.safariPhotoSeconds }, { s, v -> s.copy(safariPhotoSeconds = v) }),
            gameNumber("safariPoseTolerancePercent", "Hand pose tolerance", "Increase this to give children more room to match the hand guides.",
                "محدوده انعطاف حرکت دست", "برای دادن آزادی بیشتر به کودکان جهت تطبیق با راهنمای دست، این مقدار را بیشتر کنید.",
                24f..48f, 2f, " %", { it.safariPoseTolerancePercent }, { s, v -> s.copy(safariPoseTolerancePercent = v) }),
        )),
        SettingSectionSpec("Balloon Volley", "Balloon Volley", "والیبال بادکنکی", listOf(
            gameNumber("volleyAirTimeSeconds", "Volley airtime", "Time for a tapped balloon to float up and return to the height where you hit it.",
                "زمان پرواز بادکنک", "مدتی که بادکنک پس از ضربه بالا می‌رود و به ارتفاع ضربه برمی‌گردد.",
                2f..5f, 0.2f, " s", { it.volleyAirTimeSeconds }, { s, v -> s.copy(volleyAirTimeSeconds = v) }),
            gameNumber("volleyReturnsPerGoalPoint", "Returns per goal point", "Each set of active returns earns a bonus toward the goal. Match scores stay separate.",
                "برگشت توپ برای هر امتیاز هدف", "با هر چند برگشت موفق یک امتیاز به هدف اضافه می‌شود. نتیجهٔ مسابقه جداست.",
                2f..8f, 1f, "", { it.volleyReturnsPerGoalPoint.toFloat() }, { s, v -> s.copy(volleyReturnsPerGoalPoint = v.roundToInt()) }),
            gameNumber("volleyTopMarginPercent", "Space above the balloon", "Percentage of the screen left above a volley at its highest point.",
                "فضای بالای بادکنک", "درصدی از بالای صفحه که در اوج پرواز بادکنک خالی می‌ماند.",
                0f..15f, 1f, " %", { it.volleyTopMarginPercent }, { s, v -> s.copy(volleyTopMarginPercent = v) }),
        )),
        SettingSectionSpec("Floor Is Lava", "Floor Is Lava", "زمین گدازه‌ای", listOf(
            gameNumber("lavaRiseMs", "Lava rise time", "Time between the first splash and impact. Increase for more time to escape.",
                "زمان بالا آمدن گدازه", "از شروع فوران تا برخورد. زمان بیشتر فرصت بیشتری برای فرار می‌دهد.",
                100f..300f, 20f, " ms", { it.lavaRiseMs.toFloat() }, { s, v -> s.copy(lavaRiseMs = v.roundToInt()) }),
        )),
        SettingSectionSpec("Fruit Punch", "Fruit Punch", "برش میوه", listOf(
            gameNumber("fruitChainLinks", "Chain reactions", "Extra fruit a combo can split. Zero turns chains off.",
                "برش زنجیره‌ای", "تعداد میوه‌های بیشتری که با کمبو بریده می‌شوند. صفر یعنی خاموش.",
                0f..5f, 1f, "", { it.mechanics.fruitChainLinks.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(fruitChainLinks = v.roundToInt())) }),
            gameNumber("fruitChainReach", "Chain reach", "Maximum distance between two fruit in a chain.",
                "برد برش زنجیره‌ای", "بیشترین فاصلهٔ دو میوه در یک زنجیره.",
                100f..500f, 25f, " px", { it.mechanics.fruitChainReach.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(fruitChainReach = v.roundToInt())) }),
            gameNumber("fruitImpactPercent", "Bomb impact", "Bomb volume, flash and shake. Zero leaves the visible burst.",
                "شدت برخورد بمب", "صدا، نور و لرزش برخورد بمب. در صفر فقط ذرات برخورد دیده می‌شوند.",
                0f..100f, 5f, " %", { it.fruitImpactPercent.toFloat() }, { s, v -> s.copy(fruitImpactPercent = v.roundToInt()) }),
            gameNumber("fruitSwipeDistance", "Swipe distance", "How far a hand must move to slice. Lower this for smaller movements.",
                "فاصله حرکت برش", "مسافتی که دست باید برای برش حرکت کند. مقدار کمتر حرکات کوتاه‌تر را می‌پذیرد.",
                6f..42f, 2f, " px", { it.fruitSwipeDistance }, { s, v -> s.copy(fruitSwipeDistance = v) }),
            gameNumber("fruitFlightSpeedPercent", "Fruit flight speed", "Lower this to give players more time to slice fruit entering from the edges.",
                "سرعت پرواز میوه‌ها", "کاهش آن زمان بیشتری برای بریدن میوه‌های ورودی می‌دهد.",
                65f..125f, 5f, " %", { it.fruitFlightSpeedPercent }, { s, v -> s.copy(fruitFlightSpeedPercent = v) }),
        )),
        SettingSectionSpec("Freeze Dance", "Freeze Dance", "رقص و مجسمه", listOf(
            gameNumber("danceAudioLeadMs", "Music timing", "If music stops after the freeze signal, increase the lead. Use zero for no correction.",
                "جلو انداختن موسیقی", "اگر موسیقی بعد از فرمان توقف قطع می‌شود زمان را بیشتر کنید. صفر یعنی بدون جبران.",
                0f..300f, 10f, " ms", { it.danceAudioLeadMs.toFloat() }, { s, v -> s.copy(danceAudioLeadMs = v.roundToInt()) }),
            gameNumber("danceMovePercent", "Movement to dance", "Hand travel to qualify for a freeze, as a percentage of torso height.",
                "حرکت لازم برای رقص", "طول حرکت دست برای گرفتن امتیاز مجسمه، به درصد قد بالاتنه.",
                20f..120f, 5f, " %", { it.danceMovePercent.toFloat() }, { s, v -> s.copy(danceMovePercent = v.roundToInt()) }),
            gameNumber("freezeTolerancePercent", "Movement tolerance", "How much wiggle is allowed while frozen (% of torso height). Higher is less sensitive and easier.",
                "تحمل تکان خوردن", "میزان تکان مجاز هنگام ایستادن مثل مجسمه (درصد قد بالاتنه). مقدار بیشتر آسان‌تر است.",
                10f..85f, 5f, " %", { it.freezeTolerancePercent }, { s, v -> s.copy(freezeTolerancePercent = v) }),
            gameNumber("freezeReactionSeconds", "Reaction time to stop", "Seconds after FREEZE! appears to stop dancing before stillness is checked.",
                "زمان واکنش برای توقف", "تعداد ثانیه پس از پیام «یخ بزن!» برای ایستادن پیش از بررسی بی‌حرکتی.",
                0f..1.5f, 0.05f, " s", { it.freezeReactionSeconds }, { s, v -> s.copy(freezeReactionSeconds = v) }),
            gameNumber("danceSeconds", "Music time", "How long players dance between freezes.",
                "زمان موسیقی و رقص", "مدتی که بازیکنان بین هر دو توقف می‌رقصند.",
                2f..8f, 0.5f, " s", { it.danceSeconds }, { s, v -> s.copy(danceSeconds = v) }),
            gameNumber("freezeSeconds", "Freeze time", "Total length of each freeze (including reaction time to stop).",
                "مدت زمان مجسمه شدن", "طول کل هر نوبت توقف (شامل زمان واکنش).",
                1f..5f, 0.5f, " s", { it.freezeSeconds }, { s, v -> s.copy(freezeSeconds = v) }),
            gameNumber("freezeTrackingGraceSeconds", "Tracking grace", "Brief gaps in hand tracking that still count as holding still.",
                "مهلت خطای ردیابی", "وقفه‌های کوتاه در ردیابی دست که همچنان بی‌حرکت محسوب می‌شوند.",
                0f..0.8f, 0.05f, " s", { it.freezeTrackingGraceSeconds }, { s, v -> s.copy(freezeTrackingGraceSeconds = v) }),
        )),
        SettingSectionSpec("Trail Dash · Jet Flight", "Trail Dash · Jet Flight", "مسیر دویدن · پرواز جت", listOf(
            gameNumber("jetBoardingSeconds", "Boarding intro", "Length of the runway sprint and jump into the jet before flight begins (0 skips it).",
                "انیمیشن سوار شدن به هواپیما", "مدت زمان دویدن و پرش کاراکتر به داخل هواپیما پیش از شروع پرواز (۰ یعنی بدون انیمیشن).",
                0f..6f, 0.2f, " s", { it.jetBoardingSeconds }, { s, v -> s.copy(jetBoardingSeconds = v) }),
            gameNumber("jetSpeedKmh", "Cruising speed", "Flight speed between boosts.",
                "سرعت پرواز", "سرعت عادی پرواز بدون شتاب.",
                480f..900f, 30f, " km/h", { it.jetSpeedKmh }, { s, v -> s.copy(jetSpeedKmh = v) }),
            gameNumber("jetSpacingMeters", "Obstacle spacing", "More distance gives you longer to steer.",
                "فاصله موانع", "فاصله بیشتر برای تغییر مسیر فرصت بیشتری می‌دهد.",
                400f..800f, 25f, " m", { it.jetSpacingMeters }, { s, v -> s.copy(jetSpacingMeters = v) }),
            gameNumber("jetBoostPercent", "Speed boost", "Extra speed while flying with both arms out.",
                "افزایش سرعت", "سرعت اضافه هنگام باز کردن هر دو دست.",
                10f..50f, 5f, " %", { it.jetBoostPercent }, { s, v -> s.copy(jetBoostPercent = v) }),
            gameNumber("jetBoostSeconds", "Boost duration", "Flight time on a full tank.",
                "مدت شتاب", "مدت زمان حفظ سرعت اضافه.",
                1f..10f, 0.5f, " s", { it.jetBoostSeconds }, { s, v -> s.copy(jetBoostSeconds = v) }),
            gameNumber("jetLeanPercent", "Full steering lean", "Shoulder shift relative to torso height to reach the edge.",
                "خم شدن کامل", "جابه‌جایی شانه‌ها نسبت به قد بالاتنه برای رسیدن به لبه مسیر.",
                20f..65f, 5f, " %", { it.jetLeanPercent }, { s, v -> s.copy(jetLeanPercent = v) }),
            gameNumber("jetRollSeconds", "Roll boost", "Jump with arms spread at a high gate for a roll and free boost. Zero disables it.",
                "توربوی چرخش", "در دروازهٔ بالا با دست‌های باز بپر تا جت بچرخد و توربو بگیرد. صفر چرخش را خاموش می‌کند.",
                0f..1.5f, 0.5f, " s", { it.jetRollSeconds }, { s, v -> s.copy(jetRollSeconds = v) }),
            gameNumber("jetActionWindowMs", "Jump and duck timing", "How early a jump or duck can clear an approaching flight barrier.",
                "فرصت پرش و نشستن", "از چند میلی‌ثانیه قبل از رسیدن به مانع پرواز، پرش یا نشستن قبول شود.",
                500f..1800f, 100f, " ms", { it.jetActionWindowMs }, { s, v -> s.copy(jetActionWindowMs = v) }),
            gameNumber("jetRelayCostPercent", "Missed space relay", "Boost lost when you miss a bonus relay in act 9-3.",
                "جریمهٔ مانع فضایی", "در مرحلهٔ ۹–۳ اگر از روی پرتوها نپری، چند درصد از شارژ توربو کم شود.",
                0f..100f, 5f, " %", { it.jetRelayCostPercent }, { s, v -> s.copy(jetRelayCostPercent = v) }),
            gameNumber("jetStepAssistPercent", "Side step steering", "How much a step steers the jet. Zero uses only leaning.",
                "فرمان با قدم به پهلو", "با قدم به چپ یا راست چقدر جت بچرخد. روی صفر فقط با خم شدن فرمان می‌دهی.",
                0f..100f, 5f, " %", { it.jetStepAssistPercent }, { s, v -> s.copy(jetStepAssistPercent = v) }),
            gameNumber("jetSizePercent", "Jet size", "Scales the jet and the reach of its wings in a collision.",
                "اندازهٔ جت", "اندازهٔ جت و میزان باز بودن بال‌ها برای تشخیص برخورد.",
                40f..100f, 5f, " %", { it.jetSizePercent }, { s, v -> s.copy(jetSizePercent = v) }),
            gameNumber("jetAttitudeMs", "Jet tilt response", "How quickly the jet banks, pitches and lights its engines.",
                "سرعت چرخش جت", "زمان واکنش جت هنگام چرخش، اوج‌گیری و روشن شدن توربو.",
                30f..180f, 10f, " ms", { it.jetAttitudeMs }, { s, v -> s.copy(jetAttitudeMs = v) }),
            gameNumber("jetCameraSmoothingMs", "Camera smoothing", "Steady the canyon during small movements. Zero follows the jet directly.",
                "نرمی دوربین", "لرزش تصویر در حرکت‌های کوچک را کم می‌کند. روی صفر، دوربین مستقیم جت را دنبال می‌کند.",
                0f..80f, 5f, " ms", { it.jetCameraSmoothingMs }, { s, v -> s.copy(jetCameraSmoothingMs = v) }),
            gameNumber("jetSteerSpeed", "Steering speed", "How quickly the craft follows your lean.",
                "سرعت فرمان", "سرعت تغییر مسیر جت هنگام خم شدن.",
                2.5f..6f, 0.5f, " /s", { it.jetSteerSpeed }, { s, v -> s.copy(jetSteerSpeed = v) }),
            gameNumber("jetObstaclePercent", "Obstacle width", "Share of the flight path blocked by each obstacle.",
                "عرض مانع", "درصدی از مسیر پرواز که با مانع بسته می‌شود.",
                30f..55f, 5f, " %", { it.jetObstaclePercent }, { s, v -> s.copy(jetObstaclePercent = v) }),
            gameNumber("jetArmReachPercent", "Boost arm reach", "How far each hand extends past the shoulder, relative to torso height.",
                "گستره دست برای شتاب", "فاصله هر دست از شانه به نسبت قد بالاتنه.",
                35f..95f, 5f, " %", { it.jetArmReachPercent }, { s, v -> s.copy(jetArmReachPercent = v) }),
            gameNumber("jetSkimPercent", "Wall skim zone", "How far from the center you need to fly to recharge.",
                "محدوده شارژ", "فاصله لازم از مرکز مسیر برای شارژ شدن.",
                55f..85f, 5f, " %", { it.jetSkimPercent }, { s, v -> s.copy(jetSkimPercent = v) }),
            gameNumber("jetRechargeSeconds", "Refill time", "Time beside the wall with arms down to fill an empty tank.",
                "زمان شارژ", "مدت پرواز نزدیک دیوار با دست‌های پایین برای شارژ کامل.",
                0.5f..5f, 0.5f, " s", { it.jetRechargeSeconds }, { s, v -> s.copy(jetRechargeSeconds = v) }),
        )),
        SettingSectionSpec("Penguin Parade", "Penguin Parade", "رژه پنگوئن‌ها", listOf(
            gameNumber("penguinNeutralPercent", "Steady centre", "Ignore small tilts within this percentage of torso height.",
                "حاشیهٔ تعادل", "خم شدن‌های کوچک‌تر از این درصد قد بالاتنه پنگوئن را حرکت نمی‌دهند.",
                0f..12f, 1f, " %", { it.penguinNeutralPercent }, { s, v -> s.copy(penguinNeutralPercent = v) }),
            gameNumber("penguinBoostPercent", "Boost steering", "Extra turning speed after crossing a turquoise speed pad.",
                "شتاب چرخش", "افزایش سرعت چرخش بعد از گذشتن از روی پیکان‌های فیروزه‌ای.",
                5f..80f, 5f, " %", { it.penguinBoostPercent }, { s, v -> s.copy(penguinBoostPercent = v) }),
            gameNumber("penguinBoostSeconds", "Boost time", "How long the extra turning speed lasts.",
                "زمان شتاب", "مدت زمانی که پنگوئن سریع‌تر می‌چرخد.",
                1f..6f, 0.5f, " s", { it.penguinBoostSeconds }, { s, v -> s.copy(penguinBoostSeconds = v) }),
            gameNumber("penguinLeanPercent", "Full steering lean", "Amount of lean needed for maximum steering.",
                "میزان خم شدن کامل", "میزان خم شدن بدن به طرفین برای حداکثر تغییر جهت.",
                15f..60f, 5f, " %", { it.penguinLeanPercent }, { s, v -> s.copy(penguinLeanPercent = v) }),
            gameNumber("penguinTravelSeconds", "Slide travel time", "Higher values give more time to avoid snowbanks.",
                "زمان سر خوردن موانع", "مقدار بیشتر زمان بیشتری برای دوری از توده‌های برف می‌دهد.",
                2f..5f, 0.2f, " s", { it.penguinTravelSeconds }, { s, v -> s.copy(penguinTravelSeconds = v) }),
            gameNumber("penguinSteerSpeed", "Steering speed", "How fast the penguin moves sideways.",
                "سرعت تغییر جهت", "سرعت حرکت پنگوئن به چپ و راست.",
                0.5f..2.5f, 0.1f, " lanes/s", { it.penguinSteerSpeed }, { s, v -> s.copy(penguinSteerSpeed = v) }),
        )),
        SettingSectionSpec("Magic Piano", "Magic Piano", "پیانوی جادویی", listOf(
            gameNumber("pianoEchoNotes", "Echo phrase length", "Listen, then repeat these notes. Zero plays the original chart.",
                "تعداد نت‌های تقلید", "اول گوش کن و بعد همان نت‌ها را بزن. صفر یعنی اجرای معمولی آهنگ.",
                0f..6f, 1f, "", { it.mechanics.pianoEchoNotes.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(pianoEchoNotes = v.roundToInt())) }),
            gameNumber("pianoScreenLeadMs", "Phone timing", "Increase if the notes reach the line after the music. Zero disables compensation.",
                "زمان‌بندی گوشی", "اگر نت دیرتر از آهنگ به خط می‌رسد مقدار را زیاد کن. صفر یعنی بدون جبران.",
                -250f..350f, 10f, " ms", { it.pianoScreenLeadMs.toFloat() }, { s, v -> s.copy(pianoScreenLeadMs = v.roundToInt()) }),
            gameNumber("pianoTvLeadMs", "TV timing", "Increase if the notes arrive late on the TV. Decrease if early.",
                "زمان‌بندی تلویزیون", "اگر نت روی تلویزیون دیر می‌رسد مقدار را بیشتر و اگر زود می‌رسد کمتر کن.",
                -250f..350f, 10f, " ms", { it.pianoTvLeadMs.toFloat() }, { s, v -> s.copy(pianoTvLeadMs = v.roundToInt()) }),
            gameNumber("pianoWindowMs", "Timing window", "Allowed timing error in milliseconds, scaled by song speed.",
                "فرصت ضربه", "خطای زمانی مجاز به میلی‌ثانیه، متناسب با سرعت آهنگ.",
                80f..320f, 10f, " ms", { it.pianoWindowMs.toFloat() }, { s, v -> s.copy(pianoWindowMs = v.roundToInt()) }),
        )),
        SettingSectionSpec("Pearl Quest", "Pearl Quest", "راز مروارید", listOf(
            gameNumber("pearlRoundSeconds", "Chapter length", "Maximum playing time for each stop on the journey.",
                "طول مرحله", "حداکثر زمان هر مرحله از سفر.", 15f..120f, 15f, " s",
                { it.mechanics.pearl.roundSeconds.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(pearl = s.mechanics.pearl.copy(roundSeconds = v.roundToInt()))) }),
            gameNumber("pearlMoves", "Opening shuffle", "Number of exchanges before the route grows harder.",
                "حرکت‌های آغازین", "تعداد جابه‌جایی‌ها در شروع بازی.", 2f..5f, 1f, "",
                { it.mechanics.pearl.moves.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(pearl = s.mechanics.pearl.copy(moves = v.roundToInt()))) }),
            gameNumber("pearlPassMs", "Cup movement", "Time for one exchange at normal speed.",
                "حرکت جام", "زمان یک جابه‌جایی در سرعت معمولی.", 600f..1100f, 50f, " ms",
                { it.mechanics.pearl.passMs.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(pearl = s.mechanics.pearl.copy(passMs = v.roundToInt()))) }),
            gameNumber("pearlLookMs", "First look", "How long the pearl stays visible before hiding.",
                "دیدن مروارید", "زمان دیدن مروارید قبل از پنهان شدن.", 1100f..2200f, 50f, " ms",
                { it.mechanics.pearl.lookMs.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(pearl = s.mechanics.pearl.copy(lookMs = v.roundToInt()))) }),
            gameNumber("pearlCoverMs", "Cup drop", "How quickly the cup covers the pearl.",
                "پوشاندن مروارید", "زمان پایین آمدن جام روی مروارید.", 300f..700f, 20f, " ms",
                { it.mechanics.pearl.coverMs.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(pearl = s.mechanics.pearl.copy(coverMs = v.roundToInt()))) }),
            gameNumber("pearlChoiceMs", "Guess time", "Time to choose a cup once the shuffle stops.",
                "فرصت انتخاب", "زمان انتخاب جام بعد از پایان حرکت‌ها.", 3000f..9000f, 100f, " ms",
                { it.mechanics.pearl.choiceMs.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(pearl = s.mechanics.pearl.copy(choiceMs = v.roundToInt()))) }),
            gameNumber("pearlHoldMs", "Pointing hold", "Keep pointing this long to lock a guess.",
                "مکث دست", "مدت اشاره برای ثبت انتخاب.", 220f..800f, 20f, " ms",
                { it.mechanics.pearl.holdMs.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(pearl = s.mechanics.pearl.copy(holdMs = v.roundToInt()))) }),
            gameNumber("pearlAnswerMs", "Answer reveal", "How long the correct cup stays open.",
                "نمایش پاسخ", "مدت نمایش جام درست.", 1000f..2200f, 50f, " ms",
                { it.mechanics.pearl.answerMs.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(pearl = s.mechanics.pearl.copy(answerMs = v.roundToInt()))) }),
            gameNumber("pearlReach", "Side reach", "Distance from chest center to choose a side, relative to torso length.",
                "دامنهٔ دست", "فاصلهٔ دست از وسط سینه برای انتخاب کناره‌ها به درصد طول بالاتنه.", 45f..90f, 1f, " %",
                { it.mechanics.pearl.reach.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(pearl = s.mechanics.pearl.copy(reach = v.roundToInt()))) }),
            gameNumber("pearlRise", "Hand height", "Raise the wrist this far above the hip, relative to torso length.",
                "ارتفاع دست", "ارتفاع مچ بالای لگن برای انتخاب، به درصد طول بالاتنه.", 40f..85f, 1f, " %",
                { it.mechanics.pearl.rise.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(pearl = s.mechanics.pearl.copy(rise = v.roundToInt()))) }),
        )),
        SettingSectionSpec("Dawnwing", "Dawnwing", "بال سپیده", listOf(
            gameNumber("dawnNeutral", "Resting hand height", "Distance below the shoulders for level flight, as a percentage of torso length.",
                "ارتفاع دست در پرواز صاف", "فاصلهٔ دست‌ها زیر شانه‌ها به درصد طول بالاتنه.", 10f..50f, 1f, " %",
                { it.mechanics.dawn.neutral.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(dawn = s.mechanics.dawn.copy(neutral = v.roundToInt()))) }),
            gameNumber("dawnEffectMs", "Rescue animation", "How long a freed hatchling flies beside you.",
                "زمان پرواز بچه‌اژدها", "مدت نمایش پرواز هر بچه‌اژدهای آزادشده.", 500f..2000f, 50f, " ms",
                { it.mechanics.dawn.effectMs.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(dawn = s.mechanics.dawn.copy(effectMs = v.roundToInt()))) }),
            gameNumber("dawnReach", "Wing reach", "Vertical hand movement as a percentage of torso length.",
                "دامنهٔ بال", "حرکت عمودی دست‌ها به درصد طول بالاتنه.", 80f..160f, 5f, " %",
                { it.mechanics.dawn.reach.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(dawn = s.mechanics.dawn.copy(reach = v.roundToInt()))) }),
            gameNumber("dawnClose", "Hands together", "Hand spacing that fires a spark, in percent of torso length.",
                "نزدیکی دست‌ها", "فاصلهٔ دست‌ها برای شلیک به درصد طول بالاتنه.", 20f..55f, 1f, " %",
                { it.mechanics.dawn.close.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(dawn = s.mechanics.dawn.copy(close = v.roundToInt()))) }),
            gameNumber("dawnOpen", "Spread wings", "Hand spacing to arm the next spark, in percent of torso length.",
                "باز کردن بال‌ها", "فاصلهٔ دست‌ها برای آماده شدن شلیک بعدی به درصد طول بالاتنه.", 60f..130f, 5f, " %",
                { it.mechanics.dawn.open.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(dawn = s.mechanics.dawn.copy(open = v.roundToInt()))) }),
            gameNumber("dawnResponse", "Flight response", "Lower values follow hand height more quickly.",
                "واکنش پرواز", "مقدار کمتر باعث تغییر سریع‌تر ارتفاع می‌شود.", 50f..220f, 10f, " ms",
                { it.mechanics.dawn.response.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(dawn = s.mechanics.dawn.copy(response = v.roundToInt()))) }),
            gameNumber("dawnSpacing", "Cage spacing", "Time between rescue opportunities.",
                "فاصلهٔ قفس‌ها", "زمان بین دو فرصت نجات.", 2.0f..5.0f, .25f, " s",
                { it.mechanics.dawn.spacing }, { s, v -> s.copy(mechanics = s.mechanics.copy(dawn = s.mechanics.dawn.copy(spacing = v))) }),
            gameNumber("dawnApproach", "Crossing time", "Time for a cage or thorn to cross the sky.",
                "زمان عبور", "زمان عبور قفس یا خار از آسمان.", 3.0f..6.5f, .25f, " s",
                { it.mechanics.dawn.approach }, { s, v -> s.copy(mechanics = s.mechanics.copy(dawn = s.mechanics.dawn.copy(approach = v))) }),
            gameNumber("dawnAssist", "Aim assist", "How close a spark must be to curve toward a lock. Zero disables assistance.",
                "کمک نشانه‌گیری", "فاصلهٔ مجاز هدایت جرقه به قفل. صفر یعنی بدون کمک.", 0f..200f, 10f, " px",
                { it.mechanics.dawn.assist.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(dawn = s.mechanics.dawn.copy(assist = v.roundToInt()))) }),
            gameNumber("dawnSpeed", "Spark speed", "Forward speed of a spark.",
                "سرعت جرقه", "سرعت حرکت جرقه به سوی قفل.", 1400f..2600f, 50f, " px/s",
                { it.mechanics.dawn.speed.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(dawn = s.mechanics.dawn.copy(speed = v.roundToInt()))) }),
            gameNumber("dawnMines", "Thorn interval", "One thorn every few cages after the introduction. Zero removes thorns.",
                "فاصلهٔ خارها", "پس از آموزش، هر چند قفس یک خار ظاهر شود. صفر خارها را حذف می‌کند.", 0f..6f, 1f, "",
                { it.mechanics.dawn.mines.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(dawn = s.mechanics.dawn.copy(mines = v.roundToInt()))) }),
            gameNumber("dawnSeals", "Forge locks", "Hits needed to open an armoured cage in the forge.",
                "قفل‌های آهنگری", "تعداد ضربه برای گشودن قفس زرهی در آهنگری.", 1f..2f, 1f, "",
                { it.mechanics.dawn.seals.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(dawn = s.mechanics.dawn.copy(seals = v.roundToInt()))) }),
            gameNumber("dawnDrift", "Cavern sway", "Vertical travel either side of the cage’s centre in the cave.",
                "تاب قفس", "دامنهٔ حرکت عمودی قفس‌های غار.", 0f..125f, 5f, " px",
                { it.mechanics.dawn.drift.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(dawn = s.mechanics.dawn.copy(drift = v.roundToInt()))) }),
            gameNumber("dawnIntro", "Practice cages", "Initial cages without thorns.",
                "قفس‌های تمرین", "تعداد قفس‌های آغازین بدون خار.", 1f..5f, 1f, "",
                { it.mechanics.dawn.intro.toFloat() }, { s, v -> s.copy(mechanics = s.mechanics.copy(dawn = s.mechanics.dawn.copy(intro = v.roundToInt()))) }),
        )),
        SettingSectionSpec("Meteor Shield", "Meteor Shield", "سپر شهاب‌سنگ", listOf(
            gameNumber("meteorTravelSeconds", "Meteor travel time", "How long a meteor takes to reach the base.",
                "زمان رسیدن شهاب‌سنگ", "مدتی که شهاب‌سنگ برای رسیدن به پایگاه نیاز دارد.",
                1.5f..6f, 0.25f, " s", { it.meteorTravelSeconds }, { s, v -> s.copy(meteorTravelSeconds = v) }),
            gameNumber("meteorSpacingSeconds", "Meteor spacing", "Time between incoming meteors.",
                "فاصله شهاب‌سنگ‌ها", "فاصله زمانی بین شهاب‌سنگ‌های ورودی.",
                0.75f..4f, 0.25f, " s", { it.meteorSpacingSeconds }, { s, v -> s.copy(meteorSpacingSeconds = v) }),
            gameNumber("meteorGuardPercent", "Shield movement", "Move each limb this share of a meteor radius to arm its shield. Zero allows stationary blocks.",
                "حرکت سپر", "برای فعال شدن هر سپر، آن عضو را به این درصد از شعاع شهاب‌سنگ حرکت بده. صفر دفاع ثابت را فعال می‌کند.",
                0f..100f, 10f, " %", { it.meteorGuardPercent }, { s, v -> s.copy(meteorGuardPercent = v) }),
            gameNumber("meteorRadiusPercent", "Meteor size", "Meteor radius as a share of the screen height.",
                "اندازه شهاب‌سنگ", "شعاع شهاب‌سنگ به نسبت ارتفاع صفحه.",
                4f..12f, 1f, " %", { it.meteorRadiusPercent }, { s, v -> s.copy(meteorRadiusPercent = v) }),
        )),
        SettingSectionSpec("Zombie Street", "Zombie Street", "خیابان زامبی", listOf(
            gameNumber("zombieTrackingGrace", "Tracking pause delay", "How long to wait for a camera frame before pausing combat.",
                "تأخیر توقف ردیابی", "مدت انتظار برای فریم دوربین پیش از توقف نبرد.",
                0.15f..1f, 0.05f, " s", { it.zombieTrackingGrace }, { s, v -> s.copy(zombieTrackingGrace = v) }),
            gameNumber("zombieHipShiftPercent", "Hip shot", "Shift hips over planted feet by this share of torso height to fire.",
                "شلیک با لگن", "درصد جابه‌جایی لگن نسبت به قد تنه برای شلیک با پاهای ثابت.",
                15f..60f, 5f, " %", { it.zombieHipShiftPercent }, { s, v -> s.copy(zombieHipShiftPercent = v) }),
            gameNumber("zombieKickLiftPercent", "Kick height", "How far one foot must lift from its resting position, relative to torso height.",
                "ارتفاع لگد", "میزان بالا بردن یک پا از حالت عادی نسبت به قد بالاتنه.",
                10f..45f, 1f, " %", { it.zombieKickLiftPercent }, { s, v -> s.copy(zombieKickLiftPercent = v) }),
            gameNumber("zombieKickBufferMs", "Kick before reload ends", "Keep one aimed kick for this long as the gun finishes reloading. Zero turns it off.",
                "لگد آخر خشاب‌گذاری", "تا این مدت پیش از پایان پر کردن خشاب، یک لگد برای شلیک نگه داشته می‌شود. صفر خاموشش می‌کند.",
                0f..500f, 25f, " ms", { it.mechanics.zombieKickBufferMs.toFloat() },
                { s, v -> s.copy(mechanics = s.mechanics.copy(zombieKickBufferMs = v.roundToInt())) }),
            gameNumber("zombieKickConfirmSeconds", "Kick confirmation", "Confirmation time for a lift. A knee and ankle rising together can confirm a fast kick.",
                "تأیید لگد", "زمان تأیید بالا آمدن پا. حرکت هم‌زمان زانو و مچ می‌تواند لگد سریع را زودتر تأیید کند.",
                0.04f..0.20f, 0.01f, " s", { it.zombieKickConfirmSeconds }, { s, v -> s.copy(zombieKickConfirmSeconds = v) }),
            gameNumber("zombieKickWindowSeconds", "Close-range kick window", "How soon before contact a kick can hit a zombie without using ammo.",
                "بازه لگد از نزدیک", "چه مدتی پیش از برخورد می‌توان بدون مصرف فشنگ با لگد به زامبی ضربه زد.",
                0.5f..2f, 0.1f, " s", { it.zombieKickWindowSeconds }, { s, v -> s.copy(zombieKickWindowSeconds = v) }),
            gameNumber("zombieKicksToDefeat", "Kicks to defeat", "Maximum close-range kicks needed to defeat any zombie.",
                "تعداد لگد برای شکست", "حداکثر تعداد لگد نزدیک برای از پای درآوردن هر زامبی.",
                1f..2f, 1f, "", { it.zombieKicksToDefeat.toFloat() }, { s, v -> s.copy(zombieKicksToDefeat = v.roundToInt()) }),
            gameNumber("zombieKickRecoilSeconds", "Kick knockback", "How much approach time a zombie loses when a kick pushes it backward.",
                "عقب‌رانی لگد", "میزان زمانی که زامبی با ضربه لگد به عقب رانده می‌شود.",
                0.10f..0.5f, 0.05f, " s", { it.zombieKickRecoilSeconds }, { s, v -> s.copy(zombieKickRecoilSeconds = v) }),
            gameNumber("zombieStaggerSeconds", "Stagger time", "How long kicks and hits on heavies interrupt an approaching zombie.",
                "زمان گیج شدن", "مدتی که لگد و ضربه، حرکت زامبی‌های سنگین را متوقف می‌کند.",
                0.2f..1.2f, 0.1f, " s", { it.zombieStaggerSeconds }, { s, v -> s.copy(zombieStaggerSeconds = v) }),
            gameNumber("zombieReserve", "Spare shells", "Shells available at the start of each level.",
                "فشنگ‌های ذخیره", "تعداد فشنگ‌های موجود در آغاز هر مرحله.",
                4f..24f, 1f, "", { it.zombieReserve.toFloat() }, { s, v -> s.copy(zombieReserve = v.roundToInt()) }),
            gameNumber("zombieReloadSeconds", "Reload time", "Time the shotgun takes to finish loading.",
                "زمان پر کردن خشاب", "مدت زمان لازم برای پر شدن شاتگان.",
                0.5f..2.5f, 0.05f, " s", { it.zombieReloadSeconds }, { s, v -> s.copy(zombieReloadSeconds = v) }),
            gameNumber("zombieReloadLiftPercent", "Reload jump sensitivity", "Foot lift needed to reload, relative to torso height. Lower values detect smaller hops.",
                "حساسیت پرش پر کردن خشاب", "میزان بلند شدن پا برای پر کردن خشاب نسبت به قد بالاتنه. مقدار کمتر پرش‌های کوچک‌تر را تشخیص می‌دهد.",
                4f..30f, 1f, " %", { it.zombieReloadLiftPercent }, { s, v -> s.copy(zombieReloadLiftPercent = v) }),
            gameNumber("zombieMarketPracticeSeconds", "Grocery warm-up", "Practice before hits can cost hearts in the grocery store.",
                "تمرین سوپرمارکت", "چند ثانیه در شروع مرحلهٔ چهارم برخوردها قلب کم نکنند.",
                0f..60f, 5f, " s", { it.zombieMarketPracticeSeconds.toFloat() }, { s, v -> s.copy(zombieMarketPracticeSeconds = v.roundToInt()) }),
            gameNumber("zombieWaveSize", "Zombies per group", "Later waves can stack up to three zombies on each side. The opening wave has up to four.",
                "تعداد زامبی در هر موج", "موج‌های بعدی می‌توانند تا سه زامبی در هر طرف داشته باشند. موج اول حداکثر چهار زامبی دارد.",
                3f..8f, 1f, "", { it.zombieWaveSize.toFloat() }, { s, v -> s.copy(zombieWaveSize = v.roundToInt()) }),
            gameNumber("zombieBreakSeconds", "Supply break", "Extra time between groups to collect shells and reload.",
                "استراحت تدارکات", "زمان اضافه بین موج‌ها برای جمع‌آوری فشنگ و پر کردن سلاح.",
                2f..7f, 0.5f, " s", { it.zombieBreakSeconds }, { s, v -> s.copy(zombieBreakSeconds = v) }),
            gameNumber("zombieCrateShells", "Shells per supply crate", "Spare shells collected when you step into the crate lane.",
                "فشنگ هر جعبه تدارکات", "تعداد فشنگ‌هایی که با رفتن به لاین جعبه دریافت می‌کنید.",
                4f..12f, 1f, "", { it.zombieCrateShells.toFloat() }, { s, v -> s.copy(zombieCrateShells = v.roundToInt()) }),
            gameNumber("zombieWarningSeconds", "Attack warning", "How early the zombie winds up and shows its attack warning.",
                "هشدار حمله", "چقدر زودتر زامبی برای حمله آماده شده و هشدار می‌دهد.",
                0.4f..1.5f, 0.05f, " s", { it.zombieWarningSeconds }, { s, v -> s.copy(zombieWarningSeconds = v) }),
            gameNumber("zombieHoldoutSeconds", "Indoor exit holdout", "Maximum time defending the exit, up to a third of the level.",
                "زمان دفاع از خروجی داخلی", "حداکثر زمان دفاع از درِ خروجی (تا یک‌سوم مرحله).",
                5f..30f, 1f, " s", { it.zombieHoldoutSeconds.toFloat() }, { s, v -> s.copy(zombieHoldoutSeconds = v.roundToInt()) }),
            gameNumber("zombieApproachSeconds", "Approach time", "Time from the alley to screen contact at the start of the round.",
                "زمان نزدیک شدن زامبی", "مدت حرکت زامبی از کوچه تا رسیدن به صفحه در ابتدای دور.",
                3f..12f, 0.5f, " s", { it.zombieApproachSeconds }, { s, v -> s.copy(zombieApproachSeconds = v) }),
            gameNumber("zombieIntervalSeconds", "Time between arrivals", "Spacing of zombies at the start of the round.",
                "فاصله ورود زامبی‌ها", "فاصله زمانی بین ظاهر شدن زامبی‌ها در ابتدای دور.",
                1.5f..8f, 0.1f, " s", { it.zombieIntervalSeconds }, { s, v -> s.copy(zombieIntervalSeconds = v) }),
            gameNumber("zombieFinalSpeed", "Final street speed", "How much faster arrivals and approaches become by the end.",
                "سرعت نهایی خیابان", "میزان افزایش سرعت ورود و حرکت زامبی‌ها در پایان دور.",
                1f..2f, 0.1f, "×", { it.zombieFinalSpeed }, { s, v -> s.copy(zombieFinalSpeed = v) }),
            gameNumber("zombiePulseSeconds", "Light pulse travel", "Time for a pulse to travel the full depth of the road.",
                "زمان حرکت شلیک", "مدت حرکت موج نور شلیک در طول خیابان.",
                0.15f..0.65f, 0.01f, " s", { it.zombiePulseSeconds }, { s, v -> s.copy(zombiePulseSeconds = v) }),
            gameNumber("zombieAimLockPercent", "Aim stability", "How far you can drift toward the middle while keeping an alley selected.",
                "پایداری نشانه‌گیری", "میزان جابه‌جایی مجاز به سمت مرکز بدون تغییر مسیر انتخاب‌شده.",
                0f..25f, 1f, " %", { it.zombieAimLockPercent }, { s, v -> s.copy(zombieAimLockPercent = v) }),
            gameNumber("zombieFallSeconds", "Fall duration", "How long the topple lasts after a finishing hit.",
                "زمان افتادن زامبی", "مدت افتادن زامبی بعد از ضربهٔ آخر.",
                0.24f..0.80f, 0.04f, " s", { it.mechanics.zombieFallSeconds }, { s, v -> s.copy(mechanics = s.mechanics.copy(zombieFallSeconds = v)) }),
            gameNumber("zombieStrideSeconds", "Zombie stride", "Time for two steps at the starting pace. Arrival times stay the same.",
                "زمان گام زامبی", "زمان دو قدم با سرعت شروع بازی. زمان رسیدن زامبی تغییر نمی‌کند.",
                0.75f..1.6f, 0.05f, " s", { it.mechanics.zombieStrideSeconds }, { s, v -> s.copy(mechanics = s.mechanics.copy(zombieStrideSeconds = v)) }),
            gameNumber("zombieWalkSpeed", "Walking speed", "Camera speed on the street, in the hotel, on the bridge and through the aisles.",
                "سرعت قدم زدن", "سرعت حرکت در خیابان، هتل، روی پل و بین قفسه‌ها.",
                0.6f..4.2f, 0.2f, " m/s", { it.zombieWalkSpeed }, { s, v -> s.copy(zombieWalkSpeed = v) }),
            gameNumber("zombieShake", "Impact shake", "Strength of camera shake on contact. Zero turns it off.",
                "لرزش برخورد", "شدت لرزش تصویر هنگام برخورد. عدد صفر آن را خاموش می‌کند.",
                0f..24f, 1f, " px", { it.zombieShake }, { s, v -> s.copy(zombieShake = v) }),
            gameNumber("zombieBonusEveryBreaks", "Heart & shield drops", "Every this many supply breaks, a heart (if you are missing one) or a shield waits on the side opposite the ammo crate. 0 turns them off.",
                "ظاهر شدن قلب و سپر", "هر چند استراحت تدارکات یک قلب (اگر قلبی کم دارید) یا سپر در سمت مقابل جعبه فشنگ ظاهر شود. ۰ آن را خاموش می‌کند.",
                0f..4f, 1f, " breaks", { it.zombieBonusEveryBreaks.toFloat() }, { s, v -> s.copy(zombieBonusEveryBreaks = v.roundToInt()) }),
            gameNumber("zombieShieldHits", "Shield strength", "How many zombie hits one shield blocks before it breaks.",
                "استحکام سپر", "تعداد ضربه‌های زامبی که یک سپر پیش از شکستن دفع می‌کند.",
                1f..5f, 1f, " hits", { it.zombieShieldHits.toFloat() }, { s, v -> s.copy(zombieShieldHits = v.roundToInt()) }),
        )),
        SettingSectionSpec("Duck Pond", "Duck Pond", "برکه اردک‌ها", listOf(
            gameNumber("duckChainInterval", "Precision bonus", "Every Nth consecutive tag earns two points. Set to zero to disable.",
                "پاداش دقت", "هر چند برخورد پیاپی دو امتیاز بدهد. صفر یعنی خاموش.",
                0f..8f, 1f, "", { it.duckChainInterval.toFloat() }, { s, v -> s.copy(duckChainInterval = v.roundToInt()) }),
            gameNumber("duckShotsPerPass", "Shots per target", "Bubble shots available on each Medium or Hard pass. Hard removes one.",
                "تیر برای هر هدف", "تعداد شلیک حبابی در هر عبور در حالت متوسط یا سخت. حالت سخت یکی کمتر می‌دهد.",
                2f..6f, 1f, "", { it.duckShotsPerPass.toFloat() }, { s, v -> s.copy(duckShotsPerPass = v.roundToInt()) }),
            gameNumber("duckTrafficInterval", "Aircraft crossing interval", "Time between protected aircraft, measured in duck flight times.",
                "فاصله عبور هواپیماها", "فاصله زمانی بین عبور هواپیماهای محافظت‌شده بر حسب زمان پرواز اردک.",
                2f..8f, 1f, " flights", { it.duckTrafficInterval.toFloat() }, { s, v -> s.copy(duckTrafficInterval = v.roundToInt()) }),
            gameNumber("duckFinalSpeed", "Final bird speed", "Flight speed at the end of the round compared with the first bird.",
                "سرعت نهایی پرندگان", "سرعت پرواز در پایان دور نسبت به اولین پرنده.",
                1f..2f, 0.1f, "×", { it.duckFinalSpeed }, { s, v -> s.copy(duckFinalSpeed = v) }),
            gameNumber("duckMaxDogs", "Birds per flock", "Largest flock later in the round. Each round starts with one bird.",
                "تعداد پرنده در دسته", "بزرگ‌ترین دسته پرندگان در ادامه دور. هر دور با یک پرنده شروع می‌شود.",
                1f..3f, 1f, "", { it.duckMaxBirds.toFloat() }, { s, v -> s.copy(duckMaxBirds = v.roundToInt()) }),
            gameNumber("duckImpactShake", "Impact shake", "Camera movement on screen contact. Set to zero to turn it off.",
                "لرزش برخورد", "تکان دوربین هنگام برخورد با صفحه. عدد صفر آن را خاموش می‌کند.",
                0f..24f, 2f, " px", { it.duckImpactShake }, { s, v -> s.copy(duckImpactShake = v) }),
            gameNumber("duckImpactScale", "Float size at impact", "Size compared with the float at the far bank.",
                "اندازه شناور هنگام برخورد", "اندازه شناور هنگام برخورد نسبت به ساحل دور.",
                2f..3f, 0.25f, "×", { it.duckImpactScale }, { s, v -> s.copy(duckImpactScale = v) }),
            gameNumber("duckRollTurns", "Float rotation", "Full turns the fishing float makes during an approach.",
                "چرخش شناور", "تعداد چرخش کامل شناور ماهیگیری هنگام نزدیک شدن.",
                0f..2f, 0.25f, " turns", { it.duckRollTurns }, { s, v -> s.copy(duckRollTurns = v) }),
            gameNumber("duckBalloonInterval", "Incoming obstacle interval", "On Medium and Hard, a float, goose or frog approaches every Nth wave.",
                "فاصله موانع نزدیک‌شونده", "در حالت متوسط و سخت، هر چند موج یک شناور، غاز یا قورباغه نزدیک می‌شود.",
                2f..8f, 1f, " targets", { it.duckBalloonInterval.toFloat() }, { s, v -> s.copy(duckBalloonInterval = v.roundToInt()) }),
            gameNumber("duckFlightSeconds", "Duck flight time", "Time to tag a duck before it escapes.",
                "زمان پرواز اردک", "مدت فرصت برای نشانه‌گیری اردک پیش از فرار.",
                2f..8f, 0.5f, " s", { it.duckFlightSeconds }, { s, v -> s.copy(duckFlightSeconds = v) }),
            gameNumber("duckHoldSeconds", "Bubble travel time", "Time for a bubble to reach the sight. Longer travel makes its path easier to follow.",
                "زمان حرکت حباب", "زمان رسیدن حباب به نشانه‌گر. زمان بیشتر دنبال کردن مسیر را آسان‌تر می‌کند.",
                0.15f..1.05f, 0.05f, " s", { it.duckHoldSeconds }, { s, v -> s.copy(duckHoldSeconds = v) }),
        )),
        SettingSectionSpec("Duck Pond controls & shared aim width", "Duck Pond controls & shared aim width", "کنترل‌های برکه اردک‌ها و پهنای نشانه‌گیری", listOf(
            gameNumber("duckKickPercent", "Kick height", "How far to lift one foot above the other to fire, relative to torso height.",
                "ارتفاع لگد شلیک", "میزان بالا بردن یک پا بالاتر از پای دیگر برای شلیک نسبت به قد بالاتنه.",
                10f..45f, 1f, " %", { it.duckKickPercent }, { s, v -> s.copy(duckKickPercent = v) }),
            gameNumber("duckBumpPercent", "Hip bump distance", "How far to move your hips sideways over planted feet to fire, relative to torso height.",
                "فاصله ضربه با لگن", "میزان حرکت جانبی لگن روی پاهای ثابت برای شلیک نسبت به قد بالاتنه.",
                10f..45f, 1f, " %", { it.duckBumpPercent }, { s, v -> s.copy(duckBumpPercent = v) }),
            gameNumber("duckMiddlePercent", "Middle row height", "A wider band makes the middle row easier to aim at.",
                "ارتفاع ردیف میانی", "نوار پهن‌تر نشانه‌گیری روی ردیف میانی را آسان‌تر می‌کند.",
                14f..44f, 2f, " %", { it.duckMiddlePercent }, { s, v -> s.copy(duckMiddlePercent = v) }),
            gameNumber("duckCenterPercent", "Center aiming width", "A wider center takes more sideways reach to select an outer zone.",
                "پهنای ناحیه مرکز", "مرکز پهن‌تر برای انتخاب نواحی کناری نیاز به حرکت بیشتری دارد.",
                20f..70f, 2f, " %", { it.duckCenterPercent }, { s, v -> s.copy(duckCenterPercent = v) }),
        )),
    )
    val sceneryOpacityPercent = NumberSpec(
        "sceneryOpacityPercent",
        "Scenery opacity",
        "How solid game backgrounds and videos look. Lower values let your camera picture show through and make the skeletons stand out, like Fruit Punch.",
        40f, 100f, 5f, enUnit = " %",
        faLabel = "شفافیت پس‌زمینه بازی",
        faHelp = "میزان غلظت صحنه و ویدیوهای بازی. مقدار کمتر تصویر دوربین را نمایان می‌کند و اسکلت بازیکنان را خواناتر می‌سازد.",
        read = { it.sceneryOpacityPercent.toFloat() },
        write = { s, v -> s.copy(sceneryOpacityPercent = v.roundToInt()) },
    )
    val display = listOf(cameraBrightnessPercent, skeletonOpacityPercent, sceneryOpacityPercent)
    val audio = listOf(
        gameNumber("musicVolumePercent", "Music volume", "Background tracks and rhythm accompaniment.",
            "صدای موسیقی", "میزان صدای موسیقی پس‌زمینه و ریتم بازی‌ها.",
            0f..100f, 5f, " %", { it.musicVolumePercent }, { s, v -> s.copy(musicVolumePercent = v) }),
        gameNumber("effectsVolumePercent", "Effects volume", "Countdown, actions, and win or loss sounds.",
            "صدای افکت‌ها", "صدای شمارش معکوس، حرکات، برد و باخت.",
            0f..100f, 5f, " %", { it.effectsVolumePercent }, { s, v -> s.copy(effectsVolumePercent = v) }),
        gameNumber("voiceVolumePercent", "Voice coach volume", "Spoken Persian & English cues for countdowns, game feedback, and safety alerts.",
            "صدای گوینده", "صدای فارسی و انگلیسی برای شمارش معکوس، راهنمای بازی‌ها و هشدارهای ایمنی.",
            0f..100f, 5f, " %", { it.voiceVolumePercent }, { s, v -> s.copy(voiceVolumePercent = v) }),
    )
    val menuLeftReach = gameNumber(
        "menuLeftReachPercent",
        "Left arm reach (back / previous)",
        "How far to hold your left arm out past your shoulder to go back or browse previous options (difficulty, songs, runners), relative to torso height. Lower is more sensitive.",
        "گستره دست چپ (بازگشت / قبلی)",
        "میزان باز کردن دست چپ به کنار برای بازگشت یا گزینه قبلی نسبت به قد بالاتنه. مقدار کمتر حساس‌تر است.",
        25f..75f, 5f, " %", { it.menuLeftReachPercent }, { s, v -> s.copy(menuLeftReachPercent = v) },
    )
    val menuRightReach = gameNumber(
        "menuRightReachPercent",
        "Right arm reach (next)",
        "How far to hold your right arm out past your shoulder to browse next options (difficulty, songs, runners), relative to torso height. Lower is more sensitive.",
        "گستره دست راست (بعدی)",
        "میزان باز کردن دست راست به کنار برای گزینه بعدی نسبت به قد بالاتنه. مقدار کمتر حساس‌تر است.",
        25f..75f, 5f, " %", { it.menuRightReachPercent }, { s, v -> s.copy(menuRightReachPercent = v) },
    )
    val gestureMenu = listOf(
        menuLeftReach,
        menuRightReach,
        gameNumber("menuCenterWidthPercent", "Menu control area", "Width of the area centered on the screen that can control the game menu.",
            "ناحیه کنترل منو", "پهنای بخش میانی صفحه که می‌تواند منوی بازی را کنترل کند.",
            20f..60f, 5f, " %", { it.menuCenterWidthPercent }, { s, v -> s.copy(menuCenterWidthPercent = v) }),
        gameNumber("menuGridNeutralSeconds", "Hands-down time", "How long to rest your hands before pointing at a game card.",
            "زمان پایین بودن دست‌ها", "مدت پایین نگه داشتن دست‌ها پیش از اشاره به کارت بازی.",
            0.1f..0.6f, 0.02f, " s", { it.menuGridNeutralSeconds }, { s, v -> s.copy(menuGridNeutralSeconds = v) }),
        gameNumber("menuGridHoldSeconds", "Point to open time", "How long to keep pointing at a game card to open it. Longer stops a passing arm from opening a game.",
            "زمان اشاره برای باز کردن بازی", "مدت اشاره به کارت بازی برای باز کردن آن. زمان بیشتر از باز شدن تصادفی جلوگیری می‌کند.",
            0.6f..3f, 0.1f, " s", { it.menuGridHoldSeconds }, { s, v -> s.copy(menuGridHoldSeconds = v) }),
        gameNumber("menuGridColumnPercent", "Game grid column width", "How far to point left or right, relative to torso height, to pick a game in the left or right column. Wider takes more reach.",
            "پهنای ستون‌های شبکه بازی", "میزان اشاره به چپ یا راست نسبت به قد بالاتنه برای انتخاب ستون کناری.",
            20f..70f, 2f, " %", { it.menuGridColumnPercent }, { s, v -> s.copy(menuGridColumnPercent = v) }),
        gameNumber("menuGridRowPercent", "Game grid row height", "How far to point up or down, relative to torso height, to pick a game in the top or bottom row. Wider takes more reach.",
            "ارتفاع ردیف‌های شبکه بازی", "میزان اشاره به بالا یا پایین نسبت به قد بالاتنه برای انتخاب ردیف بالا یا پایین.",
            14f..44f, 2f, " %", { it.menuGridRowPercent }, { s, v -> s.copy(menuGridRowPercent = v) }),
        gameNumber("menuGridAimTolerancePercent", "Pointing tolerance", "How far your hand can wobble at a card edge, as a percentage of torso height.",
            "تلورانس اشاره", "میزان لرزش مجاز دست در لبه کارت، به درصدی از قد بالاتنه.",
            0f..12f, 1f, " %", { it.menuGridAimTolerancePercent }, { s, v -> s.copy(menuGridAimTolerancePercent = v) }),
        gameNumber("menuGridScrollReachPercent", "Grid scroll arm reach", "How far to hold your left or right arm out sideways, relative to torso height, to scroll the game grid.",
            "گستره دست برای پیمایش شبکه", "میزان باز کردن دست چپ یا راست به کنار برای ورق زدن صفحه بازی‌ها.",
            55f..105f, 5f, " %", { it.menuGridScrollReachPercent }, { s, v -> s.copy(menuGridScrollReachPercent = v) }),
        gameNumber("menuGridScrollHoldSeconds", "Grid scroll hold time", "How long to hold your left or right arm out to scroll the game grid by one column.",
            "زمان نگه داشتن برای پیمایش", "مدت باز نگه داشتن دست به کنار برای جابه‌جایی یک ستون در شبکه بازی‌ها.",
            0.3f..1.5f, 0.05f, " s", { it.menuGridScrollHoldSeconds }, { s, v -> s.copy(menuGridScrollHoldSeconds = v) }),
        gameNumber("menuGridScrollCooldownSeconds", "Grid scroll repeat pause", "Pause between columns while you keep holding your arm out to scroll.",
            "مکث بین پیمایش پیوسته", "وقفه بین جابه‌جایی ستون‌ها وقتی دست را باز نگه داشته‌اید.",
            0.2f..1.2f, 0.05f, " s", { it.menuGridScrollCooldownSeconds }, { s, v -> s.copy(menuGridScrollCooldownSeconds = v) }),
        gameNumber("exitPoseTolerancePercent", "Exit pose tolerance", "How much crossed wrists can overlap or vary in height during the X gesture.",
            "انعطاف حرکت خروج", "میزان اختلاف ارتفاع مجاز مچ دست‌ها هنگام حرکت ضربدر (X).",
            0f..15f, 1f, " %", { it.exitPoseTolerancePercent }, { s, v -> s.copy(exitPoseTolerancePercent = v) }),
        gameNumber("menuHoldSeconds", "Gesture hold time", "How long to hold a menu gesture to go back, start, or replay.",
            "زمان نگه داشتن حرکت منو", "مدت نگه داشتن حرکت دست برای بازگشت، شروع یا تکرار بازی.",
            0.4f..2f, 0.1f, " s", { it.menuHoldSeconds }, { s, v -> s.copy(menuHoldSeconds = v) }),
        gameNumber("menuReachPercent", "Raise-hand reach", "How high to raise your hand to start or replay. Lower values require less movement.",
            "ارتفاع بالا بردن دست", "ارتفاع لازم بالا بردن دست برای شروع یا تکرار. مقدار کمتر حرکت کمتری می‌خواهد.",
            25f..75f, 5f, " %", { it.menuReachPercent }, { s, v -> s.copy(menuReachPercent = v) }),
        gameNumber("menuRaiseGraceSeconds", "Raised hand tracking gap", "How long to keep a start or replay hold when the camera briefly loses the raised hand.",
            "مهلت قطع ردیابی دست بالا", "مدت حفظ پیشرفت شروع یا تکرار در صورت گم شدن لحظه‌ای دست بالا رفته.",
            0.15f..1.0f, 0.05f, " s", { it.menuRaiseGraceSeconds }, { s, v -> s.copy(menuRaiseGraceSeconds = v) }),
        gameNumber("menuTrackingGraceSeconds", "Gesture tracking gap", "How long the menu accepts a gap between camera poses before restarting the hold.",
            "مهلت وقفه ردیابی حرکت", "مدت پذیرش وقفه کوتاه در ردیابی پیش از ریست شدن حرکت منو.",
            0.15f..1.0f, 0.05f, " s", { it.menuTrackingGraceSeconds }, { s, v -> s.copy(menuTrackingGraceSeconds = v) }),
        gameNumber("exitHoldSeconds", "Exit hold time", "How long to hold crossed arms (X) over your chest to exit a game back to the menu.",
            "زمان نگه داشتن برای خروج", "مدت ضربدری نگه داشتن دست‌ها (X) روی سینه برای خروج از بازی به منو.",
            1.5f..5f, 0.5f, " s", { it.exitHoldSeconds }, { s, v -> s.copy(exitHoldSeconds = v) }),
    )
    val goals = listOf(
        NumberSpec(
            "mistakeLimit",
            "Mistakes allowed",
            "Collisions in Trail Dash, snowbanks in Penguin Parade, or hits to the moon base.",
            1f, 10f, 1f,
            faLabel = "تعداد خطاهای مجاز (قلب‌ها)",
            faHelp = "تعداد برخوردهای مجاز در مسیر دویدن، برف‌توده‌ها یا برخورد به پایگاه ماه.",
            read = { it.mistakeLimit.toFloat() }, write = { s, v -> s.copy(mistakeLimit = v.roundToInt()) },
        ),
        NumberSpec(
            "hazardPracticeSeconds",
            "Practice before mistakes count",
            "Warm-up time in games with mistakes. Short rounds use at most half their time for practice.",
            0f, 60f, 5f, enUnit = " s",
            faLabel = "زمان تمرین پیش از ثبت خطا",
            faHelp = "زمان گرم‌کردن در بازی‌های دارای قلب. در دورهای کوتاه حداکثر نیمی از زمان برای تمرین است.",
            read = { it.hazardPracticeSeconds.toFloat() },
            write = { s, v -> s.copy(hazardPracticeSeconds = v.roundToInt()) },
        ),
        NumberSpec(
            "playerReturnSeconds",
            "Time to return",
            "How long a paused round waits for a required player when it has a tracking timeout.",
            3f, 30f, 1f, enUnit = " s",
            faLabel = "فرصت بازگشت بازیکن",
            faHelp = "مدت انتظار بازی متوقف‌شده برای بازگشت بازیکن هنگام فعال بودن مهلت ردیابی.",
            read = { it.playerReturnSeconds.toFloat() },
            write = { s, v -> s.copy(playerReturnSeconds = v.roundToInt()) },
        ),
    ) + GoalSetting.entries.filterNot { it == GoalSetting.TRAIL_DASH }.map { it.spec }
    val taekwondo = listOf(
        poseTolerancePercent,
        gameNumber("taekwondoHoldSeconds", "Stance hold", "Time in the correct stance to complete a hold.",
            "زمان حفظ حالت", "مدت لازم برای حفظ حالت درست بدن.",
            1f..8f, 0.5f, " s", { it.taekwondoHoldSeconds }, { s, v -> s.copy(taekwondoHoldSeconds = v) }),
        gameNumber("taekwondoPracticeSeconds", "Practice time", "Maximum time for everyone to finish each technique.",
            "زمان تمرین", "حداکثر زمان برای تمام کردن هر حرکت توسط بازیکنان حاضر.",
            20f..60f, 5f, " s", { it.taekwondoPracticeSeconds }, { s, v -> s.copy(taekwondoPracticeSeconds = v) }),
        NumberSpec(
            "taekwondoRepsPerMove",
            "Strikes per move",
            "Clean kicks, blocks, or punches required to master each Taekwondo technique.",
            2f, 8f, 1f,
            faLabel = "تعداد ضربه برای هر تکنیک",
            faHelp = "تعداد لگد، دفاع یا مشت صحیح لازم برای تکمیل هر تکنیک تکواندو.",
            read = { it.taekwondoRepsPerMove.toFloat() }, write = { s, v -> s.copy(taekwondoRepsPerMove = v.roundToInt()) },
        ),
        NumberSpec(
            "taekwondoDemoSeconds",
            "Technique demo time",
            "Seconds to watch the 3-step coach breakdown before practicing each move.",
            2f, 10f, 1f, enUnit = " s",
            faLabel = "زمان نمایش آموزشی تکنیک",
            faHelp = "مدت مشاهده آموزش سه‌مرحله‌ای مربی پیش از تمرین هر تکنیک.",
            read = { it.taekwondoDemoSeconds.toFloat() }, write = { s, v -> s.copy(taekwondoDemoSeconds = v.roundToInt()) },
        ),
    )
    val idleAutoCloseMinutes = NumberSpec(
        "idleAutoCloseMinutes",
        "Auto-close when idle",
        "Closes the app to save battery and cool the phone after this many minutes without playing a game. Set to Off to stay open.",
        0f, 30f, 1f, enUnit = " min", enZeroLabel = "Off",
        faLabel = "بستن خودکار در حالت بیکار",
        faHelp = "پس از این تعداد دقیقه بدون بازی، برنامه برای حفظ باتری و خنک ماندن گوشی بسته می‌شود. روی خاموش بگذارید تا باز بماند.",
        read = { it.idleAutoCloseMinutes.toFloat() },
        write = { s, v -> s.copy(idleAutoCloseMinutes = v.roundToInt()) },
    )
    val power = listOf(cameraFps, cameraDarkIso, maxPictureFps, trailDetailLines, idleAutoCloseMinutes)
    /** The phone's own screen while a TV shows the game: with [AppSettings.phoneRestsOnTv] and without. */
    val phoneOnTv = listOf(phoneRestSeconds, tvPreviewFps)
    val all = playZone + closestFeet + playerLossTolerance + tracking + round + bubblePop + taekwondo + trailDash + partyGames.flatMap { it.specs } + goals + gestureMenu + display + audio + power + phoneOnTv
}

/** All validation problems, or an empty list when the settings are usable. */
fun AppSettings.validationErrors(): List<String> = SettingSpecs.all.mapNotNull { it.validate(it.read(this)) }
