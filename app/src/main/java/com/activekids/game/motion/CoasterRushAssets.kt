package com.activekids.game.motion

import com.activekids.game.DisplayFont
import com.activekids.ActiveKidsApp
import com.activekids.i18n.tr
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import java.io.IOException

/** Cached 3D roller coaster props, action sprites, and display font for Coaster Rush. */
internal class CoasterRushAssets(
    val coaster: Bitmap?,
    val handsUp: Bitmap?,
    val leftArrow: Bitmap?,
    val rightArrow: Bitmap?,
    val downArrow: Bitmap?,
    val star: Bitmap?,
    val fire: Bitmap?,
    val ticket: Bitmap?,
    val sparkles: Bitmap?,
    val fxRing: Bitmap?,
    val fxSpark: Bitmap?,
    val displayTypeface: Typeface?,
) {
    fun spriteFor(action: CoasterAction): Bitmap? = when (action) {
        CoasterAction.HANDS_UP -> handsUp
        CoasterAction.LEAN_LEFT -> leftArrow
        CoasterAction.LEAN_RIGHT -> rightArrow
        CoasterAction.DUCK -> downArrow
    }

    companion object {
        private var cachedContext: Context? = null
        private var cached: CoasterRushAssets? = null

        fun load(context: Context?): CoasterRushAssets {
            val appCtx = context?.applicationContext ?: return EMPTY
            synchronized(this) {
                cached?.takeIf { cachedContext === appCtx }?.let { return it }
                val font = DisplayFont.load(appCtx)
                val loaded = CoasterRushAssets(
                    coaster = decode(appCtx, "coaster.webp"),
                    handsUp = decode(appCtx, "hands_up.webp"),
                    leftArrow = decode(appCtx, "left_arrow.webp"),
                    rightArrow = decode(appCtx, "right_arrow.webp"),
                    downArrow = decode(appCtx, "down_arrow.webp"),
                    star = decode(appCtx, "star.webp"),
                    fire = decode(appCtx, "fire.webp"),
                    ticket = decode(appCtx, "ticket.webp"),
                    sparkles = decode(appCtx, "sparkles.webp"),
                    fxRing = decode(appCtx, "fx_ring.webp"),
                    fxSpark = decode(appCtx, "fx_spark.webp"),
                    displayTypeface = font,
                )
                cachedContext = appCtx
                cached = loaded
                return loaded
            }
        }

        private fun decode(context: Context, name: String): Bitmap? = try {
            context.assets.open("coaster_rush/$name").use(BitmapFactory::decodeStream)
                ?: throw IOException("Unreadable image")
        } catch (e: IOException) {
            (context.applicationContext as? ActiveKidsApp)?.notices?.fallback("coaster-icons",
                tr("Coaster Rush is using simpler icons. Reinstall to restore them.", "نشانه‌های ترن ساده شده‌اند. برنامه را دوباره نصب کنید."),
                "coaster-rush", "Load $name", e.javaClass.simpleName, "draw arrows")
            null
        }

        internal val EMPTY = CoasterRushAssets(
            null, null, null, null, null, null, null, null, null, null, null, null,
        )
    }
}
