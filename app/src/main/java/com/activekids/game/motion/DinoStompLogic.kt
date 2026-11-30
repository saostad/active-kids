package com.activekids.game.motion

import com.activekids.settings.GameDifficulty
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin

internal enum class DinoThreatKind { BUG, UFO }

internal enum class DinoEventType {
    BUG_STOMPED,
    UFO_SMASHED,
    MEGA_ROAR,
    CITY_HIT,
    HEART_RECOVERED,
    STREAK_MILESTONE,
}

internal data class DinoThreat(
    val id: Int,
    val kind: DinoThreatKind,
    val x: Float,
    val y: Float,
    val vx: Float,
    val radius: Float,
    val isGolden: Boolean = false,
    val variant: Int = 0,
)

internal data class DinoShockwaveFx(
    val x: Float,
    val y: Float,
    val maxRadius: Float,
    val lifeMs: Long,
    val maxLifeMs: Long,
    val color: Int,
    val isAerial: Boolean = false,
)

internal data class DinoEvent(
    val type: DinoEventType,
    val slot: Int = 0,
    val x: Float = 960f,
    val y: Float = 540f,
    val points: Int = 0,
    val streak: Int = 0,
    val isGolden: Boolean = false,
)

/**
 * Pure game logic for Giant Dino Stomp (1–2 Players):
 * stomp street mecha-bugs with your feet or jumps, punch flying UFOs with your hands, and throw
 * both hands up at 100% charge to unleash a Mega Roar clearing the entire skyline!
 */
internal class DinoStompLogic(
    private val playerCount: Int = 1,
    difficulty: GameDifficulty = GameDifficulty.MEDIUM,
) {
    private val spawnIntervalMs: Long = when (difficulty) {
        GameDifficulty.EASY -> 1_850L
        GameDifficulty.MEDIUM -> 1_450L
        GameDifficulty.HARD -> 1_120L
    }
    private val bugSpeedMultiplier: Float = when (difficulty) {
        GameDifficulty.EASY -> 0.80f
        GameDifficulty.MEDIUM -> 1.0f
        GameDifficulty.HARD -> 1.26f
    }
    private val stompReachPx: Float = when (difficulty) {
        GameDifficulty.EASY -> 165f
        GameDifficulty.MEDIUM -> 138f
        GameDifficulty.HARD -> 114f
    }
    private val punchReachPx: Float = when (difficulty) {
        GameDifficulty.EASY -> 140f
        GameDifficulty.MEDIUM -> 115f
        GameDifficulty.HARD -> 95f
    }

    private val _threats = mutableListOf<DinoThreat>()
    private val _events = mutableListOf<DinoEvent>()
    private val _shockwaves = mutableListOf<DinoShockwaveFx>()
    private val prevFootYs = Array(2) { floatArrayOf(Float.NaN, Float.NaN) }
    private val baseHipY = FloatArray(2) { Float.NaN }
    private val torsoHeights = FloatArray(2) { 200f }

    private var nextId = 1
    private var spawnTimerMs = 950L
    private var cleanForHeal = 0
    private var cityHitGraceMs = 0L

    var elapsedMs = 0L
        private set
    var roarCharge = 0
        private set
    var roarWaveMs = 0L
        private set
    var cityShieldFlashMs = 0L
        private set
    val footStompFlashMs = LongArray(2)
    var collisions = 0
        private set
    var streak = 0
        private set
    var bestStreak = 0
        private set
    var stompsCount = 0
        private set

    val threats: List<DinoThreat> get() = _threats
    val events: List<DinoEvent> get() = _events
    val shockwaves: List<DinoShockwaveFx> get() = _shockwaves

    fun calibrate(slot: Int, pose: MotionPose) {
        if (slot !in 0 until playerCount.coerceIn(1, 2)) return
        if (!baseHipY[slot].isFinite() || elapsedMs == 0L) {
            baseHipY[slot] = pose.hipCenter.y
            torsoHeights[slot] = pose.torsoHeight.coerceAtLeast(1f)
        }
    }

    fun advance(dtMs: Long, poses: Map<Int, MotionPose>): IntArray {
        _events.clear()
        val count = playerCount.coerceIn(1, 2)
        val gained = IntArray(count)
        val clampedDt = dtMs.coerceAtLeast(0L)
        elapsedMs += clampedDt
        if (roarWaveMs > 0L) roarWaveMs = (roarWaveMs - clampedDt).coerceAtLeast(0L)
        if (cityShieldFlashMs > 0L) cityShieldFlashMs = (cityShieldFlashMs - clampedDt).coerceAtLeast(0L)
        if (cityHitGraceMs > 0L) cityHitGraceMs = (cityHitGraceMs - clampedDt).coerceAtLeast(0L)
        for (i in 0..1) {
            if (footStompFlashMs[i] > 0L) footStompFlashMs[i] = (footStompFlashMs[i] - clampedDt).coerceAtLeast(0L)
        }
        tickShockwaves(clampedDt)
        if (clampedDt == 0L) return gained

        val dtSec = (clampedDt / 1000f).coerceIn(0.008f, 0.15f)
        for (slot in 0 until count) {
            poses[slot]?.let { calibrate(slot, it) }
        }

        if (_threats.isEmpty() && nextId == 1) {
            spawnThreat()
        }

        spawnTimerMs += clampedDt
        if (spawnTimerMs >= spawnIntervalMs) {
            spawnTimerMs -= spawnIntervalMs
            if (_threats.size < MAX_THREATS) {
                spawnThreat()
            }
        }

        // Compute per-player stomp activity and Mega Roar check
        val isStomping = BooleanArray(count)
        var roarTriggeredBy: Int? = null
        for (slot in 0 until count) {
            val pose = poses[slot] ?: continue
            val torso = torsoHeights[slot].coerceAtLeast(1f)
            val feet = listOf(pose.leftLeg?.foot, pose.rightLeg?.foot)
            var stompVel = false
            for (fIdx in 0..1) {
                val fy = feet[fIdx]?.y
                val prev = prevFootYs[slot][fIdx]
                if (fy != null && prev.isFinite() && abs(fy - prev) / (torso * dtSec) >= 0.42f) {
                    stompVel = true
                }
                prevFootYs[slot][fIdx] = fy ?: Float.NaN
            }
            val jumpLift = (baseHipY[slot] - pose.hipCenter.y) / torso
            isStomping[slot] = stompVel || jumpLift >= 0.12f
            if (isStomping[slot]) {
                footStompFlashMs[slot] = 240L
            }

            if (roarCharge >= 100 && roarTriggeredBy == null) {
                val handsUp = listOfNotNull(pose.left.hand, pose.right.hand).count { h ->
                    pose.shoulderCenter.y - h.y >= torso * 0.25f
                }
                if (handsUp >= 2) {
                    roarTriggeredBy = slot
                }
            }
        }

        // Mega Roar clears every threat on screen for massive bonus!
        if (roarTriggeredBy != null) {
            val slot = roarTriggeredBy
            val cleared = _threats.size.coerceAtLeast(1)
            val bonus = 5 + cleared
            gained[slot] += bonus
            roarCharge = 0
            roarWaveMs = 750L
            stompsCount += _threats.size
            _threats.clear()
            _shockwaves += DinoShockwaveFx(960f, 540f, 920f, 720L, 720L, 0xFFFACC15.toInt(), isAerial = true)
            _shockwaves += DinoShockwaveFx(960f, 890f, 640f, 580L, 580L, 0xFF84CC16.toInt(), isAerial = false)
            _events += DinoEvent(DinoEventType.MEGA_ROAR, slot, 960f, 520f, points = bonus, streak = streak)
            return gained
        }

        val it = _threats.listIterator()
        while (it.hasNext()) {
            val t = it.next()
            val nx = t.x + t.vx * dtSec
            val moved = t.copy(x = nx)
            it.set(moved)

            var defeatedBySlot: Int? = null
            if (moved.kind == DinoThreatKind.BUG) {
                for (slot in 0 until count) {
                    val pose = poses[slot] ?: continue
                    val closeX = abs(pose.hipCenter.x - moved.x) <= stompReachPx ||
                        pose.footPoints().any { f -> abs(f.x - moved.x) <= stompReachPx }
                    if (closeX && isStomping[slot]) {
                        defeatedBySlot = slot
                        break
                    }
                }
            } else {
                for (slot in 0 until count) {
                    val pose = poses[slot] ?: continue
                    val hit = pose.handPoints().any { h -> hypot(h.x - moved.x, h.y - moved.y) <= moved.radius + punchReachPx }
                    if (hit) {
                        defeatedBySlot = slot
                        break
                    }
                }
            }

            if (defeatedBySlot != null) {
                it.remove()
                streak++
                bestStreak = maxOf(bestStreak, streak)
                stompsCount++
                roarCharge = (roarCharge + 25).coerceAtMost(100)
                val basePts = if (moved.kind == DinoThreatKind.UFO) 3 else 2
                val pts = basePts + if (moved.isGolden) 1 else 0
                gained[defeatedBySlot] += pts
                val fxCol = when {
                    moved.isGolden -> 0xFFFACC15.toInt()
                    moved.kind == DinoThreatKind.UFO -> 0xFF38BDF8.toInt()
                    else -> 0xFF84CC16.toInt()
                }
                _shockwaves += DinoShockwaveFx(
                    x = moved.x,
                    y = moved.y,
                    maxRadius = if (moved.kind == DinoThreatKind.UFO) 185f else 220f,
                    lifeMs = 420L,
                    maxLifeMs = 420L,
                    color = fxCol,
                    isAerial = moved.kind == DinoThreatKind.UFO,
                )
                _events += DinoEvent(
                    type = if (moved.kind == DinoThreatKind.UFO) DinoEventType.UFO_SMASHED else DinoEventType.BUG_STOMPED,
                    slot = defeatedBySlot,
                    x = moved.x,
                    y = moved.y,
                    points = pts,
                    streak = streak,
                    isGolden = moved.isGolden,
                )
                if (streak in MILESTONE_STREAKS) {
                    _events += DinoEvent(DinoEventType.STREAK_MILESTONE, defeatedBySlot, streak = streak)
                }
                cleanForHeal++
                if (cleanForHeal >= HEAL_CLEARS && collisions > 0) {
                    collisions--
                    cleanForHeal = 0
                    _events += DinoEvent(DinoEventType.HEART_RECOVERED, defeatedBySlot, x = moved.x, y = moved.y)
                }
            } else {
                val breached = when (moved.kind) {
                    DinoThreatKind.BUG -> abs(moved.x - 960f) <= 95f
                    DinoThreatKind.UFO -> moved.x < -120f || moved.x > 2040f
                }
                if (breached) {
                    it.remove()
                    if (cityHitGraceMs == 0L) {
                        collisions++
                        streak = 0
                        cleanForHeal = 0
                        cityHitGraceMs = 1_000L
                        cityShieldFlashMs = 420L
                        _events += DinoEvent(DinoEventType.CITY_HIT, 0, moved.x, moved.y)
                    }
                }
            }
        }
        return gained
    }

    private fun tickShockwaves(dtMs: Long) {
        if (dtMs <= 0L) return
        val it = _shockwaves.listIterator()
        while (it.hasNext()) {
            val s = it.next()
            val rem = s.lifeMs - dtMs
            if (rem <= 0L) it.remove() else it.set(s.copy(lifeMs = rem))
        }
    }

    private fun spawnThreat() {
        val idx = nextId++
        val isUfo = idx % 3 == 0
        val fromLeft = idx % 2 == 0
        val isGolden = idx % 5 == 0
        val variant = idx % 3
        val phase = idx * 1.23
        if (isUfo) {
            val sx = if (fromLeft) 90f else 1830f
            val sy = (280f + abs(sin(phase)).toFloat() * 240f).coerceIn(260f, 540f)
            val vx = (if (fromLeft) 1f else -1f) * 235f * bugSpeedMultiplier
            _threats += DinoThreat(idx, DinoThreatKind.UFO, sx, sy, vx, 56f, isGolden = isGolden, variant = variant)
        } else {
            val sx = if (fromLeft) 110f else 1810f
            val vx = (if (fromLeft) 1f else -1f) * 185f * bugSpeedMultiplier
            _threats += DinoThreat(idx, DinoThreatKind.BUG, sx, 905f, vx, 62f, isGolden = isGolden, variant = variant)
        }
    }

    private companion object {
        const val MAX_THREATS = 5
        const val HEAL_CLEARS = 6
        val MILESTONE_STREAKS = setOf(5, 10, 15, 25)
    }
}
