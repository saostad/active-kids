package com.activekids.game.motion

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.core.graphics.withTranslation
import com.activekids.game.ArcadeArt
import com.activekids.game.GameSpace
import kotlin.math.sin

/** Author one optional flag in each long approach, leaving both the landing and fence cue clear. */
internal class BridleFlags(fences: List<HorseFence>, private val cueMs: Long) {
    val crossings = buildList {
        var landing = 0L
        for (fence in fences) {
            val takeoff = (fence.takeoffMs / HorseJumpCourse.PLAYBACK_SPEED).toLong()
            if (takeoff - landing >= 3 * cueMs) add((landing + takeoff) / 2)
            landing = takeoff
        }
    }
    private var index = 0
    private var progress = 0f
    var side: Int? = null
        private set
    val x get() = GameSpace.WIDTH / 2 + (side ?: lastSide) * (300f + 465f * progress * progress)
    val y get() = 480f - 125f * progress
    private var lastSide = 1
    private val paint by lazy { Paint(Paint.ANTI_ALIAS_FLAG) }
    private val cloth by lazy { Path() }

    fun collect(time: Long, pose: MotionPose?): Boolean {
        while (index < crossings.size && time > crossings[index]) index++
        side = null
        val remaining = (crossings.getOrNull(index) ?: return false) - time
        if (remaining > cueMs) return false
        progress = 1 - remaining.toFloat() / cueMs
        val dir = if (index % 2 == 0) -1 else 1
        side = dir
        if (pose == null || !pose.measuredHip || pose.handPoints().none {
                (it.x - pose.shoulderCenter.x) * dir > 0 && it.y < pose.shoulderCenter.y
            }) return false
        lastSide = dir
        index++
        side = null
        return true
    }

    fun draw(canvas: Canvas) {
        val dir = side ?: return
        val size = .56f + progress * .7f
        val curl = sin(progress * 19f) * 16f
        canvas.withTranslation(x, y) {
            canvas.scale(-dir * size, size)
            paint.color = 0xFF312025.toInt()
            paint.strokeWidth = 13f
            canvas.drawLine(-75f, -101f, -75f, 147f, paint)
            paint.color = 0xFFFFD559.toInt()
            paint.strokeWidth = 6f
            canvas.drawLine(-75f, -101f, -75f, 147f, paint)
            canvas.drawCircle(-75f, -104f, 10f, paint)
            cloth.rewind()
            cloth.moveTo(-71f, -92f)
            cloth.cubicTo(-16f, -116f + curl, 42f, -55f, 110f, -92f - curl)
            cloth.lineTo(79f, -23f)
            cloth.lineTo(110f, 42f - curl)
            cloth.cubicTo(39f, 74f, -13f, 13f + curl, -71f, 40f)
            cloth.close()
            paint.color = 0xFF032844.toInt()
            canvas.drawPath(cloth, paint)
            paint.style = Paint.Style.STROKE
            paint.color = 0xFFFFCE43.toInt()
            canvas.drawPath(cloth, paint)
            paint.style = Paint.Style.FILL
            ArcadeArt.drawOutlinedText(canvas, "↑", 0f, 6f, 85f, 0xFFFFEF91.toInt())
        }
    }
}
