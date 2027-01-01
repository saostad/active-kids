package com.activekids.game.motion

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.withSave
import androidx.core.graphics.ColorUtils
import com.activekids.R
import com.activekids.game.ArcadeArt
import com.activekids.game.Chapter
import com.activekids.game.HintBudget
import com.activekids.game.Palette
import com.activekids.i18n.tr
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Orthographic Blender props move along separate near/far paths across the table.
 * Shadows follow contact, not the raised cup. Nothing identifies the pearl during a swap. */
internal class PearlArt(resources: Resources, private val chapter: Chapter?, opacity: Int) {
    private fun decode(r: Resources, id: Int) = checkNotNull(BitmapFactory.decodeResource(r, id))
    private val harbor = if (chapter == null) decode(resources, R.drawable.pearl_harbor) else null
    private val cup = decode(resources, when (chapter) {
        Chapter.CORAL -> R.drawable.pearl_reef_cup
        Chapter.AIRSHIP -> R.drawable.pearl_air_cup
        Chapter.OBSERVATORY -> R.drawable.pearl_star_cup
        else -> R.drawable.pearl_cup
    })
    private val pearl = decode(resources, R.drawable.pearl_glow)
    private val decoy = if (chapter == Chapter.OBSERVATORY) decode(resources, R.drawable.pearl_decoy) else null
    private val stage = SeeThroughStage(opacity, topAlpha = 0x12, bottomAlpha = 0x38, edgeAlpha = 0x49)
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val screen = RectF(0f, 0f, 1920f, 1080f)
    private val rect = RectF()
    private val bloom = RadialGradient(0f, 0f, 1f, 0xffffe698.toInt(), 0x00ffc447, Shader.TileMode.CLAMP)
    private val shade = RadialGradient(0f, 0f, 1f, intArrayOf(0xe5000a2d.toInt(), 0xa300091e.toInt(), 0x0000091e),
        floatArrayOf(0f, .6f, 1f), Shader.TileMode.CLAMP)
    private val star = Path().apply {
        for (k in 0..7) {
            val a = k * PI / 4
            val length = if (k % 2 == 0) 1f else .29f
            val x = length * cos(a).toFloat()
            val y = length * sin(a).toFloat()
            if (k == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }
    private val positions = Array(3) { PearlPlace(it.toFloat(), 0f) }

    fun draw(canvas: Canvas, backdrop: Bitmap?, game: PearlQuest, ms: Long, hints: HintBudget) {
        stage.backdrop(canvas) {
            ink.color = Color.WHITE
            canvas.drawBitmap(checkNotNull(backdrop ?: harbor), null, screen, ink)
            atmosphere(canvas, ms)
        }
        val guessing = game.phase == PearlPhase.CHOOSE
        val reveal = game.phase == PearlPhase.REVEAL
        val t = game.fraction
        val lift = when (game.phase) {
            PearlPhase.LOOK -> if (game.turn == 1) 1f else {
                val u = (game.phaseMs.toFloat() / game.rules.coverMs).coerceAtMost(1f)
                1f - (1f - u) * (1f - u)
            }
            PearlPhase.COVER -> 1f - t * t
            PearlPhase.REVEAL -> 1f - (1f - (t * 3f).coerceAtMost(1f)).let { it * it * it }
            else -> 0f
        }
        for (lane in 0..2) {
            positions[lane] = game.place(lane)
            val x = column(lane)
            val active = guessing && game.choices.any { it.hover == lane }
            val rim = when {
                reveal && game.answer == lane -> if (game.won) MINT else GOLD
                reveal && game.choices.any { it.locked == lane } -> CORAL
                active -> MINT
                else -> 0x78ffdc84
            }
            line.color = rim
            line.strokeWidth = if (active) 10f else 4f
            canvas.drawOval(x - 182f, BASE - 60f, x + 182f, BASE + 60f, line)
            line.strokeWidth = 2f
            canvas.drawOval(x - 190f, BASE - 66f, x + 190f, BASE + 66f, line)
        }
        // A stable depth order keeps the identity of the rear cup at the crossing.
        positions.sortBy { it.depth }
        for (place in positions) {
            val scale = 1f / (1f - place.depth * .105f)
            val x = 960f + (place.lane - 1f) * SPACING * scale
            val y = BASE + place.depth * 133f * scale
            val index = place.lane.toInt()
            val prize = index == game.answer
            val raised = lift > 0f && (prize || index == game.decoy ||
                reveal && game.choices.any { it.locked == index })
            val rise = if (raised) lift else 0f
            glow(canvas, x, y, (206f + rise * 28f) * scale, (72f + rise * 16f) * scale, shade,
                (255 - 150 * rise).toInt())
            if (raised && (prize || index == game.decoy)) {
                val flight = ((t * 3f - 1f) / 2f).coerceIn(0f, 1f)
                val bounce = if (prize && reveal && game.won) 56f * 4f * flight * (1f - flight) else 0f
                val ballY = BASE - 63f - bounce
                glow(canvas, x, BASE, 85f, 22f, shade, 236)
                if (prize) {
                    glow(canvas, x, ballY, 153f, 140f, bloom, (lift * 225).toInt())
                    drawProp(canvas, pearl, x, ballY, 158f)
                    for (i in 0..4) {
                        val angle = ms * .002 + i * 2 * PI / 5
                        glint(canvas, x + 100f * cos(angle).toFloat(), ballY + 76f * sin(angle).toFloat(),
                            10f + 4f * sin(ms * .008f + i), GOLD)
                    }
                } else {
                    canvas.withSave {
                        rotate(9f * sin(ms * .004f), x, ballY)
                        drawProp(this, checkNotNull(decoy), x, ballY, 154f)
                    }
                }
            }
            val side = if (index == 0) -1 else 1
            val drift = if (raised) 5f * sin(ms * .004f) * lift else 0f
            val cy = y - 117f * scale - 248f * rise + drift
            canvas.withSave {
                rotate(4f * side * rise, x, cy)
                drawProp(this, cup, x, cy, 320f * scale)
            }
        }
        if (guessing || reveal) {
            for (lane in 0..2) button(canvas, lane, game)
        }
        val helper = when {
            guessing && game.choices.none { it.armed } && hints.show("release", game.turn) ->
                tr("Lower your hand", "دستت را پایین بیاور")
            guessing && hints.show("choose", game.turn) -> tr("Point and hold", "اشاره کن و نگه دار")
            game.phase == PearlPhase.LOOK && hints.show("pearl", game.turn) ->
                tr("Follow the pearl", "مروارید را دنبال کن")
            else -> null
        }
        if (helper != null) {
            val y = if (guessing) 200f else 883f
            ArcadeArt.drawGlassPill(canvas, 692f, y, 1228f, y + 93f, 46f, 0xef10233d.toInt(), GOLD, 3f)
            ArcadeArt.drawOutlinedText(canvas, helper, 960f, y + 64f, 48f, Color.WHITE)
        }
        if (guessing) {
            ink.color = 0xc90b192e.toInt()
            canvas.drawRoundRect(482f, 1023f, 1438f, 1040f, 8f, 8f, ink)
            ink.color = if (t < .75f) MINT else GOLD
            val length = (1f - t) * 478f
            canvas.drawRoundRect(960f - length, 1023f, 960f + length, 1040f, 8f, 8f, ink)
        }
    }

    private fun button(canvas: Canvas, lane: Int, game: PearlQuest) {
        val x = column(lane)
        val y = 891f
        val answer = game.phase == PearlPhase.REVEAL && lane == game.answer
        val incorrect = !answer && game.phase == PearlPhase.REVEAL && game.choices.any { it.locked == lane }
        if (game.phase == PearlPhase.CHOOSE) {
            // Direction cues work even before a child can read the numbers.
            canvas.withSave {
                translate(x, y + 86f)
                rotate(90f * (lane - 1))
                line.color = GOLD
                line.strokeWidth = 8f
                drawLine(-18f, 7f, 0f, -11f, line)
                drawLine(0f, -11f, 18f, 7f, line)
            }
        }
        ink.color = when {
            answer -> MINT
            incorrect -> CORAL
            else -> 0xf20d203b.toInt()
        }
        canvas.drawCircle(x, y, 44f, ink)
        line.color = GOLD
        line.strokeWidth = 4f
        canvas.drawCircle(x, y, 44f, line)
        if (answer) {
            line.color = 0xff123444.toInt()
            line.strokeWidth = 8f
            canvas.drawLine(x - 18f, y, x - 6f, y + 13f, line)
            canvas.drawLine(x - 6f, y + 13f, x + 19f, y - 15f, line)
        } else if (incorrect) {
            line.color = 0xff441633.toInt()
            line.strokeWidth = 8f
            canvas.drawLine(x - 14f, y - 14f, x + 14f, y + 14f, line)
            canvas.drawLine(x + 14f, y - 14f, x - 14f, y + 14f, line)
        } else ArcadeArt.drawOutlinedText(canvas, (lane + 1).toString(), x, y + 17f, 49f, Color.WHITE)
        for ((slot, choice) in game.choices.withIndex()) {
            if (choice.hover != lane) continue
            val color = Palette.player(slot)
            val radius = 54f + slot * 11f
            line.strokeWidth = 9f
            line.color = color
            val progress = (choice.held.toFloat() / game.rules.holdMs).coerceAtMost(1f)
            canvas.drawArc(x - radius, y - radius, x + radius, y + radius, -90f, progress * 360f, false, line)
            val badge = x + if (slot == 0) -111f else 111f
            ink.color = 0xee0d203b.toInt()
            canvas.drawCircle(badge, y, 35f, ink)
            line.strokeWidth = 4f
            canvas.drawCircle(badge, y, 35f, line)
            ArcadeArt.drawOutlinedText(canvas, "P${slot + 1}", badge, y + 12f, 32f, color)
        }
    }

    private fun drawProp(canvas: Canvas, sprite: Bitmap, x: Float, y: Float, size: Float) {
        val r = size / 2f
        rect.set(x - r, y - r, x + r, y + r)
        ink.color = Color.WHITE
        canvas.drawBitmap(sprite, null, rect, ink)
    }

    private fun glow(canvas: Canvas, x: Float, y: Float, w: Float, h: Float, gradient: Shader, opacity: Int) {
        canvas.withSave {
            translate(x, y)
            scale(w, h)
            ink.color = Color.WHITE
            ink.shader = gradient
            ink.alpha = opacity
            drawCircle(0f, 0f, 1f, ink)
            ink.shader = null
        }
    }

    private fun glint(canvas: Canvas, x: Float, y: Float, size: Float, color: Int) {
        ink.color = color
        canvas.withSave {
            translate(x, y)
            scale(size, size)
            drawPath(star, ink)
        }
    }

    private fun atmosphere(canvas: Canvas, ms: Long) {
        for (i in 0..23) {
            val t = ((ms * (.05f + .007f * (i % 3)) + 71 * i) % 520)
            val x = (317 * i % 1920) + 24f * sin(ms * .002f + i)
            val opacity = (sin(PI * t / 520f) * 174).toInt()
            when (chapter) {
                Chapter.CORAL -> {
                    line.color = ColorUtils.setAlphaComponent(0xffbeffff.toInt(), opacity)
                    line.strokeWidth = 2f
                    canvas.drawCircle(x, 520f - t, 4f + i % 5 * 2, line)
                }
                Chapter.AIRSHIP -> {
                    ink.color = ColorUtils.setAlphaComponent(Color.WHITE, opacity / 2)
                    val start = (x + t * 4f) % 2048f
                    canvas.drawOval(start, 163f + i * 14, start + 67f, 166f + i * 14, ink)
                }
                Chapter.OBSERVATORY -> glint(canvas, x, 123f + (i * 71 % 313), 5f + opacity / 30f,
                    ColorUtils.setAlphaComponent(GOLD, opacity))
                else -> glow(canvas, x, 520f - t, 11f, 11f, bloom, opacity)
            }
        }
    }

    companion object {
        const val BASE = 763f
        const val SPACING = 505f
        val GOLD = 0xffffd678.toInt()
        private val MINT = 0xff59ffe3.toInt()
        private val CORAL = 0xffff7076.toInt()
        fun column(lane: Int) = 960f + (lane - 1) * SPACING
    }
}
