package com.activekids.game.motion

import com.activekids.settings.GameDifficulty
import kotlin.math.abs

internal enum class SafariAnimal(
    val title: String,
    val cue: String,
    val emoji: String,
    val color: Int,
) {
    EAGLE("Soaring Eagle", "Spread arms wide like eagle wings!", "🦅", 0xFF38BDF8.toInt()),
    FROG("Leaping Frog", "Squat low like a frog or hop up!", "🐸", 0xFF4ADE80.toInt()),
    FLAMINGO("Pink Flamingo", "Stand tall & balance on one leg!", "🦩", 0xFFF472B6.toInt()),
    ELEPHANT("Jungle Elephant", "Swing one arm low in front as a trunk!", "🐘", 0xFF94A3B8.toInt()),
    GIRAFFE("Tall Giraffe", "Stretch BOTH hands high above your head!", "🦒", 0xFFFACC15.toInt()),
    CRAB("Beach Crab", "Wide crab claws + slight knee crouch!", "🦀", 0xFFFB7185.toInt()),
}

internal enum class SafariEventType {
    ANIMAL_MASTERED,
    CARD_COMPLETE,
    STREAK_MILESTONE,
    ALBUM_COMPLETE,
}

internal data class SafariEvent(
    val type: SafariEventType,
    val slot: Int = 0,
    val animal: SafariAnimal,
    val points: Int = 0,
    val streak: Int = 0,
)

/**
 * Pure pose-recognition logic for Animal Safari (1–4 Players):
 * strike fun animal poses — soaring eagle wings, frog hops, flamingo balance, elephant trunk,
 * giraffe stretch, and crab stance — fill your 6-stamp Safari Album with forgiving holds and zero penalties.
 */
internal class AnimalSafariLogic(
    private val playerCount: Int = 1,
    difficulty: GameDifficulty = GameDifficulty.MEDIUM,
) {
    private val holdRequiredMs: Long = when (difficulty) {
        GameDifficulty.EASY -> 700L
        GameDifficulty.MEDIUM -> 950L
        GameDifficulty.HARD -> 1_250L
    }
    private val promptLimitMs: Long = when (difficulty) {
        GameDifficulty.EASY -> 11_000L
        GameDifficulty.MEDIUM -> 9_500L
        GameDifficulty.HARD -> 8_000L
    }

    private val baselineHipY = FloatArray(4) { Float.NaN }
    private val torsoHeights = FloatArray(4) { 200f }
    private val holdMs = LongArray(4)
    private val completedThisCard = BooleanArray(4)
    private val _events = mutableListOf<SafariEvent>()
    private val _masteredAnimals = linkedSetOf<SafariAnimal>()

    private var animalIndex = 0
    private var promptElapsedMs = 0L
    private var advanceCooldownMs = -1L

    val holdingMask = BooleanArray(4)

    var elapsedMs = 0L
        private set
    var streak = 0
        private set
    var bestStreak = 0
        private set
    var masteredTotal = 0
        private set
    var albumCompleteCount = 0
        private set
    var snapFlashMs = 0L
        private set

    /** Counts every card dealt this round, so a repeat of the same animal is a new card. */
    var cardNumber = 0
        private set
    val currentAnimal: SafariAnimal get() = SafariAnimal.entries[animalIndex % SafariAnimal.entries.size]
    val completedSlots: Set<Int> get() = (0 until playerCount.coerceIn(1, 4)).filterTo(mutableSetOf()) { completedThisCard[it] }
    val masteredAnimals: Set<SafariAnimal> get() = _masteredAnimals
    val promptProgress: Float get() = (promptElapsedMs.toFloat() / promptLimitMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
    val events: List<SafariEvent> get() = _events

    fun isHolding(slot: Int): Boolean = slot in 0..3 && holdingMask[slot]

    fun holdProgress(slot: Int): Float = if (slot in 0..3) {
        (holdMs[slot].toFloat() / holdRequiredMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
    } else {
        0f
    }

    fun calibrate(slot: Int, pose: MotionPose) {
        if (slot !in 0 until playerCount.coerceIn(1, 4)) return
        if (!baselineHipY[slot].isFinite() || elapsedMs == 0L) {
            baselineHipY[slot] = pose.hipCenter.y
            torsoHeights[slot] = pose.torsoHeight.coerceAtLeast(1f)
        }
    }

    fun advance(dtMs: Long, poses: Map<Int, MotionPose>): IntArray {
        _events.clear()
        val count = playerCount.coerceIn(1, 4)
        val gained = IntArray(count)
        val clampedDt = dtMs.coerceAtLeast(0L)
        elapsedMs += clampedDt
        if (snapFlashMs > 0L) snapFlashMs = (snapFlashMs - clampedDt).coerceAtLeast(0L)
        if (clampedDt == 0L) return gained

        promptElapsedMs += clampedDt
        if (advanceCooldownMs > 0L) {
            advanceCooldownMs = (advanceCooldownMs - clampedDt).coerceAtLeast(0L)
            if (advanceCooldownMs == 0L) {
                nextAnimal()
                return gained
            }
        }

        val animal = currentAnimal
        var activeHumans = 0
        var activeCompleted = 0
        for (slot in 0 until count) {
            val pose = poses[slot]
            if (pose == null) {
                holdingMask[slot] = false
                continue
            }
            activeHumans++
            calibrate(slot, pose)

            if (completedThisCard[slot]) {
                holdingMask[slot] = true
                activeCompleted++
                continue
            }

            if (matchesAnimal(slot, pose, animal)) {
                holdingMask[slot] = true
                holdMs[slot] += clampedDt
                if (holdMs[slot] >= holdRequiredMs) {
                    completedThisCard[slot] = true
                    activeCompleted++
                    masteredTotal++
                    streak++
                    bestStreak = maxOf(bestStreak, streak)
                    val pts = 2 + if (streak >= 4) 1 else 0
                    gained[slot] += pts
                    snapFlashMs = 240L
                    _events += SafariEvent(SafariEventType.ANIMAL_MASTERED, slot, animal, points = pts, streak = streak)
                    _masteredAnimals += animal
                    if (_masteredAnimals.size == SafariAnimal.entries.size) {
                        albumCompleteCount++
                        gained[slot] += 4
                        _events += SafariEvent(SafariEventType.ALBUM_COMPLETE, slot, animal, points = 4, streak = streak)
                        _masteredAnimals.clear()
                    }
                    if (streak in MILESTONE_STREAKS) {
                        _events += SafariEvent(SafariEventType.STREAK_MILESTONE, slot, animal, streak = streak)
                    }
                }
            } else {
                holdingMask[slot] = false
                holdMs[slot] = (holdMs[slot] - clampedDt).coerceAtLeast(0L)
            }
        }

        if (activeHumans > 0 && activeCompleted == activeHumans && advanceCooldownMs < 0L) {
            _events += SafariEvent(SafariEventType.CARD_COMPLETE, animal = animal)
            advanceCooldownMs = if (count == 1) 180L else 650L
        } else if (promptElapsedMs >= promptLimitMs) {
            if (completedSlots.isEmpty()) streak = 0
            nextAnimal()
        }
        return gained
    }

    private fun nextAnimal() {
        animalIndex = (animalIndex + 1) % SafariAnimal.entries.size
        cardNumber++
        promptElapsedMs = 0L
        advanceCooldownMs = -1L
        holdMs.fill(0L)
        holdingMask.fill(false)
        completedThisCard.fill(false)
    }

    private fun matchesAnimal(slot: Int, pose: MotionPose, animal: SafariAnimal): Boolean {
        val torso = torsoHeights[slot].coerceAtLeast(1f)
        val lh = pose.left.hand
        val rh = pose.right.hand
        val shY = pose.shoulderCenter.y
        val shX = pose.shoulderCenter.x
        val wingSpan = if (lh != null && rh != null) abs(rh.x - lh.x) / torso else 0f
        val hipDrop = (pose.hipCenter.y - baselineHipY[slot]) / torso
        val hipLift = (baselineHipY[slot] - pose.hipCenter.y) / torso

        return when (animal) {
            SafariAnimal.EAGLE -> lh != null && rh != null &&
                wingSpan >= 1.40f &&
                abs(lh.y - shY) <= torso * 0.58f &&
                abs(rh.y - shY) <= torso * 0.58f
            SafariAnimal.FROG -> hipDrop >= 0.12f || hipLift >= 0.12f
            SafariAnimal.FLAMINGO -> {
                val la = pose.leftLeg?.ankle ?: pose.leftLeg?.foot
                val ra = pose.rightLeg?.ankle ?: pose.rightLeg?.foot
                val liftedLeg = la != null && ra != null && abs(la.y - ra.y) >= torso * 0.15f
                val balanceArms = wingSpan >= 1.15f && abs(pose.lean) >= 0.05f
                liftedLeg || balanceArms
            }
            SafariAnimal.ELEPHANT -> listOfNotNull(lh, rh).any { h ->
                abs(h.x - shX) <= torso * 0.48f && h.y >= shY + torso * 0.35f
            }
            SafariAnimal.GIRAFFE -> {
                val upCount = listOfNotNull(lh, rh).count { h -> shY - h.y >= torso * 0.25f }
                upCount >= 2 || (upCount == 1 && (lh == null || rh == null))
            }
            SafariAnimal.CRAB -> wingSpan >= 1.25f && hipDrop >= 0.06f
        }
    }

    private companion object {
        val MILESTONE_STREAKS = setOf(3, 6, 12, 20)
    }
}
