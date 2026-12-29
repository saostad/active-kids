package com.activekids.game

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.activekids.game.motion.TrailStage
import com.activekids.game.motion.TrailStart
import com.activekids.game.motion.TrailZone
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

    // A world is a freely selectable course of three acts. Its next start survives trips to other worlds.
    private val trailStars = IntArray(TrailStage.COUNT) { (prefs?.getInt("trail_stars_$it", 0) ?: 0).coerceIn(0, 3) }
    private val lastStage = TrailStage.at(prefs?.getInt("trail_stage", 0) ?: 0)
    private val starts = TrailZone.entries.associateWith { zone ->
        val key = "trail_world_${zone.ordinal}"
        val saved = prefs?.getInt(key, 0) ?: 0
        when {
            saved in 1..TrailStage.ACTS -> TrailStart(
                TrailStage(zone, saved), prefs?.getBoolean("${key}_checkpoint", false) == true,
                (prefs?.getInt("${key}_done", 0) ?: 0).coerceAtLeast(0),
            )
            // Keep the single checkpoint from installations predating the world picker.
            zone == lastStage.zone -> TrailStart(lastStage, prefs?.getBoolean("trail_checkpoint", false) == true,
                (prefs?.getInt("trail_done", 0) ?: 0).coerceAtLeast(0))
            else -> {
                val next = (1..TrailStage.ACTS).firstOrNull { trailStars(TrailStage(zone, it)) == 0 } ?: 1
                TrailStart(TrailStage(zone, next))
            }
        }
    }.toMutableMap()
    var trailStart = worldStart(lastStage.zone)
        private set

    fun worldStart(zone: TrailZone): TrailStart = starts.getValue(zone)

    fun trailStars(stage: TrailStage): Int = trailStars[stage.index]

    private fun SharedPreferences.Editor.saveWorld(start: TrailStart) {
        val key = "trail_world_${start.stage.zone.ordinal}"
        putInt(key, start.stage.act)
        putBoolean("${key}_checkpoint", start.checkpoint)
        putInt("${key}_done", start.done)
    }

    fun saveTrailStart(start: TrailStart) {
        val previous = trailStart
        starts[start.stage.zone] = start
        trailStart = start
        prefs?.edit()?.apply {
            // Migrate the previous world's legacy checkpoint even on the first switch.
            if (previous.stage.zone != start.stage.zone) saveWorld(previous)
            saveWorld(start)
            putInt("trail_stage", start.stage.index)
            putBoolean("trail_checkpoint", start.checkpoint)
            putInt("trail_done", start.done)
        }?.apply()
    }

    fun finishTrailStage(stage: TrailStage, stars: Int) {
        trailStars[stage.index] = maxOf(trailStars[stage.index], stars)
        prefs?.edit()?.putInt("trail_stars_${stage.index}", trailStars[stage.index])?.apply()
        saveTrailStart(TrailStart(stage.nextInWorld ?: TrailStage(stage.zone, 1)))
    }

    private val paceCache = mutableMapOf<String, IntArray>()

    internal fun trailPace(key: String): IntArray? {
        paceCache[key]?.let { return it }
        val stored = prefs?.getString(key, null) ?: return null
        return stored.split(',').map { it.toInt() }.toIntArray().also {
            require(it.size in 2..101 && it.first() == 0 && it.last() > 0)
            paceCache[key] = it
        }
    }

    internal fun saveTrailPace(key: String, times: IntArray) {
        require(times.size in 2..101 && times.first() == 0 && times.last() > 0)
        paceCache[key] = times
        prefs?.edit { putString(key, times.joinToString(",")) }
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
