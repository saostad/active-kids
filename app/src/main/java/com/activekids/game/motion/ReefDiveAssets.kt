package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.IOException

/** Cached photorealistic marine cutouts for Reef Dive. */
internal class ReefDiveAssets(
    val realClam: Bitmap?,
    val realJellyfish: Bitmap?,
) {
    companion object {
        private var cachedContext: Context? = null
        private var cached: ReefDiveAssets? = null

        fun load(context: Context?): ReefDiveAssets {
            val appCtx = context?.applicationContext ?: return EMPTY
            synchronized(this) {
                cached?.takeIf { cachedContext === appCtx }?.let { return it }
                val loaded = ReefDiveAssets(
                    realClam = decode(appCtx, "real_clam.webp"),
                    realJellyfish = decode(appCtx, "real_jellyfish.webp"),
                )
                cachedContext = appCtx
                cached = loaded
                return loaded
            }
        }

        private fun decode(context: Context, name: String): Bitmap? = try {
            context.assets.open("reef_dive/$name").use(BitmapFactory::decodeStream)
        } catch (_: IOException) {
            null
        }

        internal val EMPTY = ReefDiveAssets(null, null)
    }
}
