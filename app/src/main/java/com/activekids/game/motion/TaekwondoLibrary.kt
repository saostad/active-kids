package com.activekids.game.motion

import com.activekids.i18n.tr
import com.activekids.settings.TaekwondoBelt
import kotlin.math.abs

internal enum class TaekwondoBeltTier(
    private val enTitle: String,
    private val faTitle: String,
    private val enShortTitle: String,
    private val faShortTitle: String,
    val color: Int,
    val sashColor: Int = color,
) {
    WHITE("White Belt", "کمربند سفید", "WHITE BELT", "کمربند سفید", 0xFFF1F5F9.toInt(), 0xFFE2E8F0.toInt()),
    YELLOW("Yellow Belt", "کمربند زرد", "YELLOW BELT", "کمربند زرد", 0xFFFACC15.toInt(), 0xFFEAB308.toInt()),
    GREEN("Green Belt", "کمربند سبز", "GREEN BELT", "کمربند سبز", 0xFF4ADE80.toInt(), 0xFF16A34A.toInt()),
    BLUE("Blue Belt", "کمربند آبی", "BLUE BELT", "کمربند آبی", 0xFF38BDF8.toInt(), 0xFF0284C7.toInt()),
    RED("Red Belt", "کمربند قرمز", "RED BELT", "کمربند قرمز", 0xFFFB7185.toInt(), 0xFFDC2626.toInt()),
    BLACK("Black Belt", "کمربند مشکی", "BLACK BELT", "کمربند مشکی", 0xFFF59E0B.toInt(), 0xFF111827.toInt());

    val title: String get() = tr(enTitle, faTitle)
    val shortTitle: String get() = tr(enShortTitle, faShortTitle)
}

internal enum class TaekwondoStrikePower(
    private val enLabel: String,
    private val faLabel: String,
    val points: Int,
    val color: Int,
) {
    CLEAN("CLEAN STRIKE", "ضربه دقیق", 100, 0xFF38BDF8.toInt()),
    SOLID("SOLID FORM!", "فرم محکم!", 150, 0xFF4ADE80.toInt()),
    CRISP("CRISP SNAP!", "ضربه سریع!", 150, 0xFFFACC15.toInt()),
    KIHAP("KIHAP POWER!", "قدرت کی‌هاپ!", 250, 0xFFFB7185.toInt());

    val label: String get() = tr(enLabel, faLabel)
}

internal enum class TaekwondoCategory(
    private val enLabel: String,
    private val faLabel: String,
) {
    STANCE("STANCE", "ایستادن"),
    BLOCK("BLOCK", "دفاع"),
    STRIKE("STRIKE", "ضربه"),
    KICK("KICK", "لگد"),
    COMBO("COMBO", "ترکیبی");

    val label: String get() = tr(enLabel, faLabel)
}

internal enum class TaekwondoTrackingKind {
    HOLD_STANCE,
    ALT_PUNCH,
    ALT_LOW_BLOCK,
    ALT_HIGH_BLOCK,
    ALT_KNIFE_HAND,
    FRONT_KICK,
    SIDE_KICK,
    ROUNDHOUSE_KICK,
    AXE_KICK,
    CRESCENT_KICK,
    PUNCH_KICK_COMBO,
}

/**
 * Biomechanical pose guides for all Taekwondo stances, blocks, strikes, and kicks.
 * Every guide maintains hip.y = 0f and shoulder.y = -1.0f (unit torso height = 1.0f)
 * so [PoseGuide.evaluateStretch] and [PoseGuide.matches] stay exact across body sizes.
 */
internal object TaekwondoGuides {
    private val shoulder = Point(-0.38f, -1f)
    private val hip = Point(-0.22f, 0f)
    private val standLeg = GuideLimb(hip, Point(-0.26f, 0.85f), Point(-0.28f, 1.70f))
    private val wideLeg = GuideLimb(hip, Point(-0.76f, 0.56f), Point(-0.84f, 1.38f))
    private val guardStanceLeg = GuideLimb(hip, Point(-0.42f, 0.76f), Point(-0.50f, 1.54f))

    private val ribFistLeft = GuideLimb(shoulder, Point(-0.56f, -0.52f), Point(-0.34f, -0.26f))
    private val guardFistLeft = GuideLimb(shoulder, Point(-0.52f, -0.56f), Point(-0.26f, -1.04f))

    val HORSE_STANCE = PoseGuide(ribFistLeft, ribFistLeft.mirrored(), wideLeg, wideLeg.mirrored())

    val GUARD_STANCE = PoseGuide(guardFistLeft, guardFistLeft.mirrored(), guardStanceLeg, guardStanceLeg.mirrored())

    val PUNCH_LEFT = PoseGuide(
        GuideLimb(shoulder, Point(-0.84f, -0.92f), Point(-1.32f, -0.92f)),
        ribFistLeft.mirrored(),
        wideLeg,
        wideLeg.mirrored(),
    )

    val LOW_BLOCK_CHAMBER_LEFT = PoseGuide(
        GuideLimb(shoulder, Point(-0.22f, -0.62f), Point(0.18f, -0.92f)),
        guardFistLeft.mirrored(),
        guardStanceLeg,
        guardStanceLeg.mirrored(),
    )

    val LOW_BLOCK_LEFT = PoseGuide(
        GuideLimb(shoulder, Point(-0.56f, -0.44f), Point(-0.74f, 0.16f)),
        ribFistLeft.mirrored(),
        guardStanceLeg,
        guardStanceLeg.mirrored(),
    )

    val HIGH_BLOCK_CHAMBER_LEFT = PoseGuide(
        GuideLimb(shoulder, Point(-0.32f, -0.54f), Point(0.14f, -0.22f)),
        guardFistLeft.mirrored(),
        guardStanceLeg,
        guardStanceLeg.mirrored(),
    )

    val HIGH_BLOCK_LEFT = PoseGuide(
        GuideLimb(shoulder, Point(-0.58f, -1.36f), Point(-0.08f, -1.56f)),
        ribFistLeft.mirrored(),
        guardStanceLeg,
        guardStanceLeg.mirrored(),
    )

    val KNIFE_HAND_CHAMBER_LEFT = PoseGuide(
        GuideLimb(shoulder, Point(-0.16f, -0.82f), Point(0.30f, -1.06f)),
        guardFistLeft.mirrored(),
        guardStanceLeg,
        guardStanceLeg.mirrored(),
    )

    val KNIFE_HAND_LEFT = PoseGuide(
        GuideLimb(shoulder, Point(-0.84f, -0.96f), Point(-1.26f, -1.10f)),
        GuideLimb(shoulder.mirrored(), Point(0.54f, -0.66f), Point(0.08f, -0.78f)),
        guardStanceLeg,
        guardStanceLeg.mirrored(),
    )

    val FRONT_CHAMBER_LEFT = PoseGuide(
        guardFistLeft,
        guardFistLeft.mirrored(),
        GuideLimb(hip, Point(-0.34f, -0.18f), Point(-0.32f, 0.54f)),
        standLeg.mirrored(),
    )

    val FRONT_KICK_LEFT = PoseGuide(
        guardFistLeft,
        guardFistLeft.mirrored(),
        GuideLimb(hip, Point(-0.36f, -0.10f), Point(-0.42f, 0.18f)),
        standLeg.mirrored(),
    )

    val SIDE_CHAMBER_LEFT = PoseGuide(
        guardFistLeft,
        guardFistLeft.mirrored(),
        GuideLimb(hip, Point(-0.56f, -0.06f), Point(-0.36f, 0.56f)),
        standLeg.mirrored(),
    )

    val SIDE_KICK_LEFT = PoseGuide(
        GuideLimb(Point(-0.22f, -1.02f), Point(-0.46f, -0.66f), Point(-0.18f, -1.06f)),
        GuideLimb(Point(0.54f, -0.96f), Point(0.68f, -0.60f), Point(0.36f, -1.02f)),
        GuideLimb(hip, Point(-0.84f, 0.04f), Point(-1.46f, 0.08f)),
        standLeg.mirrored(),
    )

    val ROUNDHOUSE_CHAMBER_LEFT = PoseGuide(
        guardFistLeft,
        guardFistLeft.mirrored(),
        GuideLimb(hip, Point(-0.74f, 0.06f), Point(-0.44f, 0.46f)),
        standLeg.mirrored(),
    )

    val ROUNDHOUSE_KICK_LEFT = PoseGuide(
        GuideLimb(Point(-0.22f, -1.02f), Point(-0.46f, -0.66f), Point(-0.18f, -1.06f)),
        GuideLimb(Point(0.54f, -0.96f), Point(0.68f, -0.60f), Point(0.36f, -1.02f)),
        GuideLimb(hip, Point(-0.80f, -0.12f), Point(-1.34f, -0.34f)),
        standLeg.mirrored(),
    )

    val AXE_HIGH_LEFT = PoseGuide(
        guardFistLeft,
        guardFistLeft.mirrored(),
        GuideLimb(hip, Point(-0.46f, -0.28f), Point(-0.66f, -0.74f)),
        standLeg.mirrored(),
    )

    val AXE_CHOP_LEFT = PoseGuide(
        guardFistLeft,
        guardFistLeft.mirrored(),
        GuideLimb(hip, Point(-0.44f, 0.56f), Point(-0.56f, 1.52f)),
        standLeg.mirrored(),
    )

    val CRESCENT_OUT_LEFT = PoseGuide(
        guardFistLeft,
        guardFistLeft.mirrored(),
        GuideLimb(hip, Point(-0.68f, 0.08f), Point(-1.08f, -0.18f)),
        standLeg.mirrored(),
    )

    val CRESCENT_SWEEP_LEFT = PoseGuide(
        guardFistLeft,
        guardFistLeft.mirrored(),
        GuideLimb(hip, Point(-0.24f, -0.14f), Point(0.22f, -0.34f)),
        standLeg.mirrored(),
    )

    private fun Point.mirrored() = copy(x = -x)
}

internal enum class TaekwondoMove(
    private val enTitle: String,
    private val faTitle: String,
    private val enKoreanName: String,
    private val faKoreanName: String,
    val belt: TaekwondoBeltTier,
    val category: TaekwondoCategory,
    val trackingKind: TaekwondoTrackingKind,
    val guideReady: PoseGuide,
    val guideChamber: PoseGuide,
    val guideStrike: PoseGuide,
    private val enStep1: String,
    private val faStep1: String,
    private val enStep2: String,
    private val faStep2: String,
    private val enStep3: String,
    private val faStep3: String,
    private val enCue: String,
    private val faCue: String,
    private val enMotionHint: String,
    private val faMotionHint: String,
    val alternatesSides: Boolean,
    val targetYRatio: Float,
    private val enShortTitle: String = enTitle,
    private val faShortTitle: String = faTitle,
) {
    HORSE_STANCE(
        "Horse-Riding Stance", "ایستادن اسب‌سواری",
        "Juchum Seogi", "جوچوم سوگی",
        TaekwondoBeltTier.WHITE, TaekwondoCategory.STANCE,
        TaekwondoTrackingKind.HOLD_STANCE,
        TaekwondoGuides.HORSE_STANCE, TaekwondoGuides.HORSE_STANCE, TaekwondoGuides.HORSE_STANCE,
        "Step feet wide apart beyond your shoulders",
        "پاها را بیشتر از عرض شانه‌ها باز کن",
        "Bend both knees deep and keep your back upright",
        "هر دو زانو را عمیق خم کن و کمرت را صاف نگه دار",
        "Pull tight fists above your belt — hold steady!",
        "مشت‌های محکم را بالای کمربند بکش و ثابت نگه دار!",
        "Feet wide, knees bent deep, fists chambered by ribs",
        "پاها باز، زانوها خم و مشت‌ها کنار پهلو",
        "HOLD DEEP WIDE STANCE", "ایستادن باز و عمیق را نگه دار",
        false, 0f, "Horse Stance", "ایستادن اسب‌سواری",
    ),
    FIGHTING_GUARD(
        "Fighting Guard Stance", "گارد مبارزه",
        "Gyeorugi Seogi", "کیوروگی سوگی",
        TaekwondoBeltTier.WHITE, TaekwondoCategory.STANCE,
        TaekwondoTrackingKind.HOLD_STANCE,
        TaekwondoGuides.GUARD_STANCE, TaekwondoGuides.GUARD_STANCE, TaekwondoGuides.GUARD_STANCE,
        "Take an athletic shoulder-width balanced stance",
        "پاها را به اندازه عرض شانه در حالت متعادل قرار بده",
        "Keep knees springy and weight evenly ready",
        "زانوها را فنری و وزنت را آماده حرکت نگه دار",
        "Raise fists high by your cheekbones — eyes forward!",
        "مشت‌ها را کنار گونه‌ها بالا بگیر و به جلو نگاه کن!",
        "Springy knees, elbows tucked, fists guarding your chin",
        "زانوها فنری، آرنج‌ها جمع و مشت‌ها جلوی چانه",
        "HOLD FIGHTING GUARD", "گارد مبارزه را نگه دار",
        false, 0f, "Fighting Guard", "گارد مبارزه",
    ),
    MIDDLE_PUNCH(
        "Middle Body Punch", "مشت میانی",
        "Momtong Jireugi", "مومتونگ جیرگی",
        TaekwondoBeltTier.WHITE, TaekwondoCategory.STRIKE,
        TaekwondoTrackingKind.ALT_PUNCH,
        TaekwondoGuides.HORSE_STANCE, TaekwondoGuides.HORSE_STANCE, TaekwondoGuides.PUNCH_LEFT,
        "Start in Horse Stance with both fists pulled to ribs",
        "در ایستادن اسب‌سواری با مشت‌های کنار پهلو شروع کن",
        "Snap one fist straight out toward the floating pad",
        "یک مشت را صاف و سریع به سمت میت ضربه بزن",
        "Pull it straight back to ribs while punching opposite side",
        "هم‌زمان با کشیدن مشت به پهلو، با دست دیگر ضربه بزن",
        "Extend each punch straight out from chamber, then pull back",
        "هر مشت را صاف از کنار پهلو بزن و سریع برگردان",
        "PUNCH LEFT ↔ RIGHT", "مشت چپ ↔ راست",
        true, -0.95f, "Middle Punch", "مشت میانی",
    ),
    LOW_BLOCK(
        "Low Block", "دفاع پایین",
        "Arae Makgi", "آره ماکی",
        TaekwondoBeltTier.WHITE, TaekwondoCategory.BLOCK,
        TaekwondoTrackingKind.ALT_LOW_BLOCK,
        TaekwondoGuides.GUARD_STANCE, TaekwondoGuides.LOW_BLOCK_CHAMBER_LEFT, TaekwondoGuides.LOW_BLOCK_LEFT,
        "Load the blocking fist high across your opposite shoulder",
        "مشت مدافع را روی شانه مخالف آماده کن",
        "Pull your other fist sharply back to your ribs",
        "مشت دیگر را سریع به کنار پهلوت بکش",
        "Sweep the blocking forearm straight down past your thigh",
        "ساعد مدافع را محکم رو به پایین از کنار ران رد کن",
        "Load high across shoulder, then sweep strong block down",
        "دست را روی شانه آماده کن و محکم به پایین دفاع کن",
        "BLOCK LOW LEFT ↔ RIGHT", "دفاع پایین چپ ↔ راست",
        true, 0.10f, "Low Block", "دفاع پایین",
    ),
    HIGH_BLOCK(
        "High Rising Block", "دفاع بالا",
        "Olgul Makgi", "اولگول ماکی",
        TaekwondoBeltTier.YELLOW, TaekwondoCategory.BLOCK,
        TaekwondoTrackingKind.ALT_HIGH_BLOCK,
        TaekwondoGuides.GUARD_STANCE, TaekwondoGuides.HIGH_BLOCK_CHAMBER_LEFT, TaekwondoGuides.HIGH_BLOCK_LEFT,
        "Cross your blocking arm low in front of your belt",
        "دست مدافع را پایین و جلوی کمربند قرار بده",
        "Drive the forearm straight up across your face",
        "ساعد را محکم و مستقیم از جلوی صورت بالا ببر",
        "Stop angled above your forehead — pull other fist to ribs",
        "با زاویه بالای پیشانی نگه دار و مشت دیگر را به پهلو بکش",
        "Sweep upward from waist and angle forearm above forehead",
        "از کمر به بالا حرکت کن و ساعد را بالای پیشانی نگه دار",
        "BLOCK HIGH LEFT ↔ RIGHT", "دفاع بالا چپ ↔ راست",
        true, -1.35f, "High Block", "دفاع بالا",
    ),
    FRONT_SNAP_KICK(
        "Front Snap Kick", "لگد جلو",
        "Ap Chagi", "آپ چاگی",
        TaekwondoBeltTier.YELLOW, TaekwondoCategory.KICK,
        TaekwondoTrackingKind.FRONT_KICK,
        TaekwondoGuides.GUARD_STANCE, TaekwondoGuides.FRONT_CHAMBER_LEFT, TaekwondoGuides.FRONT_KICK_LEFT,
        "Guard up high and shift weight onto one standing leg",
        "گارد را بالا نگه دار و وزنت را روی پای تکیه‌گاه بگذار",
        "Chamber your kicking knee high toward your chest",
        "زانوی پای ضربه‌زن را بالا تا نزدیک سینه جمع کن",
        "Snap your foot upward to the pad and re-chamber clean",
        "پا را شلاقی به سمت میت بزن و دوباره تمیز جمع کن",
        "Lift knee high first, snap foot upward, re-chamber",
        "اول زانو را بالا بیاور، سریع لگد بزن و برگردان",
        "FRONT KICK LEFT ↔ RIGHT", "لگد جلو چپ ↔ راست",
        true, -0.25f, "Front Snap Kick", "لگد جلو",
    ),
    SIDE_KICK(
        "Side Kick", "لگد پهلو",
        "Yeop Chagi", "یوپ چاگی",
        TaekwondoBeltTier.GREEN, TaekwondoCategory.KICK,
        TaekwondoTrackingKind.SIDE_KICK,
        TaekwondoGuides.GUARD_STANCE, TaekwondoGuides.SIDE_CHAMBER_LEFT, TaekwondoGuides.SIDE_KICK_LEFT,
        "Turn sideways in guard and bend your kicking knee high",
        "در حالت گارد به پهلو بچرخ و زانوی ضربه‌زن را بالا بیاور",
        "Align hip & shoulder sideways as you chamber the knee",
        "هنگام جمع کردن زانو، لگن و شانه را به پهلو هم‌راستا کن",
        "Drive your heel straight out into the floating target pad",
        "پاشنه پا را صاف و قدرتمند به میت هدف بکوب",
        "Chamber knee high sideways, then thrust heel horizontally",
        "زانو را از پهلو بالا جمع کن و پاشنه را افقی پرتاب کن",
        "SIDE KICK LEFT ↔ RIGHT", "لگد پهلو چپ ↔ راست",
        true, -0.25f, "Side Kick", "لگد پهلو",
    ),
    KNIFE_HAND_STRIKE(
        "Knife-Hand Strike", "ضربه تیغه دست",
        "Sonnal Makgi", "سونال ماکی",
        TaekwondoBeltTier.GREEN, TaekwondoCategory.BLOCK,
        TaekwondoTrackingKind.ALT_KNIFE_HAND,
        TaekwondoGuides.GUARD_STANCE, TaekwondoGuides.KNIFE_HAND_CHAMBER_LEFT, TaekwondoGuides.KNIFE_HAND_LEFT,
        "Chamber open blade hand by ear, helper hand out",
        "تیغه دست باز را کنار گوش آماده کن و دست دیگر جلو",
        "Step and rotate hips toward the target side",
        "قدم بردار و لگن را به سمت هدف بچرخان",
        "Whip knife-hand wide while pulling helper hand to chest",
        "تیغه دست را سریع به پهلو بزن و دست کمکی را به سینه بکش",
        "Chamber by shoulder/ear and whip open hand to the side",
        "دست باز را کنار گوش آماده کن و سریع به پهلو بزن",
        "KNIFE HAND LEFT ↔ RIGHT", "تیغه دست چپ ↔ راست",
        true, -0.98f, "Knife-Hand", "تیغه دست",
    ),
    ROUNDHOUSE_KICK(
        "Roundhouse Kick", "لگد چرخشی",
        "Dollyo Chagi", "دولیو چاگی",
        TaekwondoBeltTier.BLUE, TaekwondoCategory.KICK,
        TaekwondoTrackingKind.ROUNDHOUSE_KICK,
        TaekwondoGuides.GUARD_STANCE, TaekwondoGuides.ROUNDHOUSE_CHAMBER_LEFT, TaekwondoGuides.ROUNDHOUSE_KICK_LEFT,
        "Keep hands guarding high and pivot on standing foot",
        "گارد دست‌ها را بالا نگه دار و روی پای تکیه‌گاه بچرخ",
        "Fold knee horizontally parallel to the floor",
        "زانو را افقی و موازی زمین جمع کن",
        "Whip foot across above waist height to snap the target",
        "روی پا را شلاقی بالاتر از کمر به هدف بکوب",
        "Pivot standing foot, fold knee sideways, whip leg high",
        "روی پای تکیه‌گاه بچرخ، زانو را افقی جمع کن و شلاقی بزن",
        "ROUNDHOUSE LEFT ↔ RIGHT", "لگد چرخشی چپ ↔ راست",
        true, -0.35f, "Roundhouse Kick", "لگد چرخشی",
    ),
    AXE_KICK(
        "Axe Kick", "لگد تبری",
        "Naeryeo Chagi", "نریو چاگی",
        TaekwondoBeltTier.BLUE, TaekwondoCategory.KICK,
        TaekwondoTrackingKind.AXE_KICK,
        TaekwondoGuides.GUARD_STANCE, TaekwondoGuides.AXE_HIGH_LEFT, TaekwondoGuides.AXE_CHOP_LEFT,
        "Start in balanced Fighting Guard facing the pad",
        "در گارد مبارزه متعادل روبه‌روی میت بایست",
        "Swing a tall straight leg up near head height",
        "پا را صاف و بلند تا نزدیک ارتفاع سر بالا ببر",
        "Chop the heel decisively downward back to the floor",
        "پاشنه را محکم و قاطع از بالا به پایین فرود بیاور",
        "Lift straight leg sky high, then chop heel down cleanly",
        "پای صاف را خیلی بالا ببر و پاشنه را محکم پایین بزن",
        "HIGH LIFT ↓ AXE CHOP", "بالا ببر ↓ ضربه تبری",
        true, -0.55f, "Axe Kick", "لگد تبری",
    ),
    CRESCENT_KICK(
        "Crescent Kick", "لگد هلالی",
        "Bandal Chagi", "باندال چاگی",
        TaekwondoBeltTier.RED, TaekwondoCategory.KICK,
        TaekwondoTrackingKind.CRESCENT_KICK,
        TaekwondoGuides.GUARD_STANCE, TaekwondoGuides.CRESCENT_OUT_LEFT, TaekwondoGuides.CRESCENT_SWEEP_LEFT,
        "Start in Fighting Guard with fists high by chin",
        "در گارد مبارزه با مشت‌های کنار چانه شروع کن",
        "Swing leg outward cleanly around chest height",
        "پا را باز و روان تا حدود ارتفاع سینه بالا بیاور",
        "Sweep an arc across center like drawing a rainbow",
        "پا را مثل یک رنگین‌کمان از جلوی مرکز بدن بچرخان",
        "Lift leg outward and sweep a high arc across your centerline",
        "پا را به بیرون بالا ببر و با قوس بلند از وسط عبور بده",
        "SWEEP RAINBOW ARC", "قوس رنگین‌کمانی بزن",
        true, -0.35f, "Crescent Kick", "لگد هلالی",
    ),
    DOUBLE_STRIKE_COMBO(
        "Punch + Side Kick Combo", "ترکیب مشت و لگد پهلو",
        "Gyeorugi Combo", "ترکیب کیوروگی",
        TaekwondoBeltTier.BLACK, TaekwondoCategory.COMBO,
        TaekwondoTrackingKind.PUNCH_KICK_COMBO,
        TaekwondoGuides.GUARD_STANCE, TaekwondoGuides.PUNCH_LEFT, TaekwondoGuides.SIDE_KICK_LEFT,
        "Begin in Fighting Guard facing the pad",
        "در گارد مبارزه روبه‌روی میت آماده شو",
        "Step in with a fast Middle Punch first",
        "اول با یک مشت میانی سریع ضربه بزن",
        "Follow immediately with a crisp Side Kick to finish!",
        "بلافاصله با یک لگد پهلوی سریع ضربه را تمام کن!",
        "Step 1: crisp punch out  →  Step 2: follow with Side Kick!",
        "گام ۱: مشت سریع بزن  ←  گام ۲: بلافاصله لگد پهلو!",
        "1. PUNCH  →  2. SIDE KICK", "۱. مشت  ←  ۲. لگد پهلو",
        true, -0.35f, "Punch + Side Kick", "مشت + لگد پهلو",
    );

    val title: String get() = tr(enTitle, faTitle)
    val koreanName: String get() = tr(enKoreanName, faKoreanName)
    val step1: String get() = tr(enStep1, faStep1)
    val step2: String get() = tr(enStep2, faStep2)
    val step3: String get() = tr(enStep3, faStep3)
    val cue: String get() = tr(enCue, faCue)
    val motionHint: String get() = tr(enMotionHint, faMotionHint)
    val shortTitle: String get() = tr(enShortTitle, faShortTitle)
}

/** Normalised coordinates of the exact fist or foot demonstrated by the coach. */
internal fun TaekwondoMove.target(side: Int, comboPunch: Boolean = false): Point {
    val end = when {
        comboPunch -> guideChamber.leftArm.end
        category == TaekwondoCategory.KICK || category == TaekwondoCategory.COMBO -> guideStrike.leftLeg.end
        else -> guideStrike.leftArm.end
    }
    return if (side > 0) end.copy(x = -end.x) else end
}

internal fun TaekwondoMove.pad(pose: MotionPose, side: Int, comboPunch: Boolean = false): Point {
    val tip = target(side, comboPunch)
    return Point(pose.hipCenter.x + tip.x * pose.torsoHeight, pose.hipCenter.y + tip.y * pose.torsoHeight)
}

internal data class TaekwondoTrackUpdate(
    val repScored: Boolean,
    val stanceAligned: Boolean,
    val struckSide: Int,
    val cue: String,
    val formStatus: LimbMatchStatus? = null,
    val comboStage: Int = 0,
    val nextSideHint: Int = -1,
    val power: TaekwondoStrikePower = TaekwondoStrikePower.CLEAN,
    val peakSpeed: Float = 0f,
    val chamberReady: Boolean = false,
)

/** Stateful biomechanical detector covering stances, blocks, punches, kicks, combos & snap velocity. */
internal class TaekwondoMoveDetector(initialMove: TaekwondoMove = TaekwondoMove.HORSE_STANCE) {
    private data class LimbSample(val timeMs: Long, val nx: Float, val ny: Float)

    private var move = initialMove
    private var returnedToGuard = false
    private var preferredSide = -1
    private var axePrimedSide = 0
    private var comboStage = 0
    private var cooldownMs = 0L
    private var clockMs = 0L
    private val limbHistories = Array(4) { ArrayDeque<LimbSample>(10) }

    fun reset(nextMove: TaekwondoMove) {
        move = nextMove
        returnedToGuard = false
        preferredSide = -1
        axePrimedSide = 0
        comboStage = 0
        cooldownMs = 0L
        clockMs = 0L
        limbHistories.forEach { it.clear() }
    }

    private fun recordLimb(idx: Int, pt: Point?, hipCenter: Point, torso: Float) {
        val q = limbHistories[idx]
        if (pt == null || torso <= 1f) {
            q.clear()
            return
        }
        val nx = (pt.x - hipCenter.x) / torso
        val ny = (pt.y - hipCenter.y) / torso
        q.addLast(LimbSample(clockMs, nx, ny))
        while (q.size > 1 && clockMs - q.first().timeMs > VELOCITY_WINDOW_MS) {
            q.removeFirst()
        }
    }

    private fun peakVelocity(idx: Int): Float {
        val q = limbHistories[idx]
        if (q.size < 2) return 0f
        var maxSpd = 0f
        val newest = q.last()
        for (sample in q) {
            val dt = (newest.timeMs - sample.timeMs)
            if (dt in 20L..VELOCITY_WINDOW_MS) {
                val dist = kotlin.math.hypot(newest.nx - sample.nx, newest.ny - sample.ny)
                val spd = dist / (dt / 1000f)
                if (spd > maxSpd) maxSpd = spd
            }
        }
        return maxSpd
    }

    private fun classifyPower(speed: Float): TaekwondoStrikePower = when {
        speed >= KIHAP_SPEED_THRESHOLD -> TaekwondoStrikePower.KIHAP
        speed >= CRISP_SPEED_THRESHOLD -> TaekwondoStrikePower.CRISP
        else -> TaekwondoStrikePower.CLEAN
    }

    fun update(dtMs: Long, pose: MotionPose?, tolerance: Float, padSide: Int? = null): TaekwondoTrackUpdate {
        if (pose == null || pose.torsoHeight <= 0f) {
            returnedToGuard = false
            comboStage = 0
            axePrimedSide = 0
            limbHistories.forEach { it.clear() }
            return TaekwondoTrackUpdate(
                repScored = false,
                stanceAligned = false,
                struckSide = 0,
                cue = tr("Step into full camera view so we can see hands & feet", "کامل وارد کادر دوربین شو تا دست‌ها و پاها دیده شوند"),
                comboStage = comboStage,
                nextSideHint = preferredSide,
            )
        }
        cooldownMs = (cooldownMs - dtMs).coerceAtLeast(0L)
        clockMs += dtMs.coerceAtLeast(1L)
        val torso = pose.torsoHeight

        val lh = pose.left.hand
        val rh = pose.right.hand
        val scY = pose.shoulderCenter.y
        val hipCenter = pose.hipCenter
        val ll = pose.leftLeg
        val rl = pose.rightLeg
        val lf = ll?.foot ?: ll?.ankle
        val rf = rl?.foot ?: rl?.ankle

        fun onPad(side: Int, punch: Boolean = false): Boolean {
            if (padSide == null) return true
            if (side != padSide) return false
            val kick = !punch && (move.category == TaekwondoCategory.KICK || move.category == TaekwondoCategory.COMBO)
            val tip = if (kick) {
                if (side < 0) lf else rf
            } else if (side < 0) lh else rh
            return tip != null && tip.distanceTo(move.pad(pose, side, punch)) <= torso * tolerance
        }

        recordLimb(0, lh, hipCenter, torso)
        recordLimb(1, rh, hipCenter, torso)
        recordLimb(2, lf, hipCenter, torso)
        recordLimb(3, rf, hipCenter, torso)

        if (move.trackingKind == TaekwondoTrackingKind.HOLD_STANCE) {
            val stanceTol = maxOf(tolerance * 1.5f, 0.45f).coerceAtMost(0.60f)
            val status = move.guideStrike.evaluateLimbs(pose, stanceTol)
            val visible = lh != null && rh != null && ll?.ankle != null && rl?.ankle != null
            val aligned = visible && status.matchedCount >= 4
            val cue = when {
                !visible -> tr("Show both hands and feet", "هر دو دست و پا را در کادر نگه دار")
                status.allMatched -> tr("All green! Strong Taekwondo stance!", "همه سبز شد! ایستادن تکواندوی عالی!")
                aligned -> tr("Great form! Hold steady!", "فرم عالیه! محکم نگه دار!")
                !status.leftLeg || !status.rightLeg -> if (move == TaekwondoMove.HORSE_STANCE) {
                    tr("Bend both knees wider & deeper", "هر دو زانو را بازتر و عمیق‌تر خم کن")
                } else {
                    tr("Step into a balanced athletic stance", "در یک ایستادن ورزشی و متعادل قرار بگیر")
                }
                !status.leftArm || !status.rightArm -> if (move == TaekwondoMove.HORSE_STANCE) {
                    tr("Pull both fists tight by your ribs", "هر دو مشت را محکم کنار پهلو بکش")
                } else {
                    tr("Raise both fists up to guard your chin", "هر دو مشت را برای گارد تا چانه بالا بیاور")
                }
                else -> move.cue
            }
            return TaekwondoTrackUpdate(
                repScored = false,
                stanceAligned = aligned,
                struckSide = 0,
                cue = cue,
                formStatus = status,
                comboStage = 0,
                nextSideHint = 0,
            )
        }

        var detectedSide = 0
        var isNeutral = false
        var missingHint: String? = null

        when (move.trackingKind) {
            TaekwondoTrackingKind.ALT_PUNCH -> {
                if (lh == null || rh == null) {
                    missingHint = tr("Keep both hands visible", "هر دو دست را داخل کادر نگه دار")
                } else {
                    val leftOut = (pose.left.shoulder.x - lh.x) / torso
                    val rightOut = (rh.x - pose.right.shoulder.x) / torso
                    val leftChest = lh.y < hipCenter.y + 0.1f * torso && lh.y > scY - 0.5f * torso
                    val rightChest = rh.y < hipCenter.y + 0.1f * torso && rh.y > scY - 0.5f * torso
                    detectedSide = when {
                        leftOut >= 0.56f && leftChest && leftOut >= rightOut + 0.08f -> -1
                        rightOut >= 0.56f && rightChest && rightOut >= leftOut + 0.08f -> 1
                        else -> 0
                    }
                    isNeutral = leftOut < 0.36f && rightOut < 0.36f
                }
            }

            TaekwondoTrackingKind.ALT_LOW_BLOCK -> {
                if (lh == null || rh == null) {
                    missingHint = tr("Keep both arms visible", "هر دو بازو را داخل کادر نگه دار")
                } else {
                    val leftLow = (lh.y - scY) / torso >= 0.68f && (hipCenter.x - lh.x) / torso >= 0.40f
                    val rightLow = (rh.y - scY) / torso >= 0.68f && (rh.x - hipCenter.x) / torso >= 0.40f
                    val leftOut = (pose.left.shoulder.x - lh.x) / torso
                    val rightOut = (rh.x - pose.right.shoulder.x) / torso
                    detectedSide = when {
                        leftLow && !rightLow -> -1
                        rightLow && !leftLow -> 1
                        else -> 0
                    }
                    isNeutral = lh.y < hipCenter.y - 0.15f * torso && rh.y < hipCenter.y - 0.15f * torso && leftOut < 0.50f && rightOut < 0.50f
                }
            }

            TaekwondoTrackingKind.ALT_HIGH_BLOCK -> {
                if (lh == null || rh == null) {
                    missingHint = tr("Keep both arms visible", "هر دو بازو را داخل کادر نگه دار")
                } else {
                    val leftHigh = (scY - lh.y) / torso >= 0.28f && (lh.y - scY) / torso <= 0.1f && (rh.y - scY) / torso >= 0.25f
                    val rightHigh = (scY - rh.y) / torso >= 0.28f && (rh.y - scY) / torso <= 0.1f && (lh.y - scY) / torso >= 0.25f
                    detectedSide = when {
                        leftHigh && !rightHigh -> -1
                        rightHigh && !leftHigh -> 1
                        else -> 0
                    }
                    isNeutral = (scY - lh.y) / torso < 0.12f && (scY - rh.y) / torso < 0.12f
                }
            }

            TaekwondoTrackingKind.ALT_KNIFE_HAND -> {
                if (lh == null || rh == null) {
                    missingHint = tr("Keep both hands visible", "هر دو دست را داخل کادر نگه دار")
                } else {
                    val leftOut = (pose.left.shoulder.x - lh.x) / torso
                    val rightOut = (rh.x - pose.right.shoulder.x) / torso
                    val rightGuard = (rh.x - pose.shoulderCenter.x) / torso < 0.35f
                    val leftGuard = (pose.shoulderCenter.x - lh.x) / torso < 0.35f
                    detectedSide = when {
                        leftOut >= 0.62f && rightGuard -> -1
                        rightOut >= 0.62f && leftGuard -> 1
                        else -> 0
                    }
                    isNeutral = leftOut < 0.40f && rightOut < 0.40f
                }
            }

            TaekwondoTrackingKind.FRONT_KICK -> {
                if (ll == null || rl == null || lf == null || rf == null) {
                    missingHint = tr("Step back slightly so legs are visible", "کمی عقب برو تا پاها کامل دیده شوند")
                } else {
                    val diff = (rf.y - lf.y) / torso
                    val leftHigh = (ll.knee?.let { (ll.hip.y - it.y) / torso >= 0.02f } ?: false) || (ll.hip.y - lf.y) / torso >= 0.15f || diff >= 0.34f
                    val rightHigh = (rl.knee?.let { (rl.hip.y - it.y) / torso >= 0.02f } ?: false) || (rl.hip.y - rf.y) / torso >= 0.15f || -diff >= 0.34f
                    val leftInLane = abs(lf.x - ll.hip.x) / torso < 0.85f
                    val rightInLane = abs(rf.x - rl.hip.x) / torso < 0.85f
                    detectedSide = when {
                        leftHigh && !rightHigh && leftInLane && diff >= 0.28f -> -1
                        rightHigh && !leftHigh && rightInLane && -diff >= 0.28f -> 1
                        else -> 0
                    }
                    isNeutral = abs(diff) <= 0.18f && lf.y > ll.hip.y + 0.55f * torso && rf.y > rl.hip.y + 0.55f * torso
                }
            }

            TaekwondoTrackingKind.SIDE_KICK -> {
                if (ll == null || rl == null || lf == null || rf == null) {
                    missingHint = tr("Step back slightly so feet are visible", "کمی عقب برو تا کف پاها دیده شوند")
                } else {
                    val leftOut = (ll.hip.x - lf.x) / torso
                    val rightOut = (rf.x - rl.hip.x) / torso
                    val leftHigh = (rf.y - lf.y) / torso >= 0.20f || (ll.hip.y - lf.y) / torso >= -0.35f
                    val rightHigh = (lf.y - rf.y) / torso >= 0.20f || (rl.hip.y - rf.y) / torso >= -0.35f
                    detectedSide = when {
                        leftOut >= 0.68f && leftHigh && leftOut > rightOut + 0.15f -> -1
                        rightOut >= 0.68f && rightHigh && rightOut > leftOut + 0.15f -> 1
                        else -> 0
                    }
                    isNeutral = leftOut < 0.45f && rightOut < 0.45f
                }
            }

            TaekwondoTrackingKind.ROUNDHOUSE_KICK -> {
                if (ll == null || rl == null || lf == null || rf == null) {
                    missingHint = tr("Step back slightly so legs are visible", "کمی عقب برو تا پاها کامل دیده شوند")
                } else {
                    val leftOut = (ll.hip.x - lf.x) / torso
                    val rightOut = (rf.x - rl.hip.x) / torso
                    val diff = (rf.y - lf.y) / torso
                    val leftArc = leftOut >= 0.55f && ((ll.hip.y - lf.y) / torso >= 0.05f || diff >= 0.35f)
                    val rightArc = rightOut >= 0.55f && ((rl.hip.y - rf.y) / torso >= 0.05f || -diff >= 0.35f)
                    detectedSide = when {
                        leftArc && !rightArc -> -1
                        rightArc && !leftArc -> 1
                        else -> 0
                    }
                    isNeutral = leftOut < 0.42f && rightOut < 0.42f && abs(diff) <= 0.22f
                }
            }

            TaekwondoTrackingKind.AXE_KICK -> {
                if (ll == null || rl == null || lf == null || rf == null) {
                    missingHint = tr("Step back slightly so legs are visible", "کمی عقب برو تا پاها کامل دیده شوند")
                } else {
                    val diff = (rf.y - lf.y) / torso
                    val leftPeak = diff >= 0.52f || (ll.hip.y - lf.y) / torso >= 0.10f
                    val rightPeak = -diff >= 0.52f || (rl.hip.y - rf.y) / torso >= 0.10f
                    if (leftPeak && axePrimedSide == 0) {
                        axePrimedSide = -1
                    } else if (rightPeak && axePrimedSide == 0) {
                        axePrimedSide = 1
                    } else if (axePrimedSide != 0 && abs(diff) <= 0.34f && lf.y > ll.hip.y + 0.55f * torso && rf.y > rl.hip.y + 0.55f * torso) {
                        detectedSide = axePrimedSide
                        axePrimedSide = 0
                        returnedToGuard = true
                    }
                    isNeutral = axePrimedSide == 0 && abs(diff) <= 0.20f
                }
            }

            TaekwondoTrackingKind.CRESCENT_KICK -> {
                if (ll == null || rl == null || lf == null || rf == null) {
                    missingHint = tr("Step back slightly so legs are visible", "کمی عقب برو تا پاها کامل دیده شوند")
                } else {
                    val diff = (rf.y - lf.y) / torso
                    val leftSweep = (lf.y - ll.hip.y) / torso <= 0.25f && (lf.x - hipCenter.x) / torso >= -0.05f && diff >= 0.30f
                    val rightSweep = (rf.y - rl.hip.y) / torso <= 0.25f && (hipCenter.x - rf.x) / torso >= -0.05f && -diff >= 0.30f
                    detectedSide = when {
                        leftSweep && !rightSweep -> -1
                        rightSweep && !leftSweep -> 1
                        else -> 0
                    }
                    isNeutral = abs(diff) <= 0.20f && (ll.hip.x - lf.x) / torso < 0.55f && (rf.x - rl.hip.x) / torso < 0.55f
                }
            }

            TaekwondoTrackingKind.PUNCH_KICK_COMBO -> {
                if (lh == null || rh == null || ll == null || rl == null || lf == null || rf == null) {
                    missingHint = tr("Keep both hands & feet in frame", "دست‌ها و پاها را داخل کادر نگه دار")
                } else {
                    val leftPunch = (pose.left.shoulder.x - lh.x) / torso >= 0.54f
                    val rightPunch = (rh.x - pose.right.shoulder.x) / torso >= 0.54f
                    val leftKick = (ll.hip.x - lf.x) / torso >= 0.56f && (rf.y - lf.y) / torso >= 0.18f
                    val rightKick = (rf.x - rl.hip.x) / torso >= 0.56f && (lf.y - rf.y) / torso >= 0.18f
                    if (comboStage == 0) {
                        if ((leftPunch || rightPunch) && returnedToGuard && cooldownMs == 0L && onPad(if (leftPunch) -1 else 1, punch = true)) {
                            comboStage = 1
                            preferredSide = if (leftPunch) -1 else 1
                            cooldownMs = 150L
                        } else {
                            isNeutral = (pose.left.shoulder.x - lh.x) / torso < 0.42f &&
                                (rh.x - pose.right.shoulder.x) / torso < 0.42f &&
                                (ll.hip.x - lf.x) / torso < 0.45f &&
                                (rf.x - rl.hip.x) / torso < 0.45f
                        }
                    } else {
                        detectedSide = when {
                            leftKick -> -1
                            rightKick -> 1
                            else -> 0
                        }
                    }
                }
            }

            TaekwondoTrackingKind.HOLD_STANCE -> Unit
        }

        if (missingHint != null) {
            returnedToGuard = false
            axePrimedSide = 0
            comboStage = 0
            return TaekwondoTrackUpdate(
                repScored = false,
                stanceAligned = false,
                struckSide = 0,
                cue = missingHint,
                comboStage = comboStage,
                nextSideHint = preferredSide,
            )
        }

        if (isNeutral) {
            returnedToGuard = true
        }

        var scored = false
        var struckSide = 0
        var power = TaekwondoStrikePower.CLEAN
        var peakSpeed = 0f
        if (detectedSide != 0 && cooldownMs == 0L && returnedToGuard && onPad(detectedSide)) {
            scored = true
            struckSide = detectedSide
            peakSpeed = when (move.category) {
                TaekwondoCategory.KICK -> peakVelocity(if (detectedSide < 0) 2 else 3)
                TaekwondoCategory.COMBO -> maxOf(
                    peakVelocity(if (detectedSide < 0) 2 else 3),
                    peakVelocity(if (detectedSide < 0) 0 else 1),
                )
                else -> peakVelocity(if (detectedSide < 0) 0 else 1)
            }
            power = classifyPower(peakSpeed)
            preferredSide = -detectedSide
            returnedToGuard = false
            comboStage = 0
            cooldownMs = REP_COOLDOWN_MS
        }

        val chamberReady = when (move.category) {
            TaekwondoCategory.KICK -> {
                val leftKneeUp = ll?.knee?.let { (ll.hip.y - it.y) / torso >= 0.01f } == true
                val rightKneeUp = rl?.knee?.let { (rl.hip.y - it.y) / torso >= 0.01f } == true
                leftKneeUp || rightKneeUp || axePrimedSide != 0
            }
            TaekwondoCategory.COMBO -> comboStage == 1
            else -> false
        }

        val cue = when {
            scored && move.trackingKind == TaekwondoTrackingKind.PUNCH_KICK_COMBO -> tr("KIHAP! Clean punch + kick combo!", "کی‌هاپ! ترکیب مشت و لگد فوق‌العاده!")
            scored && power == TaekwondoStrikePower.KIHAP -> {
                val nextEn = if (preferredSide < 0) "left" else "right"
                val nextFa = if (preferredSide < 0) "چپ" else "راست"
                tr("KIHAP POWER! Now $nextEn side!", "قدرت کی‌هاپ! حالا سمت $nextFa!")
            }
            scored -> {
                val nextEn = if (preferredSide < 0) "left" else "right"
                val nextFa = if (preferredSide < 0) "چپ" else "راست"
                tr("TAEKWON! Now strike with $nextEn side!", "تکوان! حالا با سمت $nextFa ضربه بزن!")
            }
            move.trackingKind == TaekwondoTrackingKind.AXE_KICK && axePrimedSide != 0 -> tr("Good height — now chop straight down!", "ارتفاع عالی — حالا محکم به پایین بزن!")
            move.trackingKind == TaekwondoTrackingKind.PUNCH_KICK_COMBO && comboStage == 1 -> tr("Punch landed — now drive your Side Kick!", "مشت عالی خورد — حالا لگد پهلو بزن!")
            chamberReady -> tr("Great chamber — SNAP the kick now!", "آماده‌سازی عالی — حالا شلاقی لگد بزن!")
            else -> move.cue
        }

        return TaekwondoTrackUpdate(
            repScored = scored,
            stanceAligned = false,
            struckSide = struckSide,
            cue = cue,
            comboStage = comboStage,
            nextSideHint = preferredSide,
            power = power,
            peakSpeed = peakSpeed,
            chamberReady = chamberReady,
        )
    }

    private companion object {
        const val REP_COOLDOWN_MS = 280L
        const val VELOCITY_WINDOW_MS = 240L
        const val CRISP_SPEED_THRESHOLD = 1.6f
        const val KIHAP_SPEED_THRESHOLD = 3.2f
    }
}

internal object TaekwondoCurriculumPlanner {
    fun buildCurriculum(belt: TaekwondoBelt): List<TaekwondoMove> = when (belt) {
        TaekwondoBelt.ALL_BELTS -> TaekwondoMove.entries.toList()
        TaekwondoBelt.WHITE_BELT -> TaekwondoMove.entries.filter { it.belt == TaekwondoBeltTier.WHITE }
        TaekwondoBelt.YELLOW_BELT -> TaekwondoMove.entries.filter {
            it.belt == TaekwondoBeltTier.YELLOW || it.belt == TaekwondoBeltTier.GREEN
        }
        TaekwondoBelt.BLUE_BELT -> TaekwondoMove.entries.filter {
            it.belt == TaekwondoBeltTier.BLUE || it.belt == TaekwondoBeltTier.RED || it.belt == TaekwondoBeltTier.BLACK
        }
    }
}
