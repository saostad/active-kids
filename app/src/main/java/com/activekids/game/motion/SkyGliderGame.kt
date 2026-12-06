package com.activekids.game.motion

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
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
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

internal class SkyGliderGame(
    settings: AppSettings,
    sound: SoundFx,
    context: Context? = null,
) : TimedMotionGame(settings.copy(maxPlayers = 1), sound) {
    override val kind = GameKind.SKY_GLIDER
    override val scoreSound: SoundFx.Sfx? = null
    override val showPlayerScorePills = false
    override val showWavePill = false
    override val feverPillLabel: String? = null
    override val countdownCaption = "Stretch out your arms. Tilt toward the ring."

    private val assets = SkyGliderAssets.load(context)
    private val logic = SkyGliderLogic(settings.difficultyFor(GameKind.SKY_GLIDER))
    private var videoPlayer: PovVideoPlayer? = context?.let {
        PovVideoPlayer(it, VIDEO_ASSET, loop = true)
    }

    private var hasStartedPlay = false
    private var lastPose: MotionPose? = null
    private var missingMs = 0L
    private var thermalFlashMs = 0L

    // Wingtip condensation trail ring buffers updated every simulation tick
    private val trailCap = 10
    private val leftTrailX = FloatArray(trailCap)
    private val leftTrailY = FloatArray(trailCap)
    private val rightTrailX = FloatArray(trailCap)
    private val rightTrailY = FloatArray(trailCap)
    private var trailHead = 0
    private var trailCount = 0

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val stormCloudShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(
            0f, 0f, 1f,
            intArrayOf(0x400F172A, Color.TRANSPARENT),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP,
        )
    }
    private val gliderSailShader = LinearGradient(
        0f, -34f, 0f, 24f,
        0xFFF8FAFC.toInt(), 0xFFCBD5E1.toInt(), Shader.TileMode.CLAMP,
    )
    private val gliderBoostShader = LinearGradient(
        0f, -34f, 0f, 24f,
        0xFFFFFBEB.toInt(), 0xFFFDE68A.toInt(), Shader.TileMode.CLAMP,
    )
    private val rect = RectF()
    private val spriteRect = RectF()
    private val path = Path()
    private val clipPath = Path()
    private val videoDest = RectF(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT)
    private val skyFallback = LinearGradient(
        0f, 0f, 0f, 640f,
        0xFF0EA5E9.toInt(), 0xFFBAE6FD.toInt(), Shader.TileMode.CLAMP,
    )
    private val seaFallback = LinearGradient(
        0f, 520f, 0f, GameSpace.HEIGHT,
        0xFF0D9488.toInt(), 0xFF0F172A.toInt(), Shader.TileMode.CLAMP,
    )
    /** Fruit Punch-style see-through footage under a high-altitude navy wash, so the skeleton stands out. */
    private val stage = SeeThroughStage(settings.sceneryOpacityPercent, tint = 0x06101C, topAlpha = 0x60, bottomAlpha = 0xA0, edgeAlpha = 0x90)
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

    internal val nextRingForSim: SkyFeature? get() = logic.nextRing()
    internal val gliderXForSim: Float get() = logic.gliderX
    internal val gliderYForSim: Float get() = logic.gliderY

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
        if (thermalFlashMs > 0L) thermalFlashMs = (thermalFlashMs - dtMs).coerceAtLeast(0L)

        videoPlayer?.setTargetTimeMs(logic.elapsedMs)
        recordWingtipTrails(dtMs)

        val gx = CENTER_X + logic.gliderX * 430f
        val gy = HORIZON_Y + logic.gliderY * 220f

        if (logic.didFlapThisStep) {
            cue(SoundFx.Sfx.GLIDER_FLAP)
            fx.burst(gx, gy + 10f, ParticleStyle.SPARKLE, 12, 0xFFBAE6FD.toInt(), 360f, 10f, 400L)
        }

        for (ev in logic.events) {
            when (ev.type) {
                SkyGliderEventType.RING_BULLSEYE -> {
                    cue(SoundFx.Sfx.PERFECT)
                    cue(SoundFx.Sfx.GLIDER_RING)
                    fx.confettiShower(GameSpace.WIDTH, 16)
                    fx.burst(gx, gy, ParticleStyle.SPARKLE, 18, 0xFFFACC15.toInt(), 400f, 14f, 500L)
                    fx.popup("BULLSEYE! +${ev.points}", CENTER_X, 290f, 0xFFFACC15.toInt(), 58f, 950L)
                }
                SkyGliderEventType.RING_CLEAR -> {
                    cue(SoundFx.Sfx.GLIDER_RING)
                    fx.burst(gx, gy, ParticleStyle.SPARKLE, 16, 0xFF38BDF8.toInt(), 340f, 13f, 480L)
                    fx.popup("SOARING! +${ev.points}", CENTER_X, 290f, 0xFF7DD3FC.toInt(), 52f, 850L)
                }
                SkyGliderEventType.THERMAL_BOOST -> {
                    thermalFlashMs = 340L
                    cue(SoundFx.Sfx.POWERUP)
                    fx.burst(gx, gy - 12f, ParticleStyle.SPARKLE, 20, 0xFFFDE047.toInt(), 440f, 15f, 580L)
                    fx.popup("THERMAL UPDRAFT! +${ev.points}", CENTER_X, 355f, 0xFFFDE047.toInt(), 46f, 1_000L)
                }
                SkyGliderEventType.STORM_HIT -> {
                    cue(SoundFx.Sfx.GLIDER_THUNDER)
                    fx.shake(16f, 280L)
                    fx.flash(0xFFEF4444.toInt(), 65, 220L)
                    fx.popup("TURBULENCE!", CENTER_X, 320f, 0xFFFCA5A5.toInt(), 54f, 1_050L)
                }
                SkyGliderEventType.STREAK_MILESTONE -> {
                    cue(SoundFx.Sfx.FEVER)
                    fx.confettiShower(GameSpace.WIDTH, 22)
                    fx.popup("SKY STREAK ×${ev.streak}!", CENTER_X, 215f, 0xFFFFD166.toInt(), 50f, 1_100L)
                }
                SkyGliderEventType.HEART_RECOVERED -> {
                    cue(SoundFx.Sfx.POWERUP)
                    fx.popup("CLEAR SKIES!", 1560f, 175f, 0xFF4ADE80.toInt(), 44f, 1_200L)
                }
            }
        }
        return gained > 0
    }

    override fun drawPlay(canvas: Canvas) {
        val bankDeg = -logic.bankInput * 6.5f
        val zoom = if (logic.flapBoostMs > 0L) 1.045f else 1f
        val offsetY = -logic.gliderY * 26f
        stage.scenery(canvas) {
            val drawn = videoPlayer?.drawFrame(
                canvas, videoDest, bitmapPaint, tiltDegrees = bankDeg, zoom = zoom, offsetY = offsetY,
            ) == true
            if (!drawn) {
                drawFallbackFlight(canvas, bankDeg)
            }
        }
        stage.shade(canvas)

        drawFlightAtmosphere(canvas)
        drawSkyObjects(canvas)
        drawGliderReticle(canvas)
        drawFlightDeck(canvas)
    }

    override fun release() {
        videoPlayer?.release()
        videoPlayer = null
    }

    private fun recordWingtipTrails(dtMs: Long) {
        val shiftScale = (dtMs.coerceIn(8L, 80L) / 16f)
        for (i in 0 until trailCount) {
            leftTrailX[i] -= 1.2f * shiftScale
            leftTrailY[i] += 2.2f * shiftScale
            rightTrailX[i] += 1.2f * shiftScale
            rightTrailY[i] += 2.2f * shiftScale
        }
        val gx = CENTER_X + logic.gliderX * 430f
        val gy = HORIZON_Y + logic.gliderY * 220f
        val rad = logic.bankInput * 28f * PI.toFloat() / 180f
        val cosR = cos(rad)
        val sinR = sin(rad)
        leftTrailX[trailHead] = gx + (-124f * cosR - 22f * sinR)
        leftTrailY[trailHead] = gy + (-124f * sinR + 22f * cosR)
        rightTrailX[trailHead] = gx + (124f * cosR - 22f * sinR)
        rightTrailY[trailHead] = gy + (124f * sinR + 22f * cosR)
        trailHead = (trailHead + 1) % trailCap
        if (trailCount < trailCap) trailCount++
    }

    private fun drawFlightAtmosphere(canvas: Canvas) {
        paint.shader = topScrim
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, 145f, paint)
        paint.shader = botScrim
        canvas.drawRect(0f, 825f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        paint.shader = null

        // Edge-only warm updraft & storm vignettes keeping center aerial POV completely natural
        if (thermalFlashMs > 0L) {
            val a = ((thermalFlashMs / 340f) * 65f).toInt().coerceIn(0, 65)
            strokePaint.color = Color.argb(a, 250, 204, 21)
            strokePaint.strokeWidth = 22f
            rect.set(11f, 11f, GameSpace.WIDTH - 11f, GameSpace.HEIGHT - 11f)
            canvas.drawRect(rect, strokePaint)
        }
        if (logic.stormFlashMs > 0L) {
            val a = ((logic.stormFlashMs / 450f) * 115f).toInt().coerceIn(0, 115)
            strokePaint.color = Color.argb(a, 239, 68, 68)
            strokePaint.strokeWidth = 26f
            rect.set(13f, 13f, GameSpace.WIDTH - 13f, GameSpace.HEIGHT - 13f)
            canvas.drawRect(rect, strokePaint)
        }
    }

    private fun drawSkyObjects(canvas: Canvas) {
        val ordered = logic.features.sortedBy { it.progress }
        val activeRingId = logic.nextRing()?.id
        for (obj in ordered) {
            val p = obj.progress.coerceIn(0f, 1f)
            val depth = 0.22f + 0.78f * (p * p)
            val relX = obj.x - logic.gliderX * 0.45f
            val relY = obj.y - logic.gliderY * 0.40f
            val sx = CENTER_X + relX * 680f * depth
            val sy = HORIZON_Y + relY * 360f * depth + (p * 55f)
            val r = 28f + 132f * depth

            if (obj.isStorm) {
                val alpha = (120 + (p * 135).toInt()).coerceIn(120, 255)
                // Soft underbelly cloud shadow in atmosphere (no cartoon red danger ring)
                canvas.withSave {
                    translate(sx, sy + r * 0.14f)
                    scale(r * 1.15f, r * 0.72f)
                    stormCloudShadowPaint.alpha = alpha
                    drawCircle(0f, 0f, 1f, stormCloudShadowPaint)
                }

                val stormBmp = assets.realStormCloud ?: assets.stormCloud
                if (stormBmp != null) {
                    bitmapPaint.alpha = alpha
                    val halfW = r * 1.08f
                    val halfH = r * 0.86f
                    spriteRect.set(sx - halfW, sy - halfH, sx + halfW, sy + halfH)
                    canvas.drawBitmap(stormBmp, null, spriteRect, bitmapPaint)
                    bitmapPaint.alpha = 255
                } else {
                    paint.color = Color.argb(alpha, 51, 65, 85)
                    canvas.drawCircle(sx, sy, r * 0.72f, paint)
                }

                // Subtle internal sheet-lightning glow inside storm cloud core when close
                val lightningPulse = ((logic.elapsedMs + obj.id * 430L) % 2_400L) < 120L
                if (p > 0.45f && lightningPulse) {
                    paint.color = Color.argb((alpha * 0.28f).toInt(), 219, 234, 254)
                    canvas.drawOval(sx - r * 0.42f, sy - r * 0.22f, sx + r * 0.42f, sy + r * 0.18f, paint)
                }
            } else {
                val isTarget = obj.id == activeRingId
                val golden = obj.isGolden
                val mainColor = when {
                    golden -> 0xFFFDE047.toInt()
                    isTarget -> 0xFFBAE6FD.toInt()
                    else -> 0xFF7DD3FC.toInt()
                }
                val glowColor = if (golden) 0xFFF59E0B.toInt() else mainColor
                val alpha = (145 + (p * 110).toInt()).coerceIn(145, 255)
                val pulse = if (isTarget) 1f + 0.03f * sin(logic.elapsedMs * 0.010f) else 1f
                val rr = r * pulse

                // Subtle soft sunlight/sky atmospheric glow around flight waypoint ring
                strokePaint.color = ColorUtils.setAlphaComponent(glowColor, (alpha * 0.22f).toInt())
                strokePaint.strokeWidth = 10f + 10f * depth
                canvas.drawCircle(sx, sy, rr, strokePaint)

                // Clean refined aviation-HUD portal ring
                strokePaint.color = ColorUtils.setAlphaComponent(mainColor, (alpha * 0.88f).toInt())
                strokePaint.strokeWidth = 3.2f + 4.5f * depth
                canvas.drawCircle(sx, sy, rr, strokePaint)

                // Delicate hairline inner sunlit highlight
                strokePaint.color = Color.argb((alpha * 0.65f).toInt(), 248, 250, 252)
                strokePaint.strokeWidth = 1.5f + 1.5f * depth
                canvas.drawCircle(sx, sy, rr * 0.90f, strokePaint)

                // Rising thermal air-current arcs inside golden updraft waypoints
                if (golden) {
                    val thermalPhase = (logic.elapsedMs * 0.0018f) % 1f
                    strokePaint.strokeWidth = 2f + 1.8f * depth
                    strokePaint.color = Color.argb((alpha * 0.42f).toInt(), 254, 240, 138)
                    for (band in 0 until 3) {
                        val bFrac = (thermalPhase + band * 0.33f) % 1f
                        val arcY = sy + rr * 0.46f - bFrac * rr * 0.92f
                        val arcHalfW = rr * (0.42f - 0.14f * bFrac)
                        canvas.drawArc(
                            sx - arcHalfW,
                            arcY - rr * 0.14f,
                            sx + arcHalfW,
                            arcY + rr * 0.14f,
                            200f,
                            140f,
                            false,
                            strokePaint,
                        )
                    }
                }

                // Minimal white HUD alignment ticks on active target ring
                if (isTarget && p > 0.25f) {
                    strokePaint.color = Color.argb((alpha * 0.85f).toInt(), 248, 250, 252)
                    strokePaint.strokeWidth = 2.5f + 1.5f * depth
                    val tickIn = rr * 1.03f
                    val tickOut = rr * 1.19f
                    canvas.drawLine(sx, sy - tickIn, sx, sy - tickOut, strokePaint)
                    canvas.drawLine(sx, sy + tickIn, sx, sy + tickOut, strokePaint)
                    canvas.drawLine(sx - tickIn, sy, sx - tickOut, sy, strokePaint)
                    canvas.drawLine(sx + tickIn, sy, sx + tickOut, sy, strokePaint)
                }
            }
        }
    }

    private fun drawGliderReticle(canvas: Canvas) {
        val gx = CENTER_X + logic.gliderX * 430f
        val gy = HORIZON_Y + logic.gliderY * 220f
        val tilt = logic.bankInput * 28f
        val boosted = logic.flapBoostMs > 0L || feverActive

        // Delicate translucent white wingtip condensation trails
        if (trailCount >= 2) {
            for (i in 1 until trailCount) {
                val idxPrev = (trailHead - i + trailCap) % trailCap
                val idxCurr = (trailHead - i - 1 + trailCap) % trailCap
                val frac = 1f - i / trailCount.toFloat()
                strokePaint.color = Color.argb((frac * 105f).toInt().coerceIn(0, 120), 248, 250, 252)
                strokePaint.strokeWidth = 1.5f + 4.5f * frac
                canvas.drawLine(leftTrailX[idxPrev], leftTrailY[idxPrev], leftTrailX[idxCurr], leftTrailY[idxCurr], strokePaint)
                canvas.drawLine(rightTrailX[idxPrev], rightTrailY[idxPrev], rightTrailX[idxCurr], rightTrailY[idxCurr], strokePaint)
            }
        }

        // Sleek translucent hairline steering chevron toward next ring
        logic.nextRing()?.let { target ->
            val p = target.progress.coerceIn(0f, 1f)
            val depth = 0.22f + 0.78f * (p * p)
            val tx = CENTER_X + (target.x - logic.gliderX * 0.45f) * 680f * depth
            val ty = HORIZON_Y + (target.y - logic.gliderY * 0.40f) * 360f * depth + (p * 55f)
            val distPx = hypot(tx - gx, ty - gy)
            if (distPx > 210f && p > 0.22f) {
                val angle = atan2(ty - gy, tx - gx)
                val guideX = gx + cos(angle) * 144f
                val guideY = gy + sin(angle) * 144f
                canvas.withSave {
                    translate(guideX, guideY)
                    rotate(angle * 180f / PI.toFloat())
                    path.rewind()
                    path.moveTo(-10f, -12f)
                    path.lineTo(10f, 0f)
                    path.lineTo(-10f, 12f)
                    strokePaint.color = 0x44061326
                    strokePaint.strokeWidth = 5.5f
                    drawPath(path, strokePaint)
                    strokePaint.color = if (target.isGolden) 0xCCFEF08A.toInt() else 0xCCE0F2FE.toInt()
                    strokePaint.strokeWidth = 3.5f
                    drawPath(path, strokePaint)
                }
            }
        }

        // Realistic swept flex-wing hang-glider canopy with sunlit ripstop nylon gradient
        canvas.withSave {
            translate(gx, gy)
            rotate(tilt)

            path.rewind()
            path.moveTo(0f, -34f)
            path.lineTo(-124f, 22f)
            path.lineTo(-72f, 12f)
            path.lineTo(-30f, 4f)
            path.lineTo(0f, 20f)
            path.lineTo(30f, 4f)
            path.lineTo(72f, 12f)
            path.lineTo(124f, 22f)
            path.close()

            // Soft atmospheric shadow underneath wing
            withSave {
                translate(0f, 8f)
                paint.color = 0x44061326
                drawPath(path, paint)
            }

            // Ripstop nylon sail gradient fill (no black comic outline)
            paint.shader = if (boosted) gliderBoostShader else gliderSailShader
            drawPath(path, paint)
            paint.shader = null

            // Matte gunmetal Mylar nose cone pocket
            path.rewind()
            path.moveTo(0f, -34f)
            path.lineTo(-26f, -19f)
            path.lineTo(0f, -13f)
            path.lineTo(26f, -19f)
            path.close()
            paint.color = 0xCC334155.toInt()
            drawPath(path, paint)

            // Subtle chordwise stitched sail batten seams
            strokePaint.color = 0x44334155
            strokePaint.strokeWidth = 1.6f
            drawLine(-28f, -17f, -30f, 4f, strokePaint)
            drawLine(-58f, -5f, -72f, 12f, strokePaint)
            drawLine(28f, -17f, 30f, 4f, strokePaint)
            drawLine(58f, -5f, 72f, 12f, strokePaint)

            // Sunlit brushed-aluminum leading-edge spar highlights
            strokePaint.color = 0xFFE2E8F0.toInt()
            strokePaint.strokeWidth = 3f
            drawLine(-122f, 21f, 0f, -34f, strokePaint)
            drawLine(0f, -34f, 122f, 21f, strokePaint)

            // Carbon center keel / control pod
            paint.color = 0xFF1E293B.toInt()
            rect.set(-5f, -14f, 5f, 22f)
            drawRoundRect(rect, 5f, 5f, paint)
        }
    }

    private fun drawFlightDeck(canvas: Canvas) {
        val left = 1348f
        val top = 936f
        val right = 1894f
        val bot = 1054f
        val activeBoost = logic.flapBoostMs > 0L || feverActive
        val border = if (activeBoost) 0xFFFACC15.toInt() else 0xFF38BDF8.toInt()
        ArcadeArt.drawGlassPill(canvas, left, top, right, bot, 26f, 0xCC0A1526.toInt(), border, 2.5f)

        // Left cockpit artificial horizon dial
        val dialCx = left + 62f
        val dialCy = top + 59f
        val dialR = 40f
        canvas.withSave {
            clipPath.rewind()
            clipPath.addCircle(dialCx, dialCy, dialR, Path.Direction.CW)
            clipPath(clipPath)

            translate(dialCx, dialCy)
            rotate(logic.bankInput * 32f)
            val pitchOffset = logic.gliderY * 18f

            paint.color = 0xFF0284C7.toInt()
            canvas.drawRect(-64f, -64f, 64f, pitchOffset, paint)
            paint.color = 0xFF0F766E.toInt()
            canvas.drawRect(-64f, pitchOffset, 64f, 64f, paint)

            strokePaint.color = Color.WHITE
            strokePaint.strokeWidth = 2.5f
            canvas.drawLine(-56f, pitchOffset, 56f, pitchOffset, strokePaint)
        }

        val wingColor = if (logic.wingsSpread) 0xFF4ADE80.toInt() else 0xFFF59E0B.toInt()
        strokePaint.color = wingColor
        strokePaint.strokeWidth = 4f
        canvas.drawLine(dialCx - 24f, dialCy, dialCx - 7f, dialCy, strokePaint)
        canvas.drawLine(dialCx + 7f, dialCy, dialCx + 24f, dialCy, strokePaint)
        paint.color = wingColor
        canvas.drawCircle(dialCx, dialCy, 4.5f, paint)

        strokePaint.color = ColorUtils.setAlphaComponent(0xFF93C5FD.toInt(), 170)
        strokePaint.strokeWidth = 2f
        canvas.drawCircle(dialCx, dialCy, dialR, strokePaint)

        // Right telemetry block in clean sans-serif typography
        val tx = left + 118f
        val rx = right - 20f

        ArcadeArt.drawOutlinedText(
            canvas,
            "SKY DECK",
            tx,
            top + 38f,
            21f,
            border,
            Paint.Align.LEFT,
            outlineWidth = 3f,
        )

        val badgeText = if (feverActive) "TAILWIND ×${logic.streak}" else "${logic.ringsCleared} RINGS"
        val badgeColor = if (feverActive) 0xFFFACC15.toInt() else 0xFFBAE6FD.toInt()
        ArcadeArt.drawOutlinedText(canvas, badgeText, rx, top + 38f, 19f, badgeColor, Paint.Align.RIGHT, outlineWidth = 3f)

        ArcadeArt.drawOutlinedText(
            canvas,
            "${logic.airspeedKmh} KM/H  ·  ${logic.altitudeM}M",
            tx,
            top + 70f,
            18f,
            Color.WHITE,
            Paint.Align.LEFT,
            outlineWidth = 3f,
        )

        ArcadeArt.drawOutlinedText(
            canvas,
            "THERMALS ${logic.thermalsCleared}",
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
        val fillFrac = (logic.airspeedKmh / 132f).coerceIn(0.18f, 1f)
        paint.color = border
        rect.set(tx, barTop, tx + (rx - tx) * fillFrac, barBot)
        canvas.drawRoundRect(rect, 6f, 6f, paint)

        if (!logic.wingsSpread) {
            ArcadeArt.drawGlassPill(canvas, 28f, 976f, 410f, 1048f, 24f, 0xCC0A1526.toInt(), 0xFFF59E0B.toInt(), 2.5f)
            ArcadeArt.drawOutlinedText(canvas, "Spread arms wide like wings", 219f, 1020f, 22f, 0xFFFDE68A.toInt(), outlineWidth = 3f)
        }
    }

    private fun drawFallbackFlight(canvas: Canvas, bankDeg: Float) {
        canvas.save()
        canvas.rotate(bankDeg, CENTER_X, HORIZON_Y)
        paint.shader = skyFallback
        canvas.drawRect(-200f, -200f, GameSpace.WIDTH + 200f, 580f, paint)
        paint.shader = seaFallback
        canvas.drawRect(-200f, 520f, GameSpace.WIDTH + 200f, GameSpace.HEIGHT + 200f, paint)
        paint.shader = null
        val wave = sin(logic.elapsedMs / 350.0).toFloat() * 14f
        paint.color = 0xFF1E3A5F.toInt()
        path.rewind()
        path.moveTo(-100f, 560f + wave)
        path.lineTo(420f, 420f + wave)
        path.lineTo(960f, 540f + wave)
        path.lineTo(1520f, 440f + wave)
        path.lineTo(GameSpace.WIDTH + 100f, 560f + wave)
        path.lineTo(GameSpace.WIDTH + 100f, 650f)
        path.lineTo(-100f, 650f)
        path.close()
        canvas.drawPath(path, paint)
        canvas.restore()
    }

    companion object {
        const val VIDEO_ASSET = "pov_adventures/sky_glider.mp4"
        private const val CENTER_X = GameSpace.WIDTH / 2f
        private const val HORIZON_Y = 470f
        private const val TRACKING_GRACE_MS = 1_500L
    }
}
