package com.activekids.game.motion

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import com.activekids.audio.SoundFx
import com.activekids.game.ArcadeArt
import com.activekids.game.GameKind
import com.activekids.game.GameSpace
import com.activekids.game.Palette
import com.activekids.game.ParticleStyle
import com.activekids.game.difficultyFor
import com.activekids.settings.AppSettings

internal class FruitNinjaGame(
    settings: AppSettings,
    sound: SoundFx,
) : TimedMotionGame(settings.copy(maxPlayers = minOf(settings.maxPlayers, 2)), sound) {
    override val kind = GameKind.FRUIT_NINJA
    override val scoreSound: SoundFx.Sfx? = null
    override val showWavePill = false
    override val countdownCaption = "Swipe or punch flying fruit & piñatas • Don't hit bombs!"

    private val playerCount = minOf(settings.maxPlayers, 2).coerceAtLeast(1)
    private val logic = FruitNinjaLogic(playerCount, settings.difficultyFor(GameKind.FRUIT_NINJA))

    private var hasStartedPlay = false
    private val lastPoses = arrayOfNulls<MotionPose>(2)
    private var missingMs = 0L
    private val handTrails = Array(2) { Array(2) { ArrayDeque<Point>() } }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val rect = RectF()
    private val path = Path()
    private val dojoWash = LinearGradient(
        0f, 0f, 0f, GameSpace.HEIGHT,
        0x360C1628.toInt(), 0x4E1C1018.toInt(), Shader.TileMode.CLAMP,
    )

    override val mistakes get() = logic.collisions
    override val playerMistakes get() = (0 until playerCount).associateWith { logic.collisions }
    override val streak get() = logic.streak
    override val feverActive get() = logic.streak >= 5
    override val feverPillLabel get() = if (logic.streak >= 5) "BLADE ×${logic.streak}" else null

    internal val activeFruitsForSim: List<FruitEntity> get() = logic.fruits

    override fun readyToPlay(poses: Map<Int, MotionPose>, dtMs: Long): Boolean {
        if (!hasStartedPlay) {
            if (poses.isEmpty()) return false
            for (i in 0 until playerCount) poses[i]?.let { lastPoses[i] = it }
            missingMs = 0L
            return true
        }
        return if (poses.isNotEmpty()) {
            for (i in 0 until playerCount) poses[i]?.let { lastPoses[i] = it }
            missingMs = 0L
            true
        } else {
            missingMs += dtMs
            missingMs < TRACKING_GRACE_MS
        }
    }

    override fun updatePlay(dtMs: Long, poses: Map<Int, MotionPose>): Boolean {
        hasStartedPlay = true
        val merged = buildMap {
            for (i in 0 until playerCount) {
                (poses[i] ?: lastPoses[i])?.let { put(i, it) }
            }
        }
        for (slot in 0 until playerCount) {
            val p = merged[slot]
            val hands = arrayOf(p?.left?.hand, p?.right?.hand)
            for (h in 0..1) {
                val pt = hands[h]
                val trail = handTrails[slot][h]
                if (pt != null) {
                    trail.addLast(pt)
                    while (trail.size > MAX_TRAIL_POINTS) trail.removeFirst()
                } else if (trail.isNotEmpty()) {
                    trail.removeFirst()
                }
            }
        }

        val gained = logic.advance(dtMs, merged)
        var anyScored = false
        for (i in 0 until playerCount) {
            if (gained[i] > 0) {
                scores[i] += gained[i]
                anyScored = true
            }
        }

        for (ev in logic.events) {
            when (ev.type) {
                FruitEventType.FRUIT_SLICED -> {
                    val col = ev.kind?.innerColor ?: 0xFFFACC15.toInt()
                    cue(if (ev.kind == FruitKind.PINATA) SoundFx.Sfx.PERFECT else SoundFx.Sfx.SLICE)
                    fx.burst(ev.x, ev.y, ParticleStyle.SPARKLE, 18, col, 380f, 15f, 480L)
                    if (ev.kind == FruitKind.PINATA) {
                        fx.confettiShower(GameSpace.WIDTH, 24)
                        fx.popup("PIÑATA! +${ev.points}", ev.x, ev.y - 45f, 0xFFF472B6.toInt(), 54f, 900L)
                    } else {
                        fx.popup("+${ev.points}", ev.x, ev.y - 36f, col, 42f, 650L)
                    }
                }
                FruitEventType.COMBO_BONUS -> {
                    cue(SoundFx.Sfx.COMBO_UP)
                    val headline = if (ev.comboCount >= 3) "TRIPLE SLICE! +${ev.points}" else "FRUIT PUNCH ×2! +${ev.points}"
                    fx.popup(headline, ev.x, ev.y - 95f, 0xFFFFD166.toInt(), 50f, 950L)
                }
                FruitEventType.BOMB_HIT -> {
                    cue(SoundFx.Sfx.BOMB)
                    fx.shake(24f, 340L)
                    fx.flash(0xFFEF4444.toInt(), 115, 250L)
                    fx.burst(ev.x, ev.y, ParticleStyle.SPARKLE, 26, 0xFFF97316.toInt(), 460f, 18f, 620L)
                    fx.popup("BOOM! -1 ♥", ev.x, ev.y - 40f, 0xFFFCA5A5.toInt(), 58f, 1_050L)
                }
                FruitEventType.HEART_RECOVERED -> {
                    cue(SoundFx.Sfx.POWERUP)
                    fx.popup("JUICE BOOST! +1 ♥", 1560f, 175f, 0xFF4ADE80.toInt(), 44f, 1_200L)
                }
            }
        }
        return anyScored
    }

    override fun drawPlay(canvas: Canvas) {
        paint.shader = dojoWash
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        paint.shader = null

        if (logic.bombFlashMs > 0L) {
            val alpha = ((logic.bombFlashMs / 450f) * 105f).toInt().coerceIn(0, 105)
            paint.color = Color.argb(alpha, 239, 68, 68)
            canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        }

        drawSlicedHalves(canvas)
        drawFruits(canvas)
        drawBladeRibbons(canvas)

        ArcadeArt.drawGlassPill(canvas, 28f, 956f, 390f, 1052f, 24f, 0xCC0A1526.toInt(), 0xFFEF4444.toInt(), 2.5f)
        ArcadeArt.drawOutlinedText(canvas, "SLICED: ${logic.slicedCount}", 209f, 1015f, 26f, Color.WHITE, outlineWidth = 3f)
    }

    private fun drawFruits(canvas: Canvas) {
        for (f in logic.fruits) {
            val r = f.kind.radius
            canvas.save()
            canvas.translate(f.x, f.y)
            canvas.rotate(f.angleDeg)
            if (f.kind == FruitKind.BOMB) {
                paint.color = f.kind.outerColor
                canvas.drawCircle(0f, 0f, r, paint)
                strokePaint.color = 0xFF64748B.toInt()
                strokePaint.strokeWidth = 5f
                canvas.drawCircle(0f, 0f, r, strokePaint)
                strokePaint.color = 0xFFEF4444.toInt()
                strokePaint.strokeWidth = 10f
                canvas.drawLine(-r * 0.42f, -r * 0.42f, r * 0.42f, r * 0.42f, strokePaint)
                canvas.drawLine(-r * 0.42f, r * 0.42f, r * 0.42f, -r * 0.42f, strokePaint)
                paint.color = 0xFFFACC15.toInt()
                canvas.drawCircle(r * 0.55f, -r * 0.82f, 11f, paint)
            } else if (f.kind == FruitKind.PINATA) {
                ArcadeArt.drawStar(canvas, 0f, 0f, r, r * 0.55f, f.kind.outerColor, f.kind.innerColor, 6f)
            } else {
                paint.color = f.kind.outerColor
                canvas.drawCircle(0f, 0f, r, paint)
                paint.color = f.kind.innerColor
                canvas.drawCircle(0f, 0f, r * 0.72f, paint)
                // Gloss highlight + leaf crown
                paint.color = 0x88FFFFFF.toInt()
                canvas.drawCircle(-r * 0.25f, -r * 0.25f, r * 0.18f, paint)
                paint.color = 0xFF22C55E.toInt()
                rect.set(-14f, -r - 18f, 14f, -r + 8f)
                canvas.drawRoundRect(rect, 8f, 8f, paint)
            }
            canvas.restore()
        }
    }

    private fun drawSlicedHalves(canvas: Canvas) {
        for (h in logic.halves) {
            val alpha = ((h.lifeMs / 950f).coerceIn(0f, 1f) * 255f).toInt()
            canvas.save()
            canvas.translate(h.x, h.y)
            canvas.rotate(h.angleDeg)
            paint.color = ColorUtils.setAlphaComponent(h.outerColor, alpha)
            rect.set(-h.radius, -h.radius, h.radius, h.radius)
            canvas.drawArc(rect, if (h.side < 0) 90f else -90f, 180f, true, paint)
            paint.color = ColorUtils.setAlphaComponent(h.innerColor, alpha)
            rect.set(-h.radius * 0.72f, -h.radius * 0.72f, h.radius * 0.72f, h.radius * 0.72f)
            canvas.drawArc(rect, if (h.side < 0) 90f else -90f, 180f, true, paint)
            canvas.restore()
        }
    }

    private fun drawBladeRibbons(canvas: Canvas) {
        for (slot in 0 until playerCount) {
            val col = Palette.player(slot)
            for (h in 0..1) {
                val trail = handTrails[slot][h]
                if (trail.isEmpty()) continue
                if (trail.size >= 2) {
                    val pts = trail.toList()
                    for (i in 1 until pts.size) {
                        val frac = i.toFloat() / pts.size
                        strokePaint.color = ColorUtils.setAlphaComponent(col, (frac * 210).toInt())
                        strokePaint.strokeWidth = 6f + frac * 18f
                        canvas.drawLine(pts[i - 1].x, pts[i - 1].y, pts[i].x, pts[i].y, strokePaint)
                        strokePaint.color = ColorUtils.setAlphaComponent(Color.WHITE, (frac * 185).toInt())
                        strokePaint.strokeWidth = 3f + frac * 7f
                        canvas.drawLine(pts[i - 1].x, pts[i - 1].y, pts[i].x, pts[i].y, strokePaint)
                    }
                }
                val tip = trail.last()
                paint.color = col
                canvas.drawCircle(tip.x, tip.y, 18f, paint)
                paint.color = Color.WHITE
                canvas.drawCircle(tip.x, tip.y, 9f, paint)
            }
        }
    }

    private companion object {
        const val MAX_TRAIL_POINTS = 9
        const val TRACKING_GRACE_MS = 1_500L
    }
}
