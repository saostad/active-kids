package com.activekids.game.motion

import com.activekids.settings.GameDifficulty
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

internal enum class ReefItemKind {
    PEARL,
    GOLDEN_CLAM,
    JELLYFISH,
}

internal enum class ReefEventType {
    PEARL_COLLECTED,
    CLAM_COLLECTED,
    JELLY_ZAP,
    HEART_RECOVERED,
    STREAK_MILESTONE,
}

internal data class ReefItem(
    val id: Int,
    val kind: ReefItemKind,
    val x: Float,
    val y: Float,
    val vx: Float,
    val vy: Float,
    val radius: Float,
    val phase: Float,
)

internal data class ReefEvent(
    val type: ReefEventType,
    val slot: Int = 0,
    val x: Float = 960f,
    val y: Float = 540f,
    val points: Int = 0,
    val streak: Int = 0,
)

/**
 * Pure game logic for Reef Dive (1–2 Players): swim hands across the sunlit coral reef to gather
 * drifting pearls and golden clams while avoiding pulsing jellyfish.
 */
internal class ReefDiveLogic(
    private val playerCount: Int = 1,
    difficulty: GameDifficulty = GameDifficulty.MEDIUM,
) {
    private val spawnIntervalMs: Long = when (difficulty) {
        GameDifficulty.EASY -> 1_350L
        GameDifficulty.MEDIUM -> 1_100L
        GameDifficulty.HARD -> 900L
    }
    private val collectReachPx: Float = when (difficulty) {
        GameDifficulty.EASY -> 112f
        GameDifficulty.MEDIUM -> 90f
        GameDifficulty.HARD -> 74f
    }
    private val jellyGraceMs: Long = 1_400L

    private val _items = mutableListOf<ReefItem>()
    private val _events = mutableListOf<ReefEvent>()
    private val zapGraceMs = LongArray(2)
    private var nextId = 1
    private var spawnTimerMs = 950L
    private var cleanForHeal = 0

    var elapsedMs = 0L
        private set
    var collisions = 0
        private set
    var streak = 0
        private set
    var bestStreak = 0
        private set
    var treasuresCollected = 0
        private set
    var pearlsCollected = 0
        private set
    var clamsCollected = 0
        private set
    var zapFlashMs = 0L
        private set
    var clamFlashMs = 0L
        private set
    var depthM = 8
        private set

    val items: List<ReefItem> get() = _items
    val events: List<ReefEvent> get() = _events

    fun advance(dtMs: Long, poses: Map<Int, MotionPose>): IntArray {
        _events.clear()
        val count = playerCount.coerceIn(1, 2)
        val gained = IntArray(count)
        val clampedDt = dtMs.coerceAtLeast(0L)
        elapsedMs += clampedDt
        if (clampedDt == 0L) return gained

        if (zapFlashMs > 0L) zapFlashMs = (zapFlashMs - clampedDt).coerceAtLeast(0L)
        if (clamFlashMs > 0L) clamFlashMs = (clamFlashMs - clampedDt).coerceAtLeast(0L)
        depthM = (8 + (elapsedMs / 3_500L).toInt().coerceAtMost(7) + (sin(elapsedMs / 2_400.0) * 1.5).toInt())
            .coerceIn(6, 20)

        val dtSec = (clampedDt / 1000f).coerceIn(0.008f, 0.15f)
        for (i in 0 until count) {
            if (zapGraceMs[i] > 0L) zapGraceMs[i] = (zapGraceMs[i] - clampedDt).coerceAtLeast(0L)
        }

        // Seed starting pearls immediately on frame 1 so kids see targets right away
        if (_items.isEmpty() && nextId == 1) {
            spawnItem(initial = true)
            spawnItem(initial = true)
        }

        spawnTimerMs += clampedDt
        if (spawnTimerMs >= spawnIntervalMs) {
            spawnTimerMs -= spawnIntervalMs
            if (_items.size < MAX_ITEMS) {
                spawnItem(initial = false)
            }
        }

        val iterator = _items.listIterator()
        while (iterator.hasNext()) {
            val item = iterator.next()
            val wobbleY = sin(elapsedMs / 520.0 + item.phase).toFloat() * 34f * dtSec
            val nx = item.x + item.vx * dtSec
            val ny = (item.y + item.vy * dtSec + wobbleY)
            if (nx < -140f || nx > 2060f || ny < -140f || ny > 1220f) {
                iterator.remove()
                continue
            }
            val moved = item.copy(x = nx, y = ny)
            iterator.set(moved)

            var consumed = false
            for (slot in 0 until count) {
                val pose = poses[slot] ?: continue
                val hands = pose.handPoints()
                val hitThreshold = if (moved.kind == ReefItemKind.JELLYFISH) {
                    moved.radius + 26f
                } else {
                    moved.radius + collectReachPx * 0.55f
                }
                val touched = hands.any { h -> hypot(h.x - moved.x, h.y - moved.y) <= hitThreshold }
                if (!touched) continue

                if (moved.kind == ReefItemKind.JELLYFISH) {
                    if (zapGraceMs[slot] == 0L) {
                        zapGraceMs[slot] = jellyGraceMs
                        zapFlashMs = 420L
                        collisions++
                        streak = 0
                        cleanForHeal = 0
                        _events += ReefEvent(ReefEventType.JELLY_ZAP, slot, moved.x, moved.y)
                        consumed = true
                        break
                    }
                } else {
                    streak++
                    bestStreak = maxOf(bestStreak, streak)
                    treasuresCollected++
                    if (moved.kind == ReefItemKind.GOLDEN_CLAM) {
                        clamsCollected++
                        clamFlashMs = 380L
                    } else {
                        pearlsCollected++
                    }
                    val base = if (moved.kind == ReefItemKind.GOLDEN_CLAM) 3 else 1
                    val pts = base + if (streak >= 5) 1 else 0
                    gained[slot] += pts
                    _events += ReefEvent(
                        type = if (moved.kind == ReefItemKind.GOLDEN_CLAM) {
                            ReefEventType.CLAM_COLLECTED
                        } else {
                            ReefEventType.PEARL_COLLECTED
                        },
                        slot = slot,
                        x = moved.x,
                        y = moved.y,
                        points = pts,
                        streak = streak,
                    )
                    if (streak in MILESTONE_STREAKS) {
                        _events += ReefEvent(ReefEventType.STREAK_MILESTONE, slot, moved.x, moved.y, streak = streak)
                    }
                    cleanForHeal++
                    if (cleanForHeal >= HEAL_STREAK && collisions > 0) {
                        collisions--
                        cleanForHeal = 0
                        _events += ReefEvent(ReefEventType.HEART_RECOVERED, slot, moved.x, moved.y)
                    }
                    consumed = true
                    break
                }
            }
            if (consumed) {
                iterator.remove()
            }
        }
        return gained
    }

    private fun spawnItem(initial: Boolean) {
        val index = nextId++
        val kind = when {
            !initial && index % 5 == 0 -> ReefItemKind.JELLYFISH
            index % 4 == 0 -> ReefItemKind.GOLDEN_CLAM
            else -> ReefItemKind.PEARL
        }
        val phase = index * 1.17f
        val fromLeft = index % 2 == 0
        val startX = when {
            initial -> 560f + ((index * 310) % 800)
            kind == ReefItemKind.JELLYFISH -> 260f + abs(sin(phase)) * 1400f
            fromLeft -> 120f
            else -> 1800f
        }
        val startY = when {
            kind == ReefItemKind.JELLYFISH -> 980f
            else -> 280f + (0.5f + 0.5f * cos(phase * 0.9f)) * 520f
        }
        val vx = when (kind) {
            ReefItemKind.JELLYFISH -> sin(phase) * 35f
            else -> (if (fromLeft) 1f else -1f) * (95f + (index % 3) * 28f)
        }
        val vy = when (kind) {
            ReefItemKind.JELLYFISH -> -(105f + (index % 3) * 20f)
            else -> -12f
        }
        val radius = when (kind) {
            ReefItemKind.GOLDEN_CLAM -> 54f
            ReefItemKind.JELLYFISH -> 48f
            ReefItemKind.PEARL -> 44f
        }
        _items += ReefItem(
            id = index,
            kind = kind,
            x = startX,
            y = startY,
            vx = vx,
            vy = vy,
            radius = radius,
            phase = (phase % (2f * PI.toFloat())),
        )
    }

    private companion object {
        const val MAX_ITEMS = 9
        const val HEAL_STREAK = 8
        val MILESTONE_STREAKS = setOf(5, 10, 15, 25)
    }
}
