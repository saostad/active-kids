package com.activekids.game

import android.graphics.Canvas
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import com.activekids.pose.FrameTransform
import com.activekids.pose.TrackedPlayer
import com.activekids.settings.AppSettings

/** The first course is always the original game. Follow-ups are authored in play order. */
internal enum class Chapter(val game: GameKind, private val en: String, private val fa: String) {
    PEARLS(GameKind.BUBBLE_POP, "Pearl Reef", "صخرهٔ مروارید"),
    FLAGS(GameKind.HORSE_JUMP, "Wildflower Cup", "جام گل‌های وحشی"),
    SWITCHBACK(GameKind.COASTER_RUSH, "Switchback", "پیچ برگشتی"),
    ORCHARD(GameKind.FRUIT_NINJA, "Golden Blades", "تیغه‌های طلایی"),
    CROSSES(GameKind.SOCCER_GOALIE, "Crossfire", "شوت از کناره‌ها"),
    BRIDGE(GameKind.FLOOR_IS_LAVA, "Icebound Basalt", "پل یخی روی گدازه"),
    WIND(GameKind.BALLOON_VOLLEY, "Trade Winds", "باد ساحلی"),
    PAIRS(GameKind.ANIMAL_SAFARI, "Moonlit Pairs", "جفت‌های مهتابی"),
    SPOTLIGHT(GameKind.FREEZE_DANCE, "Spotlight", "رقص زیر نور"),
    CHANNEL(GameKind.PENGUIN_PARADE, "Flying Fish", "ماهی پرنده"),
    HALL(GameKind.ZOMBIE_STREET, "Inside the hotel", "داخل ساختمان");

    val title get() = tr(en, fa)
    companion object {
        private val routes = entries.groupBy { it.game }
        fun afterFirst(game: GameKind) = routes[game].orEmpty()
    }
}

internal fun levelLabel(number: Int): String = tr("Level $number", "مرحلهٔ ${AppLocale.num(number)}")

/** Within one enrolled round, replace only the completed objective. No input or dt carries over. */
internal class GameCampaign(
    private val route: List<Chapter>,
    start: Int,
    private val build: (Chapter?) -> ObjectiveGame,
) : Game {
    var number = start
        private set
    var level = build(route.getOrNull(start - 2))
        private set
    private val retired = mutableSetOf<Int>()
    val eliminatedSlots get() = if (retired.isEmpty()) level.eliminatedSlots else retired + level.eliminatedSlots
    val chapter get() = route.getOrNull(number - 2)
    val retry get() = number.takeIf { it > 1 && roundFinished && !level.won }
    override val kind get() = level.kind
    override val firstPersonRideActive get() = level.firstPersonRideActive
    override val musicActive get() = level.musicActive
    override val holdMusic get() = level.holdMusic
    override val currentMusic get() = level.currentMusic
    override val currentMusicPlaylist get() = level.currentMusicPlaylist
    override val roundFinished get() = level.roundFinished

    override fun update(dtMs: Long, players: List<TrackedPlayer>, transform: FrameTransform?, settings: AppSettings) {
        if (roundFinished) return
        level.update(dtMs, players, transform, settings)
        if (level.won && number <= route.size) {
            // ObjectiveGame closes the finished game before we create its successor.
            retired += level.eliminatedSlots
            level = build(route[number - 1])
            number++
        }
    }

    override fun animateResults(dtMs: Long) = level.animateResults(dtMs)
    override fun draw(canvas: Canvas) = level.draw(canvas)
    override fun summary(): GameSummary {
        val info = level.summary()
        return info.copy(goal = listOfNotNull(levelLabel(number), info.goal).joinToString("  •  "))
    }
    override fun release() = level.release()
}
