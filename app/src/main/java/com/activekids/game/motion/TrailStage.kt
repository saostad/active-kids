package com.activekids.game.motion

import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import com.activekids.settings.AppSettings
import com.activekids.settings.GameDifficulty
import kotlin.math.roundToInt

/** What an act asks for. The goal counts coins, freed animals, hits on the boss, or canyon passes in flight. */
enum class TrailMission(private val enTitle: String, private val faTitle: String) {
    COINS("Collect coins", "سکه جمع کن"),
    FRIENDS("Free the animals", "حیوان‌ها را آزاد کن"),
    BOSS("Beat the boss", "غول آخر را شکست بده"),
    FLIGHT("Clear obstacles", "از موانع رد شو");

    val title: String get() = tr(enTitle, faTitle)
}

/** One act of a level: every level has three, each with a checkpoint in the middle and a goal of its own. */
data class TrailStage(val zone: TrailZone, val act: Int) {
    init {
        require(act in 1..ACTS)
    }

    val index get() = zone.ordinal * ACTS + act - 1
    val nextInWorld: TrailStage? get() = if (act < ACTS) TrailStage(zone, act + 1) else null
    val isFlight get() = zone.flight
    val mission get() = if (isFlight) TrailMission.FLIGHT else TrailMission.entries[act - 1]
    val next: TrailStage? get() = (index + 1).takeIf { it < COUNT }?.let(::at)
    val label: String get() = "${AppLocale.num(zone.ordinal + 1)}-${AppLocale.num(act)}"
    val title: String get() {
        val name = if (zone == TrailZone.TIDAL_ISLES) when (act) {
            1 -> tr("Windward Bluffs", "بلندی‌های بادگیر")
            2 -> tr("Regatta Pier", "اسکلهٔ بادبان‌ها")
            else -> tr("Storm Beacon", "فانوس طوفان")
        } else if (!isFlight) zone.title else when (route) {
            FlightRoute.CANYON -> tr("Canyon to Canopy", "از دره تا جنگل")
            FlightRoute.SLALOM -> tr("Ice to Harvest", "از یخ تا دشت گندم")
            FlightRoute.STATION -> tr("Orbit to Ocean", "از مدار تا اقیانوس")
        }
        return "$name $label"
    }

    /** Ground world shown during the boarding runway before a flight act launches. */
    internal val runwayZone: TrailZone
        get() = when {
            !isFlight -> zone
            act == 1 -> TrailZone.EMERALD_COAST
            act == 2 -> TrailZone.GLACIER_PASS
            else -> TrailZone.STARLIGHT_CIRCUIT
        }

    internal val route get() = FlightRoute.entries[act - 1]

    /** First and second flight sectors flown in a flight act (switched at the midpoint checkpoint). */
    internal fun flightSector(afterCheckpoint: Boolean): RallySector = when (act) {
        1 -> if (afterCheckpoint) RallySector.JUNGLE else RallySector.MESA
        2 -> if (afterCheckpoint) RallySector.FARMS else RallySector.FROST
        else -> if (afterCheckpoint) RallySector.REEF else RallySector.SALVAGE
    }

    /** How crowded the road is, 1..3. The first level stays easy; from the third on it is full. */
    internal val intensity get() = 1 + (index / ACTS + (act - 1) / 2).coerceAtMost(2)

    /** What to do, in a few words. */
    internal fun missionText(goal: Int) = if (mission == TrailMission.BOSS) mission.title else "${mission.title}: ${AppLocale.num(goal)}"

    /** What [mission] asks for in an act of [actSeconds]. */
    internal fun goal(settings: AppSettings, difficulty: GameDifficulty, actSeconds: Int): Int = when (mission) {
        TrailMission.COINS -> (actSeconds / 60f * settings.runnerCoinGoal * difficulty.goalMultiplier).roundToInt()
        TrailMission.FRIENDS -> (actSeconds / settings.runnerFriendSeconds.toFloat() * FRIEND_SHARE * difficulty.goalMultiplier).roundToInt()
        TrailMission.BOSS -> settings.runnerBossHits
        TrailMission.FLIGHT -> JetstreamRace.cruisePasses(flightSettings(settings, difficulty), actSeconds * 1000L)
    }.coerceAtLeast(1)

    /** Scales jet speed, lean sensitivity and hazard width for the act and difficulty. */
    internal fun flightSettings(settings: AppSettings, difficulty: GameDifficulty): AppSettings {
        val speedScale = when (difficulty) {
            GameDifficulty.EASY -> 0.83f
            GameDifficulty.MEDIUM -> 1f
            GameDifficulty.HARD -> 1.18f
        } * when (act) {
            1 -> 0.94f
            2 -> 1.0f
            else -> 1.08f
        }
        val leanShift = when (difficulty) {
            GameDifficulty.EASY -> -5f
            GameDifficulty.MEDIUM -> 0f
            GameDifficulty.HARD -> 5f
        }
        val widthShift = when (difficulty) {
            GameDifficulty.EASY -> -5f
            GameDifficulty.MEDIUM -> 0f
            GameDifficulty.HARD -> 4f
        } + (act - 1) * 2f
        return settings.copy(
            jetSpeedKmh = (settings.jetSpeedKmh * speedScale).coerceIn(480f, 900f),
            jetLeanPercent = (settings.jetLeanPercent + leanShift).coerceIn(20f, 65f),
            jetObstaclePercent = (settings.jetObstaclePercent + widthShift).coerceIn(30f, 55f),
        )
    }

    companion object {
        const val ACTS = 3
        val COUNT = TrailZone.entries.size * ACTS
        /** Share of the animals on the road that have to be freed. */
        private const val FRIEND_SHARE = 0.45f
        fun actSeconds(settings: AppSettings) = settings.runnerZoneMinutes * 60 / ACTS

        val FIRST = TrailStage(TrailZone.entries.first(), 1)
        val FIRST_FLIGHT = TrailStage(TrailZone.JETSTREAM, 1)
        val FIRST_ISLAND = TrailStage(TrailZone.TIDAL_ISLES, 1)

        fun at(index: Int) = index.coerceIn(0, COUNT - 1).let { TrailStage(TrailZone.entries[it / ACTS], it % ACTS + 1) }
    }
}

/** Where a round begins: at the start of an act, or at its checkpoint with what was [done] before it. */
data class TrailStart(val stage: TrailStage, val checkpoint: Boolean = false, val done: Int = 0) {
    fun playMs(settings: AppSettings): Long = TrailStage.actSeconds(settings) * 1000L / if (checkpoint) 2 else 1
}

/** What the start button says when [start] is what comes next. */
fun trailStartLabel(start: TrailStart): String = when {
    start.checkpoint -> tr("Go on from the checkpoint", "ادامه از نقطه ذخیره")
    else -> tr("Play stage ${start.stage.label}", "شروع مرحله ${start.stage.label}")
}
