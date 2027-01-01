package com.activekids.game.motion

import android.content.res.Resources
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.core.graphics.withSave
import com.activekids.R
import com.activekids.game.ArcadeArt
import com.activekids.i18n.tr
import java.util.concurrent.CompletableFuture

/** A shopping cart and an open hand remain readable after the introductory words retire. */
internal class GroceryArt(resources: Resources) {
    private val sprites = CompletableFuture.supplyAsync {
        listOf(R.drawable.market_shopper_bun, R.drawable.market_shopper_cap).map {
            checkNotNull(BitmapFactory.decodeResource(resources, it)) { "Missing shopper sprite" }
        }
    }
    // Propagate decode errors through GameEngine.update before a customer can enter.
    val ready get() = sprites.isDone && sprites.join().isNotEmpty()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val bounds = RectF()
    private val plaque = Path().apply {
        moveTo(-.42f, -1f)
        lineTo(.42f, -1f)
        lineTo(1f, -.42f)
        lineTo(1f, .42f)
        lineTo(.42f, 1f)
        lineTo(-.42f, 1f)
        lineTo(-1f, .42f)
        lineTo(-1f, -.42f)
        close()
    }

    fun draw(canvas: Canvas, shopper: StreetWalker, now: Long, aimed: Boolean, introduce: Boolean) {
        val image = sprites.join()[shopper.costume]
        val x = shopper.x(now)
        val foot = shopper.feet(now)
        val height = shopper.height(now)
        val half = height * image.width / image.height / 2f
        paint.color = 0x66131B2B
        canvas.drawOval(x - half * .75f, foot - height * .045f, x + half * .75f, foot + height * .025f, paint)
        paint.color = Color.WHITE
        bounds.set(x - half, foot - height, x + half, foot)
        canvas.drawBitmap(image, null, bounds, paint)

        val top = foot - height
        if (!aimed) stopSign(canvas, x, top - 54f, 40f)
        if (introduce) {
            ArcadeArt.drawOutlinedText(canvas, tr("Shopper", "مشتری"), x, top - if (aimed) 22f else 111f, 38f,
                0xFFFFDF73.toInt(), outlineWidth = 5f)
        }
    }

    fun stopSign(canvas: Canvas, x: Float, y: Float, radius: Float) = canvas.withSave {
        translate(x, y)
        scale(radius, radius)
        paint.color = 0xFF192334.toInt()
        drawPath(plaque, paint)
        scale(.92f, .92f)
        paint.color = 0xFFFFCB46.toInt()
        drawPath(plaque, paint)
        scale(.87f, .87f)
        paint.color = 0xFF123654.toInt()
        drawPath(plaque, paint)
        paint.color = Color.WHITE
        drawRoundRect(-.37f, -.10f, .5f, .71f, .35f, .35f, paint)
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = .18f
        drawLine(-.28f, .28f, -.28f, -.54f, paint)
        drawLine(-.05f, .20f, -.05f, -.73f, paint)
        drawLine(.18f, .20f, .18f, -.63f, paint)
        drawLine(.41f, .25f, .41f, -.38f, paint)
        paint.strokeWidth = .24f
        drawLine(-.15f, .50f, -.65f, -.03f, paint)
    }
}
