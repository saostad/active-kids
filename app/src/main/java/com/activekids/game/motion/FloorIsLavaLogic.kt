package com.activekids.game.motion

import com.activekids.settings.GameDifficulty
import kotlin.math.abs

internal enum class LavaPhase { SAFE, WARNING, ERUPTION }

internal enum class LavaEventType {
    GEM_COLLECTED,
    WAVE_SAFE,
    LAVA_BURN,
    HEART_RECOVERED,
}

internal data class LavaEvent(
    val type: LavaEventType,
    val slot: Int = 0,
    val x: Float = 960f,
    val y: Float = 820f,
    val points: Int = 0,
)

/**
 * Pure floor-projection stepping-stone logic for Floor Is Lava (1–3 Players):
 * collect ember gems during calm phases, watch glowing cracks during Warning, and stand on a
 * solid basalt stone (or jump airborne) when magma erupts!
 */
internal class FloorIsLavaLogic(
    private val playerCount: Int = 1,
    private val jumpFraction: Float = 0.28f,
    difficulty: GameDifficulty = GameDifficulty.MEDIUM,
) {
    private val safeMs: Long = when (difficulty) {
        GameDifficulty.EASY -> 3_400L
        GameDifficulty.MEDIUM -> 2_900L
        GameDifficulty.HARD -> 2_350L
    }
    private val warningMs: Long = when (difficulty) {
        GameDifficulty.EASY -> 2_350L
        GameDifficulty.MEDIUM -> 1_900L
        GameDifficulty.HARD -> 1_500L
    }
    private val eruptionMs: Long = when (difficulty) {
        GameDifficulty.EASY -> 1_650L
        GameDifficulty.MEDIUM -> 1_550L
        GameDifficulty.HARD -> 1_450L
    }
    private val stoneHalfWidth: Float = when (difficulty) {
        GameDifficulty.EASY -> 150f
        GameDifficulty.MEDIUM -> 134f
        GameDifficulty.HARD -> 116f
    }

    private val baselineHipY = FloatArray(3) { Float.NaN }
    private val torsoHeights = FloatArray(3) { 200f }
    private val playerX = FloatArray(3) { 960f }
    private val evaluatedThisEruption = BooleanArray(3)
    private val _events = mutableListOf<LavaEvent>()

    private var phaseElapsedMs = 0L
    private var eruptionCount = 0
    private var cleanForHeal = 0

    var elapsedMs = 0L
        private set
    var phase = LavaPhase.SAFE
        private set
    var dangerIndices: Set<Int> = emptySet()
        private set
    var gemStoneIndex: Int? = 2
        private set
    var collisions = 0
        private set
    var streak = 0
        private set
    var bestStreak = 0
        private set
    var eruptionsSurvived = 0
        private set

    val stoneXs: FloatArray get() = STONE_XS
    val stoneHalfW: Float get() = stoneHalfWidth
    val phaseProgress: Float
        get() {
            val dur = when (phase) {
                LavaPhase.SAFE -> safeMs
                LavaPhase.WARNING -> warningMs
                LavaPhase.ERUPTION -> eruptionMs
            }.coerceAtLeast(1L)
            return (phaseElapsedMs.toFloat() / dur).coerceIn(0f, 1f)
        }
    val events: List<LavaEvent> get() = _events

    fun safeStoneXs(): List<Float> = STONE_XS.indices
        .filter { it !in dangerIndices }
        .map { STONE_XS[it] }

    fun calibrate(slot: Int, pose: MotionPose) {
        if (slot !in 0 until playerCount.coerceIn(1, 3)) return
        if (!baselineHipY[slot].isFinite() || elapsedMs == 0L) {
            baselineHipY[slot] = pose.hipCenter.y
            torsoHeights[slot] = pose.torsoHeight.coerceAtLeast(1f)
        }
    }

    fun advance(dtMs: Long, poses: Map<Int, MotionPose>): IntArray {
        _events.clear()
        val count = playerCount.coerceIn(1, 3)
        val gained = IntArray(count)
        val clampedDt = dtMs.coerceAtLeast(0L)
        elapsedMs += clampedDt
        if (clampedDt == 0L) return gained

        phaseElapsedMs += clampedDt

        for (slot in 0 until count) {
            val pose = poses[slot] ?: continue
            calibrate(slot, pose)
            playerX[slot] = pose.hipCenter.x
        }

        // State transitions: SAFE -> WARNING -> ERUPTION -> SAFE
        while (true) {
            val dur = when (phase) {
                LavaPhase.SAFE -> safeMs
                LavaPhase.WARNING -> warningMs
                LavaPhase.ERUPTION -> eruptionMs
            }
            if (phaseElapsedMs < dur) break
            phaseElapsedMs -= dur
            when (phase) {
                LavaPhase.SAFE -> {
                    phase = LavaPhase.WARNING
                    dangerIndices = chooseDangerStones(eruptionCount)
                }
                LavaPhase.WARNING -> {
                    phase = LavaPhase.ERUPTION
                    eruptionCount++
                    evaluatedThisEruption.fill(false)
                }
                LavaPhase.ERUPTION -> {
                    phase = LavaPhase.SAFE
                    dangerIndices = emptySet()
                    gemStoneIndex = (eruptionCount * 2 + 1) % STONE_XS.size
                }
            }
        }

        // Ember gem collection during SAFE / WARNING when stone is still solid
        val activeGemIdx = gemStoneIndex
        if (activeGemIdx != null && (phase != LavaPhase.ERUPTION || activeGemIdx !in dangerIndices)) {
            val gx = STONE_XS[activeGemIdx]
            for (slot in 0 until count) {
                if (!poses.containsKey(slot)) continue
                if (abs(playerX[slot] - gx) <= stoneHalfWidth) {
                    gemStoneIndex = null
                    gained[slot] += 2
                    _events += LavaEvent(LavaEventType.GEM_COLLECTED, slot, gx, 740f, points = 2)
                    break
                }
            }
        }

        // Eruption safety / burn resolution once per player per eruption wave
        if (phase == LavaPhase.ERUPTION && phaseElapsedMs >= 260L) {
            for (slot in 0 until count) {
                if (evaluatedThisEruption[slot]) continue
                val pose = poses[slot] ?: continue
                evaluatedThisEruption[slot] = true
                val torso = torsoHeights[slot].coerceAtLeast(1f)
                val hipLift = (baselineHipY[slot] - pose.hipCenter.y) / torso
                val airborne = hipLift >= jumpFraction * 0.55f
                val onSafeStone = STONE_XS.indices.any { idx ->
                    idx !in dangerIndices && abs(pose.hipCenter.x - STONE_XS[idx]) <= stoneHalfWidth
                }
                if (onSafeStone || airborne) {
                    streak++
                    bestStreak = maxOf(bestStreak, streak)
                    eruptionsSurvived++
                    val pts = 2 + if (streak >= 4) 1 else 0
                    gained[slot] += pts
                    _events += LavaEvent(LavaEventType.WAVE_SAFE, slot, pose.hipCenter.x, 760f, points = pts)
                    cleanForHeal++
                    if (cleanForHeal >= HEAL_ERUPTIONS && collisions > 0) {
                        collisions--
                        cleanForHeal = 0
                        _events += LavaEvent(LavaEventType.HEART_RECOVERED, slot, pose.hipCenter.x, 720f)
                    }
                } else {
                    collisions++
                    streak = 0
                    cleanForHeal = 0
                    _events += LavaEvent(LavaEventType.LAVA_BURN, slot, pose.hipCenter.x, 820f)
                }
            }
        }

        // Smooth idle baseline tracking
        if (phase == LavaPhase.SAFE) {
            val alpha = (clampedDt / 3_000f).coerceIn(0f, 0.03f)
            for (slot in 0 until count) {
                val pose = poses[slot] ?: continue
                baselineHipY[slot] += (pose.hipCenter.y - baselineHipY[slot]) * alpha
            }
        }
        return gained
    }

    private fun chooseDangerStones(waveIndex: Int): Set<Int> {
        val count = if (waveIndex < 2) 2 else 3
        val offset = (waveIndex * 2) % STONE_XS.size
        return (0 until count).map { (offset + it * 2) % STONE_XS.size }.toSet()
    }

    private companion object {
        val STONE_XS = floatArrayOf(260f, 610f, 960f, 1310f, 1660f)
        const val HEAL_ERUPTIONS = 4
    }
}
