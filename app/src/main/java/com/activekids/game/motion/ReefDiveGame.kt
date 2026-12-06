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
import com.activekids.game.Palette
import com.activekids.game.ParticleStyle
import com.activekids.game.difficultyFor
import com.activekids.settings.AppSettings
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal class ReefDiveGame(
    settings: AppSettings,
    sound: SoundFx,
    context: Context? = null,
) : TimedMotionGame(settings.copy(maxPlayers = minOf(settings.maxPlayers, 2)), sound) {
    override val kind = GameKind.REEF_DIVE
    override val scoreSound: SoundFx.Sfx? = null
    override val showWavePill = false
    override val feverPillLabel: String? = null
    override val countdownCaption = "Reach for pearls. Let jellyfish drift past."

    private val assets = ReefDiveAssets.load(context)
    private val playerCount = minOf(settings.maxPlayers, 2).coerceAtLeast(1)
    private val logic = ReefDiveLogic(playerCount, settings.difficultyFor(GameKind.REEF_DIVE))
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
    private val pearlBodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(
            -0.30f, -0.32f, 1.28f,
            intArrayOf(0xFFFFFFFF.toInt(), 0xFFE6F4FA.toInt(), 0xFF93C5D8.toInt(), 0xFF164E63.toInt()),
            floatArrayOf(0f, 0.36f, 0.78f, 1f),
            Shader.TileMode.CLAMP,
        )
    }
    private val pearlHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(
            0f, 0f, 1f,
            intArrayOf(0x4A99F6E4, 0x1E38BDF8, Color.TRANSPARENT),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
    }
    private val clamAuraPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(
            0f, 0f, 1f,
            intArrayOf(0x3AFDE68A, 0x185EEAD4, Color.TRANSPARENT),
            floatArrayOf(0f, 0.58f, 1f),
            Shader.TileMode.CLAMP,
        )
    }
    private val jellyShimmerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(
            0f, -0.15f, 1f,
            intArrayOf(0x2267E8F9, 0x12A5F3FC, Color.TRANSPARENT),
            floatArrayOf(0f, 0.52f, 1f),
            Shader.TileMode.CLAMP,
        )
    }
    private val rect = RectF()
    private val spriteRect = RectF()
    private val path = Path()
    private val videoDest = RectF(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT)
    private val oceanFallback = LinearGradient(
        0f, 0f, 0f, GameSpace.HEIGHT,
        0xFF0369A1.toInt(), 0xFF0F172A.toInt(), Shader.TileMode.CLAMP,
    )
    /** Fruit Punch-style see-through footage under a deep-water blue wash, so the skeleton stands out. */
    private val stage = SeeThroughStage(settings.sceneryOpacityPercent, tint = 0x021018, topAlpha = 0x50, bottomAlpha = 0x90, edgeAlpha = 0x90)
    private val topScrim = LinearGradient(
        0f, 0f, 0f, 165f,
        0x88041E2B.toInt(), Color.TRANSPARENT, Shader.TileMode.CLAMP,
    )
    private val botScrim = LinearGradient(
        0f, 815f, 0f, GameSpace.HEIGHT,
        Color.TRANSPARENT, 0xA8041E2B.toInt(), Shader.TileMode.CLAMP,
    )
    private val sunRayShader = LinearGradient(
        0f, 0f, 0f, 760f,
        0x26CFFAFE, Color.TRANSPARENT, Shader.TileMode.CLAMP,
    )

    override val mistakes get() = logic.collisions
    override val streak get() = logic.streak
    override val feverActive get() = logic.streak >= 5

    internal val activeItemsForSim: List<ReefItem> get() = logic.items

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
                ReefEventType.CLAM_COLLECTED -> {
                    cue(SoundFx.Sfx.REEF_CLAM)
                    cue(SoundFx.Sfx.PERFECT)
                    fx.burst(ev.x, ev.y, ParticleStyle.SPARKLE, 20, 0xFFFDE68A.toInt(), 320f, 14f, 520L)
                    fx.popup("PEARL OYSTER! +${ev.points}", ev.x, ev.y - 45f, 0xFFFACC15.toInt(), 46f, 900L)
                }
                ReefEventType.PEARL_COLLECTED -> {
                    cue(SoundFx.Sfx.REEF_PEARL)
                    fx.burst(ev.x, ev.y, ParticleStyle.BUBBLE_DROP, 14, 0xFFA5F3FC.toInt(), 260f, 12f, 450L)
                    fx.popup("+${ev.points}", ev.x, ev.y - 35f, 0xFFE0F2FE.toInt(), 40f, 700L)
                }
                ReefEventType.JELLY_ZAP -> {
                    cue(SoundFx.Sfx.REEF_ZAP)
                    fx.shake(15f, 260L)
                    fx.flash(0xFFE879F9.toInt(), 65, 200L)
                    fx.popup("JELLY STING!", ev.x, ev.y - 40f, 0xFFF5D0FE.toInt(), 48f, 950L)
                }
                ReefEventType.STREAK_MILESTONE -> {
                    cue(SoundFx.Sfx.FEVER)
                    fx.confettiShower(GameSpace.WIDTH, 18)
                    fx.popup("REEF FLOW ×${ev.streak}!", CENTER_X, 220f, 0xFF5EEAD4.toInt(), 50f, 1_000L)
                }
                ReefEventType.HEART_RECOVERED -> {
                    cue(SoundFx.Sfx.POWERUP)
                    fx.popup("CLEAR WATER!", 1560f, 175f, 0xFF4ADE80.toInt(), 44f, 1_200L)
                }
            }
        }
        return anyScore
    }

    override fun drawPlay(canvas: Canvas) {
        val driftY = sin(logic.elapsedMs / 900.0).toFloat() * 10f
        stage.scenery(canvas) {
            val drawn = videoPlayer?.drawFrame(canvas, videoDest, bitmapPaint, offsetY = driftY) == true
            if (!drawn) {
                drawFallbackOcean(canvas)
            }
        }
        stage.shade(canvas)

        drawUnderwaterAtmosphere(canvas)
        drawAmbientBubbles(canvas)
        drawReefItems(canvas)
        drawHandRings(canvas)
        drawDiveDeck(canvas)
    }

    override fun release() {
        videoPlayer?.release()
        videoPlayer = null
    }

    private fun drawUnderwaterAtmosphere(canvas: Canvas) {
        paint.shader = topScrim
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, 165f, paint)
        paint.shader = botScrim
        canvas.drawRect(0f, 815f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        paint.shader = null

        // Subtle sunlit water-caustic shafts fading smoothly into deep reef water
        val raySway = sin(logic.elapsedMs * 0.0008f) * 32f
        paint.shader = sunRayShader
        for (i in 0 until 4) {
            val topX = 280f + i * 420f + raySway * (if (i % 2 == 0) 1f else -0.7f)
            val botX = topX + 210f
            paint.alpha = (185 + ((sin(logic.elapsedMs * 0.0014 + i * 1.3) * 0.5 + 0.5) * 70)).toInt().coerceIn(0, 255)
            path.rewind()
            path.moveTo(topX - 45f, 0f)
            path.lineTo(topX + 55f, 0f)
            path.lineTo(botX + 135f, 760f)
            path.lineTo(botX - 115f, 760f)
            path.close()
            canvas.drawPath(path, paint)
        }
        paint.shader = null
        paint.alpha = 255

        // Edge-only warm pearl/zap vignettes so real reef video remains unobstructed
        if (logic.clamFlashMs > 0L) {
            val a = ((logic.clamFlashMs / 380f) * 70f).toInt().coerceIn(0, 70)
            strokePaint.color = Color.argb(a, 253, 224, 71)
            strokePaint.strokeWidth = 22f
            rect.set(11f, 11f, GameSpace.WIDTH - 11f, GameSpace.HEIGHT - 11f)
            canvas.drawRect(rect, strokePaint)
        }
        if (logic.zapFlashMs > 0L) {
            val a = ((logic.zapFlashMs / 420f) * 115f).toInt().coerceIn(0, 115)
            strokePaint.color = Color.argb(a, 217, 70, 239)
            strokePaint.strokeWidth = 26f
            rect.set(13f, 13f, GameSpace.WIDTH - 13f, GameSpace.HEIGHT - 13f)
            canvas.drawRect(rect, strokePaint)
        }
    }

    private fun drawAmbientBubbles(canvas: Canvas) {
        for (i in 0 until 12) {
            val bx = (130f + i * 155f + sin(logic.elapsedMs / 650.0 + i).toFloat() * 24f) % GameSpace.WIDTH
            val cycle = ((logic.elapsedMs * 0.085f + i * 97f) % 1080f)
            val by = GameSpace.HEIGHT - cycle
            val r = 5.5f + (i % 3) * 3.5f
            strokePaint.color = 0x50CCFBF1
            strokePaint.strokeWidth = 2f
            canvas.drawCircle(bx, by, r, strokePaint)
            paint.color = 0x88F0FDFA.toInt()
            canvas.drawCircle(bx - r * 0.34f, by - r * 0.34f, r * 0.22f, paint)
        }
    }

    private fun drawReefItems(canvas: Canvas) {
        for (item in logic.items) {
            when (item.kind) {
                ReefItemKind.PEARL -> {
                    val r = item.radius * 0.85f
                    // Soft sunlit water caustic halo
                    canvas.withSave {
                        translate(item.x, item.y)
                        scale(r * 1.48f, r * 1.48f)
                        drawCircle(0f, 0f, 1f, pearlHaloPaint)
                    }
                    // Spherical mother-of-pearl body
                    canvas.withSave {
                        translate(item.x, item.y)
                        scale(r, r)
                        drawCircle(0f, 0f, 1f, pearlBodyPaint)
                    }
                    // Delicate specular sea highlight
                    paint.color = 0xE6FFFFFF.toInt()
                    canvas.drawCircle(item.x - r * 0.30f, item.y - r * 0.32f, r * 0.17f, paint)
                }
                ReefItemKind.GOLDEN_CLAM -> {
                    val bobRot = sin(logic.elapsedMs * 0.0025f + item.phase) * 5f
                    val hs = item.radius * 1.38f
                    // Soft seawater drop shadow & sunlit caustic aura
                    paint.color = 0x28021A26
                    canvas.drawOval(item.x - hs * 0.72f, item.y + hs * 0.42f, item.x + hs * 0.76f, item.y + hs * 0.78f, paint)
                    canvas.withSave {
                        translate(item.x, item.y)
                        scale(hs * 1.15f, hs * 1.15f)
                        drawCircle(0f, 0f, 1f, clamAuraPaint)
                    }
                    val clamBmp = assets.realClam
                    if (clamBmp != null) {
                        canvas.withSave {
                            translate(item.x, item.y)
                            rotate(bobRot)
                            spriteRect.set(-hs, -hs, hs, hs)
                            drawBitmap(clamBmp, null, spriteRect, bitmapPaint)
                        }
                    } else {
                        paint.color = 0xFFD97706.toInt()
                        rect.set(item.x - hs * 0.75f, item.y - hs * 0.65f, item.x + hs * 0.75f, item.y + hs * 0.65f)
                        canvas.drawOval(rect, paint)
                        paint.color = 0xFFF8FAFC.toInt()
                        canvas.drawCircle(item.x, item.y, item.radius * 0.32f, paint)
                    }
                }
                ReefItemKind.JELLYFISH -> {
                    val pulse = sin(logic.elapsedMs * 0.0042f + item.phase)
                    val swayDeg = sin(logic.elapsedMs * 0.0020f + item.phase) * 6f
                    val r = item.radius
                    // Soft subtle translucent bioluminescence behind crystal jellyfish
                    canvas.withSave {
                        translate(item.x, item.y)
                        scale(r * 1.65f, r * 1.65f)
                        drawCircle(0f, 0f, 1f, jellyShimmerPaint)
                    }
                    val jellyBmp = assets.realJellyfish
                    if (jellyBmp != null) {
                        canvas.withSave {
                            translate(item.x, item.y)
                            rotate(swayDeg)
                            scale(1f + 0.07f * pulse, 1f - 0.06f * pulse)
                            bitmapPaint.alpha = 238
                            // real_jellyfish.webp occupies central ~44% width, so expand square dest to 1.85r x 1.85r
                            val hs = r * 1.85f
                            spriteRect.set(-hs, -hs * 0.82f, hs, hs * 1.18f)
                            drawBitmap(jellyBmp, null, spriteRect, bitmapPaint)
                            bitmapPaint.alpha = 255
                        }
                    } else {
                        paint.color = 0x88A5F3FC.toInt()
                        rect.set(item.x - r * 0.85f, item.y - r * 0.9f, item.x + r * 0.85f, item.y + r * 0.5f)
                        canvas.drawArc(rect, 180f, 180f, true, paint)
                    }
                }
            }
        }
    }

    private fun drawHandRings(canvas: Canvas) {
        val rippleFrac = (logic.elapsedMs % 1_200L) / 1_200f
        for (slot in 0 until playerCount) {
            val pose = lastPoses[slot] ?: continue
            val col = Palette.player(slot)
            for (h in pose.handPoints()) {
                // Soft inner water glow
                paint.color = ColorUtils.setAlphaComponent(col, 32)
                canvas.drawCircle(h.x, h.y, 40f, paint)

                // Expanding gentle water ripple
                val expandR = 26f + rippleFrac * 24f
                strokePaint.color = ColorUtils.setAlphaComponent(0xFFA5F3FC.toInt(), ((1f - rippleFrac) * 95f).toInt())
                strokePaint.strokeWidth = 2f
                canvas.drawCircle(h.x, h.y, expandR, strokePaint)

                // Sleek primary biometric tracer ring
                strokePaint.color = ColorUtils.setAlphaComponent(col, 175)
                strokePaint.strokeWidth = 3f
                canvas.drawCircle(h.x, h.y, 38f, strokePaint)

                // Center palm dot
                paint.color = ColorUtils.setAlphaComponent(Color.WHITE, 190)
                canvas.drawCircle(h.x, h.y, 4.5f, paint)
            }
        }
    }

    private fun drawDiveDeck(canvas: Canvas) {
        val left = 1408f
        val top = 942f
        val right = 1894f
        val bot = 1054f
        val flaring = logic.clamFlashMs > 0L || feverActive
        val border = if (flaring) 0xFFFACC15.toInt() else 0xFF2DD4BF.toInt()
        ArcadeArt.drawGlassPill(canvas, left, top, right, bot, 26f, 0xCC0A1526.toInt(), border, 2.5f)

        // Left circular ocean depth dial
        val dialCx = left + 58f
        val dialCy = top + 56f
        val dialR = 38f
        paint.color = 0xAA041524.toInt()
        canvas.drawCircle(dialCx, dialCy, dialR, paint)
        strokePaint.color = 0x33FFFFFF
        strokePaint.strokeWidth = 5f
        canvas.drawCircle(dialCx, dialCy, dialR - 6f, strokePaint)

        val depthSweep = (((logic.depthM - 6f) / 14f).coerceIn(0.15f, 1f)) * 270f
        strokePaint.color = border
        strokePaint.strokeWidth = 5.5f
        canvas.drawArc(dialCx - dialR + 6f, dialCy - dialR + 6f, dialCx + dialR - 6f, dialCy + dialR - 6f, 135f, depthSweep, false, strokePaint)

        ArcadeArt.drawOutlinedText(canvas, "${logic.depthM}M", dialCx, dialCy + 7f, 19f, Color.WHITE, outlineWidth = 3f)

        strokePaint.color = ColorUtils.setAlphaComponent(0xFF99F6E4.toInt(), 160)
        strokePaint.strokeWidth = 2f
        canvas.drawCircle(dialCx, dialCy, dialR, strokePaint)

        // Right Dive Telemetry Block
        val tx = left + 112f
        val rx = right - 20f

        ArcadeArt.drawDisplayText(
            canvas,
            "DIVE DECK",
            tx,
            top + 36f,
            21f,
            border,
            Paint.Align.LEFT,
            outlineWidth = 3f,
        )

        val badgeText = if (feverActive) "REEF ×${logic.streak}" else "${logic.treasuresCollected} FOUND"
        val badgeColor = if (feverActive) 0xFFFACC15.toInt() else 0xFFCCFBF1.toInt()
        ArcadeArt.drawOutlinedText(canvas, badgeText, rx, top + 36f, 19f, badgeColor, Paint.Align.RIGHT, outlineWidth = 3f)

        ArcadeArt.drawOutlinedText(
            canvas,
            "PEARLS ${logic.pearlsCollected}  ·  CLAMS ${logic.clamsCollected}",
            tx,
            top + 68f,
            18f,
            Color.WHITE,
            Paint.Align.LEFT,
            outlineWidth = 3f,
        )

        // Streak / dive momentum bar along bottom edge
        val barTop = top + 84f
        val barBot = top + 96f
        paint.color = 0x77030A14
        rect.set(tx, barTop, rx, barBot)
        canvas.drawRoundRect(rect, 6f, 6f, paint)
        val fillFrac = ((logic.streak % 5).takeIf { it > 0 || logic.streak == 0 }?.let { if (feverActive) 1f else 0.22f + it * 0.16f } ?: 1f)
            .coerceIn(0.20f, 1f)
        paint.color = border
        rect.set(tx, barTop, tx + (rx - tx) * fillFrac, barBot)
        canvas.drawRoundRect(rect, 6f, 6f, paint)
    }

    private fun drawFallbackOcean(canvas: Canvas) {
        paint.shader = oceanFallback
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        paint.shader = null
    }

    companion object {
        const val VIDEO_ASSET = "pov_adventures/reef_dive.mp4"
        private const val CENTER_X = GameSpace.WIDTH / 2f
        private const val TRACKING_GRACE_MS = 1_500L
    }
}
