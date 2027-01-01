package com.activekids.game.motion

import com.activekids.game.GameSpace
import com.activekids.i18n.tr
import com.activekids.settings.GameDifficulty
import com.activekids.settings.AppSettings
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
    private val impactMs: Long = AppSettings().lavaRiseMs.toLong(),
    private val motionTuning: BodyMotionTuning = DEFAULT_BODY_MOTION_TUNING,
    private val jumpMs: Long = (AppSettings().runnerJumpSeconds * 1000).toLong(),
    private val bridge: Boolean = false,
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

    // One pair per player across the three-person stage. The layout stays fixed on late joins.
    val stoneXs = if (playerCount == 3) TRIO_XS else STONE_XS
    val stoneHalfW = minOf(stoneHalfWidth, (stoneXs[1] - stoneXs[0]) / 2f - 10f)
    private val motion = Array(3) { BodyMotion() }
    private val takeoffTuning = motionTuning.copy(takeoffSpeed = motionTuning.takeoffSpeed *
        (jumpFraction / (AppSettings().runnerJumpPercent / 100f)))
    private val jumpUntil = LongArray(3)
    private val waveStart = FloatArray(3) { Float.NaN }
    private val activeStep = BooleanArray(3)
    private val consecutive = IntArray(3)
    var heartsAtRisk = true
    var canRecover = false
    val wave get() = if (phase == LavaPhase.ERUPTION) eruptionCount - 1 else eruptionCount
    val jumpCue get() = phase == LavaPhase.WARNING && phaseRemainingMs + impactMs <= jumpMs
    private var shieldForWave = false

    private val playerX = FloatArray(3) { 960f }
    private var impactResolved = false
    private var returning: Set<Int> = emptySet()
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
    var cooledStone: Int? = null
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

    val stoneSink = FloatArray(stoneXs.size)
    val stoneTremble = FloatArray(stoneXs.size)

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

    fun safeStoneXs(): List<Float> = stoneXs.indices
        .filter { it !in dangerIndices }
        .map { stoneXs[it] }

    fun calibrate(slot: Int, pose: MotionPose) {
        if (slot in motion.indices && !motion[slot].anchored) {
            motion[slot].update(0, pose, motionTuning, airborne = false)
        }
    }

    /** Leaning does not move the base of support. Keep the upper-body mode playable too. */
    fun standingX(pose: MotionPose): Float {
        val left = pose.leftLeg?.foot ?: pose.leftLeg?.ankle
        val right = pose.rightLeg?.foot ?: pose.rightLeg?.ankle
        return if (left != null && right != null) (left.x + right.x) * .5f else pose.hipCenter.x
    }

    private fun track(slot: Int, pose: MotionPose?, dt: Long) {
        val body = motion[slot]
        if (pose == null) {
            if (body.anchored) body.reset()
            waveStart[slot] = Float.NaN
            activeStep[slot] = false
            jumpUntil[slot] = 0
            return
        }
        val x = standingX(pose)
        playerX[slot] = x
        if (!waveStart[slot].isFinite()) waveStart[slot] = x
        body.update(dt, pose, takeoffTuning, elapsedMs < jumpUntil[slot])
        if (body.takeoff && pose.measuredHip) jumpUntil[slot] = elapsedMs + jumpMs
        if (abs(x - waveStart[slot]) >= stoneHalfW || elapsedMs < jumpUntil[slot]) activeStep[slot] = true
    }

    fun playerStatus(slot: Int, pose: MotionPose): PlayerLavaStatus {
        val x = standingX(pose)
        val airborne = elapsedMs < jumpUntil[slot]
        val onSafe = stoneXs.indices.any { idx ->
            idx !in dangerIndices && abs(x - stoneXs[idx]) <= stoneHalfW
        }
        var nearestSafe = x
        var nearestDistance = Float.POSITIVE_INFINITY
        val zone = (x / (GameSpace.WIDTH / playerCount.coerceIn(1, 3))).toInt().coerceIn(0, 2)
        for (i in stoneXs.indices) {
            if (playerCount == 3 && i / 2 != zone) continue
            if (playerCount == 2 && (stoneXs[i] < GameSpace.WIDTH / 2) != (zone == 0)) continue
            val distance = abs(stoneXs[i] - x)
            if (i !in dangerIndices && distance < nearestDistance) {
                nearestSafe = stoneXs[i]
                nearestDistance = distance
            }
        }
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

        for (slot in 0 until count) track(slot, poses[slot], clampedDt)

        // State transitions: SAFE -> WARNING -> ERUPTION -> SAFE
        while (true) {
            val dur = phaseDurationMs
            if (phaseElapsedMs < dur) break
            phaseElapsedMs -= dur
            when (phase) {
                LavaPhase.SAFE -> {
                    phase = LavaPhase.WARNING
                    val route = chooseDangerStones(eruptionCount)
                    dangerIndices = if (bridge) route - setOfNotNull(cooledStone) else route
                    val firstDangerX = dangerIndices.firstOrNull()?.let { stoneXs[it] } ?: 960f
                    _events += LavaEvent(LavaEventType.PHASE_WARNING, 0, firstDangerX, 830f)
                }
                LavaPhase.WARNING -> {
                    phase = LavaPhase.ERUPTION
                    eruptionCount++
                    impactResolved = false
                    val firstDangerX = dangerIndices.firstOrNull()?.let { stoneXs[it] } ?: 960f
                    _events += LavaEvent(LavaEventType.PHASE_ERUPTION, 0, firstDangerX, 820f)
                }
                LavaPhase.ERUPTION -> {
                    phase = LavaPhase.SAFE
                    cooledStone = null
                    returning = dangerIndices
                    dangerIndices = emptySet()
                    val trail = if (playerCount == 3) TRIO_TREASURES else TREASURES
                    val next = trail[eruptionCount % trail.size]
                    // An idle player should always be able to step toward a new treasure.
                    val occupied = poses.values.any { abs(standingX(it) - stoneXs[next]) <= stoneHalfW }
                    gemStoneIndex = when {
                        !occupied -> next
                        playerCount == 3 -> next xor 1
                        next < 2 -> 1 - next
                        next > 2 -> 7 - next
                        else -> if (eruptionCount % 2 == 0) 1 else 3
                    }
                    activeStep.fill(false)
                    for (slot in 0 until count) waveStart[slot] = poses[slot]?.let(::standingX) ?: Float.NaN
                    currentGemTier = when (eruptionCount % 3) {
                        0 -> LavaGemTier.EMERALD
                        1 -> LavaGemTier.SAPPHIRE
                        else -> LavaGemTier.CROWN_RELIC
                    }
                }
            }
        }

        updateStonePhysics()

        // Tiered treasure gem collection while standing over the solid rock
        val activeGemIdx = gemStoneIndex
        if (activeGemIdx != null && phase == LavaPhase.SAFE && stoneSink[activeGemIdx] == 0f) {
            val gx = stoneXs[activeGemIdx]
            val tier = currentGemTier
            for (slot in 0 until count) {
                if (!poses.containsKey(slot)) continue
                if ((eruptionCount == 0 || activeStep[slot]) && abs(playerX[slot] - gx) <= stoneHalfW) {
                    if (bridge) cooledStone = activeGemIdx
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

        if (!impactResolved && phase == LavaPhase.ERUPTION && phaseElapsedMs >= impactMs) {
            impactResolved = true
            shieldForWave = heartsAtRisk && magmaShieldCount > 0
            // Decide before distributing rewards. A teammate cannot create or use up somebody
            // else's shield just because their slot is processed first.
            var burned = false
            var earned = false
            for (slot in 0 until count) {
                val pose = poses[slot] ?: continue
                val x = playerX[slot]
                val status = playerStatus(slot, pose)
                when {
                    status.onSafeStone || status.airborne -> {
                        eruptionsSurvived++
                        if (!activeStep[slot]) continue
                        earned = true
                        val airSave = status.airborne && !status.onSafeStone
                        val chain = ++consecutive[slot]
                        bestStreak = maxOf(bestStreak, chain)
                        val pts = (if (airSave) 3 else 2) + if (chain >= 4) 1 else 0
                        val y = if (airSave) 700f else 760f
                        gained[slot] += pts
                        _events += LavaEvent(LavaEventType.WAVE_SAFE, slot, x, y, pts, airSave)
                        chargeShield(if (airSave) 42f else 30f, slot, x, y)
                    }
                    shieldForWave -> {
                        magmaShieldCount = 0
                        _events += LavaEvent(LavaEventType.SHIELD_SAVED, slot, x, 780f)
                    }
                    else -> {
                        burned = true
                        consecutive[slot] = 0
                        _events += LavaEvent(LavaEventType.LAVA_BURN, slot, x, 820f)
                    }
                }
            }
            streak = consecutive.max()
            if (burned) {
                if (heartsAtRisk) collisions++
                cleanForHeal = 0
            } else if (earned) {
                val winner = gained.indices.maxBy { gained[it] }
                maybeRecoverHeart(winner, playerX[winner])
            }
        }
        return gained
    }

    /** The same clock drives the falling stone, the wave and the instant of contact. */
    private fun updateStonePhysics() {
        val t = (phaseElapsedMs.toFloat() / impactMs).coerceIn(0f, 1f)
        val fall = .26f
        for (i in stoneXs.indices) {
            val danger = i in dangerIndices
            stoneSink[i] = when {
                phase == LavaPhase.SAFE && i in returning -> (1f - t) * (1f - t)
                !danger -> 0f
                phase == LavaPhase.WARNING -> fall * phaseProgress * phaseProgress
                else -> fall + (1f - fall) * t * t
            }
            stoneTremble[i] = when {
                !danger -> 0f
                phase == LavaPhase.WARNING -> .25f + .75f * phaseProgress
                else -> 1f - t
            }
        }
    }

    private fun chargeShield(delta: Float, slot: Int, x: Float, y: Float) {
        if (magmaShieldCount >= 1 || (phase == LavaPhase.ERUPTION && shieldForWave)) return
        fireproofCharge = (fireproofCharge + delta).coerceAtLeast(0f)
        if (fireproofCharge >= 100f) {
            fireproofCharge = 0f
            magmaShieldCount = 1
            _events += LavaEvent(LavaEventType.SHIELD_READY, slot, x, y)
        }
    }

    private fun maybeRecoverHeart(slot: Int, x: Float) {
        cleanForHeal++
        if (canRecover && cleanForHeal >= HEAL_ERUPTIONS && collisions > 0) {
            collisions--
            cleanForHeal = 0
            _events += LavaEvent(LavaEventType.HEART_RECOVERED, slot, x, 720f)
        }
    }

    private fun chooseDangerStones(waveIndex: Int): Set<Int> {
        // Each player retains an escape. Collecting a gem makes that island a second safe landing.
        if (bridge) {
            val risky = cooledStone ?: gemStoneIndex
            if (risky != null) return stoneXs.indices.filterTo(linkedSetOf()) {
                if (playerCount != 3 && it == 2) true else it % 2 == risky % 2
            }
        }
        if (playerCount == 3) {
            val route = TRIO_ROUTES[waveIndex % TRIO_ROUTES.size]
            return setOf(route[0], 2 + route[1], 4 + route[2])
        }
        return ROUTES[waveIndex % ROUTES.size]
    }

    companion object {
        const val DECK_Y = 843f

        // Each side has an escape, even when the middle island falls.
        private val ROUTES = listOf(setOf(0, 2), setOf(1, 3), setOf(0, 2, 4), setOf(1, 2, 4), setOf(0, 2, 3), setOf(1, 2, 3))
        private val TREASURES = intArrayOf(2, 3, 1, 4, 2, 0)
        private val TRIO_ROUTES = listOf(
            intArrayOf(0, 1, 0), intArrayOf(1, 0, 1), intArrayOf(0, 0, 1),
            intArrayOf(1, 1, 0), intArrayOf(0, 1, 1), intArrayOf(1, 0, 0),
        )
        private val TRIO_TREASURES = intArrayOf(2, 0, 5, 3, 1, 4)
        private val TRIO_XS = floatArrayOf(210f, 510f, 810f, 1110f, 1410f, 1710f)
        private val STONE_XS = floatArrayOf(260f, 610f, 960f, 1310f, 1660f)
        private const val HEAL_ERUPTIONS = 4
    }
}
