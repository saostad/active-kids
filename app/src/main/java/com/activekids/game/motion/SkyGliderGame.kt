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
import kotlin.math.PI
import kotlin.math.sin

internal class SkyGliderGame(
    settings: AppSettings,
    sound: SoundFx,
    context: Context? = null,
) : TimedMotionGame(settings.copy(maxPlayers = 1), sound) {
    override val kind = GameKind.SKY_GLIDER
    override val scoreSound: SoundFx.Sfx? = null
    override val showPlayerScorePills = false
    override val showWavePill = false
    override val countdownCaption = "Spread arms like wings • Tilt to bank • Raise arms to climb!"

    private val logic = SkyGliderLogic(settings.difficultyFor(GameKind.SKY_GLIDER))
    private var videoPlayer: PovVideoPlayer? = context?.let {
        PovVideoPlayer(it, VIDEO_ASSET, loop = true)
    }

    private var hasStartedPlay = false
    private var lastPose: MotionPose? = null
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
    private val skyFallback = LinearGradient(
        0f, 0f, 0f, 640f,
        0xFF0EA5E9.toInt(), 0xFFBAE6FD.toInt(), Shader.TileMode.CLAMP,
    )
    private val seaFallback = LinearGradient(
        0f, 520f, 0f, GameSpace.HEIGHT,
        0xFF0D9488.toInt(), 0xFF0F172A.toInt(), Shader.TileMode.CLAMP,
    )
    private val topScrim = LinearGradient(
        0f, 0f, 0f, 150f,
        0xAA071324.toInt(), Color.TRANSPARENT, Shader.TileMode.CLAMP,
    )

    override val mistakes get() = logic.collisions
    override val playerMistakes get() = mapOf(0 to logic.collisions)
    override val streak get() = logic.streak
    override val feverActive get() = logic.streak >= 4
    override val feverPillLabel get() = if (logic.streak >= 4) "TAILWIND ×${logic.streak}" else null

    internal val nextRingForSim: SkyFeature? get() = logic.nextRing()
    internal val gliderXForSim: Float get() = logic.gliderX
    internal val gliderYForSim: Float get() = logic.gliderY

    override fun readyToPlay(poses: Map<Int, MotionPose>, dtMs: Long): Boolean {
        val pose = poses[0] ?: poses.values.firstOrNull()
        if (!hasStartedPlay) {
            if (pose == null) return false
            lastPose = pose
            missingMs = 0L
            logic.calibrate(pose)
            return true
        }
        return if (pose != null) {
            lastPose = pose
            missingMs = 0L
            true
        } else {
            missingMs += dtMs
            missingMs < TRACKING_GRACE_MS
        }
    }

    override fun updatePlay(dtMs: Long, poses: Map<Int, MotionPose>): Boolean {
        hasStartedPlay = true
        val pose = poses[0] ?: poses.values.firstOrNull() ?: lastPose ?: return false
        val gained = logic.advance(dtMs, pose)
        scores[0] += gained

        videoPlayer?.setTargetTimeMs(logic.elapsedMs)

        if (logic.didFlapThisStep) {
            cue(SoundFx.Sfx.WHOOSH)
            fx.burst(CENTER_X, 620f, ParticleStyle.SPARKLE, 12, 0xFFBAE6FD.toInt(), 360f, 12f, 400L)
        }

        for (ev in logic.events) {
            when (ev.type) {
                SkyGliderEventType.RING_BULLSEYE -> {
                    cue(SoundFx.Sfx.PERFECT)
                    fx.confettiShower(GameSpace.WIDTH, 16)
                    fx.popup("BULLSEYE! +${ev.points}", CENTER_X, 285f, 0xFFFACC15.toInt(), 60f, 950L)
                }
                SkyGliderEventType.RING_CLEAR -> {
                    cue(SoundFx.Sfx.COLLECT)
                    fx.burst(CENTER_X, 460f, ParticleStyle.SPARKLE, 18, 0xFF38BDF8.toInt(), 360f, 15f, 500L)
                    fx.popup("SOARING! +${ev.points}", CENTER_X, 295f, 0xFF7DD3FC.toInt(), 54f, 850L)
                }
                SkyGliderEventType.STORM_HIT -> {
                    cue(SoundFx.Sfx.HIT)
                    fx.shake(16f, 280L)
                    fx.flash(0xFFEF4444.toInt(), 85, 220L)
                    fx.popup("STORM! -1 ♥", CENTER_X, 320f, 0xFFFCA5A5.toInt(), 56f, 1_050L)
                }
                SkyGliderEventType.STREAK_MILESTONE -> {
                    cue(SoundFx.Sfx.FEVER)
                    fx.confettiShower(GameSpace.WIDTH, 24)
                    fx.popup("SKY STREAK ×${ev.streak}!", CENTER_X, 220f, 0xFFFFD166.toInt(), 52f, 1_100L)
                }
                SkyGliderEventType.HEART_RECOVERED -> {
                    cue(SoundFx.Sfx.POWERUP)
                    fx.popup("CLEAR SKIES! +1 ♥", 1560f, 175f, 0xFF4ADE80.toInt(), 44f, 1_200L)
                }
            }
        }
        return gained > 0
    }

    override fun drawPlay(canvas: Canvas) {
        val bankDeg = -logic.bankInput * 6.5f
        val zoom = if (logic.flapBoostMs > 0L) 1.045f else 1f
        val offsetY = -logic.gliderY * 26f
        val drawn = videoPlayer?.drawFrame(
            canvas, videoDest, bitmapPaint, tiltDegrees = bankDeg, zoom = zoom, offsetY = offsetY,
        ) == true
        if (!drawn) {
            drawFallbackFlight(canvas, bankDeg)
        }

        if (logic.stormFlashMs > 0L) {
            val alpha = ((logic.stormFlashMs / 450f) * 85f).toInt().coerceIn(0, 85)
            paint.color = Color.argb(alpha, 239, 68, 68)
            canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        }

        paint.shader = topScrim
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, 150f, paint)
        paint.shader = null

        drawSkyObjects(canvas)
        drawGliderHud(canvas)
    }

    override fun release() {
        videoPlayer?.release()
        videoPlayer = null
    }

    private fun drawSkyObjects(canvas: Canvas) {
        val ordered = logic.features.sortedBy { it.progress }
        for (obj in ordered) {
            val p = obj.progress.coerceIn(0f, 1f)
            val depth = 0.20f + 0.80f * (p * p)
            val relX = (obj.x - logic.gliderX * 0.45f)
            val relY = (obj.y - logic.gliderY * 0.40f)
            val sx = CENTER_X + relX * 680f * depth
            val sy = HORIZON_Y + relY * 360f * depth + (p * 55f)
            val r = 24f + 130f * depth

            if (obj.isStorm) {
                val alpha = (105 + (p * 125).toInt()).coerceIn(90, 230)
                paint.color = Color.argb(alpha, 51, 65, 85)
                canvas.drawCircle(sx, sy, r * 0.72f, paint)
                canvas.drawCircle(sx - r * 0.45f, sy + r * 0.14f, r * 0.52f, paint)
                canvas.drawCircle(sx + r * 0.45f, sy + r * 0.14f, r * 0.52f, paint)
                strokePaint.color = ColorUtils.setAlphaComponent(0xFFFACC15.toInt(), alpha)
                strokePaint.strokeWidth = (3f + 4f * depth)
                path.rewind()
                path.moveTo(sx + r * 0.08f, sy - r * 0.1f)
                path.lineTo(sx - r * 0.14f, sy + r * 0.3f)
                path.lineTo(sx + r * 0.06f, sy + r * 0.3f)
                path.lineTo(sx - r * 0.1f, sy + r * 0.75f)
                canvas.drawPath(path, strokePaint)
            } else {
                val isTarget = obj.id == logic.nextRing()?.id
                val ringColor = if (isTarget) 0xFFFACC15.toInt() else 0xFF38BDF8.toInt()
                val alpha = (120 + (p * 135).toInt()).coerceIn(110, 255)
                strokePaint.color = ColorUtils.setAlphaComponent(ringColor, alpha / 3)
                strokePaint.strokeWidth = 10f + 16f * depth
                canvas.drawCircle(sx, sy, r, strokePaint)
                strokePaint.color = ColorUtils.setAlphaComponent(ringColor, alpha)
                strokePaint.strokeWidth = 5f + 9f * depth
                canvas.drawCircle(sx, sy, r, strokePaint)
                if (isTarget && p > 0.58f) {
                    strokePaint.color = ColorUtils.setAlphaComponent(Color.WHITE, 195)
                    strokePaint.strokeWidth = 4f
                    canvas.drawCircle(sx, sy, r * 0.74f, strokePaint)
                }
            }
        }
    }

    private fun drawGliderHud(canvas: Canvas) {
        val gx = CENTER_X + logic.gliderX * 430f
        val gy = HORIZON_Y + logic.gliderY * 220f
        val tilt = logic.bankInput * 28f

        // Glider wing reticle at player's steered air position
        canvas.save()
        canvas.translate(gx, gy)
        canvas.rotate(tilt)
        strokePaint.color = ColorUtils.setAlphaComponent(0xFF0EA5E9.toInt(), 90)
        strokePaint.strokeWidth = 18f
        canvas.drawLine(-105f, 8f, 0f, -14f, strokePaint)
        canvas.drawLine(0f, -14f, 105f, 8f, strokePaint)
        strokePaint.color = if (logic.flapBoostMs > 0L) 0xFFFACC15.toInt() else Color.WHITE
        strokePaint.strokeWidth = 7f
        canvas.drawLine(-105f, 8f, 0f, -14f, strokePaint)
        canvas.drawLine(0f, -14f, 105f, 8f, strokePaint)
        paint.color = 0xFF38BDF8.toInt()
        canvas.drawCircle(0f, -8f, 12f, paint)
        canvas.restore()

        ArcadeArt.drawGlassPill(canvas, 28f, 956f, 470f, 1052f, 24f, 0xCC0A1526.toInt(), 0xFF38BDF8.toInt(), 2.5f)
        val status = when {
            logic.flapBoostMs > 0L -> "SPEED FLAP BOOST!"
            !logic.wingsSpread -> "SPREAD ARMS LIKE WINGS!"
            else -> "RINGS CLEARED: ${logic.ringsCleared}"
        }
        ArcadeArt.drawOutlinedText(canvas, status, 249f, 1015f, 25f, Color.WHITE, outlineWidth = 3f)
    }

    private fun drawFallbackFlight(canvas: Canvas, bankDeg: Float) {
        canvas.save()
        canvas.rotate(bankDeg, CENTER_X, HORIZON_Y)
        paint.shader = skyFallback
        canvas.drawRect(-200f, -200f, GameSpace.WIDTH + 200f, 580f, paint)
        paint.shader = seaFallback
        canvas.drawRect(-200f, 520f, GameSpace.WIDTH + 200f, GameSpace.HEIGHT + 200f, paint)
        paint.shader = null
        val wave = sin(logic.elapsedMs / 350.0).toFloat() * 14f
        paint.color = 0xFF1E3A5F.toInt()
        path.rewind()
        path.moveTo(-100f, 560f + wave)
        path.lineTo(420f, 420f + wave)
        path.lineTo(960f, 540f + wave)
        path.lineTo(1520f, 440f + wave)
        path.lineTo(GameSpace.WIDTH + 100f, 560f + wave)
        path.lineTo(GameSpace.WIDTH + 100f, 650f)
        path.lineTo(-100f, 650f)
        path.close()
        canvas.drawPath(path, paint)
        canvas.restore()
    }

    companion object {
        const val VIDEO_ASSET = "pov_adventures/sky_glider.mp4"
        private const val CENTER_X = GameSpace.WIDTH / 2f
        private const val HORIZON_Y = 470f
        private const val TRACKING_GRACE_MS = 1_500L
    }
}
