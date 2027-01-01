package com.activekids.game.bubblepop

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.withSave
import com.activekids.game.GameSpace
import com.activekids.game.motion.SeeThroughStage
import kotlin.math.sin

/** A distant shoal and drifting motes move independently of the play field. */
internal class ReefScene(private val reef: Bitmap?, opacity: Int) {
    private val lagoon = SeeThroughStage(opacity, tint = 0x01213E, topAlpha = 0x29, bottomAlpha = 0x4A, edgeAlpha = 0x36)
    private val dusk = SeeThroughStage(opacity, tint = 0x371460, topAlpha = 0x4C, bottomAlpha = 0x63, edgeAlpha = 0x36)
    private val bounds = RectF(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shaft = Paint().apply {
        shader = LinearGradient(0f, 0f, 0f, 705f, 0x24A7FFFB, 0x00A7FFFB, Shader.TileMode.CLAMP)
    }
    private val ray = Path().apply {
        moveTo(0f, 0f); lineTo(70f, 0f); lineTo(-110f, 710f); lineTo(-310f, 710f); close()
    }
    private val fish = Path().apply {
        moveTo(-27f, 0f)
        quadTo(-7f, -22f, 18f, -9f)
        quadTo(31f, -2f, 27f, 4f)
        quadTo(6f, 20f, -27f, 0f)
    }
    private val tail = Path().apply { moveTo(-21f, 0f); lineTo(-39f, -12f); lineTo(-36f, 10f); close() }

    fun draw(canvas: Canvas, clockMs: Long, fever: Boolean, scene: Bitmap? = null) {
        val t = clockMs * .001f
        val stage = if (fever) dusk else lagoon
        stage.backdrop(canvas) {
            paint.color = -1
            (scene ?: reef)?.let { canvas.drawBitmap(it, null, bounds, paint) }
            for (i in 0..4) canvas.withSave {
                translate(310f + i * 350f + sin(t * .47f + i) * 64f, 0f)
                drawPath(ray, shaft)
            }
            for (i in 0 until 26) {
                val y = GameSpace.HEIGHT - (i * 149f + t * (26f + i % 7 * 7f)) % GameSpace.HEIGHT
                val x = (i * 451f) % GameSpace.WIDTH + 19f * sin(t + i)
                paint.color = 0x60BBF7FF
                canvas.drawCircle(x, y, 1.8f + i % 4, paint)
            }
            for (school in 0..1) {
                val distance = (t * (84f + 29 * school) + school * 1290f) % (GameSpace.WIDTH + 390f)
                val cx = if (school == 0) distance - 85f else GameSpace.WIDTH - distance + 85f
                val cy = if (school == 0) 294f else 770f
                val direction = if (school == 0) 1f else -1f
                for (i in 0..5) canvas.withSave {
                    val wave = sin(5f * t + i)
                    translate(cx - direction * (52f * i + 5f * wave), cy + 52f * sin(t * .7f + i * 2f))
                    val size = 1f - i * .072f
                    scale(direction * size, size)
                    rotate(wave * 5f)
                    paint.color = 0xB5094664.toInt()
                    drawPath(fish, paint)
                    withSave {
                        scale(.68f + .31f * wave, 1f, -21f, 0f)
                        drawPath(tail, paint)
                    }
                    paint.color = 0x8E8BEDE7.toInt()
                    drawOval(-12f, -7f, 18f, -3f, paint)
                    drawCircle(18f, 0f, 2.5f, paint)
                }
            }
        }
    }
}
