package com.activekids.game.motion

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withSave
import com.activekids.audio.SoundFx
import com.activekids.game.ArcadeArt
import com.activekids.game.GameKind
import com.activekids.game.GameSpace
import com.activekids.game.Palette
import com.activekids.game.ParticleStyle
import com.activekids.game.difficultyFor
import com.activekids.settings.AppSettings
import kotlin.math.sin

internal class CoasterRushGame(
    settings: AppSettings,
    sound: SoundFx,
    context: Context? = null,
) : TimedMotionGame(settings.copy(maxPlayers = minOf(settings.maxPlayers, 2)), sound) {
    override val kind = GameKind.COASTER_RUSH
    override val scoreSound: SoundFx.Sfx? = null
    override val showWavePill = false
    override val feverPillLabel: String? = null
    override val countdownCaption = "Hands up on drops • Lean into turns • Duck low!"

    private val assets = CoasterRushAssets.load(context)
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
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val displayTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = assets.displayTypeface ?: Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    private val displayOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = assets.displayTypeface ?: Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val rect = RectF()
    private val spriteRect = RectF()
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
        0f, 0f, 0f, 155f,
        0x88071324.toInt(), Color.TRANSPARENT, Shader.TileMode.CLAMP,
    )

    override val mistakes get() = logic.collisions
    override val playerMistakes get() = (0 until playerCount).associateWith { logic.collisions }
    override val streak get() = logic.streak
    override val feverActive get() = logic.streak >= 3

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
                    cue(SoundFx.Sfx.COASTER_THRILL)
                    cue(SoundFx.Sfx.PERFECT)
                    val col = ev.action?.color ?: 0xFFFACC15.toInt()
                    fx.burst(CENTER_X, 440f, ParticleStyle.SPARKLE, 18, col, 380f, 15f, 480L)
                    fx.popup("${ev.action?.headline ?: "AWESOME!"} +${ev.points}", CENTER_X, 240f, col, 54f, 920L)
                }
                CoasterEventType.DOUBLE_THRILL -> {
                    cue(SoundFx.Sfx.COASTER_DOUBLE)
                    cue(SoundFx.Sfx.FEVER)
                    fx.confettiShower(GameSpace.WIDTH, 26)
                    fx.popup("DOUBLE THRILL! +${ev.points}", CENTER_X, 310f, 0xFFFFD166.toInt(), 56f, 1_050L)
                }
                CoasterEventType.MISSED -> {
                    cue(SoundFx.Sfx.COASTER_MISS)
                    fx.shake(16f, 280L)
                    fx.flash(0xFFEF4444.toInt(), 80, 220L)
                    fx.popup("MISSED! -1 ♥", CENTER_X, 260f, 0xFFFCA5A5.toInt(), 54f, 1_000L)
                }
                CoasterEventType.STREAK_MILESTONE -> {
                    cue(SoundFx.Sfx.FEVER)
                    fx.confettiShower(GameSpace.WIDTH, 22)
                    fx.popup("COASTER ×${ev.streak}!", CENTER_X, 740f, 0xFFFACC15.toInt(), 50f, 1_000L)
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

        drawCoasterAtmosphere(canvas)
        drawOpenCueHud(canvas)
        drawCoasterCarBar(canvas)
        drawCoasterDeck(canvas)
    }

    override fun release() {
        videoPlayer?.release()
        videoPlayer = null
    }

    private fun drawCoasterAtmosphere(canvas: Canvas) {
        paint.shader = topScrim
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, 155f, paint)
        paint.shader = null

        // Peripheral theme-park speed wind-rush streaks along left & right outer edges
        val surging = logic.thrillZoom > 0.015f || feverActive
        val streakColor = if (surging) 0xFFFACC15.toInt() else 0xFFFB923C.toInt()
        val alpha = if (surging) 150 else 68
        strokePaint.color = ColorUtils.setAlphaComponent(streakColor, alpha)
        strokePaint.strokeWidth = if (surging) 4.5f else 2.5f
        val phase = (logic.elapsedMs * (if (surging) 0.0040f else 0.0024f)) % 1f
        for (i in 0 until 6) {
            val frac = (phase + i / 6f) % 1f
            val yPos = 220f + i * 116f
            val len = 36f + frac * 86f
            val xL = 22f + (1f - frac) * 165f
            canvas.drawLine(xL, yPos, xL + len * 0.55f, yPos + len * 0.25f, strokePaint)
            val xR = GameSpace.WIDTH - 22f - (1f - frac) * 165f
            canvas.drawLine(xR, yPos + 30f, xR - len * 0.55f, yPos + 30f + len * 0.25f, strokePaint)
        }

        // Edge-only thrill/miss glow keeping center roller-coaster POV track razor clear
        if (logic.thrillFlashMs > 0L) {
            val a = ((logic.thrillFlashMs / 380f) * 95f).toInt().coerceIn(0, 95)
            strokePaint.color = Color.argb(a, 250, 204, 21)
            strokePaint.strokeWidth = 28f
            rect.set(14f, 14f, GameSpace.WIDTH - 14f, GameSpace.HEIGHT - 14f)
            canvas.drawRect(rect, strokePaint)
        }
        if (logic.missFlashMs > 0L) {
            val a = ((logic.missFlashMs / 420f) * 145f).toInt().coerceIn(0, 145)
            strokePaint.color = Color.argb(a, 239, 68, 68)
            strokePaint.strokeWidth = 34f
            rect.set(17f, 17f, GameSpace.WIDTH - 17f, GameSpace.HEIGHT - 17f)
            canvas.drawRect(rect, strokePaint)
        }

        // Contextual edge & clearance guides while an action cue is active
        val cueState = logic.activeCue(LEAD_MS) ?: return
        val pulse = 0.65f + 0.35f * sin(logic.elapsedMs * 0.014f)
        when (cueState.cue.action) {
            CoasterAction.DUCK -> {
                // Carnival hazard clearance bar cleanly below top player pills (180..216f)
                val barL = CENTER_X - 350f
                val barR = CENTER_X + 350f
                val barT = 182f
                val barB = 218f
                paint.color = Color.argb((195 * pulse).toInt().coerceIn(80, 220), 10, 20, 38)
                rect.set(barL, barT, barR, barB)
                canvas.drawRoundRect(rect, 14f, 14f, paint)
                strokePaint.color = 0xFFF472B6.toInt()
                strokePaint.strokeWidth = 4f
                canvas.drawRoundRect(rect, 14f, 14f, strokePaint)
                drawDisplayText(canvas, "⬇ LOW BEAM · DUCK! ⬇", CENTER_X, 208f, 22f, 0xFFFACC15.toInt(), outlineWidth = 3.5f)
            }
            CoasterAction.LEAN_LEFT -> drawSideTurnChevrons(canvas, leftSide = true, 0xFF38BDF8.toInt(), pulse)
            CoasterAction.LEAN_RIGHT -> drawSideTurnChevrons(canvas, leftSide = false, 0xFFFB923C.toInt(), pulse)
            CoasterAction.HANDS_UP -> {
                // Upward golden spark accents on outer corners
                assets.sparkles?.let { sp ->
                    bitmapPaint.alpha = (pulse * 220f).toInt().coerceIn(80, 240)
                    val bob = sin(logic.elapsedMs * 0.01f) * 14f
                    spriteRect.set(84f, 440f + bob, 168f, 524f + bob)
                    canvas.drawBitmap(sp, null, spriteRect, bitmapPaint)
                    spriteRect.set(GameSpace.WIDTH - 168f, 440f - bob, GameSpace.WIDTH - 84f, 524f - bob)
                    canvas.drawBitmap(sp, null, spriteRect, bitmapPaint)
                    bitmapPaint.alpha = 255
                }
            }
        }
    }

    private fun drawSideTurnChevrons(canvas: Canvas, leftSide: Boolean, color: Int, pulse: Float) {
        val baseX = if (leftSide) 145f else GameSpace.WIDTH - 145f
        val dir = if (leftSide) -1f else 1f
        val cy = 480f
        for (k in 0 until 3) {
            val cx = baseX + dir * (k * 36f)
            val a = ((pulse - k * 0.14f) * 230f).toInt().coerceIn(55, 240)
            strokePaint.color = Color.argb(a, 7, 19, 36)
            strokePaint.strokeWidth = 14f
            path.rewind()
            path.moveTo(cx - dir * 24f, cy - 42f)
            path.lineTo(cx + dir * 20f, cy)
            path.lineTo(cx - dir * 24f, cy + 42f)
            canvas.drawPath(path, strokePaint)
            strokePaint.color = ColorUtils.setAlphaComponent(color, a)
            strokePaint.strokeWidth = 7f
            canvas.drawPath(path, strokePaint)
        }
    }

    private fun drawOpenCueHud(canvas: Canvas) {
        val cueState = logic.activeCue(LEAD_MS) ?: return
        val action = cueState.cue.action
        val cy = 455f
        val baseR = 104f
        val frac = (1f - (cueState.msUntilTarget.toFloat() / LEAD_MS)).coerceIn(0f, 1f)
        val approachR = baseR + (1f - frac) * 76f

        // Open translucent contracting timing ring — track stays 100% visible through center
        strokePaint.color = 0xAA07162B.toInt()
        strokePaint.strokeWidth = 22f
        canvas.drawCircle(CENTER_X, cy, baseR, strokePaint)

        // Outer shrinking timing approach circle
        strokePaint.color = ColorUtils.setAlphaComponent(Color.WHITE, if (cueState.inActionWindow) 220 else 140)
        strokePaint.strokeWidth = if (cueState.inActionWindow) 6f else 4f
        canvas.drawCircle(CENTER_X, cy, approachR, strokePaint)

        ArcadeArt.drawArcRing(canvas, CENTER_X, cy, baseR, 12f, frac, 0x44FFFFFF, action.color)

        // Lightly shaded center coin with crisp 3D action sprite
        val coinR = if (cueState.inActionWindow) 68f else 62f
        paint.color = 0x66061326
        canvas.drawCircle(CENTER_X, cy, coinR, paint)
        val bmp = assets.spriteFor(action)
        if (bmp != null) {
            val bob = if (cueState.inActionWindow) sin(logic.elapsedMs * 0.018f) * 6f else 0f
            val hs = if (cueState.inActionWindow) 48f else 43f
            spriteRect.set(CENTER_X - hs, cy - hs + bob, CENTER_X + hs, cy + hs + bob)
            canvas.drawBitmap(bmp, null, spriteRect, bitmapPaint)
        } else {
            ArcadeArt.drawOutlinedText(canvas, action.icon, CENTER_X, cy + 22f, 64f, Color.WHITE, outlineWidth = 4f)
        }

        // Compact floating Action Callout Pill cleanly below timing ring
        val pillL = CENTER_X - 210f
        val pillR = CENTER_X + 210f
        val pillT = 598f
        val pillB = 666f
        ArcadeArt.drawGlassPill(
            canvas, pillL, pillT, pillR, pillB,
            24f, 0xDF071526.toInt(), action.color, if (cueState.inActionWindow) 4.5f else 2.5f,
        )
        val label = if (cueState.inActionWindow) "${action.headline} NOW!" else action.headline
        drawDisplayText(
            canvas,
            label,
            CENTER_X,
            644f,
            34f,
            if (cueState.inActionWindow) Color.WHITE else action.color,
            outlineWidth = 4.5f,
        )
    }

    private fun drawCoasterCarBar(canvas: Canvas) {
        val barCx = 950f
        val surging = logic.thrillZoom > 0.015f || feverActive
        val accent = if (surging) 0xFFFACC15.toInt() else 0xFFFB923C.toInt()

        canvas.withSave {
            translate(barCx, GameSpace.HEIGHT)
            rotate(logic.cameraTilt * 0.55f)

            // Aerodynamic front-row coaster car cowling centered cleanly away from Coaster Deck
            path.rewind()
            path.moveTo(-385f, 10f)
            path.quadTo(-320f, -84f, -150f, -92f)
            path.lineTo(150f, -92f)
            path.quadTo(320f, -84f, 385f, 10f)
            path.close()

            strokePaint.color = 0xFF0A1426.toInt()
            strokePaint.strokeWidth = 9f
            drawPath(path, strokePaint)
            paint.color = 0xFF1E293B.toInt()
            drawPath(path, paint)

            // Vibrant coaster trim hood & central glowing lap safety bar arch
            strokePaint.color = accent
            strokePaint.strokeWidth = 7f
            drawLine(-245f, -58f, 245f, -58f, strokePaint)

            // Sculpted padded dark-steel restraint lap bar
            strokePaint.color = 0xFF0F172A.toInt()
            strokePaint.strokeWidth = 22f
            drawLine(-210f, -26f, 210f, -26f, strokePaint)
            strokePaint.color = 0xFF475569.toInt()
            strokePaint.strokeWidth = 12f
            drawLine(-196f, -26f, 196f, -26f, strokePaint)

            // Side foam handgrips
            paint.color = accent
            rect.set(-228f, -44f, -194f, -8f)
            drawRoundRect(rect, 10f, 10f, paint)
            rect.set(194f, -44f, 228f, -8f)
            drawRoundRect(rect, 10f, 10f, paint)

            // Live P1 / P2 restraint indicator LEDs lighting green when player clears cue
            for (slot in 0 until playerCount) {
                val offset = if (playerCount == 1) 0f else if (slot == 0) -66f else 66f
                val cleared = logic.isSlotClearedForCurrentCue(slot)
                val ledCol = if (cleared) 0xFF4ADE80.toInt() else Palette.player(slot)
                paint.color = 0xFF0A1426.toInt()
                drawCircle(offset, -62f, 20f, paint)
                paint.color = ledCol
                drawCircle(offset, -62f, 15f, paint)
                val badge = if (cleared) "✓" else "P${slot + 1}"
                ArcadeArt.drawOutlinedText(this, badge, offset, -55f, 17f, Color.WHITE, outlineWidth = 3f)
            }
        }
    }

    private fun drawCoasterDeck(canvas: Canvas) {
        val left = 1408f
        val top = 942f
        val right = 1894f
        val bot = 1054f
        val surging = logic.thrillZoom > 0.015f || feverActive
        val border = if (surging) 0xFFFACC15.toInt() else 0xFFFB923C.toInt()
        ArcadeArt.drawGlassPill(canvas, left, top, right, bot, 26f, 0xE2071526.toInt(), border, 3f)

        // Left Live G-Force Dial
        val dialCx = left + 58f
        val dialCy = top + 56f
        val dialR = 38f
        paint.color = 0xFF0B172A.toInt()
        canvas.drawCircle(dialCx, dialCy, dialR, paint)
        strokePaint.color = 0x44FFFFFF
        strokePaint.strokeWidth = 6f
        canvas.drawArc(dialCx - dialR + 6f, dialCy - dialR + 6f, dialCx + dialR - 6f, dialCy + dialR - 6f, 150f, 240f, false, strokePaint)

        val g = logic.gForceTenths
        val gSweep = (((g - 10f) / 32f).coerceIn(0.08f, 1f)) * 240f
        strokePaint.color = border
        strokePaint.strokeWidth = 6.5f
        canvas.drawArc(dialCx - dialR + 6f, dialCy - dialR + 6f, dialCx + dialR - 6f, dialCy + dialR - 6f, 150f, gSweep, false, strokePaint)

        drawDisplayText(canvas, "${g / 10}.${g % 10}G", dialCx, dialCy + 7f, 18f, Color.WHITE, outlineWidth = 3f)

        strokePaint.color = 0xFFFED7AA.toInt()
        strokePaint.strokeWidth = 3f
        canvas.drawCircle(dialCx, dialCy, dialR, strokePaint)

        // Right Telemetry Block
        val tx = left + 108f
        val rx = right - 18f

        drawDisplayText(
            canvas,
            "COASTER DECK",
            tx,
            top + 36f,
            21f,
            border,
            Paint.Align.LEFT,
            outlineWidth = 3.5f,
        )

        val badgeText = if (feverActive) "THRILL ×${logic.streak}" else "${logic.cuesCleared} MOVES"
        val badgeColor = if (feverActive) 0xFFFACC15.toInt() else 0xFFFED7AA.toInt()
        drawDisplayText(canvas, badgeText, rx, top + 36f, 19f, badgeColor, Paint.Align.RIGHT, outlineWidth = 3f)

        ArcadeArt.drawOutlinedText(
            canvas,
            "${logic.speedMph} MPH  ·  RIDE",
            tx,
            top + 68f,
            18f,
            Color.WHITE,
            Paint.Align.LEFT,
            outlineWidth = 3f,
        )

        val secondaryStat = if (playerCount > 1) logic.doubleThrills else logic.perfectCues
        assets.ticket?.let { ticketBmp ->
            spriteRect.set(rx - 54f, top + 47f, rx - 28f, top + 73f)
            canvas.drawBitmap(ticketBmp, null, spriteRect, bitmapPaint)
        }
        ArcadeArt.drawOutlinedText(
            canvas,
            "$secondaryStat",
            rx,
            top + 68f,
            19f,
            0xFFFACC15.toInt(),
            Paint.Align.RIGHT,
            outlineWidth = 3f,
        )

        // Speed / Thrill Bar along bottom
        val barTop = top + 84f
        val barBot = top + 96f
        paint.color = 0x88030A14.toInt()
        rect.set(tx, barTop, rx, barBot)
        canvas.drawRoundRect(rect, 6f, 6f, paint)
        val fillFrac = (logic.speedMph / 92f).coerceIn(0.20f, 1f)
        paint.color = border
        rect.set(tx, barTop, tx + (rx - tx) * fillFrac, barBot)
        canvas.drawRoundRect(rect, 6f, 6f, paint)
    }

    private fun drawFallbackTrack(canvas: Canvas) {
        canvas.withSave {
            rotate(logic.cameraTilt, CENTER_X, 540f)
            paint.shader = skyFallback
            drawRect(-200f, -200f, GameSpace.WIDTH + 200f, 520f, paint)
            paint.shader = trackFallback
            drawRect(-200f, 480f, GameSpace.WIDTH + 200f, GameSpace.HEIGHT + 200f, paint)
            paint.shader = null
            strokePaint.color = 0xFFFFEDD5.toInt()
            strokePaint.strokeWidth = 12f
            path.rewind()
            path.moveTo(CENTER_X - 320f, GameSpace.HEIGHT)
            path.lineTo(CENTER_X - 40f, 480f)
            path.moveTo(CENTER_X + 320f, GameSpace.HEIGHT)
            path.lineTo(CENTER_X + 40f, 480f)
            drawPath(path, strokePaint)
        }
    }

    private fun drawDisplayText(
        canvas: Canvas,
        value: String,
        x: Float,
        y: Float,
        size: Float,
        color: Int,
        align: Paint.Align = Paint.Align.CENTER,
        outlineColor: Int = 0xFF0A1220.toInt(),
        outlineWidth: Float = 5f,
    ) {
        displayOutlinePaint.textSize = size
        displayOutlinePaint.textAlign = align
        displayOutlinePaint.color = outlineColor
        displayOutlinePaint.strokeWidth = outlineWidth
        canvas.drawText(value, x, y, displayOutlinePaint)
        displayTextPaint.textSize = size
        displayTextPaint.textAlign = align
        displayTextPaint.color = color
        canvas.drawText(value, x, y, displayTextPaint)
    }

    companion object {
        const val VIDEO_ASSET = "pov_adventures/coaster_rush.mp4"
        private const val CENTER_X = GameSpace.WIDTH / 2f
        private const val TRACKING_GRACE_MS = 1_500L
        private const val LEAD_MS = 2_400L
    }
}
