package com.activekids.game

import android.content.Context
import android.graphics.Canvas
import com.activekids.audio.SoundFx
import com.activekids.game.bubblepop.BubblePopGame
import com.activekids.game.bubblepop.HandPoint
import com.activekids.game.motion.AnimalSafariGame
import com.activekids.game.motion.BalloonVolleyGame
import com.activekids.game.motion.CoasterRushGame
import com.activekids.game.motion.FloorIsLavaGame
import com.activekids.game.motion.FreezeDanceGame
import com.activekids.game.motion.FruitNinjaGame
import com.activekids.game.motion.GenesisRomInfo
import com.activekids.game.motion.HorseJumpCourse
import com.activekids.game.motion.HorseJumpGame
import com.activekids.game.motion.JetstreamRallyGame
import com.activekids.game.motion.MagicPianoGame
import com.activekids.game.motion.MeteorShieldGame
import com.activekids.game.motion.PenguinParadeGame
import com.activekids.game.motion.RetroSonicGame
import com.activekids.game.motion.SoccerGoalieGame
import com.activekids.game.motion.TaekwondoDojoGame
import com.activekids.game.motion.TrailCharacter
import com.activekids.game.motion.TrailDashGame
import com.activekids.game.motion.TrailStage
import com.activekids.game.motion.TrailStart
import com.activekids.game.motion.TrailZone
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import com.activekids.pose.FrameTransform
import com.activekids.pose.PoseLandmarks
import com.activekids.pose.TrackedPlayer
import com.activekids.settings.AppSettings
import com.activekids.settings.GameDifficulty
import com.activekids.settings.LimbInputMode
import com.activekids.settings.PianoSong
import com.activekids.settings.PianoSpeedLevel
import com.activekids.settings.PianoTrack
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
    /** What counts towards the goal when that is not the score. */
    val objective: Int? = null,
)

internal interface EliminationAwareGame {
    fun setEliminatedPlayers(slots: Set<Int>)
}

/** Games with heart pickups learn which players are missing a heart, so pickups only heal real losses. */
internal interface HeartRecoveryGame {
    fun updateHeartEligibility(eligible: Set<Int>)

    /** False during the warm-up, when hits cannot cost a heart, so protective pickups are not wasted. */
    fun updateHeartsAtRisk(atRisk: Boolean) {}
}

interface Game {
    val kind: GameKind
    val roundFinished: Boolean get() = false
    /** The filmed ride is on screen and supplies its own visual feedback for movement. */
    val firstPersonRideActive: Boolean get() = false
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
    private val enTitle: String,
    private val faTitle: String,
    private val enDescription: String,
    private val faDescription: String,
    private val enCategory: String,
    private val faCategory: String,
    val supportedPlayers: Int,
    val accentColor: Int,
    val secondaryColor: Int,
) {
    BUBBLE_POP(
        "Bubble Pop", "ترکاندن حباب",
        "Bubbles float up. Pop with your hands, kick with your feet, or bump with your butt — catch golden & rainbow bubbles!",
        "حباب‌ها بالا می‌آیند. با دست بترکان، با پا لگد بزن یا با نشیمنگاه ضربه بزن — حباب‌های طلایی و رنگین‌کمانی را بگیر!",
        "ARCADE", "آرکید", 4, 0xFF56CCF2.toInt(), 0xFF3B82F6.toInt(),
    ),
    TRAIL_DASH(
        "Trail Dash", "مسیر دویدن",
        "Run through ${TrailZone.entries.size} worlds, alone or with up to three friends, each with a view of their own! Pick a road at every fork, fly over gorges, free the animals and beat a boss at the end of each world.",
        "تنها یا با دوستانت در ۸ دنیا بدو؛ هر کس تصویر و راه خودش را دارد! سر هر دوراهی راهت را انتخاب کن، از روی دره‌ها بپر، حیوان‌ها را آزاد کن و آخر هر دنیا غولش را شکست بده.",
        "RUNNER", "دوندگی", 4, 0xFF38BDF8.toInt(), 0xFFFACC15.toInt(),
    ),
    HORSE_JUMP(
        "Horse Jump", "پرش با اسب",
        "Ride a real cross-country horse trail! Watch over the horse's ears and jump at every fence & water splash before losing your hearts!",
        "در یک مسیر واقعی سوارکاری بتاز! به روبه‌رو نگاه کن و روی هر مانع و آب‌گذر به موقع بپر پیش از آن‌که قلب‌هایت تمام شود!",
        "RIDING", "سوارکاری", 1, 0xFF4ADE80.toInt(), 0xFFFBBF24.toInt(),
    ),
    JETSTREAM_RALLY(
        "Jetstream Rally", "رالی جت",
        "Lean to dodge obstacles. Skim the walls to recharge, then spread both arms to boost!",
        "با خم شدن از موانع دوری کن. نزدیک دیوار پرواز کن تا شارژ شوی و برای شتاب گرفتن دست‌هایت را باز کن!",
        "RACING", "مسابقه", 1, 0xFF35E6FF.toInt(), 0xFFFF9642.toInt(),
    ),
    COASTER_RUSH(
        "Coaster Rush", "ترن هوایی",
        "Ride a real bobsled coaster solo or duo! Throw hands up on big drops, lean into turns & duck low on cue!",
        "تک‌نفره یا دونفره سوار ترن هوایی واقعی شو! در سقوط‌ها دست‌ها را بالا ببر، در پیچ‌ها خم شو و به موقع سرت را بدزد!",
        "THRILL POV", "هیجانی", 2, 0xFFFB923C.toInt(), 0xFFFACC15.toInt(),
    ),
    FRUIT_NINJA(
        "Fruit Punch", "برش میوه",
        "Sweep either hand through flying fruit. Slice a whole bunch for a combo and let the bombs fall.",
        "با هر دو دست میوه‌های در حال پرواز را ببر! چند میوه را با هم ببر تا کمبو بگیری و مراقب بمب‌ها باش.",
        "ARCADE", "آرکید", 2, 0xFFEF4444.toInt(), 0xFFFACC15.toInt(),
    ),
    SOCCER_GOALIE(
        "Soccer Goalie", "دروازه‌بان فوتبال",
        "Watch the striker's kick and dive, punch-clear, or kick-save curling shots & golden power blasts!",
        "شوت مهاجم را ببین و با شیرجه، مشت یا پا شوت‌های کات‌دار و توپ‌های طلایی را مهار کن!",
        "SPORTS", "ورزشی", 2, 0xFF4ADE80.toInt(), 0xFF38BDF8.toInt(),
    ),
    FLOOR_IS_LAVA(
        "Floor Is Lava", "زمین گدازه‌ای",
        "Step onto glowing rock islands & grab ember gems before the living-room floor erupts into lava!",
        "روی جزیره‌های سنگی درخشان برو و جواهرات آتشین را بردار پیش از آن‌که زمین پر از گدازه شود!",
        "PARTY", "دورهمی", 3, 0xFFFB923C.toInt(), 0xFFEF4444.toInt(),
    ),
    BALLOON_VOLLEY(
        "Balloon Volley", "والیبال بادکنکی",
        "Real-physics Left vs Right volleyball! Hit or kick the single ball over the net — let it touch your floor and lose a heart!",
        "والیبال چپ در برابر راست با فیزیک واقعی! توپ را با دست یا پا از روی تور بفرست — اگر به زمینت بخورد یک قلب کم می‌شود!",
        "SPORTS", "ورزشی", 2, 0xFFF472B6.toInt(), 0xFF38BDF8.toInt(),
    ),
    ANIMAL_SAFARI(
        "Animal Safari", "سافاری حیوانات",
        "Listen to each animal, copy its move and collect all 18 photo stamps!",
        "به صدای هر حیوان گوش بده، حرکتش را تقلید کن و هر ۱۸ مهر عکاسی حیوانات را جمع کن!",
        "PARTY", "دورهمی", 4, 0xFFFACC15.toInt(), 0xFF4ADE80.toInt(),
    ),
    FREEZE_DANCE(
        "Freeze Dance", "رقص و مجسمه",
        "Groove to charge your Dance Meter, then freeze like a statue when music stops!",
        "برقص تا نوار رقصت پر شود و وقتی موسیقی قطع شد مثل مجسمه بی‌حرکت بمان!",
        "PARTY", "دورهمی", 4, 0xFFF472B6.toInt(), 0xFF38BDF8.toInt(),
    ),
    PENGUIN_PARADE(
        "Penguin Parade", "رژه پنگوئن‌ها",
        "Keep feet planted and lean to steer your penguin toward fish & aurora boosts!",
        "پاها را ثابت نگه دار و با خم شدن به چپ و راست پنگوئنت را به سمت ماهی‌ها و تقویت‌کننده‌های شفق هدایت کن!",
        "BALANCE", "تعادلی", 1, 0xFF60A5FA.toInt(), 0xFF2DD4BF.toInt(),
    ),
    METEOR_SHIELD(
        "Meteor Shield", "سپر شهاب‌سنگ",
        "Defend the moon base with hand & foot plasma shields before meteors strike!",
        "با سپرهای پلاسمای دست و پا از پایگاه ماه در برابر برخورد شهاب‌سنگ‌ها دفاع کن!",
        "DEFENSE", "دفاعی", 2, 0xFFFB923C.toInt(), 0xFF818CF8.toInt(),
    ),
    TAEKWONDO_DOJO(
        "Taekwondo Dojo", "دوجوی تکواندو",
        "Train in a Korean dojang with kicking paddles, reactive blocks, velocity power scoring & pine board breaking!",
        "در باشگاه تکواندو با میت ضربه، دفاع‌های واکنشی، امتیاز قدرت ضربه و شکستن تخته چوبی تمرین کن!",
        "MARTIAL ARTS", "رزمی", 4, 0xFFEF4444.toInt(), 0xFFF59E0B.toInt(),
    ),
    DUCK_POND(
        "Duck Pond", "برکه اردک‌ها",
        "Look for mallards, wood ducks and geese lifting off the pond. Kick or hip bump to tag birds. Let aircraft marked SKIP pass safely!",
        "اردک‌ها و غازهای در حال پرواز را نشانه‌گیری کن و با لگد یا حرکت لگن حباب بزن. بگذار هواپیماهای «نزن» رد شوند!",
        "ARCADE", "آرکید", 1, 0xFF50E0CB.toInt(), 0xFFFFB745.toInt(),
    ),
    ZOMBIE_STREET(
        "Zombie Street", "خیابان زامبی",
        "Step sideways to move your shotgun. Point with either hand, then kick or hip bump to shoot the approaching zombies!",
        "به چپ و راست گام بردار تا شاتگان حرکت کند. با یک دست نشانه بگیر و با لگد یا حرکت لگن به زامبی‌ها شلیک کن!",
        "ARCADE", "آرکید", 1, 0xFFA5FBDD.toInt(), 0xFFFFAC68.toInt(),
    ),
    MAGIC_PIANO(
        "Magic Piano", "پیانوی جادویی",
        "Pick a song and speed level! Tap the falling piano tiles across 4 lanes to play real music solo or duet.",
        "یک آهنگ و سرعت انتخاب کن! کاشی‌های پیانو را در ۴ ستون بزن تا تک‌نفره یا دونفره موسیقی واقعی بنوازی.",
        "RHYTHM", "ریتم و موسیقی", 2, 0xFFFF6B9D.toInt(), 0xFFA855F7.toInt(),
    ),
    RETRO_SONIC(
        "Sega Genesis", "سگا جنسیس",
        "Play real Sega Genesis ROMs (Sonic & more) with your body! Share or import .md/.bin/.zip games, pick one, and run, jump & Spin Dash!",
        "بازی‌های واقعی سگا جنسیس (سونیک و دیگر بازی‌ها) را با حرکت بدنت بازی کن! فایل بازی را وارد کن و بدو، بپر و چرخش سریع بزن!",
        "RETRO SEGA", "سگا کلاسیک", 1, 0xFF2563EB.toInt(), 0xFFFACC15.toInt(),
    );

    val title: String get() = tr(enTitle, faTitle)
    val description: String get() = tr(enDescription, faDescription)
    val category: String get() = tr(enCategory, faCategory)

    fun playerLimit(configuredPlayers: Int): Int = minOf(configuredPlayers, supportedPlayers)

    fun playersLabel(configuredPlayers: Int): String {
        val limit = playerLimit(configuredPlayers)
        return if (limit == 1) tr("Solo", "تک‌نفره")
        else tr("1–$limit Players", "۱ تا ${AppLocale.num(limit)} نفره")
    }

    fun offset(delta: Int): GameKind = entries[(ordinal + delta).mod(entries.size)]
    val previous: GameKind get() = offset(-1)
    val next: GameKind get() = offset(1)

    val supportsLimbMode: Boolean
        get() = when (this) {
            BUBBLE_POP, METEOR_SHIELD -> true
            else -> false
        }

    internal val backgroundMusic: SoundFx.Music?
        get() = when (this) {
            BUBBLE_POP, METEOR_SHIELD, FRUIT_NINJA, DUCK_POND -> SoundFx.Music.ARCADE
            TRAIL_DASH, HORSE_JUMP, COASTER_RUSH, PENGUIN_PARADE, SOCCER_GOALIE, FLOOR_IS_LAVA -> SoundFx.Music.TRAIL
            JETSTREAM_RALLY -> SoundFx.Music.REDSHIFT
            BALLOON_VOLLEY, ANIMAL_SAFARI -> SoundFx.Music.DREAM
            TAEKWONDO_DOJO -> SoundFx.Music.DOJO_PULSE
            ZOMBIE_STREET -> SoundFx.Music.MIDNIGHT_ROAD
            FREEZE_DANCE, MAGIC_PIANO, RETRO_SONIC -> null
        }

    internal val backgroundPlaylist: List<SoundFx.Music>
        get() = when (this) {
            BUBBLE_POP, METEOR_SHIELD, FRUIT_NINJA, DUCK_POND -> SoundFx.Music.ARCADE_PLAYLIST
            TRAIL_DASH, HORSE_JUMP, COASTER_RUSH, PENGUIN_PARADE, SOCCER_GOALIE, FLOOR_IS_LAVA -> SoundFx.Music.RUNNER_PLAYLIST
            JETSTREAM_RALLY -> SoundFx.Music.JETSTREAM_PLAYLIST
            BALLOON_VOLLEY, ANIMAL_SAFARI -> SoundFx.Music.PARTY_PLAYLIST
            TAEKWONDO_DOJO -> SoundFx.Music.GROOVE_PLAYLIST
            ZOMBIE_STREET -> SoundFx.Music.MIDNIGHT_PLAYLIST
            FREEZE_DANCE, MAGIC_PIANO, RETRO_SONIC -> emptyList()
        }

    fun create(
        settings: AppSettings, sound: SoundFx, progress: GameProgressRepository? = null, context: Context? = null,
        trailCharacter: TrailCharacter = TrailCharacter.DASH,
        /** The act of Trail Dash to play, or null for one short round of the length in the settings. */
        trailStart: TrailStart? = TrailStart(TrailStage.FIRST),
        horseFullCourse: Boolean = true, zombieStartIndoors: Boolean = false,
        pianoSong: PianoSong = settings.pianoSong,
        pianoSpeedLevel: PianoSpeedLevel = settings.pianoSpeedLevel,
        pianoTrack: PianoTrack = PianoTrack.fromBuiltIn(pianoSong),
        segaRom: GenesisRomInfo? = null,
    ): Game {
        val trailAct = trailStart.takeIf { this == TRAIL_DASH }
        val horseCourse = this == HORSE_JUMP && horseFullCourse
        val round = when {
            trailAct != null -> settings.copy(
                roundSeconds = TrailStage.actSeconds(settings),
                playFullRound = true,
            )
            horseCourse -> settings.copy(
                roundSeconds = HorseJumpCourse.PLAY_DURATION_SECONDS,
                playFullRound = true,
            )
            else -> settings
        }
        val fullDurationMs = round.roundSeconds * 1000L
        val playableMs = if (horseCourse) HorseJumpCourse.PLAY_DURATION_MS else trailAct?.playMs(settings) ?: fullDurationMs
        val limitedRound = round.copy(maxPlayers = playerLimit(round.maxPlayers))
        val tuned = limitedRound.effectiveFor(this)
        if (this == TAEKWONDO_DOJO) return TaekwondoDojoGame(tuned, sound, progress, context)
        if (this == RETRO_SONIC) return RetroSonicGame(context, sound.output, initialRom = segaRom)
        val game = when (this) {
            BUBBLE_POP -> BubblePopGame(tuned, sound, context)
            TRAIL_DASH -> TrailDashGame(tuned, sound, context, trailCharacter, trailAct, playableMs)
            HORSE_JUMP -> HorseJumpGame(tuned, sound, context, playableMs)
            JETSTREAM_RALLY -> JetstreamRallyGame(tuned, sound, context)
            COASTER_RUSH -> CoasterRushGame(tuned, sound, context)
            FRUIT_NINJA -> FruitNinjaGame(tuned, sound, context)
            SOCCER_GOALIE -> SoccerGoalieGame(tuned, sound, context)
            FLOOR_IS_LAVA -> FloorIsLavaGame(tuned, sound, context)
            BALLOON_VOLLEY -> BalloonVolleyGame(tuned, sound, context)
            ANIMAL_SAFARI -> AnimalSafariGame(tuned, sound, context)
            FREEZE_DANCE -> FreezeDanceGame(tuned, sound)
            PENGUIN_PARADE -> PenguinParadeGame(tuned, sound, context)
            METEOR_SHIELD -> MeteorShieldGame(tuned, sound, context)
            ZOMBIE_STREET -> com.activekids.game.motion.ZombieStreetGame(tuned, sound, context, indoors = zombieStartIndoors)
            DUCK_POND -> com.activekids.game.motion.DuckPondGame(tuned, sound, context)
            MAGIC_PIANO -> MagicPianoGame(tuned, sound, pianoTrack, pianoSpeedLevel, playableMs)
            TAEKWONDO_DOJO, RETRO_SONIC -> error("Handled above")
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
        return ObjectiveGame(game, limitedRound, sound, progress, playableMs)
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
        GameKind.JETSTREAM_RALLY -> copy(
            jetSpeedKmh = sScale("jetSpeedKmh", .83f, 1.25f),
            jetLeanPercent = sShift("jetLeanPercent", -5f, 5f),
            jetObstaclePercent = sShift("jetObstaclePercent", -5f, 5f),
            mistakeLimit = sShift("mistakeLimit", 2f, -3f).roundToInt(),
        )
        GameKind.COASTER_RUSH,
        GameKind.FRUIT_NINJA,
        GameKind.SOCCER_GOALIE,
        GameKind.BALLOON_VOLLEY,
        GameKind.MAGIC_PIANO -> copy(
            mistakeLimit = sShift("mistakeLimit", 2f, -3f).roundToInt(),
        )
        GameKind.FLOOR_IS_LAVA -> copy(
            runnerJumpPercent = sScale("runnerJumpPercent", 0.80f, 1.15f),
            mistakeLimit = sShift("mistakeLimit", 2f, -3f).roundToInt(),
        )
        GameKind.ANIMAL_SAFARI -> this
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
        GameKind.TAEKWONDO_DOJO -> copy(
            taekwondoRepsPerMove = sShift("taekwondoRepsPerMove", -1f, 2f).roundToInt(),
            taekwondoDemoSeconds = sShift("taekwondoDemoSeconds", 2f, -2f).roundToInt(),
            poseTolerancePercent = sShift("poseTolerancePercent", 10f, -8f),
        )
        GameKind.RETRO_SONIC -> this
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
