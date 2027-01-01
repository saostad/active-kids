package com.activekids.game.motion

import com.activekids.game.Chapter
import com.activekids.game.GameKind
import com.activekids.settings.AppSettings
import com.activekids.settings.GameDifficulty
import com.activekids.settings.PearlSettings
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

internal enum class PearlPhase { LOOK, COVER, SHUFFLE, CHOOSE, REVEAL }
internal enum class PearlCue { HIDE, GLIDE, ASK, LOCK, FOUND, MISS }

/** Each move maps the three starting places to their destinations. Opposing cups
 * take different routes across the table. The long move passes behind both neighbours. */
internal enum class PearlMove(val to: IntArray) {
    LEFT(intArrayOf(1, 0, 2)), RIGHT(intArrayOf(0, 2, 1)), CROSS(intArrayOf(2, 1, 0)),
    CLOCKWISE(intArrayOf(1, 2, 0)), COUNTER(intArrayOf(2, 0, 1));

    fun reverses(last: PearlMove) = to.indices.all { to[last.to[it]] == it }

    fun position(from: Int, progress: Float, direction: Int): PearlPlace {
        val travel = to[from] - from
        if (travel == 0) return PearlPlace(from.toFloat(), 0f)
        // Ease into the turn so depth velocity reaches zero at both resting places.
        val theta = PI * progress * progress * (3f - 2f * progress)
        val x = from + travel * (.5f - .5f * cos(theta).toFloat())
        val near = when (this) {
            CLOCKWISE, COUNTER -> if (abs(travel) == 2) -1 else 1
            else -> if (travel < 0) -1 else 1
        }
        return PearlPlace(x, direction * near * sin(theta).toFloat())
    }
}

internal data class PearlPlace(val lane: Float, val depth: Float)

internal class PearlChoice {
    var hover: Int? = null
        private set
    var locked: Int? = null
        private set
    var held = 0L
        private set
    var armed = false
        private set

    fun clear() {
        locked = null
        armed = false
        aim(null)
    }

    private fun aim(lane: Int?) {
        if (lane != hover || lane == null) held = 0L
        hover = lane
    }

    /** A missing wrist is not a lowered hand. Require a fresh reach on each puzzle. */
    fun update(dt: Long, pose: MotionPose?, accepting: Boolean, rules: PearlSettings): Boolean {
        if (locked != null) return false
        if (pose == null || pose.torsoHeight <= 0f || pose.left.hand == null && pose.right.hand == null) {
            aim(null)
            return false
        }
        val line = pose.hipCenter.y - pose.torsoHeight * rules.rise / 100f
        val left = pose.left.hand?.takeIf { it.y <= line }
        val right = pose.right.hand?.takeIf { it.y <= line }
        if (left == null && right == null) {
            armed = true
            aim(null)
            return false
        }
        if (!accepting || !armed) return false
        val hand = if (left == null || right != null && right.y < left.y) checkNotNull(right) else left
        val reach = (hand.x - pose.shoulderCenter.x) / pose.torsoHeight
        val edge = rules.reach / 100f
        aim(when {
            reach < -edge -> 0
            reach > edge -> 2
            else -> 1
        })
        held += dt
        if (held < rules.holdMs) return false
        locked = hover
        return true
    }
}

/** The order array is the single source for rendering and judging. The pearl stays
 * inside the same cup until the reveal, even when all three cups travel together. */
internal class PearlQuest(
    settings: AppSettings, val chapter: Chapter?, private val random: Random = Random.Default,
    private val cue: (PearlCue) -> Unit = {},
) {
    val rules = settings.mechanics.pearl
    val choices = Array(settings.maxPlayers) { PearlChoice() }
    val scores = IntArray(settings.maxPlayers)
    private val order = IntArray(3) { it }
    private val difficulty = settings.difficultyFor(GameKind.PEARL_QUEST.name)
    private val stage = when (chapter) {
        null -> 0
        Chapter.CORAL -> 1
        Chapter.AIRSHIP -> 2
        Chapter.OBSERVATORY -> 3
        else -> error("Unexpected Pearl Quest location")
    }
    private val passMs = passTime(rules, difficulty)
    private val duration = minOf(settings.roundSeconds, rules.roundSeconds) * 1000L
    private val shuffleCount = moveCount(rules, difficulty, stage, duration)
    private var movedPearl = false
    private var pearl = random.nextInt(3)
    val answer get() = order.indexOf(pearl)
    val decoy get() = if (chapter == Chapter.OBSERVATORY) order.indexOf((pearl + 1) % 3) else -1
    var move = PearlMove.LEFT
        private set
    var exchanges = 0
        private set
    private var direction = 1
    var phase = PearlPhase.LOOK
        private set
    var phaseMs = 0L
        private set
    var turn = 1
        private set
    var wins = 0
        private set
    var misses = 0
        private set
    var won = false
        private set
    var streak = 0
        private set
    val length get() = when (phase) {
        PearlPhase.LOOK -> rules.lookMs
        PearlPhase.COVER -> rules.coverMs
        PearlPhase.SHUFFLE -> passMs
        PearlPhase.CHOOSE -> rules.choiceMs
        PearlPhase.REVEAL -> rules.answerMs
    }
    val fraction get() = phaseMs.toFloat() / length

    fun place(lane: Int) = if (phase == PearlPhase.SHUFFLE) move.position(lane, fraction, direction)
        else PearlPlace(lane.toFloat(), 0f)

    fun advance(dtMs: Long, poses: Map<Int, MotionPose>) {
        if (poses.isEmpty()) return
        var left = dtMs
        while (left > 0) {
            val accepting = phase == PearlPhase.CHOOSE
            val step = minOf(left, length - phaseMs)
            val before = phaseMs
            for (i in choices.indices) {
                if (choices[i].update(step, poses[i], accepting, rules)) cue(PearlCue.LOCK)
            }
            phaseMs += step
            left -= step
            // Chime as the prize comes into view, after the rim clears it.
            if (phase == PearlPhase.REVEAL && before < length / 3 && phaseMs >= length / 3) {
                for (i in choices.indices) if (choices[i].locked == answer) scores[i]++
                if (won) {
                    wins++
                    streak++
                } else {
                    misses++
                    streak = 0
                }
                cue(if (won) PearlCue.FOUND else PearlCue.MISS)
            }
            val allLocked = accepting && poses.keys.all { choices[it].locked != null }
            if (phaseMs < length && !allLocked) continue
            phaseMs = 0L
            when (phase) {
                PearlPhase.LOOK -> {
                    phase = PearlPhase.COVER
                }
                PearlPhase.COVER -> {
                    cue(PearlCue.HIDE)
                    shuffle()
                }
                PearlPhase.SHUFFLE -> {
                    val previous = order.copyOf()
                    for (i in order.indices) order[move.to[i]] = previous[i]
                    exchanges++
                    if (exchanges < shuffleCount) shuffle() else {
                        phase = PearlPhase.CHOOSE
                        cue(PearlCue.ASK)
                    }
                }
                PearlPhase.CHOOSE -> {
                    phase = PearlPhase.REVEAL
                    won = choices.any { it.locked == answer }
                }
                PearlPhase.REVEAL -> {
                    turn++
                    exchanges = 0
                    movedPearl = false
                    choices.forEach { it.clear() }
                    pearl = random.nextInt(3)
                    phase = PearlPhase.LOOK
                }
            }
        }
    }

    private fun shuffle() {
        val pool = when (chapter) {
            null -> listOf(PearlMove.LEFT, PearlMove.RIGHT)
            Chapter.CORAL -> listOf(PearlMove.LEFT, PearlMove.RIGHT, PearlMove.CROSS)
            Chapter.AIRSHIP -> listOf(PearlMove.CLOCKWISE, PearlMove.COUNTER, PearlMove.LEFT, PearlMove.RIGHT)
            else -> PearlMove.entries
        }
        val moves = when {
            chapter == Chapter.CORAL && exchanges == 0 && shuffleCount > 1 -> listOf(PearlMove.CROSS)
            chapter == Chapter.AIRSHIP && exchanges == 0 -> listOf(PearlMove.CLOCKWISE, PearlMove.COUNTER)
            exchanges == 0 || chapter == null -> pool
            else -> pool.filterNot { it.reverses(move) }
        }
        // Move the target at least once. Do not require the final answer to move from
        // its original spot, which would let someone solve by excluding one cup.
        move = if (exchanges + 1 == shuffleCount && !movedPearl) {
            moves.filter { it.to[answer] != answer }.random(random)
        } else moves.random(random)
        movedPearl = movedPearl || move.to[answer] != answer
        direction = if (random.nextBoolean()) 1 else -1
        phase = PearlPhase.SHUFFLE
        cue(PearlCue.GLIDE)
    }

    companion object {
        private fun passTime(rules: PearlSettings, difficulty: GameDifficulty) =
            (rules.passMs / difficulty.goalMultiplier).toInt()

        private fun moveCount(rules: PearlSettings, difficulty: GameDifficulty, stage: Int, duration: Long): Int {
            val requested = rules.moves + stage + difficulty.ordinal - GameDifficulty.MEDIUM.ordinal
            // A child needs time to react as well as time to hold the gesture.
            val response = minOf(rules.choiceMs, rules.lookMs + rules.holdMs)
            val free = duration - rules.lookMs - rules.coverMs - rules.answerMs - response
            return minOf(requested, (free / passTime(rules, difficulty)).toInt().coerceAtLeast(1))
        }

        /** Bound the goal by how many full guesses, including their reveal, the
         * slowest chapter can fit. Reserve the whole response window on each one. */
        fun capacity(settings: AppSettings, duration: Long): Int {
            val r = settings.mechanics.pearl
            val d = settings.difficultyFor(GameKind.PEARL_QUEST.name)
            val turn = r.lookMs + r.coverMs + r.answerMs + r.choiceMs + passTime(r, d) * moveCount(r, d, 3, duration)
            return (duration / turn).toInt().coerceAtLeast(1)
        }
    }
}
