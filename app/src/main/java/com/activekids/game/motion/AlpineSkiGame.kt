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
import com.activekids.game.ParticleStyle
import com.activekids.game.difficultyFor
import com.activekids.settings.AppSettings
import kotlin.math.PI
import kotlin.math.abs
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
    override val countdownCaption = "Lean through gates. Jump at the ramps."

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
    private val skiBodyShader = LinearGradient(
        -20f, 0f, 20f, 0f,
        intArrayOf(0xFF1E293B.toInt(), 0xFF475569.toInt(), 0xFF334155.toInt(), 0xFF0F172A.toInt()),
        floatArrayOf(0f, 0.35f, 0.70f, 1f),
        Shader.TileMode.CLAMP,
    )
    private val skiBoostShader = LinearGradient(
        -20f, 0f, 20f, 0f,
        intArrayOf(0xFF92400E.toInt(), 0xFFF59E0B.toInt(), 0xFFFEF08A.toInt(), 0xFF92400E.toInt()),
        floatArrayOf(0f, 0.38f, 0.65f, 1f),
        Shader.TileMode.CLAMP,
    )
    private val snowRampShader = LinearGradient(
        0f, -100f, 0f, 0f,
        intArrayOf(0xFFF8FAFC.toInt(), 0xFFE2E8F0.toInt(), 0xFF94A3B8.toInt()),
        floatArrayOf(0f, 0.38f, 1f),
        Shader.TileMode.CLAMP,
    )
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
    /** Fruit Punch-style see-through footage under a cool navy, strong enough to tame bright snow wash, so the skeleton stands out. */
    private val stage = SeeThroughStage(settings.sceneryOpacityPercent, tint = 0x0A1424, topAlpha = 0x60, bottomAlpha = 0xA0, edgeAlpha = 0x90)
    private val topScrim = LinearGradient(
        0f, 0f, 0f, 145f,
        0x88071324.toInt(), Color.TRANSPARENT, Shader.TileMode.CLAMP,
    )
    private val botScrim = LinearGradient(
        0f, 825f, 0f, GameSpace.HEIGHT,
        Color.TRANSPARENT, 0xA8071324.toInt(), Shader.TileMode.CLAMP,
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
            fx.burst(skiX, 920f, ParticleStyle.SPARKLE, 14, Color.WHITE, 320f, 11f, 400L)
        }

        for (ev in logic.events) {
            when (ev.type) {
                SkiEventType.BIG_AIR -> {
                    cue(SoundFx.Sfx.SKI_BIG_AIR)
                    cue(SoundFx.Sfx.PERFECT)
                    fx.confettiShower(GameSpace.WIDTH, 16)
                    fx.burst(skiX, 820f, ParticleStyle.SPARKLE, 18, 0xFFFACC15.toInt(), 400f, 14f, 500L)
                    fx.popup("BIG AIR! +${ev.points}", CENTER_X, 250f, 0xFFFACC15.toInt(), 58f, 950L)
                }
                SkiEventType.TUCK_BOOST -> {
                    cue(SoundFx.Sfx.POWERUP)
                    cue(SoundFx.Sfx.SKI_CARVE)
                    fx.confettiShower(GameSpace.WIDTH, 12)
                    fx.popup("TURBO TUCK! +${ev.points}", CENTER_X, 250f, 0xFF38BDF8.toInt(), 54f, 920L)
                }
                SkiEventType.GATE_TIGHT -> {
                    cue(SoundFx.Sfx.SKI_CARVE)
                    cue(SoundFx.Sfx.PERFECT)
                    fx.confettiShower(GameSpace.WIDTH, 12)
                    fx.popup("TIGHT CARVE! +${ev.points}", CENTER_X, 250f, 0xFFFACC15.toInt(), 54f, 920L)
                }
                SkiEventType.GATE_CLEARED -> {
                    cue(SoundFx.Sfx.SKI_CARVE)
                    fx.burst(skiX, 830f, ParticleStyle.SPARKLE, 14, 0xFFBAE6FD.toInt(), 280f, 11f, 440L)
                    fx.popup("CARVE! +${ev.points}", CENTER_X, 250f, 0xFF4ADE80.toInt(), 50f, 820L)
                }
                SkiEventType.HAZARD_HIT -> {
                    cue(SoundFx.Sfx.SKI_WIPEOUT)
                    fx.shake(18f, 300L)
                    fx.flash(0xFFEF4444.toInt(), 65, 220L)
                    fx.popup("WIPEOUT!", CENTER_X, 260f, 0xFFFCA5A5.toInt(), 56f, 1_050L)
                }
                SkiEventType.STREAK_MILESTONE -> {
                    cue(SoundFx.Sfx.FEVER)
                    fx.confettiShower(GameSpace.WIDTH, 22)
                    fx.popup("SLALOM STREAK ×${ev.streak}!", CENTER_X, 680f, 0xFFFFD166.toInt(), 50f, 1_100L)
                }
                SkiEventType.HEART_RECOVERED -> {
                    cue(SoundFx.Sfx.POWERUP)
                    fx.popup("CLEAN RUN!", 1560f, 175f, 0xFF4ADE80.toInt(), 44f, 1_200L)
                }
            }
        }
        return gained > 0
    }

    override fun drawPlay(canvas: Canvas) {
        val jumpArc = if (logic.airborne) sin(logic.jumpProgress * PI.toFloat()).coerceIn(0f, 1f) else 0f
        val tilt = -logic.skierX * 5.2f
        val zoom = (if (logic.tucking || logic.tuckBoostMs > 0L) 1.045f else 1f) + jumpArc * 0.045f
        stage.scenery(canvas) {
            val drawn = videoPlayer?.drawFrame(canvas, videoDest, bitmapPaint, tiltDegrees = tilt, zoom = zoom) == true
            if (!drawn) {
                drawFallbackSlope(canvas, tilt)
            }
        }
        stage.shade(canvas)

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
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, 145f, paint)
        paint.shader = botScrim
        canvas.drawRect(0f, 825f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        paint.shader = null

        // Edge-only speed & stumble vignettes keeping real POV alpine slope sharp
        if (logic.tuckBoostMs > 0L) {
            val a = ((logic.tuckBoostMs / 750f) * 70f).toInt().coerceIn(0, 70)
            strokePaint.color = Color.argb(a, 56, 189, 248)
            strokePaint.strokeWidth = 22f
            rect.set(11f, 11f, GameSpace.WIDTH - 11f, GameSpace.HEIGHT - 11f)
            canvas.drawRect(rect, strokePaint)
        }
        if (logic.stumbleMs > 0L) {
            val a = ((logic.stumbleMs / 450f) * 115f).toInt().coerceIn(0, 115)
            strokePaint.color = Color.argb(a, 239, 68, 68)
            strokePaint.strokeWidth = 28f
            rect.set(14f, 14f, GameSpace.WIDTH - 14f, GameSpace.HEIGHT - 14f)
            canvas.drawRect(rect, strokePaint)
        }
    }

    private fun drawSkiFeatures(canvas: Canvas) {
        for (item in logic.features.sortedBy { it.progress }) {
            val p = item.progress.coerceIn(0f, 1f)
            val depth = 0.20f + 0.80f * (p * p)
            val sx = CENTER_X + (item.x - logic.skierX * 0.35f) * 650f * depth
            val sy = 430f + depth * 450f
            val alpha = (155 + (p * 100).toInt()).coerceIn(155, 255)

            when (item.kind) {
                SkiFeatureKind.SLALOM_GATE -> {
                    val gateHalfW = 54f + 142f * depth
                    val poleH = 48f + 132f * depth
                    val gateColor = if (item.id % 2 == 0) 0xFFDC2626.toInt() else 0xFF1D4ED8.toInt()

                    // Cool-blue angled cast shadows falling diagonally across snow slope
                    strokePaint.color = Color.argb((alpha * 0.30f).toInt(), 30, 58, 95)
                    strokePaint.strokeWidth = 4f + 4f * depth
                    canvas.drawLine(sx - gateHalfW, sy, sx - gateHalfW + 38f * depth, sy + 18f * depth, strokePaint)
                    canvas.drawLine(sx + gateHalfW, sy, sx + gateHalfW + 38f * depth, sy + 18f * depth, strokePaint)

                    // Slender shaded polycarbonate slalom poles
                    val poleW = 4.5f + 5.5f * depth
                    for (side in -1..1 step 2) {
                        val px = sx + side * gateHalfW
                        strokePaint.color = ColorUtils.setAlphaComponent(gateColor, alpha)
                        strokePaint.strokeWidth = poleW
                        canvas.drawLine(px, sy, px, sy - poleH, strokePaint)
                        strokePaint.color = Color.argb((alpha * 0.48f).toInt(), 248, 250, 252)
                        strokePaint.strokeWidth = 1.4f + depth
                        canvas.drawLine(px - poleW * 0.28f, sy, px - poleW * 0.28f, sy - poleH, strokePaint)
                    }

                    // Wind-fluttered convex nylon World-Cup slalom gate banner with white stripe
                    val banTop = sy - poleH
                    val banH = 20f + 22f * depth
                    val ripple = sin(logic.elapsedMs * 0.008f + item.id) * (2.5f + 3f * depth)
                    path.rewind()
                    path.moveTo(sx - gateHalfW, banTop)
                    path.lineTo(sx + gateHalfW, banTop + ripple)
                    path.lineTo(sx + gateHalfW, banTop + banH + ripple)
                    path.lineTo(sx - gateHalfW, banTop + banH)
                    path.close()
                    paint.color = ColorUtils.setAlphaComponent(gateColor, (alpha * 0.92f).toInt())
                    canvas.drawPath(path, paint)

                    // Subtle fold highlight & matte white center band
                    paint.color = Color.argb((alpha * 0.85f).toInt(), 248, 250, 252)
                    rect.set(sx - gateHalfW * 0.88f, banTop + banH * 0.36f, sx + gateHalfW * 0.88f, banTop + banH * 0.56f)
                    canvas.drawRoundRect(rect, 2f, 2f, paint)
                }
                SkiFeatureKind.TUCK_ZONE -> {
                    val archW = 155f + 275f * depth
                    val archTop = sy - 118f * depth
                    val archBot = sy + 24f

                    // Grounded cool-blue snow shadows at stanchion bases
                    paint.color = Color.argb((alpha * 0.32f).toInt(), 30, 58, 95)
                    canvas.drawOval(sx - archW * 0.5f - 16f * depth, sy - 4f * depth, sx - archW * 0.5f + 24f * depth, sy + 9f * depth, paint)
                    canvas.drawOval(sx + archW * 0.5f - 16f * depth, sy - 4f * depth, sx + archW * 0.5f + 24f * depth, sy + 9f * depth, paint)

                    // Brushed slate steel structural arch + alpine blue banner sleeve
                    strokePaint.color = Color.argb((alpha * 0.88f).toInt(), 30, 41, 59)
                    strokePaint.strokeWidth = 10f + 8f * depth
                    canvas.drawArc(sx - archW * 0.5f, archTop, sx + archW * 0.5f, archBot, 180f, 180f, false, strokePaint)
                    strokePaint.color = Color.argb(alpha, 2, 132, 199)
                    strokePaint.strokeWidth = 6.5f + 5.5f * depth
                    canvas.drawArc(sx - archW * 0.5f, archTop, sx + archW * 0.5f, archBot, 180f, 180f, false, strokePaint)
                    strokePaint.color = Color.argb((alpha * 0.65f).toInt(), 224, 242, 254)
                    strokePaint.strokeWidth = 2f + 1.8f * depth
                    canvas.drawArc(sx - archW * 0.45f, archTop + 6f * depth, sx + archW * 0.45f, archBot, 188f, 164f, false, strokePaint)

                    if (p > 0.40f && hints.show("ski-tuck", item.id)) {
                        ArcadeArt.drawGlassPill(canvas, CENTER_X - 210f, 326f, CENTER_X + 210f, 376f, 20f, 0xCC0A1526.toInt(), 0xFF38BDF8.toInt(), 2.5f)
                        ArcadeArt.drawOutlinedText(canvas, "SPEED TUCK • CROUCH LOW", CENTER_X, 360f, 24f, 0xFFE0F2FE.toInt(), outlineWidth = 3.5f)
                    }
                }
                SkiFeatureKind.SNOW_RAMP -> {
                    val w = 135f + 250f * depth
                    val h = 28f + 62f * depth

                    // Soft cool-blue snow shadow to the right of sculpted kicker
                    path.rewind()
                    path.moveTo(sx + w * 0.40f, sy - h)
                    path.lineTo(sx + w * 0.58f, sy + 6f * depth)
                    path.lineTo(sx + w * 0.52f, sy)
                    path.close()
                    paint.color = Color.argb((alpha * 0.30f).toInt(), 30, 58, 95)
                    canvas.drawPath(path, paint)

                    // Natural sunlit sculpted snow kicker wedge
                    canvas.withSave {
                        translate(sx, sy)
                        scale(w / 100f, h / 100f)
                        path.rewind()
                        path.moveTo(-52f, 0f)
                        path.lineTo(-40f, -100f)
                        path.lineTo(40f, -100f)
                        path.lineTo(52f, 0f)
                        path.close()
                        paint.shader = snowRampShader
                        paint.alpha = alpha
                        drawPath(path, paint)
                        paint.shader = null
                        paint.alpha = 255
                    }

                    // Crisp sunlit takeoff crest ridge & subtle snowcat corduroy lines
                    strokePaint.color = Color.argb((alpha * 0.85f).toInt(), 255, 255, 255)
                    strokePaint.strokeWidth = 2.5f + 2f * depth
                    canvas.drawLine(sx - w * 0.40f, sy - h, sx + w * 0.40f, sy - h, strokePaint)
                    strokePaint.color = Color.argb((alpha * 0.25f).toInt(), 100, 116, 139)
                    strokePaint.strokeWidth = 1.6f
                    canvas.drawLine(sx - w * 0.44f, sy - h * 0.52f, sx + w * 0.44f, sy - h * 0.52f, strokePaint)

                    // Two thin alpine ski-patrol bamboo marker wands framing takeoff lip
                    strokePaint.color = Color.argb(alpha, 234, 88, 12)
                    strokePaint.strokeWidth = 3f + 2.2f * depth
                    val wandH = 18f + 20f * depth
                    canvas.drawLine(sx - w * 0.41f, sy - h + 4f, sx - w * 0.44f, sy - h - wandH, strokePaint)
                    canvas.drawLine(sx + w * 0.41f, sy - h + 4f, sx + w * 0.44f, sy - h - wandH, strokePaint)

                    if (p > 0.40f && hints.show("ski-ramp", item.id)) {
                        ArcadeArt.drawGlassPill(canvas, CENTER_X - 160f, 326f, CENTER_X + 160f, 376f, 20f, 0xCC0A1526.toInt(), 0xFFFACC15.toInt(), 2.5f)
                        ArcadeArt.drawOutlinedText(canvas, "JUMP RAMP!", CENTER_X, 360f, 25f, 0xFFFDE68A.toInt(), outlineWidth = 3.5f)
                    }
                }
                SkiFeatureKind.ICE_HAZARD -> {
                    val r = 28f + 78f * depth
                    val isPine = item.id % 2 == 0

                    // Angled cool-blue cast shadow falling onto slope snow (no red danger circle)
                    paint.color = Color.argb((alpha * 0.34f).toInt(), 30, 58, 95)
                    canvas.drawOval(sx - r * 0.52f, sy - r * 0.10f, sx + r * 1.25f, sy + r * 0.30f, paint)

                    val hazardBmp = if (isPine) assets.realPine ?: assets.pineTree else assets.realAlpineRock ?: assets.rock
                    if (hazardBmp != null) {
                        bitmapPaint.alpha = alpha
                        if (isPine) {
                            val hs = r * 1.22f
                            spriteRect.set(sx - hs, sy - r * 2.30f, sx + hs, sy + r * 0.14f)
                        } else {
                            val hs = r * 1.12f
                            spriteRect.set(sx - hs, sy - hs * 1.72f, sx + hs, sy + hs * 0.28f)
                        }
                        canvas.drawBitmap(hazardBmp, null, spriteRect, bitmapPaint)
                        bitmapPaint.alpha = 255
                    } else {
                        paint.color = Color.argb(alpha, 71, 85, 105)
                        canvas.drawCircle(sx, sy - r * 0.4f, r, paint)
                    }

                    // Soft drifted snow collar blending base naturally into slope
                    paint.color = Color.argb((alpha * 0.40f).toInt(), 248, 250, 252)
                    canvas.drawOval(sx - r * 0.72f, sy - r * 0.04f, sx + r * 0.72f, sy + r * 0.18f, paint)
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

        // Organic snow-powder mist plumes kicking out along hard carve edges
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
                    bitmapPaint.alpha = ((1f - frac) * 155f).toInt().coerceIn(0, 160)
                    spriteRect.set(px - size, py - size, px + size, py + size)
                    canvas.drawBitmap(snowBmp, null, spriteRect, bitmapPaint)
                    bitmapPaint.alpha = 255
                }
            }
        }

        val stripeColor = if (boosted) 0xFFFACC15.toInt() else 0xFFB91C1C.toInt()

        for (side in -1..1 step 2) {
            val px = sx + side * 66f

            // Soft cool-blue cast shadow beneath ski on snow surface
            val shadowY = GameSpace.HEIGHT - 16f
            val shadowShiftX = 10f + jumpArc * 18f
            val shadowAlpha = ((1f - jumpArc * 0.55f) * 85f).toInt().coerceIn(25, 90)
            canvas.withSave {
                translate(px + shadowShiftX, shadowY + jumpArc * 6f)
                rotate(carveTilt)
                rect.set(-18f, -156f, 18f, 30f)
                paint.color = Color.argb(shadowAlpha, 30, 58, 95)
                drawRoundRect(rect, 18f, 18f, paint)
            }

            // Realistic tapered carbon-graphite parabolic carving ski
            canvas.withSave {
                translate(px, sy)
                rotate(carveTilt)

                path.rewind()
                path.moveTo(0f, -164f)
                path.quadTo(-20f, -150f, -18f, -112f)
                path.lineTo(-15f, 30f)
                path.lineTo(15f, 30f)
                path.lineTo(18f, -112f)
                path.quadTo(20f, -150f, 0f, -164f)
                path.close()

                paint.shader = if (boosted) skiBoostShader else skiBodyShader
                drawPath(path, paint)
                paint.shader = null

                // Subtle alpine racing inlay center stripe
                rect.set(-5f, -142f, 5f, -82f)
                paint.color = stripeColor
                drawRoundRect(rect, 4f, 4f, paint)

                // Crisp brushed steel edge glints
                strokePaint.color = 0xCCE2E8F0.toInt()
                strokePaint.strokeWidth = 1.8f
                drawLine(-16f, -126f, -15f, 22f, strokePaint)
                drawLine(16f, -126f, 15f, 22f, strokePaint)

                // Low-profile anodized dark aluminum alpine binding pod
                rect.set(-13f, -34f, 13f, 6f)
                paint.color = 0xFF0F172A.toInt()
                drawRoundRect(rect, 5f, 5f, paint)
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
        ArcadeArt.drawGlassPill(canvas, left, top, right, bot, 26f, 0xCC0A1526.toInt(), border, 2.5f)

        val dialCx = left + 62f
        val dialCy = top + 59f
        val dialR = 40f
        paint.color = 0xAA0B172A.toInt()
        canvas.drawCircle(dialCx, dialCy, dialR, paint)
        strokePaint.color = 0x44FFFFFF
        strokePaint.strokeWidth = 5.5f
        canvas.drawArc(dialCx - dialR + 6f, dialCy - dialR + 6f, dialCx + dialR - 6f, dialCy + dialR - 6f, 195f, 150f, false, strokePaint)

        val sweep = (logic.skierX * 70f).coerceIn(-70f, 70f)
        strokePaint.color = border
        strokePaint.strokeWidth = 6f
        canvas.drawArc(dialCx - dialR + 6f, dialCy - dialR + 6f, dialCx + dialR - 6f, dialCy + dialR - 6f, 270f, sweep, false, strokePaint)

        val stateLabel = when {
            logic.airborne -> "AIR!"
            logic.tucking -> "TUCK"
            else -> "${(abs(logic.skierX) * 45f).toInt()}°"
        }
        ArcadeArt.drawOutlinedText(canvas, stateLabel, dialCx, dialCy + 14f, 18f, Color.WHITE, outlineWidth = 3f)

        strokePaint.color = ColorUtils.setAlphaComponent(0xFF93C5FD.toInt(), 170)
        strokePaint.strokeWidth = 2f
        canvas.drawCircle(dialCx, dialCy, dialR, strokePaint)

        val tx = left + 118f
        val rx = right - 20f

        ArcadeArt.drawOutlinedText(
            canvas,
            "ALPINE DECK",
            tx,
            top + 38f,
            21f,
            border,
            Paint.Align.LEFT,
            outlineWidth = 3f,
        )

        val badgeText = if (feverActive) "POWDER ×${logic.streak}" else "${logic.gatesCleared} GATES"
        val badgeColor = if (feverActive) 0xFFFACC15.toInt() else 0xFFBAE6FD.toInt()
        ArcadeArt.drawOutlinedText(canvas, badgeText, rx, top + 38f, 19f, badgeColor, Paint.Align.RIGHT, outlineWidth = 3f)

        ArcadeArt.drawOutlinedText(
            canvas,
            "${logic.speedKmh} KM/H  ·  ${logic.verticalDropM}M",
            tx,
            top + 70f,
            18f,
            Color.WHITE,
            Paint.Align.LEFT,
            outlineWidth = 3f,
        )

        ArcadeArt.drawOutlinedText(
            canvas,
            "TRICKS ${logic.tricksLanded}",
            rx,
            top + 70f,
            18f,
            0xFFFACC15.toInt(),
            Paint.Align.RIGHT,
            outlineWidth = 3f,
        )

        val barTop = top + 86f
        val barBot = top + 98f
        paint.color = 0x77030A14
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

    companion object {
        const val VIDEO_ASSET = "pov_adventures/alpine_ski.mp4"
        private const val CENTER_X = GameSpace.WIDTH / 2f
        private const val TRACKING_GRACE_MS = 1_500L
    }
}
