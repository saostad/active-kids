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

/** Cached visual sprites, textures, volcanic sky backdrop, and display font for Floor Is Lava. */
internal class FloorIsLavaAssets(
    val volcano: Bitmap?,
    val gemSapphire: Bitmap?,
    val gemEmerald: Bitmap?,
    val gemGold: Bitmap?,
    val crownRelic: Bitmap?,
    val iconFire: Bitmap?,
    val iconShield: Bitmap?,
    val plumes: Bitmap?,
    val fxSpark: Bitmap?,
    val islands: Bitmap?,
    val lavaBg: Bitmap?,
    val displayTypeface: Typeface?,
) {
    companion object {
        private var cachedContext: WeakReference<Context>? = null
        private var cached: FloorIsLavaAssets? = null

        fun load(context: Context?): FloorIsLavaAssets {
            val appCtx = context?.applicationContext ?: return EMPTY
            synchronized(this) {
                cached?.takeIf { cachedContext?.get() === appCtx }?.let { return it }
                val font = DisplayFont.load(appCtx)
                val loaded = FloorIsLavaAssets(
                    volcano = decode(appCtx, "volcano.webp"),
                    gemSapphire = decode(appCtx, "gem_sapphire.webp"),
                    gemEmerald = decode(appCtx, "gem_emerald.webp"),
                    gemGold = decode(appCtx, "gem_gold.webp"),
                    crownRelic = decode(appCtx, "crown_relic.webp"),
                    iconFire = decode(appCtx, "icon_fire.webp"),
                    iconShield = decode(appCtx, "icon_shield.webp"),
                    plumes = decode(appCtx, "magma.webp"),
                    fxSpark = decode(appCtx, "fx_spark.webp"),
                    islands = decode(appCtx, "islands.webp"),
                    lavaBg = decode(appCtx, "caldera.webp") ?: decode(appCtx, "lava_bg.webp"),
                    displayTypeface = font,
                )
                cachedContext = WeakReference(appCtx)
                cached = loaded
                return loaded
            }
        }

        private fun decode(context: Context, name: String): Bitmap? = try {
            context.assets.open("floor_is_lava/$name").use(BitmapFactory::decodeStream)
                ?: throw IOException("Unreadable artwork")
        } catch (e: IOException) {
            (context.applicationContext as? ActiveKidsApp)?.notices?.fallback("lava-art",
                tr("Some volcanic artwork is unavailable. Reinstall to restore it.", "چند تصویر آتشفشان در دسترس نیست. برنامه را دوباره نصب کنید."),
                "lava", "Load $name", e.javaClass.simpleName, "simplified islands or scenery")
            null
        }

        internal val EMPTY = FloorIsLavaAssets(
            null, null, null, null, null, null, null, null, null, null, null, null,
        )
    }
}
