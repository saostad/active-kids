package com.activekids.game

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.activekids.ActiveKidsApp
import java.io.IOException

/**
 * Menu-card figures rendered by tools/blender/render_menu_icons.sh for games with no in-game
 * character art: the Active Kids runners posed for each activity, and the Horse Jump pony. A missing icon falls back to the vector emblem.
 */
internal object MenuIconAssets {
    private val FILES = mapOf(
        GameKind.BUBBLE_POP to "bubble_pop.webp",
        GameKind.JETSTREAM_RALLY to "jetstream_rally.webp",
        GameKind.HORSE_JUMP to "horse_jump.webp",
        GameKind.FREEZE_DANCE to "freeze_dance.webp",
        GameKind.YOGA_TRAINER to "yoga_trainer.webp",
        GameKind.YOGA_FLOW to "yoga_flow.webp",
        GameKind.MORNING_WORKOUT to "morning_workout.webp",
    )
    private var cachedContext: Context? = null
    private var cached: Map<GameKind, Bitmap> = emptyMap()

    fun icon(context: Context?, kind: GameKind): Bitmap? {
        val appCtx = context?.applicationContext ?: return null
        synchronized(this) {
            if (cachedContext !== appCtx) {
                cached = FILES.mapNotNull { (k, name) -> decode(appCtx, name)?.let { k to it } }.toMap()
                cachedContext = appCtx
            }
            return cached[kind]
        }
    }

    private fun decode(context: Context, name: String): Bitmap? {
        val notices = (context as? ActiveKidsApp)?.notices
        val bitmap = try {
            context.assets.open("menu/$name").use(BitmapFactory::decodeStream)
        } catch (e: IOException) {
            notices?.error("menu-icon-$name", "Some game menu art could not load. Reinstall Active Kids to restore it.",
                "game-menu", "Could not open menu artwork", e, mapOf("asset" to name))
            null
        }
        if (bitmap == null) {
            notices?.fallback("menu-icon-fallback-$name", "The game menu is using simplified artwork.",
                "game-menu", "load menu artwork", "missing or invalid bitmap", "vector emblem", mapOf("asset" to name))
        }
        return bitmap
    }
}
