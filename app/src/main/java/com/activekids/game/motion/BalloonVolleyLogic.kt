package com.activekids.game.motion

import com.activekids.settings.GameDifficulty
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin

internal enum class VolleyEventType {
    BOUNCED,
    COOP_RALLY,
    HOOP_BONUS,
    FLOOR_POP,
    HEART_RECOVERED,
    STREAK_MILESTONE,
}

internal data class VolleyBalloon(
    val id: Int,
    val x: Float,
    val y: Float,
    val vx: Float,
    val vy: Float,
    val radius: Float,
    val color: Int,
    val isRainbow: Boolean,
    val lastHitSlot: Int = -1,
    val rallyCount: Int = 0,
    val cooldownMs: Long = 0L,
    val hoopAwardedCooldownMs: Long = 0L,
)

internal data class VolleyEvent(
    val type: VolleyEventType,
    val slot: Int = 0,
    val x: Float = 960f,
    val y: Float = 540f,
    val points: Int = 0,
    val rally: Int = 0,
    val streak: Int = 0,
)

/**
 * Pure physics game logic for Balloon Volley / Keepy-Uppy (1–2 Players):
 * keep colorful floaty balloons airborne using hands, feet, or head! Solo players bounce through
 * sky bonus hoops; duos volley back and forth over the center court net for Co-op Rally streaks.
 */
internal class BalloonVolleyLogic(
    private val playerCount: Int = 1,
    difficulty: GameDifficulty = GameDifficulty.MEDIUM,
) {
    private val gravityPx: Float = when (difficulty) {
        GameDifficulty.EASY -> 340f
        GameDifficulty.MEDIUM -> 400f
        GameDifficulty.HARD -> 470f
    }
    private val hitReachPx: Float = when (difficulty) {
        GameDifficulty.EASY -> 82f
        GameDifficulty.MEDIUM -> 68f
        GameDifficulty.HARD -> 54f
    }
    private val targetCountBase: Int = when (difficulty) {
        GameDifficulty.EASY -> 1
        GameDifficulty.MEDIUM -> 2
        GameDifficulty.HARD -> 2
    }

    private val _balloons = mutableListOf<VolleyBalloon>()
    private val _events = mutableListOf<VolleyEvent>()
    private var nextId = 1
    private var cleanForHeal = 0

    var elapsedMs = 0L
        private set
    var hoopX = 960f
        private set
    val hoopY = 300f
    val hoopRadius = 118f
    var collisions = 0
        private set
    var streak = 0
        private set
    var bestStreak = 0
        private set
    var volleysCount = 0
        private set

    val balloons: List<VolleyBalloon> get() = _balloons
    val events: List<VolleyEvent> get() = _events

    fun advance(dtMs: Long, poses: Map<Int, MotionPose>): IntArray {
        _events.clear()
        val count = playerCount.coerceIn(1, 2)
        val gained = IntArray(count)
        val clampedDt = dtMs.coerceAtLeast(0L)
        elapsedMs += clampedDt
        if (clampedDt == 0L) return gained

        val dtSec = (clampedDt / 1000f).coerceIn(0.008f, 0.15f)
        hoopX = 960f + sin(elapsedMs / 1_450.0).toFloat() * 440f

        val maxDesired = if (elapsedMs > 22_000L) minOf(3, targetCountBase + 1) else targetCountBase
        if (_balloons.size < maxDesired) {
            spawnBalloon()
        }

        val it = _balloons.listIterator()
        while (it.hasNext()) {
            var b = it.next()
            val cd = (b.cooldownMs - clampedDt).coerceAtLeast(0L)
            val hcd = (b.hoopAwardedCooldownMs - clampedDt).coerceAtLeast(0L)

            var vx = b.vx
            var vy = b.vy + gravityPx * dtSec
            var nx = b.x + vx * dtSec
            var ny = b.y + vy * dtSec

            if (nx < 120f + b.radius) {
                nx = 120f + b.radius
                vx = abs(vx).coerceAtLeast(110f)
            } else if (nx > 1800f - b.radius) {
                nx = 1800f - b.radius
                vx = -abs(vx).coerceAtLeast(110f)
            }
            if (ny < 145f + b.radius) {
                ny = 145f + b.radius
                vy = abs(vy) * 0.6f
            }

            if (ny >= 1030f) {
                it.remove()
                collisions++
                streak = 0
                cleanForHeal = 0
                _events += VolleyEvent(VolleyEventType.FLOOR_POP, 0, nx, 1000f)
                continue
            }

            b = b.copy(x = nx, y = ny, vx = vx, vy = vy, cooldownMs = cd, hoopAwardedCooldownMs = hcd)

            // Solo sky bonus hoop check
            if (count == 1 && b.hoopAwardedCooldownMs == 0L && hypot(b.x - hoopX, b.y - hoopY) <= hoopRadius) {
                gained[0] += 3
                b = b.copy(hoopAwardedCooldownMs = 2_400L)
                _events += VolleyEvent(VolleyEventType.HOOP_BONUS, 0, b.x, b.y, points = 3)
            }

            // Player bounce check (hands, feet, head)
            if (b.cooldownMs == 0L) {
                for (slot in 0 until count) {
                    val pose = poses[slot] ?: continue
                    val headPt = Point(pose.shoulderCenter.x, pose.shoulderCenter.y - pose.torsoHeight * 0.25f)
                    val touchers = pose.limbPoints(true) + headPt
                    if (touchers.any { pt -> hypot(pt.x - b.x, pt.y - b.y) <= b.radius + hitReachPx }) {
                        val isCoopRally = count >= 2 && b.lastHitSlot != -1 && b.lastHitSlot != slot
                        val nextRally = if (isCoopRally) b.rallyCount + 1 else b.rallyCount.coerceAtLeast(1)
                        val crossVx = when {
                            count >= 2 && slot == 0 -> 290f
                            count >= 2 && slot == 1 -> -290f
                            else -> ((b.x - pose.hipCenter.x) * 1.4f + sin(elapsedMs / 300.0).toFloat() * 90f).coerceIn(-340f, 340f)
                        }
                        val nextVy = -(560f + (nextId % 2) * 45f)
                        b = b.copy(
                            vx = crossVx,
                            vy = nextVy,
                            lastHitSlot = slot,
                            rallyCount = nextRally,
                            cooldownMs = 360L,
                        )
                        streak++
                        bestStreak = maxOf(bestStreak, streak)
                        volleysCount++
                        val base = if (b.isRainbow) 3 else 1
                        val bonus = if (isCoopRally) 2 else 0
                        val pts = base + bonus
                        gained[slot] += pts
                        _events += VolleyEvent(
                            type = if (isCoopRally) VolleyEventType.COOP_RALLY else VolleyEventType.BOUNCED,
                            slot = slot,
                            x = b.x,
                            y = b.y,
                            points = pts,
                            rally = nextRally,
                            streak = streak,
                        )
                        if (streak in MILESTONE_STREAKS) {
                            _events += VolleyEvent(VolleyEventType.STREAK_MILESTONE, slot, b.x, b.y, streak = streak)
                        }
                        cleanForHeal++
                        if (cleanForHeal >= HEAL_VOLLEYS && collisions > 0) {
                            collisions--
                            cleanForHeal = 0
                            _events += VolleyEvent(VolleyEventType.HEART_RECOVERED, slot, b.x, b.y)
                        }
                        break
                    }
                }
            }
            it.set(b)
        }
        return gained
    }

    private fun spawnBalloon() {
        val idx = nextId++
        val phase = idx * 1.19
        val isRainbow = idx % 4 == 0
        val startX = if (playerCount >= 2) {
            if (idx % 2 == 0) 560f else 1360f
        } else {
            960f + sin(phase).toFloat() * 380f
        }
        val color = BALLOON_COLORS[idx % BALLOON_COLORS.size]
        _balloons += VolleyBalloon(
            id = idx,
            x = startX.coerceIn(280f, 1640f),
            y = 260f,
            vx = sin(phase * 1.4).toFloat() * 140f,
            vy = -120f,
            radius = if (isRainbow) 70f else 62f,
            color = color,
            isRainbow = isRainbow,
        )
    }

    private companion object {
        const val HEAL_VOLLEYS = 6
        val MILESTONE_STREAKS = setOf(5, 10, 15, 25)
        val BALLOON_COLORS = intArrayOf(
            0xFFF472B6.toInt(),
            0xFF38BDF8.toInt(),
            0xFF4ADE80.toInt(),
            0xFFFACC15.toInt(),
            0xFFFB923C.toInt(),
        )
    }
}
