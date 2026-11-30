package com.activekids.game.motion

import com.activekids.settings.TaekwondoBelt
import kotlin.math.abs

internal enum class TaekwondoBeltTier(
    val title: String,
    val shortTitle: String,
    val color: Int,
    val sashColor: Int = color,
) {
    WHITE("White Belt", "WHITE BELT", 0xFFF1F5F9.toInt(), 0xFFE2E8F0.toInt()),
    YELLOW("Yellow Belt", "YELLOW BELT", 0xFFFACC15.toInt(), 0xFFEAB308.toInt()),
    GREEN("Green Belt", "GREEN BELT", 0xFF4ADE80.toInt(), 0xFF16A34A.toInt()),
    BLUE("Blue Belt", "BLUE BELT", 0xFF38BDF8.toInt(), 0xFF0284C7.toInt()),
    RED("Red Belt", "RED BELT", 0xFFFB7185.toInt(), 0xFFDC2626.toInt()),
    BLACK("Black Belt", "BLACK BELT", 0xFFF59E0B.toInt(), 0xFF111827.toInt()),
}

internal enum class TaekwondoStrikePower(
    val label: String,
    val points: Int,
    val color: Int,
) {
    CLEAN("CLEAN STRIKE", 100, 0xFF38BDF8.toInt()),
    SOLID("SOLID FORM!", 150, 0xFF4ADE80.toInt()),
    CRISP("CRISP SNAP!", 150, 0xFFFACC15.toInt()),
    KIHAP("KIHAP POWER!", 250, 0xFFFB7185.toInt()),
}

internal enum class TaekwondoCategory(val label: String) {
    STANCE("STANCE"),
    BLOCK("BLOCK"),
    STRIKE("STRIKE"),
    KICK("KICK"),
    COMBO("COMBO"),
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
    val title: String,
    val koreanName: String,
    val belt: TaekwondoBeltTier,
    val category: TaekwondoCategory,
    val trackingKind: TaekwondoTrackingKind,
    val guideReady: PoseGuide,
    val guideChamber: PoseGuide,
    val guideStrike: PoseGuide,
    val step1: String,
    val step2: String,
    val step3: String,
    val cue: String,
    val motionHint: String,
    val alternatesSides: Boolean,
    val targetYRatio: Float,
    val shortTitle: String = title,
) {
    HORSE_STANCE(
        "Horse-Riding Stance", "Juchum Seogi", TaekwondoBeltTier.WHITE, TaekwondoCategory.STANCE,
        TaekwondoTrackingKind.HOLD_STANCE,
        TaekwondoGuides.HORSE_STANCE, TaekwondoGuides.HORSE_STANCE, TaekwondoGuides.HORSE_STANCE,
        "Step feet wide apart beyond your shoulders",
        "Bend both knees deep and keep your back upright",
        "Pull tight fists above your belt — hold steady!",
        "Feet wide, knees bent deep, fists chambered by ribs",
        "HOLD DEEP WIDE STANCE", false, 0f, "Horse Stance",
    ),
    FIGHTING_GUARD(
        "Fighting Guard Stance", "Gyeorugi Seogi", TaekwondoBeltTier.WHITE, TaekwondoCategory.STANCE,
        TaekwondoTrackingKind.HOLD_STANCE,
        TaekwondoGuides.GUARD_STANCE, TaekwondoGuides.GUARD_STANCE, TaekwondoGuides.GUARD_STANCE,
        "Take an athletic shoulder-width balanced stance",
        "Keep knees springy and weight evenly ready",
        "Raise fists high by your cheekbones — eyes forward!",
        "Springy knees, elbows tucked, fists guarding your chin",
        "HOLD FIGHTING GUARD", false, 0f, "Fighting Guard",
    ),
    MIDDLE_PUNCH(
        "Middle Body Punch", "Momtong Jireugi", TaekwondoBeltTier.WHITE, TaekwondoCategory.STRIKE,
        TaekwondoTrackingKind.ALT_PUNCH,
        TaekwondoGuides.HORSE_STANCE, TaekwondoGuides.HORSE_STANCE, TaekwondoGuides.PUNCH_LEFT,
        "Start in Horse Stance with both fists pulled to ribs",
        "Snap one fist straight out toward the floating pad",
        "Pull it straight back to ribs while punching opposite side",
        "Extend each punch straight out from chamber, then pull back",
        "PUNCH LEFT ↔ RIGHT", true, -0.95f, "Middle Punch",
    ),
    LOW_BLOCK(
        "Low Block", "Arae Makgi", TaekwondoBeltTier.WHITE, TaekwondoCategory.BLOCK,
        TaekwondoTrackingKind.ALT_LOW_BLOCK,
        TaekwondoGuides.GUARD_STANCE, TaekwondoGuides.LOW_BLOCK_CHAMBER_LEFT, TaekwondoGuides.LOW_BLOCK_LEFT,
        "Load the blocking fist high across your opposite shoulder",
        "Pull your other fist sharply back to your ribs",
        "Sweep the blocking forearm straight down past your thigh",
        "Load high across shoulder, then sweep strong block down",
        "BLOCK LOW LEFT ↔ RIGHT", true, 0.10f, "Low Block",
    ),
    HIGH_BLOCK(
        "High Rising Block", "Olgul Makgi", TaekwondoBeltTier.YELLOW, TaekwondoCategory.BLOCK,
        TaekwondoTrackingKind.ALT_HIGH_BLOCK,
        TaekwondoGuides.GUARD_STANCE, TaekwondoGuides.HIGH_BLOCK_CHAMBER_LEFT, TaekwondoGuides.HIGH_BLOCK_LEFT,
        "Cross your blocking arm low in front of your belt",
        "Drive the forearm straight up across your face",
        "Stop angled above your forehead — pull other fist to ribs",
        "Sweep upward from waist and angle forearm above forehead",
        "BLOCK HIGH LEFT ↔ RIGHT", true, -1.35f, "High Block",
    ),
    FRONT_SNAP_KICK(
        "Front Snap Kick", "Ap Chagi", TaekwondoBeltTier.YELLOW, TaekwondoCategory.KICK,
        TaekwondoTrackingKind.FRONT_KICK,
        TaekwondoGuides.GUARD_STANCE, TaekwondoGuides.FRONT_CHAMBER_LEFT, TaekwondoGuides.FRONT_KICK_LEFT,
        "Guard up high and shift weight onto one standing leg",
        "Chamber your kicking knee high toward your chest",
        "Snap your foot upward to the pad and re-chamber clean",
        "Lift knee high first, snap foot upward, re-chamber",
        "FRONT KICK LEFT ↔ RIGHT", true, -0.25f, "Front Snap Kick",
    ),
    SIDE_KICK(
        "Side Kick", "Yeop Chagi", TaekwondoBeltTier.GREEN, TaekwondoCategory.KICK,
        TaekwondoTrackingKind.SIDE_KICK,
        TaekwondoGuides.GUARD_STANCE, TaekwondoGuides.SIDE_CHAMBER_LEFT, TaekwondoGuides.SIDE_KICK_LEFT,
        "Turn sideways in guard and bend your kicking knee high",
        "Align hip & shoulder sideways as you chamber the knee",
        "Drive your heel straight out into the floating target pad",
        "Chamber knee high sideways, then thrust heel horizontally",
        "SIDE KICK LEFT ↔ RIGHT", true, -0.25f, "Side Kick",
    ),
    KNIFE_HAND_STRIKE(
        "Knife-Hand Strike", "Sonnal Makgi", TaekwondoBeltTier.GREEN, TaekwondoCategory.BLOCK,
        TaekwondoTrackingKind.ALT_KNIFE_HAND,
        TaekwondoGuides.GUARD_STANCE, TaekwondoGuides.KNIFE_HAND_CHAMBER_LEFT, TaekwondoGuides.KNIFE_HAND_LEFT,
        "Chamber open blade hand by ear, helper hand out",
        "Step and rotate hips toward the target side",
        "Whip knife-hand wide while pulling helper hand to chest",
        "Chamber by shoulder/ear and whip open hand to the side",
        "KNIFE HAND LEFT ↔ RIGHT", true, -0.98f, "Knife-Hand",
    ),
    ROUNDHOUSE_KICK(
        "Roundhouse Kick", "Dollyo Chagi", TaekwondoBeltTier.BLUE, TaekwondoCategory.KICK,
        TaekwondoTrackingKind.ROUNDHOUSE_KICK,
        TaekwondoGuides.GUARD_STANCE, TaekwondoGuides.ROUNDHOUSE_CHAMBER_LEFT, TaekwondoGuides.ROUNDHOUSE_KICK_LEFT,
        "Keep hands guarding high and pivot on standing foot",
        "Fold knee horizontally parallel to the floor",
        "Whip foot across above waist height to snap the target",
        "Pivot standing foot, fold knee sideways, whip leg high",
        "ROUNDHOUSE LEFT ↔ RIGHT", true, -0.35f, "Roundhouse Kick",
    ),
    AXE_KICK(
        "Axe Kick", "Naeryeo Chagi", TaekwondoBeltTier.BLUE, TaekwondoCategory.KICK,
        TaekwondoTrackingKind.AXE_KICK,
        TaekwondoGuides.GUARD_STANCE, TaekwondoGuides.AXE_HIGH_LEFT, TaekwondoGuides.AXE_CHOP_LEFT,
        "Start in balanced Fighting Guard facing the pad",
        "Swing a tall straight leg up near head height",
        "Chop the heel decisively downward back to the floor",
        "Lift straight leg sky high, then chop heel down cleanly",
        "HIGH LIFT ↓ AXE CHOP", true, -0.55f, "Axe Kick",
    ),
    CRESCENT_KICK(
        "Crescent Kick", "Bandal Chagi", TaekwondoBeltTier.RED, TaekwondoCategory.KICK,
        TaekwondoTrackingKind.CRESCENT_KICK,
        TaekwondoGuides.GUARD_STANCE, TaekwondoGuides.CRESCENT_OUT_LEFT, TaekwondoGuides.CRESCENT_SWEEP_LEFT,
        "Start in Fighting Guard with fists high by chin",
        "Swing leg outward cleanly around chest height",
        "Sweep an arc across center like drawing a rainbow",
        "Lift leg outward and sweep a high arc across your centerline",
        "SWEEP RAINBOW ARC", true, -0.35f, "Crescent Kick",
    ),
    DOUBLE_STRIKE_COMBO(
        "Punch + Side Kick Combo", "Gyeorugi Combo", TaekwondoBeltTier.BLACK, TaekwondoCategory.COMBO,
        TaekwondoTrackingKind.PUNCH_KICK_COMBO,
        TaekwondoGuides.GUARD_STANCE, TaekwondoGuides.PUNCH_LEFT, TaekwondoGuides.SIDE_KICK_LEFT,
        "Begin in Fighting Guard facing the pad",
        "Step in with a fast Middle Punch first",
        "Follow immediately with a crisp Side Kick to finish!",
        "Step 1: crisp punch out  →  Step 2: follow with Side Kick!",
        "1. PUNCH  →  2. SIDE KICK", true, -0.35f, "Punch + Side Kick",
    ),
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
    private var returnedToGuard = true
    private var lastSide = 0
    private var preferredSide = -1
    private var axePrimedSide = 0
    private var comboStage = 0
    private var cooldownMs = 0L
    private var clockMs = 0L
    private val limbHistories = Array(4) { ArrayDeque<LimbSample>(10) }

    fun reset(nextMove: TaekwondoMove) {
        move = nextMove
        returnedToGuard = true
        lastSide = 0
        preferredSide = -1
        axePrimedSide = 0
        comboStage = 0
        cooldownMs = 0L
        clockMs = 0L
        limbHistories.forEach { it.clear() }
    }

    private fun recordLimb(idx: Int, pt: Point?, hipCenter: Point, torso: Float) {
        val q = limbHistories[idx]
        if (pt == null || torso <= 1f) return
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

    fun update(dtMs: Long, pose: MotionPose?, tolerance: Float): TaekwondoTrackUpdate {
        if (pose == null || pose.torsoHeight <= 0f) {
            return TaekwondoTrackUpdate(
                repScored = false,
                stanceAligned = false,
                struckSide = 0,
                cue = "Step into full camera view so we can see hands & feet",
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
        val lf = ll?.foot ?: ll?.ankle ?: ll?.knee
        val rf = rl?.foot ?: rl?.ankle ?: rl?.knee

        recordLimb(0, lh, hipCenter, torso)
        recordLimb(1, rh, hipCenter, torso)
        recordLimb(2, lf, hipCenter, torso)
        recordLimb(3, rf, hipCenter, torso)

        if (move.trackingKind == TaekwondoTrackingKind.HOLD_STANCE) {
            val stanceTol = maxOf(tolerance * 1.5f, 0.45f).coerceAtMost(0.60f)
            val status = move.guideStrike.evaluateLimbs(pose, stanceTol)
            val aligned = status.allMatched || status.matchedCount >= 4
            val cue = when {
                status.allMatched -> "All green! Strong Taekwondo stance!"
                aligned -> "Great form! Hold steady!"
                !status.leftLeg || !status.rightLeg -> if (move == TaekwondoMove.HORSE_STANCE) "Bend both knees wider & deeper" else "Step into a balanced athletic stance"
                !status.leftArm || !status.rightArm -> if (move == TaekwondoMove.HORSE_STANCE) "Pull both fists tight by your ribs" else "Raise both fists up to guard your chin"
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
                    missingHint = "Keep both hands visible"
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
                    missingHint = "Keep both arms visible"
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
                    missingHint = "Keep both arms visible"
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
                    missingHint = "Keep both hands visible"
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
                    missingHint = "Step back slightly so legs are visible"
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
                    missingHint = "Step back slightly so feet are visible"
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
                    missingHint = "Step back slightly so legs are visible"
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
                    missingHint = "Step back slightly so legs are visible"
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
                    missingHint = "Step back slightly so legs are visible"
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
                    missingHint = "Keep both hands & feet in frame"
                } else {
                    val leftPunch = (pose.left.shoulder.x - lh.x) / torso >= 0.54f
                    val rightPunch = (rh.x - pose.right.shoulder.x) / torso >= 0.54f
                    val leftKick = (ll.hip.x - lf.x) / torso >= 0.56f && (rf.y - lf.y) / torso >= 0.18f
                    val rightKick = (rf.x - rl.hip.x) / torso >= 0.56f && (lf.y - rf.y) / torso >= 0.18f
                    if (comboStage == 0) {
                        if ((leftPunch || rightPunch) && returnedToGuard && cooldownMs == 0L) {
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
        if (detectedSide != 0 && cooldownMs == 0L && (returnedToGuard || detectedSide != lastSide)) {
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
            lastSide = detectedSide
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
            scored && move.trackingKind == TaekwondoTrackingKind.PUNCH_KICK_COMBO -> "KIHAP! Clean punch + kick combo!"
            scored && power == TaekwondoStrikePower.KIHAP -> {
                val nextLabel = if (preferredSide < 0) "left" else "right"
                "KIHAP POWER! Now $nextLabel side!"
            }
            scored -> {
                val nextLabel = if (preferredSide < 0) "left" else "right"
                "TAEKWON! Now strike with $nextLabel side!"
            }
            move.trackingKind == TaekwondoTrackingKind.AXE_KICK && axePrimedSide != 0 -> "Good height — now chop straight down!"
            move.trackingKind == TaekwondoTrackingKind.PUNCH_KICK_COMBO && comboStage == 1 -> "Punch landed — now drive your Side Kick!"
            chamberReady -> "Great chamber — SNAP the kick now!"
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
