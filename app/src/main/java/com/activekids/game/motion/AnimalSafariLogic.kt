package com.activekids.game.motion

import com.activekids.audio.SoundFx.Sfx
import com.activekids.i18n.tr
import com.activekids.settings.AppSettings
import com.activekids.settings.GameDifficulty
import kotlin.math.abs
import kotlin.random.Random

/** Wrist targets in screen order, measured from the middle of the shoulders in torso lengths. */
internal data class SafariHands(val leftX: Float, val leftY: Float, val rightX: Float, val rightY: Float) {
    fun left(center: Point, torso: Float) = Point(center.x + leftX * torso, center.y + leftY * torso)
    fun right(center: Point, torso: Float) = Point(center.x + rightX * torso, center.y + rightY * torso)

    fun matches(pose: MotionPose, tolerance: Float): Boolean {
        val mirrored = pose.left.shoulder.x > pose.right.shoulder.x
        val screenLeft = (if (mirrored) pose.right.hand else pose.left.hand) ?: return false
        val screenRight = (if (mirrored) pose.left.hand else pose.right.hand) ?: return false
        val center = pose.shoulderCenter
        val torso = pose.torsoHeight
        return screenLeft.distanceTo(left(center, torso)) <= torso * tolerance &&
            screenRight.distanceTo(right(center, torso)) <= torso * tolerance
    }
}

internal enum class SafariAnimal(
    private val enTitle: String,
    private val faTitle: String,
    private val enCue: String,
    private val faCue: String,
    val emoji: String,
    val color: Int,
    val sound: Sfx,
    val first: SafariHands? = null,
    val second: SafariHands? = null,
) {
    EAGLE("Soaring Eagle", "عقاب تیزپرواز", "Spread your wings!", "بال‌هایت را باز کن!", "🦅", 0xFF38BDF8.toInt(), Sfx.SAFARI_EAGLE),
    FROG("Leaping Frog", "قورباغه جهنده", "Squat low or hop!", "بشین یا بپر بالا!", "🐸", 0xFF4ADE80.toInt(), Sfx.SAFARI_FROG),
    FLAMINGO("Pink Flamingo", "فلامینگوی صورتی", "Stand on one leg!", "روی یک پا بایست!", "🦩", 0xFFF472B6.toInt(), Sfx.SAFARI_FLAMINGO),
    ELEPHANT("Jungle Elephant", "فیل جنگلی", "Swing your trunk!", "خرطومت را تکان بده!", "🐘", 0xFF94A3B8.toInt(), Sfx.SAFARI_ELEPHANT,
        SafariHands(-.78f, -.16f, -.35f, .76f), SafariHands(-.78f, -.16f, .7f, .76f)),
    GIRAFFE("Tall Giraffe", "زرافه قدبلند", "Reach both hands high!", "دو دست را ببر بالا!", "🦒", 0xFFFACC15.toInt(), Sfx.SAFARI_GIRAFFE),
    CRAB("Beach Crab", "خرچنگ ساحلی", "Claws wide, knees bent!", "چنگال باز، زانو خم!", "🦀", 0xFFFB7185.toInt(), Sfx.SAFARI_CRAB),
    LION("Roaring Lion", "شیر غران", "Paws up, then spread!", "پنجه‌ها بالا، بعد باز!", "🦁", 0xFFFFB340.toInt(), Sfx.SAFARI_LION,
        SafariHands(-0.43f, -0.42f, 0.43f, -0.42f), SafariHands(-1.12f, 0.24f, 1.12f, 0.24f)),
    MONKEY("Climbing Monkey", "میمون درختی", "Reach up, then switch!", "دست بالا، بعد عوض کن!", "🐒", 0xFFF9AA74.toInt(), Sfx.SAFARI_MONKEY,
        SafariHands(-0.42f, -0.85f, 0.45f, 0.55f), SafariHands(-0.45f, 0.55f, 0.42f, -0.85f)),
    RABBIT("Long-Eared Rabbit", "خرگوش گوش‌دراز", "Make two tall ears!", "دو گوش بلند بساز!", "🐇", 0xFFFFC2DC.toInt(), Sfx.SAFARI_RABBIT,
        SafariHands(-0.23f, -0.95f, 0.23f, -0.95f)),
    SEAL("Clapping Seal", "فک دریایی", "Clap your flippers!", "با باله‌ها دست بزن!", "🦭", 0xFF8CD7EF.toInt(), Sfx.SAFARI_SEAL,
        SafariHands(-1.12f, 0.32f, 1.12f, 0.32f), SafariHands(-0.08f, 0.32f, 0.08f, 0.32f)),
    OWL("Wide-Eyed Owl", "جغد چشم‌درشت", "Make big owl eyes!", "چشم‌های درشت بساز!", "🦉", 0xFFFFC979.toInt(), Sfx.SAFARI_OWL,
        SafariHands(-0.27f, -0.35f, 0.27f, -0.35f)),
    CAT("Stretching Cat", "گربه ملوس", "Paws low, then stretch!", "پنجه‌ها پایین، بعد بکش!", "🐈", 0xFFFFAC75.toInt(), Sfx.SAFARI_CAT,
        SafariHands(-0.34f, 0.90f, 0.34f, 0.90f), SafariHands(-0.84f, -0.55f, 0.84f, -0.55f)),
    DUCK("Paddling Duck", "اردک شناگر", "Paddle on each side!", "از دو طرف پارو بزن!", "🦆", 0xFF79D3AD.toInt(), Sfx.SAFARI_DUCK,
        SafariHands(-0.93f, 0.65f, 0.34f, -0.27f), SafariHands(-0.34f, -0.27f, 0.93f, 0.65f)),
    HORSE("Trotting Horse", "اسب تیزپا", "Lift each front hoof!", "سُم‌های جلو را بالا بیار!", "🐎", 0xFFEEAD86.toInt(), Sfx.SAFARI_HORSE,
        SafariHands(-0.48f, -0.34f, 0.47f, 0.88f), SafariHands(-0.47f, 0.88f, 0.48f, -0.34f)),
    COW("Curious Cow", "گاو کنجکاو", "Make two wide horns!", "دو شاخ پهن بساز!", "🐄", 0xFFD6ECE6.toInt(), Sfx.SAFARI_COW,
        SafariHands(-0.68f, -0.62f, 0.68f, -0.62f)),
    DOG("Playful Puppy", "توله‌سگ بازیگوش", "Paws up, then dig!", "پنجه‌ها بالا، بعد بکن!", "🐕", 0xFFFDD585.toInt(), Sfx.SAFARI_DOG,
        SafariHands(-0.40f, -0.20f, 0.40f, -0.20f), SafariHands(-0.45f, 0.84f, 0.45f, 0.84f)),
    PARROT("Banking Parrot", "طوطی رنگارنگ", "Tip your wings each way!", "بال‌ها را دو طرف کج کن!", "🦜", 0xFF68DFC0.toInt(), Sfx.SAFARI_PARROT,
        SafariHands(-1.00f, -0.56f, 0.97f, 0.55f), SafariHands(-0.97f, 0.55f, 1.00f, -0.56f)),
    CHICKEN("Flapping Chicken", "مرغ بال‌زن", "Flap up, then down!", "بال بزن بالا و پایین!", "🐔", 0xFFFFCE75.toInt(), Sfx.SAFARI_CHICKEN,
        SafariHands(-0.86f, -0.55f, 0.86f, -0.55f), SafariHands(-0.82f, 0.57f, 0.82f, 0.57f));

    val title: String get() = tr(enTitle, faTitle)
    val cue: String get() = tr(enCue, faCue)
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

internal class AnimalSafariLogic(
    private val playerCount: Int = 1,
    difficulty: GameDifficulty = GameDifficulty.MEDIUM,
    settings: AppSettings = AppSettings(),
    private val random: Random = Random.Default,
    private val pairs: Boolean = false,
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

    val tolerance = settings.safariPoseTolerancePercent / 100f
    private val stepMs = (settings.safariStepSeconds * 1_000).toLong()
    private val photoMs = (settings.safariPhotoSeconds * 1_000).toLong()
    private val cardHoldMs get() = if (currentAnimal.second == null) holdRequiredMs else stepMs * 2
    private var deck = SafariAnimal.entries.shuffled(random)
    private val motion = Array(4) { BodyMotion() }
    private val tuning = settings.bodyMotionTuning.copy(sitDepth = settings.safariBendPercent / 100f)
    private val consecutive = IntArray(4)
    private val earnedAt = LongArray(4)
    private val lastSnapshot = arrayOfNulls<MotionPose>(4)
    private var albumFinished = false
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

    /** Counts every card dealt this round, so a repeat of the same animal is a new card. */
    var cardNumber = 0
        private set
    val currentAnimal: SafariAnimal get() = deck[animalIndex]
    val partner get() = if (pairs) deck[animalIndex xor 1] else null
    val answering get() = pairs && animalIndex % 2 == 1
    private val firstPhoto = BooleanArray(4)
    val stampPage: List<SafariAnimal>
        get() {
            val first = animalIndex / STAMPS_PER_PAGE * STAMPS_PER_PAGE
            return deck.subList(first, minOf(deck.size, first + STAMPS_PER_PAGE))
        }

    fun targetHands(slot: Int): SafariHands? = if (holdMs[slot] >= stepMs) {
        currentAnimal.second ?: currentAnimal.first
    } else currentAnimal.first

    val cardAgeMs get() = promptElapsedMs
    fun isDone(slot: Int) = completedThisCard[slot]
    fun rewardAge(slot: Int) = (elapsedMs - earnedAt[slot]).toFloat() / photoMs

    val completedSlots: Set<Int> get() = (0 until playerCount.coerceIn(1, 4)).filterTo(mutableSetOf()) { completedThisCard[it] }
    val masteredAnimals: Set<SafariAnimal> get() = _masteredAnimals
    val promptProgress: Float get() = (promptElapsedMs.toFloat() / promptLimitMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
    val events: List<SafariEvent> get() = _events

    fun isHolding(slot: Int): Boolean = slot in 0..3 && holdingMask[slot]

    fun holdProgress(slot: Int): Float = if (slot in 0..3) {
        (holdMs[slot].toFloat() / cardHoldMs).coerceIn(0f, 1f)
    } else {
        0f
    }

    fun calibrate(slot: Int, pose: MotionPose) {
        if (slot !in 0 until playerCount.coerceIn(1, 4)) return
        if (!motion[slot].anchored) motion[slot].update(0L, pose, tuning, airborne = false)
    }

    /** One held gesture should only stamp one animal, even if another card has similar targets. */
    private fun newGesture(slot: Int, pose: MotionPose): Boolean {
        val old = lastSnapshot[slot] ?: return true
        val torso = minOf(old.torsoHeight, pose.torsoHeight)
        fun moved(a: Point?, b: Point?): Boolean {
            if (a == null || b == null) return false
            val dx = (a.x - old.shoulderCenter.x) - (b.x - pose.shoulderCenter.x)
            val dy = (a.y - old.shoulderCenter.y) - (b.y - pose.shoulderCenter.y)
            return kotlin.math.hypot(dx, dy) >= torso * tolerance * .5f
        }
        return motion[slot].takeoff || moved(old.left.hand, pose.left.hand) ||
            moved(old.right.hand, pose.right.hand) || moved(old.leftLeg?.ankle, pose.leftLeg?.ankle) ||
            moved(old.rightLeg?.ankle, pose.rightLeg?.ankle) ||
            abs(old.hipCenter.y - pose.hipCenter.y) >= torso * tolerance
    }

    fun advance(dtMs: Long, poses: Map<Int, MotionPose>): IntArray {
        _events.clear()
        val count = playerCount.coerceIn(1, 4)
        val gained = IntArray(count)
        val clampedDt = dtMs.coerceAtLeast(0L)
        elapsedMs += clampedDt
        if (clampedDt == 0L) return gained

        promptElapsedMs += clampedDt
        if (advanceCooldownMs > 0L) {
            advanceCooldownMs = (advanceCooldownMs - clampedDt).coerceAtLeast(0L)
            if (advanceCooldownMs == 0L) nextAnimal()
            return gained
        }

        val animal = currentAnimal
        var activeHumans = 0
        var activeCompleted = 0
        for (slot in 0 until count) {
            val pose = poses[slot]
            if (pose == null) {
                holdingMask[slot] = false
                if (!completedThisCard[slot]) holdMs[slot] = 0
                motion[slot].reset()
                continue
            }
            activeHumans++
            motion[slot].update(clampedDt, pose, tuning, airborne = false)

            if (newGesture(slot, pose)) lastSnapshot[slot] = null
            if (completedThisCard[slot]) {
                holdingMask[slot] = true
                activeCompleted++
                continue
            }

            val moving = animal.second != null
            val secondStep = moving && holdMs[slot] >= stepMs
            if (lastSnapshot[slot] == null && matchesAnimal(slot, pose, animal)) {
                holdingMask[slot] = true
                // A hop is a single takeoff, never a request to stay airborne for the hold time.
                if (animal == SafariAnimal.FROG && motion[slot].takeoff) holdMs[slot] = cardHoldMs
                else holdMs[slot] += clampedDt
                if (moving && !secondStep) holdMs[slot] = minOf(stepMs, holdMs[slot])
                if (holdMs[slot] >= cardHoldMs) {
                    val firstStamp = completedThisCard.none { it }
                    completedThisCard[slot] = true
                    lastSnapshot[slot] = pose
                    activeCompleted++
                    masteredTotal++
                    earnedAt[slot] = elapsedMs
                    val personal = ++consecutive[slot]
                    streak = consecutive.max()
                    bestStreak = maxOf(bestStreak, streak)
                    val pts = (2 + if (personal >= 4) 1 else 0) * if (answering && firstPhoto[slot]) 2 else 1
                    gained[slot] += pts
                    _events += SafariEvent(SafariEventType.ANIMAL_MASTERED, slot, animal, points = pts, streak = personal)
                    if (firstStamp) {
                        _masteredAnimals += animal
                        if (_masteredAnimals.size == SafariAnimal.entries.size) {
                            albumFinished = true
                            albumCompleteCount++
                            _events += SafariEvent(SafariEventType.ALBUM_COMPLETE, slot, animal, points = 4, streak = streak)
                        }
                        if (personal in MILESTONE_STREAKS) {
                            _events += SafariEvent(SafariEventType.STREAK_MILESTONE, slot, animal, streak = personal)
                        }
                    }
                    if (albumFinished) gained[slot] += 4
                }
            } else {
                holdingMask[slot] = false
                holdMs[slot] = (holdMs[slot] - clampedDt).coerceAtLeast(if (secondStep) stepMs else 0L)
            }
        }

        if (activeHumans > 0 && activeCompleted == activeHumans && advanceCooldownMs < 0L) {
            _events += SafariEvent(SafariEventType.CARD_COMPLETE, animal = animal)
            advanceCooldownMs = photoMs
        } else if (advanceCooldownMs < 0L && promptElapsedMs >= promptLimitMs) {
            nextAnimal()
        }
        return gained
    }

    private fun nextAnimal() {
        for (slot in consecutive.indices) if (!completedThisCard[slot]) consecutive[slot] = 0
        streak = consecutive.max()
        if (albumFinished) {
            _masteredAnimals.clear()
            albumFinished = false
        }
        if (pairs && !answering) completedThisCard.copyInto(firstPhoto)
        val previous = currentAnimal
        animalIndex++
        if (animalIndex == deck.size) {
            val shuffled = SafariAnimal.entries.shuffled(random).toMutableList()
            if (shuffled.first() == previous) {
                val other = random.nextInt(1, shuffled.size)
                shuffled[0] = shuffled[other]
                shuffled[other] = previous
            }
            deck = shuffled
            animalIndex = 0
        }
        cardNumber++
        promptElapsedMs = 0L
        advanceCooldownMs = -1L
        holdMs.fill(0L)
        holdingMask.fill(false)
        completedThisCard.fill(false)
    }

    private fun matchesAnimal(slot: Int, pose: MotionPose, animal: SafariAnimal): Boolean {
        val torso = pose.torsoHeight.coerceAtLeast(1f)
        val lh = pose.left.hand
        val rh = pose.right.hand
        val shY = pose.shoulderCenter.y
        val wingSpan = if (lh != null && rh != null) abs(rh.x - lh.x) / torso else 0f
        return when (animal) {
            SafariAnimal.EAGLE -> lh != null && rh != null &&
                wingSpan >= 1.40f &&
                abs(lh.y - shY) <= torso * 0.58f &&
                abs(rh.y - shY) <= torso * 0.58f
            SafariAnimal.FROG -> motion[slot].sitting || motion[slot].takeoff
            SafariAnimal.FLAMINGO -> {
                val la = pose.leftLeg?.ankle ?: pose.leftLeg?.foot
                val ra = pose.rightLeg?.ankle ?: pose.rightLeg?.foot
                val liftedLeg = la != null && ra != null && abs(la.y - ra.y) >= torso * 0.15f
                val balanceArms = wingSpan >= 1.15f && abs(pose.lean) >= 0.05f
                if (la != null && ra != null) liftedLeg else balanceArms
            }
            SafariAnimal.GIRAFFE -> lh != null && rh != null &&
                shY - maxOf(lh.y, rh.y) >= torso * .25f
            SafariAnimal.CRAB -> wingSpan >= 1.25f && motion[slot].sitting
            else -> checkNotNull(targetHands(slot)).matches(pose, tolerance)
        }
    }

    private companion object {
        const val STAMPS_PER_PAGE = 6
        val MILESTONE_STREAKS = setOf(3, 6, 12, 20)
    }
}
