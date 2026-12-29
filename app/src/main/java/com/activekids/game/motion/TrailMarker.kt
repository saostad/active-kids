package com.activekids.game.motion

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint

/** A stable, two-tone locator for the local runner or jet. Never flashes during recovery. */
internal object TrailMarker {
    fun draw(canvas: Canvas, x: Float, y: Float, paint: Paint) {
        val style = paint.style
        val cap = paint.strokeCap
        val width = paint.strokeWidth
        val color = paint.color
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        fun chevron(weight: Float, tint: Int) {
            paint.color = tint
            paint.strokeWidth = weight
            canvas.drawLine(x - 21f, y - 18f, x, y, paint)
            canvas.drawLine(x + 21f, y - 18f, x, y, paint)
        }
        chevron(22f, 0xFF081122.toInt())
        chevron(15f, Color.WHITE)
        chevron(8f, 0xFFFFBF14.toInt())
        paint.style = style
        paint.strokeCap = cap
        paint.strokeWidth = width
        paint.color = color
    }
}
