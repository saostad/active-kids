package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.IOException

internal class PenguinParadeAssets(
    val fishSalmon: Bitmap?,
    val fishArcticBlue: Bitmap?,
    val fishGolden: Bitmap?,
    val penguinHero: Bitmap?,
    val snowbankIce: Bitmap?,
    val boostGate: Bitmap?,
) {
    companion object {
        private var cachedContext: Context? = null
        private var cached: PenguinParadeAssets? = null

        fun load(context: Context?): PenguinParadeAssets {
            val appCtx = context?.applicationContext ?: return EMPTY
            synchronized(this) {
                cached?.takeIf { cachedContext === appCtx }?.let { return it }
                val loaded = PenguinParadeAssets(
                    fishSalmon = decode(appCtx, "fish_salmon.webp"),
                    fishArcticBlue = decode(appCtx, "fish_arctic_blue.webp"),
                    fishGolden = decode(appCtx, "fish_golden.webp"),
                    penguinHero = decode(appCtx, "penguin_hero.webp"),
                    snowbankIce = decode(appCtx, "snowbank_ice.webp"),
                    boostGate = decode(appCtx, "boost_gate.webp"),
                )
                cachedContext = appCtx
                cached = loaded
                return loaded
            }
        }

        private fun decode(context: Context, name: String): Bitmap? = try {
            context.assets.open("penguin_parade/$name").use(BitmapFactory::decodeStream)
        } catch (_: IOException) {
            null
        }

        private val EMPTY = PenguinParadeAssets(null, null, null, null, null, null)
    }
}
