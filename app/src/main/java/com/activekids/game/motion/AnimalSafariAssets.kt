package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import java.io.IOException

/** Cached 3D wildlife sprites, camera props, savanna backdrop, and font for Animal Safari. */
internal class AnimalSafariAssets(
    val eagle: Bitmap?,
    val frog: Bitmap?,
    val flamingo: Bitmap?,
    val elephant: Bitmap?,
    val giraffe: Bitmap?,
    val crab: Bitmap?,
    val paw: Bitmap?,
    val camera: Bitmap?,
    val leaf: Bitmap?,
    val star: Bitmap?,
    val fxSpark: Bitmap?,
    val fxRing: Bitmap?,
    val savannaBg: Bitmap?,
    val displayTypeface: Typeface?,
) {
    fun spriteFor(animal: SafariAnimal): Bitmap? = when (animal) {
        SafariAnimal.EAGLE -> eagle
        SafariAnimal.FROG -> frog
        SafariAnimal.FLAMINGO -> flamingo
        SafariAnimal.ELEPHANT -> elephant
        SafariAnimal.GIRAFFE -> giraffe
        SafariAnimal.CRAB -> crab
    }

    companion object {
        private var cachedContext: Context? = null
        private var cached: AnimalSafariAssets? = null

        fun load(context: Context?): AnimalSafariAssets {
            val appCtx = context?.applicationContext ?: return EMPTY
            synchronized(this) {
                cached?.takeIf { cachedContext === appCtx }?.let { return it }
                val font = runCatching {
                    Typeface.createFromAsset(appCtx.assets, "fruit_punch/LuckiestGuy-Regular.ttf")
                }.getOrNull()
                val loaded = AnimalSafariAssets(
                    eagle = decode(appCtx, "eagle.webp"),
                    frog = decode(appCtx, "frog.webp"),
                    flamingo = decode(appCtx, "flamingo.webp"),
                    elephant = decode(appCtx, "elephant.webp"),
                    giraffe = decode(appCtx, "giraffe.webp"),
                    crab = decode(appCtx, "crab.webp"),
                    paw = decode(appCtx, "paw.webp"),
                    camera = decode(appCtx, "camera.webp"),
                    leaf = decode(appCtx, "leaf.webp"),
                    star = decode(appCtx, "star.webp"),
                    fxSpark = decode(appCtx, "fx_spark.webp"),
                    fxRing = decode(appCtx, "fx_ring.webp"),
                    savannaBg = decode(appCtx, "savanna_bg.webp"),
                    displayTypeface = font,
                )
                cachedContext = appCtx
                cached = loaded
                return loaded
            }
        }

        private fun decode(context: Context, name: String): Bitmap? = try {
            context.assets.open("animal_safari/$name").use(BitmapFactory::decodeStream)
        } catch (_: IOException) {
            null
        }

        internal val EMPTY = AnimalSafariAssets(
            null, null, null, null, null, null, null, null, null, null, null, null, null, null,
        )
    }
}
