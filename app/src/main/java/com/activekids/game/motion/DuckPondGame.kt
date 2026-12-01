package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.BitmapFactory
import android.graphics.RectF
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.core.graphics.withSave
import com.activekids.audio.SoundFx
import com.activekids.game.ArcadeArt
import com.activekids.game.GameKind
import com.activekids.settings.AppSettings
import com.activekids.R
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/** Select by screen-space reach, relative to this player's own shoulder and torso. */
internal fun MotionPose.duckZone(centerFraction: Float, middleFraction: Float): Int? {
    if (torsoHeight <= 0f) return null
    val arm = listOf(left, right).filter { it.hand != null && it.hand.y < hipCenter.y }
        .minByOrNull { it.hand!!.y - it.shoulder.y } ?: return null
    val hand = arm.hand!!
    fun band(offset: Float, halfWidth: Float) = when {
        offset < -halfWidth * torsoHeight -> 0
        offset > halfWidth * torsoHeight -> 2
        else -> 1
    }
    return 3 * band(hand.y - arm.shoulder.y, middleFraction) + band(hand.x - arm.shoulder.x, centerFraction)
}

internal class DuckFlight(val duration: Long, val hold: Long, private val random: Random = Random.Default) {
    private var destination = random.nextInt(9)
    var direction = if (destination % 3 == 0) -1 else 1
        private set
    private val t get() = (if (tagged) taggedAt else age).toFloat() / duration
    // Approach from the neighboring column, then coast through the destination.
    private val approach get() = (t / ((duration - hold).toFloat() / duration * 0.5f)).coerceIn(0f, 1f)
    val x get() = ((destination % 3 + 0.5f) * 640f +
        direction * (-730f * (1f - approach) * (1f - approach) + 220f * (t - 0.5f))).coerceIn(85f, 1835f)
    val y get() = 300f + destination / 3 * 244f + 64f * (1f - approach) - 38f * sin(PI.toFloat() * t)
    val lane get() = ((y - 178f) / 244f).toInt().coerceIn(0, 2) * 3 + (x / 640f).toInt().coerceIn(0, 2)
    var age = 0L
        private set
    var charge = 0L
        private set
    var tagged = false
        private set
    private var taggedAt = 0L
    val burstProgress get() = ((age - taggedAt).toFloat() / hold).coerceIn(0f, 1f)
    var escaped = 0
        private set

    fun advance(dt: Long, aim: Int?): Boolean {
        var remaining = dt
        var hit = false
        while (remaining > 0) {
            val end = if (tagged) minOf(duration, taggedAt + hold) else duration
            val step = minOf(remaining, end - age)
            age += step
            remaining -= step
            if (!tagged) {
                charge = when (aim) {
                    lane -> charge + step
                    null -> (charge - step).coerceAtLeast(0)
                    else -> 0
                }
                if (charge >= hold) {
                    taggedAt = age
                    tagged = true
                    hit = true
                }
            }
            if (age == end) {
                if (!tagged) escaped++
                destination = (destination + random.nextInt(1, 9)) % 9
                direction = when (destination % 3) {
                    0 -> -1
                    2 -> 1
                    else -> if (random.nextBoolean()) 1 else -1
                }
                age = 0
                charge = 0
                tagged = false
            }
        }
        return hit
    }
}

internal object MallardArt {
    private var atlas: Bitmap? = null
    private val src = Rect()
    private val dest = RectF()
    private val brush = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    fun draw(canvas: Canvas, context: Context?, x: Float, y: Float, radius: Float, frame: Int) {
        val resources = context?.resources ?: return
        val sheet = atlas ?: BitmapFactory.decodeResource(resources, R.drawable.duck_pond_mallard).also { atlas = it }
        val edge = sheet.width / 4
        val left = frame % 4 * edge
        val top = frame / 4 * edge
        src.set(left, top, left + edge, top + edge)
        dest.set(x - radius, y - radius, x + radius, y + radius)
        canvas.drawBitmap(sheet, src, dest, brush)
    }
}

internal class DuckPondGame(settings: AppSettings, sound: SoundFx, private val context: Context?) : TimedMotionGame(settings, sound) {
    override val kind = GameKind.DUCK_POND
    override val countdownCaption = "Move one hand high, level or low. Hold over the duck."
    private val background = context?.let { BitmapFactory.decodeResource(it.resources, R.drawable.duck_pond_marsh) }
    private val bounds = RectF(0f, 0f, 1920f, 1080f)
    private val middleFraction = settings.duckMiddlePercent / 100f
    private val flight = DuckFlight((settings.duckFlightSeconds * 1000).toLong(), (settings.duckHoldSeconds * 1000).toLong())
    private val centerFraction = settings.duckCenterPercent / 100f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var aim: Int? = null
    internal val targetZone get() = flight.lane
    override val mistakes get() = flight.escaped

    override fun updatePlay(dtMs: Long, poses: Map<Int, MotionPose>): Boolean {
        aim = poses[0]?.duckZone(centerFraction, middleFraction)
        val previousMisses = flight.escaped
        val tagged = flight.advance(dtMs, aim)
        if (flight.escaped > previousMisses) {
            cue(SoundFx.Sfx.WHOOSH)
            fx.popup("Flew away", 960f, 390f, 0xFFFFE7B3.toInt(), 52f, 800L)
        }
        if (!tagged) return false
        scores[0]++
        fx.popup("+1", flight.x, flight.y - 65f, Color.WHITE, 78f, 800L)
        return true
    }

    override fun drawPlay(canvas: Canvas) {
        paint.color = Color.WHITE
        background?.let { canvas.drawBitmap(it, null, bounds, paint) }
        for (cell in 0 until 9) {
            val left = cell % 3 * 640f
            val top = 178f + cell / 3 * 244f
            val selected = aim == cell
            paint.color = if (selected) 0x6652EED1 else 0x1815333C
            canvas.drawRoundRect(left + 6f, top + 5f, left + 634f, top + 239f, 24f, 24f, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = if (selected) 7f else 2.5f
            paint.color = if (selected) 0xFF92FFDE.toInt() else 0x77F8EDCA
            canvas.drawRoundRect(left + 6f, top + 5f, left + 634f, top + 239f, 24f, 24f, paint)
            paint.style = Paint.Style.FILL
        }
        val x = flight.x
        val y = flight.y
        if (!flight.tagged) {
            val t = flight.age.toFloat() / flight.duration
            val wingFrame = if (t > 0.72f) 2 else ((flight.age / 75) % 8).toInt()
            canvas.withSave {
                translate(x, y)
                scale(flight.direction.toFloat(), 1f)
                rotate(-14f * (1f - t) + 8f * sin(t * PI.toFloat()))
                MallardArt.draw(this, context, 0f, 0f, 112f, wingFrame)
            }
            if (flight.charge > 0) ArcadeArt.drawArcRing(canvas, x, y, 105f, 8f,
                flight.charge.toFloat() / flight.hold, 0x55425965, 0xFFFFE58A.toInt())
        } else {
            paint.color = 0xAAADFFF3.toInt()
            val burst = flight.burstProgress
            for (i in 0 until 8) {
                val angle = i * PI / 4
                val distance = 55f + 85f * burst
                canvas.drawCircle(x + kotlin.math.cos(angle).toFloat() * distance, y + sin(angle).toFloat() * distance, 20f - 12f * burst, paint)
            }
            ArcadeArt.drawOutlinedText(canvas, "POP!", x, y + 15f, 46f, Color.WHITE)
        }
        // Bubbles rise from the selected zone to the tagged carnival target.
        if (flight.tagged) {
            val burst = flight.burstProgress
            val origin = flight.lane % 3 * 640f + 320f
            for (i in 0..3) {
                val progress = (burst * 2f - i * 0.1f).coerceIn(0f, 1f)
                if (progress >= 1f) continue
                val bx = origin + (x - origin) * progress
                val by = 910f + (y - 910f) * progress
                paint.color = 0xB883ECE3.toInt()
                canvas.drawCircle(bx, by, 17f + i * 2f, paint)
                paint.color = Color.WHITE
                canvas.drawCircle(bx - 6f, by - 6f, 4f, paint)
            }
        }
        val cue = when {
            flight.tagged -> "Tagged! Watch for the next duck"
            aim == null -> "Lift either hand above your hip"
            aim == flight.lane -> "Hold steady!"
            else -> "Reach toward the duck’s zone"
        }
        ArcadeArt.drawGlassPill(canvas, 535f, 928f, 1385f, 1034f, 42f, 0xE118393B.toInt(), 0xFFC8E6C1.toInt(), 2f)
        ArcadeArt.drawOutlinedText(canvas, cue, 960f, 996f, 46f, Color.WHITE)
    }
}
