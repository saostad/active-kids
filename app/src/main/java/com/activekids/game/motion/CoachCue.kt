package com.activekids.game.motion

import android.graphics.Canvas
import android.graphics.Paint
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.graphics.withSave
import com.activekids.game.DisplayFont
import com.activekids.i18n.AppLanguage
import com.activekids.i18n.AppLocale

/** Wraps a live coaching cue once per text change at a legible, fixed size. */
internal class CoachCue(private val width: Int, textSize: Float) {
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        this.textSize = textSize
        typeface = DisplayFont.uiBold
    }
    private var lastLayout: StaticLayout? = null
    private var lastLanguage: AppLanguage? = null

    fun draw(canvas: Canvas, text: String, centerX: Float, top: Float, color: Int) {
        val rendered = AppLocale.digits(text)
        if (lastLanguage != AppLocale.current) {
            lastLayout = null
            lastLanguage = AppLocale.current
            paint.typeface = DisplayFont.uiBold
        }
        val layout = lastLayout?.takeIf { it.text == rendered } ?: StaticLayout.Builder
            .obtain(rendered, 0, rendered.length, paint, width)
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
