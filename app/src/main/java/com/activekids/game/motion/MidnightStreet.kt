package com.activekids.game.motion

import android.content.res.Resources
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.withSave
import com.activekids.R
import kotlin.math.floor
import kotlin.math.sin

/** Street coordinates are in metres. All surfaces and fixtures share a single moving camera. */
internal class MidnightStreet(resources: Resources, private val speed: Float, private val indoors: Boolean) {
    private val sky = BitmapFactory.decodeResource(resources, R.drawable.zombie_street)
    private val asphalt = BitmapFactory.decodeResource(resources, R.drawable.zombie_pavement)
    private val shops = BitmapFactory.decodeResource(resources, if (indoors) R.drawable.zombie_hall else R.drawable.zombie_facades)
    private val skyline = Rect(438, 0, 776, 348)
    private val skyBounds = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val path = Path()
    private val vertices = FloatArray((DEPTH_STEPS + 1) * (ACROSS_STEPS + 1) * 2)
    private val wallX = if (indoors) 4.2f else 8.4f
    private val sides = intArrayOf(-1, 1)
    private val glow = RadialGradient(0f, 0f, 1f,
        intArrayOf(0xBFFFCA72.toInt(), 0x55FF922D, 0x00FF9020), floatArrayOf(0f, .28f, 1f), Shader.TileMode.CLAMP)
    private var cameraX = 0f
    private var eye = 1.7f

    private fun scale(z: Float) = 950f / z.coerceAtLeast(1f)
    private fun x(world: Float, z: Float) = 960f + (world - cameraX) * scale(z)
    private fun y(height: Float, z: Float) = HORIZON + (eye - height) * scale(z)

    fun draw(canvas: Canvas, now: Long, holdout: Boolean) {
        val travel = now / 1000.0 * speed
        val block = floor(travel / BLOCK).toInt()
        val offset = (travel - block * BLOCK).toFloat()
        val stride = (travel % (Math.PI * 2) * 4).toFloat()
        cameraX = .035f * sin(stride)
        eye = 1.7f + .023f * sin(stride * 2f)
        paint.color = Color.WHITE
        skyBounds.set(-4f, -12f, 1924f, HORIZON + 18f)
        if (indoors) canvas.drawColor(0xFF151817.toInt()) else canvas.drawBitmap(sky, skyline, skyBounds, paint)
        paint.color = if (indoors) 0xFF25251F.toInt() else 0xFF405165.toInt()
        canvas.drawRect(0f, HORIZON + 18f, 1920f, 1080f, paint)

        for (ahead in 7 downTo 0) {
            val near = ahead * BLOCK - offset
            val far = near + BLOCK
            if (far <= 1f) continue
            val index = block + ahead
            if (indoors) {
                hallway(canvas, near, far, index)
                continue
            }
            floorQuad(canvas, -wallX, wallX, near, far, 0f, 0xFF506071.toInt())
            road(canvas, near, far, index)
            for (side in sides) {
                val curb = side * CURB
                floorQuad(canvas, curb, side * wallX, near, far, .15f, 0xFF394451.toInt())
                floorQuad(canvas, curb, curb + side * .12f, near, far, .15f, 0xFF79818A.toInt())
                for (joint in 0 until 8) {
                    val z = near + joint * BLOCK / 8
                    floorQuad(canvas, curb, side * wallX, z, z + .035f, .15f, 0xFF202934.toInt())
                }
                wall(canvas, side, near, far, index)
                val stagger = if (side < 0) 2f else 5.5f
                lamp(canvas, side, near + BLOCK / 2 + stagger)
                lamp(canvas, side, near + stagger)
            }
        }
        if (holdout) drawExit(canvas)
    }

    private fun drawExit(canvas: Canvas) {
        val distance = 15f
        val left = x(-1.8f, distance)
        val right = x(1.8f, distance)
        val top = y(3.05f, distance)
        val floor = y(0f, distance)
        paint.color = 0xFF74756A.toInt()
        canvas.drawRect(left, top, right, floor, paint)
        paint.color = 0xFF272E2A.toInt()
        canvas.drawRect(left + 9f, top + 10f, right - 9f, floor, paint)
        paint.color = 0xFF798373.toInt()
        canvas.drawRect(left + 16f, floor - 76f, right - 16f, floor - 67f, paint)
        com.activekids.game.ArcadeArt.drawOutlinedText(
            canvas,
            com.activekids.i18n.tr("EXIT", "خروج"),
            (left + right) / 2f,
            top - 15f,
            31f,
            0xFF8BE9AD.toInt(),
        )
    }

    private fun floorQuad(canvas: Canvas, left: Float, right: Float, near: Float, far: Float, h: Float, color: Int) {
        if (far <= 1f) return
        path.rewind()
        path.moveTo(x(left, near), y(h, near))
        path.lineTo(x(right, near), y(h, near))
        path.lineTo(x(right, far), y(h, far))
        path.lineTo(x(left, far), y(h, far))
        path.close()
        paint.color = color
        canvas.drawPath(path, paint)
    }

    private fun road(canvas: Canvas, near: Float, far: Float, block: Int) {
        val flip = block % 2 == 0
        for (row in 0..DEPTH_STEPS) {
            val t = row.toFloat() / DEPTH_STEPS
            val z = if (flip) far - t * BLOCK else near + t * BLOCK
            val ground = y(0f, z)
            for (col in 0..ACROSS_STEPS) {
                val i = (row * (ACROSS_STEPS + 1) + col) * 2
                vertices[i] = x(-CURB + 2f * CURB * col / ACROSS_STEPS, z)
                vertices[i + 1] = ground
            }
        }
        paint.color = Color.WHITE
        canvas.drawBitmapMesh(asphalt, ACROSS_STEPS, DEPTH_STEPS, vertices, 0, null, 0, paint)
    }

    private fun wall(canvas: Canvas, side: Int, near: Float, far: Float, block: Int) {
        val height = if (indoors) 3.7f else if ((block + side).mod(3) == 0) 10f else 12f
        val base = if (indoors) 0f else .15f
        val flip = (block + if (side < 0) 1 else 0) % 2 == 0
        for (col in 0..DEPTH_STEPS) {
            val t = col.toFloat() / DEPTH_STEPS
            val z = if (flip) near + t * BLOCK else far - t * BLOCK
            val wx = x(side * wallX, z)
            for (row in 0..ACROSS_STEPS) {
                val i = (row * (DEPTH_STEPS + 1) + col) * 2
                vertices[i] = wx
                vertices[i + 1] = y(height + (base - height) * row / ACROSS_STEPS, z)
            }
        }
        paint.color = Color.WHITE
        canvas.drawBitmapMesh(shops, DEPTH_STEPS, ACROSS_STEPS, vertices, 0, null, 0, paint)
    }

    private fun hallway(canvas: Canvas, near: Float, far: Float, index: Int) {
        floorQuad(canvas, -wallX, wallX, near, far, 0f, 0xFF35332D.toInt())
        floorQuad(canvas, -wallX, wallX, near, far, 3.7f, 0xFF343530.toInt())
        for (row in 7 downTo 0) {
            val z = near + row * BLOCK / 8
            val end = z + BLOCK / 8
            for (col in 0 until 4) {
                val left = -wallX + col * wallX / 2
                val color = if ((row + col) % 2 == 0) 0xFF535149.toInt() else 0xFF47463E.toInt()
                floorQuad(canvas, left + .014f, left + wallX / 2, z, end - .02f, 0f, color)
            }
            if (row % 4 == 0) {
                floorQuad(canvas, -wallX, wallX, z, z + .18f, 3.55f, 0xFF242621.toInt())
                floorQuad(canvas, -.54f, .54f, z + .3f, z + .95f, 3.58f, 0xFF696357.toInt())
                floorQuad(canvas, -.48f, .48f, z + .35f, z + .9f, 3.54f, 0xFFFFE0A4.toInt())
            }
        }
        for (side in sides) wall(canvas, side, near, far, index)
    }

    private fun lamp(canvas: Canvas, side: Int, z: Float) {
        if (z <= 1f) return
        val zoom = scale(z)
        val cx = x(side * (CURB + .42f), z)
        if (cx < -2f * zoom || cx > 1920f + 2f * zoom) return
        canvas.withSave {
            translate(cx, y(.15f, z))
            scale(-side * zoom, zoom)
            paint.color = 0x65F7A14C
            drawOval(-.65f, -.06f, 1.35f, .09f, paint)
            paint.color = 0xFF252932.toInt()
            drawRect(-.08f, -3.83f, .08f, 0f, paint)
            drawRect(-.18f, -.34f, .18f, 0f, paint)
            paint.color = 0xFF916B4C.toInt()
            drawRect(.035f, -3.8f, .065f, -.16f, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = .072f
            drawArc(-.025f, -4.25f, .88f, -3.42f, 180f, 180f, false, paint)
            paint.style = Paint.Style.FILL
            translate(.86f, -3.78f)
            paint.color = Color.WHITE
            paint.shader = glow
            drawCircle(0f, 0f, 1f, paint)
            paint.shader = null
            paint.color = 0xFFFFD387.toInt()
            drawOval(-.12f, -.06f, .12f, .12f, paint)
            paint.color = 0xFF5E4539.toInt()
            drawArc(-.24f, -.19f, .24f, .04f, 180f, 180f, true, paint)
        }
    }

    private companion object {
        const val HORIZON = 509f
        const val CURB = 5.9f
        const val DEPTH_STEPS = 32
        const val ACROSS_STEPS = 16
        const val BLOCK = 22f
    }
}
