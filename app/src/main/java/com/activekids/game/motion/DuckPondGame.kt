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
import com.activekids.settings.GameDifficulty
import com.activekids.game.difficultyFor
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

internal class DuckFlight(
    val duration: Long, val hold: Long, private val random: Random = Random.Default,
    val assisted: Boolean = true, val capacity: Int = 0, private val balloonInterval: Int = 4,
    private val protectionMs: Long = 3000,
) {
    var pass = 1
        private set
    val balloon get() = !assisted && pass % balloonInterval == 0
    var ammo = capacity
        private set
    var shots = 0
        private set
    var impacts = 0
        private set
    private var protectedMs = 0L
    private var heldCell: Int? = null
    private var firedCell: Int? = null
    private var destination = random.nextInt(9)
    var direction = if (destination % 3 == 0) -1 else 1
        private set
    private val t get() = (if (tagged) taggedAt else age).toFloat() / duration
    // Approach from the neighboring column, then coast through the destination.
    private val approach get() = (t / ((duration - hold).toFloat() / duration * 0.5f)).coerceIn(0f, 1f)
    val x: Float get() {
        if (balloon) return (destination % 3 + 0.5f) * 640f + 100f * sin(PI.toFloat() * t)
        if (!assisted) {
            val progress = if (direction > 0) t else 1f - t
            return -120f + 2160f * progress
        }
        return ((destination % 3 + 0.5f) * 640f +
        direction * (-730f * (1f - approach) * (1f - approach) + 220f * (t - 0.5f))).coerceIn(85f, 1835f)
    }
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
            protectedMs = (protectedMs - step).coerceAtLeast(0L)
            age += step
            remaining -= step
            if (!tagged) {
                if (aim != heldCell && aim != null) charge = 0
                if (aim != firedCell) firedCell = null
                if (aim != null) heldCell = aim
                charge = when {
                    aim == null -> (charge - step).coerceAtLeast(0L)
                    firedCell == aim || (!assisted && ammo == 0) -> 0
                    else -> charge + step
                }
                if (aim != null && charge >= hold) {
                    shots++
                    if (!assisted) ammo--
                    firedCell = aim
                    charge = 0
                    if (aim == lane && x in 0f..1920f) {
                        taggedAt = age
                        tagged = true
                        hit = true
                    }
                }
            }
            if (age == end) {
                if (!tagged) {
                    escaped++
                    if (balloon && protectedMs == 0L) {
                        impacts++
                        protectedMs = protectionMs
                    }
                }
                pass++
                ammo = capacity
                heldCell = null
                firedCell = null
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
    private val difficulty = settings.difficultyFor(kind)
    override val countdownCaption = if (difficulty == GameDifficulty.EASY) "Hold a zone to fire a bubble!"
        else "Hold to fire. Stop storm balloons before they reach shore!"
    override val scoreSound = SoundFx.Sfx.POP
    private val background = context?.let { BitmapFactory.decodeResource(it.resources, R.drawable.duck_pond_marsh) }
    private val bounds = RectF(0f, 0f, 1920f, 1080f)
    private val middleFraction = settings.duckMiddlePercent / 100f
    private val flight = DuckFlight(
        (settings.duckFlightSeconds * 1000).toLong(), (settings.duckHoldSeconds * 1000).toLong(),
        assisted = difficulty == GameDifficulty.EASY,
        capacity = settings.duckShotsPerPass - if (difficulty == GameDifficulty.HARD) 1 else 0,
        balloonInterval = settings.duckBalloonInterval, protectionMs = settings.duckProtectionSeconds * 1000L,
    )
    private val centerFraction = settings.duckCenterPercent / 100f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var aim: Int? = null
    internal val targetZone get() = flight.lane
    override val mistakes get() = flight.impacts
    private var shotCell = 4
    private var shotX = 960f
    private var shotY = 544f
    private var missed = false
    private var shotAt = Long.MIN_VALUE / 2
    private val shotProgress get() = ((playTimeMs - shotAt).toFloat() / flight.hold).coerceIn(0f, 1f)

    override fun updatePlay(dtMs: Long, poses: Map<Int, MotionPose>): Boolean {
        aim = poses[0]?.duckZone(centerFraction, middleFraction)
        val previousMisses = flight.escaped
        val previousShots = flight.shots
        val wasBalloon = flight.balloon
        val tagged = flight.advance(dtMs, aim)
        if (flight.shots != previousShots) {
            shotAt = playTimeMs
            shotCell = aim ?: shotCell
            missed = !tagged
            shotX = if (tagged) flight.x else (shotCell % 3 + 0.5f) * 640f
            shotY = if (tagged) flight.y else 300f + shotCell / 3 * 244f
            cue(SoundFx.Sfx.BUBBLE_SHOT)
            if (!tagged) fx.popup("MISS", (shotCell % 3 + 0.5f) * 640f, 300f + shotCell / 3 * 244f, 0xFFFFCE88.toInt(), 64f, 700L)
        }
        if (flight.balloon && !wasBalloon) cue(SoundFx.Sfx.WARNING)
        if (flight.escaped > previousMisses) {
            cue(SoundFx.Sfx.WHOOSH)
            fx.popup(if (wasBalloon) "Balloon reached shore!" else "Flew away", 960f, 390f, 0xFFFFE7B3.toInt(), 52f, 800L)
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
            val selected = flight.assisted && aim == cell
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
            val wingFrame = if (flight.assisted && t > 0.72f) 2 else ((flight.age / 75) % 8).toInt()
            if (flight.balloon) {
                val radius = 34f + 116f * t * t
                paint.color = 0xFF542F70.toInt()
                canvas.drawCircle(x, y, radius, paint)
                paint.color = 0xFFA775D2.toInt()
                canvas.drawCircle(x - radius * 0.25f, y - radius * 0.24f, radius * 0.57f, paint)
                ArcadeArt.drawOutlinedText(canvas, "!", x, y + radius * 0.44f, radius * 1.25f, Color.WHITE)
            } else canvas.withSave {
                translate(x, y)
                scale(flight.direction.toFloat(), 1f)
                rotate(-14f * (1f - t) + 8f * sin(t * PI.toFloat()))
                MallardArt.draw(this, context, 0f, 0f, 112f, wingFrame)
            }
            if (flight.assisted && flight.charge > 0) ArcadeArt.drawArcRing(canvas, x, y, 105f, 8f,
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
        val cell = aim ?: shotCell
        val tx = (cell % 3 + 0.5f) * 640f
        if (shotProgress < 1f) {
            val progress = shotProgress
            val startX = 960f + ((shotCell % 3 + 0.5f) * 640f - 960f) * 0.17f
            val startY = 972f - (2 - shotCell / 3) * 28f
            val bx = startX + (shotX - startX) * progress
            val by = startY + (shotY - startY) * progress
            paint.color = 0xD78DEEDF.toInt()
            canvas.drawCircle(bx, by, 26f - 12f * progress, paint)
            paint.color = Color.WHITE
            canvas.drawCircle(bx - 6f, by - 6f, 4f, paint)
        }
        // A foreshortened toy launcher. The muzzle shifts and rises with the selected row.
        val dx = (tx - 960f) * 0.17f
        val dy = -58f - (2 - cell / 3) * 28f
        canvas.withSave {
            translate(960f, 1030f + 12f * (1f - shotProgress))
            rotate(Math.toDegrees(kotlin.math.atan2(dx, -dy).toDouble()).toFloat())
            val length = kotlin.math.hypot(dx, dy)
            paint.color = 0xFF173E56.toInt()
            drawRoundRect(-46f, -length, 46f, 30f, 24f, 24f, paint)
            paint.color = 0xFF32CCBB.toInt()
            drawRoundRect(-34f, -length, 34f, 3f, 16f, 16f, paint)
            paint.color = 0xFFFFC663.toInt()
            drawOval(-49f, -length - 13f, 49f, -length + 17f, paint)
            paint.color = 0xFF173E56.toInt()
            drawOval(-33f, -length - 6f, 33f, -length + 8f, paint)
        }
        val cue = when {
            !flight.assisted && flight.ammo == 0 -> "Reload on next pass"
            missed && shotProgress < 1f -> "Miss! Change aim to retry"
            flight.balloon && !flight.tagged -> "Stop the storm balloon!"
            aim == null -> "Lift a hand to aim"
            else -> "Hold to fire"
        }
        ArcadeArt.drawGlassPill(canvas, 48f, 934f, 665f, 1020f, 30f, 0xDD18393B.toInt(), 0xFFBEDCCA.toInt(), 2f)
        ArcadeArt.drawOutlinedText(canvas, cue, 356f, 992f, 40f, Color.WHITE)
        if (!flight.assisted) {
            ArcadeArt.drawGlassPill(canvas, 1450f, 934f, 1872f, 1020f, 30f, 0xDD18393B.toInt(), 0xFFFFC663.toInt(), 2f)
            ArcadeArt.drawOutlinedText(canvas, "BUBBLES  ${flight.ammo} / ${flight.capacity}", 1661f, 992f, 39f, Color.WHITE)
        }
    }
}
