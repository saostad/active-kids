package com.activekids.game.motion

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.core.graphics.withSave
import com.activekids.settings.AppSettings
import kotlin.math.cos
import kotlin.math.sin

/** One record per real launch. The target reports the result, never a timer or a prediction. */
internal class TrailAttack(val kind: TrailThrow, var target: TrailRacer) {
    enum class Result { HIT, EVADED, SHIELD }
    val alsoHit = ArrayList<TrailRacer>()
    var result: Result? = null
    var progress = 0f
    var shownMs = 0L
}

internal class TrailAttacks(settings: AppSettings) {
    private val duration = (settings.runnerThrowSeconds * 500f).toLong().coerceAtLeast(1)
    private val knockMs = (settings.runnerKnockSeconds * 1000).toLong()
    private val pending = ArrayList<TrailAttack>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val bounds = RectF()
    private val shield = Path().apply {
        moveTo(0f,-26f); lineTo(23f,-17f); quadTo(23f,15f,0f,27f)
        quadTo(-23f,15f,-23f,-17f); close()
    }
    private val TrailAttack.blast get() = kind.explosive && result == TrailAttack.Result.HIT
    private val TrailAttack.displayMs get() = if (blast) maxOf(knockMs, duration) else duration
    val current get() = pending.firstOrNull { it.blast } ?: pending.firstOrNull { it.result != null } ?: pending.firstOrNull()

    fun fire(kind: TrailThrow, target: TrailRacer) = TrailAttack(kind, target).also { pending.add(it) }

    fun intercepted(shot: TrailAttack) { pending.remove(shot) }

    fun advance(dtMs: Long, racers: Collection<TrailRacer>) {
        if (dtMs <= 0L || pending.isEmpty()) return
        val showing = current
        if (showing?.result != null) showing.shownMs += dtMs
        pending.removeAll { it.shownMs >= it.displayMs || it.result == null && (!it.target.running || it.target !in racers) }
    }

    /** The victim may already be behind the camera. Keep one compact account of the actual
     * knockdown, including anyone caught in the blast, in the existing shot indicator. */
    private fun blastResult(canvas: Canvas, assets: TrailDashAssets, shot: TrailAttack, direction: Float, age: Float) = with(canvas) {
        val count = shot.alsoHit.size + 1
        val stride = minOf(76f, 173f / count)
        paint.style = Paint.Style.FILL
        paint.color = 0xEE251427.toInt()
        drawRoundRect(-132f, -47f, 132f, 47f, 46f, 46f, paint)
        val from = -90f * direction
        assets.icon(shot.kind)?.let {
            bounds.set(from - 30f, -30f, from + 30f, 30f)
            drawBitmap(it, null, bounds, paint)
        }
        for (i in count - 1 downTo 0) {
            val victim = if (i == 0) shot.target else shot.alsoHit[i - 1]
            val t = victim.blastProgress
            val arc = TrailMotion.arc(t)
            val size = if (i == 0) 38f else minOf(30f, stride)
            withSave {
                translate(direction * (86f - stride * i - 29f * age), -58f * arc)
                paint.color = 0xFFEB5718.toInt()
                drawCircle(0f, 0f, size + 7f, paint)
                paint.color = 0xFFFFD861.toInt()
                drawCircle(0f, 0f, size + 3f, paint)
                paint.strokeWidth = 5f
                for (j in 0..7) {
                    val a = j * .785398f
                    val r = size + 9f
                    val tip = r + 22f * (1f - t)
                    drawLine(r*cos(a), r*sin(a), tip*cos(a), tip*sin(a), paint)
                }
                rotate(-360f * TrailSection.smooth(t))
                assets.portrait(victim.character)?.let {
                    bounds.set(-size, -size, size, size)
                    drawBitmap(it, null, bounds, paint)
                }
            }
        }
    }

    /** Keep a single moving icon and portrait next to the inventory, even for a volley. */
    fun draw(canvas: Canvas, assets: TrailDashAssets, x: Float, y: Float, right: Boolean) {
        val shot = current ?: return
        val age = shot.shownMs.toFloat() / shot.displayMs
        val direction = if (right) -1f else 1f
        val color = when (shot.result) {
            TrailAttack.Result.HIT -> 0xFFFFB327.toInt()
            TrailAttack.Result.SHIELD -> 0xFF50DBFF.toInt()
            TrailAttack.Result.EVADED -> 0xFF86E1B8.toInt()
            null -> shot.target.character.accent.toInt()
        }
        canvas.withSave {
            translate(x, y)
            if (shot.blast) {
                blastResult(this, assets, shot, direction, age)
                return@withSave
            }
            paint.style = Paint.Style.FILL
            paint.color = 0xDB08152B.toInt()
            drawRoundRect(-132f,-47f,132f,47f,46f,46f,paint)
            val end = 84f * direction
            val t = if (shot.result == null) shot.progress else 0f
            paint.color = color
            for (i in -2..2) drawCircle(i * 21f, 0f, 3f, paint)
            val px = end * (1.5f * t - 1f)
            val py = -13f * TrailMotion.arc(t)
            assets.icon(shot.kind)?.let {
                bounds.set(px-30f,py-30f,px+30f,py+30f)
                drawBitmap(it,null,bounds,paint)
            }
            translate(end, 0f)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 4f
            drawCircle(0f,0f,38f,paint)
            val hit = shot.result == TrailAttack.Result.HIT
            withSave {
                if (hit) rotate(32f * TrailMotion.recoil(age))
                assets.portrait(shot.target.character)?.let {
                    bounds.set(-36f,-36f,36f,36f)
                    drawBitmap(it,null,bounds,paint)
                }
            }
            if (shot.result == null) return@withSave
            if (hit) {
                for (i in 0..9) {
                    val a = i * .628319f
                    val r = 41f + age*23f
                    val tip = r + (1f-age)*18f
                    drawLine(r*cos(a),r*sin(a),tip*cos(a),tip*sin(a),paint)
                }
            }
            translate(-end, 0f)
            paint.style = Paint.Style.FILL
            paint.color = 0xFF08152B.toInt()
            drawCircle(0f,0f,31f,paint)
            paint.color = color
            paint.strokeWidth = 8f
            paint.strokeCap = Paint.Cap.ROUND
            when (shot.result) {
                TrailAttack.Result.HIT -> {
                    drawLine(-17f,0f,-4f,13f,paint)
                    drawLine(-4f,13f,19f,-15f,paint)
                }
                TrailAttack.Result.EVADED -> {
                    drawLine(-17f,17f,17f,-17f,paint)
                    drawLine(17f,-17f,17f,4f,paint)
                    drawLine(17f,-17f,-4f,-17f,paint)
                }
                TrailAttack.Result.SHIELD -> drawPath(shield,paint)
                null -> Unit
            }
        }
    }
}
