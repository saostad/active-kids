package com.activekids.game.bubblepop

import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/** All sizes are in game-space units (see GameSpace); times in milliseconds. */
data class BubblePopConfig(
    val roundMs: Long,
    val countdownMs: Long,
    val spawnPerSecond: Float,
    val bubbleRadius: Float,
    val handRadius: Float,
    val riseMs: Long,
    val players: Int,
    val buttHitsSpiky: Boolean = false,
)

enum class BubbleKind { NORMAL, GOLDEN, RAINBOW, CLUSTER, SPIKY, MINI }

class Bubble(
    val id: Long,
    var x: Float,
    var y: Float,
    val radius: Float,
    val speedPerMs: Float,
    val colorIndex: Int,
    val kind: BubbleKind = BubbleKind.NORMAL,
    val baseX: Float = x,
    val swayPhase: Float = 0f,
    val swayAmp: Float = 0f,
    var ageMs: Long = 0L,
)

class PopEffect(
    val x: Float,
    val y: Float,
    val radius: Float,
    val slot: Int,
    var ageMs: Long = 0,
    val kind: BubbleKind = BubbleKind.NORMAL,
)

data class BubblePopDetail(
    val slot: Int,
    val x: Float,
    val y: Float,
    val points: Int,
    val kind: BubbleKind,
    val streak: Int,
    val triggeredFever: Boolean,
    val byFoot: Boolean = false,
    val byButt: Boolean = false,
)

data class HandPoint(val slot: Int, val x: Float, val y: Float, val isFoot: Boolean = false, val isButt: Boolean = false)

enum class BubblePhase { COUNTDOWN, PLAYING, FINISHED }

sealed interface BubbleEvent {
    data class CountdownTick(val secondsLeft: Int) : BubbleEvent
    data object Go : BubbleEvent
    data class Popped(val slot: Int, val bubbleId: Long) : BubbleEvent
    data object Finished : BubbleEvent
}

/** Bubble Pop rules with no Android dependencies, so they can be unit tested. */
class BubblePopLogic(
    private val config: BubblePopConfig,
    private val width: Float,
    private val height: Float,
    private val random: Random = Random.Default,
) {
    var phase: BubblePhase = if (config.countdownMs > 0) BubblePhase.COUNTDOWN else BubblePhase.PLAYING
        private set
    private var phaseElapsedMs = 0L
    private var spawnCarry = 0f
    private var nextId = 0L
    private var lastTick = Int.MAX_VALUE

    private val _bubbles = mutableListOf<Bubble>()
    val bubbles: List<Bubble> get() = _bubbles
    private val _pops = mutableListOf<PopEffect>()
    val pops: List<PopEffect> get() = _pops
    val scores = IntArray(config.players)
    val streaks = IntArray(config.players)
    var bestStreak = 0
        private set

    var feverRemainingMs = 0L
        private set
    val feverActive: Boolean get() = feverRemainingMs > 0L

    private val _lastPopDetails = mutableListOf<BubblePopDetail>()
    val lastPopDetails: List<BubblePopDetail> get() = _lastPopDetails

    val wave: Int
        get() {
            val frac = if (config.roundMs <= 0L) 0f else phaseElapsedMs.toFloat() / config.roundMs
            return when {
                frac >= 0.72f -> 3
                frac >= 0.38f -> 2
                else -> 1
            }
        }

    val currentStreak: Int get() = streaks.maxOrNull() ?: 0

    val countdownSecondsLeft: Int
        get() = if (phase == BubblePhase.COUNTDOWN) ceil((config.countdownMs - phaseElapsedMs) / 1000.0).toInt() else 0

    val secondsLeft: Int
        get() = when (phase) {
            BubblePhase.COUNTDOWN -> ceil(config.roundMs / 1000.0).toInt()
            BubblePhase.PLAYING -> ceil((config.roundMs - phaseElapsedMs).coerceAtLeast(0) / 1000.0).toInt()
            BubblePhase.FINISHED -> 0
        }

    fun update(dtMs: Long, hands: List<HandPoint>): List<BubbleEvent> {
        val events = mutableListOf<BubbleEvent>()
        _lastPopDetails.clear()
        _pops.forEach { it.ageMs += dtMs }
        _pops.removeAll { it.ageMs > POP_EFFECT_MS }

        when (phase) {
            BubblePhase.COUNTDOWN -> {
                phaseElapsedMs += dtMs
                if (phaseElapsedMs >= config.countdownMs) {
                    phase = BubblePhase.PLAYING
                    phaseElapsedMs = 0
                    events += BubbleEvent.Go
                } else {
                    val left = countdownSecondsLeft
                    if (left < lastTick) {
                        lastTick = left
                        events += BubbleEvent.CountdownTick(left)
                    }
                }
            }
            BubblePhase.PLAYING -> {
                phaseElapsedMs += dtMs
                if (feverRemainingMs > 0L) feverRemainingMs = (feverRemainingMs - dtMs).coerceAtLeast(0L)
                spawn(dtMs)
                move(dtMs)
                collide(hands, events)
                if (phaseElapsedMs >= config.roundMs) {
                    phase = BubblePhase.FINISHED
                    _bubbles.clear()
                    events += BubbleEvent.Finished
                }
            }
            BubblePhase.FINISHED -> Unit
        }
        return events
    }

    private fun spawn(dtMs: Long) {
        val waveBoost = when (wave) {
            3 -> 1.45f
            2 -> 1.18f
            else -> 1f
        } * (if (feverActive) 1.35f else 1f)

        spawnCarry += dtMs * config.spawnPerSecond * waveBoost / 1000f
        while (spawnCarry >= 1f) {
            spawnCarry -= 1f
            val kind = pickBubbleKind()
            val sizeScale = when (kind) {
                BubbleKind.GOLDEN -> 0.78f
                BubbleKind.RAINBOW -> 1.05f
                BubbleKind.CLUSTER -> 1.12f
                BubbleKind.SPIKY -> 0.85f
                else -> 0.85f + 0.35f * random.nextFloat()
            }
            val r = config.bubbleRadius * sizeScale
            val margin = r + 35f
            val x = margin + random.nextFloat() * (width - 2 * margin).coerceAtLeast(0f)
            val speedMult = when (kind) {
                BubbleKind.GOLDEN -> 1.32f
                BubbleKind.RAINBOW -> 1.12f
                BubbleKind.SPIKY -> 0.92f
                else -> 0.88f + 0.28f * random.nextFloat()
            } * (if (wave == 3) 1.15f else 1f)
            val speed = (height + 2 * r) / config.riseMs * speedMult
            val sway = if (nextId < 2L) 0f else 18f + random.nextFloat() * 34f
            _bubbles += Bubble(
                id = nextId++,
                x = x,
                y = height + r,
                radius = r,
                speedPerMs = speed,
                colorIndex = random.nextInt(BUBBLE_COLORS),
                kind = kind,
                baseX = x,
                swayPhase = random.nextFloat() * 6.28f,
                swayAmp = sway,
            )
        }
    }

    private fun pickBubbleKind(): BubbleKind {
        // Keep the opening two bubbles classic so rounds start gently and tests stay deterministic.
        if (nextId < 2L) return BubbleKind.NORMAL
        val roll = random.nextFloat()
        return when {
            roll < 0.08f -> BubbleKind.RAINBOW
            roll < 0.20f -> BubbleKind.GOLDEN
            roll < 0.30f -> BubbleKind.CLUSTER
            wave >= 2 && roll < 0.42f -> BubbleKind.SPIKY
            else -> BubbleKind.NORMAL
        }
    }

    private fun move(dtMs: Long) {
        _bubbles.forEach { b ->
            b.ageMs += dtMs
            b.y -= b.speedPerMs * dtMs
            if (b.swayAmp > 0f) {
                val targetX = b.baseX + sin(b.swayPhase + b.ageMs / 650f) * b.swayAmp
                b.x = targetX.coerceIn(b.radius + 12f, (width - b.radius - 12f).coerceAtLeast(b.radius + 12f))
            }
        }
        _bubbles.removeAll { it.y + it.radius < 0 }
    }

    private fun collide(hands: List<HandPoint>, events: MutableList<BubbleEvent>) {
        for (hand in hands) {
            if (hand.slot !in scores.indices) continue
            // Match the painter’s order when several bubbles overlap under one hand.
            val hit = _bubbles.lastOrNull {
                !(hand.isFoot && it.kind == BubbleKind.SPIKY && it.y > height - it.radius) &&
                    !(hand.isButt && it.kind == BubbleKind.SPIKY && !config.buttHitsSpiky) &&
                    hypot(it.x - hand.x, it.y - hand.y) < it.radius + config.handRadius
            } ?: continue
            _bubbles.remove(hit)

            if (hit.kind == BubbleKind.SPIKY) {
                streaks[hand.slot] = 0
                _pops += PopEffect(hit.x, hit.y, hit.radius, hand.slot, kind = hit.kind)
                _lastPopDetails += BubblePopDetail(
                    hand.slot, hit.x, hit.y, 0, hit.kind, 0, false,
                    byFoot = hand.isFoot, byButt = hand.isButt,
                )
                events += BubbleEvent.Popped(hand.slot, hit.id)
                continue
            }

            streaks[hand.slot]++
            bestStreak = maxOf(bestStreak, streaks[hand.slot])
            val comboBonus = when {
                streaks[hand.slot] >= 8 -> 2
                streaks[hand.slot] >= 4 -> 1
                else -> 0
            }
            val basePts = when (hit.kind) {
                BubbleKind.GOLDEN -> 3
                BubbleKind.RAINBOW -> 2
                BubbleKind.CLUSTER -> 2
                BubbleKind.MINI -> 1
                BubbleKind.NORMAL -> 1
                BubbleKind.SPIKY -> 0
            }
            val feverMult = if (feverActive) 2 else 1
            val earned = (basePts + comboBonus) * feverMult
            scores[hand.slot] += earned

            var triggeredFever = false
            if (hit.kind == BubbleKind.RAINBOW) {
                feverRemainingMs = FEVER_DURATION_MS
                triggeredFever = true
            }
            if (hit.kind == BubbleKind.CLUSTER) {
                spawnClusterMinis(hit)
            }

            _pops += PopEffect(hit.x, hit.y, hit.radius, hand.slot, kind = hit.kind)
            _lastPopDetails += BubblePopDetail(
                slot = hand.slot,
                x = hit.x,
                y = hit.y,
                points = earned,
                kind = hit.kind,
                streak = streaks[hand.slot],
                triggeredFever = triggeredFever,
                byFoot = hand.isFoot,
                byButt = hand.isButt,
            )
            events += BubbleEvent.Popped(hand.slot, hit.id)
        }
    }

    private fun spawnClusterMinis(parent: Bubble) {
        val miniR = (parent.radius * 0.56f).coerceAtLeast(32f)
        for (i in -1..1) {
            val mx = (parent.x + i * miniR * 1.9f).coerceIn(miniR + 20f, width - miniR - 20f)
            val my = (parent.y - 25f - kotlin.math.abs(i) * 20f).coerceIn(220f, height - miniR)
            _bubbles += Bubble(
                id = nextId++,
                x = mx,
                y = my,
                radius = miniR,
                speedPerMs = parent.speedPerMs * 1.12f,
                colorIndex = (parent.colorIndex + i + 1).mod(BUBBLE_COLORS),
                kind = BubbleKind.MINI,
                baseX = mx,
                swayPhase = i * 1.4f,
                swayAmp = 14f,
            )
        }
    }

    companion object {
        const val POP_EFFECT_MS = 350L
        const val BUBBLE_COLORS = 6
        const val FEVER_DURATION_MS = 6500L
    }
}
