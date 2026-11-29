package com.activekids.game.motion

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import com.activekids.audio.SoundFx
import com.activekids.game.ArcadeArt
import com.activekids.game.GameKind
import com.activekids.game.GameSpace
import com.activekids.game.ParticleStyle
import com.activekids.game.difficultyFor
import com.activekids.settings.AppSettings
import kotlin.math.sin

internal class DinoStompGame(
    settings: AppSettings,
    sound: SoundFx,
) : TimedMotionGame(settings.copy(maxPlayers = minOf(settings.maxPlayers, 2)), sound) {
    override val kind = GameKind.DINO_STOMP
    override val scoreSound: SoundFx.Sfx? = null
    override val showWavePill = false
    override val countdownCaption = "Stomp bugs with your feet • Punch UFOs • Hands up to ROAR!"

    private val playerCount = minOf(settings.maxPlayers, 2).coerceAtLeast(1)
    private val logic = DinoStompLogic(playerCount, settings.difficultyFor(GameKind.DINO_STOMP))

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
    private val cityWash = LinearGradient(
        0f, 0f, 0f, GameSpace.HEIGHT,
        0x321E1B4B.toInt(), 0x52312E81.toInt(), Shader.TileMode.CLAMP,
    )

    override val mistakes get() = logic.collisions
    override val playerMistakes get() = (0 until playerCount).associateWith { logic.collisions }
    override val streak get() = logic.streak
    override val feverActive get() = logic.roarCharge >= 100
    override val feverPillLabel get() = if (logic.roarCharge >= 100) "🙌 HANDS UP ROAR!" else null

    internal val activeThreatsForSim: List<DinoThreat> get() = logic.threats
    internal val roarReadyForSim: Boolean get() = logic.roarCharge >= 100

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
                DinoEventType.BUG_STOMPED -> {
                    cue(SoundFx.Sfx.HIT)
                    fx.shake(10f, 160L)
                    fx.burst(ev.x, ev.y, ParticleStyle.SPARKLE, 18, 0xFF4ADE80.toInt(), 360f, 15f, 480L)
                    fx.popup("STOMP! +${ev.points}", ev.x, ev.y - 55f, 0xFF4ADE80.toInt(), 48f, 800L)
                }
                DinoEventType.UFO_SMASHED -> {
                    cue(SoundFx.Sfx.PERFECT)
                    fx.burst(ev.x, ev.y, ParticleStyle.SPARKLE, 20, 0xFF38BDF8.toInt(), 400f, 15f, 500L)
                    fx.popup("SMASH! +${ev.points}", ev.x, ev.y - 50f, 0xFF38BDF8.toInt(), 50f, 820L)
                }
                DinoEventType.MEGA_ROAR -> {
                    cue(SoundFx.Sfx.ROAR)
                    fx.shake(22f, 380L)
                    fx.confettiShower(GameSpace.WIDTH, 32)
                    fx.popup("MEGA ROAR! +${ev.points}", CENTER_X, 340f, 0xFFFACC15.toInt(), 68f, 1_150L)
                }
                DinoEventType.CITY_HIT -> {
                    cue(SoundFx.Sfx.BOMB)
                    fx.shake(18f, 280L)
                    fx.flash(0xFFEF4444.toInt(), 90, 220L)
                    fx.popup("CHOMP! -1 ♥", ev.x, ev.y - 55f, 0xFFFCA5A5.toInt(), 54f, 950L)
                }
                DinoEventType.STREAK_MILESTONE -> {
                    cue(SoundFx.Sfx.FEVER)
                    fx.popup("DINO COMBO ×${ev.streak}!", CENTER_X, 230f, 0xFFFFD166.toInt(), 50f, 1_000L)
                }
                DinoEventType.HEART_RECOVERED -> {
                    cue(SoundFx.Sfx.POWERUP)
                    fx.popup("CITY HERO! +1 ♥", 1560f, 175f, 0xFF4ADE80.toInt(), 44f, 1_200L)
                }
            }
        }
        return anyScored
    }

    override fun drawPlay(canvas: Canvas) {
        paint.shader = cityWash
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        paint.shader = null

        drawCitySkyline(canvas)
        drawThreats(canvas)
        if (logic.roarWaveMs > 0L) {
            val prog = 1f - (logic.roarWaveMs / 750f).coerceIn(0f, 1f)
            strokePaint.color = 0xCCFACC15.toInt()
            strokePaint.strokeWidth = 18f * (1f - prog) + 4f
            canvas.drawCircle(CENTER_X, 520f, 180f + prog * 880f, strokePaint)
        }
        drawRoarBar(canvas)
    }

    private fun drawCitySkyline(canvas: Canvas) {
        // Protective city buildings along bottom center + street floor line
        val buildings = listOf(
            RectF(835f, 825f, 905f, 990f),
            RectF(915f, 770f, 1005f, 990f),
            RectF(1015f, 845f, 1085f, 990f),
        )
        for (b in buildings) {
            paint.color = 0xAA1E293B.toInt()
            canvas.drawRoundRect(b, 8f, 8f, paint)
            paint.color = 0xCCFEF08A.toInt()
            canvas.drawRect(b.left + 14f, b.top + 18f, b.left + 28f, b.top + 36f, paint)
            canvas.drawRect(b.right - 28f, b.top + 18f, b.right - 14f, b.top + 36f, paint)
        }
        strokePaint.color = 0x8838BDF8.toInt()
        strokePaint.strokeWidth = 5f
        canvas.drawLine(0f, 968f, GameSpace.WIDTH, 968f, strokePaint)
    }

    private fun drawThreats(canvas: Canvas) {
        for (t in logic.threats) {
            if (t.kind == DinoThreatKind.BUG) {
                val bob = sin(logic.elapsedMs / 95.0 + t.id).toFloat() * 8f
                paint.color = 0xFF84CC16.toInt()
                rect.set(t.x - 56f, t.y - 42f + bob, t.x + 56f, t.y + 30f + bob)
                canvas.drawRoundRect(rect, 26f, 26f, paint)
                paint.color = 0xFFEF4444.toInt()
                canvas.drawCircle(t.x - 18f, t.y - 12f + bob, 9f, paint)
                canvas.drawCircle(t.x + 18f, t.y - 12f + bob, 9f, paint)
                ArcadeArt.drawOutlinedText(canvas, "STOMP!", t.x, t.y - 58f + bob, 22f, 0xFFBEF264.toInt(), outlineWidth = 3f)
            } else {
                val hover = sin(logic.elapsedMs / 160.0 + t.id).toFloat() * 14f
                paint.color = 0xFF38BDF8.toInt()
                canvas.drawCircle(t.x, t.y - 14f + hover, 28f, paint)
                paint.color = 0xFF94A3B8.toInt()
                rect.set(t.x - 62f, t.y - 8f + hover, t.x + 62f, t.y + 24f + hover)
                canvas.drawRoundRect(rect, 18f, 18f, paint)
                ArcadeArt.drawOutlinedText(canvas, "PUNCH!", t.x, t.y - 54f + hover, 22f, 0xFF7DD3FC.toInt(), outlineWidth = 3f)
            }
        }
    }

    private fun drawRoarBar(canvas: Canvas) {
        val ready = logic.roarCharge >= 100
        val border = if (ready) 0xFFFACC15.toInt() else 0xFF38BDF8.toInt()
        ArcadeArt.drawGlassPill(canvas, 28f, 956f, 470f, 1052f, 24f, 0xCC0A1526.toInt(), border, 3f)
        val frac = (logic.roarCharge / 100f).coerceIn(0f, 1f)
        if (frac > 0f) {
            paint.color = if (ready) 0xFFFACC15.toInt() else 0xFF38BDF8.toInt()
            rect.set(44f, 1018f, 44f + 410f * frac, 1038f)
            canvas.drawRoundRect(rect, 8f, 8f, paint)
        }
        val label = if (ready) "🙌 HANDS UP = MEGA ROAR!" else "ROAR METER ${logic.roarCharge}%"
        ArcadeArt.drawOutlinedText(canvas, label, 249f, 998f, 22f, border, outlineWidth = 3f)
    }

    private companion object {
        const val CENTER_X = GameSpace.WIDTH / 2f
        const val TRACKING_GRACE_MS = 1_500L
    }
}
