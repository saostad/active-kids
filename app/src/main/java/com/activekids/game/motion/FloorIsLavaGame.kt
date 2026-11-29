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
import kotlin.math.abs
import kotlin.math.sin

internal class FloorIsLavaGame(
    settings: AppSettings,
    sound: SoundFx,
) : TimedMotionGame(settings.copy(maxPlayers = minOf(settings.maxPlayers, 3)), sound) {
    override val kind = GameKind.FLOOR_IS_LAVA
    override val scoreSound: SoundFx.Sfx? = null
    override val showWavePill = false
    override val countdownCaption = "Grab ember gems • Move onto safe rock islands before the floor erupts!"

    private val playerCount = minOf(settings.maxPlayers, 3).coerceAtLeast(1)
    private val logic = FloorIsLavaLogic(
        playerCount = playerCount,
        jumpFraction = settings.runnerJumpPercent / 100f,
        difficulty = settings.difficultyFor(GameKind.FLOOR_IS_LAVA),
    )

    private var hasStartedPlay = false
    private val lastPoses = arrayOfNulls<MotionPose>(3)
    private var missingMs = 0L

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val rect = RectF()
    private val lavaGradient = LinearGradient(
        0f, 790f, 0f, GameSpace.HEIGHT,
        0xAAEA580C.toInt(), 0xEEB91C1C.toInt(), Shader.TileMode.CLAMP,
    )

    override val mistakes get() = logic.collisions
    override val playerMistakes get() = (0 until playerCount).associateWith { logic.collisions }
    override val streak get() = logic.streak
    override val feverActive get() = logic.streak >= 4
    override val feverPillLabel get() = if (logic.streak >= 4) "SURVIVOR ×${logic.streak}" else null

    internal val safeStoneXsForSim: List<Float> get() = logic.safeStoneXs()
    internal val gemStoneXForSim: Float? get() = logic.gemStoneIndex?.let { logic.stoneXs[it] }
    internal val phaseForSim: LavaPhase get() = logic.phase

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
        var anyScored = false
        for (i in 0 until playerCount) {
            if (gained[i] > 0) {
                scores[i] += gained[i]
                anyScored = true
            }
        }

        for (ev in logic.events) {
            when (ev.type) {
                LavaEventType.GEM_COLLECTED -> {
                    cue(SoundFx.Sfx.COLLECT)
                    fx.burst(ev.x, ev.y, ParticleStyle.SPARKLE, 16, 0xFFFACC15.toInt(), 320f, 14f, 460L)
                    fx.popup("EMBER GEM! +${ev.points}", ev.x, ev.y - 60f, 0xFFFACC15.toInt(), 46f, 820L)
                }
                LavaEventType.WAVE_SAFE -> {
                    cue(SoundFx.Sfx.CLEAR)
                    fx.burst(ev.x, ev.y, ParticleStyle.SPARKLE, 14, 0xFF4ADE80.toInt(), 280f, 12f, 420L)
                    fx.popup("SAFE! +${ev.points}", ev.x, ev.y - 65f, 0xFF4ADE80.toInt(), 44f, 800L)
                }
                LavaEventType.LAVA_BURN -> {
                    cue(SoundFx.Sfx.HIT)
                    fx.shake(18f, 300L)
                    fx.flash(0xFFEF4444.toInt(), 95, 220L)
                    fx.popup("HOT LAVA! -1 ♥", ev.x, ev.y - 80f, 0xFFFCA5A5.toInt(), 52f, 950L)
                }
                LavaEventType.HEART_RECOVERED -> {
                    cue(SoundFx.Sfx.POWERUP)
                    fx.popup("FIREPROOF! +1 ♥", 1560f, 175f, 0xFF4ADE80.toInt(), 44f, 1_200L)
                }
            }
        }
        return anyScored
    }

    override fun drawPlay(canvas: Canvas) {
        drawLavaFloor(canvas)
        drawSteppingStones(canvas)
        drawPhaseBanner(canvas)
        drawPlayerFeetMarkers(canvas)

        ArcadeArt.drawGlassPill(canvas, 28f, 956f, 410f, 1052f, 24f, 0xCC0A1526.toInt(), 0xFFFB923C.toInt(), 2.5f)
        ArcadeArt.drawOutlinedText(canvas, "WAVES SAFE: ${logic.eruptionsSurvived}", 219f, 1015f, 24f, Color.WHITE, outlineWidth = 3f)
    }

    private fun drawLavaFloor(canvas: Canvas) {
        val boilAlpha = when (logic.phase) {
            LavaPhase.SAFE -> 115
            LavaPhase.WARNING -> 165
            LavaPhase.ERUPTION -> 225
        }
        paint.shader = lavaGradient
        paint.alpha = boilAlpha
        canvas.drawRect(0f, 800f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        paint.shader = null
        paint.alpha = 255

        for (i in 0 until 10) {
            val bx = 110f + i * 185f + sin(logic.elapsedMs / 420.0 + i).toFloat() * 22f
            val by = 920f + sin(logic.elapsedMs / 260.0 + i * 1.3).toFloat() * 45f
            paint.color = ColorUtils.setAlphaComponent(0xFFFACC15.toInt(), boilAlpha)
            canvas.drawCircle(bx, by, 14f + (i % 3) * 6f, paint)
        }
    }

    private fun drawSteppingStones(canvas: Canvas) {
        val pulse = 0.5f + 0.5f * abs(sin(logic.elapsedMs / 130.0)).toFloat()
        val halfW = logic.stoneHalfW

        for (i in logic.stoneXs.indices) {
            val sx = logic.stoneXs[i]
            val inDanger = i in logic.dangerIndices
            if (logic.phase == LavaPhase.ERUPTION && inDanger) {
                // Submerged glowing crater ring
                strokePaint.color = 0xAAFCA5A5.toInt()
                strokePaint.strokeWidth = 6f
                rect.set(sx - halfW * 0.7f, 880f, sx + halfW * 0.7f, 950f)
                canvas.drawOval(rect, strokePaint)
                continue
            }

            val fillColor = when {
                inDanger -> ColorUtils.blendARGB(0xFF475569.toInt(), 0xFFEF4444.toInt(), 0.35f + pulse * 0.45f)
                else -> 0xFF334155.toInt()
            }
            val borderColor = when {
                inDanger -> 0xFFFB7185.toInt()
                else -> 0xFF4ADE80.toInt()
            }
            rect.set(sx - halfW, 822f, sx + halfW, 938f)
            paint.color = fillColor
            canvas.drawRoundRect(rect, 32f, 32f, paint)
            strokePaint.color = borderColor
            strokePaint.strokeWidth = 6f
            canvas.drawRoundRect(rect, 32f, 32f, strokePaint)

            if (inDanger && logic.phase == LavaPhase.WARNING) {
                ArcadeArt.drawOutlinedText(canvas, "SINKING!", sx, 892f, 28f, 0xFFFFE4E6.toInt(), outlineWidth = 4f)
            } else {
                ArcadeArt.drawOutlinedText(canvas, "SAFE ROCK", sx, 892f, 24f, 0xFFBBF7D0.toInt(), outlineWidth = 3f)
            }
        }

        logic.gemStoneIndex?.let { gIdx ->
            if (logic.phase != LavaPhase.ERUPTION || gIdx !in logic.dangerIndices) {
                val gx = logic.stoneXs[gIdx]
                val gy = 735f + sin(logic.elapsedMs / 180.0).toFloat() * 14f
                ArcadeArt.drawStar(
                    canvas, gx, gy, 34f, 16f,
                    0xFFFACC15.toInt(), Color.WHITE, 3.5f, rotationDeg = logic.elapsedMs / 24f,
                )
            }
        }
    }

    private fun drawPhaseBanner(canvas: Canvas) {
        val (title, col) = when (logic.phase) {
            LavaPhase.SAFE -> "STAND ON A ROCK • GRAB THE GEM!" to 0xFF4ADE80.toInt()
            LavaPhase.WARNING -> "⚠ RED ROCKS SINKING — MOVE TO GREEN!" to 0xFFFACC15.toInt()
            LavaPhase.ERUPTION -> "🔥 FLOOR IS LAVA! STAY ON GREEN ROCKS!" to 0xFFFB7185.toInt()
        }
        ArcadeArt.drawGlassPill(canvas, CENTER_X - 360f, 188f, CENTER_X + 360f, 244f, 22f, 0xD20A1526.toInt(), col, 3f)
        ArcadeArt.drawOutlinedText(canvas, title, CENTER_X, 226f, 26f, col, outlineWidth = 4f)
    }

    private fun drawPlayerFeetMarkers(canvas: Canvas) {
        for (slot in 0 until playerCount) {
            val pose = lastPoses[slot] ?: continue
            paint.color = ColorUtils.setAlphaComponent(Palette.player(slot), 185)
            canvas.drawCircle(pose.hipCenter.x, 965f, 22f, paint)
            ArcadeArt.drawOutlinedText(canvas, "P${slot + 1}", pose.hipCenter.x, 974f, 22f, Color.WHITE, outlineWidth = 3f)
        }
    }

    private companion object {
        const val CENTER_X = GameSpace.WIDTH / 2f
        const val TRACKING_GRACE_MS = 1_500L
    }
}
