package com.activekids.game.motion

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Rect
import android.graphics.Shader
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withSave
import com.activekids.R

/** Pass successive grocery and produce islands. The cross aisles open onto a second
 * row of shelves. Only the distant checkout, end caps and signs use the original store art. */
internal class MarketAisles(resources: Resources, eye: StreetCamera) : StreetWalkway(eye) {
    private val pantry = Surface(resources, R.drawable.market_shelves)
    private val produce = Surface(resources, R.drawable.market_produce)
    private val chillers = Surface(resources, R.drawable.market_chillers)
    private val ceiling = Surface(resources, R.drawable.market_ceiling)
    private val tiles = Surface(tileFloor())
    private val checkout = Rect(608, 90, 1060, 519)
    private val endCaps = arrayOf(Rect(460, 399, 594, 600), Rect(1077, 399, 1211, 600))
    private val placards = arrayOf(Rect(1064, 102, 1269, 237), Rect(403, 102, 608, 237))
    private val shade = LinearGradient(-.46f, 0f, .46f, 0f,
        intArrayOf(0xff123734.toInt(), 0xff529e87.toInt(), 0xff244738.toInt(), 0xff173339.toInt()),
        null, Shader.TileMode.CLAMP)
    private val haze = LinearGradient(0f, eye.horizon - 96f, 0f, eye.horizon + 90f,
        intArrayOf(0x00ffe1ac, 0x5affdcb0, 0x00ffe1ac), null, Shader.TileMode.CLAMP)

    override fun draw(canvas: Canvas, plate: Bitmap) {
        canvas.drawColor(0xff996442.toInt())
        board(canvas, plate, checkout, 0f, 64f, 0f, 17f)
        plane(canvas, tiles, 0f, WIDTH, WIDTH * 2)
        plane(canvas, ceiling, ROOF, WIDTH, WIDTH * 2)
        for (side in sides) {
            // The back wall is also fixed to the floor through the gaps between islands.
            val start = -(eye.distance % 12).toFloat()
            wall(canvas, chillers, side * WIDTH, 3.25f, start, 75f, 6f)
            wall(canvas, ceiling, side * WIDTH, ROOF, start, 75f, 6f, base = 3.25f)
        }
        sections(BAY, 5) { index, near ->
            for (side in sides) {
                val start = near + if (side == 1) 4f else 1f
                val surface = when ((index + if (side == 1) 1 else 0).mod(5)) {
                    0, 4 -> produce
                    2 -> chillers
                    else -> pantry
                }
                val fruit = surface === produce
                val x = side * SHELF
                val top = if (fruit) 2.24f else 2.72f
                val end = start + BAY - 3.3f
                wall(canvas, surface, x, -top, start, end, top * 1.8f, 43)
                wall(canvas, surface, x, top, start, end, top * 1.8f)
                if (start > 3.3f) {
                    val k = if (fruit) 1 else 0
                    val centre = x + side * top / 3
                    board(canvas, plate, endCaps[k], centre, start, 0f, top * 2 / 3)
                    sign(canvas, plate, placards[k], x - side * .32f, start)
                }
            }
            for (row in 1 downTo 0) {
                val z = near + 3f + row * BAY * .5f
                if (z <= 1f) continue
                for (side in sides) {
                    val x = eye.x(side * 2.12f, z)
                    val unit = eye.scale(z)
                    glow(canvas, x, eye.y(0f, z), unit * 1.68f, unit * .48f, 207)
                    if (eye.y(3.34f, z) > -unit) pendant(canvas, x, eye.y(3.6f, z), unit)
                }
            }
        }
        ink.color = Color.WHITE
        ink.shader = haze
        canvas.drawRect(0f, eye.horizon - 96f, 1920f, eye.horizon + 90f, ink)
        ink.shader = null
    }

    private fun sign(canvas: Canvas, plate: Bitmap, src: Rect, x: Float, z: Float) {
        val centre = eye.x(x, z)
        val radius = eye.scale(z) * 1.04f
        val bottom = eye.y(2.98f, z)
        val top = bottom - radius * 2 * src.height() / src.width()
        ink.color = 0xff523425.toInt()
        ink.strokeWidth = .026f * radius
        canvas.drawLine(centre, eye.y(ROOF, z), centre, top, ink)
        path.rewind()
        path.moveTo(centre - radius, bottom)
        path.lineTo(centre - radius, top + radius * .64f)
        path.cubicTo(centre - radius, top - radius * .21f, centre + radius, top - radius * .21f,
            centre + radius, top + radius * .64f)
        path.lineTo(centre + radius, bottom)
        path.close()
        canvas.withSave {
            clipPath(path)
            board(this, plate, src, x, z, 2.98f, 2.08f)
        }
    }

    private fun pendant(canvas: Canvas, x: Float, y: Float, unit: Float) = canvas.withSave {
        translate(x, y)
        scale(unit, unit)
        ink.color = 0xff382b27.toInt()
        drawRect(-.018f, 3.6f - ROOF, .018f, -.33f, ink)
        drawRoundRect(-.105f, -.46f, .105f, -.25f, .04f, .04f, ink)
        ink.shader = shade
        drawArc(-.46f, -.36f, .46f, .36f, 180f, 180f, true, ink)
        ink.shader = null
        ink.color = 0xffe29445.toInt()
        drawOval(-.47f, -.068f, .47f, .09f, ink)
        ink.color = 0xfffffada.toInt()
        drawOval(-.43f, -.05f, .43f, .066f, ink)
        glow(this, 0f, .05f, .97f, .55f)
    }

    private fun tileFloor(): Bitmap {
        val floor = createBitmap(960, 960)
        val canvas = Canvas(floor)
        canvas.drawColor(0xffa68e75.toInt())
        for (i in 0 until 12) for (j in 0 until 12) {
            val x = i * 80f
            val y = j * 80f
            ink.color = if ((i + j) % 2 == 0) 0xff9fcdc0.toInt() else 0xffffe0b5.toInt()
            canvas.drawRect(x + 1f, y + 1f, x + 80f, y + 80f, ink)
            ink.color = 0x70fff8d0
            canvas.drawRect(x + 1f, y + 1f, x + 80f, y + 2f, ink)
        }
        ink.shader = LinearGradient(0f, 0f, 960f, 0f, intArrayOf(0x9c493932.toInt(), 0x00fff6cc, 0x9c493932.toInt()),
            null, Shader.TileMode.CLAMP)
        ink.color = Color.WHITE
        canvas.drawPaint(ink)
        ink.shader = null
        return floor
    }

    private companion object {
        const val BAY = 12f
        const val WIDTH = 8.2f
        const val ROOF = 5.35f
        const val SHELF = 4.9f
    }
}
