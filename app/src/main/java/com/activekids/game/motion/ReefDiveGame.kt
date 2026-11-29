package com.activekids.game.motion

import android.content.Context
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
import kotlin.math.sin

internal class ReefDiveGame(
    settings: AppSettings,
    sound: SoundFx,
    context: Context? = null,
) : TimedMotionGame(settings.copy(maxPlayers = minOf(settings.maxPlayers, 2)), sound) {
    override val kind = GameKind.REEF_DIVE
    override val scoreSound: SoundFx.Sfx? = null
    override val showWavePill = false
    override val countdownCaption = "Swim with your hands to collect pearls • Dodge jellyfish!"

    private val playerCount = minOf(settings.maxPlayers, 2).coerceAtLeast(1)
    private val logic = ReefDiveLogic(playerCount, settings.difficultyFor(GameKind.REEF_DIVE))
    private var videoPlayer: PovVideoPlayer? = context?.let {
        PovVideoPlayer(it, VIDEO_ASSET, loop = true)
    }

    private var hasStartedPlay = false
    private val lastPoses = arrayOfNulls<MotionPose>(2)
    private var missingMs = 0L

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val rect = RectF()
    private val path = Path()
    private val videoDest = RectF(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT)
    private val oceanFallback = LinearGradient(
        0f, 0f, 0f, GameSpace.HEIGHT,
        0xFF0369A1.toInt(), 0xFF0F172A.toInt(), Shader.TileMode.CLAMP,
    )
    private val topScrim = LinearGradient(
        0f, 0f, 0f, 165f,
        0xAA041E2B.toInt(), Color.TRANSPARENT, Shader.TileMode.CLAMP,
    )

    override val mistakes get() = logic.collisions
    override val playerMistakes get() = (0 until playerCount).associateWith { logic.collisions }
    override val streak get() = logic.streak
    override val feverActive get() = logic.streak >= 5
    override val feverPillLabel get() = if (logic.streak >= 5) "DIVE ×${logic.streak}" else null

    internal val activeItemsForSim: List<ReefItem> get() = logic.items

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
        val gained = logic.advance(dtMs, merged)
        var anyScore = false
        for (i in 0 until playerCount) {
            if (gained[i] > 0) {
                scores[i] += gained[i]
                anyScore = true
            }
        }

        videoPlayer?.setTargetTimeMs(logic.elapsedMs)

        for (ev in logic.events) {
            when (ev.type) {
                ReefEventType.CLAM_COLLECTED -> {
                    cue(SoundFx.Sfx.PERFECT)
                    fx.burst(ev.x, ev.y, ParticleStyle.SPARKLE, 20, 0xFFFACC15.toInt(), 320f, 14f, 520L)
                    fx.popup("GOLDEN CLAM! +${ev.points}", ev.x, ev.y - 45f, 0xFFFACC15.toInt(), 46f, 900L)
                }
                ReefEventType.PEARL_COLLECTED -> {
                    cue(SoundFx.Sfx.COLLECT)
                    fx.burst(ev.x, ev.y, ParticleStyle.BUBBLE_DROP, 14, 0xFFA5F3FC.toInt(), 260f, 12f, 450L)
                    fx.popup("+${ev.points}", ev.x, ev.y - 35f, 0xFFE0F2FE.toInt(), 40f, 700L)
                }
                ReefEventType.JELLY_ZAP -> {
                    cue(SoundFx.Sfx.HIT)
                    fx.shake(15f, 260L)
                    fx.flash(0xFFE879F9.toInt(), 75, 200L)
                    fx.popup("JELLY ZAP! -1 ♥", ev.x, ev.y - 40f, 0xFFF5D0FE.toInt(), 48f, 950L)
                }
                ReefEventType.STREAK_MILESTONE -> {
                    cue(SoundFx.Sfx.FEVER)
                    fx.confettiShower(GameSpace.WIDTH, 20)
                    fx.popup("REEF COMBO ×${ev.streak}!", CENTER_X, 220f, 0xFF38BDF8.toInt(), 50f, 1_000L)
                }
                ReefEventType.HEART_RECOVERED -> {
                    cue(SoundFx.Sfx.POWERUP)
                    fx.popup("CORAL BLESSING! +1 ♥", 1560f, 175f, 0xFF4ADE80.toInt(), 44f, 1_200L)
                }
            }
        }
        return anyScore
    }

    override fun drawPlay(canvas: Canvas) {
        val driftY = sin(logic.elapsedMs / 900.0).toFloat() * 10f
        val drawn = videoPlayer?.drawFrame(canvas, videoDest, bitmapPaint, offsetY = driftY) == true
        if (!drawn) {
            drawFallbackOcean(canvas)
        }

        paint.shader = topScrim
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, 165f, paint)
        paint.shader = null

        drawAmbientBubbles(canvas)
        drawReefItems(canvas)
        drawHandRings(canvas)

        ArcadeArt.drawGlassPill(canvas, 28f, 956f, 430f, 1052f, 24f, 0xCC0A1526.toInt(), 0xFF2DD4BF.toInt(), 2.5f)
        ArcadeArt.drawOutlinedText(canvas, "PEARLS FOUND: ${logic.treasuresCollected}", 229f, 1015f, 25f, Color.WHITE, outlineWidth = 3f)
    }

    override fun release() {
        videoPlayer?.release()
        videoPlayer = null
    }

    private fun drawAmbientBubbles(canvas: Canvas) {
        for (i in 0 until 12) {
            val bx = (130f + i * 155f + sin(logic.elapsedMs / 650.0 + i).toFloat() * 24f) % GameSpace.WIDTH
            val cycle = ((logic.elapsedMs * 0.09f + i * 97f) % 1080f)
            val by = GameSpace.HEIGHT - cycle
            val r = 6f + (i % 3) * 4f
            strokePaint.color = 0x55BAE6FD
            strokePaint.strokeWidth = 2.5f
            canvas.drawCircle(bx, by, r, strokePaint)
        }
    }

    private fun drawReefItems(canvas: Canvas) {
        for (item in logic.items) {
            when (item.kind) {
                ReefItemKind.PEARL -> {
                    paint.color = 0x557DD3FC
                    canvas.drawCircle(item.x, item.y, item.radius * 1.15f, paint)
                    paint.color = 0xFFF0F9FF.toInt()
                    canvas.drawCircle(item.x, item.y, item.radius * 0.72f, paint)
                    paint.color = 0x8838BDF8.toInt()
                    canvas.drawCircle(item.x - 8f, item.y - 8f, item.radius * 0.25f, paint)
                }
                ReefItemKind.GOLDEN_CLAM -> {
                    ArcadeArt.drawStar(
                        canvas, item.x, item.y, item.radius, item.radius * 0.48f,
                        fillColor = 0xFFFACC15.toInt(), strokeColor = Color.WHITE, strokeWidth = 3.5f,
                        rotationDeg = (logic.elapsedMs / 25f + item.id * 20f),
                    )
                }
                ReefItemKind.JELLYFISH -> {
                    val pulse = 1f + 0.08f * sin(logic.elapsedMs / 180.0 + item.phase).toFloat()
                    val r = item.radius * pulse
                    paint.color = 0xB8E879F9.toInt()
                    rect.set(item.x - r, item.y - r, item.x + r, item.y + r * 0.6f)
                    canvas.drawArc(rect, 180f, 180f, true, paint)
                    strokePaint.color = 0xCCF5D0FE.toInt()
                    strokePaint.strokeWidth = 4f
                    for (tIdx in -2..2) {
                        val tx = item.x + tIdx * r * 0.34f
                        val wave = sin(logic.elapsedMs / 140.0 + tIdx).toFloat() * 10f
                        path.rewind()
                        path.moveTo(tx, item.y - r * 0.1f)
                        path.quadTo(tx + wave, item.y + r * 0.45f, tx - wave * 0.5f, item.y + r * 0.9f)
                        canvas.drawPath(path, strokePaint)
                    }
                }
            }
        }
    }

    private fun drawHandRings(canvas: Canvas) {
        for (slot in 0 until playerCount) {
            val pose = lastPoses[slot] ?: continue
            val col = Palette.player(slot)
            for (h in pose.handPoints()) {
                paint.color = ColorUtils.setAlphaComponent(col, 65)
                canvas.drawCircle(h.x, h.y, 44f, paint)
                strokePaint.color = ColorUtils.setAlphaComponent(col, 210)
                strokePaint.strokeWidth = 5f
                canvas.drawCircle(h.x, h.y, 44f, strokePaint)
            }
        }
    }

    private fun drawFallbackOcean(canvas: Canvas) {
        paint.shader = oceanFallback
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        paint.shader = null
    }

    companion object {
        const val VIDEO_ASSET = "pov_adventures/reef_dive.mp4"
        private const val CENTER_X = GameSpace.WIDTH / 2f
        private const val TRACKING_GRACE_MS = 1_500L
    }
}
