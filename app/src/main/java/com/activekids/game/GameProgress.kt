package com.activekids.game

import android.content.Context
import android.content.SharedPreferences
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

    fun statsFor(kind: GameKind): GameStats = cache[kind] ?: GameStats()

    fun totalStars(): Int = GameKind.entries.sumOf { statsFor(it).bestStars }

    fun maxTotalStars(): Int = GameKind.entries.size * 3

    fun recordRound(
        kind: GameKind,
        score: Int,
        target: Int,
        won: Boolean,
        bestStreak: Int = 0,
    ): RoundOutcomeRecord {
        val current = statsFor(kind)
        val stars = StarRating.compute(score, target, won)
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
