package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import java.io.IOException

/** Cached 3D sprites, beach horizon props, sky backdrop, and display font for Balloon Volley. */
internal class BalloonVolleyAssets(
    val balloon: Bitmap?,
    val volleyball: Bitmap?,
    val partyPopper: Bitmap?,
    val confettiBall: Bitmap?,
    val sun: Bitmap?,
    val palm: Bitmap?,
    val star: Bitmap?,
    val umbrella: Bitmap?,
    val fxRing: Bitmap?,
    val fxSpark: Bitmap?,
    val fxTwirl: Bitmap?,
    val skyBg: Bitmap?,
    val displayTypeface: Typeface?,
) {
    companion object {
        private var cachedContext: Context? = null
        private var cached: BalloonVolleyAssets? = null

        fun load(context: Context?): BalloonVolleyAssets {
            val appCtx = context?.applicationContext ?: return EMPTY
            synchronized(this) {
                cached?.takeIf { cachedContext === appCtx }?.let { return it }
                val font = runCatching {
                    Typeface.createFromAsset(appCtx.assets, "fruit_punch/LuckiestGuy-Regular.ttf")
                }.getOrNull()
                val loaded = BalloonVolleyAssets(
                    balloon = decode(appCtx, "balloon.webp"),
                    volleyball = decode(appCtx, "volleyball.webp"),
                    partyPopper = decode(appCtx, "party_popper.webp"),
                    confettiBall = decode(appCtx, "confetti_ball.webp"),
                    sun = decode(appCtx, "sun.webp"),
                    palm = decode(appCtx, "palm.webp"),
                    star = decode(appCtx, "star.webp"),
                    umbrella = decode(appCtx, "umbrella.webp"),
                    fxRing = decode(appCtx, "fx_ring.webp"),
                    fxSpark = decode(appCtx, "fx_spark.webp"),
                    fxTwirl = decode(appCtx, "fx_twirl.webp"),
                    skyBg = decode(appCtx, "sky_bg.webp"),
                    displayTypeface = font,
                )
                cachedContext = appCtx
                cached = loaded
                return loaded
            }
        }

        private fun decode(context: Context, name: String): Bitmap? = try {
            context.assets.open("balloon_volley/$name").use(BitmapFactory::decodeStream)
        } catch (_: IOException) {
            null
        }

        internal val EMPTY = BalloonVolleyAssets(
            null, null, null, null, null, null, null, null, null, null, null, null, null,
        )
    }
}
