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
    override val countdownCaption = "Lean into turns. Lift your hands on drops."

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
    private val carCowlShader = LinearGradient(
        0f, -92f, 0f, 10f,
        intArrayOf(0xFF475569.toInt(), 0xFF1E293B.toInt(), 0xFF0F172A.toInt()),
        floatArrayOf(0f, 0.45f, 1f),
        Shader.TileMode.CLAMP,
    )
    private val lapBarShader = LinearGradient(
        0f, -36f, 0f, -16f,
        intArrayOf(0xFFE2E8F0.toInt(), 0xFF94A3B8.toInt(), 0xFF334155.toInt()),
        floatArrayOf(0f, 0.42f, 1f),
        Shader.TileMode.CLAMP,
    )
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
    /** Fruit Punch-style see-through footage under a dusky violet, so sunset sky and track still glow wash, so the skeleton stands out. */
    private val stage = SeeThroughStage(settings.sceneryOpacityPercent, tint = 0x0B0614, topAlpha = 0x50, bottomAlpha = 0x90, edgeAlpha = 0x90)
    private val topScrim = LinearGradient(
        0f, 0f, 0f, 155f,
        0x88071324.toInt(), Color.TRANSPARENT, Shader.TileMode.CLAMP,
    )
    private val botScrim = LinearGradient(
        0f, 825f, 0f, GameSpace.HEIGHT,
        Color.TRANSPARENT, 0xA8071324.toInt(), Shader.TileMode.CLAMP,
    )

    override val mistakes get() = logic.collisions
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
                    fx.burst(CENTER_X, 440f, ParticleStyle.SPARKLE, 16, col, 360f, 14f, 460L)
                    fx.popup("${ev.action?.headline ?: "NICE!"} +${ev.points}", CENTER_X, 240f, col, 52f, 920L)
                }
                CoasterEventType.DOUBLE_THRILL -> {
                    cue(SoundFx.Sfx.COASTER_DOUBLE)
                    cue(SoundFx.Sfx.FEVER)
                    fx.confettiShower(GameSpace.WIDTH, 22)
                    fx.popup("DOUBLE THRILL! +${ev.points}", CENTER_X, 310f, 0xFFFFD166.toInt(), 54f, 1_050L)
                }
                CoasterEventType.MISSED -> {
                    cue(SoundFx.Sfx.COASTER_MISS)
                    fx.shake(16f, 280L)
                    fx.flash(0xFFEF4444.toInt(), 65, 220L)
                    fx.popup("MISSED!", CENTER_X, 260f, 0xFFFCA5A5.toInt(), 52f, 1_000L)
                }
                CoasterEventType.STREAK_MILESTONE -> {
                    cue(SoundFx.Sfx.FEVER)
                    fx.confettiShower(GameSpace.WIDTH, 20)
                    fx.popup("COASTER ×${ev.streak}!", CENTER_X, 740f, 0xFFFACC15.toInt(), 48f, 1_000L)
                }
                CoasterEventType.HEART_RECOVERED -> {
                    cue(SoundFx.Sfx.POWERUP)
                    fx.popup("ADRENALINE!", 1560f, 175f, 0xFF4ADE80.toInt(), 44f, 1_200L)
                }
            }
        }
        return anyScore
    }

    override fun drawPlay(canvas: Canvas) {
        val zoom = 1f + logic.thrillZoom
        stage.scenery(canvas) {
            val drawn = videoPlayer?.drawFrame(
                canvas, videoDest, bitmapPaint, tiltDegrees = logic.cameraTilt, zoom = zoom,
            ) == true
            if (!drawn) {
                drawFallbackTrack(canvas)
            }
        }
        stage.shade(canvas)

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
        paint.shader = botScrim
        canvas.drawRect(0f, 825f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        paint.shader = null

        // Edge-only thrill & miss glow keeping the roller-coaster track center unobstructed
        if (logic.thrillFlashMs > 0L) {
            val a = ((logic.thrillFlashMs / 380f) * 65f).toInt().coerceIn(0, 65)
            strokePaint.color = Color.argb(a, 250, 204, 21)
            strokePaint.strokeWidth = 22f
            rect.set(11f, 11f, GameSpace.WIDTH - 11f, GameSpace.HEIGHT - 11f)
            canvas.drawRect(rect, strokePaint)
        }
        if (logic.missFlashMs > 0L) {
            val a = ((logic.missFlashMs / 420f) * 115f).toInt().coerceIn(0, 115)
            strokePaint.color = Color.argb(a, 239, 68, 68)
            strokePaint.strokeWidth = 28f
            rect.set(14f, 14f, GameSpace.WIDTH - 14f, GameSpace.HEIGHT - 14f)
            canvas.drawRect(rect, strokePaint)
        }

        val cueState = logic.activeCue(LEAD_MS) ?: return
        val pulse = 0.65f + 0.35f * sin(logic.elapsedMs * 0.014f)
        when (cueState.cue.action) {
            CoasterAction.DUCK -> if (hints.show("coaster-low-structure", cueState.cue)) {
                ArcadeArt.drawGlassPill(canvas, CENTER_X - 245f, 178f, CENTER_X + 245f, 220f, 18f, 0xCC0A1526.toInt(), 0xFFF59E0B.toInt(), 2.5f)
                ArcadeArt.drawOutlinedText(canvas, "LOW STRUCTURE · DUCK!", CENTER_X, 207f, 23f, 0xFFFDE68A.toInt(), outlineWidth = 3f)
            }
            CoasterAction.LEAN_LEFT -> drawSideTurnChevrons(canvas, leftSide = true, 0xFFE0F2FE.toInt(), pulse)
            CoasterAction.LEAN_RIGHT -> drawSideTurnChevrons(canvas, leftSide = false, 0xFFFDE68A.toInt(), pulse)
            CoasterAction.HANDS_UP -> {
                val bob = sin(logic.elapsedMs * 0.009f) * 12f
                val alpha = (pulse * 145f).toInt().coerceIn(55, 165)
                strokePaint.color = Color.argb(alpha, 254, 243, 199)
                strokePaint.strokeWidth = 3.5f
                for (sideX in floatArrayOf(115f, GameSpace.WIDTH - 115f)) {
                    for (k in 0 until 2) {
                        val y = 470f + k * 28f - bob
                        path.rewind()
                        path.moveTo(sideX - 18f, y + 12f)
                        path.lineTo(sideX, y - 6f)
                        path.lineTo(sideX + 18f, y + 12f)
                        canvas.drawPath(path, strokePaint)
                    }
                }
            }
        }
    }

    private fun drawSideTurnChevrons(canvas: Canvas, leftSide: Boolean, color: Int, pulse: Float) {
        val baseX = if (leftSide) 145f else GameSpace.WIDTH - 145f
        val dir = if (leftSide) -1f else 1f
        val cy = 480f
        for (k in 0 until 3) {
            val cx = baseX + dir * (k * 34f)
            val a = ((pulse - k * 0.16f) * 195f).toInt().coerceIn(45, 200)
            path.rewind()
            path.moveTo(cx - dir * 20f, cy - 34f)
            path.lineTo(cx + dir * 18f, cy)
            path.lineTo(cx - dir * 20f, cy + 34f)
            strokePaint.color = Color.argb((a * 0.35f).toInt(), 7, 19, 36)
            strokePaint.strokeWidth = 8.5f
            canvas.drawPath(path, strokePaint)
            strokePaint.color = ColorUtils.setAlphaComponent(color, a)
            strokePaint.strokeWidth = 5.5f
            canvas.drawPath(path, strokePaint)
        }
    }

    private fun drawOpenCueHud(canvas: Canvas) {
        val cueState = logic.activeCue(LEAD_MS) ?: return
        val action = cueState.cue.action
        val cy = 455f
        val baseR = 96f
        val frac = (1f - (cueState.msUntilTarget.toFloat() / LEAD_MS)).coerceIn(0f, 1f)
        val approachR = baseR + (1f - frac) * 76f

        // Subtle glass backdrop inside translucent HorseJump-style timing ring
        paint.color = 0x4407162B
        canvas.drawCircle(CENTER_X, cy, baseR, paint)
        strokePaint.color = 0x7707162B
        strokePaint.strokeWidth = 9f
        canvas.drawCircle(CENTER_X, cy, baseR, strokePaint)

        // Shrinking approach indicator ring
        strokePaint.color = ColorUtils.setAlphaComponent(Color.WHITE, if (cueState.inActionWindow) 205 else 125)
        strokePaint.strokeWidth = if (cueState.inActionWindow) 5f else 3.5f
        canvas.drawCircle(CENTER_X, cy, approachR, strokePaint)

        ArcadeArt.drawArcRing(canvas, CENTER_X, cy, baseR, 8f, frac, 0x33FFFFFF, action.color)

        // Clean geometric motion cue symbol inside ring (no cartoon emoji bitmaps)
        val iconColor = if (cueState.inActionWindow) Color.WHITE else ColorUtils.setAlphaComponent(action.color, 235)
        drawActionIcon(canvas, action, CENTER_X, cy, iconColor, cueState.inActionWindow)

        // Compact sleek glass action prompt pill below timing ring; after a few of each move the icon is enough.
        if (!hints.show("coaster-move-$action", cueState.cue)) return
        val pillL = CENTER_X - 188f
        val pillR = CENTER_X + 188f
        val pillT = 582f
        val pillB = 640f
        ArcadeArt.drawGlassPill(
            canvas, pillL, pillT, pillR, pillB,
            22f, 0xCC0A1526.toInt(), action.color, if (cueState.inActionWindow) 3.5f else 2.5f,
        )
        val label = if (cueState.inActionWindow) "${action.headline} NOW!" else action.headline
        ArcadeArt.drawOutlinedText(
            canvas,
            label,
            CENTER_X,
            621f,
            27f,
            if (cueState.inActionWindow) Color.WHITE else action.color,
            outlineWidth = 3.5f,
        )
    }

    private fun drawActionIcon(canvas: Canvas, action: CoasterAction, cx: Float, cy: Float, color: Int, active: Boolean) {
        val bob = if (active) sin(logic.elapsedMs * 0.016f) * 5f else 0f
        strokePaint.color = color
        strokePaint.strokeWidth = if (active) 7f else 6f
        when (action) {
            CoasterAction.HANDS_UP -> {
                for (dx in floatArrayOf(-18f, 18f)) {
                    canvas.drawLine(cx + dx, cy + 26f + bob, cx + dx, cy - 22f + bob, strokePaint)
                    path.rewind()
                    path.moveTo(cx + dx - 12f, cy - 10f + bob)
                    path.lineTo(cx + dx, cy - 26f + bob)
                    path.lineTo(cx + dx + 12f, cy - 10f + bob)
                    canvas.drawPath(path, strokePaint)
                }
            }
            CoasterAction.LEAN_LEFT -> {
                path.rewind()
                path.moveTo(cx + 16f, cy - 28f)
                path.lineTo(cx - 18f, cy + bob)
                path.lineTo(cx + 16f, cy + 28f)
                canvas.drawPath(path, strokePaint)
            }
            CoasterAction.LEAN_RIGHT -> {
                path.rewind()
                path.moveTo(cx - 16f, cy - 28f)
                path.lineTo(cx + 18f, cy + bob)
                path.lineTo(cx - 16f, cy + 28f)
                canvas.drawPath(path, strokePaint)
            }
            CoasterAction.DUCK -> {
                for (dy in floatArrayOf(-16f, 6f)) {
                    path.rewind()
                    path.moveTo(cx - 26f, cy + dy + bob)
                    path.lineTo(cx, cy + dy + 22f + bob)
                    path.lineTo(cx + 26f, cy + dy + bob)
                    canvas.drawPath(path, strokePaint)
                }
            }
        }
    }

    private fun drawCoasterCarBar(canvas: Canvas) {
        val barCx = 950f
        val surging = logic.thrillZoom > 0.015f || feverActive

        canvas.withSave {
            translate(barCx, GameSpace.HEIGHT)
            rotate(logic.cameraTilt * 0.55f)

            // Aerodynamic steel coaster car cowling (smooth metallic shader, no comic black border)
            path.rewind()
            path.moveTo(-385f, 10f)
            path.quadTo(-320f, -84f, -150f, -92f)
            path.lineTo(150f, -92f)
            path.quadTo(320f, -84f, 385f, 10f)
            path.close()

            withSave {
                translate(0f, -4f)
                paint.color = 0x33040A14
                drawPath(path, paint)
            }
            paint.shader = carCowlShader
            drawPath(path, paint)
            paint.shader = null

            // Subtle sky reflection across top edge of fiberglass car hood
            strokePaint.color = 0x44BAE6FD
            strokePaint.strokeWidth = 2.5f
            drawLine(-142f, -90f, 142f, -90f, strokePaint)

            // Brushed deep-crimson trim strip + machined dome rivets
            strokePaint.color = if (surging) 0xFFB45309.toInt() else 0xFF991B1B.toInt()
            strokePaint.strokeWidth = 5.5f
            drawLine(-245f, -58f, 245f, -58f, strokePaint)
            strokePaint.color = 0x55FCA5A5
            strokePaint.strokeWidth = 1.6f
            drawLine(-242f, -60f, 242f, -60f, strokePaint)

            paint.color = 0xAA94A3B8.toInt()
            for (rx in intArrayOf(-210, -105, 105, 210)) {
                drawCircle(rx.toFloat(), -58f, 3f, paint)
            }

            // Brushed tubular steel restraint lap bar
            rect.set(-204f, -36f, 204f, -16f)
            paint.shader = lapBarShader
            drawRoundRect(rect, 10f, 10f, paint)
            paint.shader = null

            // Matte charcoal knurled rubber handgrips at lap bar ends
            paint.color = 0xFF0F172A.toInt()
            rect.set(-228f, -40f, -190f, -12f)
            drawRoundRect(rect, 8f, 8f, paint)
            rect.set(190f, -40f, 228f, -12f)
            drawRoundRect(rect, 8f, 8f, paint)

            strokePaint.color = 0x44475569
            strokePaint.strokeWidth = 1.5f
            for (step in -220..-196 step 6) {
                drawLine(step.toFloat(), -37f, step.toFloat(), -15f, strokePaint)
                drawLine(-step.toFloat(), -37f, -step.toFloat(), -15f, strokePaint)
            }

            // Flush dark-bezel P1 / P2 harness lock indicator LEDs
            for (slot in 0 until playerCount) {
                val offset = if (playerCount == 1) 0f else if (slot == 0) -66f else 66f
                val cleared = logic.isSlotClearedForCurrentCue(slot)
                val ledCol = if (cleared) 0xFF4ADE80.toInt() else Palette.player(slot)
                paint.color = 0xFF0F172A.toInt()
                drawCircle(offset, -62f, 18f, paint)
                paint.color = ledCol
                drawCircle(offset, -62f, 13f, paint)
                val badge = if (cleared) "✓" else "P${slot + 1}"
                ArcadeArt.drawOutlinedText(this, badge, offset, -56f, 16f, Color.WHITE, outlineWidth = 2.5f)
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
        ArcadeArt.drawGlassPill(canvas, left, top, right, bot, 26f, 0xCC0A1526.toInt(), border, 2.5f)

        val dialCx = left + 58f
        val dialCy = top + 56f
        val dialR = 38f
        paint.color = 0xAA0B172A.toInt()
        canvas.drawCircle(dialCx, dialCy, dialR, paint)
        strokePaint.color = 0x44FFFFFF
        strokePaint.strokeWidth = 5.5f
        canvas.drawArc(dialCx - dialR + 6f, dialCy - dialR + 6f, dialCx + dialR - 6f, dialCy + dialR - 6f, 150f, 240f, false, strokePaint)

        val g = logic.gForceTenths
        val gSweep = (((g - 10f) / 32f).coerceIn(0.08f, 1f)) * 240f
        strokePaint.color = border
        strokePaint.strokeWidth = 6f
        canvas.drawArc(dialCx - dialR + 6f, dialCy - dialR + 6f, dialCx + dialR - 6f, dialCy + dialR - 6f, 150f, gSweep, false, strokePaint)

        ArcadeArt.drawOutlinedText(canvas, "${g / 10}.${g % 10}G", dialCx, dialCy + 7f, 18f, Color.WHITE, outlineWidth = 3f)

        strokePaint.color = ColorUtils.setAlphaComponent(0xFFFED7AA.toInt(), 170)
        strokePaint.strokeWidth = 2f
        canvas.drawCircle(dialCx, dialCy, dialR, strokePaint)

        val tx = left + 108f
        val rx = right - 18f

        ArcadeArt.drawOutlinedText(
            canvas,
            "COASTER DECK",
            tx,
            top + 36f,
            21f,
            border,
            Paint.Align.LEFT,
            outlineWidth = 3f,
        )

        val badgeText = if (feverActive) "THRILL ×${logic.streak}" else "${logic.cuesCleared} MOVES"
        val badgeColor = if (feverActive) 0xFFFACC15.toInt() else 0xFFFED7AA.toInt()
        ArcadeArt.drawOutlinedText(canvas, badgeText, rx, top + 36f, 19f, badgeColor, Paint.Align.RIGHT, outlineWidth = 3f)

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

        val statLabel = if (playerCount > 1) "DBL ${logic.doubleThrills}" else "PERF ${logic.perfectCues}"
        ArcadeArt.drawOutlinedText(
            canvas,
            statLabel,
            rx,
            top + 68f,
            18f,
            0xFFFACC15.toInt(),
            Paint.Align.RIGHT,
            outlineWidth = 3f,
        )

        val barTop = top + 84f
        val barBot = top + 96f
        paint.color = 0x77030A14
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

    companion object {
        const val VIDEO_ASSET = "pov_adventures/coaster_rush.mp4"
        private const val CENTER_X = GameSpace.WIDTH / 2f
        private const val TRACKING_GRACE_MS = 1_500L
        private const val LEAD_MS = 2_400L
    }
}
