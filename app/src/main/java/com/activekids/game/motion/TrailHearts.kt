package com.activekids.game.motion

import android.graphics.Canvas
import android.graphics.Color
import androidx.core.graphics.withSave
import com.activekids.game.ArcadeArt
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr

/** Read directly from the race's heart pool. A hit during protection cannot dim another heart. */
internal object TrailHearts {
    private val english = listOf("Zero", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine", "Ten")
    private val persian = listOf("صفر", "یک", "دو", "سه", "چهار", "پنج", "شش", "هفت", "هشت", "نه", "ده")

    fun words(left: Int): String {
        val noun = if (left == 1) "heart" else "hearts"
        return tr("${english[left]} $noun", "${persian[left]} قلب")
    }

    fun draw(canvas: Canvas, edge: Float, center: Float, right: Boolean, left: Int, limit: Int,
             practice: Long, recovery: Long = 0, scale: Float = 1f) {
        if (limit <= 0) return
        val safe = maxOf(practice, recovery)
        val pitch = 42f
        val width = 200f + limit * pitch
        canvas.withSave {
            translate(if (right) edge - width * scale else edge, center)
            scale(scale, scale)
            ArcadeArt.drawGlassPill(this, 0f, -32f, width, 32f, 23f, 0xE608182C.toInt(),
                if (left == 1) 0xFFFF637A.toInt() else 0x807799B2.toInt(), 2f)
            val persianLayout = AppLocale.isPersian
            val numberX = if (persianLayout) width - 34f else 34f
            val labelX = if (persianLayout) width - 123f else 123f
            ArcadeArt.drawDisplayText(this, AppLocale.num(left), numberX, 16f, 46f, Color.WHITE, outlineWidth = 3f)
            ArcadeArt.drawOutlinedText(this, words(left), labelX, 10f, 24f, 0xFFFFE5EB.toInt(), outlineWidth = 2f)
            for (i in 0 until limit) {
                val index = if (persianLayout) limit - i - 1 else i
                val x = (if (persianLayout) 32f else 210f) + index * pitch
                val on = i < left
                ArcadeArt.drawHeart(this, x, -1f, 21f,
                    if (on) 0xFFFF3059.toInt() else 0xFF25354B.toInt(),
                    if (on) 0xFFFFC3CA.toInt() else 0xFF8295AD.toInt())
            }
            if (safe > 0L) {
                val x = if (right) -92f else width + 92f
                ArcadeArt.drawGlassPill(this, x - 80f, -27f, x + 80f, 27f, 20f, 0xDC091E37.toInt(), 0xA847CCEF.toInt(), 2f)
                ArcadeArt.drawShield(this, x - 54f, 0f, 18f, 0xFF279FD7.toInt(), 0xFFBEF8FF.toInt())
                val n = AppLocale.num(safe)
                val text = if (practice > 0L) tr("Practice $n", "تمرین $n") else tr("Safe $n", "امن $n")
                ArcadeArt.drawOutlinedText(this, text, x + 16f, 9f, 23f, 0xFFD6F9FF.toInt(), outlineWidth = 2f)
            }
        }
    }
}
