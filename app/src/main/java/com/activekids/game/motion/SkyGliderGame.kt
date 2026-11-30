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
    override val countdownCaption = "Spread arms like wings • Tilt to bank • Raise arms to climb!"

    private val assets = SkyGliderAssets.load(context)
    private val logic = SkyGliderLogic(settings.difficultyFor(GameKind.SKY_GLIDER))
    private var videoPlayer: PovVideoPlayer? = context?.let {
        PovVideoPlayer(it, VIDEO_ASSET, loop = true)
    }

    private var hasStartedPlay = false
    private var lastPose: MotionPose? = null
    private var missingMs = 0L
    private var thermalFlashMs = 0L

    // Wingtip vapor trail ring buffers updated every simulation tick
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
    private val topScrim = LinearGradient(
        0f, 0f, 0f, 140f,
        0x88071324.toInt(), Color.TRANSPARENT, Shader.TileMode.CLAMP,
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
            fx.burst(gx, gy + 10f, ParticleStyle.SPARKLE, 14, 0xFFBAE6FD.toInt(), 380f, 12f, 420L)
        }

        for (ev in logic.events) {
            when (ev.type) {
                SkyGliderEventType.RING_BULLSEYE -> {
                    cue(SoundFx.Sfx.PERFECT)
                    cue(SoundFx.Sfx.GLIDER_RING)
                    fx.confettiShower(GameSpace.WIDTH, 18)
                    fx.burst(gx, gy, ParticleStyle.SPARKLE, 20, 0xFFFACC15.toInt(), 420f, 16f, 520L)
                    fx.popup("BULLSEYE! +${ev.points}", CENTER_X, 290f, 0xFFFACC15.toInt(), 60f, 950L)
                }
                SkyGliderEventType.RING_CLEAR -> {
                    cue(SoundFx.Sfx.GLIDER_RING)
                    fx.burst(gx, gy, ParticleStyle.SPARKLE, 18, 0xFF38BDF8.toInt(), 360f, 15f, 500L)
                    fx.popup("SOARING! +${ev.points}", CENTER_X, 290f, 0xFF7DD3FC.toInt(), 54f, 850L)
                }
                SkyGliderEventType.THERMAL_BOOST -> {
                    thermalFlashMs = 340L
                    cue(SoundFx.Sfx.POWERUP)
                    fx.burst(gx, gy - 12f, ParticleStyle.SPARKLE, 24, 0xFFFACC15.toInt(), 460f, 18f, 620L)
                    fx.popup("GOLDEN THERMAL! +${ev.points}", CENTER_X, 355f, 0xFFFDE047.toInt(), 46f, 1_000L)
                }
                SkyGliderEventType.STORM_HIT -> {
                    cue(SoundFx.Sfx.GLIDER_THUNDER)
                    fx.shake(16f, 280L)
                    fx.flash(0xFFEF4444.toInt(), 75, 220L)
                    fx.popup("STORM ZAP! -1 ♥", CENTER_X, 320f, 0xFFFCA5A5.toInt(), 56f, 1_050L)
                }
                SkyGliderEventType.STREAK_MILESTONE -> {
                    cue(SoundFx.Sfx.FEVER)
                    fx.confettiShower(GameSpace.WIDTH, 24)
                    fx.popup("SKY STREAK ×${ev.streak}!", CENTER_X, 215f, 0xFFFFD166.toInt(), 52f, 1_100L)
                }
                SkyGliderEventType.HEART_RECOVERED -> {
                    cue(SoundFx.Sfx.POWERUP)
                    fx.popup("CLEAR SKIES! +1 ♥", 1560f, 175f, 0xFF4ADE80.toInt(), 44f, 1_200L)
                }
            }
        }
        return gained > 0
    }

    override fun drawPlay(canvas: Canvas) {
        val bankDeg = -logic.bankInput * 6.5f
        val zoom = if (logic.flapBoostMs > 0L) 1.045f else 1f
        val offsetY = -logic.gliderY * 26f
        val drawn = videoPlayer?.drawFrame(
            canvas, videoDest, bitmapPaint, tiltDegrees = bankDeg, zoom = zoom, offsetY = offsetY,
        ) == true
        if (!drawn) {
            drawFallbackFlight(canvas, bankDeg)
        }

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
        // Wingtips at local (-116, 20) and (+116, 20)
        leftTrailX[trailHead] = gx + (-116f * cosR - 20f * sinR)
        leftTrailY[trailHead] = gy + (-116f * sinR + 20f * cosR)
        rightTrailX[trailHead] = gx + (116f * cosR - 20f * sinR)
        rightTrailY[trailHead] = gy + (116f * sinR + 20f * cosR)
        trailHead = (trailHead + 1) % trailCap
        if (trailCount < trailCap) trailCount++
    }

    private fun drawFlightAtmosphere(canvas: Canvas) {
        paint.shader = topScrim
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, 140f, paint)
        paint.shader = null

        // Subtle peripheral slipstream wind streaks along left & right outer edges
        val speedFactor = if (logic.flapBoostMs > 0L || feverActive) 1.75f else 1f
        val windColor = if (logic.flapBoostMs > 0L || feverActive) 0xFFFDE047.toInt() else 0xFFE0F2FE.toInt()
        val windAlpha = if (logic.flapBoostMs > 0L || feverActive) 125 else 52
        strokePaint.color = ColorUtils.setAlphaComponent(windColor, windAlpha)
        strokePaint.strokeWidth = if (logic.flapBoostMs > 0L) 4f else 2.5f
        val phase = (logic.elapsedMs * 0.0022f * speedFactor) % 1f
        for (i in 0 until 6) {
            val frac = (phase + i / 6f) % 1f
            val yTop = 210f + (i * 118f)
            val span = 38f + frac * 78f
            val xL = 22f + (1f - frac) * 165f
            canvas.drawLine(xL, yTop, xL + span * 0.65f, yTop + span * 0.16f, strokePaint)
            val xR = GameSpace.WIDTH - 22f - (1f - frac) * 165f
            canvas.drawLine(xR, yTop + 36f, xR - span * 0.65f, yTop + 36f + span * 0.16f, strokePaint)
        }

        // Edge vignettes ONLY (center POV footage remains completely clear)
        if (thermalFlashMs > 0L) {
            val a = ((thermalFlashMs / 340f) * 95f).toInt().coerceIn(0, 95)
            strokePaint.color = Color.argb(a, 250, 204, 21)
            strokePaint.strokeWidth = 26f
            rect.set(13f, 13f, GameSpace.WIDTH - 13f, GameSpace.HEIGHT - 13f)
            canvas.drawRect(rect, strokePaint)
        }
        if (logic.stormFlashMs > 0L) {
            val a = ((logic.stormFlashMs / 450f) * 145f).toInt().coerceIn(0, 145)
            strokePaint.color = Color.argb(a, 239, 68, 68)
            strokePaint.strokeWidth = 34f
            rect.set(17f, 17f, GameSpace.WIDTH - 17f, GameSpace.HEIGHT - 17f)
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
                val alpha = (155 + (p * 100).toInt()).coerceIn(145, 255)
                // Dark backdrop aura so storm cloud & lightning stay unmistakable over bright snow
                paint.color = Color.argb((alpha * 0.50f).toInt(), 15, 23, 42)
                canvas.drawCircle(sx, sy, r * 0.88f, paint)

                if (p > 0.36f) {
                    val pulse = 0.88f + 0.14f * sin(logic.elapsedMs * 0.014f + obj.id)
                    strokePaint.color = ColorUtils.setAlphaComponent(0xFFEF4444.toInt(), (alpha * 0.78f).toInt())
                    strokePaint.strokeWidth = 3.5f + 5f * depth
                    canvas.drawCircle(sx, sy, r * 0.94f * pulse, strokePaint)
                }

                val stormBmp = assets.stormCloud
                if (stormBmp != null) {
                    bitmapPaint.alpha = alpha
                    val half = r * 0.92f
                    spriteRect.set(sx - half, sy - half * 0.88f, sx + half, sy + half * 0.96f)
                    canvas.drawBitmap(stormBmp, null, spriteRect, bitmapPaint)
                    bitmapPaint.alpha = 255
                } else {
                    paint.color = Color.argb(alpha, 51, 65, 85)
                    canvas.drawCircle(sx, sy, r * 0.72f, paint)
                    canvas.drawCircle(sx - r * 0.45f, sy + r * 0.14f, r * 0.52f, paint)
                    canvas.drawCircle(sx + r * 0.45f, sy + r * 0.14f, r * 0.52f, paint)
                }
            } else {
                val isTarget = obj.id == activeRingId
                val golden = obj.isGolden
                val mainColor = when {
                    golden -> 0xFFFACC15.toInt()
                    isTarget -> 0xFFFACC15.toInt()
                    else -> 0xFF38BDF8.toInt()
                }
                val glowColor = if (golden) 0xFFF97316.toInt() else mainColor
                val alpha = (155 + (p * 100).toInt()).coerceIn(145, 255)
                val pulse = if (isTarget) 1f + 0.045f * sin(logic.elapsedMs * 0.012f) else 1f
                val rr = r * pulse

                // Golden thermal glow sprite behind golden rings
                if (golden) {
                    assets.fxRing?.let { fxRing ->
                        canvas.withSave {
                            translate(sx, sy)
                            rotate((logic.elapsedMs * 0.05f + obj.id * 45f) % 360f)
                            bitmapPaint.alpha = (alpha * 0.55f).toInt()
                            val hs = rr * 1.38f
                            spriteRect.set(-hs, -hs, hs, hs)
                            drawBitmap(fxRing, null, spriteRect, bitmapPaint)
                            bitmapPaint.alpha = 255
                        }
                    }
                }

                // Crisp dark navy contrast halo behind every sky ring so snow backgrounds never wash it out
                strokePaint.color = Color.argb((alpha * 0.72f).toInt(), 7, 22, 43)
                strokePaint.strokeWidth = 14f + 16f * depth
                canvas.drawCircle(sx, sy, rr, strokePaint)

                // Soft outer aura
                strokePaint.color = ColorUtils.setAlphaComponent(glowColor, (alpha * 0.45f).toInt())
                strokePaint.strokeWidth = 12f + 14f * depth
                canvas.drawCircle(sx, sy, rr, strokePaint)

                // Vivid beveled main portal ring
                strokePaint.color = ColorUtils.setAlphaComponent(mainColor, alpha)
                strokePaint.strokeWidth = 6f + 9f * depth
                canvas.drawCircle(sx, sy, rr, strokePaint)

                // Bright white specular inner edge
                strokePaint.color = Color.argb((alpha * 0.85f).toInt(), 240, 249, 255)
                strokePaint.strokeWidth = (2.2f + 2.5f * depth)
                canvas.drawCircle(sx, sy, rr * 0.88f, strokePaint)

                // 4 cardinal chevron tick markers on active target ring
                if (isTarget && p > 0.28f) {
                    strokePaint.color = Color.argb(alpha, 255, 255, 255)
                    strokePaint.strokeWidth = 3.5f + 2.5f * depth
                    val tickIn = rr * 1.04f
                    val tickOut = rr * 1.24f
                    canvas.drawLine(sx, sy - tickIn, sx, sy - tickOut, strokePaint)
                    canvas.drawLine(sx, sy + tickIn, sx, sy + tickOut, strokePaint)
                    canvas.drawLine(sx - tickIn, sy, sx - tickOut, sy, strokePaint)
                    canvas.drawLine(sx + tickIn, sy, sx + tickOut, sy, strokePaint)
                }

                // Floating center prize badge (3D Sun for Golden Thermal, 3D Star for Standard Ring)
                val centerBmp = if (golden) assets.sun else assets.star
                val badgeR = rr * (if (golden) 0.34f else 0.28f)
                paint.color = Color.argb((alpha * 0.34f).toInt(), 7, 22, 43)
                canvas.drawCircle(sx, sy, badgeR * 1.12f, paint)
                if (centerBmp != null) {
                    canvas.withSave {
                        translate(sx, sy)
                        rotate(sin(logic.elapsedMs * 0.004f + obj.id) * 14f)
                        bitmapPaint.alpha = alpha
                        spriteRect.set(-badgeR, -badgeR, badgeR, badgeR)
                        drawBitmap(centerBmp, null, spriteRect, bitmapPaint)
                        bitmapPaint.alpha = 255
                    }
                }
            }
        }
    }

    private fun drawGliderReticle(canvas: Canvas) {
        val gx = CENTER_X + logic.gliderX * 430f
        val gy = HORIZON_Y + logic.gliderY * 220f
        val tilt = logic.bankInput * 28f
        val boosted = logic.flapBoostMs > 0L || feverActive
        val trailColor = if (boosted) 0xFFFACC15.toInt() else 0xFF38BDF8.toInt()

        // Wingtip vapor ribbon trails
        if (trailCount >= 2) {
            for (i in 1 until trailCount) {
                val idxPrev = (trailHead - i + trailCap) % trailCap
                val idxCurr = (trailHead - i - 1 + trailCap) % trailCap
                val frac = 1f - i / trailCount.toFloat()
                strokePaint.color = ColorUtils.setAlphaComponent(trailColor, (frac * 185f).toInt().coerceIn(0, 255))
                strokePaint.strokeWidth = 2f + 7f * frac
                canvas.drawLine(leftTrailX[idxPrev], leftTrailY[idxPrev], leftTrailX[idxCurr], leftTrailY[idxCurr], strokePaint)
                canvas.drawLine(rightTrailX[idxPrev], rightTrailY[idxPrev], rightTrailX[idxCurr], rightTrailY[idxCurr], strokePaint)
            }
        }

        // Subtle off-target steering chevron pointing toward next ring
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
                    strokePaint.color = 0xAA07162B.toInt()
                    strokePaint.strokeWidth = 9f
                    path.rewind()
                    path.moveTo(-12f, -14f)
                    path.lineTo(12f, 0f)
                    path.lineTo(-12f, 14f)
                    drawPath(path, strokePaint)
                    strokePaint.color = if (target.isGolden) 0xFFFACC15.toInt() else 0xFF7DD3FC.toInt()
                    strokePaint.strokeWidth = 4.5f
                    drawPath(path, strokePaint)
                }
            }
        }

        // Heroic dark-outlined Delta Hang-Glider wing reticle
        canvas.withSave {
            translate(gx, gy)
            rotate(tilt)

            // Delta canopy polygon
            path.rewind()
            path.moveTo(0f, -34f)
            path.lineTo(-116f, 22f)
            path.lineTo(-34f, 6f)
            path.lineTo(0f, 24f)
            path.lineTo(34f, 6f)
            path.lineTo(116f, 22f)
            path.close()

            // Drop shadow below glider
            withSave {
                translate(0f, 9f)
                paint.color = 0x66061326
                drawPath(path, paint)
            }

            // Bold outer dark contrast rim so wing pops vividly over bright white snow
            strokePaint.color = 0xFF0A1426.toInt()
            strokePaint.strokeWidth = 9f
            drawPath(path, strokePaint)

            // Main aerodynamic sail fill
            paint.color = if (boosted) 0xFFF59E0B.toInt() else 0xFF0284C7.toInt()
            drawPath(path, paint)

            // Vibrant nose-to-tip trim stripes
            strokePaint.color = if (boosted) 0xFFFEF08A.toInt() else 0xFFF97316.toInt()
            strokePaint.strokeWidth = 7f
            drawLine(-86f, 10f, -112f, 21f, strokePaint)
            drawLine(86f, 10f, 112f, 21f, strokePaint)

            // Titanium leading edge highlight
            strokePaint.color = Color.WHITE
            strokePaint.strokeWidth = 4.5f
            drawLine(-114f, 21f, 0f, -33f, strokePaint)
            drawLine(0f, -33f, 114f, 21f, strokePaint)

            // Wingtip beacons
            paint.color = if (boosted) 0xFFFEF08A.toInt() else 0xFF7DD3FC.toInt()
            drawCircle(-116f, 22f, 6.5f, paint)
            drawCircle(116f, 22f, 6.5f, paint)

            // Central cockpit pod
            paint.color = 0xFF0A1426.toInt()
            drawCircle(0f, -4f, 15f, paint)
            paint.color = if (boosted) 0xFFFACC15.toInt() else 0xFF38BDF8.toInt()
            drawCircle(0f, -4f, 11f, paint)
            paint.color = Color.WHITE
            drawCircle(-3f, -7f, 4f, paint)
        }
    }

    private fun drawFlightDeck(canvas: Canvas) {
        val left = 1348f
        val top = 936f
        val right = 1894f
        val bot = 1054f
        val activeBoost = logic.flapBoostMs > 0L || feverActive
        val border = if (activeBoost) 0xFFFACC15.toInt() else 0xFF38BDF8.toInt()
        ArcadeArt.drawGlassPill(canvas, left, top, right, bot, 26f, 0xE2071526.toInt(), border, 3f)

        // Left Cockpit Artificial Horizon / Wing-Bank Dial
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

            // Sky upper half & fjord lower half
            paint.color = 0xFF0284C7.toInt()
            canvas.drawRect(-64f, -64f, 64f, pitchOffset, paint)
            paint.color = 0xFF0F766E.toInt()
            canvas.drawRect(-64f, pitchOffset, 64f, 64f, paint)

            strokePaint.color = Color.WHITE
            strokePaint.strokeWidth = 3f
            canvas.drawLine(-56f, pitchOffset, 56f, pitchOffset, strokePaint)
        }

        // Fixed wing-spread status reticle bar across dial center
        val wingColor = if (logic.wingsSpread) 0xFF4ADE80.toInt() else 0xFFF59E0B.toInt()
        strokePaint.color = wingColor
        strokePaint.strokeWidth = 4.5f
        canvas.drawLine(dialCx - 24f, dialCy, dialCx - 7f, dialCy, strokePaint)
        canvas.drawLine(dialCx + 7f, dialCy, dialCx + 24f, dialCy, strokePaint)
        paint.color = wingColor
        canvas.drawCircle(dialCx, dialCy, 4.5f, paint)

        // Metallic circular bezel around horizon dial
        strokePaint.color = 0xFF93C5FD.toInt()
        strokePaint.strokeWidth = 3f
        canvas.drawCircle(dialCx, dialCy, dialR, strokePaint)

        // Right telemetry section
        val tx = left + 118f
        val rx = right - 20f

        drawDisplayText(
            canvas,
            "SKY DECK",
            tx,
            top + 38f,
            22f,
            if (activeBoost) 0xFFFACC15.toInt() else 0xFF38BDF8.toInt(),
            Paint.Align.LEFT,
            outlineWidth = 3.5f,
        )

        val badgeText = if (feverActive) "TAILWIND ×${logic.streak}" else "${logic.ringsCleared} RINGS"
        val badgeColor = if (feverActive) 0xFFFACC15.toInt() else 0xFFBAE6FD.toInt()
        drawDisplayText(canvas, badgeText, rx, top + 38f, 20f, badgeColor, Paint.Align.RIGHT, outlineWidth = 3f)

        ArcadeArt.drawOutlinedText(
            canvas,
            "${logic.airspeedKmh} KM/H  ·  ${logic.altitudeM}M",
            tx,
            top + 70f,
            19f,
            Color.WHITE,
            Paint.Align.LEFT,
            outlineWidth = 3f,
        )

        assets.sun?.let { sunBmp ->
            spriteRect.set(rx - 58f, top + 49f, rx - 30f, top + 77f)
            canvas.drawBitmap(sunBmp, null, spriteRect, bitmapPaint)
        }
        ArcadeArt.drawOutlinedText(
            canvas,
            "${logic.thermalsCleared}",
            rx,
            top + 70f,
            20f,
            0xFFFACC15.toInt(),
            Paint.Align.RIGHT,
            outlineWidth = 3f,
        )

        // Airspeed / Boost Bar along bottom edge of pill
        val barTop = top + 86f
        val barBot = top + 98f
        paint.color = 0x88030A14.toInt()
        rect.set(tx, barTop, rx, barBot)
        canvas.drawRoundRect(rect, 6f, 6f, paint)
        val fillFrac = (logic.airspeedKmh / 132f).coerceIn(0.18f, 1f)
        paint.color = if (activeBoost) 0xFFFACC15.toInt() else 0xFF38BDF8.toInt()
        rect.set(tx, barTop, tx + (rx - tx) * fillFrac, barBot)
        canvas.drawRoundRect(rect, 6f, 6f, paint)

        // Compact wing-spread coaching pill only when arms aren't spread
        if (!logic.wingsSpread) {
            ArcadeArt.drawGlassPill(canvas, 28f, 976f, 434f, 1048f, 24f, 0xDF0F172A.toInt(), 0xFFF59E0B.toInt(), 3f)
            assets.wing?.let { wingBmp ->
                spriteRect.set(42f, 990f, 86f, 1034f)
                canvas.drawBitmap(wingBmp, null, spriteRect, bitmapPaint)
            }
            ArcadeArt.drawOutlinedText(canvas, "SPREAD ARMS LIKE WINGS!", 252f, 1020f, 22f, 0xFFFDE68A.toInt(), outlineWidth = 3.5f)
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
        const val VIDEO_ASSET = "pov_adventures/sky_glider.mp4"
        private const val CENTER_X = GameSpace.WIDTH / 2f
        private const val HORIZON_Y = 470f
        private const val TRACKING_GRACE_MS = 1_500L
    }
}
