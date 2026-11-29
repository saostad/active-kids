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
import com.activekids.game.Palette
import com.activekids.game.ParticleStyle
import com.activekids.game.difficultyFor
import com.activekids.settings.AppSettings

internal class AnimalSafariGame(
    settings: AppSettings,
    sound: SoundFx,
) : TimedMotionGame(settings.copy(maxPlayers = minOf(settings.maxPlayers, 4)), sound) {
    override val kind = GameKind.ANIMAL_SAFARI
    override val scoreSound: SoundFx.Sfx? = null
    override val showWavePill = false
    override val countdownCaption = "Copy the safari animal poses together!"

    private val playerCount = minOf(settings.maxPlayers, 4).coerceAtLeast(1)
    private val logic = AnimalSafariLogic(playerCount, settings.difficultyFor(GameKind.ANIMAL_SAFARI))

    private var hasStartedPlay = false
    private val lastPoses = arrayOfNulls<MotionPose>(4)
    private var missingMs = 0L

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val savannaWash = LinearGradient(
        0f, 0f, 0f, GameSpace.HEIGHT,
        0x3014532D.toInt(), 0x46713F12.toInt(), Shader.TileMode.CLAMP,
    )

    override val streak get() = logic.streak
    override val feverActive get() = logic.streak >= 3
    override val feverPillLabel get() = if (logic.streak >= 3) "SAFARI ×${logic.streak}" else null

    internal val activeAnimalForSim: SafariAnimal get() = logic.currentAnimal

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
                SafariEventType.ANIMAL_MASTERED -> {
                    cue(SoundFx.Sfx.MATCH)
                    fx.burst(CENTER_X, 420f, ParticleStyle.SPARKLE, 20, ev.animal.color, 360f, 15f, 500L)
                    fx.popup("${ev.animal.emoji} +${ev.points}", CENTER_X, 270f, ev.animal.color, 52f, 850L)
                }
                SafariEventType.CARD_COMPLETE -> {
                    cue(SoundFx.Sfx.PERFECT)
                    fx.confettiShower(GameSpace.WIDTH, 22)
                }
                SafariEventType.STREAK_MILESTONE -> {
                    cue(SoundFx.Sfx.FEVER)
                    fx.popup("WILD STREAK ×${ev.streak}!", CENTER_X, 195f, 0xFFFACC15.toInt(), 50f, 1_000L)
                }
            }
        }
        return anyScored
    }

    override fun drawPlay(canvas: Canvas) {
        paint.shader = savannaWash
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        paint.shader = null

        val animal = logic.currentAnimal
        val cy = 390f
        ArcadeArt.drawGlassPill(canvas, CENTER_X - 330f, cy - 165f, CENTER_X + 330f, cy + 165f, 36f, 0xCC0A1526.toInt(), animal.color, 4f)
        ArcadeArt.drawOutlinedText(canvas, animal.emoji, CENTER_X, cy - 12f, 108f, Color.WHITE, outlineWidth = 5f)
        ArcadeArt.drawOutlinedText(canvas, animal.title.uppercase(), CENTER_X, cy + 68f, 40f, animal.color, outlineWidth = 5f)
        ArcadeArt.drawOutlinedText(canvas, animal.cue, CENTER_X, cy + 116f, 25f, 0xFFE2E8F0.toInt(), outlineWidth = 3f)

        // Hold rings & player status pills along bottom
        val pillW = 240f
        val gap = 24f
        val totalW = playerCount * pillW + (playerCount - 1) * gap
        val startX = CENTER_X - totalW * 0.5f
        for (slot in 0 until playerCount) {
            val l = startX + slot * (pillW + gap)
            val r = l + pillW
            val pColor = Palette.player(slot)
            val done = slot in logic.completedSlots
            val prog = if (done) 1f else logic.holdProgress(slot)
            ArcadeArt.drawGlassPill(canvas, l, 946f, r, 1044f, 24f, 0xD20A1526.toInt(), if (done) 0xFF4ADE80.toInt() else pColor, 3f)
            ArcadeArt.drawArcRing(canvas, l + 48f, 995f, 26f, 8f, prog, 0x44FFFFFF, if (done) 0xFF4ADE80.toInt() else pColor)
            val label = if (done) "P${slot + 1} ✓ READY!" else "P${slot + 1} HOLD"
            ArcadeArt.drawOutlinedText(canvas, label, l + 150f, 1005f, 22f, Color.WHITE, outlineWidth = 3f)
        }
    }

    private companion object {
        const val CENTER_X = GameSpace.WIDTH / 2f
        const val TRACKING_GRACE_MS = 1_500L
    }
}
