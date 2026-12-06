package com.activekids.game.motion

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import com.activekids.game.GameSpace

/**
 * Fruit Punch's backdrop recipe, shared by every game. The scenery is drawn see-through (Settings → Scenery opacity),
 * so the camera picture shows faintly behind it. A dark wash and shaded side edges go on top, so the translucent
 * player skeleton and the game objects stand out against bright footage or scenery.
 *
 * [tint] is the wash colour (RGB; alpha is ignored); the alphas set how strongly it darkens the top and bottom of the
 * screen and the side edges.
 */
internal class SeeThroughStage(
    opacityPercent: Int,
    tint: Int = 0x05080F,
    topAlpha: Int = 0x55,
    bottomAlpha: Int = 0x99,
    edgeAlpha: Int = 0x80,
    private val edgeWidth: Float = 220f,
) {
    /** Layer alpha for the scenery; 255 means the setting asks for solid scenery and no layer is needed. */
    val sceneryAlpha = (opacityPercent.coerceIn(0, 100) * 255 / 100)

    private val rgb = tint and 0xFFFFFF
    private val wash = LinearGradient(0f, 0f, 0f, GameSpace.HEIGHT, argb(topAlpha), argb(bottomAlpha), Shader.TileMode.CLAMP)
    private val edgeLeft = LinearGradient(0f, 0f, edgeWidth, 0f, argb(edgeAlpha), rgb, Shader.TileMode.CLAMP)
    private val edgeRight = LinearGradient(GameSpace.WIDTH - edgeWidth, 0f, GameSpace.WIDTH, 0f, rgb, argb(edgeAlpha), Shader.TileMode.CLAMP)
    private val paint = Paint()

    private fun argb(alpha: Int) = (alpha.coerceIn(0, 255) shl 24) or rgb

    /** Draws [scenery] into a see-through layer. Game objects drawn afterwards stay fully solid. */
    inline fun scenery(canvas: Canvas, scenery: () -> Unit) {
        val layer = if (sceneryAlpha < 255) canvas.saveLayerAlpha(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, sceneryAlpha) else null
        scenery()
        layer?.let(canvas::restoreToCount)
    }

    /** The dark wash and side shading. Draw it right after the scenery, before the game objects. */
    fun shade(canvas: Canvas) {
        paint.shader = wash
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        paint.shader = edgeLeft
        canvas.drawRect(0f, 0f, edgeWidth, GameSpace.HEIGHT, paint)
        paint.shader = edgeRight
        canvas.drawRect(GameSpace.WIDTH - edgeWidth, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        paint.shader = null
    }

    /** Scenery plus shade in one call, for games whose whole backdrop is drawn in one place. */
    inline fun backdrop(canvas: Canvas, scenery: () -> Unit) {
        scenery(canvas, scenery)
        shade(canvas)
    }
}
