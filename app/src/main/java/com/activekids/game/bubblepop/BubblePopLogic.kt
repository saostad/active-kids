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
    val motionPercent: Int = com.activekids.settings.DEFAULT_BUBBLE_MOTION_PERCENT,
    val friendPercent: Int = com.activekids.settings.DEFAULT_BUBBLE_FRIEND_PERCENT,
    val handTargets: Boolean = true,
    val pearls: Boolean = false,
)

enum class BubbleKind { NORMAL, GOLDEN, RAINBOW, CLUSTER, SPIKY, MINI }

class Bubble(
    val id: Long,
    var x: Float,
    var y: Float,
    val radius: Float,
    val speedPerMs: Float,
    val colorIndex: Int,
    var kind: BubbleKind = BubbleKind.NORMAL,
    val baseX: Float = x,
    val swayPhase: Float = 0f,
    val swayAmp: Float = 0f,
    var ageMs: Long = 0L,
    val drift: Float = 0f,
    val sideEntry: Boolean = false,
) {
    var partner: Bubble? = null
    val startY = y
    var previousX = x
    var previousY = y
}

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

data class HandPoint(
    val slot: Int, val x: Float, val y: Float, val isFoot: Boolean = false, val isButt: Boolean = false,
    val right: Boolean = false, val trackId: Int = slot,
) {
    // Left/right hands, left/right feet and hip centre keep their own history across occlusions.
    internal val index get() = slot * LIMBS + when {
        isButt -> 4
        isFoot -> if (right) 3 else 2
        else -> if (right) 1 else 0
    }
    companion object { const val LIMBS = 5 }
}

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
    private var spawnOrder = 0
    private var lastTick = Int.MAX_VALUE
    private val previous = arrayOfNulls<HandPoint>(config.players * HandPoint.LIMBS)
    private val anchor = arrayOfNulls<HandPoint>(previous.size)
    private val visible = BooleanArray(previous.size)
    private val minTravel = config.handRadius * config.motionPercent / 100f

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

    fun update(dtMs: Long, hands: List<HandPoint>, activePlayers: Int = 1): List<BubbleEvent> {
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
                spawn(dtMs, activePlayers.coerceIn(1, config.players))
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

    private fun spawn(dtMs: Long, lanes: Int) {
        val waveBoost = when (wave) {
            3 -> 1.45f
            2 -> 1.18f
            else -> 1f
        } * (if (feverActive) 1.35f else 1f)

        val teamRate = config.spawnPerSecond * (1 + (lanes - 1) * config.friendPercent / 100f)
        val rate = minOf(teamRate, com.activekids.settings.SettingSpecs.bubblesPerSecond.max)
        spawnCarry += dtMs * rate * waveBoost / 1000f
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
            val field = (width - 2 * margin).coerceAtLeast(0f)
            val span = field / lanes
            val lane = random.nextFloat()
            // The second tide crosses the lagoon. The last alternates vents near
            // the centre and fans outward. Each bubble keeps its path at a wave change.
            // Send safe targets across the upper body as well. Foot and hip
            // rounds keep every target on a route that passes through their reach.
            val across = config.handTargets && wave == 2 && kind != BubbleKind.SPIKY &&
                (spawnOrder / lanes + spawnOrder % lanes) % 2 == 0
            val fromLeft = if (across) spawnOrder / 2 % 2 == 0 else spawnOrder / lanes % 2 == 0
            val laneStart = margin + span * (spawnOrder++ % lanes)
            val start = when (wave) {
                2 -> lane * 0.24f
                3 -> 0.32f + lane * 0.18f
                else -> lane
            }
            val x = if (across) (if (fromLeft) -r else width + r)
                else laneStart + span * (if (wave == 1 || fromLeft) start else 1f - start)
            val drift = when {
                across -> (if (fromLeft) 1 else -1) * (width + 2 * r)
                wave == 2 -> (if (fromLeft) 1 else -1) * span * (1f - 2 * start)
                wave == 3 -> (if (fromLeft) -1 else 1) * span * (start - lane * 0.22f)
                else -> 0f
            }
            val speedMult = when (kind) {
                BubbleKind.GOLDEN -> 1.32f
                BubbleKind.RAINBOW -> 1.12f
                BubbleKind.SPIKY -> 0.92f
                else -> 0.88f + 0.28f * random.nextFloat()
            } * (if (wave == 3) 1.15f else 1f)
            val originY = if (across) height * (0.64f + lane * .19f) else height + r
            val speed = (originY + r) / config.riseMs * speedMult
            val sway = if (nextId < 2L) 0f else 18f + random.nextFloat() * 34f
            val first = Bubble(
                id = nextId++,
                x = x,
                y = originY,
                radius = r,
                speedPerMs = speed,
                colorIndex = random.nextInt(BUBBLE_COLORS),
                kind = kind,
                baseX = x,
                swayPhase = random.nextFloat() * 6.28f,
                swayAmp = sway,
                drift = drift,
                sideEntry = across,
            )
            _bubbles += first
            if (config.pearls && kind == BubbleKind.NORMAL && !across) {
                // Keep the pair together even in a cross-current. Two bubbles use two spawn slots.
                val offset = minOf(span, 2 * (r + config.handRadius))
                val pairX = if (x < laneStart + span / 2) x + offset else x - offset
                val twin = Bubble(nextId++, pairX.coerceIn(margin, width - margin), originY, r, speed,
                    first.colorIndex, swayPhase = first.swayPhase, swayAmp = sway, drift = drift)
                first.partner = twin
                twin.partner = first
                _bubbles += twin
                spawnCarry -= 1f
            }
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
            b.previousX = b.x
            b.previousY = b.y
            b.ageMs += dtMs
            b.y -= b.speedPerMs * dtMs
            if (b.swayAmp > 0f || b.drift != 0f) {
                val progress = (b.startY - b.y) / (b.startY + b.radius)
                val targetX = b.baseX + b.drift * progress + sin(b.swayPhase + b.ageMs / 650f) * b.swayAmp
                b.x = if (b.sideEntry) targetX
                    else targetX.coerceIn(b.radius + 12f, (width - b.radius - 12f).coerceAtLeast(b.radius + 12f))
            }
        }
        _bubbles.removeAll { it.y + it.radius < 0 }
    }

    private fun collide(hands: List<HandPoint>, events: MutableList<BubbleEvent>) {
        visible.fill(false)
        for (hand in hands) {
            if (hand.slot !in scores.indices || !hand.x.isFinite() || !hand.y.isFinite()) continue
            val index = hand.index
            visible[index] = true
            val from = previous[index]?.takeIf { it.trackId == hand.trackId }
            previous[index] = hand
            val start = anchor[index]
            val moved = from == null || start == null || hypot(hand.x - start.x, hand.y - start.y) >= minTravel
            if (moved) anchor[index] = hand
            // Match the painter’s order when several bubbles overlap under one hand.
            val hit = _bubbles.lastOrNull {
                (moved || it.kind == BubbleKind.SPIKY) &&
                !(hand.isFoot && it.kind == BubbleKind.SPIKY && it.y > height - it.radius) &&
                    !(hand.isButt && it.kind == BubbleKind.SPIKY && !config.buttHitsSpiky) &&
                    touches(it, from, hand)
            } ?: continue
            _bubbles.remove(hit)
            hit.partner?.let { other ->
                other.partner = null
                hit.partner = null
                other.kind = BubbleKind.GOLDEN
            }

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
        for (index in previous.indices) if (!visible[index]) {
            previous[index] = null
            anchor[index] = null
        }
    }

    /** Closest point of the limb's path relative to the moving bubble during this tick. */
    private fun touches(b: Bubble, from: HandPoint?, hand: HandPoint): Boolean {
        val reach = b.radius + config.handRadius
        val x = hand.x - b.x
        val y = hand.y - b.y
        if (x * x + y * y < reach * reach) return true
        if (from == null || b.ageMs == 0L) return false
        val dx = from.x - b.previousX - x
        val dy = from.y - b.previousY - y
        val distance2 = dx * dx + dy * dy
        if (distance2 == 0f) return false
        val t = (-(x * dx + y * dy) / distance2).coerceIn(0f, 1f)
        val nearX = x + t * dx
        val nearY = y + t * dy
        return nearX * nearX + nearY * nearY < reach * reach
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
