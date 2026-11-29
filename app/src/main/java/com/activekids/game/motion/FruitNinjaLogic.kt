package com.activekids.game.motion

import com.activekids.settings.AppSettings
import com.activekids.settings.GameDifficulty
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

internal enum class FruitKind(
    val label: String,
    val points: Int,
    val radius: Float,
    val outerColor: Int,
    val innerColor: Int,
) {
    WATERMELON("Watermelon", 1, 76f, 0xFF16A34A.toInt(), 0xFFEF4444.toInt()),
    ORANGE("Tangerine", 1, 62f, 0xFFEA580C.toInt(), 0xFFFB923C.toInt()),
    APPLE("Red Apple", 1, 60f, 0xFFDC2626.toInt(), 0xFFFCA5A5.toInt()),
    STRAWBERRY("Strawberry", 1, 58f, 0xFFE11D48.toInt(), 0xFFFB7185.toInt()),
    KIWI("Kiwi", 1, 58f, 0xFF65A30D.toInt(), 0xFFA3E635.toInt()),
    MANGO("Mango", 2, 64f, 0xFFD97706.toInt(), 0xFFFBBF24.toInt()),
    PINEAPPLE("Pineapple", 2, 72f, 0xFFCA8A04.toInt(), 0xFFFDE047.toInt()),
    FREEZE_BANANA("Freeze Banana", 2, 68f, 0xFF0EA5E9.toInt(), 0xFF7DD3FC.toInt()),
    PINATA("Candy Piñata", 4, 78f, 0xFFEC4899.toInt(), 0xFF22D3EE.toInt()),
    BOMB("Bomb", 0, 62f, 0xFF1E293B.toInt(), 0xFFEF4444.toInt()),
}

internal enum class FruitEventType {
    FRUIT_SLICED,
    POWER_PUNCH,
    COMBO_BONUS,
    FREEZE_ACTIVATED,
    FRENZY_ACTIVATED,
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
    val kind: FruitKind = FruitKind.WATERMELON,
    val cutAngleDeg: Float = 0f,
    val spriteAngleDeg: Float = 0f,
)

internal data class JuiceSplat(
    val x: Float,
    val y: Float,
    val color: Int,
    val radius: Float,
    val angleDeg: Float,
    val variant: Int,
    val lifeMs: Long = 4_500L,
    val maxLifeMs: Long = 4_500L,
)

internal data class SlashFx(
    val x: Float,
    val y: Float,
    val angleDeg: Float,
    val color: Int,
    val isPowerPunch: Boolean,
    val lifeMs: Long = 260L,
    val maxLifeMs: Long = 260L,
)

internal data class BombBlastFx(
    val x: Float,
    val y: Float,
    val lifeMs: Long = 700L,
    val maxLifeMs: Long = 700L,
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
 * Pure physics & slicing logic for Fruit Punch / Fruit Ninja (1–2 Players):
 * 3D fruit varieties launch in parabolic arcs, fast hand swipes unleash Power Punches,
 * rapid slices trigger Fruit Punch combos, Freeze Bananas slow motion, Candy Piñatas burst fruit,
 * and filling the Punch Meter unlocks Bomb-Free Punch Frenzy.
 */
internal class FruitNinjaLogic(
    private val playerCount: Int = 1,
    difficulty: GameDifficulty = GameDifficulty.MEDIUM,
    private val protectionMs: Long = AppSettings().fruitHeartProtectionSeconds * 1000L,
    private val swipeDistance: Float = AppSettings().fruitSwipeDistance,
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
    private val _splats = mutableListOf<JuiceSplat>()
    private val _slashes = mutableListOf<SlashFx>()
    private val _blasts = mutableListOf<BombBlastFx>()
    private val _events = mutableListOf<FruitEvent>()
    private class Swipe {
        var anchor: Point? = null
        var start: Point? = null
        var end: Point? = null
        var dx = 0f
        var dy = 0f
        var speed = 0f
        var sampleMs = 0L
        var lastSliceMs = Long.MIN_VALUE
        var combo = 0

        fun sample(point: Point?, now: Long, minimum: Float) {
            start = null
            end = null
            val from = anchor
            if (point == null || from == null) {
                anchor = point
                sampleMs = now
                combo = 0
                return
            }
            val x = point.x - from.x
            val y = point.y - from.y
            val length = hypot(x, y)
            if (length < minimum) return
            if (x * dx + y * dy <= 0f) combo = 0
            dx = x
            dy = y
            speed = length * 1000f / (now - sampleMs).coerceAtLeast(1)
            start = from
            end = point
            anchor = point
            sampleMs = now
        }
    }

    private val swipes = Array(2) { Array(2) { Swipe() } }

    private var nextId = 1
    private var spawnTimerMs = 0L
    private val cleanForHeal = IntArray(2)
    private val protectedUntilMs = LongArray(2)
    private val mistakesBySlot = IntArray(2)
    fun mistakesFor(slot: Int) = mistakesBySlot[slot]

    var elapsedMs = 0L
        private set
    val collisions get() = mistakesBySlot.sum()
    var streak = 0
        private set
    var bestStreak = 0
        private set
    var slicedCount = 0
        private set
    var powerPunchCount = 0
        private set
    var punchCharge = 0
        private set
    var frenzyMs = 0L
        private set
    var freezeMs = 0L
        private set
    var bombFlashMs = 0L
        private set

    val isFrenzyActive: Boolean get() = frenzyMs > 0L
    val isFreezeActive: Boolean get() = freezeMs > 0L

    val fruits: List<FruitEntity> get() = _fruits
    val halves: List<SlicedHalf> get() = _halves
    val splats: List<JuiceSplat> get() = _splats
    val slashes: List<SlashFx> get() = _slashes
    val blasts: List<BombBlastFx> get() = _blasts
    val events: List<FruitEvent> get() = _events

    fun advance(dtMs: Long, poses: Map<Int, MotionPose>): IntArray {
        _events.clear()
        val count = playerCount.coerceIn(1, 2)
        val gained = IntArray(count)
        val clampedDt = dtMs.coerceAtLeast(0L)
        elapsedMs += clampedDt
        if (bombFlashMs > 0L) bombFlashMs = (bombFlashMs - clampedDt).coerceAtLeast(0L)
        if (clampedDt == 0L) return gained

        if (frenzyMs > 0L) {
            frenzyMs = (frenzyMs - clampedDt).coerceAtLeast(0L)
            punchCharge = if (frenzyMs > 0L) {
                ((frenzyMs * 100L) / FRENZY_DURATION_MS).toInt().coerceIn(0, 100)
            } else {
                0
            }
        }
        if (freezeMs > 0L) {
            freezeMs = (freezeMs - clampedDt).coerceAtLeast(0L)
        }

        val dtSec = (clampedDt / 1000f).coerceIn(0.008f, 0.15f)
        val motionScale = if (freezeMs > 0L) FREEZE_TIME_SCALE else 1.0f
        val fruitDtSec = dtSec * motionScale

        decayVisualFx(clampedDt, dtSec, fruitDtSec)

        // Seed immediate initial fruit wave
        if (_fruits.isEmpty() && nextId == 1) {
            spawnWave()
        }

        val effectiveInterval = if (frenzyMs > 0L) (spawnIntervalMs / 2L).coerceAtLeast(350L) else spawnIntervalMs
        spawnTimerMs += clampedDt
        if (spawnTimerMs >= effectiveInterval) {
            spawnTimerMs -= effectiveInterval
            val maxActive = if (frenzyMs > 0L) MAX_FRUITS + 4 else MAX_FRUITS
            if (_fruits.size < maxActive) {
                spawnWave()
            }
        }

        for (slot in 0 until count) {
            swipes[slot][0].sample(poses[slot]?.left?.hand, elapsedMs, swipeDistance)
            swipes[slot][1].sample(poses[slot]?.right?.hand, elapsedMs, swipeDistance)
        }

        val pendingPinataBursts = mutableListOf<FruitEntity>()
        var triggerFrenzyWave = false

        val fruitIt = _fruits.listIterator()
        while (fruitIt.hasNext()) {
            val f = fruitIt.next()
            val nx = f.x + f.vx * fruitDtSec
            val ny = f.y + f.vy * fruitDtSec
            val nvy = f.vy + GRAVITY * fruitDtSec
            if (ny > 1180f && nvy > 0f) {
                fruitIt.remove()
                continue
            }
            val moved = f.copy(
                x = nx,
                y = ny,
                vy = nvy,
                angleDeg = f.angleDeg + f.spinDegPerSec * fruitDtSec,
            )
            fruitIt.set(moved)

            var sliced = false
            for (slot in 0 until count) {
                for (swipe in swipes[slot]) {
                    val curr = swipe.end ?: continue
                    val prev = swipe.start ?: continue
                    if (moved.kind == FruitKind.BOMB && (isFrenzyActive || elapsedMs < protectedUntilMs[slot])) continue
                    val dist = pointToSegmentDistance(moved.x, moved.y, prev, curr)
                    val hitRadius = if (moved.kind == FruitKind.BOMB) {
                        moved.kind.radius * bombPenaltyRadiusFactor
                    } else {
                        moved.kind.radius + reachBonusPx
                    }
                    if (dist <= hitRadius) {
                        val cutAngleDeg = Math.toDegrees(atan2(swipe.dy.toDouble(), swipe.dx.toDouble())).toFloat()

                        if (moved.kind == FruitKind.BOMB) {
                            mistakesBySlot[slot]++
                            protectedUntilMs[slot] = elapsedMs + protectionMs
                            streak = 0
                            cleanForHeal[slot] = 0
                            swipes[slot].forEach { it.combo = 0 }
                            bombFlashMs = 450L
                            if (!isFrenzyActive) {
                                punchCharge = (punchCharge - 25).coerceAtLeast(0)
                            }
                            if (_blasts.size >= MAX_BLASTS) _blasts.removeAt(0)
                            _blasts += BombBlastFx(moved.x, moved.y)
                            _events += FruitEvent(FruitEventType.BOMB_HIT, slot, moved.kind, moved.x, moved.y)
                        } else {
                            slicedCount++
                            streak++
                            bestStreak = maxOf(bestStreak, streak)
                            val frenzyBonus = if (isFrenzyActive) 1 else 0
                            val pts = moved.kind.points + frenzyBonus
                            gained[slot] += pts
                            _events += FruitEvent(FruitEventType.FRUIT_SLICED, slot, moved.kind, moved.x, moved.y, points = pts)

                            spawnSlicedHalves(moved, cutAngleDeg)
                            spawnJuiceSplat(moved)
                            val isPower = swipe.speed >= POWER_PUNCH_SPEED_PX_SEC
                            spawnSlashFx(moved.x, moved.y, cutAngleDeg, moved.kind.innerColor, isPower)

                            if (isPower) {
                                powerPunchCount++
                                gained[slot] += 1
                                _events += FruitEvent(FruitEventType.POWER_PUNCH, slot, moved.kind, moved.x, moved.y, points = 1)
                            }

                            var extraCharge = 0
                            if (swipe.combo > 0 && elapsedMs - swipe.lastSliceMs <= COMBO_WINDOW_MS) {
                                swipe.combo++
                                val comboN = swipe.combo
                                val bonus = if (comboN >= 3) 3 else 2
                                gained[slot] += bonus
                                extraCharge += 8
                                _events += FruitEvent(
                                    FruitEventType.COMBO_BONUS,
                                    slot,
                                    x = moved.x,
                                    y = moved.y,
                                    points = bonus,
                                    comboCount = comboN,
                                )
                            } else {
                                swipe.combo = 1
                            }
                            swipe.lastSliceMs = elapsedMs

                            if (moved.kind == FruitKind.FREEZE_BANANA) {
                                freezeMs = FREEZE_DURATION_MS
                                _events += FruitEvent(FruitEventType.FREEZE_ACTIVATED, slot, moved.kind, moved.x, moved.y)
                            } else if (moved.kind == FruitKind.PINATA) {
                                collectPinataBurst(moved, pendingPinataBursts)
                            }

                            if (!isFrenzyActive) {
                                val hitCharge = (if (moved.kind == FruitKind.PINATA) 20 else 12) + extraCharge
                                punchCharge = (punchCharge + hitCharge).coerceAtMost(100)
                                if (punchCharge >= 100) {
                                    frenzyMs = FRENZY_DURATION_MS
                                    _events += FruitEvent(FruitEventType.FRENZY_ACTIVATED, slot, x = moved.x, y = moved.y)
                                    triggerFrenzyWave = true
                                }
                            }

                            cleanForHeal[slot]++
                            if (cleanForHeal[slot] >= HEAL_SLICES && mistakesBySlot[slot] > 0) {
                                mistakesBySlot[slot]--
                                cleanForHeal[slot] = 0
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

        if (pendingPinataBursts.isNotEmpty()) {
            _fruits.addAll(pendingPinataBursts)
        }
        if (triggerFrenzyWave) {
            _fruits.removeAll { it.kind == FruitKind.BOMB }
            if (_fruits.size < MAX_FRUITS + 4) spawnWave()
        }

        return gained
    }

    private fun decayVisualFx(clampedDt: Long, dtSec: Float, fruitDtSec: Float) {
        val halfIt = _halves.listIterator()
        while (halfIt.hasNext()) {
            val h = halfIt.next()
            val rem = h.lifeMs - clampedDt
            if (rem <= 0L) {
                halfIt.remove()
            } else {
                halfIt.set(
                    h.copy(
                        x = h.x + h.vx * fruitDtSec,
                        y = h.y + h.vy * fruitDtSec,
                        vy = h.vy + GRAVITY * fruitDtSec,
                        angleDeg = h.angleDeg + h.side * 220f * fruitDtSec,
                        lifeMs = rem,
                    ),
                )
            }
        }

        val splatIt = _splats.listIterator()
        while (splatIt.hasNext()) {
            val s = splatIt.next()
            val rem = s.lifeMs - clampedDt
            if (rem <= 0L) {
                splatIt.remove()
            } else {
                splatIt.set(s.copy(y = s.y + 8f * dtSec, lifeMs = rem))
            }
        }

        val slashIt = _slashes.listIterator()
        while (slashIt.hasNext()) {
            val sl = slashIt.next()
            val rem = sl.lifeMs - clampedDt
            if (rem <= 0L) slashIt.remove() else slashIt.set(sl.copy(lifeMs = rem))
        }

        val blastIt = _blasts.listIterator()
        while (blastIt.hasNext()) {
            val b = blastIt.next()
            val rem = b.lifeMs - clampedDt
            if (rem <= 0L) blastIt.remove() else blastIt.set(b.copy(lifeMs = rem))
        }
    }

    private fun spawnWave() {
        val frenzy = isFrenzyActive
        val burst = when {
            frenzy -> 2 + (nextId % 2)
            nextId % 3 == 0 -> 2
            else -> 1
        }
        val wavePhase = nextId * 1.13
        repeat(burst) { index ->
            val idx = nextId++
            val phase = wavePhase
            val kind = when {
                !frenzy && idx > 3 && idx % 6 == 0 -> FruitKind.BOMB
                idx % 7 == 0 -> FruitKind.PINATA
                idx % 11 == 0 -> FruitKind.FREEZE_BANANA
                idx % 9 == 0 -> FruitKind.MANGO
                idx % 5 == 0 -> FruitKind.STRAWBERRY
                idx % 4 == 0 -> FruitKind.PINEAPPLE
                idx % 3 == 0 -> FruitKind.WATERMELON
                idx % 2 == 0 -> if (idx % 8 == 2) FruitKind.KIWI else FruitKind.ORANGE
                else -> FruitKind.APPLE
            }
            val spacing = FruitKind.WATERMELON.radius * 2f
            val waveCenter = 420f + absModSin(phase) * 1080f
            val startX = if (kind == FruitKind.BOMB) {
                if (waveCenter < 960f) 1540f else 380f
            } else {
                waveCenter + (index - (burst - 1) / 2f) * spacing
            }
            val targetMidBias = if (kind == FruitKind.BOMB) 0f else (960f - waveCenter) * 0.42f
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

    private fun collectPinataBurst(pinata: FruitEntity, out: MutableList<FruitEntity>) {
        val popKinds = arrayOf(FruitKind.STRAWBERRY, FruitKind.MANGO)
        for (i in popKinds.indices) {
            val side = if (i == 0) -1f else 1f
            out += FruitEntity(
                id = nextId++,
                kind = popKinds[i],
                x = (pinata.x + side * 26f).coerceIn(220f, 1700f),
                y = pinata.y.coerceIn(220f, 920f),
                vx = side * 210f,
                vy = -480f - i * 80f,
                angleDeg = pinata.angleDeg + i * 45f,
                spinDegPerSec = side * 145f,
            )
        }
    }

    private fun spawnSlicedHalves(f: FruitEntity, cutAngleDeg: Float) {
        if (_halves.size > 24) return
        val rad = Math.toRadians(cutAngleDeg.toDouble())
        val nx = -sin(rad).toFloat()
        val ny = cos(rad).toFloat()
        for (side in -1..1 step 2) {
            _halves += SlicedHalf(
                x = f.x + side * nx * 16f,
                y = f.y + side * ny * 16f,
                vx = f.vx + side * nx * 165f + side * 45f,
                vy = f.vy + side * ny * 165f - 85f,
                angleDeg = cutAngleDeg,
                outerColor = f.kind.outerColor,
                innerColor = f.kind.innerColor,
                radius = f.kind.radius,
                side = side,
                kind = f.kind,
                cutAngleDeg = cutAngleDeg,
                spriteAngleDeg = f.angleDeg,
            )
        }
    }

    private fun spawnJuiceSplat(f: FruitEntity) {
        if (_splats.size >= MAX_SPLATS) _splats.removeAt(0)
        _splats += JuiceSplat(
            x = f.x.coerceIn(120f, 1800f),
            y = f.y.coerceIn(180f, 920f),
            color = f.kind.innerColor,
            radius = f.kind.radius * 1.45f,
            angleDeg = ((f.id * 53 + elapsedMs.toInt()) % 360).toFloat(),
            variant = f.id + slicedCount,
        )
    }

    private fun spawnSlashFx(x: Float, y: Float, angleDeg: Float, color: Int, isPowerPunch: Boolean) {
        if (_slashes.size >= MAX_SLASHES) _slashes.removeAt(0)
        _slashes += SlashFx(x = x, y = y, angleDeg = angleDeg, color = color, isPowerPunch = isPowerPunch)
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
        const val MAX_SPLATS = 22
        const val MAX_SLASHES = 12
        const val MAX_BLASTS = 6
        const val COMBO_WINDOW_MS = 420L
        const val HEAL_SLICES = 10
        const val POWER_PUNCH_SPEED_PX_SEC = 1_350f
        const val FRENZY_DURATION_MS = 5_500L
        const val FREEZE_DURATION_MS = 4_500L
        const val FREEZE_TIME_SCALE = 0.52f
    }
}
