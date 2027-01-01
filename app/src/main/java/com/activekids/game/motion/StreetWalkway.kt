package com.activekids.game.motion

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.withSave

/** The bridge and aisles are built in metres. Project a whole plane in one draw, with
 * perspective-correct texture coordinates and no mesh subdivision or per-frame bitmaps. */
internal abstract class StreetWalkway(protected val eye: StreetCamera) {
    protected val sides = intArrayOf(-1, 1)
    protected val ink = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    protected val path = Path()
    protected val bounds = RectF()
    private val uv = FloatArray(8)
    private val screen = FloatArray(8)
    private val matrix = Matrix()
    private val amber = RadialGradient(0f, 0f, 1f, intArrayOf(0xDAFFECB3.toInt(), 0x78FFAD40, 0x00FF8720),
        floatArrayOf(0f, .22f, 1f), Shader.TileMode.CLAMP)

    abstract fun draw(canvas: Canvas, plate: Bitmap)

    protected class Surface(val bitmap: Bitmap) {
        val shader = BitmapShader(bitmap, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR)
        constructor(resources: Resources, id: Int) : this(checkNotNull(BitmapFactory.decodeResource(resources, id)))
        init { bitmap.setHasMipMap(true) }
    }

    private fun corner(i: Int, u: Float, v: Float, x: Float, y: Float) {
        uv[i] = u
        uv[i + 1] = v
        screen[i] = x
        screen[i + 1] = y
        if (i == 0) {
            path.rewind()
            path.moveTo(x, y)
        } else path.lineTo(x, y)
    }

    private fun project(canvas: Canvas, surface: Surface, alpha: Int) {
        path.close()
        check(matrix.setPolyToPoly(uv, 0, screen, 0, 4)) { "Degenerate walking surface" }
        surface.shader.setLocalMatrix(matrix)
        ink.color = Color.WHITE
        ink.shader = surface.shader
        ink.alpha = alpha
        canvas.drawPath(path, ink)
        ink.shader = null
    }

    /** Keep texture coordinates bounded without resetting the image at a section boundary. */
    protected fun plane(canvas: Canvas, surface: Surface, height: Float, width: Float, repeat: Float) {
        val near = 2f
        val far = 80f
        val scroll = (eye.distance % (2 * repeat)).toFloat()
        val unit = surface.bitmap.height / repeat
        val w = surface.bitmap.width.toFloat()
        val v0 = -(scroll + near) * unit
        val v1 = -(scroll + far) * unit
        corner(0, 0f, v0, eye.x(-width, near), eye.y(height, near))
        corner(2, w, v0, eye.x(width, near), eye.y(height, near))
        corner(4, w, v1, eye.x(width, far), eye.y(height, far))
        corner(6, 0f, v1, eye.x(-width, far), eye.y(height, far))
        project(canvas, surface, 255)
    }

    protected fun wall(canvas: Canvas, surface: Surface, x: Float, height: Float, start: Float,
                       end: Float, repeat: Float, alpha: Int = 255, base: Float = 0f) {
        val near = maxOf(2f, start)
        if (end <= near || end < kotlin.math.abs(x) - .25f) return
        val u0 = (near - start) * surface.bitmap.width / repeat
        val u1 = (end - start) * surface.bitmap.width / repeat
        val h = surface.bitmap.height.toFloat()
        corner(0, u0, 0f, eye.x(x, near), eye.y(height, near))
        corner(2, u1, 0f, eye.x(x, end), eye.y(height, end))
        corner(4, u1, h, eye.x(x, end), eye.y(base, end))
        corner(6, u0, h, eye.x(x, near), eye.y(base, near))
        project(canvas, surface, alpha)
    }

    protected fun board(canvas: Canvas, art: Bitmap, src: Rect, x: Float, z: Float, bottom: Float, width: Float) {
        val height = width * src.height() / src.width()
        bounds.set(eye.x(x - width / 2, z), eye.y(bottom + height, z), eye.x(x + width / 2, z), eye.y(bottom, z))
        ink.color = Color.WHITE
        canvas.drawBitmap(art, src, bounds, ink)
    }

    protected fun glow(canvas: Canvas, x: Float, y: Float, rx: Float, ry: Float, alpha: Int = 255) {
        canvas.withSave {
            translate(x, y)
            scale(rx, ry)
            ink.color = Color.WHITE
            ink.alpha = alpha
            ink.shader = amber
            drawCircle(0f, 0f, 1f, ink)
            ink.shader = null
        }
    }

    /** Visible cross sections are sorted rear to front. The next one enters in the haze. */
    protected inline fun sections(length: Float, count: Int, visit: (Int, Float) -> Unit) {
        val index = (eye.distance / length).toInt()
        val offset = (eye.distance - index * length).toFloat()
        for (n in count downTo 0) visit(index + n, n * length - offset)
    }
}
