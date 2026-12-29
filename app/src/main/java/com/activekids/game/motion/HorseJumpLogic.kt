package com.activekids.game.motion

import com.activekids.i18n.tr
import com.activekids.settings.GameDifficulty
import kotlin.math.abs

internal enum class HorseJumpGrade(
    private val enLabel: String,
    private val faLabel: String,
    val points: Int,
    val color: Int,
) {
    PERFECT("PERFECT!", "عالی!", 3, 0xFFFACC15.toInt()),
    GREAT("GREAT!", "آفرین!", 2, 0xFF4ADE80.toInt()),
    GOOD("NICE JUMP!", "پرش خوب!", 1, 0xFF38BDF8.toInt());

    val label: String get() = tr(enLabel, faLabel)
}

internal enum class HorseFenceStatus { UPCOMING, CLEARED, PERFECT, MISSED }

internal enum class HorseJumpEventType {
    CLEARED,
    MISSED,
    HEART_RECOVERED,
    STREAK_MILESTONE,
}

internal data class HorseFence(
    val number: Int,
    private val enLabel: String,
    val takeoffMs: Long,
    val isWater: Boolean = false,
    val isCombo: Boolean = false,
    private val faLabel: String = enLabel,
) {
    val label: String get() = tr(enLabel, faLabel)
}

internal data class HorseJumpEvent(
    val type: HorseJumpEventType,
    val fence: HorseFence? = null,
    val grade: HorseJumpGrade? = null,
    val points: Int = 0,
    val streak: Int = 0,
    /** Signed difference in playing time. Negative means the rider left the ground early. */
    val timingErrorMs: Long = 0L,
)

internal data class HorseCueState(
    val fence: HorseFence,
    val msUntilTakeoff: Long,
    val inJumpWindow: Boolean,
    val inPerfectWindow: Boolean,
    val cursor: Float,
    val openAt: Float,
    val perfectStart: Float,
    val perfectEnd: Float,
)

internal object HorseJumpCourse {
    const val DURATION_MS = 318_000L
    const val DURATION_SECONDS = 318
    /** 1.25× turns the 24 fps helmet-camera footage into a brisk, smooth 30 fps gallop. */
    const val PLAYBACK_SPEED = 1.25f
    const val PLAY_DURATION_MS = 254_400L
    const val PLAY_DURATION_SECONDS = 255
    const val VIDEO_ASSET = "horse_jump/course_meadow.mp4"

    /** Takeoff timestamps (ms relative to the 8.5s trimmed start of course_meadow.mp4). */
    val FENCES: List<HorseFence> = listOf(
        HorseFence(1, "Lakeside Log", 12_500L, faLabel = "کنده کنار دریاچه"),
        HorseFence(2, "Flower Box", 25_900L, faLabel = "جعبه گل"),
        HorseFence(3, "Timber Oxer", 45_900L, faLabel = "مانع چوبی دوتایی"),
        HorseFence(4, "Meadow Rail", 56_200L, faLabel = "نرده چمنزار"),
        HorseFence(5, "Tall Brush Hedge", 60_100L, faLabel = "پرچین بلند"),
        HorseFence(6, "Hilltop Hedge", 72_100L, faLabel = "پرچین بالای تپه"),
        HorseFence(7, "Roll-Top Fence", 97_800L, faLabel = "مانع هلالی"),
        HorseFence(8, "Double Fence A", 113_400L, isCombo = true, faLabel = "مانع دوتایی الف"),
        HorseFence(9, "Double Brush B", 117_100L, isCombo = true, faLabel = "پرچین دوتایی ب"),
        HorseFence(10, "Red-White Wall", 146_600L, faLabel = "دیوار قرمز و سفید"),
        HorseFence(11, "Woodland Log A", 172_600L, isCombo = true, faLabel = "کنده جنگلی الف"),
        HorseFence(12, "Ditch Log B", 174_800L, isCombo = true, faLabel = "کنده گودال ب"),
        HorseFence(13, "Crest Brush C", 181_200L, isCombo = true, faLabel = "پرچین قله ج"),
        HorseFence(14, "Forest Gate A", 221_000L, isCombo = true, faLabel = "دروازه جنگل الف"),
        HorseFence(15, "Forest Rail B", 222_800L, isCombo = true, faLabel = "نرده جنگل ب"),
        HorseFence(16, "Narrow Timber Box", 227_500L, faLabel = "جعبه چوبی باریک"),
        HorseFence(17, "Red Meadow Fence", 243_100L, faLabel = "مانع قرمز چمنزار"),
        HorseFence(18, "Water Cabin A", 259_600L, isCombo = true, faLabel = "کلبه آب الف"),
        HorseFence(19, "WATER SPLASH!", 261_800L, isWater = true, isCombo = true, faLabel = "پرش توی آب!"),
        HorseFence(20, "Water Exit House", 269_500L, faLabel = "کلبه خروجی آب"),
        HorseFence(21, "Hill Brush Box", 281_100L, faLabel = "جعبه پرچین تپه"),
        HorseFence(22, "Red Bank A", 291_100L, isCombo = true, faLabel = "پشته قرمز الف"),
        HorseFence(23, "Bank Rail B", 293_000L, isCombo = true, faLabel = "نرده پشته ب"),
        HorseFence(24, "Grand Finish Table!", 312_900L, faLabel = "مانع بزرگ پایان!"),
    )

    fun fencesWithin(durationMs: Long): List<HorseFence> =
        FENCES.filter { it.takeoffMs + 900L <= durationMs }

    fun forRide(playMs: Long) = fencesWithin((playMs * PLAYBACK_SPEED).toLong().coerceAtMost(DURATION_MS))
}

internal class HorseJumpLogic(
    private val jumpFraction: Float,
    private val jumpMs: Long = 620L,
    difficulty: GameDifficulty = GameDifficulty.MEDIUM,
    val fences: List<HorseFence> = HorseJumpCourse.FENCES,
    private val footLiftFraction: Float = 0.10f,
    private val footConfirmMs: Long = 300L,
    playbackSpeed: Float = 1f,
    private val motionTuning: BodyMotionTuning = DEFAULT_BODY_MOTION_TUNING,
) {
    private val speed = playbackSpeed.coerceAtLeast(0.25f)
    private var courseRemainder = 0.0
    private data class TimingWindow(
        val perfectMs: Long,
        val greatMs: Long,
        val earlyMs: Long,
        val lateMs: Long,
    )

    private val timing = when (difficulty) {
        GameDifficulty.EASY -> TimingWindow(perfectMs = 380L, greatMs = 750L, earlyMs = 1_000L, lateMs = 900L)
        GameDifficulty.MEDIUM -> TimingWindow(perfectMs = 320L, greatMs = 620L, earlyMs = 850L, lateMs = 750L)
        GameDifficulty.HARD -> TimingWindow(perfectMs = 240L, greatMs = 460L, earlyMs = 650L, lateMs = 550L)
    }

    private var calibrated = false
    private var torsoHeight = 200f
    private var baselineY = 700f
    private var prevHipY = Float.NaN
    private var prevShoulderY = Float.NaN
    private var crouchTroughY = Float.NaN
    private var crouchTroughMs = -10_000L
    private var jumpStartedAtMs = -jumpMs - 1_000L
    private var jumpArmed = true
    private val feet = FootLiftTracker(footLiftFraction, footConfirmMs)
    private val motion = BodyMotion()
    private var lastBodyTakeoffMs = NO_TAKEOFF
    private var feetHintMs = 0L
    private var cleanStreakForHeal = 0

    private val statuses = MutableList(fences.size) { HorseFenceStatus.UPCOMING }
    private val _events = ArrayList<HorseJumpEvent>(4)

    var elapsedMs = 0L
        private set
    /** Position along the source course video timeline (advances at [speed] × real time). */
    var courseTimeMs = 0L
        private set
    var collisions = 0
        private set
    var streak = 0
        private set
    var bestStreak = 0
        private set
    var clearedCount = 0
        private set
    var perfectCount = 0
        private set
    var missedCount = 0
        private set
    var nextFenceIndex = 0
        private set
    var stumbleMs = 0L
        private set
    var liveLiftFraction = 0f
        private set
    var didJumpThisStep = false
        private set

    val fenceStatuses: List<HorseFenceStatus> get() = statuses
    val events: List<HorseJumpEvent> get() = _events
    val jumpProgress: Float get() = ((elapsedMs - jumpStartedAtMs).toFloat() / jumpMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
    val airborne: Boolean get() = jumpProgress < 1f

    /** False while the camera can't see the player's feet; jumps can't be confirmed then. */
    val feetVisible: Boolean get() = feet.feetVisible(elapsedMs)

    /** Counts down after the body rose but the feet stayed planted (e.g. pumping arms), to show a hint. */
    val feetPlantedHintMs: Long get() = feetHintMs

    /** Diagnostics: body takeoffs rejected because the feet didn't lift, and the foot lift measured. */
    var rejectedTakeoffs = 0
        private set
    var lastTakeoffPeakFootLift = 0f
        private set

    fun calibrate(pose: MotionPose) {
        if (!calibrated || elapsedMs == 0L) {
            calibrated = true
            torsoHeight = pose.torsoHeight.coerceAtLeast(1f)
            baselineY = pose.hipCenter.y
            prevHipY = pose.hipCenter.y
            prevShoulderY = pose.shoulderCenter.y
            crouchTroughY = Float.NaN
            crouchTroughMs = -10_000L
            jumpArmed = true
            feet.reset()
            motion.reset()
            lastBodyTakeoffMs = NO_TAKEOFF
        }
    }

    private fun realMsUntil(takeoffMs: Long): Long = ((takeoffMs - courseTimeMs) / speed).toLong()

    fun activeCueFence(leadMs: Long = 2_600L): HorseCueState? {
        if (nextFenceIndex >= fences.size) return null
        val fence = fences[nextFenceIndex]
        val remaining = realMsUntil(fence.takeoffMs)
        if (remaining > leadMs) return null
        val inWindow = remaining in (-timing.lateMs)..timing.earlyMs
        // The cursor keeps moving after the ideal takeoff, right up to the last accepted frame.
        fun position(until: Long) = ((leadMs - until).toFloat() / (leadMs + timing.lateMs)).coerceIn(0f, 1f)
        return HorseCueState(fence, remaining, inWindow, abs(remaining) <= timing.perfectMs,
            position(remaining), position(timing.earlyMs), position(timing.perfectMs), position(-timing.perfectMs))
    }

    fun advance(dtMs: Long, pose: MotionPose): Int {
        _events.clear()
        didJumpThisStep = false
        if (!calibrated) calibrate(pose)
        val clampedDt = dtMs.coerceAtLeast(0L)
        elapsedMs += clampedDt
        val scaledCourse = clampedDt * speed.toDouble() + courseRemainder
        val courseStep = scaledCourse.toLong()
        courseRemainder = scaledCourse - courseStep
        courseTimeMs += courseStep
        if (stumbleMs > 0L) stumbleMs = (stumbleMs - clampedDt).coerceAtLeast(0L)
        if (feetHintMs > 0L) feetHintMs = (feetHintMs - clampedDt).coerceAtLeast(0L)
        if (clampedDt == 0L) return 0

        val torso = torsoHeight.coerceAtLeast(1f)
        val hipY = pose.hipCenter.y
        val shoulderY = pose.shoulderCenter.y
        val dtSec = (clampedDt / 1000f).coerceIn(0.008f, 0.15f)
        val hipUpVel = if (prevHipY.isFinite()) (prevHipY - hipY) / (torso * dtSec) else 0f
        val shoulderUpVel = if (prevShoulderY.isFinite()) (prevShoulderY - shoulderY) / (torso * dtSec) else 0f
        val upVel = maxOf(hipUpVel, shoulderUpVel * 0.92f)
        prevHipY = hipY
        prevShoulderY = shoulderY

        if (hipY > baselineY + torso * 0.05f) {
            if (!crouchTroughY.isFinite() || hipY > crouchTroughY || elapsedMs - crouchTroughMs > 280L) {
                crouchTroughY = hipY
            }
            crouchTroughMs = elapsedMs
        } else if (crouchTroughY.isFinite() && elapsedMs - crouchTroughMs > 280L) {
            crouchTroughY = Float.NaN
        }

        val liftAboveBase = (baselineY - hipY) / torso
        liveLiftFraction = (liftAboveBase / (jumpFraction * 0.68f).coerceAtLeast(0.05f)).coerceIn(0f, 1.35f)
        val springFromCrouch = if (crouchTroughY.isFinite() && elapsedMs - crouchTroughMs <= 280L) {
            (crouchTroughY - hipY) / torso
        } else {
            0f
        }

        val highEnough = liftAboveBase >= jumpFraction * 0.68f
        val fastTakeoff = upVel >= 0.88f && liftAboveBase >= minOf(jumpFraction * 0.30f, 0.07f)
        val crouchSpringTakeoff = upVel >= 1.05f && springFromCrouch >= 0.13f && liftAboveBase >= -0.04f
        val jumpDetected = highEnough || fastTakeoff || crouchSpringTakeoff

        // Hips and shoulders also rise when arms pump, so the feet must leave the floor too.
        // The two signals may arrive a few frames apart, so either may come first within footConfirmMs.
        val wasAirborne = jumpProgress < 1f
        feet.update(
            elapsedMs, clampedDt, pose, torso,
            standingStill = !wasAirborne && !jumpDetected && abs(upVel) < 0.38f && abs(liftAboveBase) < 0.14f,
        )
        motion.update(clampedDt, pose, motionTuning, airborne = wasAirborne)
        if (jumpDetected && jumpArmed && lastBodyTakeoffMs == NO_TAKEOFF) {
            lastBodyTakeoffMs = elapsedMs
            feet.resetPeak()
        }
        val bodyRoseRecently = lastBodyTakeoffMs != NO_TAKEOFF && elapsedMs - lastBodyTakeoffMs <= footConfirmMs
        if (lastBodyTakeoffMs != NO_TAKEOFF && !bodyRoseRecently) {
            // The body rose but the feet never left the floor within the window.
            if (feet.feetVisible(elapsedMs)) feetHintMs = FEET_HINT_MS
            rejectedTakeoffs++
            lastTakeoffPeakFootLift = feet.peakLiftFraction
            lastBodyTakeoffMs = NO_TAKEOFF
        }

        val jProg = jumpProgress
        val canTriggerJump = jProg >= 0.72f
        val feetLeft = bodyRoseRecently && feet.liftedRecently(elapsedMs)
        // A push-off this fast has to leave the floor, so there is no need to wait for the feet. Any higher
        // than this the feet must be up already: pumping arms raise the body estimate and leave them behind.
        val pushOff = motion.takeoff && feetVisible && motion.aboveStanding(pose) <= torso * footLiftFraction
        if ((feetLeft || pushOff) && jumpArmed && canTriggerJump) {
            jumpStartedAtMs = elapsedMs
            jumpArmed = false
            didJumpThisStep = true
            crouchTroughY = Float.NaN
            lastBodyTakeoffMs = NO_TAKEOFF
            lastTakeoffPeakFootLift = feet.peakLiftFraction
            feet.consumeLift()
            feetHintMs = 0L
        } else if ((liftAboveBase < jumpFraction * 0.30f && upVel <= 0.35f) ||
            (jProg >= 0.58f && upVel < -0.20f)
        ) {
            jumpArmed = true
        }

        val airborneNow = jumpProgress < 1f
        if (!airborneNow && !jumpDetected && abs(upVel) < 0.38f && abs(liftAboveBase) < 0.14f) {
            val baseAlpha = (clampedDt / 2400f).coerceIn(0f, 0.04f)
            baselineY += (hipY - baselineY) * baseAlpha
            if (pose.torsoHeight > 20f) {
                val torsoAlpha = (clampedDt / 1800f).coerceIn(0f, 0.06f)
                torsoHeight += (pose.torsoHeight - torsoHeight) * torsoAlpha
            }
        }

        while (nextFenceIndex < fences.size && realMsUntil(fences[nextFenceIndex].takeoffMs) < -timing.lateMs) {
            val missed = fences[nextFenceIndex]
            statuses[nextFenceIndex] = HorseFenceStatus.MISSED
            missedCount++
            collisions++
            streak = 0
            cleanStreakForHeal = 0
            stumbleMs = 450L
            _events += HorseJumpEvent(HorseJumpEventType.MISSED, fence = missed)
            nextFenceIndex++
        }

        var stepPoints = 0
        if (nextFenceIndex < fences.size) {
            val fence = fences[nextFenceIndex]
            val remaining = realMsUntil(fence.takeoffMs)
            if (didJumpThisStep && remaining in (-timing.lateMs)..timing.earlyMs) {
                val absDelta = abs(remaining)
                val grade = when {
                    absDelta <= timing.perfectMs -> HorseJumpGrade.PERFECT
                    absDelta <= timing.greatMs -> HorseJumpGrade.GREAT
                    else -> HorseJumpGrade.GOOD
                }
                streak++
                bestStreak = maxOf(bestStreak, streak)
                val pts = grade.points + if (streak >= 3) 1 else 0
                clearedCount++
                if (grade == HorseJumpGrade.PERFECT) perfectCount++
                statuses[nextFenceIndex] = if (grade == HorseJumpGrade.PERFECT) {
                    HorseFenceStatus.PERFECT
                } else {
                    HorseFenceStatus.CLEARED
                }
                nextFenceIndex++
                stepPoints += pts
                _events += HorseJumpEvent(
                    type = HorseJumpEventType.CLEARED,
                    fence = fence,
                    grade = grade,
                    points = pts,
                    streak = streak,
                    timingErrorMs = -remaining,
                )
                if (streak in MILESTONE_STREAKS) {
                    _events += HorseJumpEvent(HorseJumpEventType.STREAK_MILESTONE, streak = streak)
                }
                cleanStreakForHeal++
                if (cleanStreakForHeal >= HEAL_STREAK_FENCES && collisions > 0) {
                    collisions--
                    cleanStreakForHeal = 0
                    _events += HorseJumpEvent(HorseJumpEventType.HEART_RECOVERED)
                }
            }
        }
        return stepPoints
    }

    private companion object {
        const val NO_TAKEOFF = Long.MIN_VALUE
        const val FEET_HINT_MS = 1_500L
        const val HEAL_STREAK_FENCES = 4
        val MILESTONE_STREAKS = setOf(3, 5, 10, 15, 20)
    }
}
