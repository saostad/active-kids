package com.activekids.game

import android.content.Context
import android.graphics.Canvas
import com.activekids.audio.SoundFx
import com.activekids.game.bubblepop.BubblePopGame
import com.activekids.game.bubblepop.HandPoint
import com.activekids.game.motion.AlpineSkiGame
import com.activekids.game.motion.AnimalSafariGame
import com.activekids.game.motion.BalloonVolleyGame
import com.activekids.game.motion.BeatStudioGame
import com.activekids.game.motion.CoasterRushGame
import com.activekids.game.motion.DinoStompGame
import com.activekids.game.motion.FloorIsLavaGame
import com.activekids.game.motion.FreezeDanceGame
import com.activekids.game.motion.FruitNinjaGame
import com.activekids.game.motion.HorseJumpCourse
import com.activekids.game.motion.HorseJumpGame
import com.activekids.game.motion.MeteorShieldGame
import com.activekids.game.motion.MorningWorkoutGame
import com.activekids.game.motion.PenguinParadeGame
import com.activekids.game.motion.PoseMatchGame
import com.activekids.game.motion.ReefDiveGame
import com.activekids.game.motion.RiverKayakGame
import com.activekids.game.motion.ShapeGateGame
import com.activekids.game.motion.SkyGliderGame
import com.activekids.game.motion.SoccerGoalieGame
import com.activekids.game.motion.StarReachGame
import com.activekids.game.motion.TaekwondoDojoGame
import com.activekids.game.motion.TrailCharacter
import com.activekids.game.motion.TrailDashGame
import com.activekids.game.motion.TrailZone
import com.activekids.game.motion.YogaFlowGame
import com.activekids.game.motion.YogaTrainerGame
import com.activekids.pose.FrameTransform
import com.activekids.pose.PoseLandmarks
import com.activekids.pose.TrackedPlayer
import com.activekids.settings.AppSettings
import com.activekids.settings.GameDifficulty
import com.activekids.settings.LimbInputMode
import com.activekids.settings.SettingSpecs
import kotlin.math.roundToInt

/** Games draw into a fixed 16:9 space; each screen scales it to fit (letterboxed). */
object GameSpace {
    const val WIDTH = 1920f
    const val HEIGHT = 1080f
}

data class GameSummary(
    val phase: String,
    val secondsLeft: Int,
    val scores: List<Int>,
    val mistakes: Int = 0,
    val playerMistakes: Map<Int, Int> = emptyMap(),
    val goal: String? = null,
    val streak: Int = 0,
    val wave: Int = 1,
    val feverActive: Boolean = false,
    val statusBadge: String? = null,
)

internal interface EliminationAwareGame {
    fun setEliminatedPlayers(slots: Set<Int>)
}

interface Game {
    val kind: GameKind
    val roundFinished: Boolean get() = false
    val musicActive: Boolean get() = false
    val currentMusic: SoundFx.Music? get() = if (musicActive) kind.backgroundMusic else null
    val currentMusicPlaylist: List<SoundFx.Music> get() = if (musicActive) kind.backgroundPlaylist else emptyList()
    fun update(dtMs: Long, players: List<TrackedPlayer>, transform: FrameTransform?, settings: AppSettings)
    fun animateResults(dtMs: Long) {}
    fun draw(canvas: Canvas)
    fun summary(): GameSummary
    fun release() {}
}

enum class GameKind(
    val title: String,
    val description: String,
    val category: String,
    val supportedPlayers: Int,
    val accentColor: Int,
    val secondaryColor: Int,
) {
    BUBBLE_POP(
        "Bubble Pop", "Bubbles float up. Pop with your hands, kick with your feet, or bump with your butt — catch golden & rainbow bubbles!",
        "ARCADE", 4, 0xFF56CCF2.toInt(), 0xFF3B82F6.toInt(),
    ),
    STAR_REACH(
        "Star Reach", "Reach, kick, or butt-bump stars in your player color to complete glowing constellations!",
        "REACTION", 4, 0xFFFBBF24.toInt(), 0xFF8B5CF6.toInt(),
    ),
    POSE_MATCH(
        "Pose Match", "Copy the glowing yoga & hero poses on screen and hold them to build streaks!",
        "YOGA & FIT", 4, 0xFF34D399.toInt(), 0xFF0D9488.toInt(),
    ),
    TRAIL_DASH(
        "Trail Dash", "Race through ${TrailZone.entries.size} zones solo or with a friend! Lean or step, jump, slide, grab rings & boost pads, and raise a hand for power-ups!",
        "RUNNER", 2, 0xFF38BDF8.toInt(), 0xFFFACC15.toInt(),
    ),
    HORSE_JUMP(
        "Horse Jump", "Ride a real cross-country horse trail! Watch over the horse's ears and jump at every fence & water splash before losing your hearts!",
        "RIDING", 1, 0xFF4ADE80.toInt(), 0xFFFBBF24.toInt(),
    ),
    SKY_GLIDER(
        "Sky Glider", "Spread your arms like wings and soar over coastal fjords! Tilt left or right to bank through sky rings & dodge storms!",
        "FLIGHT", 1, 0xFF38BDF8.toInt(), 0xFFFACC15.toInt(),
    ),
    ALPINE_SKI(
        "Alpine Ski", "Carve real mountain snow! Lean through slalom gates, crouch into a speed tuck & hop off snow jump ramps!",
        "WINTER POV", 1, 0xFF60A5FA.toInt(), 0xFFE0F2FE.toInt(),
    ),
    RIVER_KAYAK(
        "River Kayak", "Paddle real whitewater rapids solo or with a friend! Dip left & right arms to steer through river gates & dodge boulders!",
        "CO-OP POV", 2, 0xFF22D3EE.toInt(), 0xFF34D399.toInt(),
    ),
    COASTER_RUSH(
        "Coaster Rush", "Ride a real bobsled coaster solo or duo! Throw hands up on big drops, lean into turns & duck low on cue!",
        "THRILL POV", 2, 0xFFFB923C.toInt(), 0xFFFACC15.toInt(),
    ),
    REEF_DIVE(
        "Reef Dive", "Dive above real coral sands! Swim with your hands to collect pearls & golden clams while dodging jellyfish!",
        "OCEAN POV", 2, 0xFF2DD4BF.toInt(), 0xFF38BDF8.toInt(),
    ),
    FRUIT_NINJA(
        "Fruit Punch", "Sweep either hand through flying fruit. Slice a whole bunch for a combo and let the bombs fall.",
        "ARCADE", 2, 0xFFEF4444.toInt(), 0xFFFACC15.toInt(),
    ),
    SOCCER_GOALIE(
        "Soccer Goalie", "Watch the striker's kick and dive, punch-clear, or kick-save curling shots & golden power blasts!",
        "SPORTS", 2, 0xFF4ADE80.toInt(), 0xFF38BDF8.toInt(),
    ),
    FLOOR_IS_LAVA(
        "Floor Is Lava", "Step onto glowing rock islands & grab ember gems before the living-room floor erupts into lava!",
        "PARTY", 3, 0xFFFB923C.toInt(), 0xFFEF4444.toInt(),
    ),
    DINO_STOMP(
        "Dino Stomp", "Stomp robot bugs, punch UFOs, and throw both hands up at 100% charge for a Mega Dino Roar!",
        "ACTION", 2, 0xFF84CC16.toInt(), 0xFFFACC15.toInt(),
    ),
    BALLOON_VOLLEY(
        "Balloon Volley", "Bounce floaty balloons & beach balls with hands, feet, or head — rally over the net or score hoops!",
        "PARTY", 2, 0xFFF472B6.toInt(), 0xFF38BDF8.toInt(),
    ),
    ANIMAL_SAFARI(
        "Animal Safari", "Strike wild eagle wings, frog hops, flamingo balances, elephant trunks & giraffe reaches!",
        "PARTY", 4, 0xFFFACC15.toInt(), 0xFF4ADE80.toInt(),
    ),
    FREEZE_DANCE(
        "Freeze Dance", "Groove to charge your Dance Meter, then freeze like a statue when music stops!",
        "PARTY", 4, 0xFFF472B6.toInt(), 0xFF38BDF8.toInt(),
    ),
    PENGUIN_PARADE(
        "Penguin Parade", "Keep feet planted and lean to steer your penguin toward fish & aurora boosts!",
        "BALANCE", 1, 0xFF60A5FA.toInt(), 0xFF2DD4BF.toInt(),
    ),
    METEOR_SHIELD(
        "Meteor Shield", "Defend the moon base with hand & foot plasma shields before meteors strike!",
        "DEFENSE", 2, 0xFFFB923C.toInt(), 0xFF818CF8.toInt(),
    ),
    SHAPE_GATE(
        "Shape Gate", "Strike the glowing silhouette shape before the neon tunnel portal arrives!",
        "REFLEX", 2, 0xFFC084FC.toInt(), 0xFF22D3EE.toInt(),
    ),
    YOGA_TRAINER(
        "Yoga Trainer", "Full guided pose-by-pose yoga workout with live form coaching & mastery holds.",
        "YOGA", 4, 0xFF2DD4BF.toInt(), 0xFF34D399.toInt(),
    ),
    YOGA_FLOW(
        "Yoga Flow", "Complete 15, 20, or 30-minute yoga class flowing from warm-up to deep stretch.",
        "YOGA", 4, 0xFF38BDF8.toInt(), 0xFF818CF8.toInt(),
    ),
    BEAT_STUDIO(
        "Beat Studio", "Follow the studio coach, jam on drums & synths with hands & feet, then watch your concert replay!",
        "MUSIC", 2, 0xFFF472B6.toInt(), 0xFF38BDF8.toInt(),
    ),
    MORNING_WORKOUT(
        "Morning Workout", "10, 15, 20, or 30-minute morning workout: warm-up, cardio, strength & cool-down stretches!",
        "FITNESS", 4, 0xFFFB923C.toInt(), 0xFFFBBF24.toInt(),
    ),
    TAEKWONDO_DOJO(
        "Taekwondo Dojo", "Train in a Korean dojang with kicking paddles, reactive blocks, velocity power scoring & pine board breaking!",
        "MARTIAL ARTS", 4, 0xFFEF4444.toInt(), 0xFFF59E0B.toInt(),
    ),
    DUCK_POND(
        "Duck Pond", "Look for mallards, wood ducks and geese lifting off the pond. Kick or hip bump to tag birds. Let aircraft marked SKIP pass safely!",
        "ARCADE", 1, 0xFF50E0CB.toInt(), 0xFFFFB745.toInt(),
    ),
    ZOMBIE_STREET(
        "Zombie Street", "Step sideways to move your shotgun. Point with either hand, then kick or hip bump to shoot the approaching zombies!",
        "ARCADE", 1, 0xFFA5FBDD.toInt(), 0xFFFFAC68.toInt(),
    );

    fun playerLimit(configuredPlayers: Int): Int = minOf(configuredPlayers, supportedPlayers)

    fun playersLabel(configuredPlayers: Int): String {
        val limit = playerLimit(configuredPlayers)
        return if (limit == 1) "Solo" else "1–$limit Players"
    }

    fun offset(delta: Int): GameKind = entries[(ordinal + delta).mod(entries.size)]
    val previous: GameKind get() = offset(-1)
    val next: GameKind get() = offset(1)

    val supportsLimbMode: Boolean
        get() = when (this) {
            BUBBLE_POP, STAR_REACH, METEOR_SHIELD, BEAT_STUDIO -> true
            else -> false
        }

    internal val backgroundMusic: SoundFx.Music?
        get() = when (this) {
            BUBBLE_POP, STAR_REACH, METEOR_SHIELD, FRUIT_NINJA, DINO_STOMP, DUCK_POND -> SoundFx.Music.ARCADE
            SKY_GLIDER -> SoundFx.Music.SKY_GLIDER
            TRAIL_DASH, HORSE_JUMP, ALPINE_SKI, RIVER_KAYAK, COASTER_RUSH, PENGUIN_PARADE, SOCCER_GOALIE, FLOOR_IS_LAVA -> SoundFx.Music.TRAIL
            POSE_MATCH, SHAPE_GATE, REEF_DIVE, BALLOON_VOLLEY, ANIMAL_SAFARI -> SoundFx.Music.DREAM
            YOGA_TRAINER, YOGA_FLOW -> SoundFx.Music.YOGA_ZEN
            BEAT_STUDIO -> SoundFx.Music.STUDIO_GROOVE
            TAEKWONDO_DOJO -> SoundFx.Music.DOJO_PULSE
            MORNING_WORKOUT -> SoundFx.Music.DANCE_TROPICAL
            ZOMBIE_STREET -> SoundFx.Music.MIDNIGHT_ROAD
            FREEZE_DANCE -> null
        }

    internal val backgroundPlaylist: List<SoundFx.Music>
        get() = when (this) {
            BUBBLE_POP, STAR_REACH, METEOR_SHIELD, FRUIT_NINJA, DINO_STOMP, DUCK_POND -> SoundFx.Music.ARCADE_PLAYLIST
            TRAIL_DASH, HORSE_JUMP, SKY_GLIDER, ALPINE_SKI, RIVER_KAYAK, COASTER_RUSH, PENGUIN_PARADE, SOCCER_GOALIE, FLOOR_IS_LAVA -> SoundFx.Music.RUNNER_PLAYLIST
            POSE_MATCH, SHAPE_GATE, BALLOON_VOLLEY, ANIMAL_SAFARI -> SoundFx.Music.PARTY_PLAYLIST
            YOGA_TRAINER, YOGA_FLOW, REEF_DIVE -> SoundFx.Music.ZEN_PLAYLIST
            BEAT_STUDIO, TAEKWONDO_DOJO -> SoundFx.Music.GROOVE_PLAYLIST
            MORNING_WORKOUT -> SoundFx.Music.WORKOUT_WARMUP_PLAYLIST
            ZOMBIE_STREET -> SoundFx.Music.MIDNIGHT_PLAYLIST
            FREEZE_DANCE -> emptyList()
        }

    fun create(
        settings: AppSettings, sound: SoundFx, progress: GameProgressRepository? = null, context: Context? = null,
        trailCharacter: TrailCharacter = TrailCharacter.DASH, trailCampaign: Boolean = true,
        trailStartZone: TrailZone = TrailZone.EMERALD_COAST,
        horseFullCourse: Boolean = true, zombieStartIndoors: Boolean = false,
    ): Game {
        val campaign = this == TRAIL_DASH && trailCampaign
        val horseCourse = this == HORSE_JUMP && horseFullCourse
        val round = when {
            campaign -> settings.copy(
                roundSeconds = maxOf(settings.roundSeconds, settings.runnerZoneSeconds * TrailZone.entries.size),
                playFullRound = true,
            )
            horseCourse -> settings.copy(
                roundSeconds = HorseJumpCourse.DURATION_SECONDS,
                playFullRound = true,
            )
            else -> settings
        }
        val fullDurationMs = round.roundSeconds * 1000L
        val checkpointMs = if (campaign) trailStartZone.startMs(fullDurationMs) else 0L
        val playableMs = if (horseCourse) HorseJumpCourse.DURATION_MS else fullDurationMs - checkpointMs
        val limitedRound = round.copy(maxPlayers = playerLimit(round.maxPlayers))
        val tuned = limitedRound.effectiveFor(this)
        if (this == YOGA_TRAINER) return YogaTrainerGame(tuned, sound, progress)
        if (this == YOGA_FLOW) return YogaFlowGame(tuned, sound, progress)
        if (this == BEAT_STUDIO) return BeatStudioGame(tuned, sound, progress)
        if (this == MORNING_WORKOUT) return MorningWorkoutGame(tuned, sound, progress)
        if (this == TAEKWONDO_DOJO) return TaekwondoDojoGame(tuned, sound, progress, context)
        val game = when (this) {
            BUBBLE_POP -> BubblePopGame(tuned, sound)
            STAR_REACH -> StarReachGame(tuned, sound)
            POSE_MATCH -> PoseMatchGame(tuned, sound)
            TRAIL_DASH -> TrailDashGame(tuned, sound, context, trailCharacter, campaign, trailStartZone, playableMs)
            HORSE_JUMP -> HorseJumpGame(tuned, sound, context, playableMs)
            SKY_GLIDER -> SkyGliderGame(tuned, sound, context)
            ALPINE_SKI -> AlpineSkiGame(tuned, sound, context)
            RIVER_KAYAK -> RiverKayakGame(tuned, sound, context)
            COASTER_RUSH -> CoasterRushGame(tuned, sound, context)
            REEF_DIVE -> ReefDiveGame(tuned, sound, context)
            FRUIT_NINJA -> FruitNinjaGame(tuned, sound, context)
            SOCCER_GOALIE -> SoccerGoalieGame(tuned, sound, context)
            FLOOR_IS_LAVA -> FloorIsLavaGame(tuned, sound, context)
            DINO_STOMP -> DinoStompGame(tuned, sound, context)
            BALLOON_VOLLEY -> BalloonVolleyGame(tuned, sound, context)
            ANIMAL_SAFARI -> AnimalSafariGame(tuned, sound, context)
            FREEZE_DANCE -> FreezeDanceGame(tuned, sound)
            PENGUIN_PARADE -> PenguinParadeGame(tuned, sound, context)
            METEOR_SHIELD -> MeteorShieldGame(tuned, sound, context)
            ZOMBIE_STREET -> com.activekids.game.motion.ZombieStreetGame(tuned, sound, context, indoors = zombieStartIndoors)
            DUCK_POND -> com.activekids.game.motion.DuckPondGame(tuned, sound, context)
            SHAPE_GATE -> ShapeGateGame(tuned, sound)
            YOGA_TRAINER, YOGA_FLOW, BEAT_STUDIO, MORNING_WORKOUT, TAEKWONDO_DOJO -> error("Handled above")
        }
        if (this == ZOMBIE_STREET) {
            val buildingSettings = limitedRound.copy(playFullRound = true)
            val building: () -> ObjectiveGame = {
                ObjectiveGame(com.activekids.game.motion.ZombieStreetGame(tuned, sound, context, indoors = true),
                    buildingSettings, sound, progress)
            }
            val first = if (zombieStartIndoors) ObjectiveGame(game, buildingSettings, sound, progress)
                else ObjectiveGame(game, limitedRound, sound)
            return ZombieStreetCampaign(first, building, zombieStartIndoors)
        }
        return ObjectiveGame(game, limitedRound, sound, progress.takeIf { checkpointMs == 0L }, playableMs)
    }
}

fun AppSettings.difficultyFor(kind: GameKind): GameDifficulty = difficultyFor(kind.name)

fun AppSettings.withDifficulty(kind: GameKind, difficulty: GameDifficulty): AppSettings =
    withDifficulty(kind.name, difficulty)

/** Returns a difficulty-tuned copy of [this] for [kind], leaving `MEDIUM` identical to baseline. */
fun AppSettings.effectiveFor(kind: GameKind): AppSettings {
    val diff = difficultyFor(kind)
    if (diff == GameDifficulty.MEDIUM) return this
    val easy = diff == GameDifficulty.EASY

    fun scale(spec: com.activekids.settings.NumberSpec, factor: Float): Float =
        spec.snap((spec.read(this) * factor).coerceIn(spec.min, spec.max))

    fun shift(spec: com.activekids.settings.NumberSpec, delta: Float): Float =
        spec.snap((spec.read(this) + delta).coerceIn(spec.min, spec.max))

    fun NumberSpec(key: String) = SettingSpecs.all.first { it.key == key }
    fun sScale(key: String, easyF: Float, hardF: Float) = scale(NumberSpec(key), if (easy) easyF else hardF)
    fun sShift(key: String, easyD: Float, hardD: Float) = shift(NumberSpec(key), if (easy) easyD else hardD)

    return when (kind) {
        GameKind.BUBBLE_POP -> copy(
            bubblesPerSecond = sScale("bubblesPerSecond", 0.78f, 1.45f),
            bubbleSizePercent = sScale("bubbleSizePercent", 1.25f, 0.78f),
            handRadiusPercent = sScale("handRadiusPercent", 1.20f, 0.85f),
            bubbleRiseSeconds = sScale("bubbleRiseSeconds", 1.35f, 0.68f),
        )
        GameKind.STAR_REACH -> copy(
            starSizePercent = sScale("starSizePercent", 1.28f, 0.74f),
        )
        GameKind.POSE_MATCH -> copy(
            poseTolerancePercent = sShift("poseTolerancePercent", 10f, -8f),
            poseHoldSeconds = sScale("poseHoldSeconds", 0.70f, 1.45f),
            posePromptSeconds = sScale("posePromptSeconds", 1.35f, 0.70f).roundToInt(),
        )
        GameKind.TRAIL_DASH -> copy(
            runnerApproachSeconds = sScale("runnerApproachSeconds", 1.35f, 0.70f),
            runnerSpacingSeconds = sScale("runnerSpacingSeconds", 1.35f, 0.72f),
            runnerStepPercent = sScale("runnerStepPercent", 0.80f, 1.15f),
            runnerJumpPercent = sScale("runnerJumpPercent", 0.80f, 1.15f),
            mistakeLimit = sShift("mistakeLimit", 3f, -3f).roundToInt(),
        )
        GameKind.HORSE_JUMP -> copy(
            runnerJumpPercent = sScale("runnerJumpPercent", 0.80f, 1.15f),
            mistakeLimit = sShift("mistakeLimit", 2f, -3f).roundToInt(),
        )
        GameKind.SKY_GLIDER,
        GameKind.RIVER_KAYAK,
        GameKind.COASTER_RUSH,
        GameKind.REEF_DIVE,
        GameKind.FRUIT_NINJA,
        GameKind.SOCCER_GOALIE,
        GameKind.DINO_STOMP,
        GameKind.BALLOON_VOLLEY -> copy(
            mistakeLimit = sShift("mistakeLimit", 2f, -3f).roundToInt(),
        )
        GameKind.ALPINE_SKI,
        GameKind.FLOOR_IS_LAVA -> copy(
            runnerJumpPercent = sScale("runnerJumpPercent", 0.80f, 1.15f),
            mistakeLimit = sShift("mistakeLimit", 2f, -3f).roundToInt(),
        )
        GameKind.ANIMAL_SAFARI -> copy(
            poseHoldSeconds = sScale("poseHoldSeconds", 0.70f, 1.45f),
        )
        GameKind.FREEZE_DANCE -> copy(
            freezeTolerancePercent = sShift("freezeTolerancePercent", 22f, -16f),
            freezeReactionSeconds = sShift("freezeReactionSeconds", 0.35f, -0.30f),
            freezeSeconds = sScale("freezeSeconds", 0.80f, 1.25f),
        )
        GameKind.PENGUIN_PARADE -> copy(
            penguinTravelSeconds = sScale("penguinTravelSeconds", 1.35f, 0.70f),
            penguinLeanPercent = sScale("penguinLeanPercent", 0.80f, 1.20f),
            penguinSteerSpeed = sScale("penguinSteerSpeed", 0.90f, 1.20f),
            mistakeLimit = sShift("mistakeLimit", 3f, -3f).roundToInt(),
        )
        GameKind.METEOR_SHIELD -> copy(
            meteorTravelSeconds = sScale("meteorTravelSeconds", 1.35f, 0.68f),
            meteorSpacingSeconds = sScale("meteorSpacingSeconds", 1.35f, 0.68f),
            meteorRadiusPercent = sScale("meteorRadiusPercent", 1.20f, 0.80f),
            mistakeLimit = sShift("mistakeLimit", 3f, -3f).roundToInt(),
        )
        GameKind.ZOMBIE_STREET -> copy(
            zombieApproachSeconds = sScale("zombieApproachSeconds", 1.25f, 0.75f),
            zombieIntervalSeconds = sScale("zombieIntervalSeconds", 1.30f, 0.70f),
        )
        GameKind.DUCK_POND -> copy(
            duckFlightSeconds = sScale("duckFlightSeconds", 1.25f, 0.75f),
            duckHoldSeconds = sScale("duckHoldSeconds", 0.75f, 1.25f),
        )
        GameKind.SHAPE_GATE -> copy(
            gateTravelSeconds = sScale("gateTravelSeconds", 1.35f, 0.70f),
            gateTolerancePercent = sShift("gateTolerancePercent", 12f, -10f),
        )
        GameKind.YOGA_TRAINER -> copy(
            yogaTrainerHoldSeconds = sScale("yogaTrainerHoldSeconds", 0.67f, 1.50f),
            poseTolerancePercent = sShift("poseTolerancePercent", 10f, -8f),
        )
        GameKind.YOGA_FLOW -> copy(
            yogaFlowHoldSeconds = sScale("yogaFlowHoldSeconds", 0.75f, 1.30f).roundToInt(),
            yogaFlowRestSeconds = sShift("yogaFlowRestSeconds", 4f, -2f).roundToInt(),
            poseTolerancePercent = sShift("poseTolerancePercent", 10f, -8f),
        )
        GameKind.BEAT_STUDIO -> copy(
            studioJamSeconds = sShift("studioJamSeconds", 4f, 0f).roundToInt(),
            studioPadPercent = scale(SettingSpecs.studioPadPercent, if (easy) 1.20f else 0.82f),
        )
        GameKind.MORNING_WORKOUT -> copy(
            workoutWorkSeconds = sScale("workoutWorkSeconds", 0.80f, 1.25f).roundToInt(),
            workoutRestSeconds = sShift("workoutRestSeconds", 5f, -5f).roundToInt(),
            poseTolerancePercent = sShift("poseTolerancePercent", 8f, -6f),
        )
        GameKind.TAEKWONDO_DOJO -> copy(
            taekwondoRepsPerMove = sShift("taekwondoRepsPerMove", -1f, 2f).roundToInt(),
            taekwondoDemoSeconds = sShift("taekwondoDemoSeconds", 2f, -2f).roundToInt(),
            poseTolerancePercent = sShift("poseTolerancePercent", 10f, -8f),
        )
    }
}

object Hands {
    private val PAIRS = listOf(
        PoseLandmarks.LEFT_INDEX to PoseLandmarks.LEFT_WRIST,
        PoseLandmarks.RIGHT_INDEX to PoseLandmarks.RIGHT_WRIST,
    )
    private val FOOT_PAIRS = listOf(
        PoseLandmarks.LEFT_FOOT_INDEX to PoseLandmarks.LEFT_ANKLE,
        PoseLandmarks.RIGHT_FOOT_INDEX to PoseLandmarks.RIGHT_ANKLE,
    )

    fun points(
        player: TrackedPlayer,
        transform: FrameTransform,
        minVisibility: Float,
        mode: LimbInputMode,
    ): List<HandPoint> = points(
        player = player,
        transform = transform,
        minVisibility = minVisibility,
        includeFeet = mode.usesFeet,
        includeHands = mode.usesHands,
        includeButt = mode.usesButt,
    )

    /** Visible hands (fingertip or wrist), feet (toe tip or ankle), and/or butt (hip midpoint). */
    fun points(
        player: TrackedPlayer,
        transform: FrameTransform,
        minVisibility: Float,
        includeFeet: Boolean = false,
        includeHands: Boolean = true,
        includeButt: Boolean = false,
    ): List<HandPoint> {
        val lm = player.landmarks
        fun pick(primary: Int, fallback: Int, isFoot: Boolean): HandPoint? {
            val chosen = lm.getOrNull(primary)?.takeIf { it.visibility >= minVisibility }
                ?: lm.getOrNull(fallback)?.takeIf { it.visibility >= minVisibility }
            return chosen?.let { HandPoint(player.slot, transform.mapX(it.x), transform.mapY(it.y), isFoot = isFoot) }
        }
        val hands = if (includeHands) PAIRS.mapNotNull { (tip, wrist) -> pick(tip, wrist, isFoot = false) } else emptyList()
        val feet = if (includeFeet) FOOT_PAIRS.mapNotNull { (toe, ankle) -> pick(toe, ankle, isFoot = true) } else emptyList()
        val butt = if (includeButt) buttPoint(player, transform, minVisibility) else null
        return if (butt == null) hands + feet else hands + feet + butt
    }

    internal fun buttPoint(
        player: TrackedPlayer,
        transform: FrameTransform,
        minVisibility: Float,
    ): HandPoint? {
        val lm = player.landmarks
        val lh = lm.getOrNull(PoseLandmarks.LEFT_HIP)
            ?.takeIf { it.visibility >= minVisibility && it.x.isFinite() && it.y.isFinite() }
        val rh = lm.getOrNull(PoseLandmarks.RIGHT_HIP)
            ?.takeIf { it.visibility >= minVisibility && it.x.isFinite() && it.y.isFinite() }
        val hx: Float
        val hy: Float
        when {
            lh != null && rh != null -> {
                hx = (lh.x + rh.x) * 0.5f
                hy = (lh.y + rh.y) * 0.5f
            }
            lh != null -> {
                hx = lh.x
                hy = lh.y
            }
            rh != null -> {
                hx = rh.x
                hy = rh.y
            }
            else -> return null
        }
        return HandPoint(player.slot, transform.mapX(hx), transform.mapY(hy), isFoot = false, isButt = true)
    }
}
