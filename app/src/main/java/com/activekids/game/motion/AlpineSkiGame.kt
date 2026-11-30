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
import com.activekids.game.ParticleStyle
import com.activekids.game.difficultyFor
import com.activekids.settings.AppSettings
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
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
    override val feverPillLabel: String? = null
    override val countdownCaption = "Lean to carve gates • Crouch to speed tuck • Jump off snow ramps!"

    private val assets = AlpineSkiAssets.load(context)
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
        0f, 0f, 0f, 440f,
        0xFF0284C7.toInt(), 0xFFBAE6FD.toInt(), Shader.TileMode.CLAMP,
    )
    private val snowFallback = LinearGradient(
        0f, 420f, 0f, GameSpace.HEIGHT,
        0xFFF8FAFC.toInt(), 0xFFCBD5E1.toInt(), Shader.TileMode.CLAMP,
    )
    private val topScrim = LinearGradient(
        0f, 0f, 0f, 140f,
        0x88071324.toInt(), Color.TRANSPARENT, Shader.TileMode.CLAMP,
    )

    override val mistakes get() = logic.collisions
    override val playerMistakes get() = mapOf(0 to logic.collisions)
    override val streak get() = logic.streak
    override val feverActive get() = logic.streak >= 4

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
        val skiX = CENTER_X + logic.skierX * 390f

        if (logic.didJumpThisStep) {
            cue(SoundFx.Sfx.WHOOSH)
            fx.burst(skiX, 920f, ParticleStyle.SPARKLE, 16, Color.WHITE, 340f, 12f, 420L)
        }

        for (ev in logic.events) {
            when (ev.type) {
                SkiEventType.BIG_AIR -> {
                    cue(SoundFx.Sfx.SKI_BIG_AIR)
                    cue(SoundFx.Sfx.PERFECT)
                    fx.confettiShower(GameSpace.WIDTH, 18)
                    fx.burst(skiX, 820f, ParticleStyle.SPARKLE, 20, 0xFFFACC15.toInt(), 420f, 15f, 520L)
                    fx.popup("BIG AIR! +${ev.points}", CENTER_X, 250f, 0xFFFACC15.toInt(), 60f, 950L)
                }
                SkiEventType.TUCK_BOOST -> {
                    cue(SoundFx.Sfx.POWERUP)
                    cue(SoundFx.Sfx.SKI_CARVE)
                    fx.confettiShower(GameSpace.WIDTH, 14)
                    fx.popup("TURBO TUCK! +${ev.points}", CENTER_X, 250f, 0xFF38BDF8.toInt(), 56f, 920L)
                }
                SkiEventType.GATE_TIGHT -> {
                    cue(SoundFx.Sfx.SKI_CARVE)
                    cue(SoundFx.Sfx.PERFECT)
                    fx.confettiShower(GameSpace.WIDTH, 14)
                    fx.popup("TIGHT CARVE! +${ev.points}", CENTER_X, 250f, 0xFFFACC15.toInt(), 56f, 920L)
                }
                SkiEventType.GATE_CLEARED -> {
                    cue(SoundFx.Sfx.SKI_CARVE)
                    fx.burst(skiX, 830f, ParticleStyle.SPARKLE, 16, 0xFFBAE6FD.toInt(), 300f, 12f, 460L)
                    fx.popup("CARVE! +${ev.points}", CENTER_X, 250f, 0xFF4ADE80.toInt(), 52f, 820L)
                }
                SkiEventType.HAZARD_HIT -> {
                    cue(SoundFx.Sfx.SKI_WIPEOUT)
                    fx.shake(18f, 300L)
                    fx.flash(0xFFEF4444.toInt(), 80, 220L)
                    fx.popup("WIPEOUT! -1 ♥", CENTER_X, 260f, 0xFFFCA5A5.toInt(), 58f, 1_050L)
                }
                SkiEventType.STREAK_MILESTONE -> {
                    cue(SoundFx.Sfx.FEVER)
                    fx.confettiShower(GameSpace.WIDTH, 24)
                    fx.popup("SLALOM STREAK ×${ev.streak}!", CENTER_X, 680f, 0xFFFFD166.toInt(), 52f, 1_100L)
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
        val jumpArc = if (logic.airborne) sin(logic.jumpProgress * PI.toFloat()).coerceIn(0f, 1f) else 0f
        val tilt = -logic.skierX * 5.2f
        val zoom = (if (logic.tucking || logic.tuckBoostMs > 0L) 1.045f else 1f) + jumpArc * 0.045f
        val drawn = videoPlayer?.drawFrame(canvas, videoDest, bitmapPaint, tiltDegrees = tilt, zoom = zoom) == true
        if (!drawn) {
            drawFallbackSlope(canvas, tilt)
        }

        drawAlpineAtmosphere(canvas)
        drawSkiFeatures(canvas)
        drawOlympicSkis(canvas, jumpArc)
        drawAlpineDeck(canvas)
    }

    override fun release() {
        videoPlayer?.release()
        videoPlayer = null
    }

    private fun drawAlpineAtmosphere(canvas: Canvas) {
        paint.shader = topScrim
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, 140f, paint)
        paint.shader = null

        // Peripheral snow-speed rush lines cleanly outside center slope action
        val highSpeed = logic.tucking || logic.tuckBoostMs > 0L || feverActive
        val windColor = if (logic.tuckBoostMs > 0L || feverActive) 0xFFFACC15.toInt() else 0xFF7DD3FC.toInt()
        val windAlpha = if (highSpeed) 140 else 58
        strokePaint.color = ColorUtils.setAlphaComponent(windColor, windAlpha)
        strokePaint.strokeWidth = if (highSpeed) 4.5f else 2.5f
        val phase = (logic.elapsedMs * (if (highSpeed) 0.0038f else 0.0020f)) % 1f
        for (i in 0 until 6) {
            val frac = (phase + i / 6f) % 1f
            val yStart = 210f + i * 116f
            val len = 36f + frac * 84f
            val xL = 24f + (1f - frac) * 165f
            canvas.drawLine(xL, yStart, xL + len * 0.55f, yStart + len * 0.25f, strokePaint)
            val xR = GameSpace.WIDTH - 24f - (1f - frac) * 165f
            canvas.drawLine(xR, yStart + 32f, xR - len * 0.55f, yStart + 32f + len * 0.25f, strokePaint)
        }

        // Edge-only boost glow & stumble vignette so POV slope footage remains crystal clear
        if (logic.tuckBoostMs > 0L) {
            val a = ((logic.tuckBoostMs / 750f) * 95f).toInt().coerceIn(0, 95)
            strokePaint.color = Color.argb(a, 56, 189, 248)
            strokePaint.strokeWidth = 26f
            rect.set(13f, 13f, GameSpace.WIDTH - 13f, GameSpace.HEIGHT - 13f)
            canvas.drawRect(rect, strokePaint)
        }
        if (logic.stumbleMs > 0L) {
            val a = ((logic.stumbleMs / 450f) * 145f).toInt().coerceIn(0, 145)
            strokePaint.color = Color.argb(a, 239, 68, 68)
            strokePaint.strokeWidth = 34f
            rect.set(17f, 17f, GameSpace.WIDTH - 17f, GameSpace.HEIGHT - 17f)
            canvas.drawRect(rect, strokePaint)
        }
    }

    private fun drawSkiFeatures(canvas: Canvas) {
        for (item in logic.features.sortedBy { it.progress }) {
            val p = item.progress.coerceIn(0f, 1f)
            val depth = 0.20f + 0.80f * (p * p)
            val sx = CENTER_X + (item.x - logic.skierX * 0.35f) * 650f * depth
            val sy = 430f + depth * 450f

            when (item.kind) {
                SkiFeatureKind.SLALOM_GATE -> {
                    val gateHalfW = 54f + 142f * depth
                    val poleH = 48f + 132f * depth
                    val gateColor = if (item.id % 2 == 0) 0xFFEF4444.toInt() else 0xFF2563EB.toInt()

                    // Soft target snow corridor highlight between gate poles
                    paint.color = ColorUtils.setAlphaComponent(gateColor, 48)
                    rect.set(sx - gateHalfW + 8f, sy - 10f * depth, sx + gateHalfW - 8f, sy + 8f * depth)
                    canvas.drawRoundRect(rect, 8f, 8f, paint)

                    // Dark snow base shadows beneath both poles
                    paint.color = 0x77071324
                    canvas.drawOval(sx - gateHalfW - 14f * depth, sy - 5f * depth, sx - gateHalfW + 14f * depth, sy + 7f * depth, paint)
                    canvas.drawOval(sx + gateHalfW - 14f * depth, sy - 5f * depth, sx + gateHalfW + 14f * depth, sy + 7f * depth, paint)

                    // Bold dark-outlined twin Olympic slalom poles
                    strokePaint.color = 0xFF0A1426.toInt()
                    strokePaint.strokeWidth = 10f + 10f * depth
                    canvas.drawLine(sx - gateHalfW, sy, sx - gateHalfW, sy - poleH, strokePaint)
                    canvas.drawLine(sx + gateHalfW, sy, sx + gateHalfW, sy - poleH, strokePaint)

                    strokePaint.color = gateColor
                    strokePaint.strokeWidth = 5f + 7f * depth
                    canvas.drawLine(sx - gateHalfW, sy, sx - gateHalfW, sy - poleH, strokePaint)
                    canvas.drawLine(sx + gateHalfW, sy, sx + gateHalfW, sy - poleH, strokePaint)

                    // Crisp dark-bordered top slalom racing banner
                    val banTop = sy - poleH
                    val banBot = banTop + 20f + 22f * depth
                    rect.set(sx - gateHalfW, banTop, sx + gateHalfW, banBot)
                    paint.color = 0xFF0A1426.toInt()
                    canvas.drawRoundRect(rect, 9f, 9f, paint)
                    rect.inset(3f, 3f)
                    paint.color = gateColor
                    canvas.drawRoundRect(rect, 6f, 6f, paint)

                    // Racing white stripe & triangular pennant flag on left gate pole
                    paint.color = Color.argb(215, 255, 255, 255)
                    rect.set(sx - gateHalfW * 0.45f, banTop + 6f, sx + gateHalfW * 0.45f, banTop + 10f + 4f * depth)
                    canvas.drawRoundRect(rect, 3f, 3f, paint)

                    assets.flag?.let { flagBmp ->
                        if (depth > 0.32f) {
                            val fs = 22f + 22f * depth
                            spriteRect.set(sx - gateHalfW - fs * 0.2f, banTop - fs * 0.72f, sx - gateHalfW + fs * 0.8f, banTop + fs * 0.28f)
                            canvas.drawBitmap(flagBmp, null, spriteRect, bitmapPaint)
                        }
                    }
                }
                SkiFeatureKind.TUCK_ZONE -> {
                    val archW = 155f + 275f * depth
                    val archTop = sy - 118f * depth
                    val archBot = sy + 24f

                    // Dark ground stanchions
                    paint.color = 0xFF0A1426.toInt()
                    canvas.drawOval(sx - archW * 0.5f - 18f * depth, sy - 6f * depth, sx - archW * 0.5f + 18f * depth, sy + 8f * depth, paint)
                    canvas.drawOval(sx + archW * 0.5f - 18f * depth, sy - 6f * depth, sx + archW * 0.5f + 18f * depth, sy + 8f * depth, paint)

                    // Bold dark-outlined World-Cup Aero Speed Arch
                    strokePaint.color = 0xCC0A1426.toInt()
                    strokePaint.strokeWidth = 14f + 11f * depth
                    canvas.drawArc(sx - archW * 0.5f, archTop, sx + archW * 0.5f, archBot, 180f, 180f, false, strokePaint)
                    strokePaint.color = 0xFF0284C7.toInt()
                    strokePaint.strokeWidth = 8f + 7f * depth
                    canvas.drawArc(sx - archW * 0.5f, archTop, sx + archW * 0.5f, archBot, 180f, 180f, false, strokePaint)
                    strokePaint.color = 0xFF7DD3FC.toInt()
                    strokePaint.strokeWidth = 3f + 3f * depth
                    canvas.drawArc(sx - archW * 0.44f, archTop + 8f * depth, sx + archW * 0.44f, archBot, 188f, 164f, false, strokePaint)

                    // 3D Snowflake apex badge
                    assets.snowflake?.let { snowBmp ->
                        val ss = 24f + 28f * depth
                        spriteRect.set(sx - ss, archTop - ss * 0.9f, sx + ss, archTop + ss * 1.1f)
                        canvas.drawBitmap(snowBmp, null, spriteRect, bitmapPaint)
                    }

                    if (p > 0.42f) {
                        ArcadeArt.drawGlassPill(canvas, CENTER_X - 182f, 326f, CENTER_X + 182f, 384f, 22f, 0xDF071526.toInt(), 0xFF38BDF8.toInt(), 3f)
                        drawDisplayText(canvas, "⬇ SPEED TUCK!", CENTER_X, 366f, 30f, 0xFF7DD3FC.toInt(), outlineWidth = 4f)
                    }
                }
                SkiFeatureKind.SNOW_RAMP -> {
                    val w = 135f + 250f * depth
                    val h = 28f + 62f * depth

                    // Sculpted 3D perspective kicker ramp wedge
                    path.rewind()
                    path.moveTo(sx - w * 0.52f, sy)
                    path.lineTo(sx - w * 0.40f, sy - h)
                    path.lineTo(sx + w * 0.40f, sy - h)
                    path.lineTo(sx + w * 0.52f, sy)
                    path.close()

                    strokePaint.color = 0xFF0A1426.toInt()
                    strokePaint.strokeWidth = 7f
                    canvas.drawPath(path, strokePaint)
                    paint.color = 0xFFBAE6FD.toInt()
                    canvas.drawPath(path, paint)

                    // Bright gold takeoff lip across ramp crest
                    rect.set(sx - w * 0.42f, sy - h - 5f, sx + w * 0.42f, sy - h + 11f)
                    paint.color = 0xFFFACC15.toInt()
                    canvas.drawRoundRect(rect, 5f, 5f, paint)

                    // Floating golden launch trophy / sparkle above ramp crest
                    assets.trophy?.let { trophyBmp ->
                        val ts = 22f + 24f * depth
                        val bob = sin(logic.elapsedMs * 0.01f) * 6f
                        spriteRect.set(sx - ts, sy - h - ts * 2.1f + bob, sx + ts, sy - h - ts * 0.1f + bob)
                        canvas.drawBitmap(trophyBmp, null, spriteRect, bitmapPaint)
                    }

                    if (p > 0.42f) {
                        ArcadeArt.drawGlassPill(canvas, CENTER_X - 182f, 326f, CENTER_X + 182f, 384f, 22f, 0xDF071526.toInt(), 0xFFFACC15.toInt(), 3f)
                        drawDisplayText(canvas, "⬆ JUMP RAMP!", CENTER_X, 366f, 30f, 0xFFFACC15.toInt(), outlineWidth = 4f)
                    }
                }
                SkiFeatureKind.ICE_HAZARD -> {
                    val r = 28f + 78f * depth
                    // Grounded dark snow drop-shadow oval
                    paint.color = 0x88071324.toInt()
                    canvas.drawOval(sx - r * 0.90f, sy - r * 0.20f, sx + r * 0.90f, sy + r * 0.28f, paint)

                    // Grounded pulsing red warning zone ellipse on snow beneath tree/rock
                    if (p > 0.34f) {
                        val pulse = 0.92f + 0.12f * sin(logic.elapsedMs * 0.016f + item.id)
                        strokePaint.color = 0xD8EF4444.toInt()
                        strokePaint.strokeWidth = 3.5f + 4.5f * depth
                        canvas.drawOval(
                            sx - r * 1.05f * pulse,
                            sy - r * 0.28f * pulse,
                            sx + r * 1.05f * pulse,
                            sy + r * 0.32f * pulse,
                            strokePaint,
                        )
                    }

                    val hazardBmp = if (item.id % 2 == 0) assets.pineTree else assets.rock
                    if (hazardBmp != null) {
                        val hs = r * 1.05f
                        spriteRect.set(sx - hs, sy - hs * 1.65f, sx + hs, sy + hs * 0.20f)
                        canvas.drawBitmap(hazardBmp, null, spriteRect, bitmapPaint)
                    } else {
                        paint.color = 0xFF475569.toInt()
                        canvas.drawCircle(sx, sy - r * 0.4f, r, paint)
                        paint.color = Color.WHITE
                        canvas.drawCircle(sx - r * 0.2f, sy - r * 0.72f, r * 0.45f, paint)
                    }
                }
            }
        }
    }

    private fun drawOlympicSkis(canvas: Canvas, jumpArc: Float) {
        val sx = CENTER_X + logic.skierX * 390f
        val sy = GameSpace.HEIGHT - 20f - jumpArc * 84f
        val carveTilt = logic.skierX * 22f
        val carvingHard = abs(logic.skierX) > 0.08f && !logic.airborne
        val boosted = logic.airborne || logic.tuckBoostMs > 0L || feverActive

        // Dynamic snow powder plumes kicking out on hard carve edges
        if (carvingHard) {
            val sprayDir = if (logic.skierX > 0f) -1f else 1f
            val intensity = abs(logic.skierX).coerceIn(0.2f, 1f)
            for (k in 0 until 5) {
                val frac = ((logic.elapsedMs * 0.0045f + k * 0.2f) % 1f)
                val px = sx + sprayDir * (45f + frac * 115f * intensity)
                val py = sy - 18f - sin(frac * PI.toFloat()) * 42f - k * 8f
                val size = 24f + frac * 34f
                val snowBmp = assets.fxSnow
                if (snowBmp != null) {
                    bitmapPaint.alpha = ((1f - frac) * 195f).toInt().coerceIn(0, 200)
                    spriteRect.set(px - size, py - size, px + size, py + size)
                    canvas.drawBitmap(snowBmp, null, spriteRect, bitmapPaint)
                    bitmapPaint.alpha = 255
                } else {
                    paint.color = Color.argb(((1f - frac) * 185f).toInt().coerceIn(0, 200), 224, 242, 254)
                    canvas.drawCircle(px, py, size * 0.55f, paint)
                }
            }
        }

        // Ground shadow shrinking underneath skis while jumping
        if (jumpArc > 0.02f) {
            val shadowY = GameSpace.HEIGHT - 16f
            val alpha = ((1f - jumpArc * 0.55f) * 110f).toInt().coerceIn(30, 120)
            paint.color = Color.argb(alpha, 7, 19, 36)
            canvas.drawOval(sx - 110f, shadowY - 22f, sx + 110f, shadowY + 14f, paint)
        }

        // Twin-tip sculpted Olympic skis
        val skiColor = when {
            boosted -> 0xFFF59E0B.toInt()
            logic.tucking -> 0xFF06B6D4.toInt()
            else -> 0xFFEF4444.toInt()
        }
        val trimColor = if (boosted) 0xFFFEF08A.toInt() else Color.WHITE

        for (side in -1..1 step 2) {
            val px = sx + side * 66f
            canvas.withSave {
                translate(px, sy)
                rotate(carveTilt)

                // Dark metallic edge outline so skis stay sharp on pure white snow
                rect.set(-22f, -162f, 22f, 34f)
                paint.color = 0xFF0A1426.toInt()
                drawRoundRect(rect, 22f, 22f, paint)

                // Main sculpted ski body
                rect.set(-18f, -158f, 18f, 30f)
                paint.color = skiColor
                drawRoundRect(rect, 18f, 18f, paint)

                // Racing center chevron stripe
                rect.set(-7f, -144f, 7f, -92f)
                paint.color = trimColor
                drawRoundRect(rect, 6f, 6f, paint)

                // Crisp steel edge glints
                strokePaint.color = 0xFFE2E8F0.toInt()
                strokePaint.strokeWidth = 2.5f
                drawLine(-17f, -135f, -17f, 16f, strokePaint)
                drawLine(17f, -135f, 17f, 16f, strokePaint)

                // Ski binding pod near bottom
                rect.set(-14f, -34f, 14f, 4f)
                paint.color = 0xFF1E293B.toInt()
                drawRoundRect(rect, 6f, 6f, paint)
            }
        }
    }

    private fun drawAlpineDeck(canvas: Canvas) {
        val left = 1348f
        val top = 936f
        val right = 1894f
        val bot = 1054f
        val boosted = logic.tucking || logic.tuckBoostMs > 0L || logic.airborne || feverActive
        val border = when {
            logic.airborne || feverActive -> 0xFFFACC15.toInt()
            logic.tucking || logic.tuckBoostMs > 0L -> 0xFF38BDF8.toInt()
            else -> 0xFF60A5FA.toInt()
        }
        ArcadeArt.drawGlassPill(canvas, left, top, right, bot, 26f, 0xE2071526.toInt(), border, 3f)

        // Left Carve & Posture Dial
        val dialCx = left + 62f
        val dialCy = top + 59f
        val dialR = 40f
        paint.color = 0xFF0B172A.toInt()
        canvas.drawCircle(dialCx, dialCy, dialR, paint)
        strokePaint.color = 0x44FFFFFF
        strokePaint.strokeWidth = 6f
        canvas.drawArc(dialCx - dialR + 6f, dialCy - dialR + 6f, dialCx + dialR - 6f, dialCy + dialR - 6f, 195f, 150f, false, strokePaint)

        // Sweeping carve angle arc indicator
        val sweep = (logic.skierX * 70f).coerceIn(-70f, 70f)
        strokePaint.color = border
        strokePaint.strokeWidth = 6.5f
        canvas.drawArc(dialCx - dialR + 6f, dialCy - dialR + 6f, dialCx + dialR - 6f, dialCy + dialR - 6f, 270f, sweep, false, strokePaint)

        // Center posture indicator inside dial
        val stateLabel = when {
            logic.airborne -> "AIR!"
            logic.tucking -> "TUCK"
            else -> "${(abs(logic.skierX) * 45f).toInt()}°"
        }
        drawDisplayText(canvas, stateLabel, dialCx, dialCy + 14f, 18f, Color.WHITE, outlineWidth = 3f)

        strokePaint.color = 0xFF93C5FD.toInt()
        strokePaint.strokeWidth = 3f
        canvas.drawCircle(dialCx, dialCy, dialR, strokePaint)

        // Right Telemetry Block
        val tx = left + 118f
        val rx = right - 20f

        drawDisplayText(
            canvas,
            "ALPINE DECK",
            tx,
            top + 38f,
            22f,
            border,
            Paint.Align.LEFT,
            outlineWidth = 3.5f,
        )

        val badgeText = if (feverActive) "POWDER ×${logic.streak}" else "${logic.gatesCleared} GATES"
        val badgeColor = if (feverActive) 0xFFFACC15.toInt() else 0xFFBAE6FD.toInt()
        drawDisplayText(canvas, badgeText, rx, top + 38f, 20f, badgeColor, Paint.Align.RIGHT, outlineWidth = 3f)

        ArcadeArt.drawOutlinedText(
            canvas,
            "${logic.speedKmh} KM/H  ·  ${logic.verticalDropM}M",
            tx,
            top + 70f,
            19f,
            Color.WHITE,
            Paint.Align.LEFT,
            outlineWidth = 3f,
        )

        assets.trophy?.let { trophyBmp ->
            spriteRect.set(rx - 58f, top + 49f, rx - 30f, top + 77f)
            canvas.drawBitmap(trophyBmp, null, spriteRect, bitmapPaint)
        }
        ArcadeArt.drawOutlinedText(
            canvas,
            "${logic.tricksLanded}",
            rx,
            top + 70f,
            20f,
            0xFFFACC15.toInt(),
            Paint.Align.RIGHT,
            outlineWidth = 3f,
        )

        // Speedometer Fill Bar along bottom
        val barTop = top + 86f
        val barBot = top + 98f
        paint.color = 0x88030A14.toInt()
        rect.set(tx, barTop, rx, barBot)
        canvas.drawRoundRect(rect, 6f, 6f, paint)
        val fillFrac = (logic.speedKmh / 128f).coerceIn(0.18f, 1f)
        paint.color = if (boosted) 0xFFFACC15.toInt() else 0xFF38BDF8.toInt()
        rect.set(tx, barTop, tx + (rx - tx) * fillFrac, barBot)
        canvas.drawRoundRect(rect, 6f, 6f, paint)
    }

    private fun drawFallbackSlope(canvas: Canvas, tilt: Float) {
        canvas.withSave {
            rotate(tilt, CENTER_X, 500f)
            paint.shader = skyFallback
            drawRect(-200f, -200f, GameSpace.WIDTH + 200f, 440f, paint)
            paint.shader = snowFallback
            drawRect(-200f, 420f, GameSpace.WIDTH + 200f, GameSpace.HEIGHT + 200f, paint)
            paint.shader = null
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
        const val VIDEO_ASSET = "pov_adventures/alpine_ski.mp4"
        private const val CENTER_X = GameSpace.WIDTH / 2f
        private const val TRACKING_GRACE_MS = 1_500L
    }
}
