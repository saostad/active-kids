package com.activekids.game.motion

import com.activekids.i18n.tr
import com.activekids.settings.YogaDuration

internal enum class YogaPhase(
    private val enTitle: String,
    private val faTitle: String,
    val accentColor: Int,
) {
    WARM_UP("Warm-Up", "گرم‌کردن", 0xFF38BDF8.toInt()),
    STRENGTH("Standing Strength", "قدرت ایستاده", 0xFF34D399.toInt()),
    BALANCE("Balance & Focus", "تعادل و تمرکز", 0xFFA78BFA.toInt()),
    COOLDOWN("Deep Stretch", "کشش عمیق", 0xFF2DD4BF.toInt());

    val title: String get() = tr(enTitle, faTitle)
}

private object YogaGuides {
    private val shoulder = Point(-0.38f, -1f)
    private val hip = Point(-0.22f, 0f)
    private val stand = GuideLimb(hip, Point(-0.25f, 0.85f), Point(-0.28f, 1.70f))
    private val wideLeg = GuideLimb(hip, Point(-0.62f, 0.72f), Point(-0.96f, 1.44f))

    val MOUNTAIN = PoseGuide(
        GuideLimb(shoulder, Point(-0.49f, -0.52f), Point(-0.54f, -0.05f)),
        GuideLimb(shoulder.copy(x = -shoulder.x), Point(0.49f, -0.52f), Point(0.54f, -0.05f)),
        stand,
        stand.mirrored(),
    )

    val UPWARD_SALUTE = PoseGuide.HIGH

    val STAR_STRETCH = PoseGuide.VICTORY_STAR

    val SIDE_BEND_LEFT = PoseGuide(
        GuideLimb(Point(-0.46f, -0.94f), Point(-0.58f, -0.50f), Point(-0.62f, -0.08f)),
        GuideLimb(Point(0.28f, -1.04f), Point(0.06f, -1.48f), Point(-0.28f, -1.84f)),
        stand,
        stand.mirrored(),
    )

    val CHAIR = PoseGuide.CHAIR

    val WARRIOR_ONE_LEFT = PoseGuide.CRESCENT

    val WARRIOR_TWO_LEFT = PoseGuide.WARRIOR

    val PEACEFUL_WARRIOR_LEFT = PoseGuide(
        GuideLimb(Point(-0.34f, -1.04f), Point(-0.24f, -1.52f), Point(-0.10f, -1.94f)),
        GuideLimb(Point(0.40f, -0.92f), Point(0.66f, -0.54f), Point(0.92f, -0.16f)),
        GuideLimb(hip, Point(-1.02f, 0.40f), Point(-1.05f, 1.22f)),
        GuideLimb(hip.copy(x = -hip.x), Point(0.74f, 0.62f), Point(1.26f, 1.22f)),
    )

    val GODDESS = PoseGuide.GODDESS

    val TRIANGLE_LEFT = PoseGuide.TRIANGLE

    val TREE_LEFT = PoseGuide.TREE

    val STORK_LEFT = PoseGuide(
        GuideLimb(shoulder, Point(-0.82f, -1.02f), Point(-1.20f, -1.04f)),
        GuideLimb(shoulder.copy(x = -shoulder.x), Point(0.82f, -1.02f), Point(1.20f, -1.04f)),
        GuideLimb(hip, Point(-0.26f, -0.18f), Point(-0.26f, 0.56f)),
        stand.mirrored(),
    )

    val PRAYER_MOUNTAIN = PoseGuide(
        GuideLimb(shoulder, Point(-0.54f, -0.66f), Point(-0.08f, -0.74f)),
        GuideLimb(shoulder.copy(x = -shoulder.x), Point(0.54f, -0.66f), Point(0.08f, -0.74f)),
        stand,
        stand.mirrored(),
    )

    // Keep wideLeg referenced cleanly if needed in future expansions
    @Suppress("unused")
    val WIDE_STANCE_PREVIEW = wideLeg
}

internal enum class YogaPose(
    private val enTitle: String,
    private val faTitle: String,
    private val enSanskrit: String,
    private val faSanskrit: String,
    val phase: YogaPhase,
    val guide: PoseGuide,
    private val enCue: String,
    private val faCue: String,
    private val enBreatheCue: String,
    private val faBreatheCue: String,
) {
    MOUNTAIN(
        "Mountain", "کوه",
        "Tadasana", "تاداسانا",
        YogaPhase.WARM_UP, YogaGuides.MOUNTAIN,
        "Stand tall with feet together & relax arms by your sides",
        "صاف و کشیده بایست، پاها جفت و دست‌ها رها در کنار بدن",
        "Deep inhale through your nose",
        "دم عمیق از راه بینی",
    ),
    UPWARD_SALUTE(
        "Upward Salute", "سلام به آسمان",
        "Urdhva Hastasana", "اوردوا هاستاسانا",
        YogaPhase.WARM_UP, YogaGuides.UPWARD_SALUTE,
        "Reach both arms straight up toward the sky",
        "هر دو دست را صاف و کشیده به سوی آسمان بالا ببر",
        "Lift tall as you breathe in",
        "با هر دم، بلندتر کش بیا",
    ),
    STAR_STRETCH(
        "Star Stretch", "کشش ستاره",
        "Utthita Tadasana", "اوتیتا تاداسانا",
        YogaPhase.WARM_UP, YogaGuides.STAR_STRETCH,
        "Step feet wide and open arms high into a big star",
        "پاها را باز کن و دست‌ها را مثل یک ستاره بزرگ بالا ببر",
        "Expand your chest & shoulders",
        "قفسه سینه و شانه‌ها را باز کن",
    ),
    SIDE_BEND_LEFT(
        "Crescent Moon · Left", "هلال ماه · چپ",
        "Ardha Chandrasana", "آردا چاندراسانا",
        YogaPhase.WARM_UP, YogaGuides.SIDE_BEND_LEFT,
        "Reach your right arm overhead and lean gently left",
        "دست راست را بالای سر ببر و به‌آرامی به چپ خم شو",
        "Breathe into your right ribs",
        "نفس را در پهلوی راستت جاری کن",
    ),
    SIDE_BEND_RIGHT(
        "Crescent Moon · Right", "هلال ماه · راست",
        "Ardha Chandrasana", "آردا چاندراسانا",
        YogaPhase.WARM_UP, YogaGuides.SIDE_BEND_LEFT.mirrored(),
        "Reach your left arm overhead and lean gently right",
        "دست چپ را بالای سر ببر و به‌آرامی به راست خم شو",
        "Breathe into your left ribs",
        "نفس را در پهلوی چپت جاری کن",
    ),
    CHAIR(
        "Chair Pose", "حرکت صندلی",
        "Utkatasana", "اوتکاتاسانا",
        YogaPhase.STRENGTH, YogaGuides.CHAIR,
        "Bend both knees like sitting back & raise arms high",
        "هر دو زانو را مثل نشستن روی صندلی خم کن و دست‌ها را بالا ببر",
        "Strong legs, steady breath",
        "پاهای قوی، تنفس آرام و منظم",
    ),
    WARRIOR_ONE_LEFT(
        "Warrior I · Left", "جنگجوی ۱ · چپ",
        "Virabhadrasana I", "ویرابادراسانا ۱",
        YogaPhase.STRENGTH, YogaGuides.WARRIOR_ONE_LEFT,
        "Wide stance, bend your left knee & lift both arms",
        "پاها را باز کن، زانوی چپ را خم کن و هر دو دست را بالا ببر",
        "Keep your chest proud",
        "قفسه سینه را باز و استوار نگه دار",
    ),
    WARRIOR_ONE_RIGHT(
        "Warrior I · Right", "جنگجوی ۱ · راست",
        "Virabhadrasana I", "ویرابادراسانا ۱",
        YogaPhase.STRENGTH, YogaGuides.WARRIOR_ONE_LEFT.mirrored(),
        "Wide stance, bend your right knee & lift both arms",
        "پاها را باز کن، زانوی راست را خم کن و هر دو دست را بالا ببر",
        "Square shoulders forward",
        "شانه‌ها را صاف رو به جلو نگه دار",
    ),
    WARRIOR_TWO_LEFT(
        "Warrior II · Left", "جنگجوی ۲ · چپ",
        "Virabhadrasana II", "ویرابادراسانا ۲",
        YogaPhase.STRENGTH, YogaGuides.WARRIOR_TWO_LEFT,
        "Bend your left knee & stretch arms wide horizontally",
        "زانوی چپ را خم کن و دست‌ها را افقی به دو طرف باز کن",
        "Gaze steadily forward",
        "با آرامش و تمرکز به روبه‌رو نگاه کن",
    ),
    WARRIOR_TWO_RIGHT(
        "Warrior II · Right", "جنگجوی ۲ · راست",
        "Virabhadrasana II", "ویرابادراسانا ۲",
        YogaPhase.STRENGTH, YogaGuides.WARRIOR_TWO_LEFT.mirrored(),
        "Bend your right knee & stretch arms wide horizontally",
        "زانوی راست را خم کن و دست‌ها را افقی به دو طرف باز کن",
        "Hold strong & calm",
        "قوی و آرام در حرکت بمان",
    ),
    PEACEFUL_WARRIOR_LEFT(
        "Peaceful Warrior · Left", "جنگجوی آرام · چپ",
        "Viparita Virabhadrasana", "ویپاریتا ویرابادراسانا",
        YogaPhase.STRENGTH, YogaGuides.PEACEFUL_WARRIOR_LEFT,
        "Bend left knee, lift left arm high & reach right hand down",
        "زانوی چپ را خم کن، دست چپ را بالا و دست راست را پایین ببر",
        "Open your front side",
        "پهلوی جلو را کاملاً باز کن",
    ),
    PEACEFUL_WARRIOR_RIGHT(
        "Peaceful Warrior · Right", "جنگجوی آرام · راست",
        "Viparita Virabhadrasana", "ویپاریتا ویرابادراسانا",
        YogaPhase.STRENGTH, YogaGuides.PEACEFUL_WARRIOR_LEFT.mirrored(),
        "Bend right knee, lift right arm high & reach left hand down",
        "زانوی راست را خم کن، دست راست را بالا و دست چپ را پایین ببر",
        "Lengthen & breathe",
        "کشش بگیر و آرام نفس بکش",
    ),
    GODDESS(
        "Goddess Squat", "اسکات الهه",
        "Utkata Konasana", "اوتکاتا کوناسانا",
        YogaPhase.STRENGTH, YogaGuides.GODDESS,
        "Wide knees bent & bend elbows up into cactus arms",
        "پاها را باز و زانوها را خم کن، آرنج‌ها را مثل کاکتوس بالا بگیر",
        "Root through both heels",
        "وزنت را محکم روی پاشنه‌ها بگذار",
    ),
    TRIANGLE_LEFT(
        "Triangle · Left", "مثلث · چپ",
        "Trikonasana", "تریکوناسانا",
        YogaPhase.BALANCE, YogaGuides.TRIANGLE_LEFT,
        "Wide straight legs, reach left arm down & right arm high",
        "پاها باز و صاف، دست چپ را پایین و دست راست را بالا ببر",
        "Stack your shoulders open",
        "شانه‌ها را در یک خط باز نگه دار",
    ),
    TRIANGLE_RIGHT(
        "Triangle · Right", "مثلث · راست",
        "Trikonasana", "تریکوناسانا",
        YogaPhase.BALANCE, YogaGuides.TRIANGLE_LEFT.mirrored(),
        "Wide straight legs, reach right arm down & left arm high",
        "پاها باز و صاف، دست راست را پایین و دست چپ را بالا ببر",
        "Long spine, calm breath",
        "ستون فقرات کشیده، نفس آرام",
    ),
    TREE_LEFT(
        "Tree · Left", "درخت · چپ",
        "Vrksasana", "ورکشاسانا",
        YogaPhase.BALANCE, YogaGuides.TREE_LEFT,
        "Balance on your right leg, lift left foot & bring palms together",
        "روی پای راست تعادل بگیر، پای چپ را بالا بیاور و کف دست‌ها را جفت کن",
        "Find a steady focal point",
        "روی یک نقطه ثابت تمرکز کن",
    ),
    TREE_RIGHT(
        "Tree · Right", "درخت · راست",
        "Vrksasana", "ورکشاسانا",
        YogaPhase.BALANCE, YogaGuides.TREE_LEFT.mirrored(),
        "Balance on your left leg, lift right foot & bring palms together",
        "روی پای چپ تعادل بگیر، پای راست را بالا بیاور و کف دست‌ها را جفت کن",
        "Stand rooted like a tree",
        "مثل یک درخت ریشه‌دار و استوار بایست",
    ),
    STORK_LEFT(
        "Crane Balance · Left", "تعادل لک‌لک · چپ",
        "Eka Pada Pranamasana", "اکا پادا پراناماسانا",
        YogaPhase.BALANCE, YogaGuides.STORK_LEFT,
        "Lift your left knee high with arms stretched out for balance",
        "زانوی چپ را بالا بیاور و دست‌ها را برای تعادل به دو طرف باز کن",
        "Soft shoulders, steady core",
        "شانه‌ها رها، شکم محکم و متعادل",
    ),
    STORK_RIGHT(
        "Crane Balance · Right", "تعادل لک‌لک · راست",
        "Eka Pada Pranamasana", "اکا پادا پراناماسانا",
        YogaPhase.BALANCE, YogaGuides.STORK_LEFT.mirrored(),
        "Lift your right knee high with arms stretched out for balance",
        "زانوی راست را بالا بیاور و دست‌ها را برای تعادل به دو طرف باز کن",
        "Breathe smoothly & balance",
        "آرام نفس بکش و تعادلت را حفظ کن",
    ),
    VICTORY_STAR(
        "Sun Star", "ستاره خورشید",
        "Utthita Tadasana", "اوتیتا تاداسانا",
        YogaPhase.COOLDOWN, YogaGuides.STAR_STRETCH,
        "Open wide and shine your arms up into a calm Sun Star",
        "دست‌ها را باز کن و مثل ستاره خورشید آرام به بالا بکش",
        "Slow, relaxed exhale",
        "بازدم آهسته و آرامش‌بخش",
    ),
    PRAYER_MOUNTAIN(
        "Heart Center", "مرکز قلب",
        "Anjali Mudra", "آنجالی مودرا",
        YogaPhase.COOLDOWN, YogaGuides.PRAYER_MOUNTAIN,
        "Feet together, bring hands calmly to heart center",
        "پاها را جفت کن و دست‌ها را با آرامش جلوی قلبت قرار بده",
        "Rest & celebrate your flow",
        "استراحت کن و از تمرینت لذت ببر",
    );

    val title: String get() = tr(enTitle, faTitle)
    val sanskrit: String get() = tr(enSanskrit, faSanskrit)
    val cue: String get() = tr(enCue, faCue)
    val breatheCue: String get() = tr(enBreatheCue, faBreatheCue)
}

internal data class YogaFormFeedback(
    val status: LimbMatchStatus?,
    val alignment: Float,
    val aligned: Boolean,
    val coachingCue: String,
)

internal object YogaFormCoach {
    fun coach(pose: YogaPose, motion: MotionPose?, tolerance: Float): YogaFormFeedback {
        if (motion == null) {
            return YogaFormFeedback(
                null,
                0f,
                false,
                tr("Step into full view with head, hands, and feet visible", "کامل وارد کادر شو تا سر، دست‌ها و پاها دیده شوند"),
            )
        }
        val status = pose.guide.evaluateLimbs(motion, tolerance)
        val aligned = status.allMatched
        val cue = when {
            aligned -> tr("Great alignment! ${pose.breatheCue}", "فرم عالیه! ${pose.breatheCue}")
            !status.leftArm && !status.rightArm -> tr("Adjust both arms to match the guide", "هر دو دستت را مطابق راهنما تنظیم کن")
            !status.leftArm -> tr("Match your left elbow & hand to the guide", "آرنج و دست چپت را مطابق راهنما قرار بده")
            !status.rightArm -> tr("Match your right elbow & hand to the guide", "آرنج و دست راستت را مطابق راهنما قرار بده")
            !status.leftLeg && !status.rightLeg -> tr("Adjust your stance & bend/lift knees to match", "ایستادن و خم یا بالا بردن زانوها را مطابق راهنما تنظیم کن")
            !status.leftLeg -> tr("Check your left knee & foot placement", "جای زانو و پای چپت را تنظیم کن")
            !status.rightLeg -> tr("Check your right knee & foot placement", "جای زانو و پای راستت را تنظیم کن")
            else -> tr("Center your torso upright over your hips", "بالاتنه را صاف و عمود روی لگن نگه دار")
        }
        return YogaFormFeedback(status, status.ratio, aligned, cue)
    }
}

internal data class ScheduledYogaStep(
    val index: Int,
    val pose: YogaPose,
    val holdMs: Long,
    val restMs: Long,
    val phase: YogaPhase = pose.phase,
) {
    val totalMs: Long get() = holdMs + restMs
}

internal object YogaSessionPlanner {
    private val trainingOrder = listOf(
        YogaPose.MOUNTAIN,
        YogaPose.UPWARD_SALUTE,
        YogaPose.SIDE_BEND_LEFT,
        YogaPose.SIDE_BEND_RIGHT,
        YogaPose.CHAIR,
        YogaPose.WARRIOR_ONE_LEFT,
        YogaPose.WARRIOR_ONE_RIGHT,
        YogaPose.WARRIOR_TWO_LEFT,
        YogaPose.WARRIOR_TWO_RIGHT,
        YogaPose.GODDESS,
        YogaPose.TRIANGLE_LEFT,
        YogaPose.TRIANGLE_RIGHT,
        YogaPose.TREE_LEFT,
        YogaPose.TREE_RIGHT,
        YogaPose.PRAYER_MOUNTAIN,
    )

    private val warmUpPool = listOf(
        YogaPose.MOUNTAIN,
        YogaPose.UPWARD_SALUTE,
        YogaPose.STAR_STRETCH,
        YogaPose.SIDE_BEND_LEFT,
        YogaPose.SIDE_BEND_RIGHT,
    )

    private val strengthPool = listOf(
        YogaPose.CHAIR,
        YogaPose.WARRIOR_ONE_LEFT,
        YogaPose.WARRIOR_ONE_RIGHT,
        YogaPose.WARRIOR_TWO_LEFT,
        YogaPose.WARRIOR_TWO_RIGHT,
        YogaPose.PEACEFUL_WARRIOR_LEFT,
        YogaPose.PEACEFUL_WARRIOR_RIGHT,
        YogaPose.GODDESS,
    )

    private val balancePool = listOf(
        YogaPose.TRIANGLE_LEFT,
        YogaPose.TRIANGLE_RIGHT,
        YogaPose.TREE_LEFT,
        YogaPose.TREE_RIGHT,
        YogaPose.STORK_LEFT,
        YogaPose.STORK_RIGHT,
    )

    private val cooldownPool = listOf(
        YogaPose.SIDE_BEND_LEFT,
        YogaPose.SIDE_BEND_RIGHT,
        YogaPose.VICTORY_STAR,
        YogaPose.UPWARD_SALUTE,
        YogaPose.PRAYER_MOUNTAIN,
    )

    fun buildTrainingCurriculum(): List<YogaPose> = trainingOrder

    fun buildFlowSchedule(duration: YogaDuration, holdSeconds: Int, restSeconds: Int): List<ScheduledYogaStep> =
        buildFlowSchedule(duration.minutes * 60, holdSeconds, restSeconds)

    fun buildFlowSchedule(totalSeconds: Int, holdSeconds: Int, restSeconds: Int): List<ScheduledYogaStep> {
        val safeHold = holdSeconds.coerceIn(10, 60)
        val safeRest = restSeconds.coerceIn(2, 15)
        val totalMs = totalSeconds.coerceAtLeast(safeHold + safeRest) * 1000L
        val stepMs = (safeHold + safeRest) * 1000L
        val count = (totalMs / stepMs).toInt().coerceAtLeast(4)

        val warmCount = (count * 0.16f).toInt().coerceAtLeast(1)
        val coolCount = (count * 0.20f).toInt().coerceAtLeast(2)
        val midCount = (count - warmCount - coolCount).coerceAtLeast(1)
        val strengthCount = ((midCount * 0.60f).toInt()).coerceAtLeast(1)
        val balanceCount = (midCount - strengthCount).coerceAtLeast(0)

        val sequence = buildList {
            repeat(warmCount) { add(warmUpPool[it % warmUpPool.size] to YogaPhase.WARM_UP) }
            repeat(strengthCount) { add(strengthPool[it % strengthPool.size] to YogaPhase.STRENGTH) }
            repeat(balanceCount) { add(balancePool[it % balancePool.size] to YogaPhase.BALANCE) }
            repeat(coolCount) { index ->
                val pose = if (index == coolCount - 1) YogaPose.PRAYER_MOUNTAIN
                    else cooldownPool[index % (cooldownPool.size - 1)]
                add(pose to YogaPhase.COOLDOWN)
            }
        }
        val steps = sequence.mapIndexed { index, (pose, phase) ->
            ScheduledYogaStep(index, pose, safeHold * 1000L, safeRest * 1000L, phase)
        }.toMutableList()

        // Adjust final step holdMs slightly so total scheduled duration matches totalMs cleanly
        val usedMs = steps.sumOf { it.totalMs }
        val deltaMs = totalMs - usedMs
        if (deltaMs != 0L && steps.isNotEmpty()) {
            val last = steps.last()
            steps[steps.lastIndex] = last.copy(holdMs = (last.holdMs + deltaMs).coerceAtLeast(5000L))
        }
        return steps
    }
}
