package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.activekids.ActiveKidsApp
import com.activekids.i18n.tr
import java.io.IOException
import java.lang.ref.WeakReference

internal class PenguinParadeAssets(
    val fishSalmon: Bitmap?,
    val fishArcticBlue: Bitmap?,
    val fishGolden: Bitmap?,
    val penguinHero: Bitmap?,
    val snowbankIce: Bitmap?,
    val fjord: Bitmap?,
    val slides: Bitmap?,
) {
    companion object {
        private var cachedContext: WeakReference<Context>? = null
        private var cached: PenguinParadeAssets? = null

        fun load(context: Context?): PenguinParadeAssets {
            val appCtx = context?.applicationContext ?: return EMPTY
            synchronized(this) {
                cached?.takeIf { cachedContext?.get() === appCtx }?.let { return it }
                val loaded = PenguinParadeAssets(
                    fishSalmon = decode(appCtx, "fish_salmon.webp"),
                    fishArcticBlue = decode(appCtx, "fish_arctic_blue.webp"),
                    fishGolden = decode(appCtx, "fish_golden.webp"),
                    penguinHero = decode(appCtx, "penguin_hero.webp"),
                    snowbankIce = decode(appCtx, "snowbank_ice.webp"),
                    fjord = decode(appCtx, "fjord.webp"),
                    slides = decode(appCtx, "slides.webp"),
                )
                cachedContext = WeakReference(appCtx)
                cached = loaded
                return loaded
            }
        }

        private fun decode(context: Context, name: String): Bitmap? = try {
            context.assets.open("penguin_parade/$name").use(BitmapFactory::decodeStream)
                ?: throw IOException("Unreadable artwork")
        } catch (e: IOException) {
            (context.applicationContext as? ActiveKidsApp)?.notices?.fallback("penguin-art",
                tr("Some ice artwork is unavailable. Reinstall to restore it.", "چند تصویر یخچال در دسترس نیست. برنامه را دوباره نصب کنید."),
                "penguin", "Load $name", e.javaClass.simpleName, "simplified glacier or penguin")
            null
        }

        private val EMPTY = PenguinParadeAssets(null, null, null, null, null, null, null)
    }
}
