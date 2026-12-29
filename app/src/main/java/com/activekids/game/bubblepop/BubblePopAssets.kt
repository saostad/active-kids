package com.activekids.game.bubblepop

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.activekids.ActiveKidsApp
import com.activekids.i18n.tr
import java.io.IOException

/**
 * Bubble Pop's Blender sprites (tools/blender/render_bubble_props.sh): six tinted soap bubbles, a gold star bubble, a
 * rainbow bubble and a spiky sea urchin. Any sprite that fails to load is drawn with the old vector shapes instead, and
 * the parent sees a notice.
 */
internal class BubblePopAssets(
    val tinted: List<Bitmap?>,
    val gold: Bitmap?,
    val rainbow: Bitmap?,
    val spiky: Bitmap?,
    val reef: Bitmap?,
) {
    companion object {
        /** Share of a bubble sprite's width the bubble itself fills (sphere radius 1 under a 2.5-unit camera). */
        const val BUBBLE_FILL = 0.8f
        /** Share of the urchin sprite's width its spike tips reach (1.03 units under a 2.9-unit camera). */
        const val SPIKY_FILL = 0.71f

        private var cachedContext: Context? = null
        private var cached: BubblePopAssets? = null

        fun load(context: Context?): BubblePopAssets {
            val appCtx = context?.applicationContext ?: return EMPTY
            synchronized(this) {
                cached?.takeIf { cachedContext === appCtx }?.let { return it }
                val missing = mutableListOf<String>()
                fun decode(name: String): Bitmap? = try {
                    appCtx.assets.open("bubble_pop/$name.webp").use(BitmapFactory::decodeStream)
                } catch (_: IOException) {
                    null
                } ?: null.also { missing += name }
                val loaded = BubblePopAssets(
                    tinted = List(BubblePopLogic.BUBBLE_COLORS) { decode("bubble_$it") },
                    gold = decode("bubble_gold"),
                    rainbow = decode("bubble_rainbow"),
                    spiky = decode("bubble_spiky"),
                    reef = decode("reef"),
                )
                if (missing.isNotEmpty()) {
                    (appCtx as? ActiveKidsApp)?.notices?.fallback("bubble-pop-art",
                        tr("Bubble Pop artwork is incomplete. Reinstall to restore it.", "تصویرهای بازی حباب کامل نیست. برنامه را دوباره نصب کنید."),
                        "bubble-pop", "load bubble artwork", "missing or invalid bitmap", "simplified artwork",
                        mapOf("assets" to missing.joinToString(",")))
                }
                cachedContext = appCtx
                cached = loaded
                return loaded
            }
        }

        internal val EMPTY = BubblePopAssets(List(BubblePopLogic.BUBBLE_COLORS) { null }, null, null, null, null)
    }
}
