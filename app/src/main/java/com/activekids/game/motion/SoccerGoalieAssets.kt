package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import java.io.IOException

/** Cached visual sprites, stadium backdrop, and arcade display font for Soccer Goalie. */
internal class SoccerGoalieAssets(
    val ballSoccer: Bitmap?,
    val trophyGold: Bitmap?,
    val iconCleat: Bitmap?,
    val iconFire: Bitmap?,
    val goalNetIcon: Bitmap?,
    val fxFlare: Bitmap?,
    val fxRing: Bitmap?,
    val fxStar: Bitmap?,
    val stadiumBg: Bitmap?,
    val displayTypeface: Typeface?,
) {
    companion object {
        private var cachedContext: Context? = null
        private var cached: SoccerGoalieAssets? = null

        fun load(context: Context?): SoccerGoalieAssets {
            val appCtx = context?.applicationContext ?: return EMPTY
            synchronized(this) {
                cached?.takeIf { cachedContext === appCtx }?.let { return it }
                val font = runCatching {
                    Typeface.createFromAsset(appCtx.assets, "fruit_punch/LuckiestGuy-Regular.ttf")
                }.getOrNull()
                val loaded = SoccerGoalieAssets(
                    ballSoccer = decode(appCtx, "ball_soccer.webp"),
                    trophyGold = decode(appCtx, "trophy_gold.webp"),
                    iconCleat = decode(appCtx, "icon_cleat.webp"),
                    iconFire = decode(appCtx, "icon_fire.webp"),
                    goalNetIcon = decode(appCtx, "goal_net_icon.webp"),
                    fxFlare = decode(appCtx, "fx_flare.webp"),
                    fxRing = decode(appCtx, "fx_ring.webp"),
                    fxStar = decode(appCtx, "fx_star.webp"),
                    stadiumBg = decode(appCtx, "stadium_bg.webp"),
                    displayTypeface = font,
                )
                cachedContext = appCtx
                cached = loaded
                return loaded
            }
        }

        private fun decode(context: Context, name: String): Bitmap? = try {
            context.assets.open("soccer_goalie/$name").use(BitmapFactory::decodeStream)
        } catch (_: IOException) {
            null
        }

        internal val EMPTY = SoccerGoalieAssets(
            null, null, null, null, null, null, null, null, null, null,
        )
    }
}
