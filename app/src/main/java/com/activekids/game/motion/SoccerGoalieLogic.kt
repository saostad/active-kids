package com.activekids.game.motion

import com.activekids.settings.GameDifficulty
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin

internal enum class SoccerEventType {
    SAVED,
    GOLDEN_SAVE,
    GOAL_CONCEDED,
    HEART_RECOVERED,
    STREAK_MILESTONE,
}

internal data class SoccerShot(
    val id: Int,
    val startX: Float,
    val startY: Float,
    val targetX: Float,
    val targetY: Float,
    val curveX: Float,
    val progress: Float,
    val travelMs: Float,
    val isGolden: Boolean,
) {
    fun currentPoint(): Point {
        val p = progress.coerceIn(0f, 1.2f)
        val x = startX + (targetX - startX) * p + curveX * sin(p * PI).toFloat()
        val y = startY + (targetY - startY) * p
        return Point(x, y)
    }
}

internal data class DeflectedBall(
    val x: Float,
    val y: Float,
    val vx: Float,
    val vy: Float,
    val radius: Float,
    val isGolden: Boolean,
    val lifeMs: Long = 650L,
)

internal data class SoccerEvent(
    val type: SoccerEventType,
    val slot: Int = 0,
    val x: Float = 960f,
    val y: Float = 540f,
    val points: Int = 0,
    val streak: Int = 0,
)

/**
 * Pure game logic for Soccer Goalie (1–2 Players Co-op): dive, reach, punch, or kick incoming
 * curved stadium shots before they cross the goal line!
 */
internal class SoccerGoalieLogic(
    private val playerCount: Int = 1,
    difficulty: GameDifficulty = GameDifficulty.MEDIUM,
) {
    private val baseTravelMs: Float = when (difficulty) {
        GameDifficulty.EASY -> 2_750f
        GameDifficulty.MEDIUM -> 2_250f
        GameDifficulty.HARD -> 1_800f
    }
    private val spawnIntervalMs: Long = when (difficulty) {
        GameDifficulty.EASY -> 2_200L
        GameDifficulty.MEDIUM -> 1_850L
        GameDifficulty.HARD -> 1_450L
    }
    private val saveRadiusPx: Float = when (difficulty) {
        GameDifficulty.EASY -> 132f
        GameDifficulty.MEDIUM -> 108f
        GameDifficulty.HARD -> 88f
    }

    private val _shots = mutableListOf<SoccerShot>()
    private val _deflected = mutableListOf<DeflectedBall>()
    private val _events = mutableListOf<SoccerEvent>()
    private var nextId = 1
    private var spawnTimerMs = 1_200L
    private var cleanForHeal = 0

    var elapsedMs = 0L
        private set
    var collisions = 0
        private set
    var streak = 0
        private set
    var bestStreak = 0
        private set
    var savesCount = 0
        private set
    var netFlashMs = 0L
        private set

    val shots: List<SoccerShot> get() = _shots
    val deflected: List<DeflectedBall> get() = _deflected
    val events: List<SoccerEvent> get() = _events

    fun nextIncomingShot(): SoccerShot? = _shots.maxByOrNull { it.progress }

    fun advance(dtMs: Long, poses: Map<Int, MotionPose>): IntArray {
        _events.clear()
        val count = playerCount.coerceIn(1, 2)
        val gained = IntArray(count)
        val clampedDt = dtMs.coerceAtLeast(0L)
        elapsedMs += clampedDt
        if (netFlashMs > 0L) netFlashMs = (netFlashMs - clampedDt).coerceAtLeast(0L)
        if (clampedDt == 0L) return gained

        val dtSec = (clampedDt / 1000f).coerceIn(0.008f, 0.15f)

        val defIt = _deflected.listIterator()
        while (defIt.hasNext()) {
            val d = defIt.next()
            val rem = d.lifeMs - clampedDt
            if (rem <= 0L) {
                defIt.remove()
            } else {
                defIt.set(
                    d.copy(
                        x = d.x + d.vx * dtSec,
                        y = d.y + d.vy * dtSec,
                        radius = (d.radius * (1f - dtSec * 0.45f)).coerceAtLeast(18f),
                        lifeMs = rem,
                    ),
                )
            }
        }

        if (_shots.isEmpty() && nextId == 1) {
            spawnShot()
        }

        spawnTimerMs += clampedDt
        if (spawnTimerMs >= spawnIntervalMs) {
            spawnTimerMs -= spawnIntervalMs
            if (_shots.size < MAX_SHOTS) {
                spawnShot()
            }
        }

        val it = _shots.listIterator()
        while (it.hasNext()) {
            val s = it.next()
            val nextProg = s.progress + clampedDt / s.travelMs
            val updated = s.copy(progress = nextProg)
            val ballPt = updated.currentPoint()

            var savedBySlot: Int? = null
            if (nextProg in 0.74f..1.03f) {
                for (slot in 0 until count) {
                    val pose = poses[slot] ?: continue
                    val blockers = blockerPoints(pose)
                    if (blockers.any { b -> hypot(b.x - ballPt.x, b.y - ballPt.y) <= saveRadiusPx }) {
                        savedBySlot = slot
                        break
                    }
                }
            }

            if (savedBySlot != null) {
                it.remove()
                streak++
                bestStreak = maxOf(bestStreak, streak)
                savesCount++
                val isCorner = abs(updated.targetX - 960f) >= 420f
                val base = if (updated.isGolden) 4 else 2
                val cornerBonus = if (isCorner) 1 else 0
                val streakBonus = if (streak >= 4) 1 else 0
                val pts = base + cornerBonus + streakBonus
                gained[savedBySlot] += pts
                _events += SoccerEvent(
                    type = if (updated.isGolden) SoccerEventType.GOLDEN_SAVE else SoccerEventType.SAVED,
                    slot = savedBySlot,
                    x = ballPt.x,
                    y = ballPt.y,
                    points = pts,
                    streak = streak,
                )
                if (streak in MILESTONE_STREAKS) {
                    _events += SoccerEvent(SoccerEventType.STREAK_MILESTONE, savedBySlot, ballPt.x, ballPt.y, streak = streak)
                }
                cleanForHeal++
                if (cleanForHeal >= HEAL_SAVES && collisions > 0) {
                    collisions--
                    cleanForHeal = 0
                    _events += SoccerEvent(SoccerEventType.HEART_RECOVERED, savedBySlot, ballPt.x, ballPt.y)
                }
                _deflected += DeflectedBall(
                    x = ballPt.x,
                    y = ballPt.y,
                    vx = if (ballPt.x >= 960f) 460f else -460f,
                    vy = -420f,
                    radius = 52f,
                    isGolden = updated.isGolden,
                )
            } else if (nextProg > 1.03f) {
                it.remove()
                collisions++
                streak = 0
                cleanForHeal = 0
                netFlashMs = 420L
                _events += SoccerEvent(SoccerEventType.GOAL_CONCEDED, 0, ballPt.x, ballPt.y)
            } else {
                it.set(updated)
            }
        }
        return gained
    }

    private fun spawnShot() {
        val idx = nextId++
        val phase = idx * 1.37
        val targetX = (960f + sin(phase).toFloat() * 590f).coerceIn(320f, 1600f)
        val targetY = (300f + abs(sin(phase * 0.85)).toFloat() * 480f).coerceIn(280f, 840f)
        val curveX = sin(phase * 2.1).toFloat() * 140f
        val isGolden = idx % 5 == 0
        _shots += SoccerShot(
            id = idx,
            startX = 960f + sin(phase * 0.6).toFloat() * 120f,
            startY = 470f,
            targetX = targetX,
            targetY = targetY,
            curveX = curveX,
            progress = 0f,
            travelMs = if (isGolden) baseTravelMs * 0.92f else baseTravelMs,
            isGolden = isGolden,
        )
    }

    private fun blockerPoints(pose: MotionPose): List<Point> = buildList {
        pose.left.hand?.let(::add)
        pose.right.hand?.let(::add)
        pose.left.elbow?.let(::add)
        pose.right.elbow?.let(::add)
        add(pose.left.shoulder)
        add(pose.right.shoulder)
        add(pose.shoulderCenter)
        add(pose.hipCenter)
        pose.leftLeg?.foot?.let(::add)
        pose.rightLeg?.foot?.let(::add)
    }

    private companion object {
        const val MAX_SHOTS = 3
        const val HEAL_SAVES = 5
        val MILESTONE_STREAKS = setOf(4, 8, 12, 20)
    }
}
