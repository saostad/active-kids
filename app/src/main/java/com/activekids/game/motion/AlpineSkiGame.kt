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

internal class AlpineSkiGame(
    settings: AppSettings,
    sound: SoundFx,
    context: Context? = null,
) : TimedMotionGame(settings.copy(maxPlayers = 1), sound) {
    override val kind = GameKind.ALPINE_SKI
    override val scoreSound: SoundFx.Sfx? = null
    override val showPlayerScorePills = false
    override val showWavePill = false
    override val countdownCaption = "Lean to carve gates • Crouch to speed tuck • Jump off snow ramps!"

    private val logic = AlpineSkiLogic(
        jumpFraction = settings.runnerJumpPercent / 100f,
        jumpMs = (settings.runnerJumpSeconds * 1000f).toLong().coerceAtLeast(350L),
        difficulty = settings.difficultyFor(GameKind.ALPINE_SKI),
    )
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
        0f, 0f, 0f, 440f,
        0xFF0284C7.toInt(), 0xFFBAE6FD.toInt(), Shader.TileMode.CLAMP,
    )
    private val snowFallback = LinearGradient(
        0f, 420f, 0f, GameSpace.HEIGHT,
        0xFFF8FAFC.toInt(), 0xFFCBD5E1.toInt(), Shader.TileMode.CLAMP,
    )
    private val topScrim = LinearGradient(
        0f, 0f, 0f, 150f,
        0xAA071324.toInt(), Color.TRANSPARENT, Shader.TileMode.CLAMP,
    )

    override val mistakes get() = logic.collisions
    override val playerMistakes get() = mapOf(0 to logic.collisions)
    override val streak get() = logic.streak
    override val feverActive get() = logic.streak >= 4
    override val feverPillLabel get() = if (logic.streak >= 4) "POWDER ×${logic.streak}" else null

    internal val nextFeatureForSim: SkiFeature? get() = logic.nextFeature()
    internal val skierXForSim: Float get() = logic.skierX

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

        if (logic.didJumpThisStep) {
            cue(SoundFx.Sfx.WHOOSH)
            fx.burst(CENTER_X, 920f, ParticleStyle.SPARKLE, 14, Color.WHITE, 320f, 12f, 420L)
        }

        for (ev in logic.events) {
            when (ev.type) {
                SkiEventType.GATE_TIGHT, SkiEventType.TUCK_BOOST, SkiEventType.BIG_AIR -> {
                    cue(SoundFx.Sfx.PERFECT)
                    fx.confettiShower(GameSpace.WIDTH, 16)
                    val headline = when (ev.type) {
                        SkiEventType.TUCK_BOOST -> "TURBO TUCK! +${ev.points}"
                        SkiEventType.BIG_AIR -> "BIG AIR! +${ev.points}"
                        else -> "TIGHT CARVE! +${ev.points}"
                    }
                    fx.popup(headline, CENTER_X, 290f, 0xFFFACC15.toInt(), 58f, 950L)
                }
                SkiEventType.GATE_CLEARED -> {
                    cue(SoundFx.Sfx.CLEAR)
                    fx.burst(CENTER_X + logic.skierX * 360f, 820f, ParticleStyle.SPARKLE, 16, 0xFFE0F2FE.toInt(), 300f, 12f, 460L)
                    fx.popup("CARVE! +${ev.points}", CENTER_X, 300f, 0xFF4ADE80.toInt(), 52f, 820L)
                }
                SkiEventType.HAZARD_HIT -> {
                    cue(SoundFx.Sfx.HIT)
                    fx.shake(18f, 300L)
                    fx.flash(0xFFEF4444.toInt(), 90, 220L)
                    fx.popup("WIPEOUT! -1 ♥", CENTER_X, 320f, 0xFFFCA5A5.toInt(), 58f, 1_050L)
                }
                SkiEventType.STREAK_MILESTONE -> {
                    cue(SoundFx.Sfx.FEVER)
                    fx.confettiShower(GameSpace.WIDTH, 24)
                    fx.popup("SLALOM STREAK ×${ev.streak}!", CENTER_X, 220f, 0xFFFFD166.toInt(), 52f, 1_100L)
                }
                SkiEventType.HEART_RECOVERED -> {
                    cue(SoundFx.Sfx.POWERUP)
                    fx.popup("HOT COCOA! +1 ♥", 1560f, 175f, 0xFF4ADE80.toInt(), 44f, 1_200L)
                }
            }
        }
        return gained > 0
    }

    override fun drawPlay(canvas: Canvas) {
        val jumpArc = if (logic.airborne) sin(logic.jumpProgress * PI).toFloat().coerceIn(0f, 1f) else 0f
        val tilt = -logic.skierX * 5.2f
        val zoom = (if (logic.tucking) 1.04f else 1f) + jumpArc * 0.045f
        val drawn = videoPlayer?.drawFrame(canvas, videoDest, bitmapPaint, tiltDegrees = tilt, zoom = zoom) == true
        if (!drawn) {
            drawFallbackSlope(canvas, tilt)
        }

        if (logic.stumbleMs > 0L) {
            val alpha = ((logic.stumbleMs / 450f) * 90f).toInt().coerceIn(0, 90)
            paint.color = Color.argb(alpha, 239, 68, 68)
            canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        }

        paint.shader = topScrim
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, 150f, paint)
        paint.shader = null

        drawSkiFeatures(canvas)
        drawSkiTipsAndHud(canvas, jumpArc)
    }

    override fun release() {
        videoPlayer?.release()
        videoPlayer = null
    }

    private fun drawSkiFeatures(canvas: Canvas) {
        for (item in logic.features.sortedBy { it.progress }) {
            val p = item.progress.coerceIn(0f, 1f)
            val depth = 0.18f + 0.82f * (p * p)
            val sx = CENTER_X + (item.x - logic.skierX * 0.35f) * 650f * depth
            val sy = 430f + depth * 450f

            when (item.kind) {
                SkiFeatureKind.SLALOM_GATE -> {
                    val gateHalfW = 48f + 135f * depth
                    val poleH = 44f + 125f * depth
                    val gateColor = if (item.id % 2 == 0) 0xFFEF4444.toInt() else 0xFF3B82F6.toInt()
                    strokePaint.color = gateColor
                    strokePaint.strokeWidth = 6f + 8f * depth
                    canvas.drawLine(sx - gateHalfW, sy, sx - gateHalfW, sy - poleH, strokePaint)
                    canvas.drawLine(sx + gateHalfW, sy, sx + gateHalfW, sy - poleH, strokePaint)
                    paint.color = ColorUtils.setAlphaComponent(gateColor, 185)
                    rect.set(sx - gateHalfW, sy - poleH, sx + gateHalfW, sy - poleH + 18f + 22f * depth)
                    canvas.drawRoundRect(rect, 8f, 8f, paint)
                }
                SkiFeatureKind.TUCK_ZONE -> {
                    val archW = 140f + 260f * depth
                    strokePaint.color = 0xFF38BDF8.toInt()
                    strokePaint.strokeWidth = 5f + 7f * depth
                    canvas.drawArc(sx - archW * 0.5f, sy - 110f * depth, sx + archW * 0.5f, sy + 20f, 180f, 180f, false, strokePaint)
                    if (p > 0.45f) {
                        ArcadeArt.drawOutlinedText(canvas, "⬇ SPEED TUCK!", CENTER_X, 340f, 44f, 0xFF7DD3FC.toInt(), outlineWidth = 5f)
                    }
                }
                SkiFeatureKind.SNOW_RAMP -> {
                    val w = 120f + 240f * depth
                    val h = 24f + 56f * depth
                    paint.color = 0xFFE0F2FE.toInt()
                    rect.set(sx - w * 0.5f, sy - h, sx + w * 0.5f, sy)
                    canvas.drawRoundRect(rect, 12f, 12f, paint)
                    paint.color = 0xFFFACC15.toInt()
                    rect.set(sx - w * 0.45f, sy - h, sx + w * 0.45f, sy - h + 10f)
                    canvas.drawRoundRect(rect, 5f, 5f, paint)
                    if (p > 0.45f) {
                        ArcadeArt.drawOutlinedText(canvas, "⬆ JUMP RAMP!", CENTER_X, 340f, 46f, 0xFFFACC15.toInt(), outlineWidth = 5f)
                    }
                }
                SkiFeatureKind.ICE_HAZARD -> {
                    val r = 24f + 70f * depth
                    paint.color = 0xFF475569.toInt()
                    canvas.drawCircle(sx, sy - r * 0.4f, r, paint)
                    paint.color = Color.WHITE
                    canvas.drawCircle(sx - r * 0.2f, sy - r * 0.72f, r * 0.45f, paint)
                }
            }
        }
    }

    private fun drawSkiTipsAndHud(canvas: Canvas, jumpArc: Float) {
        val sx = CENTER_X + logic.skierX * 390f
        val sy = GameSpace.HEIGHT - 22f - jumpArc * 80f
        val carveTilt = logic.skierX * 18f

        // Two bright alpine ski tips at bottom center steering in sync with carve
        for (side in -1..1 step 2) {
            val px = sx + side * 68f
            canvas.save()
            canvas.translate(px, sy)
            canvas.rotate(carveTilt)
            paint.color = if (logic.tucking) 0xFFFACC15.toInt() else 0xFFEF4444.toInt()
            rect.set(-18f, -155f, 18f, 30f)
            canvas.drawRoundRect(rect, 18f, 18f, paint)
            paint.color = Color.WHITE
            rect.set(-10f, -135f, 10f, -105f)
            canvas.drawRoundRect(rect, 6f, 6f, paint)
            canvas.restore()
        }

        val status = when {
            logic.airborne -> "BIG AIR!"
            logic.tucking -> "TUCK BOOST ACTIVE!"
            else -> "GATES CARVED: ${logic.gatesCleared}"
        }
        ArcadeArt.drawGlassPill(canvas, 28f, 956f, 430f, 1052f, 24f, 0xCC0A1526.toInt(), 0xFF60A5FA.toInt(), 2.5f)
        ArcadeArt.drawOutlinedText(canvas, status, 229f, 1015f, 25f, Color.WHITE, outlineWidth = 3f)
    }

    private fun drawFallbackSlope(canvas: Canvas, tilt: Float) {
        canvas.save()
        canvas.rotate(tilt, CENTER_X, 500f)
        paint.shader = skyFallback
        canvas.drawRect(-200f, -200f, GameSpace.WIDTH + 200f, 440f, paint)
        paint.shader = snowFallback
        canvas.drawRect(-200f, 420f, GameSpace.WIDTH + 200f, GameSpace.HEIGHT + 200f, paint)
        paint.shader = null
        canvas.restore()
    }

    companion object {
        const val VIDEO_ASSET = "pov_adventures/alpine_ski.mp4"
        private const val CENTER_X = GameSpace.WIDTH / 2f
        private const val TRACKING_GRACE_MS = 1_500L
    }
}
