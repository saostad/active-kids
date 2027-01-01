package com.activekids.game.motion

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Rect
import android.graphics.Shader
import androidx.core.graphics.withSave
import com.activekids.R

/** Suspension bridge between the rooftop service entrances. The skyline stays far away
 * as the player passes deck plates, railings, lanterns and the pairs of bridge towers. */
internal class RoofBridge(resources: Resources, eye: StreetCamera) : StreetWalkway(eye) {
    private val city = checkNotNull(BitmapFactory.decodeResource(resources, R.drawable.roof_city))
    private val deck = Surface(resources, R.drawable.roof_deck)
    private val entrance = Rect(241, 275, 521, 536)
    private val bronze = LinearGradient(-.5f, 0f, .5f, 0f,
        intArrayOf(0xff282241.toInt(), 0xff936047.toInt(), 0xffffc276.toInt(), 0xff553c41.toInt(), 0xff242843.toInt()),
        floatArrayOf(0f, .13f, .2f, .4f, 1f), Shader.TileMode.CLAMP)
    private val fog = LinearGradient(0f, eye.horizon - 165f, 0f, eye.horizon + 80f,
        intArrayOf(0x007c96ff, 0x489db9ff, 0x007c96ff), floatArrayOf(0f, .68f, 1f), Shader.TileMode.CLAMP)

    override fun draw(canvas: Canvas, plate: Bitmap) {
        ink.color = Color.WHITE
        bounds.set(-12f, 0f, 1932f, 1094f)
        canvas.drawBitmap(city, null, bounds, ink)
        // The deck hides the buildings below street level.
        sections(SPAN, 10) { index, z ->
            when (index % 5) {
                2 -> rooftop(canvas, plate, -1, z + SPAN)
                4 -> rooftop(canvas, plate, 1, z + SPAN)
            }
        }
        plane(canvas, deck, 0f, EDGE, EDGE * 2)
        sections(SPAN, 11) { index, z ->
            val far = z + SPAN
            if (far <= 2f) return@sections
            if (index % 3 == 1) arrows(canvas, z + SPAN / 2)
            for (side in sides) {
                val x = side * (EDGE - .24f)
                cable(canvas, x, index, z)
                rail(canvas, x, z, .21f, .23f, 0xff293250.toInt())
                rail(canvas, x, z, .78f, .052f, 0xff8b705d.toInt())
                rail(canvas, x, z, 1.22f, .11f, 0xff363246.toInt())
                rail(canvas, x, z, 1.255f, .023f, 0xffffc278.toInt())
                for (k in 3 downTo 1) {
                    val depth = z + SPAN * k / 4
                    if (depth < EDGE - .62f) continue
                    val cx = eye.x(x, depth)
                    val w = eye.scale(depth) * .051f
                    ink.color = 0xff303757.toInt()
                    canvas.drawRect(cx - w, eye.y(1.2f, depth), cx + w, eye.y(.28f, depth), ink)
                }
                if (z > 2.86f) {
                    if (index % 3 == 0) tower(canvas, x, z)
                    lamp(canvas, x, z)
                }
            }
            if (index % 3 == 0 && z > 4f) {
                val left = eye.x(-EDGE, z)
                val right = eye.x(EDGE, z)
                ink.color = 0xff25273c.toInt()
                canvas.drawRect(left, eye.y(7.85f, z), right, eye.y(7.35f, z), ink)
                ink.color = 0xffffbb61.toInt()
                canvas.drawRect(left, eye.y(7.48f, z), right, eye.y(7.4f, z), ink)
                for (side in sides) {
                    ink.color = 0xff53424a.toInt()
                    ink.strokeWidth = eye.scale(z) * .25f
                    canvas.drawLine(eye.x(side * 3.5f, z), eye.y(7.58f, z),
                        eye.x(side * 5.16f, z), eye.y(5.89f, z), ink)
                }
            }
        }
        ink.color = Color.WHITE
        ink.shader = fog
        canvas.drawRect(0f, eye.horizon - 165f, 1920f, eye.horizon + 80f, ink)
        ink.shader = null
    }

    /** Extend the service room down past the deck, with a lit cornice and a masonry base. */
    private fun rooftop(canvas: Canvas, plate: Bitmap, side: Int, z: Float) {
        val x = side * (EDGE + 2.72f)
        val left = eye.x(x - 2.75f, z)
        val right = eye.x(x + 2.75f, z)
        ink.color = 0xff1a2037.toInt()
        canvas.drawRect(left, eye.y(0f, z), right, 1090f, ink)
        ink.color = 0xff443a43.toInt()
        canvas.drawRect(left, eye.y(0f, z), right, eye.y(-.34f, z), ink)
        ink.color = 0xff867458.toInt()
        canvas.drawRect(left, eye.y(0f, z), right, eye.y(-.08f, z), ink)
        for (n in -2..2) {
            ink.color = 0xff3e3a52.toInt()
            canvas.drawRect(eye.x(x + n - .14f, z), eye.y(-.34f, z), eye.x(x + n + .14f, z), 1090f, ink)
        }
        board(canvas, plate, entrance, x, z, 0f, 5.5f)
        ink.color = 0xff343348.toInt()
        canvas.drawRect(left, eye.y(5.37f, z), right, eye.y(5.08f, z), ink)
        ink.color = 0xffba9261.toInt()
        canvas.drawRect(left, eye.y(5.35f, z), right, eye.y(5.29f, z), ink)
    }

    private fun cable(canvas: Canvas, x: Float, index: Int, z: Float) {
        ink.color = 0xff272b42.toInt()
        val start = index % 3
        for (k in 0..4) {
            val t = k * .25f
            val u = (start + t) / 1.5f - 1f
            val height = 2.35f + 5.7f * u * u
            val depth = (z + SPAN * t).coerceAtLeast(2f)
            val cx = eye.x(x, depth)
            val cy = eye.y(height, depth)
            if (k == 0) {
                path.rewind()
                path.moveTo(cx, cy)
            } else {
                path.lineTo(cx, cy)
                ink.strokeWidth = eye.scale(depth) * .029f
                canvas.drawLine(cx, cy, cx, eye.y(1.25f, depth), ink)
            }
        }
        ink.style = android.graphics.Paint.Style.STROKE
        ink.strokeWidth = eye.scale(z + SPAN / 2) * .105f
        canvas.drawPath(path, ink)
        ink.style = android.graphics.Paint.Style.FILL
    }

    private fun rail(canvas: Canvas, x: Float, z: Float, h: Float, height: Float, color: Int) {
        val a = maxOf(2f, z)
        val b = z + SPAN
        path.rewind()
        path.moveTo(eye.x(x, a), eye.y(h, a))
        path.lineTo(eye.x(x, b), eye.y(h, b))
        path.lineTo(eye.x(x, b), eye.y(h + height, b))
        path.lineTo(eye.x(x, a), eye.y(h + height, a))
        path.close()
        ink.color = color
        canvas.drawPath(path, ink)
    }

    private fun tower(canvas: Canvas, x: Float, z: Float) = canvas.withSave {
        translate(eye.x(x, z), eye.y(0f, z))
        scale(eye.scale(z), eye.scale(z))
        ink.color = 0xff272740.toInt()
        drawRect(-.58f, -8.2f, .58f, 0f, ink)
        drawRect(-.36f, -8.6f, .36f, -8f, ink)
        drawRect(-.16f, -9f, .16f, -8f, ink)
        ink.color = Color.WHITE
        ink.shader = bronze
        drawRect(-.5f, -8.1f, .5f, 0f, ink)
        ink.shader = null
        ink.color = 0xff282944.toInt()
        drawRect(-.31f, -7.29f, .31f, -.4f, ink)
        ink.color = 0xffffc978.toInt()
        for (i in -1..1) {
            drawRect(i * .16f - .028f, -6.98f + i * i * .32f, i * .16f + .028f, -2.6f, ink)
        }
        glow(this, 0f, -9f, .48f, .48f)
    }

    private fun lamp(canvas: Canvas, x: Float, z: Float) = canvas.withSave {
        val unit = eye.scale(z)
        translate(eye.x(x, z), eye.y(0f, z))
        scale(unit, unit)
        glow(this, if (x < 0) .76f else -.76f, 0f, 1.6f, .34f, 145)
        ink.color = 0xff232842.toInt()
        drawRect(-.36f, -1.48f, .36f, 0f, ink)
        ink.color = Color.WHITE
        ink.shader = bronze
        drawRect(-.3f, -1.39f, .3f, 0f, ink)
        drawRect(-.42f, -1.54f, .42f, -1.38f, ink)
        drawRect(-.42f, -.28f, .42f, 0f, ink)
        ink.shader = null
        ink.color = 0xff392736.toInt()
        drawRoundRect(-.23f, -2.37f, .23f, -1.51f, .22f, .22f, ink)
        ink.color = 0xffffed9a.toInt()
        drawRoundRect(-.18f, -2.32f, .18f, -1.56f, .17f, .17f, ink)
        ink.color = 0xff7d4930.toInt()
        drawRect(-.22f, -2.13f, .22f, -2.10f, ink)
        drawRect(-.22f, -1.8f, .22f, -1.77f, ink)
        drawRect(-.017f, -2.34f, .017f, -1.55f, ink)
        glow(this, 0f, -1.96f, 1.04f, 1.13f, 200)
    }

    private fun arrows(canvas: Canvas, z: Float) {
        for (i in 0..2) {
            val d = z + i * .85f
            if (d < 1.6f) continue
            path.rewind()
            path.moveTo(eye.x(-1f, d), eye.y(0f, d))
            path.lineTo(eye.x(0f, d), eye.y(0f, d + .45f))
            path.lineTo(eye.x(1f, d), eye.y(0f, d))
            path.lineTo(eye.x(1f, d), eye.y(0f, d + .28f))
            path.lineTo(eye.x(0f, d), eye.y(0f, d + .73f))
            path.lineTo(eye.x(-1f, d), eye.y(0f, d + .28f))
            path.close()
            ink.color = 0xb6ffd18b.toInt()
            canvas.drawPath(path, ink)
        }
    }

    private companion object {
        const val EDGE = 5.6f
        const val SPAN = 7.2f
    }
}
