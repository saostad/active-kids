package com.activekids.game

import android.content.Context
import android.content.SharedPreferences
import com.activekids.game.motion.TrailStage
import com.activekids.game.motion.TrailStart
import kotlin.math.ceil

data class GameStats(
    val bestScore: Int = 0,
    val bestStars: Int = 0,
    val bestStreak: Int = 0,
    val roundsPlayed: Int = 0,
)

data class RoundOutcomeRecord(
    val starsEarned: Int,
    val isNewBest: Boolean,
    val previousBest: Int,
)

object StarRating {
    fun compute(points: Int, target: Int, won: Boolean): Int {
        if (!won || target <= 0) return 0
        val threeStar = maxOf(target + 2, ceil(target * 1.85).toInt())
        val twoStar = maxOf(target + 1, ceil(target * 1.4).toInt())
        return when {
            points >= threeStar -> 3
            points >= twoStar -> 2
            else -> 1
        }
    }
}

/** Persists per-game stars, high scores, and streaks. Passing null prefs runs in memory for unit tests. */
class GameProgressRepository(private val prefs: SharedPreferences? = null) {
    constructor(context: Context) : this(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE))

    private val cache = mutableMapOf<GameKind, GameStats>()

    init {
        if (prefs != null) {
            GameKind.entries.forEach { kind ->
                cache[kind] = GameStats(
                    bestScore = prefs.getInt(key(kind, "score"), 0).coerceAtLeast(0),
                    bestStars = prefs.getInt(key(kind, "stars"), 0).coerceIn(0, 3),
                    bestStreak = prefs.getInt(key(kind, "streak"), 0).coerceAtLeast(0),
                    roundsPlayed = prefs.getInt(key(kind, "rounds"), 0).coerceAtLeast(0),
                )
            }
        }
    }

    /** How far Trail Dash has been unlocked, where its next round begins, and the stars of each act. */
    var trailReached: TrailStage = TrailStage.at(prefs?.getInt("trail_reached", 0) ?: 0)
        private set
    /** Flight chapter (9-1) is open from the start so kids can try jet stages right away, and unlocks 9-2..9-3 in order. */
    var trailFlightReached: TrailStage = TrailStage.at(
        maxOf(TrailStage.FIRST_FLIGHT.index, prefs?.getInt("trail_flight_reached", TrailStage.FIRST_FLIGHT.index) ?: TrailStage.FIRST_FLIGHT.index),
    )
        private set

    // Bonus chapters can be tried directly without marking earlier acts complete.
    private var islandAct = (prefs?.getInt("trail_island_act", 1) ?: 1).coerceIn(1, TrailStage.ACTS)
    val islandStage get() = TrailStage(TrailStage.FIRST_ISLAND.zone, islandAct)

    fun isTrailUnlocked(stage: TrailStage): Boolean = when {
        stage.index <= trailReached.index -> true
        stage.isFlight -> stage.index <= trailFlightReached.index
        stage.zone == TrailStage.FIRST_ISLAND.zone -> stage.act <= islandAct
        else -> false
    }

    val unlockedTrailStages: List<TrailStage>
        get() = List(TrailStage.COUNT, TrailStage::at).filter(::isTrailUnlocked)

    var trailStart: TrailStart = run {
        val saved = TrailStage.at(prefs?.getInt("trail_stage", 0) ?: 0)
        val stage = if (isTrailUnlocked(saved)) saved else trailReached
        TrailStart(
            stage,
            checkpoint = prefs?.getBoolean("trail_checkpoint", false) ?: false,
            done = (prefs?.getInt("trail_done", 0) ?: 0).coerceAtLeast(0),
        )
    }
        private set
    private val trailStars = IntArray(TrailStage.COUNT) { (prefs?.getInt("trail_stars_$it", 0) ?: 0).coerceIn(0, 3) }

    fun trailStars(stage: TrailStage): Int = trailStars[stage.index]

    /** Remembers where Trail Dash goes on. Acts that were never reached stay closed. */
    fun saveTrailStart(start: TrailStart) {
        if (!isTrailUnlocked(start.stage)) return
        trailStart = start
        prefs?.edit()
            ?.putInt("trail_stage", start.stage.index)
            ?.putBoolean("trail_checkpoint", start.checkpoint)
            ?.putInt("trail_done", start.done)
            ?.apply()
    }

    /** Opens the act after [stage] and goes on there. After the last one it starts over. */
    fun finishTrailStage(stage: TrailStage, stars: Int) {
        trailStars[stage.index] = maxOf(trailStars[stage.index], stars)
        stage.next?.let { next ->
            if (stage.zone == TrailStage.FIRST_ISLAND.zone) {
                islandAct = maxOf(islandAct, next.act)
                if (trailReached == stage) trailReached = next
            } else if (stage.isFlight) {
                if (next.isFlight && next.index > trailFlightReached.index) trailFlightReached = next
                if (trailReached.index >= TrailStage.FIRST_FLIGHT.index - 1 && next.index > trailReached.index) trailReached = next
            } else {
                if (next.index > trailReached.index) trailReached = next
            }
        }
        prefs?.edit()
            ?.putInt("trail_stars_${stage.index}", trailStars[stage.index])
            ?.putInt("trail_reached", trailReached.index)
            ?.putInt("trail_flight_reached", trailFlightReached.index)
            ?.putInt("trail_island_act", islandAct)
            ?.apply()
        saveTrailStart(TrailStart(stage.next ?: TrailStage.FIRST))
    }

    fun statsFor(kind: GameKind): GameStats = cache[kind] ?: GameStats()

    fun totalStars(): Int = GameKind.entries.sumOf { statsFor(it).bestStars }

    fun maxTotalStars(): Int = GameKind.entries.size * 3

    fun recordRound(
        kind: GameKind,
        score: Int,
        target: Int,
        won: Boolean,
        bestStreak: Int = 0,
        earned: Int? = null,
    ): RoundOutcomeRecord {
        val current = statsFor(kind)
        val stars = earned ?: StarRating.compute(score, target, won)
        val newBest = score > current.bestScore && score > 0
        val updated = GameStats(
            bestScore = maxOf(current.bestScore, score),
            bestStars = maxOf(current.bestStars, stars),
            bestStreak = maxOf(current.bestStreak, bestStreak),
            roundsPlayed = current.roundsPlayed + 1,
        )
        cache[kind] = updated
        prefs?.edit()
            ?.putInt(key(kind, "score"), updated.bestScore)
            ?.putInt(key(kind, "stars"), updated.bestStars)
            ?.putInt(key(kind, "streak"), updated.bestStreak)
            ?.putInt(key(kind, "rounds"), updated.roundsPlayed)
            ?.apply()
        return RoundOutcomeRecord(
            starsEarned = stars,
            isNewBest = newBest,
            previousBest = current.bestScore,
        )
    }

    private fun key(kind: GameKind, field: String) = "${kind.name}_$field"

    private companion object {
        const val PREFS = "active_kids_progress"
    }
}
