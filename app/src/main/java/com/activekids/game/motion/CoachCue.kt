package com.activekids.game.motion

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.graphics.withSave

/** Wraps a live coaching cue once per text change at a legible, fixed size. */
internal class CoachCue(private val width: Int, textSize: Float) {
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        this.textSize = textSize
        typeface = Typeface.DEFAULT_BOLD
    }
    private var lastLayout: StaticLayout? = null

    fun draw(canvas: Canvas, text: String, centerX: Float, top: Float, color: Int) {
        val layout = lastLayout?.takeIf { it.text == text } ?: StaticLayout.Builder
            .obtain(text, 0, text.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setIncludePad(false)
            .build().also { lastLayout = it }
        paint.color = color
        canvas.withSave {
            translate(centerX - layout.width / 2f, top)
            layout.draw(this)
        }
    }
}
