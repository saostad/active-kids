package com.activekids.game.motion

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import com.activekids.audio.SoundFx
import com.activekids.game.ArcadeArt
import com.activekids.game.GameKind
import com.activekids.game.GameSpace
import com.activekids.game.ParticleStyle
import com.activekids.game.difficultyFor
import com.activekids.settings.AppSettings

internal class CoasterRushGame(
    settings: AppSettings,
    sound: SoundFx,
    context: Context? = null,
) : TimedMotionGame(settings.copy(maxPlayers = minOf(settings.maxPlayers, 2)), sound) {
    override val kind = GameKind.COASTER_RUSH
    override val scoreSound: SoundFx.Sfx? = null
    override val showWavePill = false
    override val countdownCaption = "Hands up on drops • Lean into turns • Duck low!"

    private val playerCount = minOf(settings.maxPlayers, 2).coerceAtLeast(1)
    private val logic = CoasterRushLogic(playerCount, settings.difficultyFor(GameKind.COASTER_RUSH))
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
    private val skyFallback = LinearGradient(
        0f, 0f, 0f, 500f,
        0xFF38BDF8.toInt(), 0xFFBAE6FD.toInt(), Shader.TileMode.CLAMP,
    )
    private val trackFallback = LinearGradient(
        0f, 480f, 0f, GameSpace.HEIGHT,
        0xFFEA580C.toInt(), 0xFF431407.toInt(), Shader.TileMode.CLAMP,
    )
    private val topScrim = LinearGradient(
        0f, 0f, 0f, 165f,
        0xAA071324.toInt(), Color.TRANSPARENT, Shader.TileMode.CLAMP,
    )

    override val mistakes get() = logic.collisions
    override val playerMistakes get() = (0 until playerCount).associateWith { logic.collisions }
    override val streak get() = logic.streak
    override val feverActive get() = logic.streak >= 3
    override val feverPillLabel get() = if (logic.streak >= 3) "THRILL ×${logic.streak}" else null

    internal val activeCueForSim: CoasterCueState? get() = logic.activeCue(LEAD_MS)

    override fun readyToPlay(poses: Map<Int, MotionPose>, dtMs: Long): Boolean {
        if (!hasStartedPlay) {
            if (poses.isEmpty()) return false
            for (i in 0 until playerCount) poses[i]?.let {
                lastPoses[i] = it
                logic.calibrate(i, it)
            }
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
                CoasterEventType.CLEARED -> {
                    cue(SoundFx.Sfx.PERFECT)
                    val col = ev.action?.color ?: 0xFFFACC15.toInt()
                    fx.burst(CENTER_X, 420f, ParticleStyle.SPARKLE, 18, col, 360f, 15f, 480L)
                    fx.popup("${ev.action?.headline ?: "AWESOME!"} +${ev.points}", CENTER_X, 285f, col, 56f, 920L)
                }
                CoasterEventType.DOUBLE_THRILL -> {
                    cue(SoundFx.Sfx.FEVER)
                    fx.confettiShower(GameSpace.WIDTH, 24)
                    fx.popup("DOUBLE THRILL! +${ev.points}", CENTER_X, 220f, 0xFFFFD166.toInt(), 58f, 1_050L)
                }
                CoasterEventType.MISSED -> {
                    cue(SoundFx.Sfx.HIT)
                    fx.shake(16f, 280L)
                    fx.flash(0xFFEF4444.toInt(), 80, 220L)
                    fx.popup("MISSED! -1 ♥", CENTER_X, 320f, 0xFFFCA5A5.toInt(), 56f, 1_000L)
                }
                CoasterEventType.STREAK_MILESTONE -> {
                    cue(SoundFx.Sfx.FEVER)
                    fx.confettiShower(GameSpace.WIDTH, 22)
                    fx.popup("COASTER ×${ev.streak}!", CENTER_X, 170f, 0xFFFACC15.toInt(), 48f, 1_000L)
                }
                CoasterEventType.HEART_RECOVERED -> {
                    cue(SoundFx.Sfx.POWERUP)
                    fx.popup("ADRENALINE! +1 ♥", 1560f, 175f, 0xFF4ADE80.toInt(), 44f, 1_200L)
                }
            }
        }
        return anyScore
    }

    override fun drawPlay(canvas: Canvas) {
        val zoom = 1f + logic.thrillZoom
        val drawn = videoPlayer?.drawFrame(
            canvas, videoDest, bitmapPaint, tiltDegrees = logic.cameraTilt, zoom = zoom,
        ) == true
        if (!drawn) {
            drawFallbackTrack(canvas)
        }

        paint.shader = topScrim
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, 165f, paint)
        paint.shader = null

        drawCueBanner(canvas)

        ArcadeArt.drawGlassPill(canvas, 28f, 956f, 420f, 1052f, 24f, 0xCC0A1526.toInt(), 0xFFFB923C.toInt(), 2.5f)
        ArcadeArt.drawOutlinedText(canvas, "MOVES HIT: ${logic.cuesCleared}", 224f, 1015f, 25f, Color.WHITE, outlineWidth = 3f)
    }

    override fun release() {
        videoPlayer?.release()
        videoPlayer = null
    }

    private fun drawCueBanner(canvas: Canvas) {
        val cueState = logic.activeCue(LEAD_MS) ?: return
        val action = cueState.cue.action
        val cy = 415f
        val ringR = 112f
        val frac = (1f - (cueState.msUntilTarget.toFloat() / LEAD_MS)).coerceIn(0f, 1f)

        ArcadeArt.drawGlassPill(
            canvas, CENTER_X - 310f, cy - 165f, CENTER_X + 310f, cy + 160f,
            34f, 0xCC0A1526.toInt(), action.color, if (cueState.inActionWindow) 5f else 2.5f,
        )
        ArcadeArt.drawArcRing(canvas, CENTER_X, cy - 22f, ringR, 14f, frac, 0x33FFFFFF, action.color)
        ArcadeArt.drawOutlinedText(canvas, action.icon, CENTER_X, cy + 10f, 88f, Color.WHITE, outlineWidth = 5f)
        val text = if (cueState.inActionWindow) "${action.headline} NOW!" else action.headline
        ArcadeArt.drawOutlinedText(canvas, text, CENTER_X, cy + 128f, 40f, action.color, outlineWidth = 5f)
    }

    private fun drawFallbackTrack(canvas: Canvas) {
        canvas.save()
        canvas.rotate(logic.cameraTilt, CENTER_X, 540f)
        paint.shader = skyFallback
        canvas.drawRect(-200f, -200f, GameSpace.WIDTH + 200f, 520f, paint)
        paint.shader = trackFallback
        canvas.drawRect(-200f, 480f, GameSpace.WIDTH + 200f, GameSpace.HEIGHT + 200f, paint)
        paint.shader = null
        strokePaint.color = 0xFFFFEDD5.toInt()
        strokePaint.strokeWidth = 12f
        path.rewind()
        path.moveTo(CENTER_X - 320f, GameSpace.HEIGHT)
        path.lineTo(CENTER_X - 40f, 480f)
        path.moveTo(CENTER_X + 320f, GameSpace.HEIGHT)
        path.lineTo(CENTER_X + 40f, 480f)
        canvas.drawPath(path, strokePaint)
        canvas.restore()
    }

    companion object {
        const val VIDEO_ASSET = "pov_adventures/coaster_rush.mp4"
        private const val CENTER_X = GameSpace.WIDTH / 2f
        private const val TRACKING_GRACE_MS = 1_500L
        private const val LEAD_MS = 2_400L
    }
}
