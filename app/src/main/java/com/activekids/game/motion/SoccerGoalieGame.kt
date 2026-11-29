package com.activekids.game.motion

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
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

internal class SoccerGoalieGame(
    settings: AppSettings,
    sound: SoundFx,
) : TimedMotionGame(settings.copy(maxPlayers = minOf(settings.maxPlayers, 2)), sound) {
    override val kind = GameKind.SOCCER_GOALIE
    override val scoreSound: SoundFx.Sfx? = null
    override val showWavePill = false
    override val countdownCaption = "Reach, dive, or kick to block shots before they hit the net!"

    private val playerCount = minOf(settings.maxPlayers, 2).coerceAtLeast(1)
    private val logic = SoccerGoalieLogic(playerCount, settings.difficultyFor(GameKind.SOCCER_GOALIE))

    private var hasStartedPlay = false
    private val lastPoses = arrayOfNulls<MotionPose>(2)
    private var missingMs = 0L

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val rect = RectF()
    private val stadiumWash = LinearGradient(
        0f, 0f, 0f, GameSpace.HEIGHT,
        0x340A1E3A.toInt(), 0x52064E3B.toInt(), Shader.TileMode.CLAMP,
    )

    override val mistakes get() = logic.collisions
    override val playerMistakes get() = (0 until playerCount).associateWith { logic.collisions }
    override val streak get() = logic.streak
    override val feverActive get() = logic.streak >= 4
    override val feverPillLabel get() = if (logic.streak >= 4) "BRICK WALL ×${logic.streak}" else null

    internal val nextShotForSim: SoccerShot? get() = logic.nextIncomingShot()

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
                SoccerEventType.GOLDEN_SAVE -> {
                    cue(SoundFx.Sfx.PERFECT)
                    fx.confettiShower(GameSpace.WIDTH, 18)
                    fx.burst(ev.x, ev.y, ParticleStyle.SPARKLE, 22, 0xFFFACC15.toInt(), 420f, 16f, 520L)
                    fx.popup("SUPER SAVE! +${ev.points}", ev.x, ev.y - 45f, 0xFFFACC15.toInt(), 54f, 950L)
                }
                SoccerEventType.SAVED -> {
                    cue(SoundFx.Sfx.KICK)
                    fx.burst(ev.x, ev.y, ParticleStyle.SPARKLE, 16, 0xFF4ADE80.toInt(), 360f, 14f, 460L)
                    fx.popup("SAVE! +${ev.points}", ev.x, ev.y - 40f, 0xFF4ADE80.toInt(), 48f, 820L)
                }
                SoccerEventType.GOAL_CONCEDED -> {
                    cue(SoundFx.Sfx.HIT)
                    fx.shake(18f, 300L)
                    fx.flash(0xFFEF4444.toInt(), 85, 220L)
                    fx.popup("GOAL! -1 ♥", ev.x, ev.y - 35f, 0xFFFCA5A5.toInt(), 56f, 950L)
                }
                SoccerEventType.STREAK_MILESTONE -> {
                    cue(SoundFx.Sfx.FEVER)
                    fx.confettiShower(GameSpace.WIDTH, 24)
                    fx.popup("UNBEATABLE ×${ev.streak}!", CENTER_X, 220f, 0xFFFFD166.toInt(), 52f, 1_100L)
                }
                SoccerEventType.HEART_RECOVERED -> {
                    cue(SoundFx.Sfx.POWERUP)
                    fx.popup("CLEAN SHEET! +1 ♥", 1560f, 175f, 0xFF4ADE80.toInt(), 44f, 1_200L)
                }
            }
        }
        return anyScored
    }

    override fun drawPlay(canvas: Canvas) {
        paint.shader = stadiumWash
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        paint.shader = null

        drawGoalFrame(canvas)
        drawDeflectedBalls(canvas)
        drawIncomingShots(canvas)
        drawGoalieGloves(canvas)

        ArcadeArt.drawGlassPill(canvas, 28f, 956f, 390f, 1052f, 24f, 0xCC0A1526.toInt(), 0xFF4ADE80.toInt(), 2.5f)
        ArcadeArt.drawOutlinedText(canvas, "SAVES: ${logic.savesCount}", 209f, 1015f, 26f, Color.WHITE, outlineWidth = 3f)
    }

    private fun drawGoalFrame(canvas: Canvas) {
        val netColor = if (logic.netFlashMs > 0L) 0x88EF4444.toInt() else 0x33FFFFFF
        strokePaint.color = netColor
        strokePaint.strokeWidth = 2.5f
        for (x in 260..1660 step 100) {
            canvas.drawLine(x.toFloat(), GOAL_TOP, x.toFloat(), GOAL_BOT, strokePaint)
        }
        for (y in 200..900 step 100) {
            canvas.drawLine(GOAL_LEFT, y.toFloat(), GOAL_RIGHT, y.toFloat(), strokePaint)
        }
        strokePaint.color = if (logic.netFlashMs > 0L) 0xFFEF4444.toInt() else 0xFFE2E8F0.toInt()
        strokePaint.strokeWidth = 14f
        canvas.drawLine(GOAL_LEFT, GOAL_BOT, GOAL_LEFT, GOAL_TOP, strokePaint)
        canvas.drawLine(GOAL_LEFT, GOAL_TOP, GOAL_RIGHT, GOAL_TOP, strokePaint)
        canvas.drawLine(GOAL_RIGHT, GOAL_TOP, GOAL_RIGHT, GOAL_BOT, strokePaint)
    }

    private fun drawIncomingShots(canvas: Canvas) {
        for (s in logic.shots.sortedBy { it.progress }) {
            val p = s.progress.coerceIn(0f, 1f)
            val pt = s.currentPoint()
            val radius = 16f + 46f * (p * p)
            val targetRingR = 30f + 78f * (1f - p)

            // Target zone preview circle on the goal plane
            strokePaint.color = ColorUtils.setAlphaComponent(
                if (s.isGolden) 0xFFFACC15.toInt() else 0xFF38BDF8.toInt(),
                (70 + (p * 165).toInt()).coerceIn(60, 235),
            )
            strokePaint.strokeWidth = if (p >= 0.74f) 6f else 3f
            canvas.drawCircle(s.targetX, s.targetY, targetRingR.coerceAtLeast(52f), strokePaint)

            // Soccer ball
            paint.color = if (s.isGolden) 0xFFFACC15.toInt() else Color.WHITE
            canvas.drawCircle(pt.x, pt.y, radius, paint)
            paint.color = if (s.isGolden) 0xFFEA580C.toInt() else 0xFF0F172A.toInt()
            canvas.drawCircle(pt.x, pt.y, radius * 0.36f, paint)
            strokePaint.color = Color.BLACK
            strokePaint.strokeWidth = 3f
            canvas.drawCircle(pt.x, pt.y, radius, strokePaint)
        }
    }

    private fun drawDeflectedBalls(canvas: Canvas) {
        for (d in logic.deflected) {
            val alpha = ((d.lifeMs / 650f).coerceIn(0f, 1f) * 255f).toInt()
            paint.color = ColorUtils.setAlphaComponent(if (d.isGolden) 0xFFFACC15.toInt() else Color.WHITE, alpha)
            canvas.drawCircle(d.x, d.y, d.radius, paint)
        }
    }

    private fun drawGoalieGloves(canvas: Canvas) {
        for (slot in 0 until playerCount) {
            val pose = lastPoses[slot] ?: continue
            val col = Palette.player(slot)
            for (h in pose.handPoints()) {
                paint.color = ColorUtils.setAlphaComponent(col, 80)
                canvas.drawCircle(h.x, h.y, 46f, paint)
                strokePaint.color = Color.WHITE
                strokePaint.strokeWidth = 4f
                canvas.drawCircle(h.x, h.y, 46f, strokePaint)
            }
        }
    }

    private companion object {
        const val CENTER_X = GameSpace.WIDTH / 2f
        const val GOAL_LEFT = 220f
        const val GOAL_RIGHT = 1700f
        const val GOAL_TOP = 180f
        const val GOAL_BOT = 920f
        const val TRACKING_GRACE_MS = 1_500L
    }
}
