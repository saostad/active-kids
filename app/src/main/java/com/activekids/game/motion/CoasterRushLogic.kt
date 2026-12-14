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
)

internal data class CoasterEvent(
    val type: CoasterEventType,
    val slot: Int = 0,
    val action: CoasterAction? = null,
    val points: Int = 0,
    val streak: Int = 0,
)

/**
 * Pure game logic for Coaster Rush (1–2 Players): throw hands up on drops, lean left/right on
 * banked turns, and duck under low beams synced across the looping POV roller coaster ride.
 */
internal class CoasterRushLogic(
    private val playerCount: Int = 1,
    difficulty: GameDifficulty = GameDifficulty.MEDIUM,
) {
    private val cueIntervalMs: Long = when (difficulty) {
        GameDifficulty.EASY -> 4_500L
        GameDifficulty.MEDIUM -> 3_700L
        GameDifficulty.HARD -> 3_000L
    }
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

    private val baselineHipY = FloatArray(2) { Float.NaN }
    private val baselineShoulderY = FloatArray(2) { Float.NaN }
    private val torsoHeights = FloatArray(2) { 200f }
    private val clearedCueInSlot = IntArray(2)
    private val _events = mutableListOf<CoasterEvent>()

    private var currentCueIndex = 1
    private var nextCueAtMs = 3_600L
    private var currentCue: CoasterCue = CoasterCue(1, CoasterAction.HANDS_UP, nextCueAtMs)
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
        return CoasterCueState(currentCue, remaining, inWindow)
    }

    fun calibrate(slot: Int, pose: MotionPose) {
        if (slot !in 0 until playerCount.coerceIn(1, 2)) return
        if (!baselineHipY[slot].isFinite() || elapsedMs == 0L) {
            baselineHipY[slot] = pose.hipCenter.y
            baselineShoulderY[slot] = pose.shoulderCenter.y
            torsoHeights[slot] = pose.torsoHeight.coerceAtLeast(1f)
        }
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
            poses[i]?.let { calibrate(i, it) }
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
        if (elapsedMs > currentCue.targetMs + lateMs) {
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
            var newClearsThisCue = 0
            for (slot in 0 until count) {
                if (clearedCueInSlot[slot] == currentCue.number) continue
                val pose = poses[slot] ?: continue
                if (matchesAction(slot, pose, currentCue.action)) {
                    clearedCueInSlot[slot] = currentCue.number
                    anyClearedCurrentCue = true
                    newClearsThisCue++
                    val absDelta = abs(elapsedMs - currentCue.targetMs)
                    val isPerfect = absDelta <= earlyMs * 0.45f
                    if (isPerfect) perfectCues++
                    thrillFlashMs = maxOf(thrillFlashMs, 380L)
                    val base = if (isPerfect) 3 else 2
                    val pts = base + if (streak >= 3) 1 else 0
                    gained[slot] += pts
                    _events += CoasterEvent(
                        type = CoasterEventType.CLEARED,
                        slot = slot,
                        action = currentCue.action,
                        points = pts,
                        streak = streak + 1,
                    )
                }
            }
            if (newClearsThisCue > 0) {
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
            if (count >= 2 && newClearsThisCue > 0 &&
                clearedCueInSlot[0] == currentCue.number && clearedCueInSlot[1] == currentCue.number
            ) {
                doubleThrills++
                thrillFlashMs = maxOf(thrillFlashMs, 420L)
                gained[0] += 2
                gained[1] += 2
                _events += CoasterEvent(CoasterEventType.DOUBLE_THRILL, action = currentCue.action, points = 2)
            }
        }

        // Smooth baseline adaptation when upright and idle
        for (slot in 0 until count) {
            val pose = poses[slot] ?: continue
            if (!matchesAction(slot, pose, CoasterAction.DUCK)) {
                val alpha = (clampedDt / 3_200f).coerceIn(0f, 0.03f)
                baselineHipY[slot] += (pose.hipCenter.y - baselineHipY[slot]) * alpha
                baselineShoulderY[slot] += (pose.shoulderCenter.y - baselineShoulderY[slot]) * alpha
            }
        }

        return gained
    }

    private fun advanceToNextCue() {
        currentCueIndex++
        nextCueAtMs += cueIntervalMs
        val action = SEQUENCE[(currentCueIndex - 1) % SEQUENCE.size]
        currentCue = CoasterCue(currentCueIndex, action, nextCueAtMs)
        anyClearedCurrentCue = false
    }

    private fun matchesAction(slot: Int, pose: MotionPose, action: CoasterAction): Boolean {
        val torso = torsoHeights[slot].coerceAtLeast(1f)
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
            CoasterAction.DUCK -> {
                val hipDrop = (pose.hipCenter.y - baselineHipY[slot]) / torso
                val shDrop = (pose.shoulderCenter.y - baselineShoulderY[slot]) / torso
                hipDrop >= 0.11f || shDrop >= 0.12f
            }
        }
    }

    private companion object {
        const val HEAL_STREAK = 4
        val MILESTONE_STREAKS = setOf(3, 6, 10, 15)
        val SEQUENCE = listOf(
            CoasterAction.HANDS_UP,
            CoasterAction.LEAN_LEFT,
            CoasterAction.LEAN_RIGHT,
            CoasterAction.DUCK,
            CoasterAction.HANDS_UP,
            CoasterAction.LEAN_RIGHT,
        )
    }
}
