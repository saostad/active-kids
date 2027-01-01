package com.activekids.game.motion

import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.core.graphics.withScale
import com.activekids.R
import com.activekids.game.Chapter
import com.activekids.app
import java.util.concurrent.CompletableFuture

/** The art build bakes joint animation once. Only the current chapter's sheets enter memory. */
internal class StreetZombieArt(resources: Resources, chapter: Chapter?) {
    private val cast = when (chapter) {
        Chapter.ROOF -> 8..15
        Chapter.MARKET -> 16..23
        Chapter.HALL -> 0..7
        else -> 0..5
    }
    private val sheets = CompletableFuture.supplyAsync {
        cast.map { costume ->
            checkNotNull(BitmapFactory.decodeResource(resources, sprites[costume])) {
                "Missing Zombie Street costume $costume"
            }.also { it.prepareToDraw() }
        }
    }
    // Fail through the game engine before a corrupted sheet can become an invisible target.
    val ready get() = sheets.isDone && sheets.join().isNotEmpty()
    private val painter = Painter()

    fun draw(canvas: Canvas, costume: Int, frame: Int, x: Float, feet: Float, height: Float,
             widthScale: Float, alpha: Int, mirror: Boolean = false) {
        val sheet = sheets.join()[costume - cast.first]
        if (mirror) canvas.withScale(-1f, 1f, x, feet) {
            painter.draw(this, sheet, frame, x, feet, height, widthScale, alpha)
        } else painter.draw(canvas, sheet, frame, x, feet, height, widthScale, alpha)
    }

    private class Painter {
        private val src = Rect()
        private val dst = RectF()
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

        fun draw(canvas: Canvas, sheet: Bitmap, frame: Int, x: Float, feet: Float, height: Float,
                 widthScale: Float, alpha: Int) {
            val falling = frame >= StreetAnimation.FALL_START
            val cell = if (falling) frame - StreetAnimation.FALL_START else frame
            val columns = if (falling) StreetAnimation.FALL_COLUMNS else StreetAnimation.COLUMNS
            val w = sheet.width / columns
            val h = sheet.height / StreetAnimation.ROWS
            val left = cell % columns * w
            val top = (cell / columns + if (falling) StreetAnimation.FALL_START / StreetAnimation.COLUMNS else 0) * h
            src.set(left, top, left + w, top + h)
            // The wider camera framing fits the longer legs and headgear. Restore the
            // original world scale on both axes, anchored at the sole, even during falls.
            val cellHeight = height * CELL_SCALE
            val half = cellHeight * widthScale * w / h / 2
            // Projected floor of the Blender camera. Preserve foot lift, including airborne running frames.
            val bottom = feet + cellHeight * (1f - FLOOR)
            dst.set(x - half, bottom - cellHeight, x + half, bottom)
            paint.alpha = alpha
            canvas.drawBitmap(sheet, src, dst, paint)
        }
    }

    companion object {
        // Metres per sprite cell, relative to the original projection in zombie_walker.py.
        private const val CELL_SCALE = 2.58f / 2.42f
        // 0.5 + camera target height * cos(tilt) / orthographic scale.
        private const val FLOOR = .92118f
        private val sprites = intArrayOf(
            R.drawable.zombie_spikes, R.drawable.zombie_bandage, R.drawable.zombie_messy,
            R.drawable.zombie_bun, R.drawable.zombie_bowl, R.drawable.zombie_bow,
            R.drawable.zombie_bellhop, R.drawable.zombie_chef,
            R.drawable.zombie_power, R.drawable.zombie_courier, R.drawable.zombie_radio,
            R.drawable.zombie_lamp, R.drawable.zombie_climber, R.drawable.zombie_guard,
            R.drawable.zombie_weld, R.drawable.zombie_pilot,
            R.drawable.zombie_checkout, R.drawable.zombie_produce, R.drawable.zombie_bread,
            R.drawable.zombie_ice, R.drawable.zombie_pizza, R.drawable.zombie_flowers,
            R.drawable.zombie_fish, R.drawable.zombie_freight,
        )
        private val emblem = Painter()
        private var menuSheet: Bitmap? = null

        fun drawEmblem(canvas: Canvas, context: Context?, x: Float, feet: Float, height: Float, age: Long) {
            if (context == null) return
            val sheet = menuSheet ?: checkNotNull(BitmapFactory.decodeResource(context.resources,
                R.drawable.zombie_bandage, BitmapFactory.Options().apply { inSampleSize = 2 })).also { menuSheet = it }
            val frame = StreetAnimation.strideFrame(age, context.app.settings.settings.value.mechanics.zombieStrideSeconds * 1000f)
            emblem.draw(canvas, sheet, frame, x, feet, height, 1f, 255)
        }
    }
}
