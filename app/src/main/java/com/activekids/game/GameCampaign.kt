package com.activekids.game

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Canvas
import com.activekids.R
import com.activekids.game.bubblepop.BubblePopGame
import com.activekids.game.motion.TimedMotionGame
import java.util.concurrent.CompletableFuture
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
    ORBIT(GameKind.METEOR_SHIELD, "Fragment Orbit", "مدار بلورها"),
    ISLANDS(GameKind.DUCK_POND, "Reed Islands", "جزیره‌های نی‌زار"),
    HALL(GameKind.ZOMBIE_STREET, "Inside the hotel", "داخل ساختمان"),
    ROOF(GameKind.ZOMBIE_STREET, "Rooftop Rescue", "نجات روی بام"),
    MARKET(GameKind.ZOMBIE_STREET, "Grocery Run", "سوپرمارکت"),
    ENCORE(GameKind.MAGIC_PIANO, "Mirror Keys", "کلیدهای آینه‌ای"),
    TWINS(GameKind.DAWNWING, "Twin Suns", "دو خورشید"),
    CORAL(GameKind.PEARL_QUEST, "Coral City", "شهر مرجانی"),
    AIRSHIP(GameKind.PEARL_QUEST, "Sky Harbor", "بندر ابرها"),
    OBSERVATORY(GameKind.PEARL_QUEST, "Palace of Stars", "کاخ ستاره‌ها");

    val scene get() = when (this) {
        PEARLS -> R.drawable.chapter_pearls
        BRIDGE -> R.drawable.chapter_bridge
        PAIRS -> R.drawable.chapter_pairs
        ROOF -> R.drawable.chapter_roof
        MARKET -> R.drawable.chapter_market
        ORCHARD -> R.drawable.chapter_orchard
        CROSSES -> R.drawable.chapter_crosses
        WIND -> R.drawable.chapter_wind
        SPOTLIGHT -> R.drawable.chapter_spotlight
        CHANNEL -> R.drawable.chapter_channel
        ORBIT -> R.drawable.chapter_orbit
        ISLANDS -> R.drawable.chapter_islands
        ENCORE -> R.drawable.chapter_encore
        TWINS -> R.drawable.chapter_twins
        CORAL -> R.drawable.pearl_reef
        AIRSHIP -> R.drawable.pearl_sky
        OBSERVATORY -> R.drawable.pearl_stars
        else -> null
    }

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
    context: Context?,
    private val build: (Chapter?) -> ObjectiveGame,
) : Game {
    var number = start
        private set
    var level = build(route.getOrNull(start - 2))
        private set
    // Decode while the previous level plays. On a direct retry keep the countdown stopped
    // until the image is ready. Decode errors propagate to the engine's visible error handler.
    private val art = context?.resources?.let { resources ->
        route.mapNotNull { chapter ->
            chapter.scene?.let { resource ->
                chapter to CompletableFuture.supplyAsync {
                    checkNotNull(BitmapFactory.decodeResource(resources, resource)) { "Missing scene $chapter" }
                }
            }
        }.toMap()
    }.orEmpty()
    private var attached: Chapter? = null
    private val retired = mutableSetOf<Int>()
    val eliminatedSlots get() = if (retired.isEmpty()) level.eliminatedSlots else retired + level.eliminatedSlots
    val chapter get() = route.getOrNull(number - 2)
    val preparingScene get() = chapter != null && attached != chapter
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
        val current = chapter
        if (current != null && attached != current) {
            art[current]?.let { loading ->
                if (!loading.isDone) return
                val bitmap = loading.join()
                when (val target = level.innerGame) {
                    is TimedMotionGame -> target.chapterBackdrop = bitmap
                    is BubblePopGame -> target.chapterBackdrop = bitmap
                }
            }
            attached = current
        }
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
