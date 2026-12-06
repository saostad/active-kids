package com.activekids.game.motion

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.core.graphics.ColorUtils
import com.activekids.game.GameSpace
import com.activekids.game.Palette
import com.activekids.settings.LimbInputMode
import kotlin.math.hypot

/**
 * Fruit Punch's blade trails, shared: a fading ribbon in the player's colour follows each tracked limb, with a glowing
 * tip right on the hand or foot, so every movement shows on screen the moment it happens.
 *
 * Call [update] from `updatePlay` (so trails freeze while the round is paused) and [draw] after the game objects.
 */
internal class LimbTrails(
    private val maxSlots: Int,
    private val limbs: LimbInputMode = LimbInputMode.HANDS_ONLY,
    private val maxPoints: Int = DEFAULT_POINTS,
) {
    private val trails = Array(maxSlots) { Array(LIMBS) { ArrayDeque<Point>() } }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)

    fun update(poses: Map<Int, MotionPose>) {
        for (slot in 0 until maxSlots) {
            val pose = poses[slot]
            val points = arrayOf(
                pose?.left?.hand.takeIf { limbs.usesHands },
                pose?.right?.hand.takeIf { limbs.usesHands },
                pose?.leftLeg?.let { it.foot ?: it.ankle }.takeIf { limbs.usesFeet },
                pose?.rightLeg?.let { it.foot ?: it.ankle }.takeIf { limbs.usesFeet },
                pose?.hipCenter.takeIf { limbs.usesButt },
            )
            for (limb in 0 until LIMBS) {
                val trail = trails[slot][limb]
                val point = points[limb]
                if (point == null) {
                    trail.clear()
                    continue
                }
                // A jump no real hand makes in one frame is a tracking glitch: start a fresh trail rather than streak
                // a line across the screen.
                trail.lastOrNull()?.let { last -> if (hypot(point.x - last.x, point.y - last.y) > MAX_STEP) trail.clear() }
                trail.addLast(point)
                while (trail.size > maxPoints) trail.removeFirst()
            }
        }
    }

    /** [core] is the bright inner line and tip colour, e.g. gold during a power-up. */
    fun draw(canvas: Canvas, core: Int = Color.WHITE, slotColor: (Int) -> Int = Palette::player) {
        for (slot in 0 until maxSlots) {
            val color = slotColor(slot)
            for (trail in trails[slot]) {
                if (trail.isEmpty()) continue
                for (i in 1 until trail.size) {
                    val frac = i.toFloat() / trail.size
                    val a = trail[i - 1]
                    val b = trail[i]
                    stroke.color = ColorUtils.setAlphaComponent(color, (frac * 220).toInt())
                    stroke.strokeWidth = 3f + frac * 12f
                    canvas.drawLine(a.x, a.y, b.x, b.y, stroke)
                    stroke.color = ColorUtils.setAlphaComponent(core, (frac * 200).toInt())
                    stroke.strokeWidth = 1f + frac * 5f
                    canvas.drawLine(a.x, a.y, b.x, b.y, stroke)
                }
                val tip = trail.last()
                fill.color = TIP_BACKING
                canvas.drawCircle(tip.x, tip.y, 16f, fill)
                stroke.strokeWidth = 4f
                stroke.color = color
                canvas.drawCircle(tip.x, tip.y, 15f, stroke)
                fill.color = core
                canvas.drawCircle(tip.x, tip.y, 6f, fill)
            }
        }
    }

    private companion object {
        const val LIMBS = 5
        const val DEFAULT_POINTS = 10
        const val TIP_BACKING = 0xD51B1824.toInt()
        const val MAX_STEP = GameSpace.HEIGHT / 3f
    }
}
