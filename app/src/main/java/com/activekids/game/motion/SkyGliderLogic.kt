package com.activekids.game.motion

import com.activekids.settings.GameDifficulty
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin

internal enum class SkyGliderEventType {
    RING_BULLSEYE,
    RING_CLEAR,
    THERMAL_BOOST,
    STORM_HIT,
    HEART_RECOVERED,
    STREAK_MILESTONE,
}

internal data class SkyGliderEvent(
    val type: SkyGliderEventType,
    val points: Int = 0,
    val streak: Int = 0,
)

internal data class SkyFeature(
    val id: Int,
    val isStorm: Boolean,
    val x: Float,
    val y: Float,
    val progress: Float,
    val isGolden: Boolean = false,
)

/**
 * Pure game logic for Sky Glider: spread arms like glider wings, tilt left/right to bank across
 * the fjord, raise/flap arms to climb into high sky rings, and weave around storm clouds.
 */
internal class SkyGliderLogic(
    private val difficulty: GameDifficulty = GameDifficulty.MEDIUM,
) {
    private val travelMs: Float = when (difficulty) {
        GameDifficulty.EASY -> 3_900f
        GameDifficulty.MEDIUM -> 3_200f
        GameDifficulty.HARD -> 2_500f
    }
    private val spawnIntervalMs: Long = when (difficulty) {
        GameDifficulty.EASY -> 2_250L
        GameDifficulty.MEDIUM -> 1_850L
        GameDifficulty.HARD -> 1_450L
    }
    private val ringRadius: Float = when (difficulty) {
        GameDifficulty.EASY -> 0.44f
        GameDifficulty.MEDIUM -> 0.36f
        GameDifficulty.HARD -> 0.28f
    }
    private val stormRadius: Float = when (difficulty) {
        GameDifficulty.EASY -> 0.22f
        GameDifficulty.MEDIUM -> 0.26f
        GameDifficulty.HARD -> 0.30f
    }

    private val _features = mutableListOf<SkyFeature>()
    private val _events = mutableListOf<SkyGliderEvent>()
    private var nextId = 1
    private var spawnTimerMs = 700L
    private var lastAvgWristY = Float.NaN
    private var cleanForHeal = 0
    private var calibrated = false

    var elapsedMs = 0L
        private set
    var gliderX = 0f
        private set
    var gliderY = 0f
        private set
    var bankInput = 0f
        private set
    var wingsSpread = true
        private set
    var flapBoostMs = 0L
        private set
    var didFlapThisStep = false
        private set
    var stormFlashMs = 0L
        private set
    var collisions = 0
        private set
    var streak = 0
        private set
    var bestStreak = 0
        private set
    var ringsCleared = 0
        private set
    var thermalsCleared = 0
        private set

    val airspeedKmh: Int
        get() = (68 + (gliderY * 18f).toInt() +
            (if (flapBoostMs > 0L) 28 else 0) +
            (if (streak >= 4) 14 else 0)).coerceIn(48, 132)

    val altitudeM: Int
        get() = (420f - gliderY * 185f).toInt().coerceIn(180, 680)

    val features: List<SkyFeature> get() = _features
    val events: List<SkyGliderEvent> get() = _events

    fun nextRing(): SkyFeature? = _features.filter { !it.isStorm }.maxByOrNull { it.progress }

    fun calibrate(pose: MotionPose) {
        if (!calibrated) {
            calibrated = true
            val lh = pose.left.hand
            val rh = pose.right.hand
            if (lh != null && rh != null) {
                lastAvgWristY = (lh.y + rh.y) * 0.5f
            }
        }
    }

    fun advance(dtMs: Long, pose: MotionPose): Int {
        _events.clear()
        didFlapThisStep = false
        val clampedDt = dtMs.coerceAtLeast(0L)
        if (!calibrated) calibrate(pose)
        elapsedMs += clampedDt
        if (flapBoostMs > 0L) flapBoostMs = (flapBoostMs - clampedDt).coerceAtLeast(0L)
        if (stormFlashMs > 0L) stormFlashMs = (stormFlashMs - clampedDt).coerceAtLeast(0L)
        if (clampedDt == 0L) return 0

        val dtSec = (clampedDt / 1000f).coerceIn(0.008f, 0.15f)
        val torso = pose.torsoHeight.coerceAtLeast(1f)
        val lh = pose.left.hand
        val rh = pose.right.hand

        val rawBank = if (lh != null && rh != null) {
            val wingSpreadPx = abs(rh.x - lh.x) / torso
            wingsSpread = wingSpreadPx >= 0.75f
            val wingTilt = ((rh.y - lh.y) / torso).coerceIn(-0.9f, 0.9f)
            (wingTilt * 1.15f + pose.lean * 0.65f).coerceIn(-1f, 1f)
        } else {
            wingsSpread = false
            (pose.lean * 1.85f).coerceIn(-1f, 1f)
        }
        val gatedBank = if (abs(rawBank) < 0.06f) 0f else rawBank
        bankInput += (gatedBank - bankInput) * minOf(1f, dtSec * 8f)
        gliderX = (gliderX + bankInput * STEER_SPEED * dtSec).coerceIn(-0.92f, 0.92f)

        val targetY = if (lh != null && rh != null) {
            val avgWristY = (lh.y + rh.y) * 0.5f
            val liftNorm = (pose.shoulderCenter.y - avgWristY) / torso
            if (lastAvgWristY.isFinite()) {
                val downSpeed = (avgWristY - lastAvgWristY) / (torso * dtSec)
                if (downSpeed > 1.25f && flapBoostMs <= 120L) {
                    flapBoostMs = 650L
                    didFlapThisStep = true
                }
            }
            lastAvgWristY = avgWristY
            (-liftNorm * 1.45f).coerceIn(-0.85f, 0.78f)
        } else {
            0f
        }
        gliderY += (targetY - gliderY) * minOf(1f, dtSec * 4.8f)

        spawnTimerMs += clampedDt
        if (spawnTimerMs >= spawnIntervalMs) {
            spawnTimerMs -= spawnIntervalMs
            spawnPattern()
        }

        var stepPoints = 0
        val speedScale = if (flapBoostMs > 0L) 1.22f else 1f
        val dProg = (clampedDt / travelMs) * speedScale
        val remaining = mutableListOf<SkyFeature>()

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

    private fun spawnPattern() {
        val index = nextId++
        val phase = index * 0.95
        val rx = (sin(phase) * 0.72f).toFloat().coerceIn(-0.76f, 0.76f)
        val ry = (sin(phase * 1.37 + 0.6) * 0.55f).toFloat().coerceIn(-0.62f, 0.52f)
        val golden = index % 4 == 0
        _features += SkyFeature(id = index, isStorm = false, x = rx, y = ry, progress = 0f, isGolden = golden)

        // Spawn an offset storm cloud on every 3rd wave so kids dodge laterally or vertically.
        if (index >= 3 && index % 3 == 0) {
            val sx = if (rx >= 0f) (rx - 0.85f).coerceAtLeast(-0.78f) else (rx + 0.85f).coerceAtMost(0.78f)
            val sy = (-ry * 0.55f).coerceIn(-0.52f, 0.45f)
            _features += SkyFeature(id = index * 100 + 1, isStorm = true, x = sx, y = sy, progress = 0.04f)
        }
    }

    private fun resolveFeature(item: SkyFeature): Int {
        val dist = hypot(gliderX - item.x, gliderY - item.y)
        if (item.isStorm) {
            if (dist <= stormRadius) {
                collisions++
                streak = 0
                cleanForHeal = 0
                stormFlashMs = 450L
                _events += SkyGliderEvent(SkyGliderEventType.STORM_HIT)
            }
            return 0
        }
        if (dist <= ringRadius) {
            streak++
            bestStreak = maxOf(bestStreak, streak)
            ringsCleared++
            val bullseye = dist <= ringRadius * 0.52f
            val base = if (bullseye) 3 else 2
            val bonus = if (streak >= 4) 1 else 0
            val pts = base + bonus
            _events += SkyGliderEvent(
                type = if (bullseye) SkyGliderEventType.RING_BULLSEYE else SkyGliderEventType.RING_CLEAR,
                points = pts,
                streak = streak,
            )
            var totalPts = pts
            if (item.isGolden) {
                thermalsCleared++
                flapBoostMs = maxOf(flapBoostMs, 800L)
                _events += SkyGliderEvent(SkyGliderEventType.THERMAL_BOOST, points = 1, streak = streak)
                totalPts += 1
            }
            if (streak in MILESTONE_STREAKS) {
                _events += SkyGliderEvent(SkyGliderEventType.STREAK_MILESTONE, streak = streak)
            }
            cleanForHeal++
            if (cleanForHeal >= HEAL_STREAK && collisions > 0) {
                collisions--
                cleanForHeal = 0
                _events += SkyGliderEvent(SkyGliderEventType.HEART_RECOVERED)
            }
            return totalPts
        }
        streak = 0
        cleanForHeal = 0
        return 0
    }

    private companion object {
        const val STEER_SPEED = 1.15f
        const val HEAL_STREAK = 5
        val MILESTONE_STREAKS = setOf(5, 10, 15, 20)
    }
}
