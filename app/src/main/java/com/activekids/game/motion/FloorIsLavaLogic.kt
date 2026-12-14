package com.activekids.game.motion

import com.activekids.i18n.tr
import com.activekids.settings.GameDifficulty
import kotlin.math.abs

internal enum class LavaPhase { SAFE, WARNING, ERUPTION }

internal enum class LavaGemTier(val points: Int, private val enLabel: String, private val faLabel: String) {
    EMERALD(2, "EMERALD", "زمرد"),
    SAPPHIRE(3, "SAPPHIRE", "یاقوت کبود"),
    CROWN_RELIC(4, "CROWN RELIC", "تاج طلایی");

    val label: String get() = tr(enLabel, faLabel)
}

internal enum class LavaEventType {
    GEM_COLLECTED,
    WAVE_SAFE,
    LAVA_BURN,
    HEART_RECOVERED,
    PHASE_WARNING,
    PHASE_ERUPTION,
    SHIELD_READY,
    SHIELD_SAVED,
}

internal data class LavaEvent(
    val type: LavaEventType,
    val slot: Int = 0,
    val x: Float = 960f,
    val y: Float = 820f,
    val points: Int = 0,
    val airborneSave: Boolean = false,
    val gemTier: LavaGemTier = LavaGemTier.EMERALD,
)

internal data class PlayerLavaStatus(
    val onSafeStone: Boolean,
    val inDanger: Boolean,
    val airborne: Boolean,
    val nearestSafeX: Float,
    val guideDir: Int,
)

/**
 * Pure floor-projection stepping-stone logic for Floor Is Lava (1–3 Players):
 * collect tiered volcanic treasures during calm phases, watch stones crack & sink during
 * Warning, and stand on a solid basalt island (or jump airborne) when magma erupts!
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
    var currentGemTier = LavaGemTier.EMERALD
        private set
    var collisions = 0
        private set
    var streak = 0
        private set
    var bestStreak = 0
        private set
    var eruptionsSurvived = 0
        private set
    var fireproofCharge = 0f
        private set
    var magmaShieldCount = 0
        private set

    val stoneSink = FloatArray(STONE_XS.size)
    val stoneTremble = FloatArray(STONE_XS.size)

    val stoneXs: FloatArray get() = STONE_XS
    val stoneHalfW: Float get() = stoneHalfWidth
    val phaseDurationMs: Long
        get() = when (phase) {
            LavaPhase.SAFE -> safeMs
            LavaPhase.WARNING -> warningMs
            LavaPhase.ERUPTION -> eruptionMs
        }.coerceAtLeast(1L)
    val phaseProgress: Float
        get() = (phaseElapsedMs.toFloat() / phaseDurationMs).coerceIn(0f, 1f)
    val phaseRemainingMs: Long
        get() = (phaseDurationMs - phaseElapsedMs).coerceAtLeast(0L)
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

    fun playerStatus(slot: Int, pose: MotionPose): PlayerLavaStatus {
        val x = pose.hipCenter.x
        val torso = (if (slot in 0..2) torsoHeights[slot] else pose.torsoHeight).coerceAtLeast(1f)
        val baseY = if (slot in 0..2 && baselineHipY[slot].isFinite()) baselineHipY[slot] else pose.hipCenter.y
        val hipLift = (baseY - pose.hipCenter.y) / torso
        val airborne = hipLift >= jumpFraction * 0.55f
        val onSafe = STONE_XS.indices.any { idx ->
            idx !in dangerIndices && abs(x - STONE_XS[idx]) <= stoneHalfWidth
        }
        val safeXs = safeStoneXs()
        val nearestSafe = safeXs.minByOrNull { abs(it - x) } ?: x
        val inDanger = phase != LavaPhase.SAFE && !onSafe && !airborne
        val guideDir = when {
            !inDanger -> 0
            nearestSafe < x - 20f -> -1
            nearestSafe > x + 20f -> 1
            else -> 0
        }
        return PlayerLavaStatus(
            onSafeStone = onSafe,
            inDanger = inDanger,
            airborne = airborne,
            nearestSafeX = nearestSafe,
            guideDir = guideDir,
        )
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
            val dur = phaseDurationMs
            if (phaseElapsedMs < dur) break
            phaseElapsedMs -= dur
            when (phase) {
                LavaPhase.SAFE -> {
                    phase = LavaPhase.WARNING
                    dangerIndices = chooseDangerStones(eruptionCount)
                    val firstDangerX = dangerIndices.firstOrNull()?.let { STONE_XS[it] } ?: 960f
                    _events += LavaEvent(LavaEventType.PHASE_WARNING, 0, firstDangerX, 830f)
                }
                LavaPhase.WARNING -> {
                    phase = LavaPhase.ERUPTION
                    eruptionCount++
                    evaluatedThisEruption.fill(false)
                    val firstDangerX = dangerIndices.firstOrNull()?.let { STONE_XS[it] } ?: 960f
                    _events += LavaEvent(LavaEventType.PHASE_ERUPTION, 0, firstDangerX, 820f)
                }
                LavaPhase.ERUPTION -> {
                    phase = LavaPhase.SAFE
                    dangerIndices = emptySet()
                    gemStoneIndex = (eruptionCount * 2 + 1) % STONE_XS.size
                    currentGemTier = when (eruptionCount % 3) {
                        0 -> LavaGemTier.EMERALD
                        1 -> LavaGemTier.SAPPHIRE
                        else -> LavaGemTier.CROWN_RELIC
                    }
                }
            }
        }

        updateStonePhysics(clampedDt)

        // Tiered treasure gem collection while standing over the solid rock
        val activeGemIdx = gemStoneIndex
        if (activeGemIdx != null && (phase != LavaPhase.ERUPTION || activeGemIdx !in dangerIndices)) {
            val gx = STONE_XS[activeGemIdx]
            val tier = currentGemTier
            for (slot in 0 until count) {
                if (!poses.containsKey(slot)) continue
                if (abs(playerX[slot] - gx) <= stoneHalfWidth) {
                    gemStoneIndex = null
                    gained[slot] += tier.points
                    _events += LavaEvent(
                        LavaEventType.GEM_COLLECTED, slot, gx, 740f,
                        points = tier.points, gemTier = tier,
                    )
                    chargeShield(22f, slot, gx, 740f)
                    break
                }
            }
        }

        // Eruption safety / airborne jump-save / burn resolution once per player per eruption wave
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
                when {
                    onSafeStone -> {
                        streak++
                        bestStreak = maxOf(bestStreak, streak)
                        eruptionsSurvived++
                        val pts = 2 + if (streak >= 4) 1 else 0
                        gained[slot] += pts
                        _events += LavaEvent(
                            LavaEventType.WAVE_SAFE, slot, pose.hipCenter.x, 760f,
                            points = pts, airborneSave = false,
                        )
                        chargeShield(30f, slot, pose.hipCenter.x, 760f)
                        maybeRecoverHeart(slot, pose.hipCenter.x)
                    }
                    airborne -> {
                        streak++
                        bestStreak = maxOf(bestStreak, streak)
                        eruptionsSurvived++
                        val pts = 3 + if (streak >= 4) 1 else 0
                        gained[slot] += pts
                        _events += LavaEvent(
                            LavaEventType.WAVE_SAFE, slot, pose.hipCenter.x, 700f,
                            points = pts, airborneSave = true,
                        )
                        chargeShield(42f, slot, pose.hipCenter.x, 700f)
                        maybeRecoverHeart(slot, pose.hipCenter.x)
                    }
                    magmaShieldCount > 0 -> {
                        magmaShieldCount--
                        gained[slot] += 1
                        _events += LavaEvent(
                            LavaEventType.SHIELD_SAVED, slot, pose.hipCenter.x, 780f, points = 1,
                        )
                    }
                    else -> {
                        collisions++
                        streak = 0
                        cleanForHeal = 0
                        _events += LavaEvent(LavaEventType.LAVA_BURN, slot, pose.hipCenter.x, 820f)
                    }
                }
            }
        }

        // Smooth idle baseline tracking during calm phase
        if (phase == LavaPhase.SAFE) {
            val alpha = (clampedDt / 3_000f).coerceIn(0f, 0.03f)
            for (slot in 0 until count) {
                val pose = poses[slot] ?: continue
                baselineHipY[slot] += (pose.hipCenter.y - baselineHipY[slot]) * alpha
            }
        }
        return gained
    }

    private fun updateStonePhysics(dtMs: Long) {
        val dtSec = dtMs.toFloat()
        for (i in STONE_XS.indices) {
            val inDanger = i in dangerIndices
            when (phase) {
                LavaPhase.SAFE -> {
                    stoneSink[i] = (stoneSink[i] - dtSec / 480f).coerceIn(0f, 1f)
                    stoneTremble[i] = (stoneTremble[i] - dtSec / 260f).coerceIn(0f, 1f)
                }
                LavaPhase.WARNING -> {
                    if (inDanger) {
                        val targetSink = 0.26f * phaseProgress
                        stoneSink[i] = (stoneSink[i] + (targetSink - stoneSink[i]) * (dtSec / 140f).coerceIn(0f, 1f)).coerceIn(0f, 1f)
                        stoneTremble[i] = (0.25f + 0.75f * phaseProgress).coerceIn(0f, 1f)
                    } else {
                        stoneSink[i] = (stoneSink[i] - dtSec / 260f).coerceIn(0f, 1f)
                        stoneTremble[i] = 0f
                    }
                }
                LavaPhase.ERUPTION -> {
                    if (inDanger) {
                        stoneSink[i] = (stoneSink[i] + dtSec / 240f).coerceIn(0f, 1f)
                        stoneTremble[i] = 0.6f
                    } else {
                        stoneSink[i] = 0f
                        stoneTremble[i] = 0f
                    }
                }
            }
        }
    }

    private fun chargeShield(delta: Float, slot: Int, x: Float, y: Float) {
        if (magmaShieldCount >= 1) return
        fireproofCharge = (fireproofCharge + delta).coerceAtLeast(0f)
        if (fireproofCharge >= 100f) {
            fireproofCharge = 0f
            magmaShieldCount = 1
            _events += LavaEvent(LavaEventType.SHIELD_READY, slot, x, y)
        }
    }

    private fun maybeRecoverHeart(slot: Int, x: Float) {
        cleanForHeal++
        if (cleanForHeal >= HEAL_ERUPTIONS && collisions > 0) {
            collisions--
            cleanForHeal = 0
            _events += LavaEvent(LavaEventType.HEART_RECOVERED, slot, x, 720f)
        }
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
