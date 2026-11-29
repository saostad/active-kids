package com.activekids.game.motion

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import com.activekids.audio.SoundFx
import com.activekids.game.ArcadeArt
import com.activekids.game.GameKind
import com.activekids.game.GameSpace
import com.activekids.game.ParticleStyle
import com.activekids.game.difficultyFor
import com.activekids.settings.AppSettings

internal class BalloonVolleyGame(
    settings: AppSettings,
    sound: SoundFx,
) : TimedMotionGame(settings.copy(maxPlayers = minOf(settings.maxPlayers, 2)), sound) {
    override val kind = GameKind.BALLOON_VOLLEY
    override val scoreSound: SoundFx.Sfx? = null
    override val showWavePill = false
    override val countdownCaption = "Keep balloons off the floor using hands, feet, or your head!"

    private val playerCount = minOf(settings.maxPlayers, 2).coerceAtLeast(1)
    private val logic = BalloonVolleyLogic(playerCount, settings.difficultyFor(GameKind.BALLOON_VOLLEY))

    private var hasStartedPlay = false
    private val lastPoses = arrayOfNulls<MotionPose>(2)
    private var missingMs = 0L

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val skyWash = LinearGradient(
        0f, 0f, 0f, GameSpace.HEIGHT,
        0x300284C7.toInt(), 0x4238BDF8.toInt(), Shader.TileMode.CLAMP,
    )

    override val mistakes get() = logic.collisions
    override val playerMistakes get() = (0 until playerCount).associateWith { logic.collisions }
    override val streak get() = logic.streak
    override val feverActive get() = logic.streak >= 5
    override val feverPillLabel get() = if (logic.streak >= 5) "KEEPY ×${logic.streak}" else null

    internal val activeBalloonsForSim: List<VolleyBalloon> get() = logic.balloons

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
        var anyScored = false
        for (i in 0 until playerCount) {
            if (gained[i] > 0) {
                scores[i] += gained[i]
                anyScored = true
            }
        }

        for (ev in logic.events) {
            when (ev.type) {
                VolleyEventType.BOUNCED -> {
                    cue(SoundFx.Sfx.BOING)
                    fx.burst(ev.x, ev.y, ParticleStyle.BUBBLE_DROP, 12, 0xFFBAE6FD.toInt(), 260f, 12f, 400L)
                    fx.popup("+${ev.points}", ev.x, ev.y - 45f, Color.WHITE, 40f, 650L)
                }
                VolleyEventType.COOP_RALLY -> {
                    cue(SoundFx.Sfx.PERFECT)
                    fx.burst(ev.x, ev.y, ParticleStyle.SPARKLE, 18, 0xFFFACC15.toInt(), 360f, 14f, 480L)
                    fx.popup("RALLY ×${ev.rally}! +${ev.points}", ev.x, ev.y - 55f, 0xFFFACC15.toInt(), 48f, 900L)
                }
                VolleyEventType.HOOP_BONUS -> {
                    cue(SoundFx.Sfx.STAR_AWARD)
                    fx.confettiShower(GameSpace.WIDTH, 18)
                    fx.popup("SKY HOOP! +${ev.points}", ev.x, ev.y - 50f, 0xFF4ADE80.toInt(), 52f, 950L)
                }
                VolleyEventType.FLOOR_POP -> {
                    cue(SoundFx.Sfx.POP)
                    fx.shake(14f, 220L)
                    fx.flash(0xFFEF4444.toInt(), 75, 190L)
                    fx.popup("POP! -1 ♥", ev.x, 900f, 0xFFFCA5A5.toInt(), 52f, 900L)
                }
                VolleyEventType.STREAK_MILESTONE -> {
                    cue(SoundFx.Sfx.FEVER)
                    fx.popup("KEEPY STREAK ×${ev.streak}!", CENTER_X, 220f, 0xFFFFD166.toInt(), 50f, 1_000L)
                }
                VolleyEventType.HEART_RECOVERED -> {
                    cue(SoundFx.Sfx.POWERUP)
                    fx.popup("HIGH FLYER! +1 ♥", 1560f, 175f, 0xFF4ADE80.toInt(), 44f, 1_200L)
                }
            }
        }
        return anyScored
    }

    override fun drawPlay(canvas: Canvas) {
        paint.shader = skyWash
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        paint.shader = null

        if (playerCount == 1) {
            strokePaint.color = 0x55FACC15
            strokePaint.strokeWidth = 14f
            canvas.drawCircle(logic.hoopX, logic.hoopY, logic.hoopRadius, strokePaint)
            strokePaint.color = 0xFFFACC15.toInt()
            strokePaint.strokeWidth = 6f
            canvas.drawCircle(logic.hoopX, logic.hoopY, logic.hoopRadius, strokePaint)
            ArcadeArt.drawOutlinedText(canvas, "HOOP +3", logic.hoopX, logic.hoopY - logic.hoopRadius - 14f, 22f, 0xFFFACC15.toInt(), outlineWidth = 3f)
        } else {
            strokePaint.color = 0xAAFFFFFF.toInt()
            strokePaint.strokeWidth = 8f
            canvas.drawLine(CENTER_X, 660f, CENTER_X, 1030f, strokePaint)
        }

        // Danger floor line
        strokePaint.color = 0xAAFB7185.toInt()
        strokePaint.strokeWidth = 6f
        canvas.drawLine(0f, 1030f, GameSpace.WIDTH, 1030f, strokePaint)

        for (b in logic.balloons) {
            if (b.isRainbow) {
                ArcadeArt.drawStar(canvas, b.x, b.y, b.radius * 0.92f, b.radius * 0.5f, 0xFFFACC15.toInt(), Color.WHITE, 4f)
            }
            paint.color = ColorUtils.setAlphaComponent(b.color, if (b.isRainbow) 130 else 225)
            canvas.drawCircle(b.x, b.y, b.radius, paint)
            paint.color = 0x77FFFFFF
            canvas.drawCircle(b.x - b.radius * 0.3f, b.y - b.radius * 0.3f, b.radius * 0.22f, paint)
            strokePaint.color = Color.WHITE
            strokePaint.strokeWidth = 3f
            canvas.drawLine(b.x, b.y + b.radius, b.x - 8f, b.y + b.radius + 36f, strokePaint)
        }

        ArcadeArt.drawGlassPill(canvas, 28f, 956f, 390f, 1052f, 24f, 0xCC0A1526.toInt(), 0xFFF472B6.toInt(), 2.5f)
        ArcadeArt.drawOutlinedText(canvas, "VOLLEYS: ${logic.volleysCount}", 209f, 1015f, 25f, Color.WHITE, outlineWidth = 3f)
    }

    private companion object {
        const val CENTER_X = GameSpace.WIDTH / 2f
        const val TRACKING_GRACE_MS = 1_500L
    }
}
