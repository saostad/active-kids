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
import com.activekids.game.DisplayFont
import com.activekids.game.GameKind
import com.activekids.game.GameSpace
import com.activekids.game.Palette
import com.activekids.game.ParticleStyle
import com.activekids.game.difficultyFor
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import com.activekids.settings.AppSettings
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

internal class FloorIsLavaGame(
    settings: AppSettings,
    sound: SoundFx,
    context: Context? = null,
) : TimedMotionGame(settings.copy(maxPlayers = minOf(settings.maxPlayers, 3)), sound) {
    override val kind = GameKind.FLOOR_IS_LAVA
    override val scoreSound: SoundFx.Sfx? = null
    override val showWavePill = false
    override val countdownCaption
        get() = tr(
            "Step onto green rocks before the lava rises.",
            "پیش از بالا آمدن گدازه روی سنگ‌های سبز برو!",
        )

    private val assets = FloorIsLavaAssets.load(context)
    private val displayTypeface = assets.displayTypeface ?: Typeface.DEFAULT_BOLD
    /** Fruit Punch-style smoky cavern wash over the camera picture, so the skeleton and stones stand out. */
    private val stage = SeeThroughStage(settings.sceneryOpacityPercent, tint = 0x120604, topAlpha = 0x30, bottomAlpha = 0x80, edgeAlpha = 0x90)
    private val playerCount = minOf(settings.maxPlayers, 3).coerceAtLeast(1)
    private val logic = FloorIsLavaLogic(
        playerCount = playerCount,
        jumpFraction = settings.runnerJumpPercent / 100f,
        difficulty = settings.difficultyFor(GameKind.FLOOR_IS_LAVA),
    )

    private var hasStartedPlay = false
    private val lastPoses = arrayOfNulls<MotionPose>(3)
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

    private val lavaGradient = LinearGradient(
        0f, LAVA_SURFACE_Y - 12f, 0f, GameSpace.HEIGHT,
        intArrayOf(0xCCB91C1C.toInt(), 0xE6EA580C.toInt(), 0xF5F59E0B.toInt()),
        floatArrayOf(0f, 0.45f, 1f),
        Shader.TileMode.CLAMP,
    )
    private val shieldMeterGradient = LinearGradient(
        1498f, 0f, 1868f, 0f,
        intArrayOf(0xFFEA580C.toInt(), 0xFFF59E0B.toInt(), 0xFFFDE047.toInt()),
        null,
        Shader.TileMode.CLAMP,
    )
    private val leftCavernGlow = LinearGradient(
        0f, 0f, 92f, 0f,
        0x77DC2626.toInt(), 0x00DC2626, Shader.TileMode.CLAMP,
    )
    private val rightCavernGlow = LinearGradient(
        GameSpace.WIDTH - 92f, 0f, GameSpace.WIDTH, 0f,
        0x00DC2626, 0x77DC2626.toInt(), Shader.TileMode.CLAMP,
    )

    override val mistakes get() = logic.collisions
    override val streak get() = logic.streak
    override val feverActive get() = logic.streak >= 4
    override val feverPillLabel
        get() = if (logic.streak >= 4) {
            tr("SURVIVOR ×${logic.streak}", "قهرمان ×${AppLocale.num(logic.streak)}")
        } else {
            null
        }

    internal val safeStoneXsForSim: List<Float> get() = logic.safeStoneXs()
    internal val gemStoneXForSim: Float? get() = logic.gemStoneIndex?.let { logic.stoneXs[it] }
    internal val phaseForSim: LavaPhase get() = logic.phase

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
                LavaEventType.GEM_COLLECTED -> {
                    cue(SoundFx.Sfx.GEM_CHIME)
                    val burstCol = when (ev.gemTier) {
                        LavaGemTier.EMERALD -> 0xFF4ADE80.toInt()
                        LavaGemTier.SAPPHIRE -> 0xFF38BDF8.toInt()
                        LavaGemTier.CROWN_RELIC -> 0xFFFACC15.toInt()
                    }
                    fx.burst(ev.x, ev.y, ParticleStyle.SPARKLE, 18, burstCol, 340f, 14f, 480L)
                    fx.popup("${ev.gemTier.label}! +${AppLocale.num(ev.points)}", ev.x, ev.y - 68f, burstCol, 44f, 840L)
                }
                LavaEventType.PHASE_WARNING -> {
                    cue(SoundFx.Sfx.STONE_CRACK)
                }
                LavaEventType.PHASE_ERUPTION -> {
                    cue(SoundFx.Sfx.LAVA_ERUPT)
                    fx.shake(12f, 240L)
                }
                LavaEventType.WAVE_SAFE -> {
                    if (ev.airborneSave) {
                        cue(SoundFx.Sfx.JUMP)
                        fx.burst(ev.x, ev.y, ParticleStyle.EMBER, 18, 0xFFFACC15.toInt(), 320f, 14f, 460L)
                        fx.popup(tr("AIR SAVE! +${ev.points}", "پرش نجات! +${AppLocale.num(ev.points)}"), ev.x, ev.y - 72f, 0xFFFDE047.toInt(), 46f, 860L)
                    } else {
                        cue(SoundFx.Sfx.CLEAR)
                        fx.burst(ev.x, ev.y, ParticleStyle.SPARKLE, 14, 0xFF4ADE80.toInt(), 280f, 12f, 420L)
                        fx.popup(tr("SAFE! +${ev.points}", "امن! +${AppLocale.num(ev.points)}"), ev.x, ev.y - 65f, 0xFF4ADE80.toInt(), 44f, 800L)
                    }
                }
                LavaEventType.SHIELD_READY -> {
                    cue(SoundFx.Sfx.POWERUP)
                    fx.popup(tr("MAGMA SHIELD READY!", "سپر گدازه آماده است!"), GameSpace.WIDTH - 360f, 895f, 0xFFFACC15.toInt(), 40f, 1_100L)
                }
                LavaEventType.SHIELD_SAVED -> {
                    cue(SoundFx.Sfx.SHIELD)
                    fx.burst(ev.x, ev.y, ParticleStyle.RING, 16, 0xFFFACC15.toInt(), 300f, 12f, 460L)
                    fx.popup(tr("SHIELD SAVED! +1", "سپر نجاتت داد! +۱"), ev.x, ev.y - 72f, 0xFFFDE047.toInt(), 44f, 900L)
                }
                LavaEventType.LAVA_BURN -> {
                    cue(SoundFx.Sfx.HIT)
                    fx.shake(18f, 300L)
                    fx.flash(0xFFEF4444.toInt(), 95, 220L)
                    fx.burst(ev.x, ev.y, ParticleStyle.SPARKLE, 16, 0xFFFB7185.toInt(), 300f, 12f, 420L)
                    fx.popup(tr("HOT LAVA!", "گدازه داغ!"), ev.x, ev.y - 80f, 0xFFFCA5A5.toInt(), 50f, 950L)
                }
                LavaEventType.HEART_RECOVERED -> {
                    cue(SoundFx.Sfx.POWERUP)
                    fx.popup(tr("FIREPROOF!", "ضدآتش!"), ev.x, ev.y - 95f, 0xFF4ADE80.toInt(), 44f, 1_200L)
                }
            }
        }
        return anyScored
    }

    override fun drawPlay(canvas: Canvas) {
        drawVolcanicBackdrop(canvas)
        drawLavaFloor(canvas)
        drawSteppingStones(canvas)
        drawHoveringGem(canvas)
        drawPlayerFeetMarkers(canvas)
        drawPhaseBanner(canvas)
        drawBottomShieldMeter(canvas)
    }

    private fun drawVolcanicBackdrop(canvas: Canvas) {
        // Soft volcanic sunrise mist exclusively across upper perimeter; fades cleanly to 0 before player center.
        assets.lavaBg?.let { bg ->
            val topAlpha = when (logic.phase) {
                LavaPhase.SAFE -> 82
                LavaPhase.WARNING -> 115
                LavaPhase.ERUPTION -> 148
            }
            bitmapPaint.alpha = topAlpha
            rect.set(0f, 0f, GameSpace.WIDTH, 320f)
            canvas.drawBitmap(bg, null, rect, bitmapPaint)
            bitmapPaint.alpha = 255
        }
        stage.shade(canvas)

        // Subtle heat glow along extreme left & right room borders during Warning/Eruption
        val edgeIntensity = when (logic.phase) {
            LavaPhase.SAFE -> 0.25f
            LavaPhase.WARNING -> 0.55f + 0.25f * sin(playTimeMs * 0.01f)
            LavaPhase.ERUPTION -> 0.95f
        }
        paint.shader = leftCavernGlow
        paint.alpha = (edgeIntensity * 195f).toInt().coerceIn(0, 220)
        canvas.drawRect(0f, 0f, 92f, GameSpace.HEIGHT, paint)
        paint.shader = rightCavernGlow
        canvas.drawRect(GameSpace.WIDTH - 92f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        paint.shader = null
        paint.alpha = 255

        if (logic.phase == LavaPhase.ERUPTION) {
            val pulse = 120 + (sin(playTimeMs * 0.018f) * 65f).toInt()
            strokePaint.color = Color.argb(pulse.coerceIn(70, 210), 251, 146, 60)
            strokePaint.strokeWidth = 9f
            rect.set(16f, 12f, GameSpace.WIDTH - 16f, GameSpace.HEIGHT - 12f)
            canvas.drawRoundRect(rect, 22f, 22f, strokePaint)
        }
    }

    private fun drawLavaFloor(canvas: Canvas) {
        val boilAlpha = when (logic.phase) {
            LavaPhase.SAFE -> 165
            LavaPhase.WARNING -> 200
            LavaPhase.ERUPTION -> 235
        }
        paint.shader = lavaGradient
        paint.alpha = boilAlpha
        canvas.drawRect(0f, LAVA_SURFACE_Y, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        paint.shader = null
        paint.alpha = 255

        // Dual-layer scrolling molten magma texture
        assets.tileLava?.let { tile ->
            val tileSize = 256f
            val scroll1 = ((playTimeMs * 0.055f) % tileSize)
            val scroll2 = ((playTimeMs * 0.032f) % tileSize)
            canvas.withSave {
                clipRect(0f, LAVA_SURFACE_Y + 4f, GameSpace.WIDTH, GameSpace.HEIGHT)
                bitmapPaint.alpha = when (logic.phase) {
                    LavaPhase.SAFE -> 92
                    LavaPhase.WARNING -> 130
                    LavaPhase.ERUPTION -> 175
                }
                var x = -scroll1
                while (x < GameSpace.WIDTH + tileSize) {
                    rect.set(x, LAVA_SURFACE_Y, x + tileSize, GameSpace.HEIGHT + 16f)
                    drawBitmap(tile, null, rect, bitmapPaint)
                    x += tileSize
                }
                bitmapPaint.alpha = when (logic.phase) {
                    LavaPhase.SAFE -> 55
                    LavaPhase.WARNING -> 82
                    LavaPhase.ERUPTION -> 110
                }
                var x2 = tileSize - scroll2
                while (x2 > -tileSize) {
                    rect.set(x2, LAVA_SURFACE_Y + 38f, x2 + tileSize, GameSpace.HEIGHT + 24f)
                    drawBitmap(tile, null, rect, bitmapPaint)
                    x2 -= tileSize
                }
                bitmapPaint.alpha = 255
            }
        }

        // Glowing undulating molten shoreline ribbon
        path.reset()
        path.moveTo(0f, LAVA_SURFACE_Y + sin(playTimeMs * 0.004f) * 5f)
        var wx = 0f
        while (wx <= GameSpace.WIDTH + 60f) {
            val wy = LAVA_SURFACE_Y +
                sin(wx * 0.008f + playTimeMs * 0.0045f) * 5.5f +
                cos(wx * 0.015f - playTimeMs * 0.003f) * 3f
            path.lineTo(wx, wy)
            wx += 60f
        }
        strokePaint.color = 0xCCEA580C.toInt()
        strokePaint.strokeWidth = 10f
        canvas.drawPath(path, strokePaint)
        strokePaint.color = 0xEEFACC15.toInt()
        strokePaint.strokeWidth = 3.5f
        canvas.drawPath(path, strokePaint)

        // Boiling magma bubbles
        val bubbleCount = if (logic.phase == LavaPhase.ERUPTION) 14 else 10
        for (i in 0 until bubbleCount) {
            val life = ((playTimeMs * (0.00055f + (i % 3) * 0.00018f) + i * 0.29f) % 1f)
            val bx = 95f + ((i * 179f + playTimeMs * 0.025f * if (i % 2 == 0) 1f else -0.6f) % (GameSpace.WIDTH - 190f) + (GameSpace.WIDTH - 190f)) % (GameSpace.WIDTH - 190f)
            val by = 1045f - life * 190f
            val r = (10f + (i % 4) * 5f) * (0.55f + life * 0.7f)
            val alpha = ((1f - (life - 0.72f).coerceAtLeast(0f) / 0.28f) * boilAlpha).toInt().coerceIn(0, 235)
            paint.color = ColorUtils.setAlphaComponent(0xFFF97316.toInt(), alpha)
            canvas.drawCircle(bx, by, r, paint)
            paint.color = ColorUtils.setAlphaComponent(0xFFFDE047.toInt(), (alpha * 0.85f).toInt())
            canvas.drawCircle(bx, by, r * 0.56f, paint)
            paint.color = ColorUtils.setAlphaComponent(Color.WHITE, (alpha * 0.75f).toInt())
            canvas.drawCircle(bx - r * 0.24f, by - r * 0.24f, r * 0.22f, paint)
        }
    }

    private fun drawSteppingStones(canvas: Canvas) {
        val pulse = 0.5f + 0.5f * abs(sin(playTimeMs / 130.0)).toFloat()
        val halfW = logic.stoneHalfW

        for (i in logic.stoneXs.indices) {
            val sx = logic.stoneXs[i]
            val inDanger = i in logic.dangerIndices
            val sink = logic.stoneSink[i].coerceIn(0f, 1f)
            val tremble = logic.stoneTremble[i].coerceIn(0f, 1f)

            val shakeX = if (tremble > 0.01f) sin(playTimeMs * 0.095f + i * 2.1f) * tremble * 6.5f else 0f
            val shakeY = if (tremble > 0.01f) cos(playTimeMs * 0.12f + i * 1.7f) * tremble * 3.5f else 0f
            val cx = sx + shakeX
            val sinkY = sink * 145f

            if (sink < 0.88f) {
                drawBasaltIsland(canvas, i, cx, halfW, sinkY + shakeY, inDanger, pulse)
            }

            if (sink >= 0.42f || (logic.phase == LavaPhase.ERUPTION && inDanger)) {
                drawLavaGeyser(canvas, i, sx, sink)
            }
        }
    }

    private fun drawBasaltIsland(
        canvas: Canvas,
        index: Int,
        cx: Float,
        halfW: Float,
        offsetY: Float,
        inDanger: Boolean,
        pulse: Float,
    ) {
        val topY = 812f + offsetY
        val deckBotY = 868f + offsetY
        val cliffBotY = 916f + offsetY
        val bevel = 24f

        canvas.withSave {
            clipRect(cx - halfW - 36f, 680f, cx + halfW + 36f, 926f)

            // Molten magma shoreline collar glow wrapping the island base
            paint.color = ColorUtils.setAlphaComponent(
                if (inDanger) 0xFFFB7185.toInt() else 0xFFF97316.toInt(),
                if (inDanger) 185 else 135,
            )
            rect.set(cx - halfW * 0.92f, cliffBotY - 20f, cx + halfW * 0.92f, cliffBotY + 14f)
            drawOval(rect, paint)

            // Rugged rocky cliff wall descending into lava
            path.reset()
            path.moveTo(cx - halfW + 10f, deckBotY - 6f)
            path.lineTo(cx + halfW - 10f, deckBotY - 6f)
            path.lineTo(cx + halfW * 0.80f, cliffBotY)
            path.lineTo(cx + halfW * 0.25f, cliffBotY + 6f)
            path.lineTo(cx - halfW * 0.30f, cliffBotY + 5f)
            path.lineTo(cx - halfW * 0.82f, cliffBotY)
            path.close()
            paint.color = if (inDanger) 0xFF3F1215.toInt() else 0xFF1F242D.toInt()
            drawPath(path, paint)

            // Sculpted chamfered hexagonal basalt stone crown
            path.reset()
            path.moveTo(cx - halfW + bevel, topY)
            path.lineTo(cx + halfW - bevel, topY)
            path.lineTo(cx + halfW, topY + 20f)
            path.lineTo(cx + halfW - 10f, deckBotY)
            path.lineTo(cx + halfW * 0.35f, deckBotY + 7f)
            path.lineTo(cx - halfW * 0.35f, deckBotY + 7f)
            path.lineTo(cx - halfW + 10f, deckBotY)
            path.lineTo(cx - halfW, topY + 20f)
            path.close()

            paint.color = when {
                inDanger -> ColorUtils.blendARGB(0xFF373B47.toInt(), 0xFF991B1B.toInt(), 0.38f + pulse * 0.45f)
                else -> 0xFF374151.toInt()
            }
            drawPath(path, paint)

            // Clip textured basalt stone grain & rocky top highlight inside island polygon
            withSave {
                clipPath(path)
                assets.tileStone?.let { stone ->
                    tintedBitmapPaint.colorFilter = tintFilter(
                        if (inDanger) ColorUtils.blendARGB(0xFF64748B.toInt(), 0xFFDC2626.toInt(), 0.40f + pulse * 0.35f)
                        else 0xFF64748B.toInt(),
                    )
                    tintedBitmapPaint.alpha = if (inDanger) 130 else 145
                    spriteRect.set(cx - halfW, topY, cx + halfW, deckBotY + 12f)
                    drawBitmap(stone, null, spriteRect, tintedBitmapPaint)
                    tintedBitmapPaint.colorFilter = null
                    tintedBitmapPaint.alpha = 255
                }

                // Upper stone facet sheen + darker lower rocky front lip for real 3D rock depth
                paint.color = if (inDanger) 0x33F97316 else 0x2E86EFAC
                canvas.drawRect(cx - halfW, topY, cx + halfW, topY + 22f, paint)
                paint.color = 0x550F172A
                canvas.drawRect(cx - halfW, deckBotY - 12f, cx + halfW, deckBotY + 10f, paint)

                if (inDanger) {
                    assets.fxCrack?.let { crack ->
                        tintedBitmapPaint.colorFilter = tintFilter(0xFFF97316.toInt())
                        tintedBitmapPaint.alpha = (135 + pulse * 105f).toInt().coerceIn(0, 240)
                        spriteRect.set(cx - halfW * 0.78f, topY - 4f, cx + halfW * 0.78f, deckBotY + 12f)
                        drawBitmap(crack, null, spriteRect, tintedBitmapPaint)
                        tintedBitmapPaint.colorFilter = null
                        tintedBitmapPaint.alpha = 255
                    }
                }
            }

            // Outer stone bevel rim glow
            strokePaint.color = if (inDanger) {
                ColorUtils.setAlphaComponent(0xFFFB923C.toInt(), (185 + pulse * 70f).toInt())
            } else {
                0xFF4ADE80.toInt()
            }
            strokePaint.strokeWidth = 5.5f
            drawPath(path, strokePaint)

            if (!inDanger) {
                val emY = (topY + deckBotY) * 0.5f + 2f
                path.reset()
                path.moveTo(cx, emY - 15f)
                path.lineTo(cx + 15f, emY)
                path.lineTo(cx, emY + 15f)
                path.lineTo(cx - 15f, emY)
                path.close()
                paint.color = 0xCC4ADE80.toInt()
                drawPath(path, paint)
                strokePaint.color = Color.WHITE
                strokePaint.strokeWidth = 2.5f
                drawPath(path, strokePaint)
            } else {
                drawMoltenCracks(this, cx, topY + 8f, halfW, pulse)
                val gaugeY = (topY + deckBotY) * 0.5f + 2f
                val r = 20f
                paint.color = 0xCC450A0A.toInt()
                drawCircle(cx, gaugeY, r, paint)
                strokePaint.color = 0x66FECACA
                strokePaint.strokeWidth = 4.5f
                drawCircle(cx, gaugeY, r, strokePaint)
                val remFrac = (1f - logic.phaseProgress).coerceIn(0f, 1f)
                strokePaint.color = 0xFFFACC15.toInt()
                rect.set(cx - r, gaugeY - r, cx + r, gaugeY + r)
                drawArc(rect, -90f, 360f * remFrac, false, strokePaint)
                ArcadeArt.drawOutlinedText(canvas, "!", cx, gaugeY + 9f, 24f, 0xFFFEF08A.toInt(), outlineWidth = 3f)
            }

            if (inDanger) {
                assets.fxSmoke?.let { smoke ->
                    val rise = ((playTimeMs * 0.0012f + index * 0.37f) % 1f)
                    val smY = topY - 12f - rise * 78f
                    tintedBitmapPaint.colorFilter = tintFilter(0xFFFB923C.toInt())
                    tintedBitmapPaint.alpha = ((1f - rise) * 115f).toInt().coerceIn(0, 120)
                    val smR = 32f + rise * 28f
                    spriteRect.set(cx - smR, smY - smR, cx + smR, smY + smR)
                    drawBitmap(smoke, null, spriteRect, tintedBitmapPaint)
                    tintedBitmapPaint.colorFilter = null
                    tintedBitmapPaint.alpha = 255
                }
            }
        }
    }

    private fun drawMoltenCracks(canvas: Canvas, cx: Float, topY: Float, halfW: Float, pulse: Float) {
        val alpha = (180 + pulse * 75f).toInt().coerceIn(0, 255)
        strokePaint.color = ColorUtils.setAlphaComponent(0xFFF97316.toInt(), alpha)
        strokePaint.strokeWidth = 5.5f
        path.reset()
        // Organic branching volcanic rock fractures across left & right basalt shelves
        path.moveTo(cx - halfW * 0.80f, topY + 14f)
        path.lineTo(cx - halfW * 0.56f, topY + 10f)
        path.lineTo(cx - halfW * 0.44f, topY + 28f)
        path.lineTo(cx - halfW * 0.58f, topY + 46f)
        path.moveTo(cx - halfW * 0.44f, topY + 28f)
        path.lineTo(cx - halfW * 0.25f, topY + 24f)

        path.moveTo(cx + halfW * 0.78f, topY + 16f)
        path.lineTo(cx + halfW * 0.52f, topY + 30f)
        path.lineTo(cx + halfW * 0.34f, topY + 14f)
        path.moveTo(cx + halfW * 0.52f, topY + 30f)
        path.lineTo(cx + halfW * 0.62f, topY + 48f)
        canvas.drawPath(path, strokePaint)

        strokePaint.color = ColorUtils.setAlphaComponent(0xFFFEF08A.toInt(), alpha)
        strokePaint.strokeWidth = 2.4f
        canvas.drawPath(path, strokePaint)
    }

    private fun drawLavaGeyser(canvas: Canvas, index: Int, sx: Float, sink: Float) {
        val surge = (0.55f + 0.45f * sink).coerceIn(0f, 1f)
        val halfW = logic.stoneHalfW * 0.72f
        val craterY = 890f

        // Layered molten crater pool
        paint.color = ColorUtils.setAlphaComponent(0xFFEA580C.toInt(), (surge * 210f).toInt())
        rect.set(sx - halfW * 1.06f, craterY - 34f, sx + halfW * 1.06f, craterY + 34f)
        canvas.drawOval(rect, paint)
        paint.color = ColorUtils.setAlphaComponent(0xFFFACC15.toInt(), (surge * 225f).toInt())
        rect.set(sx - halfW * 0.80f, craterY - 22f, sx + halfW * 0.80f, craterY + 22f)
        canvas.drawOval(rect, paint)
        paint.color = ColorUtils.setAlphaComponent(0xFFFEF08A.toInt(), (surge * 210f).toInt())
        rect.set(sx - halfW * 0.45f, craterY - 12f, sx + halfW * 0.45f, craterY + 12f)
        canvas.drawOval(rect, paint)

        val sway = sin(playTimeMs * 0.014f + index * 1.4f) * 12f
        val plumeH = (210f + sin(playTimeMs * 0.02f + index) * 32f) * surge

        // Upward fiery geyser core beam (keeps semi-translucent so legs stay crisp)
        paint.shader = LinearGradient(
            sx, craterY, sx, craterY - plumeH * 1.15f,
            intArrayOf(
                ColorUtils.setAlphaComponent(0xFFFDE047.toInt(), (surge * 175f).toInt()),
                ColorUtils.setAlphaComponent(0xFFFB923C.toInt(), (surge * 125f).toInt()),
                0x00EF4444,
            ),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP,
        )
        rect.set(sx - halfW * 0.56f, craterY - plumeH * 1.15f, sx + halfW * 0.56f, craterY + 8f)
        canvas.drawOval(rect, paint)
        paint.shader = null

        // Vibrant 3D multi-layered flame eruption using iconFire sprite
        val fire = assets.iconFire
        if (fire != null) {
            bitmapPaint.alpha = (surge * 215f).toInt().coerceIn(0, 220)
            // Left leaning tongue
            canvas.withSave {
                translate(sx - 28f + sway * 0.5f, craterY)
                rotate(-10f + sway * 0.3f)
                spriteRect.set(-48f, -plumeH * 0.82f, 48f, 16f)
                drawBitmap(fire, null, spriteRect, bitmapPaint)
            }
            // Right mirrored tongue
            canvas.withSave {
                translate(sx + 28f - sway * 0.4f, craterY)
                scale(-1f, 1f)
                rotate(-9f - sway * 0.3f)
                spriteRect.set(-46f, -plumeH * 0.78f, 46f, 16f)
                drawBitmap(fire, null, spriteRect, bitmapPaint)
            }
            // Central tall jet
            bitmapPaint.alpha = (surge * 230f).toInt().coerceIn(0, 235)
            spriteRect.set(sx - 72f + sway * 0.4f, craterY - plumeH, sx + 72f + sway * 0.4f, craterY + 18f)
            canvas.drawBitmap(fire, null, spriteRect, bitmapPaint)
            bitmapPaint.alpha = 255
        }

        // Rising incandescent magma droplets & embers above geyser
        for (d in 0 until 5) {
            val cycle = ((playTimeMs * 0.0018f + index * 0.23f + d * 0.21f) % 1f)
            val dx = sx + sin(cycle * 6f + d * 1.9f) * (24f + d * 8f)
            val dy = craterY - cycle * (plumeH * 1.25f)
            val dr = (9f - cycle * 5.5f).coerceAtLeast(3f)
            val dAlpha = ((1f - cycle) * surge * 240f).toInt().coerceIn(0, 245)
            paint.color = ColorUtils.setAlphaComponent(if (d % 2 == 0) 0xFFFDE047.toInt() else 0xFFFB923C.toInt(), dAlpha)
            canvas.drawCircle(dx, dy, dr, paint)
        }
    }

    private fun drawHoveringGem(canvas: Canvas) {
        val gIdx = logic.gemStoneIndex ?: return
        if (logic.phase == LavaPhase.ERUPTION && gIdx in logic.dangerIndices) return
        val gx = logic.stoneXs[gIdx]
        val sinkOffset = logic.stoneSink[gIdx] * 145f
        val bob = sin(playTimeMs / 190.0).toFloat() * 12f
        val gy = 720f + sinkOffset * 0.4f + bob

        val tier = logic.currentGemTier
        val tierColor = when (tier) {
            LavaGemTier.EMERALD -> 0xFF4ADE80.toInt()
            LavaGemTier.SAPPHIRE -> 0xFF38BDF8.toInt()
            LavaGemTier.CROWN_RELIC -> 0xFFFACC15.toInt()
        }

        // Gentle upward beacon column above the treasure stone
        paint.color = ColorUtils.setAlphaComponent(tierColor, 44)
        rect.set(gx - 38f, gy - 12f, gx + 38f, 824f + sinkOffset)
        canvas.drawRoundRect(rect, 34f, 34f, paint)

        // Rotating starburst aura behind gem
        assets.fxSpark?.let { spark ->
            canvas.withSave {
                translate(gx, gy)
                rotate((playTimeMs * 0.055f) % 360f)
                tintedBitmapPaint.colorFilter = tintFilter(tierColor)
                tintedBitmapPaint.alpha = 185
                spriteRect.set(-64f, -64f, 64f, 64f)
                drawBitmap(spark, null, spriteRect, tintedBitmapPaint)
                tintedBitmapPaint.colorFilter = null
                tintedBitmapPaint.alpha = 255
            }
        }

        val sprite: Bitmap? = when (tier) {
            LavaGemTier.EMERALD -> assets.gemEmerald ?: assets.gemSapphire
            LavaGemTier.SAPPHIRE -> assets.gemSapphire
            LavaGemTier.CROWN_RELIC -> assets.crownRelic ?: assets.gemGold
        }
        if (sprite != null) {
            spriteRect.set(gx - 42f, gy - 42f, gx + 42f, gy + 42f)
            canvas.drawBitmap(sprite, null, spriteRect, bitmapPaint)
        } else {
            ArcadeArt.drawStar(
                canvas, gx, gy, 34f, 16f,
                tierColor, Color.WHITE, 3.5f, rotationDeg = playTimeMs / 24f,
            )
        }

        drawDisplayText(canvas, "+${tier.points}", gx, gy + 64f, 26f, 0xFFFEF08A.toInt(), outlineWidth = 4f)
    }

    private fun drawPlayerFeetMarkers(canvas: Canvas) {
        for (slot in 0 until playerCount) {
            val pose = lastPoses[slot] ?: continue
            val status = logic.playerStatus(slot, pose)
            val px = pose.hipCenter.x.coerceIn(72f, GameSpace.WIDTH - 72f)
            val py = if (status.airborne) 842f else 934f
            val pColor = Palette.player(slot)

            // Updraft aura if airborne during warning/eruption
            if (status.airborne && logic.phase != LavaPhase.SAFE) {
                strokePaint.color = 0xEEFDE047.toInt()
                strokePaint.strokeWidth = 6f
                rect.set(px - 52f, py + 16f, px + 52f, py + 44f)
                canvas.drawOval(rect, strokePaint)
            }

            // Shield aura if Magma Shield is armed
            if (logic.magmaShieldCount > 0) {
                val shieldPulse = 1f + 0.08f * sin(playTimeMs * 0.015f)
                strokePaint.color = 0xEEFACC15.toInt()
                strokePaint.strokeWidth = 5f
                canvas.drawCircle(px, py, 34f * shieldPulse, strokePaint)
            }

            // Danger alert ring + directional chevron arrow telling kid which way to step!
            if (status.inDanger) {
                val urgentAlpha = (145 + abs(sin(playTimeMs * 0.02f)) * 110f).toInt().coerceIn(0, 255)
                strokePaint.color = ColorUtils.setAlphaComponent(0xFFFB7185.toInt(), urgentAlpha)
                strokePaint.strokeWidth = 6f
                canvas.drawCircle(px, py, 38f, strokePaint)

                if (status.guideDir != 0) {
                    val arrowX = px + status.guideDir * 68f
                    val arrowLabel = if (status.guideDir < 0) "◀◀" else "▶▶"
                    drawDisplayText(canvas, arrowLabel, arrowX, py + 11f, 34f, 0xFFFDE047.toInt(), outlineWidth = 5f)
                }
            }

            paint.color = ColorUtils.setAlphaComponent(pColor, 205)
            canvas.drawCircle(px, py, 24f, paint)
            strokePaint.color = if (status.onSafeStone) 0xFF4ADE80.toInt() else Color.WHITE
            strokePaint.strokeWidth = 4f
            canvas.drawCircle(px, py, 24f, strokePaint)
            drawDisplayText(canvas, AppLocale.playerTag(slot), px, py + 8f, 22f, Color.WHITE, outlineWidth = 3.5f)
        }
    }

    private fun drawPhaseBanner(canvas: Canvas) {
        val gemIcon = when (logic.currentGemTier) {
            LavaGemTier.EMERALD -> assets.gemEmerald ?: assets.gemSapphire
            LavaGemTier.SAPPHIRE -> assets.gemSapphire
            LavaGemTier.CROWN_RELIC -> assets.crownRelic ?: assets.gemGold
        }
        val (title, col, icon) = when (logic.phase) {
            LavaPhase.SAFE -> Triple(
                tr("GRAB THE ${logic.currentGemTier.label}!", "${logic.currentGemTier.label} را بردار!"),
                0xFF4ADE80.toInt(),
                gemIcon,
            )
            LavaPhase.WARNING -> {
                val sec = AppLocale.decimal(logic.phaseRemainingMs / 1000f, 1)
                Triple(
                    tr("STEP TO GREEN!  $sec SEC", "برو روی سبز!  $sec ثانیه"),
                    0xFFFACC15.toInt(),
                    assets.volcano,
                )
            }
            LavaPhase.ERUPTION -> Triple(
                tr("FLOOR IS LAVA!", "زمین گدازه است!"),
                0xFFFB7185.toInt(),
                assets.iconFire,
            )
        }

        val left = CENTER_X - 315f
        val top = 182f
        val right = CENTER_X + 315f
        val bot = 246f
        ArcadeArt.drawGlassPill(canvas, left, top, right, bot, 22f, 0xDE0E0A16.toInt(), col, 3f)

        icon?.let { bm ->
            spriteRect.set(left + 14f, top + 8f, left + 60f, top + 54f)
            canvas.drawBitmap(bm, null, spriteRect, bitmapPaint)
            spriteRect.set(right - 60f, top + 8f, right - 14f, top + 54f)
            canvas.drawBitmap(bm, null, spriteRect, bitmapPaint)
        }

        drawDisplayText(canvas, title, CENTER_X, top + 40f, 28f, col, outlineWidth = 4.5f)

        // Embedded countdown progress line along bottom lip of the phase pill
        val trackL = left + 26f
        val trackR = right - 26f
        val trackTop = bot - 11f
        val trackBot = bot - 5f
        paint.color = 0x77090D16.toInt()
        rect.set(trackL, trackTop, trackR, trackBot)
        canvas.drawRoundRect(rect, 3f, 3f, paint)
        val remFrac = (1f - logic.phaseProgress).coerceIn(0f, 1f)
        if (remFrac > 0.01f) {
            paint.color = col
            rect.set(trackL, trackTop, trackL + (trackR - trackL) * remFrac, trackBot)
            canvas.drawRoundRect(rect, 3f, 3f, paint)
        }
    }

    private fun drawBottomShieldMeter(canvas: Canvas) {
        val ready = logic.magmaShieldCount > 0
        val borderCol = if (ready) 0xFFFACC15.toInt() else 0xFFFB923C.toInt()
        ArcadeArt.drawGlassPill(canvas, 1388f, 944f, 1892f, 1052f, 26f, 0xE2160A09.toInt(), borderCol, 3f)

        val iconBob = if (ready || logic.fireproofCharge > 0f) sin(playTimeMs * 0.014f) * 3.5f else 0f
        val shield = assets.iconShield
        if (shield != null) {
            spriteRect.set(1406f, 958f + iconBob, 1486f, 1038f + iconBob)
            canvas.drawBitmap(shield, null, spriteRect, bitmapPaint)
        } else {
            paint.color = borderCol
            canvas.drawCircle(1446f, 998f + iconBob, 26f, paint)
        }

        val label = if (ready) tr("SHIELD READY!", "سپر آماده!") else tr("MAGMA SHIELD", "سپر گدازه")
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

        val waveNum = AppLocale.num(logic.eruptionsSurvived)
        val rightStatus = if (ready) {
            tr("ARMED · W${logic.eruptionsSurvived}", "فعال · موج $waveNum")
        } else {
            tr("${logic.fireproofCharge.toInt()}% · W${logic.eruptionsSurvived}", "${AppLocale.num(logic.fireproofCharge.toInt())}% · موج $waveNum")
        }
        ArcadeArt.drawOutlinedText(
            canvas,
            rightStatus,
            1868f,
            986f,
            22f,
            0xFFFDE047.toInt(),
            Paint.Align.RIGHT,
            outlineWidth = 3.5f,
        )

        rect.set(1498f, 1004f, 1868f, 1034f)
        paint.color = 0xAA0C0709.toInt()
        canvas.drawRoundRect(rect, 15f, 15f, paint)

        val frac = if (ready) 1f else (logic.fireproofCharge / 100f).coerceIn(0f, 1f)
        if (frac > 0.01f) {
            val fillRight = 1498f + (1868f - 1498f) * frac
            rect.set(1498f, 1004f, fillRight, 1034f)
            paint.shader = shieldMeterGradient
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
        val face = DisplayFont.resolve(displayTypeface, display = true)
        val rendered = AppLocale.digits(value)
        displayOutlinePaint.typeface = face
        displayOutlinePaint.textSize = size
        displayOutlinePaint.textAlign = align
        displayOutlinePaint.color = outlineColor
        displayOutlinePaint.strokeWidth = outlineWidth
        canvas.drawText(rendered, x, y, displayOutlinePaint)
        displayTextPaint.typeface = face
        displayTextPaint.textSize = size
        displayTextPaint.textAlign = align
        displayTextPaint.color = color
        canvas.drawText(rendered, x, y, displayTextPaint)
    }

    private fun tintFilter(color: Int): PorterDuffColorFilter =
        tintFilters.getOrPut(color) { PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN) }

    private companion object {
        const val CENTER_X = GameSpace.WIDTH / 2f
        const val LAVA_SURFACE_Y = 815f
        const val TRACKING_GRACE_MS = 1_500L
    }
}
