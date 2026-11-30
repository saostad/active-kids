package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import java.io.IOException

/** Cached 3D whitewater sprites, splash particles, and display font for River Kayak. */
internal class RiverKayakAssets(
    val canoe: Bitmap?,
    val rock: Bitmap?,
    val wood: Bitmap?,
    val wave: Bitmap?,
    val droplet: Bitmap?,
    val star: Bitmap?,
    val trophy: Bitmap?,
    val lifebuoy: Bitmap?,
    val pine: Bitmap?,
    val fxSplash: Bitmap?,
    val fxRing: Bitmap?,
    val realBoulder: Bitmap?,
    val realDriftwood: Bitmap?,
    val displayTypeface: Typeface?,
) {
    companion object {
        private var cachedContext: Context? = null
        private var cached: RiverKayakAssets? = null

        fun load(context: Context?): RiverKayakAssets {
            val appCtx = context?.applicationContext ?: return EMPTY
            synchronized(this) {
                cached?.takeIf { cachedContext === appCtx }?.let { return it }
                val font = runCatching {
                    Typeface.createFromAsset(appCtx.assets, "fruit_punch/LuckiestGuy-Regular.ttf")
                }.getOrNull()
                val loaded = RiverKayakAssets(
                    canoe = decode(appCtx, "canoe.webp"),
                    rock = decode(appCtx, "rock.webp"),
                    wood = decode(appCtx, "wood.webp"),
                    wave = decode(appCtx, "wave.webp"),
                    droplet = decode(appCtx, "droplet.webp"),
                    star = decode(appCtx, "star.webp"),
                    trophy = decode(appCtx, "trophy.webp"),
                    lifebuoy = decode(appCtx, "lifebuoy.webp"),
                    pine = decode(appCtx, "pine.webp"),
                    fxSplash = decode(appCtx, "fx_splash.webp"),
                    fxRing = decode(appCtx, "fx_ring.webp"),
                    realBoulder = decode(appCtx, "real_boulder.webp"),
                    realDriftwood = decode(appCtx, "real_driftwood.webp"),
                    displayTypeface = font,
                )
                cachedContext = appCtx
                cached = loaded
                return loaded
            }
        }

        private fun decode(context: Context, name: String): Bitmap? = try {
            context.assets.open("river_kayak/$name").use(BitmapFactory::decodeStream)
        } catch (_: IOException) {
            null
        }

        internal val EMPTY = RiverKayakAssets(
            null, null, null, null, null, null, null, null, null, null, null, null, null, null,
        )
    }
}
