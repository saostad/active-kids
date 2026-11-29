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
import com.activekids.game.ParticleStyle
import com.activekids.game.difficultyFor
import com.activekids.settings.AppSettings
import kotlin.math.sin

internal class RiverKayakGame(
    settings: AppSettings,
    sound: SoundFx,
    context: Context? = null,
) : TimedMotionGame(settings.copy(maxPlayers = minOf(settings.maxPlayers, 2)), sound) {
    override val kind = GameKind.RIVER_KAYAK
    override val scoreSound: SoundFx.Sfx? = null
    override val showWavePill = false
    override val countdownCaption = "Paddle left & right arms to steer through rapids gates!"

    private val playerCount = minOf(settings.maxPlayers, 2).coerceAtLeast(1)
    private val logic = RiverKayakLogic(playerCount, settings.difficultyFor(GameKind.RIVER_KAYAK))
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
    private val forestFallback = LinearGradient(
        0f, 0f, 0f, 440f,
        0xFF065F46.toInt(), 0xFF34D399.toInt(), Shader.TileMode.CLAMP,
    )
    private val rapidsFallback = LinearGradient(
        0f, 420f, 0f, GameSpace.HEIGHT,
        0xFF0284C7.toInt(), 0xFF0F172A.toInt(), Shader.TileMode.CLAMP,
    )
    private val topScrim = LinearGradient(
        0f, 0f, 0f, 165f,
        0xAA071324.toInt(), Color.TRANSPARENT, Shader.TileMode.CLAMP,
    )

    override val mistakes get() = logic.collisions
    override val playerMistakes get() = (0 until playerCount).associateWith { logic.collisions }
    override val streak get() = logic.streak
    override val feverActive get() = logic.streak >= 4 || logic.surgeMs > 0L
    override val feverPillLabel get() = when {
        logic.surgeMs > 0L -> "CO-OP SURGE!"
        logic.streak >= 4 -> "RAPIDS ×${logic.streak}"
        else -> null
    }

    internal val nextFeatureForSim: KayakFeature? get() = logic.nextFeature()
    internal val boatXForSim: Float get() = logic.boatX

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
        for (i in 0 until playerCount) {
            if (merged.containsKey(i)) scores[i] += gained
        }

        videoPlayer?.setTargetTimeMs(logic.elapsedMs)

        for (ev in logic.events) {
            when (ev.type) {
                KayakEventType.STROKE_LEFT -> {
                    cue(SoundFx.Sfx.PADDLE)
                    fx.burst(280f, 890f, ParticleStyle.BUBBLE_DROP, 10, 0xFFE0F2FE.toInt(), 300f, 12f, 420L)
                }
                KayakEventType.STROKE_RIGHT -> {
                    cue(SoundFx.Sfx.PADDLE)
                    fx.burst(GameSpace.WIDTH - 280f, 890f, ParticleStyle.BUBBLE_DROP, 10, 0xFFE0F2FE.toInt(), 300f, 12f, 420L)
                }
                KayakEventType.SYNC_PADDLE -> {
                    cue(SoundFx.Sfx.POWERUP)
                    fx.confettiShower(GameSpace.WIDTH, 16)
                    fx.popup("SYNC PADDLE! +${ev.points}", CENTER_X, 240f, 0xFF38BDF8.toInt(), 54f, 950L)
                }
                KayakEventType.RING_CLEARED -> {
                    cue(SoundFx.Sfx.WATER_SPLASH)
                    fx.confettiShower(GameSpace.WIDTH, 14)
                    fx.popup("RAPIDS RING! +${ev.points}", CENTER_X, 300f, 0xFFFACC15.toInt(), 56f, 900L)
                }
                KayakEventType.GATE_CLEARED -> {
                    cue(SoundFx.Sfx.CLEAR)
                    fx.burst(CENTER_X, 500f, ParticleStyle.SPARKLE, 16, 0xFF4ADE80.toInt(), 300f, 12f, 460L)
                    fx.popup("GATE! +${ev.points}", CENTER_X, 305f, 0xFF4ADE80.toInt(), 50f, 820L)
                }
                KayakEventType.BOULDER_HIT -> {
                    cue(SoundFx.Sfx.HIT)
                    fx.shake(18f, 300L)
                    fx.flash(0xFFEF4444.toInt(), 85, 220L)
                    fx.popup("BOULDER HIT! -1 ♥", CENTER_X, 325f, 0xFFFCA5A5.toInt(), 56f, 1_050L)
                }
                KayakEventType.STREAK_MILESTONE -> {
                    cue(SoundFx.Sfx.FEVER)
                    fx.confettiShower(GameSpace.WIDTH, 22)
                    fx.popup("WHITEWATER ×${ev.streak}!", CENTER_X, 210f, 0xFFFFD166.toInt(), 50f, 1_050L)
                }
                KayakEventType.HEART_RECOVERED -> {
                    cue(SoundFx.Sfx.POWERUP)
                    fx.popup("STEADY CREW! +1 ♥", 1560f, 175f, 0xFF4ADE80.toInt(), 44f, 1_200L)
                }
            }
        }
        return gained > 0
    }

    override fun drawPlay(canvas: Canvas) {
        val waveBob = sin(logic.elapsedMs / 240.0).toFloat() * 8f
        val roll = -logic.boatRoll * 4.5f
        val zoom = if (logic.surgeMs > 0L) 1.04f else 1f
        val drawn = videoPlayer?.drawFrame(
            canvas, videoDest, bitmapPaint, tiltDegrees = roll, zoom = zoom, offsetY = waveBob,
        ) == true
        if (!drawn) {
            drawFallbackRiver(canvas, roll)
        }

        if (logic.rockFlashMs > 0L) {
            val alpha = ((logic.rockFlashMs / 450f) * 85f).toInt().coerceIn(0, 85)
            paint.color = Color.argb(alpha, 239, 68, 68)
            canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        }

        paint.shader = topScrim
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, 165f, paint)
        paint.shader = null

        drawRiverFeatures(canvas)
        drawPaddlesAndBowHud(canvas, waveBob)
    }

    override fun release() {
        videoPlayer?.release()
        videoPlayer = null
    }

    private fun drawRiverFeatures(canvas: Canvas) {
        for (item in logic.features.sortedBy { it.progress }) {
            val p = item.progress.coerceIn(0f, 1f)
            val depth = 0.20f + 0.80f * (p * p)
            val sx = CENTER_X + (item.x - logic.boatX * 0.42f) * 650f * depth
            val sy = 440f + depth * 450f

            when (item.kind) {
                KayakFeatureKind.SLALOM_GATE -> {
                    val halfW = 50f + 135f * depth
                    val poleH = 44f + 130f * depth
                    strokePaint.color = 0xFF22C55E.toInt()
                    strokePaint.strokeWidth = 6f + 8f * depth
                    canvas.drawLine(sx - halfW, sy - poleH, sx - halfW, sy, strokePaint)
                    canvas.drawLine(sx + halfW, sy - poleH, sx + halfW, sy, strokePaint)
                    strokePaint.color = Color.WHITE
                    strokePaint.strokeWidth = 4f + 4f * depth
                    canvas.drawLine(sx - halfW - 12f, sy - poleH, sx + halfW + 12f, sy - poleH, strokePaint)
                }
                KayakFeatureKind.RAPIDS_RING -> {
                    val r = 24f + 96f * depth
                    strokePaint.color = 0xFFFACC15.toInt()
                    strokePaint.strokeWidth = 6f + 10f * depth
                    canvas.drawCircle(sx, sy - r * 0.6f, r, strokePaint)
                }
                KayakFeatureKind.RIVER_BOULDER -> {
                    val r = 24f + 78f * depth
                    paint.color = 0xFF475569.toInt()
                    canvas.drawCircle(sx, sy - r * 0.35f, r, paint)
                    strokePaint.color = 0xCCFFFFFF.toInt()
                    strokePaint.strokeWidth = 4f + 5f * depth
                    canvas.drawArc(sx - r * 1.15f, sy - r * 0.2f, sx + r * 1.15f, sy + r * 0.35f, 10f, 160f, false, strokePaint)
                }
            }
        }
    }

    private fun drawPaddlesAndBowHud(canvas: Canvas, waveBob: Float) {
        val bowX = CENTER_X + logic.boatX * 420f
        val bowY = GameSpace.HEIGHT - 26f + waveBob * 0.6f

        // Dipping left & right paddle shafts/blades when arms stroke
        for (side in -1..1 step 2) {
            val anim = if (side < 0) logic.leftPaddleAnim else logic.rightPaddleAnim
            val anchorX = bowX + side * 260f
            val tipX = bowX + side * (360f - anim * 75f)
            val tipY = GameSpace.HEIGHT - 30f + anim * 48f
            strokePaint.color = 0xFFFACC15.toInt()
            strokePaint.strokeWidth = 10f
            canvas.drawLine(anchorX, bowY - 190f - anim * 45f, tipX, tipY, strokePaint)
            paint.color = ColorUtils.setAlphaComponent(0xFF06B6D4.toInt(), (180 + anim * 75).toInt())
            rect.set(tipX - 24f, tipY - 38f, tipX + 24f, tipY + 26f)
            canvas.drawRoundRect(rect, 12f, 12f, paint)
        }

        // Boat bow reticle
        paint.color = ColorUtils.setAlphaComponent(0xFF22D3EE.toInt(), 210)
        path.rewind()
        path.moveTo(bowX - 74f, GameSpace.HEIGHT + 10f)
        path.quadTo(bowX, bowY - 88f, bowX + 74f, GameSpace.HEIGHT + 10f)
        path.close()
        canvas.drawPath(path, paint)

        ArcadeArt.drawGlassPill(canvas, 28f, 956f, 430f, 1052f, 24f, 0xCC0A1526.toInt(), 0xFF22D3EE.toInt(), 2.5f)
        val label = if (playerCount > 1) "CREW GATES: ${logic.gatesCleared}" else "GATES CLEARED: ${logic.gatesCleared}"
        ArcadeArt.drawOutlinedText(canvas, label, 229f, 1015f, 25f, Color.WHITE, outlineWidth = 3f)
    }

    private fun drawFallbackRiver(canvas: Canvas, roll: Float) {
        canvas.save()
        canvas.rotate(roll, CENTER_X, 500f)
        paint.shader = forestFallback
        canvas.drawRect(-200f, -200f, GameSpace.WIDTH + 200f, 440f, paint)
        paint.shader = rapidsFallback
        canvas.drawRect(-200f, 420f, GameSpace.WIDTH + 200f, GameSpace.HEIGHT + 200f, paint)
        paint.shader = null
        canvas.restore()
    }

    companion object {
        const val VIDEO_ASSET = "pov_adventures/river_kayak.mp4"
        private const val CENTER_X = GameSpace.WIDTH / 2f
        private const val TRACKING_GRACE_MS = 1_500L
    }
}
