package com.activekids.settings

import kotlin.math.roundToInt

enum class CameraChoice(val label: String) {
    REAR_WIDEST("Rear, widest (ultrawide)"),
    REAR("Rear, main"),
    FRONT("Front"),
}

enum class AnalysisResolution(val label: String, val width: Int, val height: Int) {
    SD("640×480 (faster)", 640, 480),
    HD("1280×720 (sharper on TV)", 1280, 720),
}

enum class PoseBackend(val label: String) {
    MEDIAPIPE("MediaPipe BlazePose (33-pt)"),
    YOLO26_LITERT("YOLO26-Pose LiteRT (Multi-player NPU)"),
}

enum class PoseModel(val label: String, val assetName: String) {
    LITE("Lite (fastest)", "pose_landmarker_lite.task"),
    FULL("Full (more accurate)", "pose_landmarker_full.task"),
    HEAVY("Heavy (highest accuracy)", "pose_landmarker_heavy.task"),
}

enum class Processor(val label: String) {
    NPU("NPU (Tensor / AI)"),
    GPU("GPU"),
    CPU("CPU"),
}

enum class YogaDuration(val label: String, val minutes: Int) {
    MIN_15("15 min", 15),
    MIN_20("20 min", 20),
    MIN_30("30 min", 30),
}

enum class WorkoutDuration(val label: String, val minutes: Int) {
    MIN_10("10 min", 10),
    MIN_15("15 min", 15),
    MIN_20("20 min", 20),
    MIN_30("30 min", 30),
}

enum class TaekwondoBelt(val label: String, val shortLabel: String, val accentColor: Int) {
    ALL_BELTS("All Belts (Full Dojo)", "All Belts", 0xFFF59E0B.toInt()),
    WHITE_BELT("White Belt — Basics", "White", 0xFFE2E8F0.toInt()),
    YELLOW_BELT("Yellow Belt — Core Kicks", "Yellow", 0xFFFACC15.toInt()),
    BLUE_BELT("Blue Belt — Power Kicks", "Blue", 0xFF38BDF8.toInt()),
}

enum class GameDifficulty(
    val label: String,
    val shortLabel: String,
    val accentColor: Int,
    val goalMultiplier: Float,
) {
    EASY("Easy", "Easy", 0xFF4ADE80.toInt(), 0.75f),
    MEDIUM("Medium", "Medium", 0xFF38BDF8.toInt(), 1.0f),
    HARD("Hard", "Hard", 0xFFFB7185.toInt(), 1.35f);

    fun offset(delta: Int): GameDifficulty = entries[(ordinal + delta).mod(entries.size)]
}

enum class LimbInputMode(val label: String, val shortLabel: String) {
    HANDS_FEET_BUTT("Hands, Feet & Butt", "All"),
    HANDS_AND_FEET("Hands & Feet", "H + F"),
    HANDS_ONLY("Hands Only", "Hands"),
    FEET_ONLY("Feet Only", "Feet"),
    BUTT_ONLY("Butt Only!", "Butt Only");

    val usesHands: Boolean get() = this == HANDS_FEET_BUTT || this == HANDS_AND_FEET || this == HANDS_ONLY
    val usesFeet: Boolean get() = this == HANDS_FEET_BUTT || this == HANDS_AND_FEET || this == FEET_ONLY
    val usesButt: Boolean get() = this == HANDS_FEET_BUTT || this == BUTT_ONLY
}

/** Every tunable that changes how the app behaves. Defaults live here; the Settings screen edits them. */
data class AppSettings(
    val camera: CameraChoice = CameraChoice.REAR_WIDEST,
    val resolution: AnalysisResolution = AnalysisResolution.HD,
    val poseBackend: PoseBackend = PoseBackend.MEDIAPIPE,
    val model: PoseModel = PoseModel.FULL,
    val processor: Processor = Processor.GPU,
    val maxPlayers: Int = 3,
    val detectionDepthPercent: Int = 65,
    val closestDepthPercent: Int = 20,
    val playerJoinZonePercent: Int = 60,
    val pauseWhenTooClose: Boolean = true,
    val pauseWhenPlayerLeaves: Boolean = true,
    val prioritizeSmallerBodies: Boolean = true,
    val showPlayerDividerLines: Boolean = true,
    val showDepthZoneGuides: Boolean = true,
    val detectionConfidence: Float = 0.5f,
    val trackingConfidence: Float = 0.5f,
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
    val poseTolerancePercent: Float = 30f,
    val yogaSessionDuration: YogaDuration = YogaDuration.MIN_15,
    val yogaFlowHoldSeconds: Int = 25,
    val yogaFlowRestSeconds: Int = 6,
    val yogaTrainerHoldSeconds: Float = 6f,
    val workoutDuration: WorkoutDuration = WorkoutDuration.MIN_15,
    val workoutWorkSeconds: Int = 35,
    val workoutRestSeconds: Int = 15,
    val taekwondoBelt: TaekwondoBelt = TaekwondoBelt.ALL_BELTS,
    val pianoSong: PianoSong = PianoSong.NO_BATIDAO,
    val pianoSpeedLevel: PianoSpeedLevel = PianoSpeedLevel.NORMAL,
    val taekwondoRepsPerMove: Int = 4,
    val taekwondoDemoSeconds: Int = 5,
    val runnerZoneSeconds: Int = 22,
    val runnerStrideSeconds: Float = 0.40f,
    val runnerApproachSeconds: Float = 3f,
    val runnerSpacingSeconds: Float = 1.8f,
    val runnerCrossTrackExtraSeconds: Float = 0.8f,
    val runnerObstacleCueSeconds: Float = 2f,
    val runnerStepPercent: Float = 55f,
    val runnerCenterHoldMs: Int = 120,
    val runnerHeartIntervalSeconds: Int = 22,
    val runnerJumpPercent: Float = 25f,
    val runnerJumpSeconds: Float = 0.6f,
    val horseFenceCueSeconds: Float = 2.6f,
    val horseFootLiftPercent: Float = 10f,
    val horseFootConfirmSeconds: Float = 0.4f,
    val horseFootVisibility: Float = 0.2f,
    val danceSeconds: Float = 4f,
    val freezeSeconds: Float = 2.5f,
    val freezeReactionSeconds: Float = 0.75f,
    val freezeTolerancePercent: Float = 40f,
    val safariStepSeconds: Float = 0.2f,
    val safariPhotoSeconds: Float = 1f,
    val safariPoseTolerancePercent: Float = 38f,
    val volleyAirTimeSeconds: Float = 3.4f,
    val volleyTopMarginPercent: Float = 3f,
    val fruitSwipeDistance: Float = 18f,
    val fruitFlightSpeedPercent: Float = 100f,
    val freezeTrackingGraceSeconds: Float = 0.35f,
    val penguinLeanPercent: Float = 30f,
    val penguinTravelSeconds: Float = 2.8f,
    val penguinSteerSpeed: Float = 1.5f,
    val meteorTravelSeconds: Float = 2.5f,
    val meteorSpacingSeconds: Float = 1.25f,
    val meteorRadiusPercent: Float = 7f,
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
    val zombieKickConfirmSeconds: Float = 0.08f,
    val zombieKickWindowSeconds: Float = 1.2f,
    val zombieKicksToDefeat: Int = 2,
    val zombieKickRecoilSeconds: Float = 0.25f,
    val zombieReserve: Int = 8,
    val zombieReloadSeconds: Float = 1.15f,
    val zombieReloadLiftPercent: Float = 10f,
    val zombieWaveSize: Int = 6,
    val zombieBreakSeconds: Float = 4f,
    val zombieCrateShells: Int = 7,
    val zombieWarningSeconds: Float = 0.85f,
    val zombieHoldoutSeconds: Int = 12,
    val zombieWalkSpeed: Float = 2.4f,
    val zombieShake: Float = 15f,
    val zombieBonusEveryBreaks: Int = 1,
    val zombieShieldHits: Int = 2,
    val duckShotsPerPass: Int = 3,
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
    val soundOn: Boolean = true,
    val musicOn: Boolean = true,
    val musicVolumePercent: Float = 45f,
    val effectsVolumePercent: Float = 90f,
    val exitGestureEnabled: Boolean = true,
    val exitHoldSeconds: Float = 2.5f,
    val idleAutoCloseMinutes: Int = 10,
) {
    val playerLossToleranceMs: Long get() = (playerLossToleranceSeconds * 1000).toLong()
    val heartRecoveryMs: Long get() = heartRecoverySeconds * 1000L

    val useFeet: Boolean get() = limbInputMode.usesFeet

    /** Minimum apparent torso height (fraction of frame height) required to track a person; 0 means unlimited depth. */
    val minPlayerTorsoHeight: Float
        get() = if (detectionDepthPercent >= 100) 0f else ((100f - detectionDepthPercent) / 100f) * 0.34f

    /** Maximum apparent torso height before warning a player that they are too close to the camera; +Inf when Off (0). */
    val maxPlayerTorsoHeight: Float
        get() = if (closestDepthPercent <= 0) {
            Float.POSITIVE_INFINITY
        } else {
            val raw = 0.43f - (closestDepthPercent / 100f) * 0.45f
            maxOf(raw, minPlayerTorsoHeight + 0.06f)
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
    val label: String,
    val help: String,
    val min: Float,
    val max: Float,
    val step: Float,
    val unit: String = "",
    val decimals: Int = 0,
    val zeroLabel: String? = null,
    val read: (AppSettings) -> Float,
    val write: (AppSettings, Float) -> AppSettings,
) {
    /** Number of in-between stops for a Material slider. */
    val sliderSteps: Int get() = ((max - min) / step).roundToInt() - 1

    fun validate(value: Float): String? = when {
        value.isNaN() || value.isInfinite() -> "$label must be a number"
        value < min - EPSILON || value > max + EPSILON -> "$label must be between ${format(min)} and ${format(max)}$unit"
        else -> null
    }

    fun snap(value: Float): Float = (min + ((value - min) / step).roundToInt() * step).coerceIn(min, max)

    fun format(value: Float): String = if (decimals == 0) value.roundToInt().toString() else "%.${decimals}f".format(value)

    fun display(value: Float): String = if (zeroLabel != null && value <= EPSILON) zeroLabel else format(value) + unit

    private companion object {
        const val EPSILON = 1e-4f
    }
}

object SettingSpecs {
    val maxPlayers = NumberSpec(
        "maxPlayers", "Players at once", "How many people the camera tracks.",
        1f, 4f, 1f, read = { it.maxPlayers.toFloat() }, write = { s, v -> s.copy(maxPlayers = v.roundToInt()) },
    )
    val detectionDepthPercent = NumberSpec(
        "detectionDepthPercent",
        "Detection depth range",
        "How far from the camera people are detected (the back line). Lower this to ignore people in the background (like the kitchen); 100% detects at any distance.",
        15f, 100f, 5f, unit = " %",
        read = { it.detectionDepthPercent.toFloat() },
        write = { s, v -> s.copy(detectionDepthPercent = v.roundToInt()) },
    )
    val closestDepthPercent = NumberSpec(
        "closestDepthPercent",
        "Closest distance limit",
        "How close to the TV/camera players can stand (the front line) before the eye-safety warning and auto-pause trigger. Set to Off to disable.",
        0f, 50f, 5f, unit = " %", zeroLabel = "Off",
        read = { it.closestDepthPercent.toFloat() },
        write = { s, v -> s.copy(closestDepthPercent = v.roundToInt()) },
    )
    val playerJoinZonePercent = NumberSpec(
        "playerJoinZonePercent",
        "New-player zone",
        "Width of the middle of the camera view where new players are picked up. People sitting at the sides are ignored until they step in. 100 % uses the whole view.",
        30f, 100f, 5f, unit = " %",
        read = { it.playerJoinZonePercent.toFloat() },
        write = { s, v -> s.copy(playerJoinZonePercent = v.roundToInt()) },
    )
    val detectionConfidence = NumberSpec(
        "detectionConfidence", "Detection confidence", "Higher means fewer false people, but harder to detect.",
        0.1f, 0.9f, 0.05f, decimals = 2,
        read = { it.detectionConfidence }, write = { s, v -> s.copy(detectionConfidence = v) },
    )
    val trackingConfidence = NumberSpec(
        "trackingConfidence", "Tracking confidence", "How sure tracking must be before re-detecting a person.",
        0.1f, 0.9f, 0.05f, decimals = 2,
        read = { it.trackingConfidence }, write = { s, v -> s.copy(trackingConfidence = v) },
    )
    val landmarkVisibility = NumberSpec(
        "landmarkVisibility", "Body-point visibility", "Hide hands/joints the model is less sure about than this.",
        0.1f, 0.9f, 0.05f, decimals = 2,
        read = { it.landmarkVisibility }, write = { s, v -> s.copy(landmarkVisibility = v) },
    )
    val roundSeconds = NumberSpec(
        "roundSeconds", "Round time limit", "How much playing time a round can last.",
        15f, 300f, 15f, unit = " s", read = { it.roundSeconds.toFloat() }, write = { s, v -> s.copy(roundSeconds = v.roundToInt()) },
    )
    val countdownSeconds = NumberSpec(
        "countdownSeconds", "Countdown", "3-2-1 before the game starts.",
        0f, 10f, 1f, unit = " s", read = { it.countdownSeconds.toFloat() }, write = { s, v -> s.copy(countdownSeconds = v.roundToInt()) },
    )
    val heartRecoverySeconds = NumberSpec(
        "heartRecoverySeconds", "Heart recovery time", "How long a player or team is protected after losing a heart.",
        2f, 8f, 1f, unit = " s", read = { it.heartRecoverySeconds.toFloat() },
        write = { s, v -> s.copy(heartRecoverySeconds = v.roundToInt()) },
    )
    val bubblesPerSecond = NumberSpec(
        "bubblesPerSecond", "Bubbles per second", "How quickly new bubbles appear.",
        0.2f, 5f, 0.1f, decimals = 1, read = { it.bubblesPerSecond }, write = { s, v -> s.copy(bubblesPerSecond = v) },
    )
    val bubbleSizePercent = NumberSpec(
        "bubbleSizePercent", "Bubble size", "Bubble radius as a share of the screen height.",
        4f, 20f, 1f, unit = " %", read = { it.bubbleSizePercent }, write = { s, v -> s.copy(bubbleSizePercent = v) },
    )
    val handRadiusPercent = NumberSpec(
        "handRadiusPercent", "Hand reach", "How close a hand must be to pop (share of screen height). Bigger is easier.",
        2f, 15f, 1f, unit = " %", read = { it.handRadiusPercent }, write = { s, v -> s.copy(handRadiusPercent = v) },
    )
    val bubbleRiseSeconds = NumberSpec(
        "bubbleRiseSeconds", "Bubble float time", "Seconds for a bubble to float from bottom to top. Bigger is slower.",
        2f, 15f, 0.5f, unit = " s", decimals = 1, read = { it.bubbleRiseSeconds }, write = { s, v -> s.copy(bubbleRiseSeconds = v) },
    )
    val poseTolerancePercent = NumberSpec(
        "poseTolerancePercent", "Pose tolerance", "How closely your arms and legs need to match the guide. Bigger is more forgiving.",
        15f, 45f, 5f, unit = " %",
        read = { it.poseTolerancePercent }, write = { s, v -> s.copy(poseTolerancePercent = v) },
    )
    val runnerApproachSeconds = NumberSpec(
        "runnerApproachSeconds", "Obstacle travel time", "How long obstacles take to reach you. Bigger is slower.",
        2f, 6f, 0.5f, unit = " s", decimals = 1,
        read = { it.runnerApproachSeconds }, write = { s, v -> s.copy(runnerApproachSeconds = v) },
    )
    val runnerSpacingSeconds = NumberSpec(
        "runnerSpacingSeconds", "Obstacle spacing", "Time between obstacles.",
        1f, 4f, 0.2f, unit = " s", decimals = 1,
        read = { it.runnerSpacingSeconds }, write = { s, v -> s.copy(runnerSpacingSeconds = v) },
    )
    val runnerStepPercent = NumberSpec(
        "runnerStepPercent", "Step distance", "How far you move sideways to change lanes, relative to torso height.",
        25f, 100f, 5f, unit = " %",
        read = { it.runnerStepPercent }, write = { s, v -> s.copy(runnerStepPercent = v) },
    )
    val runnerJumpPercent = NumberSpec(
        "runnerJumpPercent", "Jump height", "How much your hips must rise to register a jump, relative to torso height.",
        10f, 50f, 5f, unit = " %",
        read = { it.runnerJumpPercent }, write = { s, v -> s.copy(runnerJumpPercent = v) },
    )
    val runnerJumpSeconds = NumberSpec(
        "runnerJumpSeconds", "In-game jump time", "How long the runner stays in the air after a hop.",
        0.3f, 1.2f, 0.1f, unit = " s", decimals = 1,
        read = { it.runnerJumpSeconds }, write = { s, v -> s.copy(runnerJumpSeconds = v) },
    )
    val cameraBrightnessPercent = NumberSpec(
        "cameraBrightnessPercent", "Camera brightness", "How visible the camera picture is behind the game.",
        0f, 100f, 5f, unit = " %", read = { it.cameraBrightnessPercent.toFloat() },
        write = { s, v -> s.copy(cameraBrightnessPercent = v.roundToInt()) },
    )
    val skeletonOpacityPercent = NumberSpec(
        "skeletonOpacityPercent", "Skeleton opacity", "How visible the player outlines are during a game.",
        15f, 85f, 5f, unit = " %", read = { it.skeletonOpacityPercent.toFloat() },
        write = { s, v -> s.copy(skeletonOpacityPercent = v.roundToInt()) },
    )

    val playerLossTolerance = NumberSpec(
        "playerLossToleranceSeconds", "Player tracking loss tolerance",
        "How long all players can be untracked before auto-pause asks for a raised hand. Increase this if quick movements interrupt play.",
        0.5f, 5f, 0.5f, unit = " s", decimals = 1,
        read = { it.playerLossToleranceSeconds }, write = { s, v -> s.copy(playerLossToleranceSeconds = v) },
    )
    val playZone = listOf(detectionDepthPercent, closestDepthPercent, playerJoinZonePercent)
    val playerLock = NumberSpec(
        "playerLockPercent", "Player lock strength",
        "Higher values are more cautious when two people overlap. Each player keeps their seat for the round.",
        50f, 100f, 5f, unit = " %",
        read = { it.playerLockPercent.toFloat() }, write = { s, v -> s.copy(playerLockPercent = v.roundToInt()) },
    )
    val playerSignalGap = NumberSpec(
        "playerSignalGapSeconds", "Camera input grace",
        "How long a game uses the last confirmed pose while waiting for a camera frame. Zombie Street has its own delay.",
        0.15f, 0.6f, 0.05f, unit = " s",
        read = { it.playerSignalGapSeconds }, write = { s, v -> s.copy(playerSignalGapSeconds = v) },
    )
    val tracking = listOf(maxPlayers, detectionConfidence, trackingConfidence, landmarkVisibility, playerLock, playerSignalGap)
    val minimumWinSeconds = NumberSpec(
        "minimumWinSeconds", "Earliest win", "Keep playing until this time, even if you hit the goal early. Short rounds cap this at their time limit.",
        0f, 120f, 5f, unit = " s", read = { it.minimumWinSeconds.toFloat() },
        write = { s, v -> s.copy(minimumWinSeconds = v.roundToInt()) },
    )
    val helperHintRepeats = NumberSpec(
        "helperHintRepeats", "Helper labels per object type",
        "How many objects of each kind show a helper label such as JUMP or DODGE before the labels stop. 0 hides them.",
        0f, 10f, 1f, unit = "", read = { it.helperHintRepeats.toFloat() },
        write = { s, v -> s.copy(helperHintRepeats = v.roundToInt()) },
    )
    val round = listOf(roundSeconds, minimumWinSeconds, countdownSeconds, heartRecoverySeconds, helperHintRepeats)
    val bubblePop = listOf(bubblesPerSecond, bubbleSizePercent, handRadiusPercent, bubbleRiseSeconds)
    val runnerStrideSeconds = NumberSpec(
        "runnerStrideSeconds", "Running animation cycle", "Time for two animated steps at normal running speed.",
        0.25f, 0.8f, 0.05f, unit = " s", decimals = 2,
        read = { it.runnerStrideSeconds }, write = { s, v -> s.copy(runnerStrideSeconds = v) },
    )
    val runnerZoneSeconds = NumberSpec(
        "runnerZoneSeconds", "Time per level", "Trail Dash runs through eight levels. This is the minimum time in each.",
        12f, 36f, 1f, unit = " s", read = { it.runnerZoneSeconds.toFloat() },
        write = { s, v -> s.copy(runnerZoneSeconds = v.roundToInt()) },
    )
    val runnerCenterHoldMs = NumberSpec(
        "runnerCenterHoldMs", "Center lane hold", "Briefly hold the middle lane after returning from either side.",
        50f, 300f, 10f, unit = " ms", read = { it.runnerCenterHoldMs.toFloat() },
        write = { s, v -> s.copy(runnerCenterHoldMs = v.roundToInt()) },
    )
    val runnerHeartIntervalSeconds = NumberSpec(
        "runnerHeartIntervalSeconds", "Heart pickup interval", "How often a recovery heart appears in the middle lane.",
        10f, 60f, 1f, unit = " s", read = { it.runnerHeartIntervalSeconds.toFloat() },
        write = { s, v -> s.copy(runnerHeartIntervalSeconds = v.roundToInt()) },
    )
    val runnerCrossTrackExtraSeconds = NumberSpec(
        "runnerCrossTrackExtraSeconds", "Extra time to cross the road", "Extra time between rows when their only open lanes are on opposite sides.",
        0.4f, 1.6f, 0.1f, unit = " s", decimals = 1,
        read = { it.runnerCrossTrackExtraSeconds }, write = { s, v -> s.copy(runnerCrossTrackExtraSeconds = v) },
    )
    val runnerObstacleCueSeconds = NumberSpec(
        "runnerObstacleCueSeconds", "Obstacle warning time", "How early to show jump, duck, and dodge cues on approaching obstacles.",
        1f, 3f, 0.1f, unit = " s", decimals = 1,
        read = { it.runnerObstacleCueSeconds }, write = { s, v -> s.copy(runnerObstacleCueSeconds = v) },
    )
    val trailDash = listOf(
        runnerHeartIntervalSeconds, runnerZoneSeconds, runnerApproachSeconds,
        runnerSpacingSeconds, runnerCrossTrackExtraSeconds, runnerObstacleCueSeconds, runnerStepPercent,
        runnerCenterHoldMs, runnerJumpPercent, runnerJumpSeconds, runnerStrideSeconds,
    )
    private fun gameNumber(
        key: String, label: String, help: String, range: ClosedFloatingPointRange<Float>, step: Float, unit: String,
        read: (AppSettings) -> Float, write: (AppSettings, Float) -> AppSettings,
    ) = NumberSpec(key, label, help, range.start, range.endInclusive, step, unit,
        decimals = if (step < 1f) 2 else 0, read = read, write = write)

    val partyGames = listOf(
        "Horse Jump" to listOf(
            gameNumber("horseFenceCueSeconds", "Fence cue time", "How long the fence cue appears before takeoff and the result stays after a jump.", 1f..4f, 0.2f, " s",
                { it.horseFenceCueSeconds }, { s, v -> s.copy(horseFenceCueSeconds = v) }),
            gameNumber("horseFootLiftPercent", "Feet off the ground", "How high both feet must rise for a jump to count (% of torso height). Stops arm-pumping from counting as a jump.", 4f..30f, 1f, " %",
                { it.horseFootLiftPercent }, { s, v -> s.copy(horseFootLiftPercent = v) }),
            gameNumber("horseFootConfirmSeconds", "Takeoff matching time", "How far apart the body rising and the feet lifting may be and still count as one jump.", 0.1f..0.6f, 0.05f, " s",
                { it.horseFootConfirmSeconds }, { s, v -> s.copy(horseFootConfirmSeconds = v) }),
            gameNumber("horseFootVisibility", "Foot tracking confidence", "How sure the camera must be about the ankles to measure a jump. Feet blur mid-jump, so this is lower than the general body-point setting.", 0.05f..0.9f, 0.05f, "",
                { it.horseFootVisibility }, { s, v -> s.copy(horseFootVisibility = v) }),
        ),
        "Animal Safari" to listOf(
            gameNumber("safariStepSeconds", "Movement step time", "How long each part of a two-step gesture must match.", 0.1f..0.5f, 0.05f, " s",
                { it.safariStepSeconds }, { s, v -> s.copy(safariStepSeconds = v) }),
            gameNumber("safariPhotoSeconds", "Photo viewing time", "Time to enjoy a successful photo before meeting the next animal.", 0.5f..3f, 0.25f, " s",
                { it.safariPhotoSeconds }, { s, v -> s.copy(safariPhotoSeconds = v) }),
            gameNumber("safariPoseTolerancePercent", "Hand pose tolerance", "Increase this to give children more room to match the hand guides.", 24f..48f, 2f, " %",
                { it.safariPoseTolerancePercent }, { s, v -> s.copy(safariPoseTolerancePercent = v) }),
        ),
        "Balloon Volley" to listOf(
            gameNumber("volleyAirTimeSeconds", "Volley airtime", "Time for a tapped balloon to float up and return to the height where you hit it.", 2f..5f, 0.2f, " s",
                { it.volleyAirTimeSeconds }, { s, v -> s.copy(volleyAirTimeSeconds = v) }),
            gameNumber("volleyTopMarginPercent", "Space above the balloon", "Percentage of the screen left above a volley at its highest point.", 0f..15f, 1f, " %",
                { it.volleyTopMarginPercent }, { s, v -> s.copy(volleyTopMarginPercent = v) }),
        ),
        "Fruit Punch" to listOf(
            gameNumber("fruitSwipeDistance", "Swipe distance", "How far a hand must move to slice. Lower this for smaller movements.", 6f..42f, 2f, " px",
                { it.fruitSwipeDistance }, { s, v -> s.copy(fruitSwipeDistance = v) }),
            gameNumber("fruitFlightSpeedPercent", "Fruit flight speed", "Lower this to give players more time to slice fruit entering from the edges.", 65f..125f, 5f, " %",
                { it.fruitFlightSpeedPercent }, { s, v -> s.copy(fruitFlightSpeedPercent = v) }),
        ),
        "Freeze Dance" to listOf(
            gameNumber("freezeTolerancePercent", "Movement tolerance", "How much wiggle is allowed while frozen (% of torso height). Higher is less sensitive and easier.", 10f..85f, 5f, " %",
                { it.freezeTolerancePercent }, { s, v -> s.copy(freezeTolerancePercent = v) }),
            gameNumber("freezeReactionSeconds", "Reaction time to stop", "Seconds after FREEZE! appears to stop dancing before stillness is checked.", 0f..1.5f, 0.05f, " s",
                { it.freezeReactionSeconds }, { s, v -> s.copy(freezeReactionSeconds = v) }),
            gameNumber("danceSeconds", "Music time", "How long players dance between freezes.", 2f..8f, 0.5f, " s",
                { it.danceSeconds }, { s, v -> s.copy(danceSeconds = v) }),
            gameNumber("freezeSeconds", "Freeze time", "Total length of each freeze (including reaction time to stop).", 1f..5f, 0.5f, " s",
                { it.freezeSeconds }, { s, v -> s.copy(freezeSeconds = v) }),
            gameNumber("freezeTrackingGraceSeconds", "Tracking grace", "Brief gaps in hand tracking that still count as holding still.", 0f..0.8f, 0.05f, " s",
                { it.freezeTrackingGraceSeconds }, { s, v -> s.copy(freezeTrackingGraceSeconds = v) }),
        ),
        "Penguin Parade" to listOf(
            gameNumber("penguinLeanPercent", "Full steering lean", "Amount of lean needed for maximum steering.", 15f..60f, 5f, " %",
                { it.penguinLeanPercent }, { s, v -> s.copy(penguinLeanPercent = v) }),
            gameNumber("penguinTravelSeconds", "Slide travel time", "Higher values give more time to avoid snowbanks.", 2f..5f, 0.2f, " s",
                { it.penguinTravelSeconds }, { s, v -> s.copy(penguinTravelSeconds = v) }),
            gameNumber("penguinSteerSpeed", "Steering speed", "How fast the penguin moves sideways.", 0.5f..2.5f, 0.1f, " lanes/s",
                { it.penguinSteerSpeed }, { s, v -> s.copy(penguinSteerSpeed = v) }),
        ),
        "Meteor Shield" to listOf(
            gameNumber("meteorTravelSeconds", "Meteor travel time", "How long a meteor takes to reach the base.", 1.5f..6f, 0.25f, " s",
                { it.meteorTravelSeconds }, { s, v -> s.copy(meteorTravelSeconds = v) }),
            gameNumber("meteorSpacingSeconds", "Meteor spacing", "Time between incoming meteors.", 0.75f..4f, 0.25f, " s",
                { it.meteorSpacingSeconds }, { s, v -> s.copy(meteorSpacingSeconds = v) }),
            gameNumber("meteorRadiusPercent", "Meteor size", "Meteor radius as a share of the screen height.", 4f..12f, 1f, " %",
                { it.meteorRadiusPercent }, { s, v -> s.copy(meteorRadiusPercent = v) }),
        ),
        "Zombie Street" to listOf(
            gameNumber("zombieTrackingGrace", "Tracking pause delay", "How long to wait for a camera frame before pausing combat.", 0.15f..1f, 0.05f, " s",
                { it.zombieTrackingGrace }, { s, v -> s.copy(zombieTrackingGrace = v) }),
            gameNumber("zombieKickLiftPercent", "Kick height", "How far one foot must lift from its resting position, relative to torso height.", 10f..45f, 1f, " %",
                { it.zombieKickLiftPercent }, { s, v -> s.copy(zombieKickLiftPercent = v) }),
            gameNumber("zombieKickConfirmSeconds", "Kick confirmation", "How long the lifted foot must stay visible before the kick registers.", 0.04f..0.20f, 0.01f, " s",
                { it.zombieKickConfirmSeconds }, { s, v -> s.copy(zombieKickConfirmSeconds = v) }),
            gameNumber("zombieKickWindowSeconds", "Close-range kick window", "How soon before contact a kick can hit a zombie without using ammo.", 0.5f..2f, 0.1f, " s",
                { it.zombieKickWindowSeconds }, { s, v -> s.copy(zombieKickWindowSeconds = v) }),
            gameNumber("zombieKicksToDefeat", "Kicks to defeat", "Maximum close-range kicks needed to defeat any zombie.", 1f..2f, 1f, "",
                { it.zombieKicksToDefeat.toFloat() }, { s, v -> s.copy(zombieKicksToDefeat = v.roundToInt()) }),
            gameNumber("zombieKickRecoilSeconds", "Kick knockback", "How much approach time a zombie loses when a kick pushes it backward.", 0.10f..0.5f, 0.05f, " s",
                { it.zombieKickRecoilSeconds }, { s, v -> s.copy(zombieKickRecoilSeconds = v) }),
            gameNumber("zombieStaggerSeconds", "Stagger time", "How long kicks and hits on heavies interrupt an approaching zombie.", 0.2f..1.2f, 0.1f, " s",
                { it.zombieStaggerSeconds }, { s, v -> s.copy(zombieStaggerSeconds = v) }),
            gameNumber("zombieReserve", "Spare shells", "Shells available at the start of each level.", 4f..24f, 1f, "",
                { it.zombieReserve.toFloat() }, { s, v -> s.copy(zombieReserve = v.roundToInt()) }),
            gameNumber("zombieReloadSeconds", "Reload time", "Time the shotgun takes to finish loading.", 0.5f..2.5f, 0.05f, " s",
                { it.zombieReloadSeconds }, { s, v -> s.copy(zombieReloadSeconds = v) }),
            gameNumber("zombieReloadLiftPercent", "Reload jump sensitivity", "Foot lift needed to reload, relative to torso height. Lower values detect smaller hops.", 4f..30f, 1f, " %",
                { it.zombieReloadLiftPercent }, { s, v -> s.copy(zombieReloadLiftPercent = v) }),
            gameNumber("zombieWaveSize", "Zombies per group", "Later waves can stack up to three zombies on each side. The opening wave has up to four.", 3f..8f, 1f, "",
                { it.zombieWaveSize.toFloat() }, { s, v -> s.copy(zombieWaveSize = v.roundToInt()) }),
            gameNumber("zombieBreakSeconds", "Supply break", "Extra time between groups to collect shells and reload.", 2f..7f, 0.5f, " s",
                { it.zombieBreakSeconds }, { s, v -> s.copy(zombieBreakSeconds = v) }),
            gameNumber("zombieCrateShells", "Shells per supply crate", "Spare shells collected when you step into the crate lane.", 4f..12f, 1f, "",
                { it.zombieCrateShells.toFloat() }, { s, v -> s.copy(zombieCrateShells = v.roundToInt()) }),
            gameNumber("zombieWarningSeconds", "Attack warning", "How early the zombie winds up and shows its attack warning.", 0.4f..1.5f, 0.05f, " s",
                { it.zombieWarningSeconds }, { s, v -> s.copy(zombieWarningSeconds = v) }),
            gameNumber("zombieHoldoutSeconds", "Indoor exit holdout", "Maximum time defending the exit, up to a third of the level.", 5f..30f, 1f, " s",
                { it.zombieHoldoutSeconds.toFloat() }, { s, v -> s.copy(zombieHoldoutSeconds = v.roundToInt()) }),
            gameNumber("zombieApproachSeconds", "Approach time", "Time from the alley to screen contact at the start of the round.", 3f..12f, 0.5f, " s",
                { it.zombieApproachSeconds }, { s, v -> s.copy(zombieApproachSeconds = v) }),
            gameNumber("zombieIntervalSeconds", "Time between arrivals", "Spacing of zombies at the start of the round.", 1.5f..8f, 0.1f, " s",
                { it.zombieIntervalSeconds }, { s, v -> s.copy(zombieIntervalSeconds = v) }),
            gameNumber("zombieFinalSpeed", "Final street speed", "How much faster arrivals and approaches become by the end.", 1f..2f, 0.1f, "×",
                { it.zombieFinalSpeed }, { s, v -> s.copy(zombieFinalSpeed = v) }),
            gameNumber("zombiePulseSeconds", "Light pulse travel", "Time for a pulse to travel the full depth of the road.", 0.15f..0.65f, 0.01f, " s",
                { it.zombiePulseSeconds }, { s, v -> s.copy(zombiePulseSeconds = v) }),
            gameNumber("zombieAimLockPercent", "Aim stability", "How far you can drift toward the middle while keeping an alley selected.", 0f..25f, 1f, " %",
                { it.zombieAimLockPercent }, { s, v -> s.copy(zombieAimLockPercent = v) }),
            gameNumber("zombieWalkSpeed", "Street walking speed", "How quickly the camera walks past buildings and streetlights.", 0.6f..4.2f, 0.2f, " m/s",
                { it.zombieWalkSpeed }, { s, v -> s.copy(zombieWalkSpeed = v) }),
            gameNumber("zombieShake", "Impact shake", "Strength of camera shake on contact. Zero turns it off.", 0f..24f, 1f, " px",
                { it.zombieShake }, { s, v -> s.copy(zombieShake = v) }),
            gameNumber("zombieBonusEveryBreaks", "Heart & shield drops", "Every this many supply breaks, a heart (if you are missing one) or a shield waits on the side opposite the ammo crate. 0 turns them off.", 0f..4f, 1f, " breaks",
                { it.zombieBonusEveryBreaks.toFloat() }, { s, v -> s.copy(zombieBonusEveryBreaks = v.roundToInt()) }),
            gameNumber("zombieShieldHits", "Shield strength", "How many zombie hits one shield blocks before it breaks.", 1f..5f, 1f, " hits",
                { it.zombieShieldHits.toFloat() }, { s, v -> s.copy(zombieShieldHits = v.roundToInt()) }),
        ),
        "Duck Pond" to listOf(
            gameNumber("duckShotsPerPass", "Shots per target", "Bubble shots available on each Medium or Hard pass. Hard removes one.", 2f..6f, 1f, "",
                { it.duckShotsPerPass.toFloat() }, { s, v -> s.copy(duckShotsPerPass = v.roundToInt()) }),
            gameNumber("duckTrafficInterval", "Aircraft crossing interval", "Time between protected aircraft, measured in duck flight times.", 2f..8f, 1f, " flights",
                { it.duckTrafficInterval.toFloat() }, { s, v -> s.copy(duckTrafficInterval = v.roundToInt()) }),
            gameNumber("duckFinalSpeed", "Final bird speed", "Flight speed at the end of the round compared with the first bird.", 1f..2f, 0.1f, "×",
                { it.duckFinalSpeed }, { s, v -> s.copy(duckFinalSpeed = v) }),
            gameNumber("duckMaxDogs", "Birds per flock", "Largest flock later in the round. Each round starts with one bird.", 1f..3f, 1f, "",
                { it.duckMaxBirds.toFloat() }, { s, v -> s.copy(duckMaxBirds = v.roundToInt()) }),
            gameNumber("duckImpactShake", "Impact shake", "Camera movement on screen contact. Set to zero to turn it off.", 0f..24f, 2f, " px",
                { it.duckImpactShake }, { s, v -> s.copy(duckImpactShake = v) }),
            gameNumber("duckImpactScale", "Float size at impact", "Size compared with the float at the far bank.", 2f..3f, 0.25f, "×",
                { it.duckImpactScale }, { s, v -> s.copy(duckImpactScale = v) }),
            gameNumber("duckRollTurns", "Float rotation", "Full turns the fishing float makes during an approach.", 0f..2f, 0.25f, " turns",
                { it.duckRollTurns }, { s, v -> s.copy(duckRollTurns = v) }),
            gameNumber("duckBalloonInterval", "Incoming obstacle interval", "On Medium and Hard, a float, goose or frog approaches every Nth wave.", 2f..8f, 1f, " targets",
                { it.duckBalloonInterval.toFloat() }, { s, v -> s.copy(duckBalloonInterval = v.roundToInt()) }),
            gameNumber("duckFlightSeconds", "Duck flight time", "Time to tag a duck before it escapes.", 2f..8f, 0.5f, " s",
                { it.duckFlightSeconds }, { s, v -> s.copy(duckFlightSeconds = v) }),
            gameNumber("duckHoldSeconds", "Bubble travel time", "Time for a bubble to reach the sight. Longer travel makes its path easier to follow.", 0.15f..1.05f, 0.05f, " s",
                { it.duckHoldSeconds }, { s, v -> s.copy(duckHoldSeconds = v) }),
        ),
        "Duck Pond controls & shared aim width" to listOf(
            gameNumber("duckKickPercent", "Kick height", "How far to lift one foot above the other to fire, relative to torso height.", 10f..45f, 1f, " %",
                { it.duckKickPercent }, { s, v -> s.copy(duckKickPercent = v) }),
            gameNumber("duckBumpPercent", "Hip bump distance", "How far to move your hips sideways over planted feet to fire, relative to torso height.", 10f..45f, 1f, " %",
                { it.duckBumpPercent }, { s, v -> s.copy(duckBumpPercent = v) }),
            gameNumber("duckMiddlePercent", "Middle row height", "A wider band makes the middle row easier to aim at.", 14f..44f, 2f, " %",
                { it.duckMiddlePercent }, { s, v -> s.copy(duckMiddlePercent = v) }),
            gameNumber("duckCenterPercent", "Center aiming width", "A wider center takes more sideways reach to select an outer zone.", 20f..70f, 2f, " %",
                { it.duckCenterPercent }, { s, v -> s.copy(duckCenterPercent = v) }),
        ),
    )
    val sceneryOpacityPercent = NumberSpec(
        "sceneryOpacityPercent", "Scenery opacity",
        "How solid game backgrounds and videos look. Lower values let your camera picture show through and make the skeletons stand out, like Fruit Punch.",
        40f, 100f, 5f, unit = " %", read = { it.sceneryOpacityPercent.toFloat() },
        write = { s, v -> s.copy(sceneryOpacityPercent = v.roundToInt()) },
    )
    val display = listOf(cameraBrightnessPercent, skeletonOpacityPercent, sceneryOpacityPercent)
    val audio = listOf(
        gameNumber("musicVolumePercent", "Music volume", "Background tracks and rhythm accompaniment.", 0f..100f, 5f, " %",
            { it.musicVolumePercent }, { s, v -> s.copy(musicVolumePercent = v) }),
        gameNumber("effectsVolumePercent", "Effects volume", "Countdown, actions, and win or loss sounds.", 0f..100f, 5f, " %",
            { it.effectsVolumePercent }, { s, v -> s.copy(effectsVolumePercent = v) }),
    )
    val menuLeftReach = gameNumber(
        "menuLeftReachPercent", "Left arm reach (back / previous)", "How far to hold your left arm out past your shoulder to go back or browse previous options (difficulty, songs, runners), relative to torso height. Lower is more sensitive.",
        25f..75f, 5f, " %", { it.menuLeftReachPercent }, { s, v -> s.copy(menuLeftReachPercent = v) },
    )
    val menuRightReach = gameNumber(
        "menuRightReachPercent", "Right arm reach (next)", "How far to hold your right arm out past your shoulder to browse next options (difficulty, songs, runners), relative to torso height. Lower is more sensitive.",
        25f..75f, 5f, " %", { it.menuRightReachPercent }, { s, v -> s.copy(menuRightReachPercent = v) },
    )
    val gestureMenu = listOf(
        menuLeftReach,
        menuRightReach,
        gameNumber("menuCenterWidthPercent", "Menu control area", "Width of the area centered on the screen that can control the game menu.", 20f..60f, 5f, " %",
            { it.menuCenterWidthPercent }, { s, v -> s.copy(menuCenterWidthPercent = v) }),
        gameNumber("menuGridNeutralSeconds", "Hands-down time", "How long to rest your hands before pointing at a game card.", 0.1f..0.6f, 0.02f, " s",
            { it.menuGridNeutralSeconds }, { s, v -> s.copy(menuGridNeutralSeconds = v) }),
        gameNumber("menuGridHoldSeconds", "Point to open time", "How long to keep pointing at a game card to open it. Longer stops a passing arm from opening a game.", 0.6f..3f, 0.1f, " s",
            { it.menuGridHoldSeconds }, { s, v -> s.copy(menuGridHoldSeconds = v) }),
        gameNumber("menuGridColumnPercent", "Game grid column width", "How far to point left or right, relative to torso height, to pick a game in the left or right column. Wider takes more reach.", 20f..70f, 2f, " %",
            { it.menuGridColumnPercent }, { s, v -> s.copy(menuGridColumnPercent = v) }),
        gameNumber("menuGridRowPercent", "Game grid row height", "How far to point up or down, relative to torso height, to pick a game in the top or bottom row. Wider takes more reach.", 14f..44f, 2f, " %",
            { it.menuGridRowPercent }, { s, v -> s.copy(menuGridRowPercent = v) }),
        gameNumber("menuGridScrollReachPercent", "Grid scroll arm reach", "How far to hold your left or right arm out sideways, relative to torso height, to scroll the game grid.", 55f..105f, 5f, " %",
            { it.menuGridScrollReachPercent }, { s, v -> s.copy(menuGridScrollReachPercent = v) }),
        gameNumber("menuGridScrollHoldSeconds", "Grid scroll hold time", "How long to hold your left or right arm out to scroll the game grid by one column.", 0.3f..1.5f, 0.05f, " s",
            { it.menuGridScrollHoldSeconds }, { s, v -> s.copy(menuGridScrollHoldSeconds = v) }),
        gameNumber("menuGridScrollCooldownSeconds", "Grid scroll repeat pause", "Pause between columns while you keep holding your arm out to scroll.", 0.2f..1.2f, 0.05f, " s",
            { it.menuGridScrollCooldownSeconds }, { s, v -> s.copy(menuGridScrollCooldownSeconds = v) }),
        gameNumber("exitPoseTolerancePercent", "Exit pose tolerance", "How much crossed wrists can overlap or vary in height during the X gesture.", 0f..15f, 1f, " %",
            { it.exitPoseTolerancePercent }, { s, v -> s.copy(exitPoseTolerancePercent = v) }),
        gameNumber("menuHoldSeconds", "Gesture hold time", "How long to hold a menu gesture to go back, start, or replay.", 0.4f..2f, 0.1f, " s",
            { it.menuHoldSeconds }, { s, v -> s.copy(menuHoldSeconds = v) }),
        gameNumber("menuReachPercent", "Raise-hand reach", "How high to raise your hand to start or replay. Lower values require less movement.", 25f..75f, 5f, " %",
            { it.menuReachPercent }, { s, v -> s.copy(menuReachPercent = v) }),
        gameNumber("menuRaiseGraceSeconds", "Raised hand tracking gap", "How long to keep a start or replay hold when the camera briefly loses the raised hand.", 0.15f..1.0f, 0.05f, " s",
            { it.menuRaiseGraceSeconds }, { s, v -> s.copy(menuRaiseGraceSeconds = v) }),
        gameNumber("menuTrackingGraceSeconds", "Gesture tracking gap", "How long the menu accepts a gap between camera poses before restarting the hold.", 0.15f..1.0f, 0.05f, " s",
            { it.menuTrackingGraceSeconds }, { s, v -> s.copy(menuTrackingGraceSeconds = v) }),
        gameNumber("exitHoldSeconds", "Exit hold time", "How long to hold crossed arms (X) over your chest to exit a game back to the menu.", 1.5f..5f, 0.5f, " s",
            { it.exitHoldSeconds }, { s, v -> s.copy(exitHoldSeconds = v) }),
    )
    val goals = listOf(
        NumberSpec(
            "mistakeLimit", "Mistakes allowed", "Collisions in Trail Dash, snowbanks in Penguin Parade, or hits to the moon base.",
            1f, 10f, 1f, read = { it.mistakeLimit.toFloat() }, write = { s, v -> s.copy(mistakeLimit = v.roundToInt()) },
        ),
        NumberSpec(
            "hazardPracticeSeconds", "Practice before mistakes count", "Warm-up time in games with mistakes. Short rounds use at most half their time for practice.",
            0f, 60f, 5f, unit = " s", read = { it.hazardPracticeSeconds.toFloat() },
            write = { s, v -> s.copy(hazardPracticeSeconds = v.roundToInt()) },
        ),
        NumberSpec(
            "playerReturnSeconds", "Time to return", "How long a paused round waits for a required player when it has a tracking timeout.",
            3f, 30f, 1f, unit = " s", read = { it.playerReturnSeconds.toFloat() },
            write = { s, v -> s.copy(playerReturnSeconds = v.roundToInt()) },
        ),
    ) + GoalSetting.entries.map { it.spec }
    val yogaSessions = listOf(
        poseTolerancePercent,
        NumberSpec(
            "yogaFlowHoldSeconds", "Flow pose hold time", "How long you hold each pose during a 15, 20, or 30-minute Yoga Flow class.",
            15f, 45f, 5f, unit = " s",
            read = { it.yogaFlowHoldSeconds.toFloat() }, write = { s, v -> s.copy(yogaFlowHoldSeconds = v.roundToInt()) },
        ),
        NumberSpec(
            "yogaFlowRestSeconds", "Transition breath time", "Time to step into the next pose between Yoga Flow holds.",
            4f, 12f, 2f, unit = " s",
            read = { it.yogaFlowRestSeconds.toFloat() }, write = { s, v -> s.copy(yogaFlowRestSeconds = v.roundToInt()) },
        ),
        NumberSpec(
            "yogaTrainerHoldSeconds", "Trainer mastery hold", "How long to hold good form to master each pose in Yoga Trainer.",
            3f, 12f, 1f, unit = " s",
            read = { it.yogaTrainerHoldSeconds }, write = { s, v -> s.copy(yogaTrainerHoldSeconds = v) },
        ),
    )
    val morningWorkout = listOf(
        NumberSpec(
            "workoutWorkSeconds", "Exercise interval", "Seconds of active exercise per station in Morning Workout.",
            20f, 60f, 5f, unit = " s",
            read = { it.workoutWorkSeconds.toFloat() }, write = { s, v -> s.copy(workoutWorkSeconds = v.roundToInt()) },
        ),
        NumberSpec(
            "workoutRestSeconds", "Rest between exercises", "Seconds to catch your breath and preview the next exercise.",
            5f, 30f, 5f, unit = " s",
            read = { it.workoutRestSeconds.toFloat() }, write = { s, v -> s.copy(workoutRestSeconds = v.roundToInt()) },
        ),
    )
    val taekwondo = listOf(
        NumberSpec(
            "taekwondoRepsPerMove", "Strikes per move", "Clean kicks, blocks, or punches required to master each Taekwondo technique.",
            2f, 8f, 1f,
            read = { it.taekwondoRepsPerMove.toFloat() }, write = { s, v -> s.copy(taekwondoRepsPerMove = v.roundToInt()) },
        ),
        NumberSpec(
            "taekwondoDemoSeconds", "Technique demo time", "Seconds to watch the 3-step coach breakdown before practicing each move.",
            2f, 10f, 1f, unit = " s",
            read = { it.taekwondoDemoSeconds.toFloat() }, write = { s, v -> s.copy(taekwondoDemoSeconds = v.roundToInt()) },
        ),
    )
    val idleAutoCloseMinutes = NumberSpec(
        "idleAutoCloseMinutes",
        "Auto-close when idle",
        "Closes the app to save battery and cool the phone after this many minutes without playing a game. Set to Off to stay open.",
        0f,
        30f,
        1f,
        unit = " min",
        zeroLabel = "Off",
        read = { it.idleAutoCloseMinutes.toFloat() },
        write = { s, v -> s.copy(idleAutoCloseMinutes = v.roundToInt()) },
    )
    val power = listOf(idleAutoCloseMinutes)
    val all = playZone + playerLossTolerance + tracking + round + bubblePop + yogaSessions + morningWorkout + taekwondo + trailDash + partyGames.flatMap { it.second } + goals + gestureMenu + display + audio + power
}

/** All validation problems, or an empty list when the settings are usable. */
fun AppSettings.validationErrors(): List<String> = SettingSpecs.all.mapNotNull { it.validate(it.read(this)) }
