package com.activekids.game.motion

import com.activekids.i18n.tr
import com.activekids.settings.GameDifficulty
import kotlin.math.abs

internal enum class CoasterAction(
    private val enHeadline: String,
    private val faHeadline: String,
    val icon: String,
    val color: Int,
    val arrow: String,
    private val enPrompt: String,
    private val faPrompt: String,
    private val enShortLabel: String,
    private val faShortLabel: String,
) {
    HANDS_UP("HANDS UP!", "دست‌ها بالا!", "🙌", 0xFFFACC15.toInt(), "↑", "Hands up", "دست‌ها بالا", "Hands up", "دست بالا"),
    LEAN_LEFT("LEAN LEFT!", "خم به چپ!", "⬅", 0xFF38BDF8.toInt(), "←", "Lean left", "خم به چپ", "Left", "چپ"),
    LEAN_RIGHT("LEAN RIGHT!", "خم به راست!", "➡", 0xFFFB923C.toInt(), "→", "Lean right", "خم به راست", "Right", "راست"),
    DUCK("DUCK LOW!", "خم شو!", "⬇", 0xFFF472B6.toInt(), "↓", "Duck low", "خم شو", "Duck", "خم شو");

    val headline: String get() = tr(enHeadline, faHeadline)
    val prompt: String get() = tr(enPrompt, faPrompt)
    val shortLabel: String get() = tr(enShortLabel, faShortLabel)
}

internal enum class CoasterEventType {
    CLEARED,
    DOUBLE_THRILL,
    MISSED,
    HEART_RECOVERED,
    STREAK_MILESTONE,
}

internal data class CoasterCue(
    val number: Int,
    val action: CoasterAction,
    val targetMs: Long,
)

internal data class CoasterCueState(
    val cue: CoasterCue,
    val msUntilTarget: Long,
    val inActionWindow: Boolean,
    val progress: Float,
    val opensAt: Float,
)

internal data class CoasterEvent(
    val type: CoasterEventType,
    val slot: Int = 0,
    val action: CoasterAction? = null,
    val points: Int = 0,
    val streak: Int = 0,
)

/** Choreography in playback time, aligned to the bends, overhead rails and crests
 * of the 59-second course. The next lap starts at exactly 47.2 seconds. */
internal object CoasterCourse {
    const val PLAYBACK_SPEED = 1.25f
    private const val LAP_MS = 47_200L
    private val beats = listOf(
        3_600L to CoasterAction.HANDS_UP,
        8_400L to CoasterAction.LEAN_LEFT,
        12_700L to CoasterAction.DUCK,
        17_300L to CoasterAction.HANDS_UP,
        22_600L to CoasterAction.LEAN_LEFT,
        27_900L to CoasterAction.LEAN_RIGHT,
        31_300L to CoasterAction.LEAN_LEFT,
        35_300L to CoasterAction.LEAN_RIGHT,
        38_500L to CoasterAction.DUCK,
        41_600L to CoasterAction.LEAN_LEFT,
        45_000L to CoasterAction.HANDS_UP,
    )

    fun cue(number: Int, mirrored: Boolean = false): CoasterCue {
        val index = number - 1
        val (at, action) = beats[index % beats.size]
        val bend = if (!mirrored) action else when (action) {
            CoasterAction.LEAN_LEFT -> CoasterAction.LEAN_RIGHT
            CoasterAction.LEAN_RIGHT -> CoasterAction.LEAN_LEFT
            else -> action
        }
        return CoasterCue(number, bend, at + index / beats.size * LAP_MS)
    }

    fun count(durationMs: Long) = durationMs / LAP_MS * beats.size + beats.count { it.first <= durationMs % LAP_MS }
}

/**
 * Pure game logic for Coaster Rush (1–2 Players): throw hands up on drops, lean left/right on
 * banked turns, and duck under low beams synced across the looping POV roller coaster ride.
 */
internal class CoasterRushLogic(
    private val playerCount: Int = 1,
    difficulty: GameDifficulty = GameDifficulty.MEDIUM,
    private val motionTuning: BodyMotionTuning = DEFAULT_BODY_MOTION_TUNING,
    private val switchback: Boolean = false,
) {
    private val earlyMs: Long = when (difficulty) {
        GameDifficulty.EASY -> 1_300L
        GameDifficulty.MEDIUM -> 1_050L
        GameDifficulty.HARD -> 800L
    }
    private val lateMs: Long = when (difficulty) {
        GameDifficulty.EASY -> 1_100L
        GameDifficulty.MEDIUM -> 850L
        GameDifficulty.HARD -> 650L
    }

    private val bodies = Array(2) { BodyMotion() }
    private val clearedCueInSlot = IntArray(2)
    private val _events = mutableListOf<CoasterEvent>()

    private var currentCue = CoasterCourse.cue(1, switchback)
    private var anyClearedCurrentCue = false
    private var cleanForHeal = 0

    var elapsedMs = 0L
        private set
    var cameraTilt = 0f
        private set
    var thrillZoom = 0f
        private set
    var collisions = 0
        private set
    var streak = 0
        private set
    var bestStreak = 0
        private set
    var cuesCleared = 0
        private set
    var doubleThrills = 0
        private set
    var perfectCues = 0
        private set
    var missFlashMs = 0L
        private set
    var thrillFlashMs = 0L
        private set

    val speedMph: Int
        get() = (44 + (thrillZoom * 380f).toInt() +
            (if (streak >= 3) 14 else 0) +
            (if (activeCue()?.inActionWindow == true) 10 else 0)).coerceIn(38, 92)

    val gForceTenths: Int
        get() = (12 + (abs(cameraTilt) * 2.8f).toInt() +
            (thrillZoom * 180f).toInt() +
            (if (streak >= 3) 4 else 0)).coerceIn(10, 42)

    val events: List<CoasterEvent> get() = _events

    fun isSlotClearedForCurrentCue(slot: Int): Boolean =
        slot in 0 until playerCount.coerceIn(1, 2) && clearedCueInSlot[slot] == currentCue.number

    fun activeCue(leadMs: Long = 2_400L): CoasterCueState? {
        val remaining = currentCue.targetMs - elapsedMs
        if (remaining > leadMs) return null
        val inWindow = elapsedMs in (currentCue.targetMs - earlyMs)..(currentCue.targetMs + lateMs)
        val duration = (leadMs + lateMs).toFloat()
        return CoasterCueState(currentCue, remaining, inWindow, (leadMs - remaining) / duration,
            ((leadMs - earlyMs) / duration).coerceAtLeast(0f))
    }

    fun calibrate(slot: Int, pose: MotionPose) {
        if (slot !in 0 until playerCount.coerceIn(1, 2)) return
        if (!bodies[slot].anchored) bodies[slot].update(0, pose, motionTuning, airborne = false)
    }

    fun advance(dtMs: Long, poses: Map<Int, MotionPose>): IntArray {
        _events.clear()
        val gained = IntArray(playerCount.coerceIn(1, 2))
        val clampedDt = dtMs.coerceAtLeast(0L)
        elapsedMs += clampedDt
        if (missFlashMs > 0L) missFlashMs = (missFlashMs - clampedDt).coerceAtLeast(0L)
        if (thrillFlashMs > 0L) thrillFlashMs = (thrillFlashMs - clampedDt).coerceAtLeast(0L)
        if (clampedDt == 0L) return gained

        val dtSec = (clampedDt / 1000f).coerceIn(0.008f, 0.15f)
        val count = playerCount.coerceIn(1, 2)

        for (i in 0 until count) {
            val pose = poses[i]
            if (pose == null) bodies[i].clearMotion()
            else bodies[i].update(clampedDt, pose, motionTuning, airborne = false)
        }

        // Subtle live coaster banking and hands-up drop zoom feedback
        val primaryPose = poses[0] ?: poses.values.firstOrNull()
        val targetTilt = when {
            activeCue()?.cue?.action == CoasterAction.LEAN_LEFT && activeCue()?.inActionWindow == true -> -5.5f
            activeCue()?.cue?.action == CoasterAction.LEAN_RIGHT && activeCue()?.inActionWindow == true -> 5.5f
            primaryPose != null -> (primaryPose.lean * 12f).coerceIn(-5.5f, 5.5f)
            else -> 0f
        }
        cameraTilt += (targetTilt - cameraTilt) * minOf(1f, dtSec * 4.5f)
        val handsUpNow = primaryPose?.let { matchesAction(0, it, CoasterAction.HANDS_UP) } == true
        val targetZoom = if (handsUpNow) 0.055f else 0f
        thrillZoom += (targetZoom - thrillZoom) * minOf(1f, dtSec * 5f)

        // Check miss boundary
        while (elapsedMs > currentCue.targetMs + lateMs) {
            if (!anyClearedCurrentCue) {
                collisions++
                streak = 0
                cleanForHeal = 0
                missFlashMs = 420L
                _events += CoasterEvent(CoasterEventType.MISSED, action = currentCue.action)
            }
            advanceToNextCue()
        }

        // Check each active player during active action window
        val windowStart = currentCue.targetMs - earlyMs
        val windowEnd = currentCue.targetMs + lateMs
        if (elapsedMs in windowStart..windowEnd) {
            val teamAlreadyScored = anyClearedCurrentCue
            val teamStreak = if (teamAlreadyScored) streak else streak + 1
            var newClearsThisCue = 0
            for (slot in 0 until count) {
                if (clearedCueInSlot[slot] == currentCue.number) continue
                val pose = poses[slot] ?: continue
                val turn = currentCue.action == CoasterAction.LEAN_LEFT || currentCue.action == CoasterAction.LEAN_RIGHT
                val raised = pose.handPoints().any { it.y < pose.shoulderCenter.y }
                if (matchesAction(slot, pose, currentCue.action) && (!switchback || !turn || raised)) {
                    clearedCueInSlot[slot] = currentCue.number
                    anyClearedCurrentCue = true
                    newClearsThisCue++
                    val absDelta = abs(elapsedMs - currentCue.targetMs)
                    val isPerfect = absDelta <= earlyMs * 0.45f
                    if (isPerfect) perfectCues++
                    thrillFlashMs = maxOf(thrillFlashMs, 380L)
                    val base = if (isPerfect) 3 else 2
                    val pts = base + if (teamStreak > 3) 1 else 0
                    gained[slot] += pts
                    _events += CoasterEvent(
                        type = CoasterEventType.CLEARED,
                        slot = slot,
                        action = currentCue.action,
                        points = pts,
                        streak = teamStreak,
                    )
                }
            }
            if (!teamAlreadyScored && newClearsThisCue > 0) {
                streak++
                bestStreak = maxOf(bestStreak, streak)
                cuesCleared++
                if (streak in MILESTONE_STREAKS) {
                    _events += CoasterEvent(CoasterEventType.STREAK_MILESTONE, streak = streak)
                }
                cleanForHeal++
                if (cleanForHeal >= HEAL_STREAK && collisions > 0) {
                    collisions--
                    cleanForHeal = 0
                    _events += CoasterEvent(CoasterEventType.HEART_RECOVERED)
                }
            }
            if (count >= 2 && newClearsThisCue > 0 && 0 in poses && 1 in poses &&
                clearedCueInSlot[0] == currentCue.number && clearedCueInSlot[1] == currentCue.number
            ) {
                doubleThrills++
                thrillFlashMs = maxOf(thrillFlashMs, 420L)
                gained[0] += 2
                gained[1] += 2
                _events += CoasterEvent(CoasterEventType.DOUBLE_THRILL, action = currentCue.action, points = 2)
            }
        }

        return gained
    }

    private fun advanceToNextCue() {
        currentCue = CoasterCourse.cue(currentCue.number + 1, switchback)
        anyClearedCurrentCue = false
    }

    private fun matchesAction(slot: Int, pose: MotionPose, action: CoasterAction): Boolean {
        val torso = pose.torsoHeight.coerceAtLeast(1f)
        val lh = pose.left.hand
        val rh = pose.right.hand
        return when (action) {
            CoasterAction.HANDS_UP -> {
                val upCount = listOfNotNull(lh, rh).count { hand ->
                    pose.shoulderCenter.y - hand.y >= torso * 0.24f
                }
                upCount >= 2 || (upCount == 1 && (lh == null || rh == null))
            }
            CoasterAction.LEAN_LEFT -> pose.lean <= -0.10f
            CoasterAction.LEAN_RIGHT -> pose.lean >= 0.10f
            CoasterAction.DUCK -> bodies[slot].sitting
        }
    }

    private companion object {
        const val HEAL_STREAK = 4
        val MILESTONE_STREAKS = setOf(3, 6, 10, 15)
    }
}
