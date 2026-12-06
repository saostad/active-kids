package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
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
import com.activekids.settings.LimbInputMode
import kotlin.math.abs
import kotlin.math.sin

internal class DinoStompGame(
    settings: AppSettings,
    sound: SoundFx,
    context: Context? = null,
) : TimedMotionGame(settings.copy(maxPlayers = minOf(settings.maxPlayers, 2)), sound) {
    override val kind = GameKind.DINO_STOMP
    override val scoreSound: SoundFx.Sfx? = null
    override val showWavePill = false
    override val feverPillLabel: String? = null
    override val countdownCaption = "Stomp the bugs. Reach up for the UFOs."

    private val assets = DinoStompAssets.load(context)
    /** Fruit Punch-style night-city wash over the camera picture, so the skeleton and invaders stand out. */
    private val stage = SeeThroughStage(settings.sceneryOpacityPercent, tint = 0x0A0612, topAlpha = 0x30, bottomAlpha = 0x80, edgeAlpha = 0x90)
    private val playerCount = minOf(settings.maxPlayers, 2).coerceAtLeast(1)
    private val logic = DinoStompLogic(playerCount, settings.difficultyFor(GameKind.DINO_STOMP))

    private var hasStartedPlay = false
    private var roarsUsed = 0
    private val lastPoses = arrayOfNulls<MotionPose>(2)
    private val handTrails = LimbTrails(playerCount, LimbInputMode.HANDS_ONLY)
    private var missingMs = 0L

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val tintedBitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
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
    private val tintFilters = mutableMapOf<Int, PorterDuffColorFilter>()

    private val streetGradient = LinearGradient(
        0f, STREET_TOP_Y, 0f, GameSpace.HEIGHT,
        intArrayOf(0xD80F172A.toInt(), 0xE81E293B.toInt(), 0xEE090D16.toInt()),
        floatArrayOf(0f, 0.45f, 1f),
        Shader.TileMode.CLAMP,
    )
    private val roarMeterGradient = LinearGradient(
        1498f, 0f, 1868f, 0f,
        intArrayOf(0xFF22D3EE.toInt(), 0xFF84CC16.toInt(), 0xFFFACC15.toInt()),
        null,
        Shader.TileMode.CLAMP,
    )
    private val leftNeonGlow = LinearGradient(
        0f, 0f, 64f, 0f,
        0x5522D3EE, 0x0022D3EE, Shader.TileMode.CLAMP,
    )
    private val rightNeonGlow = LinearGradient(
        GameSpace.WIDTH - 64f, 0f, GameSpace.WIDTH, 0f,
        0x0022D3EE, 0x5522D3EE, Shader.TileMode.CLAMP,
    )

    override val mistakes get() = logic.collisions
    override val streak get() = logic.streak
    override val feverActive get() = logic.roarCharge >= 100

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
        handTrails.update(poses)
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
                    cue(SoundFx.Sfx.DINO_STOMP)
                    fx.shake(11f, 170L)
                    val col = if (ev.isGolden) 0xFFFACC15.toInt() else 0xFF84CC16.toInt()
                    fx.burst(ev.x, ev.y, ParticleStyle.SPARKLE, 18, col, 360f, 15f, 480L)
                    fx.popup(if (ev.isGolden) "GOLD STOMP! +${ev.points}" else "STOMP! +${ev.points}", ev.x, ev.y - 68f, col, 46f, 820L)
                }
                DinoEventType.UFO_SMASHED -> {
                    cue(SoundFx.Sfx.UFO_SMASH)
                    val col = if (ev.isGolden) 0xFFFACC15.toInt() else 0xFF38BDF8.toInt()
                    fx.burst(ev.x, ev.y, ParticleStyle.SPARKLE, 20, col, 400f, 15f, 500L)
                    fx.popup(if (ev.isGolden) "GOLD SMASH! +${ev.points}" else "SMASH! +${ev.points}", ev.x, ev.y - 62f, col, 48f, 840L)
                }
                DinoEventType.MEGA_ROAR -> {
                    roarsUsed++
                    cue(SoundFx.Sfx.ROAR)
                    fx.shake(22f, 380L)
                    fx.confettiShower(GameSpace.WIDTH, 36)
                    fx.popup("MEGA ROAR! +${ev.points}", CENTER_X, 310f, 0xFFFACC15.toInt(), 64f, 1_150L)
                }
                DinoEventType.CITY_HIT -> {
                    cue(SoundFx.Sfx.BOMB)
                    fx.shake(18f, 280L)
                    fx.flash(0xFFEF4444.toInt(), 90, 220L)
                    fx.popup("CITY HIT!", CENTER_X, 720f, 0xFFFCA5A5.toInt(), 50f, 950L)
                }
                DinoEventType.STREAK_MILESTONE -> {
                    cue(SoundFx.Sfx.FEVER)
                    fx.popup("DINO COMBO ×${ev.streak}!", CENTER_X, 260f, 0xFFFFD166.toInt(), 46f, 1_000L)
                }
                DinoEventType.HEART_RECOVERED -> {
                    cue(SoundFx.Sfx.POWERUP)
                    fx.popup("CITY HERO!", ev.x, ev.y - 75f, 0xFF4ADE80.toInt(), 44f, 1_200L)
                }
            }
        }
        return anyScored
    }

    override fun drawPlay(canvas: Canvas) {
        drawSkylineBackdrop(canvas)
        drawCityArena(canvas)
        drawShockwaves(canvas)
        drawThreats(canvas)
        drawPlayerDinoEffects(canvas)
        drawMegaRoarOverlay(canvas)
        drawRoarBanner(canvas)
        drawBottomRoarMeter(canvas)
    }

    private fun drawSkylineBackdrop(canvas: Canvas) {
        // Alpha-feathered skyline exclusively across top perimeter; center camera remains sharp & bright
        assets.skylineBg?.let { bg ->
            bitmapPaint.alpha = 155
            rect.set(0f, 0f, GameSpace.WIDTH, 315f)
            canvas.drawBitmap(bg, null, rect, bitmapPaint)
            bitmapPaint.alpha = 255
        }
        stage.shade(canvas)

        paint.shader = leftNeonGlow
        canvas.drawRect(0f, 0f, 64f, GameSpace.HEIGHT, paint)
        paint.shader = rightNeonGlow
        canvas.drawRect(GameSpace.WIDTH - 64f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        paint.shader = null
    }

    private fun drawCityArena(canvas: Canvas) {
        // Protective Metro City skyline cluster anchored at bottom center
        drawMetroTowers(canvas)

        // Asphalt kaiju street across bottom edge
        paint.shader = streetGradient
        canvas.drawRect(0f, STREET_TOP_Y, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        paint.shader = null

        // Neon cyan curb line & scrolling yellow traffic dashes
        strokePaint.color = 0xAA22D3EE.toInt()
        strokePaint.strokeWidth = 5f
        canvas.drawLine(0f, STREET_TOP_Y, GameSpace.WIDTH, STREET_TOP_Y, strokePaint)

        paint.color = 0x99FACC15.toInt()
        val offset = ((playTimeMs * 0.08f) % 140f)
        var x = -offset
        while (x < GameSpace.WIDTH + 140f) {
            rect.set(x, 962f, x + 76f, 972f)
            canvas.drawRoundRect(rect, 4f, 4f, paint)
            x += 140f
        }
    }

    private fun drawMetroTowers(canvas: Canvas) {
        val hitFlash = (logic.cityShieldFlashMs / 420f).coerceIn(0f, 1f)
        val domeColor = if (hitFlash > 0f) {
            ColorUtils.blendARGB(0xFF22D3EE.toInt(), 0xFFEF4444.toInt(), hitFlash)
        } else {
            0xFF22D3EE.toInt()
        }

        // Translucent energy dome shielding the city buildings
        paint.color = ColorUtils.setAlphaComponent(domeColor, 26)
        rect.set(CENTER_X - 205f, 718f, CENTER_X + 205f, 1020f)
        canvas.drawArc(rect, 180f, 180f, true, paint)
        strokePaint.color = ColorUtils.setAlphaComponent(domeColor, 145)
        strokePaint.strokeWidth = 4f
        canvas.drawArc(rect, 180f, 180f, false, strokePaint)

        // Silhouetted skyscrapers with neon window strips
        val towers = listOf(
            floatArrayOf(828f, 796f, 892f, 912f),
            floatArrayOf(898f, 742f, 970f, 912f),
            floatArrayOf(976f, 766f, 1044f, 912f),
            floatArrayOf(1048f, 816f, 1104f, 912f),
        )
        for ((idx, t) in towers.withIndex()) {
            rect.set(t[0], t[1], t[2], t[3])
            paint.color = 0xDC0F172A.toInt()
            canvas.drawRoundRect(rect, 10f, 10f, paint)
            strokePaint.color = ColorUtils.setAlphaComponent(domeColor, 130)
            strokePaint.strokeWidth = 2.5f
            canvas.drawRoundRect(rect, 10f, 10f, strokePaint)

            // Lit cyberpunk skyscraper windows
            paint.color = if (idx % 2 == 0) 0xBBFACC15.toInt() else 0xBB38BDF8.toInt()
            var wy = t[1] + 18f
            while (wy < STREET_TOP_Y - 16f) {
                canvas.drawRect(t[0] + 12f, wy, t[0] + 24f, wy + 12f, paint)
                canvas.drawRect(t[2] - 24f, wy, t[2] - 12f, wy + 12f, paint)
                wy += 26f
            }
        }
        // Central tower spire beacon
        strokePaint.color = domeColor
        strokePaint.strokeWidth = 4f
        canvas.drawLine(CENTER_X - 26f, 742f, CENTER_X - 26f, 718f, strokePaint)
        paint.color = 0xFFFACC15.toInt()
        canvas.drawCircle(CENTER_X - 26f, 716f, 5f + sin(playTimeMs * 0.015f) * 2f, paint)
    }

    private fun drawShockwaves(canvas: Canvas) {
        for (s in logic.shockwaves) {
            val prog = 1f - (s.lifeMs.toFloat() / s.maxLifeMs.coerceAtLeast(1L))
            val alpha = ((1f - prog) * 230f).toInt().coerceIn(0, 235)
            val curR = 32f + s.maxRadius * prog

            if (s.isAerial) {
                strokePaint.color = ColorUtils.setAlphaComponent(s.color, alpha)
                strokePaint.strokeWidth = (10f * (1f - prog)).coerceAtLeast(2f)
                canvas.drawCircle(s.x, s.y, curR, strokePaint)
                assets.fxBolt?.let { bolt ->
                    if (prog < 0.65f) {
                        bitmapPaint.alpha = ((1f - prog / 0.65f) * 235f).toInt().coerceIn(0, 240)
                        val r = 52f + prog * 40f
                        spriteRect.set(s.x - r, s.y - r, s.x + r, s.y + r)
                        canvas.drawBitmap(bolt, null, spriteRect, bitmapPaint)
                        bitmapPaint.alpha = 255
                    }
                }
            } else {
                // Ground seismic shockwave ellipse + dust/boom burst
                strokePaint.color = ColorUtils.setAlphaComponent(s.color, alpha)
                strokePaint.strokeWidth = (12f * (1f - prog)).coerceAtLeast(2.5f)
                rect.set(s.x - curR, s.y + 18f - curR * 0.32f, s.x + curR, s.y + 18f + curR * 0.32f)
                canvas.drawOval(rect, strokePaint)
                assets.fxBoom?.let { boom ->
                    if (prog < 0.6f) {
                        bitmapPaint.alpha = ((1f - prog / 0.6f) * 235f).toInt().coerceIn(0, 240)
                        val br = 48f + prog * 36f
                        spriteRect.set(s.x - br, s.y - 36f - br * 0.4f, s.x + br, s.y + 18f)
                        canvas.drawBitmap(boom, null, spriteRect, bitmapPaint)
                        bitmapPaint.alpha = 255
                    }
                }
            }
        }
    }

    private fun drawThreats(canvas: Canvas) {
        val pulse = 0.5f + 0.5f * abs(sin(playTimeMs * 0.01f))
        for (t in logic.threats) {
            if (t.kind == DinoThreatKind.BUG) {
                val bob = sin(playTimeMs / 90.0 + t.id).toFloat() * 7f
                val rock = sin(playTimeMs / 100.0 + t.id).toFloat() * 7f
                val ringCol = if (t.isGolden) 0xFFFACC15.toInt() else 0xFF84CC16.toInt()

                // Ground contact shadow + pulsing Stomp Target Ring under street invader
                paint.color = 0x77000000
                rect.set(t.x - 54f, 926f, t.x + 54f, 956f)
                canvas.drawOval(rect, paint)
                strokePaint.color = ColorUtils.setAlphaComponent(ringCol, (165 + pulse * 85f).toInt())
                strokePaint.strokeWidth = 5f
                rect.set(t.x - 66f, 922f, t.x + 66f, 960f)
                canvas.drawOval(rect, strokePaint)

                if (t.isGolden) {
                    drawGoldenSparkHalo(canvas, t.x, t.y - 10f + bob, 68f)
                }

                val sprite: Bitmap? = when (t.variant % 3) {
                    0 -> assets.robot
                    1 -> assets.beetle
                    else -> assets.bug
                }
                if (sprite != null) {
                    canvas.withSave {
                        translate(t.x, t.y - 12f + bob)
                        rotate(rock)
                        if (t.variant % 3 == 2 && t.vx > 0f) scale(-1f, 1f)
                        spriteRect.set(-64f, -64f, 64f, 64f)
                        drawBitmap(sprite, null, spriteRect, bitmapPaint)
                    }
                } else {
                    paint.color = ringCol
                    rect.set(t.x - 56f, t.y - 42f + bob, t.x + 56f, t.y + 30f + bob)
                    canvas.drawRoundRect(rect, 26f, 26f, paint)
                }
            } else {
                val hover = sin(playTimeMs / 160.0 + t.id).toFloat() * 14f
                val ringCol = if (t.isGolden) 0xFFFACC15.toInt() else 0xFF38BDF8.toInt()
                val cy = t.y + hover

                // Soft translucent alien tractor-beam shimmer below UFO
                paint.shader = LinearGradient(
                    t.x, cy + 12f, t.x, cy + 165f,
                    ColorUtils.setAlphaComponent(ringCol, 72),
                    0x0038BDF8,
                    Shader.TileMode.CLAMP,
                )
                path.reset()
                path.moveTo(t.x - 24f, cy + 12f)
                path.lineTo(t.x + 24f, cy + 12f)
                path.lineTo(t.x + 68f, cy + 165f)
                path.lineTo(t.x - 68f, cy + 165f)
                path.close()
                canvas.drawPath(path, paint)
                paint.shader = null

                // Crisp Punch Target Ring around saucer
                strokePaint.color = ColorUtils.setAlphaComponent(ringCol, (165 + pulse * 85f).toInt())
                strokePaint.strokeWidth = 4.5f
                canvas.drawCircle(t.x, cy, t.radius + 14f + pulse * 6f, strokePaint)

                if (t.isGolden) {
                    drawGoldenSparkHalo(canvas, t.x, cy, 76f)
                }

                val ufo = assets.ufo
                if (ufo != null) {
                    canvas.withSave {
                        translate(t.x, cy)
                        rotate(if (t.vx >= 0f) 7f else -7f)
                        spriteRect.set(-66f, -66f, 66f, 66f)
                        drawBitmap(ufo, null, spriteRect, bitmapPaint)
                    }
                } else {
                    paint.color = ringCol
                    canvas.drawCircle(t.x, cy - 14f, 28f, paint)
                    paint.color = 0xFF94A3B8.toInt()
                    rect.set(t.x - 62f, cy - 8f, t.x + 62f, cy + 24f)
                    canvas.drawRoundRect(rect, 18f, 18f, paint)
                }
            }
        }
    }

    private fun drawGoldenSparkHalo(canvas: Canvas, cx: Float, cy: Float, radius: Float) {
        assets.fxSpark?.let { spark ->
            canvas.withSave {
                translate(cx, cy)
                rotate((playTimeMs * 0.06f) % 360f)
                tintedBitmapPaint.colorFilter = tintFilter(0xFFFACC15.toInt())
                tintedBitmapPaint.alpha = 185
                spriteRect.set(-radius, -radius, radius, radius)
                drawBitmap(spark, null, spriteRect, tintedBitmapPaint)
                tintedBitmapPaint.colorFilter = null
                tintedBitmapPaint.alpha = 255
            }
        }
    }

    private fun drawPlayerDinoEffects(canvas: Canvas) {
        val roarReady = logic.roarCharge >= 100
        handTrails.draw(canvas, if (roarReady) 0xFFFEF08A.toInt() else Color.WHITE)
        for (slot in 0 until playerCount) {
            val pose = lastPoses[slot] ?: continue
            val pColor = Palette.player(slot)
            val stomping = logic.footStompFlashMs[slot] > 0L

            // Glowing Kaiju Dino Footprint pads + 3 dino toes on feet
            for (ft in pose.footPoints()) {
                val r = if (stomping) 46f else 30f
                val fillCol = if (stomping) 0xFF84CC16.toInt() else pColor
                val edgeCol = if (stomping) 0xFFFACC15.toInt() else pColor
                paint.color = ColorUtils.setAlphaComponent(fillCol, if (stomping) 125 else 72)
                rect.set(ft.x - r, ft.y - r * 0.44f, ft.x + r, ft.y + r * 0.44f)
                canvas.drawOval(rect, paint)
                strokePaint.color = ColorUtils.setAlphaComponent(edgeCol, 225)
                strokePaint.strokeWidth = if (stomping) 5.5f else 3.5f
                canvas.drawOval(rect, strokePaint)

                // Three chunky dino claw toes above the foot pad
                val toeR = if (stomping) 11f else 7.5f
                paint.color = ColorUtils.setAlphaComponent(edgeCol, 215)
                for (dx in floatArrayOf(-r * 0.56f, 0f, r * 0.56f)) {
                    val ty = ft.y - r * 0.56f - (if (dx == 0f) 6f else 0f)
                    canvas.drawCircle(ft.x + dx, ty, toeR, paint)
                }
            }

            // Glowing Dino Punch Rings on hands for slapping UFOs
            val handColor = if (roarReady) 0xFFFACC15.toInt() else pColor
            for (hand in pose.handPoints()) {
                paint.color = ColorUtils.setAlphaComponent(handColor, 54)
                canvas.drawCircle(hand.x, hand.y, 26f, paint)
                strokePaint.color = ColorUtils.setAlphaComponent(handColor, 200)
                strokePaint.strokeWidth = 3.5f
                canvas.drawCircle(hand.x, hand.y, 26f, strokePaint)
            }

            // Upward arrow cue above shoulders when Mega Roar is ready!
            if (roarReady) {
                val bob = sin(playTimeMs * 0.015f) * 8f
                drawDisplayText(
                    canvas,
                    "▲  HANDS UP!  ▲",
                    pose.shoulderCenter.x,
                    pose.shoulderCenter.y - 110f + bob,
                    24f,
                    0xFFFDE047.toInt(),
                    outlineWidth = 4f,
                )
            }
        }
    }

    private fun drawMegaRoarOverlay(canvas: Canvas) {
        if (logic.roarWaveMs <= 0L) return
        val prog = 1f - (logic.roarWaveMs / 750f).coerceIn(0f, 1f)
        val alpha = ((1f - prog * 0.85f) * 235f).toInt().coerceIn(0, 240)

        strokePaint.color = ColorUtils.setAlphaComponent(0xFFFACC15.toInt(), alpha)
        strokePaint.strokeWidth = 18f * (1f - prog) + 4f
        canvas.drawCircle(CENTER_X, 520f, 180f + prog * 880f, strokePaint)

        assets.trex?.let { trex ->
            canvas.withSave {
                val scale = 1f + prog * 0.35f
                translate(CENTER_X, 420f)
                scale(scale, scale)
                bitmapPaint.alpha = alpha
                spriteRect.set(-100f, -100f, 100f, 100f)
                drawBitmap(trex, null, spriteRect, bitmapPaint)
                bitmapPaint.alpha = 255
            }
        }
    }

    private fun drawRoarBanner(canvas: Canvas) {
        if (logic.roarCharge < 100) return
        // The roar meter still glows when ready; the how-to banner only coaches the first few roars.
        if (!hints.show("dino-roar", roarsUsed)) return
        val pulse = 0.5f + 0.5f * abs(sin(playTimeMs * 0.012f))
        val border = ColorUtils.blendARGB(0xFFF59E0B.toInt(), 0xFFFEF08A.toInt(), pulse)
        val left = CENTER_X - 320f
        val top = 182f
        val right = CENTER_X + 320f
        val bot = 244f
        ArcadeArt.drawGlassPill(canvas, left, top, right, bot, 22f, 0xE63B1D06.toInt(), border, 3.5f)
        assets.trex?.let { bm ->
            spriteRect.set(left + 16f, top + 8f, left + 62f, top + 54f)
            canvas.drawBitmap(bm, null, spriteRect, bitmapPaint)
            spriteRect.set(right - 62f, top + 8f, right - 16f, top + 54f)
            canvas.drawBitmap(bm, null, spriteRect, bitmapPaint)
        }
        drawDisplayText(canvas, "HANDS UP FOR MEGA ROAR!", CENTER_X, top + 41f, 27f, 0xFFFEF08A.toInt(), outlineWidth = 4.5f)
    }

    private fun drawBottomRoarMeter(canvas: Canvas) {
        val ready = logic.roarCharge >= 100
        val borderCol = if (ready) 0xFFFACC15.toInt() else 0xFF84CC16.toInt()
        ArcadeArt.drawGlassPill(canvas, 1388f, 944f, 1892f, 1052f, 26f, 0xE20B1622.toInt(), borderCol, 3f)

        val bob = if (logic.roarCharge > 0) sin(playTimeMs * 0.014f) * 3.5f else 0f
        val trex = assets.trex
        if (trex != null) {
            spriteRect.set(1406f, 956f + bob, 1488f, 1038f + bob)
            canvas.drawBitmap(trex, null, spriteRect, bitmapPaint)
        } else {
            paint.color = borderCol
            canvas.drawCircle(1447f, 998f + bob, 26f, paint)
        }

        val label = if (ready) "MEGA ROAR READY!" else "ROAR METER"
        drawDisplayText(
            canvas,
            label,
            1498f,
            986f,
            26f,
            if (ready) 0xFFFACC15.toInt() else Color.WHITE,
            Paint.Align.LEFT,
            outlineWidth = 4f,
        )
        ArcadeArt.drawOutlinedText(
            canvas,
            "${logic.stompsCount} KO · ${logic.roarCharge}%",
            1868f,
            986f,
            22f,
            0xFFBEF264.toInt(),
            Paint.Align.RIGHT,
            outlineWidth = 3.5f,
        )

        rect.set(1498f, 1004f, 1868f, 1034f)
        paint.color = 0xAA070E1A.toInt()
        canvas.drawRoundRect(rect, 15f, 15f, paint)
        val frac = (logic.roarCharge / 100f).coerceIn(0f, 1f)
        if (frac > 0.01f) {
            val fillRight = 1498f + (1868f - 1498f) * frac
            rect.set(1498f, 1004f, fillRight, 1034f)
            paint.shader = roarMeterGradient
            canvas.drawRoundRect(rect, 15f, 15f, paint)
            paint.shader = null
            if (fillRight - 1498f > 20f) {
                rect.set(1504f, 1007f, fillRight - 6f, 1016f)
                paint.color = 0x55FFFFFF
                canvas.drawRoundRect(rect, 6f, 6f, paint)
            }
        }
        strokePaint.color = 0x88FFFFFF.toInt()
        strokePaint.strokeWidth = 2f
        rect.set(1498f, 1004f, 1868f, 1034f)
        canvas.drawRoundRect(rect, 15f, 15f, strokePaint)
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

    private fun tintFilter(color: Int): PorterDuffColorFilter =
        tintFilters.getOrPut(color) { PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN) }

    private companion object {
        const val CENTER_X = GameSpace.WIDTH / 2f
        const val STREET_TOP_Y = 910f
        const val TRACKING_GRACE_MS = 1_500L
    }
}
