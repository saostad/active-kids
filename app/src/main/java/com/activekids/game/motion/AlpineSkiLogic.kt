package com.activekids.game.motion

import com.activekids.settings.GameDifficulty
import kotlin.math.abs
import kotlin.math.sin

internal enum class SkiFeatureKind {
    SLALOM_GATE,
    TUCK_ZONE,
    SNOW_RAMP,
    ICE_HAZARD,
}

internal enum class SkiEventType {
    GATE_CLEARED,
    GATE_TIGHT,
    TUCK_BOOST,
    BIG_AIR,
    HAZARD_HIT,
    HEART_RECOVERED,
    STREAK_MILESTONE,
}

internal data class SkiFeature(
    val id: Int,
    val kind: SkiFeatureKind,
    val x: Float,
    val progress: Float,
)

internal data class SkiEvent(
    val type: SkiEventType,
    val points: Int = 0,
    val streak: Int = 0,
)

/**
 * Pure game logic for Alpine Ski: lean left/right to carve through slalom gates, crouch into a
 * speed tuck on straightaways, hop over snow jump ramps, and avoid boulders & pine hazards.
 */
internal class AlpineSkiLogic(
    private val jumpFraction: Float = 0.28f,
    private val jumpMs: Long = 620L,
    difficulty: GameDifficulty = GameDifficulty.MEDIUM,
) {
    private val travelMs: Float = when (difficulty) {
        GameDifficulty.EASY -> 3_800f
        GameDifficulty.MEDIUM -> 3_100f
        GameDifficulty.HARD -> 2_450f
    }
    private val spawnIntervalMs: Long = when (difficulty) {
        GameDifficulty.EASY -> 2_200L
        GameDifficulty.MEDIUM -> 1_800L
        GameDifficulty.HARD -> 1_450L
    }
    private val gateTolerance: Float = when (difficulty) {
        GameDifficulty.EASY -> 0.50f
        GameDifficulty.MEDIUM -> 0.40f
        GameDifficulty.HARD -> 0.30f
    }
    private val hazardHitRadius: Float = when (difficulty) {
        GameDifficulty.EASY -> 0.24f
        GameDifficulty.MEDIUM -> 0.30f
        GameDifficulty.HARD -> 0.36f
    }

    private val _features = mutableListOf<SkiFeature>()
    private val _events = mutableListOf<SkiEvent>()
    private var nextId = 1
    private var spawnTimerMs = 650L
    private var calibrated = false
    private var torsoHeight = 200f
    private var baselineX = 960f
    private var baselineHipY = 700f
    private var prevHipY = Float.NaN
    private var jumpStartedAtMs = -jumpMs - 1_000L
    private var jumpArmed = true
    private var cleanForHeal = 0

    var elapsedMs = 0L
        private set
    var skierX = 0f
        private set
    var tucking = false
        private set
    var didJumpThisStep = false
        private set
    var stumbleMs = 0L
        private set
    var collisions = 0
        private set
    var streak = 0
        private set
    var bestStreak = 0
        private set
    var gatesCleared = 0
        private set
    var tricksLanded = 0
        private set
    var tuckBoostMs = 0L
        private set

    val speedKmh: Int
        get() = (54 + (if (tucking) 26 else 0) +
            (if (tuckBoostMs > 0L) 18 else 0) +
            (if (airborne) 14 else 0) +
            (if (streak >= 4) 12 else 0)).coerceIn(40, 128)

    val verticalDropM: Int
        get() = (elapsedMs / 1000f * 12f).toInt()

    val jumpProgress: Float get() = ((elapsedMs - jumpStartedAtMs).toFloat() / jumpMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
    val airborne: Boolean get() = jumpProgress < 1f
    val features: List<SkiFeature> get() = _features
    val events: List<SkiEvent> get() = _events

    fun nextFeature(): SkiFeature? = _features.maxByOrNull { it.progress }

    fun calibrate(pose: MotionPose) {
        if (!calibrated || elapsedMs == 0L) {
            calibrated = true
            torsoHeight = pose.torsoHeight.coerceAtLeast(1f)
            baselineX = pose.shoulderCenter.x
            baselineHipY = pose.hipCenter.y
            prevHipY = pose.hipCenter.y
            jumpArmed = true
        }
    }

    fun advance(dtMs: Long, pose: MotionPose): Int {
        _events.clear()
        didJumpThisStep = false
        val clampedDt = dtMs.coerceAtLeast(0L)
        if (!calibrated) calibrate(pose)
        elapsedMs += clampedDt
        if (stumbleMs > 0L) stumbleMs = (stumbleMs - clampedDt).coerceAtLeast(0L)
        if (tuckBoostMs > 0L) tuckBoostMs = (tuckBoostMs - clampedDt).coerceAtLeast(0L)
        if (clampedDt == 0L) return 0

        val dtSec = (clampedDt / 1000f).coerceIn(0.008f, 0.15f)
        val torso = torsoHeight.coerceAtLeast(1f)

        val stepShift = ((pose.shoulderCenter.x - baselineX) / (torso * 1.4f)).coerceIn(-0.85f, 0.85f)
        val targetX = (pose.lean * 1.85f + stepShift * 0.75f).coerceIn(-0.92f, 0.92f)
        skierX += (targetX - skierX) * minOf(1f, dtSec * 6.5f)

        val hipY = pose.hipCenter.y
        val hipUpVel = if (prevHipY.isFinite()) (prevHipY - hipY) / (torso * dtSec) else 0f
        prevHipY = hipY
        val liftAboveBase = (baselineHipY - hipY) / torso
        val hipDrop = (hipY - baselineHipY) / torso

        val highEnough = liftAboveBase >= jumpFraction * 0.65f
        val fastTakeoff = hipUpVel >= 0.85f && liftAboveBase >= 0.06f
        val jumpDetected = highEnough || fastTakeoff
        if (jumpDetected && jumpArmed && jumpProgress >= 0.72f) {
            jumpStartedAtMs = elapsedMs
            jumpArmed = false
            didJumpThisStep = true
        } else if (liftAboveBase < jumpFraction * 0.25f && hipUpVel <= 0.30f) {
            jumpArmed = true
        }

        tucking = !airborne && hipDrop >= 0.11f

        if (!airborne && !tucking && !jumpDetected && abs(hipUpVel) < 0.35f && abs(liftAboveBase) < 0.12f) {
            baselineHipY += (hipY - baselineHipY) * (clampedDt / 2600f).coerceIn(0f, 0.035f)
            if (pose.torsoHeight > 20f) {
                torsoHeight += (pose.torsoHeight - torsoHeight) * (clampedDt / 2000f).coerceIn(0f, 0.05f)
            }
        }

        spawnTimerMs += clampedDt
        if (spawnTimerMs >= spawnIntervalMs) {
            spawnTimerMs -= spawnIntervalMs
            spawnNext()
        }

        var stepPoints = 0
        val speedScale = if (tucking) 1.18f else 1f
        val dProg = (clampedDt / travelMs) * speedScale
        val remaining = mutableListOf<SkiFeature>()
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
        val x = (sin(index * 1.15) * 0.72f).toFloat().coerceIn(-0.72f, 0.72f)
        val kind = when {
            index % 5 == 0 -> SkiFeatureKind.SNOW_RAMP
            index % 4 == 0 -> SkiFeatureKind.TUCK_ZONE
            index % 3 == 0 -> SkiFeatureKind.ICE_HAZARD
            else -> SkiFeatureKind.SLALOM_GATE
        }
        _features += SkiFeature(
            id = index,
            kind = kind,
            x = if (kind == SkiFeatureKind.TUCK_ZONE || kind == SkiFeatureKind.SNOW_RAMP) 0f else x,
            progress = 0f,
        )
    }

    private fun resolveFeature(item: SkiFeature): Int {
        return when (item.kind) {
            SkiFeatureKind.SLALOM_GATE -> {
                val dist = abs(skierX - item.x)
                if (dist <= gateTolerance) {
                    val tight = dist <= gateTolerance * 0.45f
                    awardSuccess(
                        type = if (tight) SkiEventType.GATE_TIGHT else SkiEventType.GATE_CLEARED,
                        basePoints = if (tight) 3 else 2,
                    )
                } else {
                    streak = 0
                    cleanForHeal = 0
                    0
                }
            }
            SkiFeatureKind.TUCK_ZONE -> {
                if (tucking) {
                    awardSuccess(SkiEventType.TUCK_BOOST, 3)
                } else {
                    streak = 0
                    cleanForHeal = 0
                    0
                }
            }
            SkiFeatureKind.SNOW_RAMP -> {
                if (airborne || didJumpThisStep) {
                    awardSuccess(SkiEventType.BIG_AIR, 3)
                } else {
                    registerHit()
                    0
                }
            }
            SkiFeatureKind.ICE_HAZARD -> {
                val hit = abs(skierX - item.x) <= hazardHitRadius && !airborne && !didJumpThisStep
                if (hit) {
                    registerHit()
                    0
                } else {
                    awardSuccess(SkiEventType.GATE_CLEARED, 1)
                }
            }
        }
    }

    private fun awardSuccess(type: SkiEventType, basePoints: Int): Int {
        streak++
        bestStreak = maxOf(bestStreak, streak)
        if (type == SkiEventType.GATE_CLEARED || type == SkiEventType.GATE_TIGHT) {
            gatesCleared++
        }
        if (type == SkiEventType.TUCK_BOOST || type == SkiEventType.BIG_AIR) {
            tricksLanded++
            tuckBoostMs = maxOf(tuckBoostMs, 750L)
        }
        val pts = basePoints + if (streak >= 4) 1 else 0
        _events += SkiEvent(type = type, points = pts, streak = streak)
        if (streak in MILESTONE_STREAKS) {
            _events += SkiEvent(type = SkiEventType.STREAK_MILESTONE, streak = streak)
        }
        cleanForHeal++
        if (cleanForHeal >= HEAL_STREAK && collisions > 0) {
            collisions--
            cleanForHeal = 0
            _events += SkiEvent(type = SkiEventType.HEART_RECOVERED)
        }
        return pts
    }

    private fun registerHit() {
        collisions++
        streak = 0
        cleanForHeal = 0
        stumbleMs = 450L
        _events += SkiEvent(SkiEventType.HAZARD_HIT)
    }

    private companion object {
        const val HEAL_STREAK = 5
        val MILESTONE_STREAKS = setOf(4, 8, 12, 16)
    }
}
