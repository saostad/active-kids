package com.activekids.game.motion

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.graphics.withSave
import com.activekids.game.HintBudget
import com.activekids.i18n.tr
import kotlin.math.abs
import kotlin.math.roundToInt

/** Instrumentation stays at display resolution, independent of the racing surface. */
internal class JetstreamScene(opacity: Int, private val icon: Bitmap?) {
    private val stage = SeeThroughStage(opacity, tint = 0x0A1020, topAlpha = 0x0A, bottomAlpha = 0x12, edgeAlpha = 0x43)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val type = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD_ITALIC)
        setShadowLayer(7f, 0f, 3f, 0xEE000010.toInt())
    }
    private val fade = LinearGradient(0f, 0f, 0f, 1080f,
        intArrayOf(0x97091223.toInt(), 0x00091223, 0x00091223, 0xAF030A18.toInt()),
        floatArrayOf(0f, .17f, .79f, 1f), Shader.TileMode.CLAMP)
    private var bank = 0f
    private var thrust = 0f

    fun snapshot(race: JetstreamRace, time: Long, progress: Float): RallyFrame {
        val sectors = RallySector.entries
        val zone = sectors[(progress * sectors.size).toInt().coerceAtMost(sectors.lastIndex)]
        return RallyFrame(zone, time / 1000f, race.distance * SCALE, race.position, race.speed, bank,
            thrust, stage.sceneryAlpha / 255f, race.remaining * SCALE, race.obstacle * 12f, race.obstacleRadius * 12f,
            if (race.checkpoint > 1) race.sincePass * SCALE else Float.POSITIVE_INFINITY, race.passedObstacle * 12f)
    }

    fun animate(race: JetstreamRace, previous: Float, dtMs: Long) {
        if (dtMs <= 0) return
        val sweep = ((race.position - previous) * 1000 / dtMs).coerceIn(-4f, 4f)
        val angle = (-race.position * .76f - sweep * .14f).coerceIn(-1.08f, 1.08f)
        bank += (angle - bank) * (dtMs / (dtMs + 80f))
        thrust += ((if (race.boosting) 1f else 0f) - thrust) * (dtMs / (dtMs + 130f))
    }

    fun shipX(position: Float) = 960f + position * 155f

    private fun text(c: Canvas, label: String, x: Float, y: Float, size: Float,
                     align: Paint.Align = Paint.Align.LEFT, color: Int = Color.WHITE) {
        type.textSize = size
        type.textAlign = align
        type.color = color
        type.letterSpacing = if (size <= 30f) .08f else 0f
        c.drawText(label, x, y, type)
    }

    private fun line(c: Canvas, x: Float, y: Float, endX: Float, endY: Float, width: Float, color: Int) {
        paint.color = color
        paint.strokeWidth = width
        c.drawLine(x, y, endX, endY, paint)
    }

    fun status(c: Canvas, goal: String, hearts: String?) {
        text(c, goal, 60f, 83f, 44f)
        hearts?.let { text(c, it, 60f, 1004f, 38f) }
    }

    fun draw(c: Canvas, race: JetstreamRace, frame: RallyFrame, progress: Float, seconds: Int, hints: HintBudget) {
        stage.shade(c)
        paint.shader = fade
        paint.color = Color.WHITE
        c.drawRect(0f, 0f, 1920f, 1080f, paint)
        paint.shader = null
        text(c, "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}", 1860f, 85f, 58f, Paint.Align.RIGHT)
        text(c, frame.sector.title.uppercase(), 701f, 58f, 29f)
        text(c, "${race.distance.roundToInt()} m", 1219f, 58f, 30f, Paint.Align.RIGHT)
        line(c, 702f, 85f, 1218f, 85f, 4f, 0x80FFFFFF.toInt())
        line(c, 702f, 85f, 702f + 516f * progress, 85f, 5f, CYAN)
        for (i in 0..4) {
            val x = 702f + i * 129f
            line(c, x, 78f, x, 92f, 3f, Color.WHITE)
        }
        c.withSave {
            translate(702f + 516f * progress, 85f)
            rotate(45f)
            paint.color = CYAN
            drawRect(-8f, -8f, 8f, 8f, paint)
        }
        text(c, race.speed.roundToInt().toString(), 1770f, 955f, 86f, Paint.Align.RIGHT)
        text(c, tr("KM/H", "ک‌م/س"), 1860f, 951f, 28f, Paint.Align.RIGHT)
        line(c, 1560f, 980f, 1860f, 980f, 12f, 0x66000010)
        line(c, 1560f, 980f, 1560f + 300f * race.fuel, 980f, 12f, CYAN)
        val label = when {
            race.boosting -> tr("BOOSTING", "شتاب")
            race.charging -> tr("CHARGING", "در حال شارژ")
            race.fuel == 0f -> tr("EMPTY", "خالی")
            else -> tr("BOOST", "شتاب")
        }
        text(c, label, 1560f, 1026f, 28f, color = CYAN)
        text(c, "${(race.fuel * 100).roundToInt()}%", 1860f, 1026f, 28f, Paint.Align.RIGHT)
        if (hints.show("skim", race.checkpoint)) {
            text(c, tr("Arms down near walls to refill", "کنار دیوار دست‌ها را پایین بیاور"), 60f, 1045f, 28f, color = CYAN)
        }
        // A lane radar warns even when a bend temporarily hides the next pinnacle.
        val x = 960f + race.obstacle * 238f
        val width = 238f * race.obstacleRadius
        val risk = abs(race.position - race.obstacle) <= race.obstacleRadius
        line(c, 722f, 138f, 1198f, 138f, 6f, 0x91FFFFFF.toInt())
        line(c, (x-width).coerceAtLeast(722f), 138f, (x+width).coerceAtMost(1198f), 138f, 12f, CORAL)
        val at = 960f + race.position * 238f
        line(c, at-12f, 164f, at+1f, 148f, 7f, CYAN)
        line(c, at+12f, 164f, at-1f, 148f, 7f, CYAN)
        if (risk && hints.show("obstacle", race.checkpoint)) {
            text(c, tr("LEAN TO DODGE", "برای عبور خم شو"), 960f, 212f, 31f, Paint.Align.CENTER)
        }
        if (race.skimming) {
            val side = if (race.position > 0) 1 else -1
            val x = shipX(race.position) + side * 185f
            // A quick spray trails the low wing when it enters the recharge band.
            for (i in 0 until 22) {
                val phase = (race.distance / 94f + i * .618f) % 1f
                val dx = side * (155f + i * 18)
                val dy = 284f - (i * 137 % 420)
                line(c, x + dx * phase, 860f + dy * phase, x + dx * (phase + .075f),
                    860f + dy * (phase + .075f), 3f, if (i % 3 == 0) 0xCAFF9D36.toInt() else 0xAFFFE595.toInt())
            }
        }
    }

    fun backup(c: Canvas, race: JetstreamRace) {
        stage.scenery(c) {
            paint.color = 0xFF23547A.toInt()
            c.drawRect(0f, 0f, 1920f, 450f, paint)
            paint.color = 0xFF26344C.toInt()
            c.drawRect(0f, 450f, 1920f, 1080f, paint)
            for (i in 0..18) {
                val y = 450f + 14300f / (24f + i*22f + 22f - race.distance % 22f)
                line(c, 0f, y, 1920f, y, 3f, 0x6081AAFF)
            }
        }
        val scale = 42f / (42f + race.remaining)
        paint.color = CORAL
        c.drawCircle(960f + 660f*race.obstacle*scale, 450f+320f*scale, race.obstacleRadius*660f*scale, paint)
        val x = 960f + 660f*race.position
        paint.color = CYAN
        if (icon == null) c.drawCircle(x, SHIP_Y, 60f, paint)
        else c.drawBitmap(icon, null, RectF(x-140f, SHIP_Y-70f, x+140f, SHIP_Y+70f), paint)
    }

    companion object {
        const val SHIP_Y = 755f
        private const val SCALE = .46f
        private val CYAN = 0xFF69F9FF.toInt()
        private val CORAL = 0xFFFF563B.toInt()
    }
}
