package com.activekids.game.motion

import com.activekids.audio.SoundFx
import com.activekids.i18n.tr
import com.activekids.settings.WorkoutDuration
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

internal enum class WorkoutPhase(
    private val enTitle: String,
    private val faTitle: String,
    val accentColor: Int,
    val music: SoundFx.Music,
    val playlist: List<SoundFx.Music>,
) {
    WARM_UP("Warm-Up", "گرم‌کردن", 0xFFFBBF24.toInt(), SoundFx.Music.DANCE_TROPICAL, SoundFx.Music.WORKOUT_WARMUP_PLAYLIST),
    CARDIO("Cardio Wake-Up", "هوازی پرانرژی", 0xFFFB7185.toInt(), SoundFx.Music.DANCE_POP, SoundFx.Music.WORKOUT_CARDIO_PLAYLIST),
    STRENGTH("Full-Body Strength", "قدرتی کل بدن", 0xFF34D399.toInt(), SoundFx.Music.STUDIO_GROOVE, SoundFx.Music.WORKOUT_STRENGTH_PLAYLIST),
    COOLDOWN("Cool-Down Stretch", "کشش سرد کردن", 0xFF38BDF8.toInt(), SoundFx.Music.YOGA_ZEN, SoundFx.Music.ZEN_PLAYLIST);

    val title: String get() = tr(enTitle, faTitle)
}

internal enum class ExerciseTrackingKind {
    ARMS_OVERHEAD,
    SQUAT,
    SQUAT_REACH,
    ALT_KNEE,
    ALT_PUNCH,
    ALT_SIDE_REACH,
    ALT_KICK,
    HOLD_STRETCH,
}

internal object WorkoutGuides {
    private val shoulder = Point(-0.38f, -1f)
    private val hip = Point(-0.22f, 0f)
    private val stand = GuideLimb(hip, Point(-0.25f, 0.85f), Point(-0.28f, 1.70f))
    private val seatedButterflyLeg = GuideLimb(hip, Point(-0.88f, 0.34f), Point(-0.18f, 0.60f))
    private val seatedStraddleLeg = GuideLimb(hip, Point(-0.78f, 0.30f), Point(-1.34f, 0.58f))
    private val seatedCrossLeg = GuideLimb(hip, Point(-0.82f, 0.34f), Point(-0.08f, 0.56f))
    private val naturalOverheadArm = GuideLimb(shoulder, Point(-0.40f, -1.46f), Point(-0.36f, -1.92f))

    val OVERHEAD_LOW = PoseGuide.REST
    val OVERHEAD_HIGH = PoseGuide.HIGH

    val STAR_WIDE_HIGH = PoseGuide(
        GuideLimb(shoulder, Point(-0.80f, -1.32f), Point(-1.16f, -1.66f)),
        GuideLimb(shoulder.mirrored(), Point(0.80f, -1.32f), Point(1.16f, -1.66f)),
        stand,
        stand.mirrored(),
    )

    val SIDE_REACH_LEFT = PoseGuide(
        GuideLimb(Point(-0.46f, -0.94f), Point(-0.58f, -0.50f), Point(-0.62f, -0.08f)),
        GuideLimb(Point(0.28f, -1.04f), Point(0.06f, -1.48f), Point(-0.28f, -1.84f)),
        stand,
        stand.mirrored(),
    )

    val KNEE_UP_LEFT = PoseGuide(
        GuideLimb(shoulder, Point(-0.64f, -0.62f), Point(-0.44f, -0.22f)),
        GuideLimb(shoulder.mirrored(), Point(0.68f, -0.82f), Point(0.44f, -1.24f)),
        GuideLimb(hip, Point(-0.30f, -0.10f), Point(-0.30f, 0.64f)),
        stand.mirrored(),
    )

    val HIGH_KNEE_LEFT = PoseGuide(
        GuideLimb(shoulder, Point(-0.68f, -0.64f), Point(-0.46f, -0.28f)),
        GuideLimb(shoulder.mirrored(), Point(0.72f, -0.86f), Point(0.38f, -1.30f)),
        GuideLimb(hip, Point(-0.32f, -0.22f), Point(-0.30f, 0.52f)),
        stand.mirrored(),
    )

    val CROSS_CRUNCH_LEFT = PoseGuide(
        GuideLimb(shoulder, Point(-0.76f, -1.08f), Point(-0.50f, -1.40f)),
        GuideLimb(shoulder.mirrored(), Point(0.18f, -0.52f), Point(-0.12f, -0.92f)),
        GuideLimb(hip, Point(-0.28f, -0.20f), Point(-0.26f, 0.56f)),
        stand.mirrored(),
    )

    val PUNCH_LEFT = PoseGuide(
        GuideLimb(shoulder, Point(-0.84f, -0.98f), Point(-1.28f, -0.98f)),
        GuideLimb(shoulder.mirrored(), Point(0.56f, -0.78f), Point(0.20f, -1.10f)),
        GuideLimb(hip, Point(-0.42f, 0.78f), Point(-0.56f, 1.56f)),
        GuideLimb(hip.mirrored(), Point(0.42f, 0.78f), Point(0.56f, 1.56f)),
    )

    val SQUAT_READY = PoseGuide(
        GuideLimb(shoulder, Point(-0.54f, -0.64f), Point(-0.18f, -0.78f)),
        GuideLimb(shoulder.mirrored(), Point(0.54f, -0.64f), Point(0.18f, -0.78f)),
        GuideLimb(hip, Point(-0.40f, 0.78f), Point(-0.48f, 1.58f)),
        GuideLimb(hip.mirrored(), Point(0.40f, 0.78f), Point(0.48f, 1.58f)),
    )

    val SQUAT_DOWN = PoseGuide(
        GuideLimb(shoulder, Point(-0.56f, -0.88f), Point(-0.72f, -0.78f)),
        GuideLimb(shoulder.mirrored(), Point(0.56f, -0.88f), Point(0.72f, -0.78f)),
        GuideLimb(hip, Point(-0.56f, 0.42f), Point(-0.36f, 1.18f)),
        GuideLimb(hip.mirrored(), Point(0.56f, 0.42f), Point(0.36f, 1.18f)),
    )

    val PRESS_RACK = PoseGuide(
        GuideLimb(shoulder, Point(-0.78f, -0.92f), Point(-0.48f, -0.76f)),
        GuideLimb(shoulder.mirrored(), Point(0.78f, -0.92f), Point(0.48f, -0.76f)),
        stand,
        stand.mirrored(),
    )

    val LUNGE_STANCE = PoseGuide(
        GuideLimb(shoulder, Point(-0.54f, -0.58f), Point(-0.24f, -0.68f)),
        GuideLimb(shoulder.mirrored(), Point(0.54f, -0.58f), Point(0.24f, -0.68f)),
        GuideLimb(hip, Point(-0.38f, 0.78f), Point(-0.44f, 1.56f)),
        GuideLimb(hip.mirrored(), Point(0.38f, 0.78f), Point(0.44f, 1.56f)),
    )

    val LUNGE_DOWN = PoseGuide(
        GuideLimb(shoulder, Point(-0.56f, -0.52f), Point(-0.26f, -0.02f)),
        GuideLimb(shoulder.mirrored(), Point(0.56f, -0.52f), Point(0.26f, -0.02f)),
        GuideLimb(hip, Point(-0.46f, 0.38f), Point(-0.48f, 1.12f)),
        GuideLimb(hip.mirrored(), Point(0.46f, 0.46f), Point(0.50f, 1.18f)),
    )

    val SIDE_KICK_LEFT = PoseGuide(
        GuideLimb(shoulder, Point(-0.62f, -0.72f), Point(-0.26f, -0.96f)),
        GuideLimb(shoulder.mirrored(), Point(0.62f, -0.72f), Point(0.26f, -0.96f)),
        GuideLimb(hip, Point(-0.78f, 0.36f), Point(-1.28f, 0.56f)),
        stand.mirrored(),
    )

    val SUMO_STAND = PoseGuide(
        GuideLimb(shoulder, Point(-0.52f, -0.64f), Point(-0.12f, -0.72f)),
        GuideLimb(shoulder.mirrored(), Point(0.52f, -0.64f), Point(0.12f, -0.72f)),
        GuideLimb(hip, Point(-0.56f, 0.74f), Point(-0.86f, 1.48f)),
        GuideLimb(hip.mirrored(), Point(0.56f, 0.74f), Point(0.86f, 1.48f)),
    )

    val SUMO_DOWN = PoseGuide(
        GuideLimb(shoulder, Point(-0.52f, -0.66f), Point(-0.10f, -0.70f)),
        GuideLimb(shoulder.mirrored(), Point(0.52f, -0.66f), Point(0.10f, -0.70f)),
        GuideLimb(hip, Point(-0.86f, 0.44f), Point(-0.92f, 1.22f)),
        GuideLimb(hip.mirrored(), Point(0.86f, 0.44f), Point(0.92f, 1.22f)),
    )

    val WOODCHOP_LEFT = PoseGuide(
        GuideLimb(shoulder, Point(-0.68f, -0.56f), Point(-0.98f, -0.18f)),
        GuideLimb(shoulder.mirrored(), Point(-0.34f, -0.58f), Point(-0.82f, -0.12f)),
        GuideLimb(hip, Point(-0.44f, 0.76f), Point(-0.60f, 1.52f)),
        GuideLimb(hip.mirrored(), Point(0.44f, 0.76f), Point(0.60f, 1.52f)),
    )

    val CHEST_OPEN = PoseGuide(
        GuideLimb(shoulder, Point(-0.86f, -0.88f), Point(-1.28f, -0.82f)),
        GuideLimb(shoulder.mirrored(), Point(0.86f, -0.88f), Point(1.28f, -0.82f)),
        stand,
        stand.mirrored(),
    )

    val GOALPOST_STRETCH = PoseGuide(
        GuideLimb(shoulder, Point(-0.84f, -0.98f), Point(-0.88f, -1.46f)),
        GuideLimb(shoulder.mirrored(), Point(0.84f, -0.98f), Point(0.88f, -1.46f)),
        stand,
        stand.mirrored(),
    )

    val SEATED_BUTTERFLY = PoseGuide(
        GuideLimb(shoulder, Point(-0.56f, -0.50f), Point(-0.32f, 0.14f)),
        GuideLimb(shoulder.mirrored(), Point(0.56f, -0.50f), Point(0.32f, 0.14f)),
        seatedButterflyLeg,
        seatedButterflyLeg.mirrored(),
    )

    val SEATED_STRADDLE = PoseGuide(
        GuideLimb(shoulder, Point(-0.76f, -0.62f), Point(-1.12f, -0.14f)),
        GuideLimb(shoulder.mirrored(), Point(0.76f, -0.62f), Point(1.12f, -0.14f)),
        seatedStraddleLeg,
        seatedStraddleLeg.mirrored(),
    )

    val SEATED_SIDE_LEFT = PoseGuide(
        GuideLimb(Point(-0.44f, -0.94f), Point(-0.62f, -0.48f), Point(-0.76f, 0.04f)),
        GuideLimb(Point(0.30f, -1.04f), Point(0.08f, -1.48f), Point(-0.24f, -1.84f)),
        seatedCrossLeg,
        seatedCrossLeg.mirrored(),
    )

    val SEATED_SUNRISE = PoseGuide(
        naturalOverheadArm,
        naturalOverheadArm.mirrored(),
        seatedCrossLeg,
        seatedCrossLeg.mirrored(),
    )

    val BREATHE_EXHALE = PoseGuide(
        GuideLimb(Point(-0.37f, -0.98f), Point(-0.52f, -0.52f), Point(-0.46f, -0.06f)),
        GuideLimb(Point(0.37f, -0.98f), Point(0.52f, -0.52f), Point(0.46f, -0.06f)),
        stand,
        stand.mirrored(),
    )

    val BREATHE_INHALE = PoseGuide(
        GuideLimb(Point(-0.41f, -1.04f), Point(-0.84f, -0.84f), Point(-1.08f, -1.24f)),
        GuideLimb(Point(0.41f, -1.04f), Point(0.84f, -0.84f), Point(1.08f, -1.24f)),
        stand,
        stand.mirrored(),
    )

    val BREATHE_SEATED_EXHALE = PoseGuide(
        GuideLimb(Point(-0.37f, -0.98f), Point(-0.54f, -0.52f), Point(-0.44f, -0.02f)),
        GuideLimb(Point(0.37f, -0.98f), Point(0.54f, -0.52f), Point(0.44f, -0.02f)),
        seatedCrossLeg,
        seatedCrossLeg.mirrored(),
    )

    val BREATHE_SEATED_INHALE = PoseGuide(
        GuideLimb(Point(-0.41f, -1.04f), Point(-0.84f, -0.84f), Point(-1.08f, -1.24f)),
        GuideLimb(Point(0.41f, -1.04f), Point(0.84f, -0.84f), Point(1.08f, -1.24f)),
        seatedCrossLeg,
        seatedCrossLeg.mirrored(),
    )

    private fun Point.mirrored() = copy(x = -x)
}

internal enum class MorningExercise(
    private val enTitle: String,
    private val faTitle: String,
    val phase: WorkoutPhase,
    val trackingKind: ExerciseTrackingKind,
    val guideA: PoseGuide,
    val guideB: PoseGuide,
    val tempoMs: Long,
    private val enCue: String,
    private val faCue: String,
    private val enMotionHint: String,
    private val faMotionHint: String,
    val kcalPerMin: Float,
    val workScale: Float = 1f,
    val restBeforeScale: Float = 1f,
    val seated: Boolean = false,
) {
    OVERHEAD_REACH(
        "Overhead Reach", "کشش دست به آسمان",
        WorkoutPhase.WARM_UP, ExerciseTrackingKind.ARMS_OVERHEAD,
        WorkoutGuides.OVERHEAD_LOW, WorkoutGuides.OVERHEAD_HIGH, 1400L,
        "Sweep both arms down by your sides, then reach tall to the ceiling",
        "هر دو دست را کنار بدن پایین بیاور و بعد بلند به سمت سقف بکش",
        "ARMS DOWN ↕ SKY", "دست پایین ↕ آسمان", 4.5f,
    ),
    SIDE_REACH(
        "Torso Side Reaches", "کشش پهلوی بالاتنه",
        WorkoutPhase.WARM_UP, ExerciseTrackingKind.ALT_SIDE_REACH,
        WorkoutGuides.SIDE_REACH_LEFT, WorkoutGuides.SIDE_REACH_LEFT.mirrored(), 1300L,
        "Reach overhead side to side to wake up your shoulders and waist",
        "دست‌ها را یکی‌درمیان بالای سر به چپ و راست بکش تا شانه و کمر بیدار شوند",
        "REACH LEFT ↔ RIGHT", "کشش چپ ↔ راست", 4.5f,
    ),
    WARMUP_MARCH(
        "Warm-Up March", "درجا زدن گرم‌کردن",
        WorkoutPhase.WARM_UP, ExerciseTrackingKind.ALT_KNEE,
        WorkoutGuides.KNEE_UP_LEFT, WorkoutGuides.KNEE_UP_LEFT.mirrored(), 900L,
        "March briskly in place lifting knees waist high and swinging arms",
        "با انرژی درجا بزن، زانوها را تا کمر بالا بیاور و دست‌ها را تکان بده",
        "LEFT KNEE ↔ RIGHT KNEE", "زانوی چپ ↔ زانوی راست", 5.5f,
    ),
    ARM_OPENER(
        "Wide Arm Sweeps", "چرخش بازِ دست‌ها",
        WorkoutPhase.WARM_UP, ExerciseTrackingKind.ARMS_OVERHEAD,
        WorkoutGuides.OVERHEAD_LOW, WorkoutGuides.STAR_WIDE_HIGH, 1400L,
        "Circle your arms wide overhead with deep morning breaths",
        "دست‌ها را باز و دایره‌ای بالای سر ببر و نفس عمیق صبحگاهی بکش",
        "DOWN ↕ WIDE HIGH", "پایین ↕ باز و بالا", 4.8f,
    ),
    JUMPING_JACKS(
        "Jumping Jacks", "پروانه",
        WorkoutPhase.CARDIO, ExerciseTrackingKind.ARMS_OVERHEAD,
        WorkoutGuides.OVERHEAD_LOW, PoseGuide.VICTORY_STAR, 750L,
        "Jump feet wide and clap overhead, then hop back together",
        "با پرش پاها را باز کن و دست‌ها را بالای سر بزن، سپس دوباره جمع شو",
        "JUMP OUT ↕ TOGETHER", "پرش باز ↕ بسته", 9.5f,
    ),
    HIGH_KNEES(
        "High Knees", "زانو بلند",
        WorkoutPhase.CARDIO, ExerciseTrackingKind.ALT_KNEE,
        WorkoutGuides.HIGH_KNEE_LEFT, WorkoutGuides.HIGH_KNEE_LEFT.mirrored(), 650L,
        "Drive alternating knees high toward your chest in a quick jog",
        "مثل دویدن سریع، زانوها را یکی‌درمیان تا نزدیک سینه بالا بیاور",
        "FAST LEFT ↔ RIGHT", "سریع چپ ↔ راست", 10.0f,
    ),
    CROSS_CRUNCH(
        "Standing Cross Crunches", "کرانچ ضربدری ایستاده",
        WorkoutPhase.CARDIO, ExerciseTrackingKind.ALT_KNEE,
        WorkoutGuides.CROSS_CRUNCH_LEFT, WorkoutGuides.CROSS_CRUNCH_LEFT.mirrored(), 950L,
        "Twist opposite elbow toward your lifted knee each rep",
        "در هر حرکت آرنج مخالف را به سمت زانوی بالاآمده بچرخان",
        "ELBOW ↔ OPPOSITE KNEE", "آرنج ↔ زانوی مخالف", 8.0f,
    ),
    SHADOW_BOXING(
        "Shadow Boxing Jabs", "مشت‌زنی هوازی",
        WorkoutPhase.CARDIO, ExerciseTrackingKind.ALT_PUNCH,
        WorkoutGuides.PUNCH_LEFT, WorkoutGuides.PUNCH_LEFT.mirrored(), 750L,
        "Keep knees light and throw crisp left-right punches",
        "زانوها را سبک نگه دار و مشت‌های سریع و محکم چپ و راست بزن",
        "JAB LEFT ↔ RIGHT", "مشت چپ ↔ راست", 9.0f,
    ),
    SQUATS(
        "Bodyweight Squats", "اسکات",
        WorkoutPhase.STRENGTH, ExerciseTrackingKind.SQUAT,
        WorkoutGuides.SQUAT_READY, WorkoutGuides.SQUAT_DOWN, 1400L,
        "Push hips back into a chair squat, then stand up strong",
        "لگن را مثل نشستن روی صندلی عقب ببر و با قدرت بلند شو",
        "STAND ↕ SQUAT LOW", "ایستاده ↕ نشست اسکات", 7.8f,
    ),
    SKY_PRESS(
        "Overhead Sky Press", "پرس دست به بالا",
        WorkoutPhase.STRENGTH, ExerciseTrackingKind.ARMS_OVERHEAD,
        WorkoutGuides.PRESS_RACK, WorkoutGuides.OVERHEAD_HIGH, 1150L,
        "Hold fists near shoulders and press straight overhead",
        "مشت‌ها را کنار شانه بگیر و صاف به بالای سر فشار بده",
        "SHOULDERS ↕ OVERHEAD", "شانه ↕ بالای سر", 6.5f,
    ),
    SQUAT_REACH(
        "Squat-to-Sky Reach", "اسکات و کشش بالا",
        WorkoutPhase.STRENGTH, ExerciseTrackingKind.SQUAT_REACH,
        WorkoutGuides.SQUAT_DOWN, WorkoutGuides.OVERHEAD_HIGH, 1450L,
        "Drop into a squat, then explode tall reaching both hands high",
        "پایین برو و اسکات بزن، سپس پرانرژی بلند شو و هر دو دست را بالا بکش",
        "SQUAT LOW ↕ REACH HIGH", "اسکات پایین ↕ کشش بالا", 8.8f,
    ),
    LUNGES(
        "Morning Split Squats", "لانج صبحگاهی",
        WorkoutPhase.STRENGTH, ExerciseTrackingKind.SQUAT,
        WorkoutGuides.LUNGE_STANCE, WorkoutGuides.LUNGE_DOWN, 1450L,
        "Stagger your stance slightly, bend both knees down, then press tall",
        "یک پا کمی جلوتر، هر دو زانو را خم کن و دوباره صاف بایست",
        "DROP DOWN ↕ STAND UP", "پایین ↕ بالا", 8.2f,
    ),
    SIDE_KICKS(
        "Standing Side Kicks", "لگد به پهلو",
        WorkoutPhase.STRENGTH, ExerciseTrackingKind.ALT_KICK,
        WorkoutGuides.SIDE_KICK_LEFT, WorkoutGuides.SIDE_KICK_LEFT.mirrored(), 1100L,
        "Balance steady and kick one leg wide out to each side",
        "تعادلت را حفظ کن و پاها را یکی‌درمیان به دو طرف لگد بزن",
        "KICK LEFT ↔ RIGHT", "لگد چپ ↔ راست", 7.5f,
    ),
    SUMO_SQUATS(
        "Wide Sumo Squats", "اسکات سومو",
        WorkoutPhase.STRENGTH, ExerciseTrackingKind.SQUAT,
        WorkoutGuides.SUMO_STAND, WorkoutGuides.SUMO_DOWN, 1450L,
        "Step feet wide apart, sink knees wide, and drive back tall",
        "پاها را خیلی باز کن، با زانوهای باز پایین برو و محکم بالا بیا",
        "WIDE SQUAT ↕ STAND", "اسکات باز ↕ ایستاده", 8.0f,
    ),
    CORE_WOODCHOPS(
        "Diagonal Woodchops", "چرخش اریب شکم",
        WorkoutPhase.STRENGTH, ExerciseTrackingKind.ALT_PUNCH,
        WorkoutGuides.WOODCHOP_LEFT, WorkoutGuides.WOODCHOP_LEFT.mirrored(), 1100L,
        "Swing both hands across your torso side-to-side engaging core",
        "هر دو دست را به‌صورت اریب از یک سمت به سمت دیگر بدن تاب بده",
        "CHOP LEFT ↔ RIGHT", "چرخش چپ ↔ راست", 7.4f,
    ),
    CHEST_OPENER(
        "Open Chest Stretch", "کشش باز کردن سینه",
        WorkoutPhase.COOLDOWN, ExerciseTrackingKind.HOLD_STRETCH,
        WorkoutGuides.CHEST_OPEN, WorkoutGuides.CHEST_OPEN, 2400L,
        "Open both arms wide behind your shoulders and lift your chest",
        "هر دو دست را کاملاً باز کن و قفسه سینه را آرام بالا بگیر",
        "OPEN ARMS WIDE • BREATHE", "دست‌ها باز • نفس عمیق", 2.5f,
        workScale = 0.85f,
    ),
    STRETCH_LEFT(
        "Left Side Stretch", "کشش پهلوی چپ",
        WorkoutPhase.COOLDOWN, ExerciseTrackingKind.HOLD_STRETCH,
        WorkoutGuides.SIDE_REACH_LEFT, WorkoutGuides.SIDE_REACH_LEFT, 2400L,
        "Reach right arm overhead and lengthen gently along your right side",
        "دست راست را بالای سر ببر و به‌آرامی به سمت چپ کشش بده",
        "QUICK SIDE STRETCH • LEFT", "کشش پهلو • چپ", 2.8f,
        workScale = 0.50f,
    ),
    STRETCH_RIGHT(
        "Right Side Stretch", "کشش پهلوی راست",
        WorkoutPhase.COOLDOWN, ExerciseTrackingKind.HOLD_STRETCH,
        WorkoutGuides.SIDE_REACH_LEFT.mirrored(), WorkoutGuides.SIDE_REACH_LEFT.mirrored(), 2400L,
        "Reach left arm overhead and breathe into your left side",
        "دست چپ را بالای سر ببر و آرام به سمت راست کشش بده",
        "QUICK SIDE STRETCH • RIGHT", "کشش پهلو • راست", 2.8f,
        workScale = 0.50f, restBeforeScale = 0.45f,
    ),
    SHOULDER_GOALPOST(
        "Goalpost Shoulder Stretch", "کشش شانه‌ها",
        WorkoutPhase.COOLDOWN, ExerciseTrackingKind.HOLD_STRETCH,
        WorkoutGuides.GOALPOST_STRETCH, WorkoutGuides.GOALPOST_STRETCH, 2400L,
        "Raise bent elbows to shoulder height and open across your upper back",
        "آرنج‌های خم را هم‌سطح شانه بالا بگیر و پشت شانه را باز کن",
        "ELBOWS WIDE • HANDS UP", "آرنج باز • دست‌ها بالا", 2.5f,
        workScale = 0.80f,
    ),
    SEATED_BUTTERFLY(
        "Seated Butterfly Stretch", "کشش پروانه نشسته",
        WorkoutPhase.COOLDOWN, ExerciseTrackingKind.HOLD_STRETCH,
        WorkoutGuides.SEATED_BUTTERFLY, WorkoutGuides.SEATED_BUTTERFLY, 2400L,
        "Sit on the ground with soles together, knees wide, hands relaxed",
        "روی زمین بنشین، کف پاها را به هم بچسبان، زانوها باز و دست‌ها رها",
        "SIT ON GROUND • BUTTERFLY", "بنشین روی زمین • پروانه", 2.4f,
        workScale = 0.80f, seated = true,
    ),
    SEATED_STRADDLE(
        "Seated Straddle Reach", "کشش نشسته با پای باز",
        WorkoutPhase.COOLDOWN, ExerciseTrackingKind.HOLD_STRETCH,
        WorkoutGuides.SEATED_STRADDLE, WorkoutGuides.SEATED_STRADDLE, 2400L,
        "Sit on the ground with legs wide in a V and reach gently toward ankles",
        "روی زمین بنشین، پاها را به شکل V باز کن و آرام به سمت مچ پا بکش",
        "SIT ON GROUND • WIDE V", "بنشین روی زمین • پای باز", 2.5f,
        workScale = 0.80f, seated = true,
    ),
    SEATED_SIDE_LEFT(
        "Seated Left Side Bend", "خم پهلوی چپ نشسته",
        WorkoutPhase.COOLDOWN, ExerciseTrackingKind.HOLD_STRETCH,
        WorkoutGuides.SEATED_SIDE_LEFT, WorkoutGuides.SEATED_SIDE_LEFT, 2400L,
        "Sit cross-legged on the ground and reach right arm gently overhead left",
        "چهارزانو روی زمین بنشین و دست راست را آرام بالای سر به چپ ببر",
        "SIT ON GROUND • LEFT", "بنشین روی زمین • چپ", 2.5f,
        workScale = 0.50f, seated = true,
    ),
    SEATED_SIDE_RIGHT(
        "Seated Right Side Bend", "خم پهلوی راست نشسته",
        WorkoutPhase.COOLDOWN, ExerciseTrackingKind.HOLD_STRETCH,
        WorkoutGuides.SEATED_SIDE_LEFT.mirrored(), WorkoutGuides.SEATED_SIDE_LEFT.mirrored(), 2400L,
        "Sit cross-legged on the ground and reach left arm gently overhead right",
        "چهارزانو روی زمین بنشین و دست چپ را آرام بالای سر به راست ببر",
        "SIT ON GROUND • RIGHT", "بنشین روی زمین • راست", 2.5f,
        workScale = 0.50f, restBeforeScale = 0.45f, seated = true,
    ),
    SUNRISE_STRETCH(
        "Seated Sunrise Finish", "کشش پایانی طلوع",
        WorkoutPhase.COOLDOWN, ExerciseTrackingKind.HOLD_STRETCH,
        WorkoutGuides.SEATED_SUNRISE, WorkoutGuides.SEATED_SUNRISE, 2400L,
        "Sit tall on the ground and reach both hands overhead for deep breaths",
        "صاف روی زمین بنشین و هر دو دست را برای نفس‌های عمیق بالای سر بکش",
        "SIT ON GROUND • REACH HIGH", "بنشین روی زمین • دست بالا", 2.4f,
        workScale = 0.90f, seated = true,
    );

    val title: String get() = tr(enTitle, faTitle)
    val cue: String get() = tr(enCue, faCue)
    val motionHint: String get() = tr(enMotionHint, faMotionHint)
}

internal data class TrackUpdate(
    val repAdded: Boolean,
    val stretchAligned: Boolean,
    val cue: String,
    val stretchStatus: LimbMatchStatus? = null,
)

/** Stateful rep and stretch-form detector for one player slot across all [MorningExercise] tracking types. */
internal class ExerciseRepDetector(initialExercise: MorningExercise = MorningExercise.OVERHEAD_REACH) {
    private var exercise = initialExercise
    private var primed = false
    private var lastSide = 0
    private var standingHipY: Float? = null
    private var cooldownMs = 0L

    fun reset(nextExercise: MorningExercise) {
        exercise = nextExercise
        primed = false
        lastSide = 0
        standingHipY = null
        cooldownMs = 0L
    }

    fun update(dtMs: Long, pose: MotionPose?, tolerance: Float): TrackUpdate {
        if (pose == null || pose.torsoHeight <= 0f) {
            return TrackUpdate(false, false, tr("Step into full view to track reps", "کامل وارد کادر شو تا حرکت‌ها شمارش شوند"))
        }
        cooldownMs = (cooldownMs - dtMs).coerceAtLeast(0L)
        val torso = pose.torsoHeight

        if (exercise.trackingKind == ExerciseTrackingKind.HOLD_STRETCH) {
            val status = exercise.guideA.evaluateStretch(pose, tolerance, exercise.seated)
            val aligned = status.allMatched || status.matchedCount >= 4
            val cue = when {
                status.allMatched -> tr("All green! Hold & breathe deeply", "همه سبز شد! نگه دار و نفس عمیق بکش")
                aligned -> tr("Great stretch! Relax & breathe deeply", "کشش عالیه! آرام باش و نفس عمیق بکش")
                exercise.seated && (!status.leftLeg || !status.rightLeg) -> tr("Sit comfortably on the ground to match legs", "راحت روی زمین بنشین تا پاها مطابق راهنما شوند")
                !status.leftArm || !status.rightArm -> tr("Adjust your arms toward the glowing guide", "دست‌هایت را مطابق راهنمای درخشان تنظیم کن")
                else -> tr("Relax into the glowing stretch guide", "بدنت را رها کن و مطابق راهنما کشش بگیر")
            }
            return TrackUpdate(false, aligned, cue, status)
        }

        var rep = false
        val cue: String

        when (exercise.trackingKind) {
            ExerciseTrackingKind.ARMS_OVERHEAD -> {
                val scY = pose.shoulderCenter.y
                val leftLift = pose.left.hand?.let { (scY - it.y) / torso }
                val rightLift = pose.right.hand?.let { (scY - it.y) / torso }
                if (leftLift == null || rightLift == null) {
                    return TrackUpdate(false, false, tr("Keep both hands visible", "هر دو دست را داخل کادر نگه دار"))
                }
                val avgLift = (leftLift + rightLift) / 2f
                if (avgLift <= -0.05f) {
                    primed = true
                    cue = tr("Now reach both arms up!", "حالا هر دو دست را بالا بکش!")
                } else if (primed && avgLift >= 0.35f && cooldownMs == 0L) {
                    rep = true
                    primed = false
                    cooldownMs = REP_COOLDOWN_MS
                    cue = tr("Nice reach! Lower and repeat", "آفرین! دست‌ها را پایین بیاور و تکرار کن")
                } else {
                    cue = if (primed) tr("Lift arms higher overhead", "دست‌ها را بالاتر از سر ببر") else tr("Lower hands to start next rep", "دست‌ها را پایین بیاور برای حرکت بعدی")
                }
            }

            ExerciseTrackingKind.SQUAT, ExerciseTrackingKind.SQUAT_REACH -> {
                val hipY = pose.hipCenter.y
                val lHipToKnee = pose.leftLeg?.knee?.let { (it.y - pose.leftLeg.hip.y) / torso }
                val rHipToKnee = pose.rightLeg?.knee?.let { (it.y - pose.rightLeg.hip.y) / torso }
                val kneeSpan = if (lHipToKnee != null && rHipToKnee != null) (lHipToKnee + rHipToKnee) / 2f else lHipToKnee ?: rHipToKnee
                val baseline = standingHipY ?: hipY.also {
                    if (kneeSpan == null || kneeSpan >= 0.68f) standingHipY = it else standingHipY = it - torso * 0.25f
                }
                if (kneeSpan != null && kneeSpan >= 0.78f && hipY < baseline) {
                    standingHipY = hipY
                }
                val hipDrop = (hipY - baseline) / torso
                val isLow = (kneeSpan != null && kneeSpan <= 0.62f) || hipDrop >= 0.28f
                val isStand = (kneeSpan != null && kneeSpan >= 0.72f) || (kneeSpan == null && hipDrop <= 0.14f)
                val handsUpOk = if (exercise.trackingKind == ExerciseTrackingKind.SQUAT_REACH) {
                    val scY = pose.shoulderCenter.y
                    val lL = pose.left.hand?.let { (scY - it.y) / torso } ?: 0f
                    val rL = pose.right.hand?.let { (scY - it.y) / torso } ?: 0f
                    (lL + rL) / 2f >= 0.30f
                } else {
                    true
                }

                if (isLow) {
                    primed = true
                    cue = if (exercise.trackingKind == ExerciseTrackingKind.SQUAT_REACH) {
                        tr("Now stand up and reach high!", "حالا بلند شو و دست‌ها را بالا بکش!")
                    } else {
                        tr("Good depth! Drive back up", "عمق عالی! حالا با قدرت بلند شو")
                    }
                } else if (primed && !isLow && isStand && handsUpOk && cooldownMs == 0L) {
                    rep = true
                    primed = false
                    cooldownMs = REP_COOLDOWN_MS
                    cue = tr("Strong rep! Drop low again", "حرکت قوی! دوباره پایین برو")
                } else {
                    cue = if (primed) tr("Stand tall to lock in the rep", "صاف بایست تا حرکت ثبت شود") else tr("Bend your knees to drop low", "زانوها را خم کن و پایین برو")
                }
            }

            ExerciseTrackingKind.ALT_KNEE -> {
                val lk = pose.leftLeg?.knee?.let { (it.y - pose.leftLeg.hip.y) / torso }
                val rk = pose.rightLeg?.knee?.let { (it.y - pose.rightLeg.hip.y) / torso }
                if (lk == null || rk == null) {
                    return TrackUpdate(false, false, tr("Keep hips and knees in view", "لگن و زانوها را داخل کادر نگه دار"))
                }
                val diff = rk - lk
                val side = when {
                    (lk <= 0.56f || diff >= 0.26f) && lk < rk -> -1
                    (rk <= 0.56f || -diff >= 0.26f) && rk < lk -> 1
                    else -> 0
                }
                if (side != 0 && side != lastSide && cooldownMs == 0L) {
                    rep = true
                    lastSide = side
                    cooldownMs = REP_COOLDOWN_MS
                    cue = if (side < 0) tr("Drive right knee next!", "حالا زانوی راست را بالا بیاور!") else tr("Drive left knee next!", "حالا زانوی چپ را بالا بیاور!")
                } else {
                    cue = if (lastSide <= 0) tr("Lift right knee high", "زانوی راست را بالا ببر") else tr("Lift left knee high", "زانوی چپ را بالا ببر")
                }
            }

            ExerciseTrackingKind.ALT_PUNCH -> {
                val lh = pose.left.hand
                val rh = pose.right.hand
                if (lh == null || rh == null) {
                    return TrackUpdate(false, false, tr("Keep both hands visible", "هر دو دست را داخل کادر نگه دار"))
                }
                val scx = pose.shoulderCenter.x
                val leftX = (lh.x - scx) / torso
                val rightX = (rh.x - scx) / torso
                val avgX = (leftX + rightX) / 2f
                val leftSpan = abs(lh.x - pose.left.shoulder.x) / torso
                val rightSpan = abs(rh.x - pose.right.shoulder.x) / torso
                val side = when {
                    avgX <= -0.32f || (leftSpan >= 0.65f && rightSpan <= 0.42f) || leftX > 0.08f -> -1
                    avgX >= 0.32f || (rightSpan >= 0.65f && leftSpan <= 0.42f) || rightX < -0.08f -> 1
                    else -> 0
                }
                if (side != 0 && side != lastSide && cooldownMs == 0L) {
                    rep = true
                    lastSide = side
                    cooldownMs = REP_COOLDOWN_MS
                    cue = if (side < 0) tr("Switch to right side!", "حالا سمت راست!") else tr("Switch to left side!", "حالا سمت چپ!")
                } else {
                    cue = tr("Alternate strong left-right motion", "با قدرت چپ و راست را یکی‌درمیان تکرار کن")
                }
            }

            ExerciseTrackingKind.ALT_SIDE_REACH -> {
                val lh = pose.left.hand
                val rh = pose.right.hand
                if (lh == null || rh == null) {
                    return TrackUpdate(false, false, tr("Keep both hands visible", "هر دو دست را داخل کادر نگه دار"))
                }
                val scY = pose.shoulderCenter.y
                val leftHigh = (scY - lh.y) / torso >= 0.25f
                val rightHigh = (scY - rh.y) / torso >= 0.25f
                val side = when {
                    (rightHigh && !leftHigh) || pose.lean <= -0.14f -> -1
                    (leftHigh && !rightHigh) || pose.lean >= 0.14f -> 1
                    else -> 0
                }
                if (side != 0 && side != lastSide && cooldownMs == 0L) {
                    rep = true
                    lastSide = side
                    cooldownMs = REP_COOLDOWN_MS
                    cue = if (side < 0) tr("Now reach up and right!", "حالا بالا و به سمت راست بکش!") else tr("Now reach up and left!", "حالا بالا و به سمت چپ بکش!")
                } else {
                    cue = tr("Sweep alternating arm over your head", "دست‌ها را یکی‌درمیان بالای سر بکش")
                }
            }

            ExerciseTrackingKind.ALT_KICK -> {
                val ll = pose.leftLeg
                val rl = pose.rightLeg
                val lf = ll?.foot ?: ll?.ankle
                val rf = rl?.foot ?: rl?.ankle
                if (ll == null || rl == null || lf == null || rf == null) {
                    return TrackUpdate(false, false, tr("Step back slightly so feet are visible", "کمی عقب برو تا پاها دیده شوند"))
                }
                val leftOut = (ll.hip.x - lf.x) / torso
                val rightOut = (rf.x - rl.hip.x) / torso
                val liftDiff = (rf.y - lf.y) / torso
                val side = when {
                    (leftOut >= 0.55f || liftDiff >= 0.22f) && leftOut >= rightOut -> -1
                    (rightOut >= 0.55f || -liftDiff >= 0.22f) && rightOut > leftOut -> 1
                    else -> 0
                }
                if (side != 0 && side != lastSide && cooldownMs == 0L) {
                    rep = true
                    lastSide = side
                    cooldownMs = REP_COOLDOWN_MS
                    cue = if (side < 0) tr("Kick right leg wide next!", "حالا پای راست را به پهلو بزن!") else tr("Kick left leg wide next!", "حالا پای چپ را به پهلو بزن!")
                } else {
                    cue = tr("Kick alternating legs out to the side", "پاها را یکی‌درمیان به پهلو لگد بزن")
                }
            }

            ExerciseTrackingKind.HOLD_STRETCH -> {
                cue = tr("Hold steady", "ثابت نگه دار")
            }
        }
        return TrackUpdate(rep, false, cue)
    }

    private companion object {
        const val REP_COOLDOWN_MS = 200L
    }
}

internal data class ScheduledWorkoutStep(
    val index: Int,
    val exercise: MorningExercise,
    val workMs: Long,
    val restMs: Long,
) {
    val totalMs: Long get() = workMs + restMs
}

internal object WorkoutSessionPlanner {
    private val warmUpPool = MorningExercise.entries.filter { it.phase == WorkoutPhase.WARM_UP }
    private val cardioPool = MorningExercise.entries.filter { it.phase == WorkoutPhase.CARDIO }
    private val strengthPool = MorningExercise.entries.filter { it.phase == WorkoutPhase.STRENGTH }

    fun buildSchedule(duration: WorkoutDuration, workSeconds: Int, restSeconds: Int): List<ScheduledWorkoutStep> =
        buildSchedule(duration.minutes * 60, workSeconds, restSeconds)

    fun buildSchedule(totalSeconds: Int, workSeconds: Int, restSeconds: Int): List<ScheduledWorkoutStep> {
        val safeWork = workSeconds.coerceIn(20, 60)
        val safeRest = restSeconds.coerceIn(5, 30)
        val totalMs = totalSeconds.coerceAtLeast(safeWork) * 1000L
        val workMs = safeWork * 1000L
        val restMs = safeRest * 1000L
        val stepMs = workMs + restMs

        val cooldown = buildCooldownSequence(totalMs, workMs, restMs)
        val cooldownMs = cooldown.sumOf { scaledWorkMs(it, workMs) + scaledRestMs(it, restMs) }
        val activeBudgetMs = (totalMs - cooldownMs).coerceAtLeast(3 * workMs + 2 * restMs)
        val activeCount = ((activeBudgetMs + restMs) / stepMs).toInt().coerceAtLeast(3)

        val warmCount = (activeCount * 0.22f).roundToInt().coerceAtLeast(1)
        val midCount = (activeCount - warmCount).coerceAtLeast(2)
        val cardioCount = (midCount * 0.44f).roundToInt().coerceAtLeast(1)
        val strengthCount = (midCount - cardioCount).coerceAtLeast(1)

        val sequence = mutableListOf<MorningExercise>()
        for (i in 0 until warmCount) sequence += warmUpPool[i % warmUpPool.size]
        for (i in 0 until cardioCount) sequence += cardioPool[i % cardioPool.size]
        for (i in 0 until strengthCount) sequence += strengthPool[i % strengthPool.size]
        sequence += cooldown

        val steps = sequence.mapIndexed { idx, ex ->
            ScheduledWorkoutStep(
                index = idx,
                exercise = ex,
                workMs = scaledWorkMs(ex, workMs),
                restMs = if (idx == 0) 0L else scaledRestMs(ex, restMs),
            )
        }.toMutableList()

        reconcileTotalDuration(steps, totalMs)
        return steps
    }

    private fun buildCooldownSequence(totalMs: Long, workMs: Long, restMs: Long): List<MorningExercise> {
        val list = if (totalMs < 240_000L) {
            mutableListOf(
                MorningExercise.STRETCH_LEFT,
                MorningExercise.STRETCH_RIGHT,
                MorningExercise.SUNRISE_STRETCH,
            )
        } else {
            mutableListOf(
                MorningExercise.STRETCH_LEFT,
                MorningExercise.STRETCH_RIGHT,
                MorningExercise.SEATED_BUTTERFLY,
                MorningExercise.SUNRISE_STRETCH,
            )
        }
        val cooldownBudgetMs = (totalMs * 0.25f).roundToLong()
        val minActiveMs = 3 * workMs + 2 * restMs
        fun coolMs(candidate: List<MorningExercise>): Long =
            candidate.sumOf { scaledWorkMs(it, workMs) + scaledRestMs(it, restMs) }

        fun tryInsertAfter(anchor: MorningExercise, vararg extras: MorningExercise) {
            if (extras.any { it in list }) return
            val idx = list.indexOf(anchor)
            if (idx < 0) return
            val candidate = list.toMutableList().apply { addAll(idx + 1, extras.toList()) }
            val ms = coolMs(candidate)
            if (ms <= cooldownBudgetMs + 45_000L && totalMs - ms >= minActiveMs) {
                list.clear()
                list.addAll(candidate)
            }
        }

        fun tryPrepend(extra: MorningExercise) {
            if (extra in list) return
            val candidate = listOf(extra) + list
            val ms = coolMs(candidate)
            if (ms <= cooldownBudgetMs + 45_000L && totalMs - ms >= minActiveMs) {
                list.add(0, extra)
            }
        }

        tryInsertAfter(MorningExercise.SEATED_BUTTERFLY, MorningExercise.SEATED_STRADDLE)
        tryPrepend(MorningExercise.CHEST_OPENER)
        tryInsertAfter(MorningExercise.STRETCH_RIGHT, MorningExercise.SHOULDER_GOALPOST)
        tryInsertAfter(MorningExercise.SEATED_STRADDLE, MorningExercise.SEATED_SIDE_LEFT, MorningExercise.SEATED_SIDE_RIGHT)
        return list
    }

    private fun scaledWorkMs(ex: MorningExercise, baseWorkMs: Long): Long =
        ((baseWorkMs * ex.workScale) / 1000f).roundToLong().coerceAtLeast(10L) * 1000L

    private fun scaledRestMs(ex: MorningExercise, baseRestMs: Long): Long =
        ((baseRestMs * ex.restBeforeScale) / 1000f).roundToLong().coerceAtLeast(5L) * 1000L

    private fun reconcileTotalDuration(steps: MutableList<ScheduledWorkoutStep>, totalMs: Long) {
        if (steps.isEmpty()) return
        var deltaMs = totalMs - steps.sumOf { it.totalMs }
        var guard = 0
        while (deltaMs != 0L && guard++ < 500) {
            val step = if (deltaMs > 0L) 1000L else -1000L
            val candidates = if (deltaMs > 0L) {
                steps.indices.filter { steps[it].exercise.workScale >= 0.80f }.ifEmpty { steps.indices.toList() }
            } else {
                steps.indices.filter { steps[it].workMs > 10_000L && steps[it].exercise.workScale >= 0.80f }
                    .ifEmpty { steps.indices.filter { steps[it].workMs > 10_000L } }
            }
            if (candidates.isEmpty()) {
                val restCandidates = if (deltaMs < 0L) steps.indices.filter { steps[it].restMs > 5_000L } else emptyList()
                if (restCandidates.isEmpty()) break
                for (i in restCandidates) {
                    if (deltaMs >= 0L) break
                    val cur = steps[i]
                    val adj = maxOf(deltaMs, -(cur.restMs - 5_000L)).coerceAtMost(0L)
                    if (adj < 0L) {
                        steps[i] = cur.copy(restMs = cur.restMs + adj)
                        deltaMs -= adj
                    }
                }
                continue
            }
            for (i in candidates.reversed()) {
                if (deltaMs == 0L) break
                val cur = steps[i]
                if (step < 0L && cur.workMs <= 10_000L) continue
                steps[i] = cur.copy(workMs = cur.workMs + step)
                deltaMs -= step
            }
        }
    }
}
