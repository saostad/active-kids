package com.activekids.game.motion

import com.activekids.settings.GameDifficulty
import kotlin.math.abs
import kotlin.math.sin

internal enum class KayakFeatureKind {
    SLALOM_GATE,
    RAPIDS_RING,
    RIVER_BOULDER,
}

internal enum class KayakEventType {
    STROKE_LEFT,
    STROKE_RIGHT,
    SYNC_PADDLE,
    GATE_CLEARED,
    RING_CLEARED,
    BOULDER_HIT,
    HEART_RECOVERED,
    STREAK_MILESTONE,
}

internal data class KayakFeature(
    val id: Int,
    val kind: KayakFeatureKind,
    val x: Float,
    val progress: Float,
)

internal data class KayakEvent(
    val type: KayakEventType,
    val points: Int = 0,
    val streak: Int = 0,
)

/**
 * Pure game logic for River Kayak (1–2 Players Co-op): dip left or right arms like paddles to
 * turn through whitewater slalom gates, grab rapids rings, dodge river boulders, and paddle in
 * sync with a teammate for a Co-op Sync Surge!
 */
internal class RiverKayakLogic(
    private val playerCount: Int = 1,
    difficulty: GameDifficulty = GameDifficulty.MEDIUM,
) {
    private val travelMs: Float = when (difficulty) {
        GameDifficulty.EASY -> 3_900f
        GameDifficulty.MEDIUM -> 3_200f
        GameDifficulty.HARD -> 2_550f
    }
    private val spawnIntervalMs: Long = when (difficulty) {
        GameDifficulty.EASY -> 2_250L
        GameDifficulty.MEDIUM -> 1_850L
        GameDifficulty.HARD -> 1_500L
    }
    private val gateTolerance: Float = when (difficulty) {
        GameDifficulty.EASY -> 0.48f
        GameDifficulty.MEDIUM -> 0.38f
        GameDifficulty.HARD -> 0.29f
    }
    private val boulderHitRadius: Float = when (difficulty) {
        GameDifficulty.EASY -> 0.22f
        GameDifficulty.MEDIUM -> 0.28f
        GameDifficulty.HARD -> 0.34f
    }

    private val _features = mutableListOf<KayakFeature>()
    private val _events = mutableListOf<KayakEvent>()
    private val prevLeftWristY = FloatArray(2) { Float.NaN }
    private val prevRightWristY = FloatArray(2) { Float.NaN }
    private val leftCooldownMs = LongArray(2)
    private val rightCooldownMs = LongArray(2)
    private val lastStrokeAtMs = LongArray(2) { -10_000L }

    private var nextId = 1
    private var spawnTimerMs = 600L
    private var syncCooldownMs = 0L
    private var cleanForHeal = 0

    var elapsedMs = 0L
        private set
    var boatX = 0f
        private set
    var boatRoll = 0f
        private set
    var leftPaddleAnim = 0f
        private set
    var rightPaddleAnim = 0f
        private set
    var surgeMs = 0L
        private set
    var rockFlashMs = 0L
        private set
    var collisions = 0
        private set
    var streak = 0
        private set
    var bestStreak = 0
        private set
    var gatesCleared = 0
        private set
    var ringsCleared = 0
        private set
    var totalStrokes = 0
        private set
    var syncSurges = 0
        private set

    val knotsSpeed: Int
        get() = (8 + (if (surgeMs > 0L) 7 else 0) +
            (if (streak >= 4) 4 else 0) +
            ((leftPaddleAnim + rightPaddleAnim) * 2.5f).toInt()).coerceIn(6, 24)

    val distanceM: Int
        get() = (elapsedMs / 1000f * 9f).toInt()

    val features: List<KayakFeature> get() = _features
    val events: List<KayakEvent> get() = _events

    fun nextFeature(): KayakFeature? = _features.filter { it.kind != KayakFeatureKind.RIVER_BOULDER }.maxByOrNull { it.progress }
        ?: _features.maxByOrNull { it.progress }

    fun advance(dtMs: Long, poses: Map<Int, MotionPose>): Int {
        _events.clear()
        val clampedDt = dtMs.coerceAtLeast(0L)
        elapsedMs += clampedDt
        if (surgeMs > 0L) surgeMs = (surgeMs - clampedDt).coerceAtLeast(0L)
        if (rockFlashMs > 0L) rockFlashMs = (rockFlashMs - clampedDt).coerceAtLeast(0L)
        if (syncCooldownMs > 0L) syncCooldownMs = (syncCooldownMs - clampedDt).coerceAtLeast(0L)
        if (clampedDt == 0L) return 0

        val dtSec = (clampedDt / 1000f).coerceIn(0.008f, 0.15f)
        leftPaddleAnim = (leftPaddleAnim - dtSec * 3.4f).coerceAtLeast(0f)
        rightPaddleAnim = (rightPaddleAnim - dtSec * 3.4f).coerceAtLeast(0f)

        var stepPoints = 0
        var impulseX = 0f
        var leanSum = 0f
        var activeHumans = 0

        for (slot in 0 until playerCount.coerceIn(1, 2)) {
            if (leftCooldownMs[slot] > 0L) leftCooldownMs[slot] = (leftCooldownMs[slot] - clampedDt).coerceAtLeast(0L)
            if (rightCooldownMs[slot] > 0L) rightCooldownMs[slot] = (rightCooldownMs[slot] - clampedDt).coerceAtLeast(0L)
            val pose = poses[slot] ?: continue
            activeHumans++
            val torso = pose.torsoHeight.coerceAtLeast(1f)
            leanSum += pose.lean

            var strokedSlot = false
            pose.left.hand?.let { lh ->
                val prev = prevLeftWristY[slot]
                if (prev.isFinite() && leftCooldownMs[slot] == 0L) {
                    val downVel = (lh.y - prev) / (torso * dtSec)
                    if (downVel >= 0.78f) {
                        leftCooldownMs[slot] = 280L
                        leftPaddleAnim = 1f
                        impulseX += STROKE_STEER_IMPULSE
                        strokedSlot = true
                        totalStrokes++
                        _events += KayakEvent(KayakEventType.STROKE_LEFT)
                    }
                }
                prevLeftWristY[slot] = lh.y
            }
            pose.right.hand?.let { rh ->
                val prev = prevRightWristY[slot]
                if (prev.isFinite() && rightCooldownMs[slot] == 0L) {
                    val downVel = (rh.y - prev) / (torso * dtSec)
                    if (downVel >= 0.78f) {
                        rightCooldownMs[slot] = 280L
                        rightPaddleAnim = 1f
                        impulseX -= STROKE_STEER_IMPULSE
                        strokedSlot = true
                        totalStrokes++
                        _events += KayakEvent(KayakEventType.STROKE_RIGHT)
                    }
                }
                prevRightWristY[slot] = rh.y
            }

            if (strokedSlot) {
                lastStrokeAtMs[slot] = elapsedMs
            }
        }

        if (playerCount >= 2 && syncCooldownMs == 0L && poses.size >= 2) {
            val delta = abs(lastStrokeAtMs[0] - lastStrokeAtMs[1])
            if (lastStrokeAtMs[0] >= 0L && lastStrokeAtMs[1] >= 0L && delta <= 750L &&
                elapsedMs - maxOf(lastStrokeAtMs[0], lastStrokeAtMs[1]) <= clampedDt + 20L
            ) {
                syncCooldownMs = 1_800L
                surgeMs = 1_200L
                syncSurges++
                stepPoints += 2
                _events += KayakEvent(KayakEventType.SYNC_PADDLE, points = 2)
            }
        }

        val leanAvg = if (activeHumans > 0) (leanSum / activeHumans).coerceIn(-0.45f, 0.45f) else 0f
        boatX = (boatX + impulseX + leanAvg * 1.15f * dtSec - boatX * 0.12f * dtSec).coerceIn(-0.92f, 0.92f)
        val targetRoll = (impulseX * 2.5f + leanAvg * 1.4f).coerceIn(-1f, 1f)
        boatRoll += (targetRoll - boatRoll) * minOf(1f, dtSec * 7f)

        spawnTimerMs += clampedDt
        if (spawnTimerMs >= spawnIntervalMs) {
            spawnTimerMs -= spawnIntervalMs
            spawnNext()
        }

        val surgeScale = if (surgeMs > 0L) 1.20f else 1f
        val dProg = (clampedDt / travelMs) * surgeScale
        val remaining = mutableListOf<KayakFeature>()
        for (item in _features) {
            val updated = item.copy(progress = item.progress + dProg)
            if (updated.progress >= 1f) {
                stepPoints += resolveFeature(updated)
            } else {
                remaining += updated
            }
        }
        _features.clear()
        _features.addAll(remaining)
        return stepPoints
    }

    private fun spawnNext() {
        val index = nextId++
        val x = (sin(index * 1.05) * 0.72f).toFloat().coerceIn(-0.75f, 0.75f)
        val kind = when {
            index % 4 == 0 -> KayakFeatureKind.RAPIDS_RING
            index % 3 == 0 -> KayakFeatureKind.RIVER_BOULDER
            else -> KayakFeatureKind.SLALOM_GATE
        }
        _features += KayakFeature(id = index, kind = kind, x = x, progress = 0f)
    }

    private fun resolveFeature(item: KayakFeature): Int {
        val dist = abs(boatX - item.x)
        if (item.kind == KayakFeatureKind.RIVER_BOULDER) {
            if (dist <= boulderHitRadius) {
                collisions++
                streak = 0
                cleanForHeal = 0
                rockFlashMs = 450L
                _events += KayakEvent(KayakEventType.BOULDER_HIT)
            }
            return 0
        }
        if (dist <= gateTolerance) {
            streak++
            bestStreak = maxOf(bestStreak, streak)
            gatesCleared++
            if (item.kind == KayakFeatureKind.RAPIDS_RING) ringsCleared++
            val base = if (item.kind == KayakFeatureKind.RAPIDS_RING) 3 else 2
            val pts = base + if (streak >= 4) 1 else 0
            _events += KayakEvent(
                type = if (item.kind == KayakFeatureKind.RAPIDS_RING) KayakEventType.RING_CLEARED else KayakEventType.GATE_CLEARED,
                points = pts,
                streak = streak,
            )
            if (streak in MILESTONE_STREAKS) {
                _events += KayakEvent(KayakEventType.STREAK_MILESTONE, streak = streak)
            }
            cleanForHeal++
            if (cleanForHeal >= HEAL_STREAK && collisions > 0) {
                collisions--
                cleanForHeal = 0
                _events += KayakEvent(KayakEventType.HEART_RECOVERED)
            }
            return pts
        }
        streak = 0
        cleanForHeal = 0
        return 0
    }

    private companion object {
        const val STROKE_STEER_IMPULSE = 0.28f
        const val HEAL_STREAK = 5
        val MILESTONE_STREAKS = setOf(4, 8, 12, 16)
    }
}
