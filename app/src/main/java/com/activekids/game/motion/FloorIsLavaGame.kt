package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withSave
import com.activekids.audio.SoundFx
import com.activekids.game.ArcadeArt
import com.activekids.game.DisplayFont
import com.activekids.game.GameKind
import com.activekids.game.HeartRecoveryGame
import com.activekids.game.GameSpace
import com.activekids.game.Palette
import com.activekids.game.ParticleStyle
import com.activekids.game.difficultyFor
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import com.activekids.settings.AppSettings
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

internal class FloorIsLavaGame(
    settings: AppSettings,
    sound: SoundFx,
    context: Context? = null,
    private val bridge: Boolean = false,
) : TimedMotionGame(settings.copy(maxPlayers = minOf(settings.maxPlayers, 3)), sound), HeartRecoveryGame {
    override val kind = GameKind.FLOOR_IS_LAVA
    override val scoreSound: SoundFx.Sfx? = null
    override val showWavePill = false
    override val countdownCaption
        get() = if (bridge) tr("Take a gem to cool its rock", "جواهر را بگیر تا سنگش خنک بماند")
        else tr(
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
        bridge = bridge,
        impactMs = settings.lavaRiseMs.toLong(),
        motionTuning = settings.bodyMotionTuning,
        jumpMs = (settings.runnerJumpSeconds * 1000).toLong(),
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
    private val cell = Rect()
    private val rect = RectF()
    private val spriteRect = RectF()
    private val tintFilters = mutableMapOf<Int, PorterDuffColorFilter>()

    private val lavaGradient = LinearGradient(
        0f, LAVA_SURFACE_Y - 12f, 0f, GameSpace.HEIGHT,
        intArrayOf(0xCCB91C1C.toInt(), 0xE6EA580C.toInt(), 0xF5F59E0B.toInt()),
        floatArrayOf(0f, 0.45f, 1f),
        Shader.TileMode.CLAMP,
    )
    private val shieldMeterGradient = LinearGradient(
        1620f, 0f, 1868f, 0f,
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

    override fun updateHeartEligibility(eligible: Set<Int>) {
        logic.canRecover = eligible.isNotEmpty()
    }

    override fun updateHeartsAtRisk(atRisk: Boolean) {
        logic.heartsAtRisk = atRisk
    }

    override val mistakes get() = logic.collisions
    override val streak get() = logic.streak
    override val feverActive get() = logic.streak >= 4
    override val feverPillLabel: String? get() = null

    internal val lavaForSim get() = logic
    internal val safeStoneXsForSim: List<Float> get() = logic.safeStoneXs()
    internal val gemStoneXForSim: Float? get() = logic.gemStoneIndex?.let { logic.stoneXs[it] }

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
            missingMs = 0L
            true
        } else {
            missingMs += dtMs
            missingMs < TRACKING_GRACE_MS
        }
    }

    override fun updatePlay(dtMs: Long, poses: Map<Int, MotionPose>): Boolean {
        hasStartedPlay = true
        for (slot in lastPoses.indices) lastPoses[slot] = poses[slot]
        val gained = logic.advance(dtMs, poses)
        var anyScored = false
        for (i in 0 until playerCount) {
            if (gained[i] > 0) {
                scores[i] += gained[i]
                anyScored = true
            }
        }

        // Several players can land together. Play a single response for the team.
        val resultSound = logic.events.firstOrNull { it.type == LavaEventType.HEART_RECOVERED }
            ?: logic.events.firstOrNull { it.type == LavaEventType.SHIELD_SAVED || it.type == LavaEventType.SHIELD_READY }
            ?: logic.events.firstOrNull { it.airborneSave }
            ?: logic.events.firstOrNull { it.type == LavaEventType.WAVE_SAFE }
        for (ev in logic.events) {
            val tag = if (lastPoses.count { it != null } > 1) "${AppLocale.playerTag(ev.slot)}  " else ""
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
                }
                LavaEventType.WAVE_SAFE -> {
                    if (ev.airborneSave) {
                        if (ev === resultSound) cue(SoundFx.Sfx.JUMP)
                        fx.burst(ev.x, ev.y, ParticleStyle.EMBER, 18, 0xFFFACC15.toInt(), 320f, 14f, 460L)
                        fx.popup(tag + tr("AIR SAVE! +${ev.points}", "پرش نجات! +${AppLocale.num(ev.points)}"), ev.x, ev.y - 72f, 0xFFFDE047.toInt(), 46f, 860L)
                    } else {
                        if (ev === resultSound) cue(SoundFx.Sfx.CLEAR)
                        fx.burst(ev.x, ev.y, ParticleStyle.SPARKLE, 14, 0xFF4ADE80.toInt(), 280f, 12f, 420L)
                        fx.popup(tag + tr("SAFE! +${ev.points}", "امن! +${AppLocale.num(ev.points)}"), ev.x, ev.y - 65f, 0xFF4ADE80.toInt(), 44f, 800L)
                    }
                }
                LavaEventType.SHIELD_READY -> {
                    if (ev === resultSound) cue(SoundFx.Sfx.POWERUP)
                    fx.burst(1576f, 182f, ParticleStyle.SPARKLE, 10, 0xFFFACC15.toInt())
                }
                LavaEventType.SHIELD_SAVED -> {
                    if (ev === resultSound) cue(SoundFx.Sfx.SHIELD)
                    fx.burst(ev.x, ev.y, ParticleStyle.RING, 16, 0xFFFACC15.toInt(), 300f, 12f, 460L)
                    fx.popup(tag + tr("BLOCKED!", "سپر گرفت!"), ev.x, ev.y - 72f, 0xFFFDE047.toInt(), 44f, 900L)
                }
                LavaEventType.LAVA_BURN -> {
                    fx.burst(ev.x, ev.y, ParticleStyle.SPARKLE, 16, 0xFFFB7185.toInt(), 300f, 12f, 420L)
                    fx.popup(tr("HOT LAVA!", "گدازه داغ!"), ev.x, ev.y - 80f, 0xFFFCA5A5.toInt(), 50f, 950L)
                }
                LavaEventType.HEART_RECOVERED -> {
                    if (ev === resultSound) cue(SoundFx.Sfx.POWERUP)
                    fx.popup(tr("+1 HEART", "یک قلب برگشت!"), ev.x, ev.y - 95f, 0xFF4ADE80.toInt(), 44f, 1_200L)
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
        drawShieldMeter(canvas)
    }

    private fun drawVolcanicBackdrop(canvas: Canvas) {
        (chapterBackdrop ?: assets.lavaBg)?.let { bg ->
            bitmapPaint.alpha = stage.sceneryAlpha
            rect.set(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT)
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
        // The lake is in the painting. A moving band of reflected heat travels over it.
        paint.shader = lavaGradient
        paint.alpha = (boilAlpha * (if (logic.phase == LavaPhase.ERUPTION) .46f else .19f)).toInt()
        canvas.drawRect(0f, LAVA_SURFACE_Y, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        paint.shader = null
        paint.alpha = 255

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
        val deckY = FloorIsLavaLogic.DECK_Y + offsetY
        val sink = logic.stoneSink[index]
        val stone = assets.islands
        val rim = if (inDanger) 0xFFFF7637.toInt() else 0xFF5BFFD0.toInt()
        canvas.withSave {
            clipRect(cx - halfW - 22f, 690f, cx + halfW + 22f, 950f)
            paint.color = ColorUtils.setAlphaComponent(0xFF180E11.toInt(), ((1f - sink) * 178f).toInt())
            drawOval(cx - halfW, 894f, cx + halfW, 946f, paint)
            if (stone != null) {
                val w = stone.width / 2
                val h = stone.height / 2
                val x = (index % 2) * w
                val y = if (inDanger) h else 0
                // The two decks in each row have a common contact plane.
                val base = if (inDanger) .44f else .52f
                val top = deckY - 246f * base
                cell.set(x, y, x + w, y + h)
                spriteRect.set(cx - halfW * 1.05f, top, cx + halfW * 1.05f, top + 246f)
                bitmapPaint.alpha = (255f * (1f - sink * sink)).toInt()
                drawBitmap(stone, cell, spriteRect, bitmapPaint)
                bitmapPaint.alpha = 255
            } else {
                paint.color = 0xFF303642.toInt()
                drawRoundRect(cx - halfW, deckY - 40f, cx + halfW, deckY + 60f, 32f, 32f, paint)
            }
            strokePaint.color = ColorUtils.setAlphaComponent(rim, if (inDanger) (165 + 90 * pulse).toInt() else 195)
            strokePaint.strokeWidth = 4f
            rect.set(cx - halfW * .83f, deckY - 47f, cx + halfW * .83f, deckY + 46f)
            drawArc(rect, 18f, 144f, false, strokePaint)
            if (inDanger) {
                paint.color = 0xD34B180F.toInt()
                drawCircle(cx, deckY, 25f, paint)
                strokePaint.color = 0xFFFFD85C.toInt()
                rect.set(cx - 25f, deckY - 25f, cx + 25f, deckY + 25f)
                drawArc(rect, -90f, 360f * (1f - logic.phaseProgress), false, strokePaint)
                ArcadeArt.drawOutlinedText(this, "!", cx, deckY + 11f, 33f, Color.WHITE, outlineWidth = 3f)
            }
        }
    }

    private fun drawLavaGeyser(canvas: Canvas, index: Int, sx: Float, sink: Float) {
        val surge = (0.55f + 0.45f * sink).coerceIn(0f, 1f)
        val halfW = logic.stoneHalfW * 0.72f
        val craterY = 890f

        val age = if (logic.phase == LavaPhase.ERUPTION) logic.phaseProgress else 1f
        val height = sin(age * Math.PI).toFloat()
        val plumeH = (190f + height * 126f) * surge
        val width = halfW * (1.07f + .15f * height)
        val jet = assets.plumes
        paint.color = ColorUtils.setAlphaComponent(0xFFFFA51C.toInt(), (surge * 154f).toInt())
        canvas.drawOval(sx - width, craterY - 18f, sx + width, craterY + 18f, paint)
        if (jet != null) {
            val w = jet.width / 3
            val x = (index + logic.wave) % 3 * w
            cell.set(x, 0, x + w, jet.height)
            spriteRect.set(sx - width, craterY - plumeH, sx + width, craterY + plumeH * .11f)
            bitmapPaint.alpha = (surge * sink * 255f).toInt()
            canvas.drawBitmap(jet, cell, spriteRect, bitmapPaint)
            bitmapPaint.alpha = 255
        }

        // Rising incandescent magma droplets & embers above geyser
        for (d in 0 until 5) {
            val cycle = ((playTimeMs * 0.0018f + index * 0.23f + d * 0.21f) % 1f)
            val dx = sx + (d - 2) * cycle * halfW * .62f
            val dy = craterY - 4f * cycle * (1f - cycle) * plumeH * (.76f + .12f * d)
            val dr = (9f - cycle * 5.5f).coerceAtLeast(3f)
            val dAlpha = ((1f - cycle) * surge * 240f).toInt().coerceIn(0, 245)
            paint.color = ColorUtils.setAlphaComponent(if (d % 2 == 0) 0xFFFDE047.toInt() else 0xFFFB923C.toInt(), dAlpha)
            canvas.drawCircle(dx, dy, dr, paint)
        }
    }

    private fun drawHoveringGem(canvas: Canvas) {
        logic.cooledStone?.let { i ->
            val cx = logic.stoneXs[i]
            val half = logic.stoneHalfW
            paint.color = 0x603CE5FF
            canvas.drawOval(cx - half, 785f, cx + half, 871f, paint)
            for (j in 0..12) {
                val t = (playTimeMs / 1400f + j / 13f) % 1f
                paint.color = Color.argb(((1f - t) * 210).toInt(), 136, 251, 255)
                canvas.drawCircle(cx + half * sin(j * 2.4f + t), 835f - 160f * t, 3f + t * 5f, paint)
            }
            ArcadeArt.drawOutlinedText(canvas, "❄", cx, 783f, 72f, 0xFF87FAFF.toInt())
        }
        val gIdx = logic.gemStoneIndex ?: return
        if (logic.phase != LavaPhase.SAFE || logic.stoneSink[gIdx] > 0f) return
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
            val px = logic.standingX(pose).coerceIn(72f, GameSpace.WIDTH - 72f)
            val py = if (status.airborne) 746f else FloorIsLavaLogic.DECK_Y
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
                    val arrowLabel = if (status.guideDir < 0) "◀" else "▶"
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
                if (logic.gemStoneIndex != null && hints.show("treasure", logic.wave)) {
                    tr("GET THE ${logic.currentGemTier.label}", "${logic.currentGemTier.label} را بردار")
                } else tr("WAVE ${logic.wave + 1}", "موج ${AppLocale.num(logic.wave + 1)}"),
                0xFF4ADE80.toInt(),
                gemIcon,
            )
            LavaPhase.WARNING -> {
                val sec = AppLocale.decimal(logic.phaseRemainingMs / 1000f, 1)
                val warning = when {
                    logic.jumpCue && hints.show("jump", logic.wave) -> tr("JUMP OR STAY ON GREEN", "بپر یا روی سبز بمان")
                    hints.show("green", logic.wave) -> tr("STEP TO GREEN  $sec", "برو روی سبز  $sec")
                    else -> tr("ERUPTION IN $sec", "تا فوران  $sec")
                }
                Triple(
                    warning,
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

    private fun drawShieldMeter(canvas: Canvas) {
        val ready = logic.magmaShieldCount > 0
        val border = if (ready) 0xFFFACC15.toInt() else 0xFFFB923C.toInt()
        ArcadeArt.drawGlassPill(canvas, 1536f, 140f, 1892f, 222f, 22f, 0xE2160A09.toInt(), border, 3f)
        assets.iconShield?.let {
            rect.set(1546f, 150f, 1608f, 212f)
            canvas.drawBitmap(it, null, rect, bitmapPaint)
        }
        val label = if (ready) tr("SHIELD READY", "سپر آماده")
            else tr("SHIELD ${logic.fireproofCharge.toInt()}%", "سپر ${AppLocale.num(logic.fireproofCharge.toInt())}٪")
        drawDisplayText(canvas, label, 1744f, 176f, 26f, Color.WHITE, outlineWidth = 3f)
        val left = 1620f
        val width = 248f
        rect.set(left, 188f, left + width, 205f)
        paint.color = 0xAA0C0709.toInt()
        canvas.drawRoundRect(rect, 9f, 9f, paint)
        val fraction = if (ready) 1f else (logic.fireproofCharge / 100f).coerceIn(0f, 1f)
        if (fraction > 0f) {
            rect.right = left + width * fraction
            paint.color = Color.WHITE
            paint.shader = shieldMeterGradient
            canvas.drawRoundRect(rect, 9f, 9f, paint)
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
