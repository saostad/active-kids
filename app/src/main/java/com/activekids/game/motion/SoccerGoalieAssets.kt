package com.activekids.game.motion

import com.activekids.game.DisplayFont
import com.activekids.ActiveKidsApp
import com.activekids.i18n.tr
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LightingColorFilter
import android.graphics.Paint
import android.graphics.Typeface
import androidx.core.graphics.createBitmap
import java.io.IOException
import java.lang.ref.WeakReference

/** Cached visual sprites, stadium backdrop, and arcade display font for Soccer Goalie. */
internal class SoccerGoalieAssets(
    val ballSoccer: Bitmap?,
    val trophyGold: Bitmap?,
    val fxFlare: Bitmap?,
    val fxRing: Bitmap?,
    val fxStar: Bitmap?,
    val striker: Bitmap?,
    val stadiumBg: Bitmap?,
    val displayTypeface: Typeface?,
) {
    // Prepare once with the other sprites. The first golden shot uses the same draw path as any
    // other ball, without compiling a lighting shader on its first frame.
    val goldBall = ballSoccer?.let { ball ->
        val golden = createBitmap(ball.width, ball.height)
        val paint = Paint().apply { colorFilter = LightingColorFilter(0xFFFFC92E.toInt(), 0x002A1400) }
        Canvas(golden).drawBitmap(ball, 0f, 0f, paint)
        golden.prepareToDraw()
        golden
    }

    companion object {
        private var cachedContext: WeakReference<Context>? = null
        private var cached: SoccerGoalieAssets? = null

        fun load(context: Context?): SoccerGoalieAssets {
            val appCtx = context?.applicationContext ?: return EMPTY
            synchronized(this) {
                cached?.takeIf { cachedContext?.get() === appCtx }?.let { return it }
                val font = DisplayFont.load(appCtx)
                val loaded = SoccerGoalieAssets(
                    ballSoccer = decode(appCtx, "ball_soccer.webp"),
                    trophyGold = decode(appCtx, "trophy_gold.webp"),
                    fxFlare = decode(appCtx, "fx_flare.webp"),
                    fxRing = decode(appCtx, "fx_ring.webp"),
                    fxStar = decode(appCtx, "fx_star.webp"),
                    striker = decode(appCtx, "striker.webp"),
                    stadiumBg = decode(appCtx, "arena.webp") ?: decode(appCtx, "stadium_bg.webp"),
                    displayTypeface = font,
                )
                cachedContext = WeakReference(appCtx)
                cached = loaded
                return loaded
            }
        }

        private fun decode(context: Context, name: String): Bitmap? = try {
            context.assets.open("soccer_goalie/$name").use(BitmapFactory::decodeStream)
                ?: throw IOException("Unreadable artwork")
        } catch (e: IOException) {
            (context.applicationContext as? ActiveKidsApp)?.notices?.fallback("keeper-art",
                tr("Some stadium artwork is unavailable. Reinstall to restore it.", "برخی تصاویر ورزشگاه در دسترس نیست. برنامه را دوباره نصب کنید."),
                "soccer", "Load $name", e.javaClass.simpleName, "simplified pitch or striker")
            null
        }

        internal val EMPTY = SoccerGoalieAssets(
            null, null, null, null, null, null, null, null,
        )
    }
}
