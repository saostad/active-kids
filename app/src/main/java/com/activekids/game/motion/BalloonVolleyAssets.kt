package com.activekids.game.motion

import com.activekids.ActiveKidsApp
import com.activekids.game.DisplayFont
import com.activekids.i18n.tr
import java.lang.ref.WeakReference
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import java.io.IOException

/** Cached 3D sprites, beach horizon props, sky backdrop, and display font for Balloon Volley. */
internal class BalloonVolleyAssets(
    val balloon: Bitmap?,
    val volleyball: Bitmap?,
    val confettiBall: Bitmap?,
    val buddy: Bitmap?,
    val skyBg: Bitmap?,
    val displayTypeface: Typeface?,
) {
    companion object {
        private var cachedContext: WeakReference<Context>? = null
        private var cached: BalloonVolleyAssets? = null

        fun load(context: Context?): BalloonVolleyAssets {
            val appCtx = context?.applicationContext ?: return EMPTY
            synchronized(this) {
                cached?.takeIf { cachedContext?.get() === appCtx }?.let { return it }
                val font = DisplayFont.load(appCtx)
                val loaded = BalloonVolleyAssets(
                    balloon = decode(appCtx, "balloon.webp"),
                    volleyball = decode(appCtx, "volleyball.webp"),
                    confettiBall = decode(appCtx, "confetti_ball.webp"),
                    buddy = decode(appCtx, "buddy.webp"),
                    skyBg = decode(appCtx, "bay.webp") ?: decode(appCtx, "sky_bg.webp"),
                    displayTypeface = font,
                )
                cachedContext = WeakReference(appCtx)
                cached = loaded
                return loaded
            }
        }

        private fun decode(context: Context, name: String): Bitmap? = try {
            context.assets.open("balloon_volley/$name").use(BitmapFactory::decodeStream)
                ?: throw IOException("Unreadable artwork")
        } catch (e: IOException) {
            (context.applicationContext as? ActiveKidsApp)?.notices?.fallback("volley-art",
                tr("Beach artwork unavailable. Reinstall to restore it.", "تصاویر ساحل در دسترس نیست. برنامه را دوباره نصب کنید."),
                "volley", "Load $name", e.javaClass.simpleName, "simplified beach or equipment")
            null
        }

        internal val EMPTY = BalloonVolleyAssets(
            null, null, null, null, null, null,
        )
    }
}
