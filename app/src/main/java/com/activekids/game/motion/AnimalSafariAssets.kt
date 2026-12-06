package com.activekids.game.motion

import com.activekids.game.DisplayFont
import com.activekids.ActiveKidsApp
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import java.io.IOException

/** Cached 3D wildlife sprites, camera props, savanna backdrop, and font for Animal Safari. */
internal class AnimalSafariAssets(
    private val sprites: Map<SafariAnimal, Bitmap?>,
    val paw: Bitmap?,
    val camera: Bitmap?,
    val leaf: Bitmap?,
    val star: Bitmap?,
    val fxSpark: Bitmap?,
    val fxRing: Bitmap?,
    val savannaBg: Bitmap?,
    val displayTypeface: Typeface?,
) {
    fun spriteFor(animal: SafariAnimal): Bitmap? = sprites[animal]

    companion object {
        private var cachedContext: Context? = null
        private var cached: AnimalSafariAssets? = null

        fun load(context: Context?): AnimalSafariAssets {
            val appCtx = context?.applicationContext ?: return EMPTY
            synchronized(this) {
                cached?.takeIf { cachedContext === appCtx }?.let { return it }
                val font = DisplayFont.load(appCtx)
                val loaded = AnimalSafariAssets(
                    sprites = SafariAnimal.entries.associateWith { decode(appCtx, "${it.name.lowercase()}.webp") },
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
            context.assets.open("animal_safari/$name").use(BitmapFactory::decodeStream) ?: throw IOException("Invalid bitmap")
        } catch (error: IOException) {
            (context as ActiveKidsApp).notices.fallback("safari-art-$name", "Animal Safari is using simplified artwork. Reinstall to restore the pictures.",
                "safari", "Read $name", error.toString(), "draw simplified card")
            null
        }

        internal val EMPTY = AnimalSafariAssets(
            emptyMap(), null, null, null, null, null, null, null, null,
        )
    }
}
