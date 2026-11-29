package com.activekids.game.motion

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import com.activekids.game.ArcadeArt
import com.activekids.game.GameSpace

internal class PartyCanvas {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val rectF = RectF()
    private val gradPaint = Paint()
    private var lastGradKey = ""

    fun rect(canvas: Canvas, color: Int, l: Float, t: Float, r: Float, b: Float, corner: Float = 0f) {
        paint.color = color
        rectF.set(l, t, r, b)
        canvas.drawRoundRect(rectF, corner, corner, paint)
    }

    fun shade(canvas: Canvas, color: Int) = rect(canvas, color, 0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT)

    fun gradientRect(canvas: Canvas, l: Float, t: Float, r: Float, b: Float, topColor: Int, bottomColor: Int, corner: Float = 0f) {
        val key = "$t:$b:$topColor:$bottomColor"
        if (key != lastGradKey) {
            lastGradKey = key
            gradPaint.shader = LinearGradient(0f, t, 0f, b, topColor, bottomColor, Shader.TileMode.CLAMP)
        }
        rectF.set(l, t, r, b)
        canvas.drawRoundRect(rectF, corner, corner, gradPaint)
    }

    fun circle(canvas: Canvas, color: Int, point: Point, radius: Float) {
        paint.color = color
        canvas.drawCircle(point.x, point.y, radius, paint)
    }

    fun ring(canvas: Canvas, color: Int, point: Point, radius: Float, width: Float) {
        stroke.color = color
        stroke.strokeWidth = width
        canvas.drawCircle(point.x, point.y, radius, stroke)
    }

    fun glowCircle(canvas: Canvas, color: Int, glowColor: Int, point: Point, radius: Float) {
        paint.color = glowColor
        canvas.drawCircle(point.x, point.y, radius * 1.45f, paint)
        paint.color = color
        canvas.drawCircle(point.x, point.y, radius, paint)
    }

    fun star(canvas: Canvas, cx: Float, cy: Float, outerR: Float, innerR: Float, fillColor: Int, strokeColor: Int? = null) {
        ArcadeArt.drawStar(canvas, cx, cy, outerR, innerR, fillColor, strokeColor)
    }

    fun pill(canvas: Canvas, l: Float, t: Float, r: Float, b: Float, bgColor: Int, borderColor: Int, corner: Float = 26f) {
        ArcadeArt.drawGlassPill(canvas, l, t, r, b, corner, bgColor, borderColor)
    }

    fun line(canvas: Canvas, color: Int, a: Point, b: Point, width: Float) {
        paint.color = color
        paint.strokeWidth = width
        paint.strokeCap = Paint.Cap.ROUND
        canvas.drawLine(a.x, a.y, b.x, b.y, paint)
    }

    fun bar(canvas: Canvas, left: Float, top: Float, width: Float, fraction: Float, color: Int) {
        rect(canvas, 0xB7182538.toInt(), left, top, left + width, top + 24f, 12f)
        if (fraction > 0f) rect(canvas, color, left + 2f, top + 2f, left + (width - 2f) * fraction.coerceIn(0f, 1f), top + 22f, 10f)
    }

    fun poseGuide(canvas: Canvas, pattern: ArmPattern, hip: Point, scale: Float, color: Int) {
        val shoulder = Point(hip.x + pattern.lean * scale, hip.y - scale)
        val width = scale * 0.11f
        val head = Point(shoulder.x, shoulder.y - scale * 0.33f)
        circle(canvas, color, head, width * 1.4f)
        line(canvas, color, shoulder, hip, width)
        for ((side, offset) in listOf(-1 to pattern.left, 1 to pattern.right)) {
            val joint = shoulder.copy(x = shoulder.x + side * scale * 0.35f)
            val hand = Point(shoulder.x + offset.x * scale, shoulder.y + offset.y * scale)
            line(canvas, color, shoulder, joint, width)
            line(canvas, color, joint, hand, width)
            circle(canvas, color, hand, width * 2f)
        }
    }
}
