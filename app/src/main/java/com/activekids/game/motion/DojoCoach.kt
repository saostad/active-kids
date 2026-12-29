package com.activekids.game.motion

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import androidx.core.graphics.withSave
import kotlin.math.PI
import kotlin.math.atan2

/** A jointed demonstration model in the guide's own torso units, facing the player. */
internal class DojoCoach {
    private val ink = 0xFF142238.toInt()
    private val skin = 0xFFECB17D.toInt()
    private val brush = Paint(Paint.ANTI_ALIAS_FLAG)
    private val jacket = Path()
    private val fabric = LinearGradient(-.14f, 0f, .14f, 0f,
        intArrayOf(0xFFA3B8CF.toInt(), Color.WHITE, 0xFFEDF4FC.toInt(), 0xFF9CB1D1.toInt()),
        null, Shader.TileMode.CLAMP)

    private fun Canvas.stroke(x: Float, y: Float, x2: Float, y2: Float, width: Float, color: Int) {
        brush.color = color
        brush.strokeWidth = width
        brush.strokeCap = Paint.Cap.ROUND
        drawLine(x, y, x2, y2, brush)
    }

    private fun Canvas.segment(a: Point, b: Point, width: Float) = withSave {
        translate(a.x, a.y)
        rotate(atan2(a.x - b.x, b.y - a.y) * 180f / PI.toFloat())
        val length = a.distanceTo(b)
        stroke(0f, 0f, 0f, length, width + .034f, ink)
        brush.shader = fabric
        stroke(0f, 0f, 0f, length, width, Color.WHITE)
        brush.shader = null
        stroke(-width * .45f, length * .8f, width * .45f, length * .8f, .014f, 0x99748CAC.toInt())
    }

    private fun Canvas.limb(part: GuideLimb, leg: Boolean) {
        segment(part.start, part.joint, if (leg) .31f else .245f)
        segment(part.joint, part.end, if (leg) .25f else .18f)
        val tip = part.end
        brush.color = ink
        if (leg) {
            val sign = if (part.start.x < 0f) -1f else 1f
            val dx = if (tip.y < 1f) sign * .06f else sign * .17f
            stroke(tip.x, tip.y, tip.x + dx, tip.y + .04f, .166f, ink)
            stroke(tip.x, tip.y, tip.x + dx, tip.y + .04f, .128f, skin)
        } else {
            drawCircle(tip.x, tip.y, .118f, brush)
            brush.color = skin
            drawCircle(tip.x, tip.y, .095f, brush)
            brush.color = 0xFFFFCF9F.toInt()
            drawCircle(tip.x - .03f, tip.y - .035f, .044f, brush)
        }
    }

    fun draw(canvas: Canvas, guide: PoseGuide, x: Float, y: Float, scale: Float, belt: Int) = canvas.withSave {
        translate(x, y)
        scale(scale, scale)
        val left = guide.leftArm.start
        val right = guide.rightArm.start
        val neck = (left.x + right.x) / 2f
        val height = (left.y + right.y) / 2f
        // A raised leg sweeps in front of the jacket on axe and crescent kicks.
        val leftUp = guide.leftLeg.end.y < guide.leftLeg.start.y
        val rightUp = guide.rightLeg.end.y < guide.rightLeg.start.y
        if (!rightUp) limb(guide.rightLeg, true)
        if (!leftUp) limb(guide.leftLeg, true)
        jacket.rewind()
        jacket.moveTo(-.38f, .1f)
        jacket.lineTo(left.x - .04f, left.y)
        jacket.lineTo(neck, height - .1f)
        jacket.lineTo(right.x + .04f, right.y)
        jacket.lineTo(.38f, .1f)
        jacket.close()
        brush.color = 0xFFEDF3FC.toInt()
        drawPath(jacket, brush)
        stroke(neck - .21f, height - .03f, neck, height + .34f, .083f, ink)
        stroke(neck + .21f, height - .03f, -.14f, -.17f, .086f, ink)
        stroke(-.37f, -.11f, .37f, -.11f, .157f, ink)
        stroke(-.37f, -.11f, .37f, -.11f, .11f, belt)
        for (side in -1..1 step 2) {
            stroke(0f, -.11f, side * .14f, .21f, .109f, ink)
            stroke(0f, -.11f, side * .14f, .21f, .068f, belt)
        }
        val brow = height - .38f
        stroke(neck, height - .24f, neck, height - .02f, .20f, skin)
        brush.color = ink
        drawCircle(neck, brow, .301f, brush)
        brush.color = skin
        drawOval(neck - .254f, brow - .19f, neck + .254f, brow + .31f, brush)
        brush.color = ink
        drawOval(neck - .28f, brow - .265f, neck + .16f, brow - .048f, brush)
        for (side in -1..1 step 2) {
            val eye = neck + side * .11f
            stroke(eye, brow + .035f, eye, brow + .075f, .052f, ink)
        }
        brush.style = Paint.Style.STROKE
        brush.strokeWidth = .019f
        drawArc(neck - .082f, brow + .102f, neck + .082f, brow + .201f, 24f, 132f, false, brush)
        brush.style = Paint.Style.FILL
        if (rightUp) limb(guide.rightLeg, true)
        if (leftUp) limb(guide.leftLeg, true)
        limb(guide.rightArm, false)
        limb(guide.leftArm, false)
    }
}
