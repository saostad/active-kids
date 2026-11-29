package com.activekids.game.motion

import com.activekids.settings.GameDifficulty
import kotlin.math.hypot
import kotlin.math.sin

internal enum class FruitKind(
    val label: String,
    val points: Int,
    val radius: Float,
    val outerColor: Int,
    val innerColor: Int,
) {
    WATERMELON("Watermelon", 1, 74f, 0xFF16A34A.toInt(), 0xFFEF4444.toInt()),
    ORANGE("Orange", 1, 60f, 0xFFEA580C.toInt(), 0xFFFDBA74.toInt()),
    APPLE("Apple", 1, 56f, 0xFFDC2626.toInt(), 0xFFFEF3C7.toInt()),
    PINEAPPLE("Pineapple", 2, 68f, 0xFFCA8A04.toInt(), 0xFFFEF08A.toInt()),
    PINATA("Candy Piñata", 4, 76f, 0xFFEC4899.toInt(), 0xFF22D3EE.toInt()),
    BOMB("Bomb", 0, 62f, 0xFF1E293B.toInt(), 0xFFEF4444.toInt()),
}

internal enum class FruitEventType {
    FRUIT_SLICED,
    COMBO_BONUS,
    BOMB_HIT,
    HEART_RECOVERED,
}

internal data class FruitEntity(
    val id: Int,
    val kind: FruitKind,
    val x: Float,
    val y: Float,
    val vx: Float,
    val vy: Float,
    val angleDeg: Float = 0f,
    val spinDegPerSec: Float = 90f,
)

internal data class SlicedHalf(
    val x: Float,
    val y: Float,
    val vx: Float,
    val vy: Float,
    val angleDeg: Float,
    val outerColor: Int,
    val innerColor: Int,
    val radius: Float,
    val side: Int,
    val lifeMs: Long = 950L,
)

internal data class FruitEvent(
    val type: FruitEventType,
    val slot: Int = 0,
    val kind: FruitKind? = null,
    val x: Float = 960f,
    val y: Float = 540f,
    val points: Int = 0,
    val comboCount: Int = 0,
)

/**
 * Pure physics & slicing logic for Fruit Ninja / Fruit Punch (1–2 Players):
 * fruits launch in high parabolic arcs from the bottom; fast katana swipes or punches slice
 * multiple fruits in quick succession for Fruit Punch combos while dodging bombs.
 */
internal class FruitNinjaLogic(
    private val playerCount: Int = 1,
    difficulty: GameDifficulty = GameDifficulty.MEDIUM,
) {
    private val spawnIntervalMs: Long = when (difficulty) {
        GameDifficulty.EASY -> 1_350L
        GameDifficulty.MEDIUM -> 1_050L
        GameDifficulty.HARD -> 820L
    }
    private val reachBonusPx: Float = when (difficulty) {
        GameDifficulty.EASY -> 52f
        GameDifficulty.MEDIUM -> 40f
        GameDifficulty.HARD -> 30f
    }
    private val bombPenaltyRadiusFactor: Float = when (difficulty) {
        GameDifficulty.EASY -> 0.78f
        GameDifficulty.MEDIUM -> 0.88f
        GameDifficulty.HARD -> 0.98f
    }

    private val _fruits = mutableListOf<FruitEntity>()
    private val _halves = mutableListOf<SlicedHalf>()
    private val _events = mutableListOf<FruitEvent>()
    private val prevHands = Array(2) { arrayOfNulls<Point>(2) }
    private val lastSliceAtMs = LongArray(2) { -10_000L }
    private val comboCountInWindow = IntArray(2)

    private var nextId = 1
    private var spawnTimerMs = 850L
    private var cleanForHeal = 0

    var elapsedMs = 0L
        private set
    var collisions = 0
        private set
    var streak = 0
        private set
    var bestStreak = 0
        private set
    var slicedCount = 0
        private set
    var bombFlashMs = 0L
        private set

    val fruits: List<FruitEntity> get() = _fruits
    val halves: List<SlicedHalf> get() = _halves
    val events: List<FruitEvent> get() = _events

    fun advance(dtMs: Long, poses: Map<Int, MotionPose>): IntArray {
        _events.clear()
        val count = playerCount.coerceIn(1, 2)
        val gained = IntArray(count)
        val clampedDt = dtMs.coerceAtLeast(0L)
        elapsedMs += clampedDt
        if (bombFlashMs > 0L) bombFlashMs = (bombFlashMs - clampedDt).coerceAtLeast(0L)
        if (clampedDt == 0L) return gained

        val dtSec = (clampedDt / 1000f).coerceIn(0.008f, 0.15f)

        // Advance flying split fruit halves
        val halfIt = _halves.listIterator()
        while (halfIt.hasNext()) {
            val h = halfIt.next()
            val rem = h.lifeMs - clampedDt
            if (rem <= 0L) {
                halfIt.remove()
            } else {
                halfIt.set(
                    h.copy(
                        x = h.x + h.vx * dtSec,
                        y = h.y + h.vy * dtSec,
                        vy = h.vy + GRAVITY * dtSec,
                        angleDeg = h.angleDeg + h.side * 220f * dtSec,
                        lifeMs = rem,
                    ),
                )
            }
        }

        // Seed immediate initial fruit wave
        if (_fruits.isEmpty() && nextId == 1) {
            spawnWave()
        }

        spawnTimerMs += clampedDt
        if (spawnTimerMs >= spawnIntervalMs) {
            spawnTimerMs -= spawnIntervalMs
            if (_fruits.size < MAX_FRUITS) {
                spawnWave()
            }
        }

        val fruitIt = _fruits.listIterator()
        while (fruitIt.hasNext()) {
            val f = fruitIt.next()
            val nx = f.x + f.vx * dtSec
            val ny = f.y + f.vy * dtSec
            val nvy = f.vy + GRAVITY * dtSec
            if (ny > 1180f && nvy > 0f) {
                fruitIt.remove()
                continue
            }
            val moved = f.copy(
                x = nx,
                y = ny,
                vy = nvy,
                angleDeg = f.angleDeg + f.spinDegPerSec * dtSec,
            )
            fruitIt.set(moved)

            var sliced = false
            for (slot in 0 until count) {
                val pose = poses[slot] ?: continue
                val hands = arrayOf(pose.left.hand, pose.right.hand)
                for (handIdx in 0..1) {
                    val curr = hands[handIdx] ?: continue
                    val prev = prevHands[slot][handIdx] ?: curr
                    val dist = pointToSegmentDistance(moved.x, moved.y, prev, curr)
                    val hitRadius = if (moved.kind == FruitKind.BOMB) {
                        moved.kind.radius * bombPenaltyRadiusFactor
                    } else {
                        moved.kind.radius + reachBonusPx
                    }
                    if (dist <= hitRadius) {
                        if (moved.kind == FruitKind.BOMB) {
                            collisions++
                            streak = 0
                            cleanForHeal = 0
                            comboCountInWindow[slot] = 0
                            bombFlashMs = 450L
                            _events += FruitEvent(FruitEventType.BOMB_HIT, slot, moved.kind, moved.x, moved.y)
                        } else {
                            slicedCount++
                            streak++
                            bestStreak = maxOf(bestStreak, streak)
                            val pts = moved.kind.points
                            gained[slot] += pts
                            _events += FruitEvent(FruitEventType.FRUIT_SLICED, slot, moved.kind, moved.x, moved.y, points = pts)
                            spawnSlicedHalves(moved)

                            if (elapsedMs - lastSliceAtMs[slot] <= COMBO_WINDOW_MS) {
                                comboCountInWindow[slot]++
                                val comboN = comboCountInWindow[slot]
                                val bonus = if (comboN >= 3) 3 else 2
                                gained[slot] += bonus
                                _events += FruitEvent(
                                    FruitEventType.COMBO_BONUS,
                                    slot,
                                    x = moved.x,
                                    y = moved.y,
                                    points = bonus,
                                    comboCount = comboN,
                                )
                            } else {
                                comboCountInWindow[slot] = 1
                            }
                            lastSliceAtMs[slot] = elapsedMs

                            cleanForHeal++
                            if (cleanForHeal >= HEAL_SLICES && collisions > 0) {
                                collisions--
                                cleanForHeal = 0
                                _events += FruitEvent(FruitEventType.HEART_RECOVERED, slot, x = moved.x, y = moved.y)
                            }
                        }
                        sliced = true
                        break
                    }
                }
                if (sliced) break
            }
            if (sliced) {
                fruitIt.remove()
            }
        }

        for (slot in 0 until count) {
            val pose = poses[slot]
            prevHands[slot][0] = pose?.left?.hand
            prevHands[slot][1] = pose?.right?.hand
        }
        return gained
    }

    private fun spawnWave() {
        val burst = if (nextId % 3 == 0) 2 else 1
        repeat(burst) {
            val idx = nextId++
            val phase = idx * 1.13
            val kind = when {
                idx > 3 && idx % 6 == 0 -> FruitKind.BOMB
                idx % 7 == 0 -> FruitKind.PINATA
                idx % 4 == 0 -> FruitKind.PINEAPPLE
                idx % 3 == 0 -> FruitKind.WATERMELON
                idx % 2 == 0 -> FruitKind.ORANGE
                else -> FruitKind.APPLE
            }
            val startX = (420f + absModSin(phase) * 1080f).coerceIn(320f, 1600f)
            val targetMidBias = (960f - startX) * 0.42f
            val vx = targetMidBias + sin(phase * 1.7).toFloat() * 140f
            val vy = -(780f + absModSin(phase * 2.1) * 190f)
            val spin = if (idx % 2 == 0) 115f else -115f
            _fruits += FruitEntity(
                id = idx,
                kind = kind,
                x = startX,
                y = 1040f,
                vx = vx,
                vy = vy,
                angleDeg = (idx * 27f) % 360f,
                spinDegPerSec = spin,
            )
        }
    }

    private fun spawnSlicedHalves(f: FruitEntity) {
        if (_halves.size > 24) return
        for (side in -1..1 step 2) {
            _halves += SlicedHalf(
                x = f.x + side * 14f,
                y = f.y,
                vx = f.vx + side * 155f,
                vy = f.vy - 90f,
                angleDeg = f.angleDeg,
                outerColor = f.kind.outerColor,
                innerColor = f.kind.innerColor,
                radius = f.kind.radius,
                side = side,
            )
        }
    }

    private fun absModSin(x: Double): Float {
        val s = sin(x).toFloat()
        return if (s < 0f) -s else s
    }

    private fun pointToSegmentDistance(px: Float, py: Float, a: Point, b: Point): Float {
        val abx = b.x - a.x
        val aby = b.y - a.y
        val lenSq = abx * abx + aby * aby
        if (lenSq <= 0.001f) return hypot(px - a.x, py - a.y)
        val t = (((px - a.x) * abx + (py - a.y) * aby) / lenSq).coerceIn(0f, 1f)
        val projX = a.x + t * abx
        val projY = a.y + t * aby
        return hypot(px - projX, py - projY)
    }

    private companion object {
        const val GRAVITY = 680f
        const val MAX_FRUITS = 7
        const val COMBO_WINDOW_MS = 420L
        const val HEAL_SLICES = 10
    }
}
