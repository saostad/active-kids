package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import java.io.IOException

/** Cached 3D sprites, particle overlays, city skyline backdrop, and display font for Dino Stomp. */
internal class DinoStompAssets(
    val trex: Bitmap?,
    val ufo: Bitmap?,
    val robot: Bitmap?,
    val beetle: Bitmap?,
    val bug: Bitmap?,
    val fxBoom: Bitmap?,
    val fxBolt: Bitmap?,
    val iconFire: Bitmap?,
    val iconStar: Bitmap?,
    val fxRing: Bitmap?,
    val fxDirt: Bitmap?,
    val fxSpark: Bitmap?,
    val fxFlare: Bitmap?,
    val skylineBg: Bitmap?,
    val displayTypeface: Typeface?,
) {
    companion object {
        private var cachedContext: Context? = null
        private var cached: DinoStompAssets? = null

        fun load(context: Context?): DinoStompAssets {
            val appCtx = context?.applicationContext ?: return EMPTY
            synchronized(this) {
                cached?.takeIf { cachedContext === appCtx }?.let { return it }
                val font = runCatching {
                    Typeface.createFromAsset(appCtx.assets, "fruit_punch/LuckiestGuy-Regular.ttf")
                }.getOrNull()
                val loaded = DinoStompAssets(
                    trex = decode(appCtx, "trex.webp"),
                    ufo = decode(appCtx, "ufo.webp"),
                    robot = decode(appCtx, "robot.webp"),
                    beetle = decode(appCtx, "beetle.webp"),
                    bug = decode(appCtx, "bug.webp"),
                    fxBoom = decode(appCtx, "fx_boom.webp"),
                    fxBolt = decode(appCtx, "fx_bolt.webp"),
                    iconFire = decode(appCtx, "icon_fire.webp"),
                    iconStar = decode(appCtx, "icon_star.webp"),
                    fxRing = decode(appCtx, "fx_ring.webp"),
                    fxDirt = decode(appCtx, "fx_dirt.webp"),
                    fxSpark = decode(appCtx, "fx_spark.webp"),
                    fxFlare = decode(appCtx, "fx_flare.webp"),
                    skylineBg = decode(appCtx, "skyline_bg.webp"),
                    displayTypeface = font,
                )
                cachedContext = appCtx
                cached = loaded
                return loaded
            }
        }

        private fun decode(context: Context, name: String): Bitmap? = try {
            context.assets.open("dino_stomp/$name").use(BitmapFactory::decodeStream)
        } catch (_: IOException) {
            null
        }

        internal val EMPTY = DinoStompAssets(
            null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
        )
    }
}
