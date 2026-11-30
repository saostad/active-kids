package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import java.io.IOException

/** Cached 3D sprites, particle overlays, and display font for Sky Glider. */
internal class SkyGliderAssets(
    val wing: Bitmap?,
    val feather: Bitmap?,
    val stormCloud: Bitmap?,
    val lightning: Bitmap?,
    val star: Bitmap?,
    val sun: Bitmap?,
    val cloud: Bitmap?,
    val compass: Bitmap?,
    val kite: Bitmap?,
    val fxSpark: Bitmap?,
    val fxRing: Bitmap?,
    val realStormCloud: Bitmap?,
    val displayTypeface: Typeface?,
) {
    companion object {
        private var cachedContext: Context? = null
        private var cached: SkyGliderAssets? = null

        fun load(context: Context?): SkyGliderAssets {
            val appCtx = context?.applicationContext ?: return EMPTY
            synchronized(this) {
                cached?.takeIf { cachedContext === appCtx }?.let { return it }
                val font = runCatching {
                    Typeface.createFromAsset(appCtx.assets, "fruit_punch/LuckiestGuy-Regular.ttf")
                }.getOrNull()
                val loaded = SkyGliderAssets(
                    wing = decode(appCtx, "wing.webp"),
                    feather = decode(appCtx, "feather.webp"),
                    stormCloud = decode(appCtx, "storm_cloud.webp"),
                    lightning = decode(appCtx, "lightning.webp"),
                    star = decode(appCtx, "star.webp"),
                    sun = decode(appCtx, "sun.webp"),
                    cloud = decode(appCtx, "cloud.webp"),
                    compass = decode(appCtx, "compass.webp"),
                    kite = decode(appCtx, "kite.webp"),
                    fxSpark = decode(appCtx, "fx_spark.webp"),
                    fxRing = decode(appCtx, "fx_ring.webp"),
                    realStormCloud = decode(appCtx, "real_storm_cloud.webp"),
                    displayTypeface = font,
                )
                cachedContext = appCtx
                cached = loaded
                return loaded
            }
        }

        private fun decode(context: Context, name: String): Bitmap? = try {
            context.assets.open("sky_glider/$name").use(BitmapFactory::decodeStream)
        } catch (_: IOException) {
            null
        }

        internal val EMPTY = SkyGliderAssets(
            null, null, null, null, null, null, null, null, null, null, null, null, null,
        )
    }
}
