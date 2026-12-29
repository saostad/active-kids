package com.activekids.game.motion

import com.activekids.game.DisplayFont
import com.activekids.ActiveKidsApp
import com.activekids.i18n.tr
import java.lang.ref.WeakReference
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import java.io.IOException

/** Cached 3D wildlife sprites, camera props, savanna backdrop, and font for Animal Safari. */
internal class AnimalSafariAssets(
    private val sprites: Map<SafariAnimal, Bitmap?>,
    val camera: Bitmap?,
    val savannaBg: Bitmap?,
    val displayTypeface: Typeface?,
) {
    fun spriteFor(animal: SafariAnimal): Bitmap? = sprites[animal]

    companion object {
        private var cachedContext: WeakReference<Context>? = null
        private var cached: AnimalSafariAssets? = null

        fun load(context: Context?): AnimalSafariAssets {
            val appCtx = context?.applicationContext ?: return EMPTY
            synchronized(this) {
                cached?.takeIf { cachedContext?.get() === appCtx }?.let { return it }
                val font = DisplayFont.load(appCtx)
                val loaded = AnimalSafariAssets(
                    sprites = portraits(appCtx),
                    camera = decode(appCtx, "camera.webp"),
                    savannaBg = decode(appCtx, "valley.webp") ?: decode(appCtx, "savanna_bg.webp"),
                    displayTypeface = font,
                )
                cachedContext = WeakReference(appCtx)
                cached = loaded
                return loaded
            }
        }

        private fun portraits(context: Context): Map<SafariAnimal, Bitmap?> {
            val groups = listOf(
                "savanna" to listOf(SafariAnimal.EAGLE, SafariAnimal.FROG, SafariAnimal.FLAMINGO,
                    SafariAnimal.ELEPHANT, SafariAnimal.GIRAFFE, SafariAnimal.CRAB,
                    SafariAnimal.LION, SafariAnimal.MONKEY, SafariAnimal.RABBIT),
                "companions" to listOf(SafariAnimal.SEAL, SafariAnimal.OWL, SafariAnimal.CAT,
                    SafariAnimal.DUCK, SafariAnimal.HORSE, SafariAnimal.COW,
                    SafariAnimal.DOG, SafariAnimal.PARROT, SafariAnimal.CHICKEN),
            )
            return buildMap {
                for ((page, animals) in groups) {
                    // Downsample once while decoding. Each portrait is still larger than its largest card.
                    val sheet = decode(context, "$page.webp", sample = 2)
                    for ((i, animal) in animals.withIndex()) {
                        val sprite = sheet?.let {
                            val side = it.width / 3
                            Bitmap.createBitmap(it, i % 3 * side, i / 3 * side, side, side)
                        } ?: decode(context, "${animal.name.lowercase()}.webp")
                        put(animal, sprite)
                    }
                }
            }
        }

        private fun decode(context: Context, name: String, sample: Int = 1): Bitmap? = try {
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            context.assets.open("animal_safari/$name").use { BitmapFactory.decodeStream(it, null, options) }
                ?: throw IOException("Invalid bitmap")
        } catch (error: IOException) {
            (context as ActiveKidsApp).notices.fallback("safari-art-$name", tr("Animal Safari is using simplified artwork. Reinstall to restore the pictures.",
                    "تصاویر سادهٔ سافاری نمایش داده می‌شوند. برای بازیابی تصاویر، برنامه را دوباره نصب کنید."),
                "safari", "Read $name", error.toString(), "draw simplified card")
            null
        }

        internal val EMPTY = AnimalSafariAssets(
            emptyMap(), null, null, null,
        )
    }
}
