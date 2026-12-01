package com.activekids.game.motion

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.core.graphics.withSave
import com.activekids.audio.SoundFx
import com.activekids.game.ArcadeArt
import com.activekids.game.GameKind
import com.activekids.settings.AppSettings
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/** Select by screen-space reach, relative to this player's own shoulder and torso. */
internal fun MotionPose.duckZone(centerFraction: Float): Int? {
    val arm = listOf(left, right).filter { it.hand != null && it.hand.y <= it.shoulder.y }
        .maxByOrNull { it.hand!!.distanceTo(it.shoulder) } ?: return null
    val reach = arm.hand!!.x - arm.shoulder.x
    val center = torsoHeight * centerFraction
    return when {
        reach < -center -> 0
        reach > center -> 2
        else -> 1
    }
}

internal class DuckFlight(val duration: Long, val hold: Long, private val random: Random = Random.Default) {
    var lane = random.nextInt(3)
        private set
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
                lane = (lane + random.nextInt(1, 3)) % 3
                age = 0
                charge = 0
                tagged = false
            }
        }
        return hit
    }
}

internal fun drawPondDuck(canvas: Canvas, x: Float, y: Float, size: Float, flap: Float, paint: Paint) {
    canvas.withSave {
        translate(x, y)
        scale(size, size)
        paint.color = 0xFFFFBF49.toInt()
        drawOval(-1f, -0.34f, 0.65f, 0.56f, paint)
        paint.color = 0xFF167D72.toInt()
        drawCircle(0.47f, -0.32f, 0.48f, paint)
        paint.color = 0xFFFF914F.toInt()
        drawOval(0.73f, -0.32f, 1.17f, -0.13f, paint)
        paint.color = Color.WHITE
        drawCircle(0.60f, -0.45f, 0.105f, paint)
        paint.color = 0xFF183640.toInt()
        drawCircle(0.63f, -0.45f, 0.055f, paint)
        rotate(25f * flap, -0.3f, 0.06f)
        paint.color = 0xFFFFEBA2.toInt()
        drawOval(-0.87f, -0.33f, 0.10f, 0.14f, paint)
    }
}

internal class DuckPondGame(settings: AppSettings, sound: SoundFx) : TimedMotionGame(settings, sound) {
    override val kind = GameKind.DUCK_POND
    override val countdownCaption = "Lift one hand. Reach left, up, or right to tag a duck."
    private val flight = DuckFlight((settings.duckFlightSeconds * 1000).toLong(), (settings.duckHoldSeconds * 1000).toLong())
    private val centerFraction = settings.duckCenterPercent / 100f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var aim: Int? = null
    internal val targetZone get() = flight.lane
    override val mistakes get() = flight.escaped

    override fun updatePlay(dtMs: Long, poses: Map<Int, MotionPose>): Boolean {
        aim = poses[0]?.duckZone(centerFraction)
        val previousMisses = flight.escaped
        val tagged = flight.advance(dtMs, aim)
        if (flight.escaped > previousMisses) {
            cue(SoundFx.Sfx.WHOOSH)
            fx.popup("Flew away", 960f, 390f, 0xFFFFE7B3.toInt(), 52f, 800L)
        }
        if (!tagged) return false
        scores[0]++
        fx.popup("+1", flight.lane * 640f + 320f, 455f, Color.WHITE, 78f, 800L)
        return true
    }

    override fun drawPlay(canvas: Canvas) {
        ArcadeArt.drawGradientBackdrop(canvas, 0xFF19597B.toInt(), 0xFFA6E7CC.toInt())
        paint.color = 0xFFFFDD94.toInt()
        canvas.drawCircle(1650f, 310f, 90f, paint)
        for (i in 0..4) {
            paint.color = 0xFF559F8E.toInt()
            canvas.drawOval(i * 490f - 290f, 724f - (i % 2) * 65f, i * 490f + 530f, 1050f, paint)
        }
        paint.color = 0xFF247E89.toInt()
        canvas.drawRect(0f, 850f, 1920f, 1080f, paint)
        paint.strokeWidth = 5f
        for (i in 0 until 16) {
            val x = i * 131f + 17f * sin(playTimeMs / 1000f + i)
            val y = 876f + (i % 3) * 66f
            paint.color = 0x668EE5DA
            canvas.drawLine(x, y, x + 65f, y, paint)
        }
        for (i in 0 until 20) {
            val x = if (i < 10) i * 16f else 1920f - (i - 10) * 16f
            val top = 825f + (i * 47 % 108)
            paint.color = 0xFF165B55.toInt()
            canvas.drawLine(x, 1080f, x - 12f, top, paint)
            paint.color = 0xFFA66943.toInt()
            canvas.drawRoundRect(x - 18f, top - 30f, x - 6f, top + 15f, 6f, 6f, paint)
        }
        for (i in 0..2) {
            val left = i * 640f
            val selected = aim == i
            paint.color = if (selected) 0x6049FFCF else 0x28133950
            canvas.drawRoundRect(left + 14f, 280f, left + 626f, 835f, 54f, 54f, paint)
            val direction = when (i) { 0 -> "LEFT"; 1 -> "UP"; else -> "RIGHT" }
            ArcadeArt.drawOutlinedText(canvas, direction, left + 320f, 795f, 44f, if (selected) 0xFF9CFFDF.toInt() else Color.WHITE)
        }
        val t = flight.age.toFloat() / flight.duration
        val x = flight.lane * 640f + 140f + 350f * t
        val y = 552f + 62f * sin(t * 2 * PI).toFloat()
        if (!flight.tagged) {
            drawPondDuck(canvas, x, y, 92f, sin(t * 10 * PI).toFloat(), paint)
            ArcadeArt.drawArcRing(canvas, x, y, 128f, 12f, flight.charge.toFloat() / flight.hold, 0x444B7381, 0xFFFFED85.toInt())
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
            val origin = flight.lane * 640f + 320f
            for (i in 0..3) {
                val progress = (burst * 2f - i * 0.1f).coerceIn(0f, 1f)
                if (progress >= 1f) continue
                val bx = origin + (x - origin) * progress
                val by = 815f + (y - 815f) * progress
                paint.color = 0xB883ECE3.toInt()
                canvas.drawCircle(bx, by, 17f + i * 2f, paint)
                paint.color = Color.WHITE
                canvas.drawCircle(bx - 6f, by - 6f, 4f, paint)
            }
        }
        val cue = when {
            flight.tagged -> "Tagged! Watch for the next duck"
            aim == null -> "Raise one hand to aim"
            aim == flight.lane -> "Hold steady!"
            else -> "Reach toward the duck’s zone"
        }
        ArcadeArt.drawOutlinedText(canvas, cue, 960f, 974f, 54f, Color.WHITE)
    }
}
