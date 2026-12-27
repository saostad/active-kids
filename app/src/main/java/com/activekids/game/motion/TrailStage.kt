package com.activekids.game.motion

import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import com.activekids.settings.AppSettings
import com.activekids.settings.GameDifficulty
import kotlin.math.roundToInt

/** What an act asks for. The goal counts coins, freed animals or hits on the boss. */
enum class TrailMission(private val enTitle: String, private val faTitle: String) {
    COINS("Collect coins", "سکه جمع کن"),
    FRIENDS("Free the animals", "حیوان‌ها را آزاد کن"),
    BOSS("Beat the boss", "غول آخر را شکست بده");

    val title: String get() = tr(enTitle, faTitle)
}

/** One act of a level: every level has three, each with a checkpoint in the middle and a goal of its own. */
data class TrailStage(val zone: TrailZone, val act: Int) {
    init {
        require(act in 1..ACTS)
    }

    val index get() = zone.ordinal * ACTS + act - 1
    val mission get() = TrailMission.entries[act - 1]
    val next: TrailStage? get() = (index + 1).takeIf { it < COUNT }?.let(::at)
    val label: String get() = "${AppLocale.num(zone.ordinal + 1)}-${AppLocale.num(act)}"
    val title: String get() = "${zone.title} $label"

    /** How crowded the road is, 1..3. The first level stays easy; from the third on it is full. */
    internal val intensity get() = 1 + (index / ACTS + (act - 1) / 2).coerceAtMost(2)

    /** What to do, in a few words. */
    internal fun missionText(goal: Int) = if (mission == TrailMission.BOSS) mission.title else "${mission.title}: ${AppLocale.num(goal)}"

    /** What [mission] asks for in an act of [actSeconds]. */
    internal fun goal(settings: AppSettings, difficulty: GameDifficulty, actSeconds: Int): Int = when (mission) {
        TrailMission.COINS -> (actSeconds / 60f * settings.runnerCoinGoal * difficulty.goalMultiplier).roundToInt()
        TrailMission.FRIENDS -> (actSeconds / settings.runnerFriendSeconds.toFloat() * FRIEND_SHARE * difficulty.goalMultiplier).roundToInt()
        TrailMission.BOSS -> settings.runnerBossHits
    }.coerceAtLeast(1)

    companion object {
        const val ACTS = 3
        val COUNT = TrailZone.entries.size * ACTS
        /** Share of the animals on the road that have to be freed. */
        private const val FRIEND_SHARE = 0.45f
        fun actSeconds(settings: AppSettings) = settings.runnerZoneMinutes * 60 / ACTS

        val FIRST = TrailStage(TrailZone.entries.first(), 1)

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
