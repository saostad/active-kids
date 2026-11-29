package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.IOException

internal class MeteorShieldAssets(
    val nebula: Bitmap?,
    val meteor: Bitmap?,
    val station: Bitmap?,
    val interceptor: Bitmap?,
    val crystal: Bitmap?,
) {
    companion object {
        private var cachedContext: Context? = null
        private var cached: MeteorShieldAssets? = null

        fun load(context: Context?): MeteorShieldAssets {
            val appCtx = context?.applicationContext ?: return EMPTY
            synchronized(this) {
                cached?.takeIf { cachedContext === appCtx }?.let { return it }
                val loaded = MeteorShieldAssets(
                    nebula = decode(appCtx, "nebula.webp"),
                    meteor = decode(appCtx, "meteor.webp"),
                    station = decode(appCtx, "station.webp"),
                    interceptor = decode(appCtx, "interceptor.webp"),
                    crystal = decode(appCtx, "crystal.webp"),
                )
                cachedContext = appCtx
                cached = loaded
                return loaded
            }
        }

        private fun decode(context: Context, name: String): Bitmap? = try {
            context.assets.open("meteor_shield/$name").use(BitmapFactory::decodeStream)
        } catch (_: IOException) {
            null
        }

        internal val EMPTY = MeteorShieldAssets(null, null, null, null, null)
    }
}
