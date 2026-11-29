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
import android.graphics.RadialGradient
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
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

internal class FruitNinjaGame(
    settings: AppSettings,
    sound: SoundFx,
    context: Context? = null,
) : TimedMotionGame(settings.copy(maxPlayers = minOf(settings.maxPlayers, 2)), sound) {
    override val kind = GameKind.FRUIT_NINJA
    override val scoreSound: SoundFx.Sfx? = null
    override val showWavePill = false
    override val countdownCaption = "Punch & swipe flying 3D fruit • Fill the Punch Meter • Dodge bombs!"

    private val playerCount = minOf(settings.maxPlayers, 2).coerceAtLeast(1)
    private val logic = FruitNinjaLogic(playerCount, settings.difficultyFor(GameKind.FRUIT_NINJA))
    private val assets = FruitPunchAssets.load(context)
    private val displayTypeface = assets.displayTypeface ?: Typeface.DEFAULT_BOLD

    private var hasStartedPlay = false
    private val lastPoses = arrayOfNulls<MotionPose>(2)
    private var missingMs = 0L
    private var popupLane = 0
    private val handTrails = Array(2) { Array(2) { ArrayDeque<Point>() } }
    private val handSpeeds = Array(2) { FloatArray(2) }
    private val handAngles = Array(2) { FloatArray(2) }

    private val petals = Array(PETAL_COUNT) { i ->
        BlossomPetal(
            x = (120f + i * 240f) % GameSpace.WIDTH,
            y = 140f + (i * 135f) % 860f,
            vx = 22f + (i % 3) * 14f,
            vy = 34f + (i % 4) * 10f,
            size = 16f + (i % 3) * 5f,
            angle = i * 42f,
            spin = if (i % 2 == 0) 48f else -42f,
        )
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val tintedBitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val displayTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = displayTypeface
    }
    private val displayOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = displayTypeface
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }
    private val tintFilters = HashMap<Int, PorterDuffColorFilter>()
    private val rect = RectF()
    private val path = Path()

    private val dojoWash = LinearGradient(
        0f, 0f, 0f, GameSpace.HEIGHT,
        0x44160C08.toInt(), 0x5C22100A.toInt(), Shader.TileMode.CLAMP,
    )
    private val edgeVignetteLeft = LinearGradient(
        0f, 0f, 220f, 0f,
        0x72090504.toInt(), 0x00090504, Shader.TileMode.CLAMP,
    )
    private val edgeVignetteRight = LinearGradient(
        GameSpace.WIDTH - 220f, 0f, GameSpace.WIDTH, 0f,
        0x00090504, 0x72090504.toInt(), Shader.TileMode.CLAMP,
    )
    private val lanternGlow = RadialGradient(
        0f, 0f, 120f,
        intArrayOf(0x66FACC15.toInt(), 0x28F97316.toInt(), 0x00F97316),
        floatArrayOf(0f, 0.5f, 1f),
        Shader.TileMode.CLAMP,
    )
    private val punchMeterGradient = LinearGradient(
        1480f, 0f, 1868f, 0f,
        intArrayOf(0xFFEC4899.toInt(), 0xFFF97316.toInt(), 0xFFFACC15.toInt()),
        null,
        Shader.TileMode.CLAMP,
    )

    override val mistakes get() = logic.collisions
    override val playerMistakes get() = (0 until playerCount).associateWith { logic.collisions }
    override val streak get() = logic.streak
    override val feverActive get() = logic.isFrenzyActive || logic.streak >= 5
    override val feverPillLabel
        get() = when {
            logic.isFrenzyActive -> "FRENZY ×2"
            logic.streak >= 5 -> "PUNCH ×${logic.streak}"
            else -> null
        }

    internal val activeFruitsForSim: List<FruitEntity> get() = logic.fruits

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
        val dtSec = (dtMs / 1000f).coerceIn(0.008f, 0.1f)
        for (slot in 0 until playerCount) {
            val p = merged[slot]
            val hands = arrayOf(p?.left?.hand, p?.right?.hand)
            for (h in 0..1) {
                val pt = hands[h]
                val trail = handTrails[slot][h]
                if (pt != null) {
                    val prev = trail.lastOrNull()
                    if (prev != null) {
                        val dx = pt.x - prev.x
                        val dy = pt.y - prev.y
                        val spd = hypot(dx, dy) / dtSec
                        handSpeeds[slot][h] = handSpeeds[slot][h] * 0.55f + spd * 0.45f
                        if (hypot(dx, dy) > 4f) {
                            handAngles[slot][h] = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
                        }
                    } else {
                        handSpeeds[slot][h] *= 0.7f
                    }
                    trail.addLast(pt)
                    while (trail.size > MAX_TRAIL_POINTS) trail.removeFirst()
                } else {
                    handSpeeds[slot][h] *= 0.65f
                    if (trail.isNotEmpty()) trail.removeFirst()
                }
            }
        }

        updatePetals(dtSec)

        val gained = logic.advance(dtMs, merged)
        var anyScored = false
        for (i in 0 until playerCount) {
            if (gained[i] > 0) {
                scores[i] += gained[i]
                anyScored = true
            }
        }

        emitLogicEvents()
        return anyScored
    }

    private fun updatePetals(dtSec: Float) {
        val driftScale = if (logic.isFreezeActive) 0.4f else 1.0f
        for (petal in petals) {
            petal.x += petal.vx * dtSec * driftScale
            petal.y += petal.vy * dtSec * driftScale
            petal.angle = (petal.angle + petal.spin * dtSec * driftScale) % 360f
            if (petal.y > GameSpace.HEIGHT + 40f || petal.x > GameSpace.WIDTH + 40f) {
                petal.y = -32f
                petal.x = (petal.x + 320f) % (GameSpace.WIDTH - 120f) + 60f
            }
        }
    }

    private fun emitLogicEvents() {
        val powerBonusPts = logic.events.filter { it.type == FruitEventType.POWER_PUNCH }.sumOf { it.points }
        var showedSlicePopup = false
        for (ev in logic.events) {
            when (ev.type) {
                FruitEventType.FRUIT_SLICED -> {
                    val col = ev.kind?.innerColor ?: 0xFFFACC15.toInt()
                    cue(if (ev.kind == FruitKind.PINATA) SoundFx.Sfx.PERFECT else SoundFx.Sfx.SLICE)
                    fx.burst(ev.x, ev.y, ParticleStyle.BUBBLE_DROP, 14, col, 360f, 13f, 520L)
                    fx.burst(ev.x, ev.y, ParticleStyle.SPARKLE, 10, 0xFFFFF8DC.toInt(), 300f, 12f, 380L)
                    if (ev.kind == FruitKind.PINATA) {
                        fx.confettiShower(GameSpace.WIDTH, 28)
                        val laneY = nextPopupY(ev.y - 52f)
                        fx.popup("PIÑATA! +${ev.points}", ev.x, laneY, 0xFFF472B6.toInt(), 48f, 760L)
                        showedSlicePopup = true
                    } else if (ev.kind != FruitKind.FREEZE_BANANA && !showedSlicePopup) {
                        val hasPower = logic.events.any { it.type == FruitEventType.POWER_PUNCH && hypot(it.x - ev.x, it.y - ev.y) < 40f }
                        val laneY = nextPopupY(ev.y - 42f)
                        if (hasPower) {
                            fx.popup("POWER! +${ev.points + 1}", ev.x, laneY, 0xFFFDE047.toInt(), 40f, 620L)
                        } else {
                            fx.popup("+${ev.points}", ev.x, laneY, col, 38f, 480L)
                        }
                        showedSlicePopup = true
                    }
                }
                FruitEventType.POWER_PUNCH -> {
                    cue(SoundFx.Sfx.PUNCH)
                    fx.burst(ev.x, ev.y, ParticleStyle.RING, 1, 0xFFFACC15.toInt(), 0f, 74f, 360L)
                    fx.burst(ev.x, ev.y, ParticleStyle.SPARKLE, 14, 0xFFFACC15.toInt(), 420f, 14f, 450L)
                    if (!showedSlicePopup && powerBonusPts > 0) {
                        fx.popup("POWER! +${ev.points}", ev.x, nextPopupY(ev.y - 56f), 0xFFFDE047.toInt(), 40f, 620L)
                        showedSlicePopup = true
                    }
                }
                FruitEventType.COMBO_BONUS -> {
                    cue(SoundFx.Sfx.COMBO_UP)
                    val headline = if (ev.comboCount >= 3) "×${ev.comboCount} COMBO +${ev.points}" else "FRUIT PUNCH ×2 +${ev.points}"
                    val comboY = (ev.y - 110f - popupLane * 48f).coerceIn(300f, 690f)
                    fx.popup(headline, ev.x, comboY, 0xFFFFD166.toInt(), 42f, 680L)
                }
                FruitEventType.FREEZE_ACTIVATED -> {
                    cue(SoundFx.Sfx.FREEZE)
                    fx.flash(0xFF38BDF8.toInt(), 70, 260L)
                    fx.burst(ev.x, ev.y, ParticleStyle.RING, 1, 0xFF7DD3FC.toInt(), 0f, 92f, 480L)
                    fx.burst(ev.x, ev.y, ParticleStyle.SNOW, 18, 0xFFE0F2FE.toInt(), 300f, 15f, 700L)
                    fx.popup("FREEZE TIME!", ev.x, nextPopupY(ev.y - 58f), 0xFF7DD3FC.toInt(), 48f, 820L)
                }
                FruitEventType.FRENZY_ACTIVATED -> {
                    cue(SoundFx.Sfx.FEVER)
                    fx.flash(0xFFFACC15.toInt(), 88, 280L)
                    fx.confettiShower(GameSpace.WIDTH, 32)
                    fx.popup("PUNCH FRENZY!", GameSpace.WIDTH / 2f, 340f, 0xFFFDE047.toInt(), 60f, 950L)
                }
                FruitEventType.BOMB_HIT -> {
                    cue(SoundFx.Sfx.BOMB)
                    fx.shake(26f, 360L)
                    fx.flash(0xFFEF4444.toInt(), 120, 260L)
                    fx.burst(ev.x, ev.y, ParticleStyle.EMBER, 22, 0xFFF97316.toInt(), 460f, 18f, 620L)
                    fx.popup("BOOM! -1 ♥", ev.x, nextPopupY(ev.y - 48f), 0xFFFCA5A5.toInt(), 54f, 880L)
                }
                FruitEventType.HEART_RECOVERED -> {
                    cue(SoundFx.Sfx.POWERUP)
                    fx.popup("JUICE BOOST! +1 ♥", 1560f, 195f, 0xFF4ADE80.toInt(), 40f, 950L)
                }
            }
        }
    }

    private fun nextPopupY(preferredY: Float): Float {
        val y = (preferredY - popupLane * 52f).coerceIn(300f, 760f)
        popupLane = (popupLane + 1) % 3
        return y
    }

    override fun drawPlay(canvas: Canvas) {
        drawDojoEnvironment(canvas)
        drawJuiceSplats(canvas)
        drawLaunchTelegraphs(canvas)
        drawSlicedHalves(canvas)
        drawFruits(canvas)
        drawImpactFx(canvas)
        drawBladeRibbonsAndGloves(canvas)
        drawActiveModeBanner(canvas)
        drawBottomHud(canvas)
    }

    private fun drawDojoEnvironment(canvas: Canvas) {
        val wood = assets.dojoWood
        if (wood != null) {
            bitmapPaint.alpha = when {
                logic.isFrenzyActive -> 96
                logic.isFreezeActive -> 74
                else -> 82
            }
            rect.set(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT)
            canvas.drawBitmap(wood, null, rect, bitmapPaint)
            bitmapPaint.alpha = 255
        }
        paint.shader = dojoWash
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        paint.shader = edgeVignetteLeft
        canvas.drawRect(0f, 0f, 220f, GameSpace.HEIGHT, paint)
        paint.shader = edgeVignetteRight
        canvas.drawRect(GameSpace.WIDTH - 220f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        paint.shader = null

        // Subtle side trim & counter lip
        paint.color = 0xAA261209.toInt()
        canvas.drawRect(0f, 0f, 18f, GameSpace.HEIGHT, paint)
        canvas.drawRect(GameSpace.WIDTH - 18f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        paint.color = 0x90241108.toInt()
        canvas.drawRect(0f, 1036f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        strokePaint.color = 0x99D97706.toInt()
        strokePaint.strokeWidth = 3f
        canvas.drawLine(18f, 0f, 18f, 1036f, strokePaint)
        canvas.drawLine(GameSpace.WIDTH - 18f, 0f, GameSpace.WIDTH - 18f, 1036f, strokePaint)
        canvas.drawLine(0f, 1036f, GameSpace.WIDTH, 1036f, strokePaint)

        if (logic.isFrenzyActive) {
            drawFrenzyRays(canvas)
        }
        if (logic.isFreezeActive) {
            drawFreezeBorder(canvas)
        }
        if (logic.bombFlashMs > 0L) {
            val alpha = ((logic.bombFlashMs / 450f) * 115f).toInt().coerceIn(0, 115)
            paint.color = Color.argb(alpha, 239, 68, 68)
            canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        }

        drawDojoLantern(canvas, 76f, 232f, swayPhase = playTimeMs / 650f)
        drawDojoLantern(canvas, GameSpace.WIDTH - 76f, 232f, swayPhase = playTimeMs / 650f + 1.4f)
        drawAmbientPetals(canvas)
    }

    private fun drawFrenzyRays(canvas: Canvas) {
        val rot = (playTimeMs * 0.025f) % 360f
        paint.color = Color.argb(34, 250, 204, 21)
        canvas.withSave {
            translate(GameSpace.WIDTH / 2f, 440f)
            rotate(rot)
            for (i in 0 until 12) {
                rotate(30f)
                path.rewind()
                path.moveTo(0f, 0f)
                path.lineTo(-95f, -1200f)
                path.lineTo(95f, -1200f)
                path.close()
                drawPath(path, paint)
            }
        }
        val pulse = 135 + (sin(playTimeMs * 0.012f) * 75f).toInt()
        strokePaint.color = Color.argb(pulse.coerceIn(70, 220), 250, 204, 21)
        strokePaint.strokeWidth = 10f
        rect.set(22f, 12f, GameSpace.WIDTH - 22f, GameSpace.HEIGHT - 12f)
        canvas.drawRoundRect(rect, 22f, 22f, strokePaint)
    }

    private fun drawFreezeBorder(canvas: Canvas) {
        paint.color = 0x2238BDF8
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        val pulse = 130 + (sin(playTimeMs * 0.008f) * 65f).toInt()
        strokePaint.color = Color.argb(pulse.coerceIn(70, 210), 125, 211, 252)
        strokePaint.strokeWidth = 9f
        rect.set(22f, 12f, GameSpace.WIDTH - 22f, GameSpace.HEIGHT - 12f)
        canvas.drawRoundRect(rect, 22f, 22f, strokePaint)
        assets.iconFreeze?.let { ice ->
            bitmapPaint.alpha = 140
            for (cornerX in floatArrayOf(148f, GameSpace.WIDTH - 148f)) {
                rect.set(cornerX - 24f, 146f - 24f, cornerX + 24f, 146f + 24f)
                canvas.drawBitmap(ice, null, rect, bitmapPaint)
            }
            bitmapPaint.alpha = 255
        }
    }

    private fun drawDojoLantern(canvas: Canvas, cx: Float, cy: Float, swayPhase: Float) {
        val sway = sin(swayPhase) * 4.5f
        strokePaint.color = 0xFFD97706.toInt()
        strokePaint.strokeWidth = 3f
        canvas.drawLine(cx, 106f, cx + sway * 0.3f, cy - 42f, strokePaint)

        canvas.withSave {
            translate(cx, cy)
            rotate(sway)
            paint.shader = lanternGlow
            drawCircle(0f, 0f, 110f, paint)
            paint.shader = null
            val bm = assets.dojoLantern
            if (bm != null) {
                bitmapPaint.alpha = 230
                rect.set(-46f, -46f, 46f, 46f)
                drawBitmap(bm, null, rect, bitmapPaint)
                bitmapPaint.alpha = 255
            } else {
                paint.color = 0xFFDC2626.toInt()
                rect.set(-28f, -38f, 28f, 38f)
                drawOval(rect, paint)
            }
        }
    }

    private fun drawAmbientPetals(canvas: Canvas) {
        val bm = assets.blossomPetal ?: return
        bitmapPaint.alpha = 128
        for (petal in petals) {
            canvas.withSave {
                translate(petal.x, petal.y)
                rotate(petal.angle)
                val r = petal.size
                rect.set(-r, -r, r, r)
                drawBitmap(bm, null, rect, bitmapPaint)
            }
        }
        bitmapPaint.alpha = 255
    }

    private fun drawJuiceSplats(canvas: Canvas) {
        val splats = assets.splats
        for (s in logic.splats) {
            val fade = (s.lifeMs / 950f).coerceIn(0f, 1f)
            val alpha = (fade * 92f).toInt().coerceIn(0, 92)
            if (alpha <= 0) continue
            canvas.withSave {
                translate(s.x, s.y)
                rotate(s.angleDeg)
                if (splats.isNotEmpty()) {
                    tintedBitmapPaint.colorFilter = tintFilter(s.color)
                    tintedBitmapPaint.alpha = alpha
                    val r = s.radius * 0.78f
                    rect.set(-r, -r, r, r)
                    drawBitmap(splats[s.variant.mod(splats.size)], null, rect, tintedBitmapPaint)
                } else {
                    paint.color = ColorUtils.setAlphaComponent(s.color, alpha)
                    drawCircle(0f, 0f, s.radius * 0.52f, paint)
                    drawCircle(-s.radius * 0.42f, s.radius * 0.28f, s.radius * 0.24f, paint)
                    drawCircle(s.radius * 0.45f, -s.radius * 0.22f, s.radius * 0.2f, paint)
                }
            }
        }
        tintedBitmapPaint.colorFilter = null
        tintedBitmapPaint.alpha = 255
    }

    private fun drawLaunchTelegraphs(canvas: Canvas) {
        for (f in logic.fruits) {
            if (f.y <= 900f || f.vy >= 0f) continue
            val col = when (f.kind) {
                FruitKind.BOMB -> 0xFFEF4444.toInt()
                FruitKind.PINATA -> 0xFFEC4899.toInt()
                FruitKind.FREEZE_BANANA -> 0xFF38BDF8.toInt()
                else -> f.kind.innerColor
            }
            val pulse = 0.65f + 0.35f * sin(playTimeMs * 0.02f)
            strokePaint.color = ColorUtils.setAlphaComponent(col, (pulse * 220f).toInt().coerceIn(60, 230))
            strokePaint.strokeWidth = 5f
            rect.set(f.x - 34f, 1008f, f.x + 34f, 1034f)
            canvas.drawOval(rect, strokePaint)

            // Upward launch arrow triangle
            path.rewind()
            path.moveTo(f.x, 976f)
            path.lineTo(f.x - 16f, 1000f)
            path.lineTo(f.x + 16f, 1000f)
            path.close()
            paint.color = col
            canvas.drawPath(path, paint)
        }
    }

    private fun drawSlicedHalves(canvas: Canvas) {
        for (h in logic.halves) {
            val fade = (h.lifeMs / 360f).coerceIn(0f, 1f)
            val alpha = (fade * 255f).toInt().coerceIn(0, 255)
            val bm = assets.fruitBitmap(h.kind)
            canvas.withSave {
                translate(h.x, h.y)
                rotate(h.angleDeg)
                val r = h.radius
                if (bm != null) {
                    bitmapPaint.alpha = alpha
                    if (h.side < 0) {
                        clipRect(-r * 1.15f, -r * 1.15f, r * 1.15f, 0f)
                    } else {
                        clipRect(-r * 1.15f, 0f, r * 1.15f, r * 1.15f)
                    }
                    rect.set(-r, -r, r, r)
                    drawBitmap(bm, null, rect, bitmapPaint)

                    strokePaint.color = ColorUtils.setAlphaComponent(h.innerColor, alpha)
                    strokePaint.strokeWidth = 7f
                    drawLine(-r * 0.72f, 0f, r * 0.72f, 0f, strokePaint)
                } else {
                    paint.color = ColorUtils.setAlphaComponent(h.outerColor, alpha)
                    rect.set(-r, -r, r, r)
                    drawArc(rect, if (h.side < 0) 180f else 0f, 180f, true, paint)
                    paint.color = ColorUtils.setAlphaComponent(h.innerColor, alpha)
                    rect.set(-r * 0.72f, -r * 0.72f, r * 0.72f, r * 0.72f)
                    drawArc(rect, if (h.side < 0) 180f else 0f, 180f, true, paint)
                }
            }
        }
        bitmapPaint.alpha = 255
    }

    private fun drawFruits(canvas: Canvas) {
        for (f in logic.fruits) {
            val r = f.kind.radius
            canvas.withSave {
                translate(f.x, f.y)
                if (f.kind == FruitKind.BOMB) {
                    val pulse = 0.6f + 0.4f * sin(playTimeMs * 0.022f)
                    paint.color = Color.argb((pulse * 78f).toInt(), 239, 68, 68)
                    drawCircle(0f, 0f, r * 1.38f, paint)
                    strokePaint.color = Color.argb((pulse * 225f).toInt(), 248, 113, 113)
                    strokePaint.strokeWidth = 6f
                    drawCircle(0f, 0f, r * 1.18f, strokePaint)
                } else if (f.kind == FruitKind.PINATA) {
                    val shimmer = (playTimeMs * 0.14f) % 360f
                    strokePaint.color = 0xCCF472B6.toInt()
                    strokePaint.strokeWidth = 6f
                    drawCircle(0f, 0f, r * 1.14f, strokePaint)
                    ArcadeArt.drawStar(this, 0f, 0f, r * 1.24f, r * 0.85f, 0x38F472B6, null, 0f, shimmer)
                } else if (f.kind == FruitKind.FREEZE_BANANA) {
                    paint.color = 0x4438BDF8
                    drawCircle(0f, 0f, r * 1.26f, paint)
                    strokePaint.color = 0xCC7DD3FC.toInt()
                    strokePaint.strokeWidth = 6f
                    drawCircle(0f, 0f, r * 1.1f, strokePaint)
                }

                rotate(f.angleDeg)
                val bm = assets.fruitBitmap(f.kind)
                if (bm != null) {
                    // Subtle soft shadow behind 3D sprite
                    paint.color = 0x3D000000
                    drawCircle(4f, 8f, r * 0.84f, paint)
                    rect.set(-r, -r, r, r)
                    drawBitmap(bm, null, rect, bitmapPaint)

                    if (f.kind == FruitKind.BOMB) {
                        val sparkBm = assets.spark
                        val sScale = 0.48f + 0.16f * sin(playTimeMs * 0.035f)
                        val sr = r * sScale
                        val fx = r * 0.54f
                        val fy = -r * 0.58f
                        if (sparkBm != null) {
                            rect.set(fx - sr, fy - sr, fx + sr, fy + sr)
                            drawBitmap(sparkBm, null, rect, bitmapPaint)
                        } else {
                            paint.color = 0xFFFACC15.toInt()
                            drawCircle(fx, fy, 11f, paint)
                        }
                    } else if (f.kind == FruitKind.FREEZE_BANANA) {
                        assets.iconFreeze?.let { ice ->
                            rect.set(r * 0.2f, -r * 0.85f, r * 0.88f, -r * 0.17f)
                            drawBitmap(ice, null, rect, bitmapPaint)
                        }
                    }
                } else {
                    drawFallbackFruit(this, f.kind, r)
                }
            }
        }
    }

    private fun drawFallbackFruit(canvas: Canvas, kind: FruitKind, r: Float) {
        if (kind == FruitKind.BOMB) {
            paint.color = kind.outerColor
            canvas.drawCircle(0f, 0f, r, paint)
            strokePaint.color = 0xFFEF4444.toInt()
            strokePaint.strokeWidth = 9f
            canvas.drawLine(-r * 0.42f, -r * 0.42f, r * 0.42f, r * 0.42f, strokePaint)
            canvas.drawLine(-r * 0.42f, r * 0.42f, r * 0.42f, -r * 0.42f, strokePaint)
        } else {
            paint.color = kind.outerColor
            canvas.drawCircle(0f, 0f, r, paint)
            paint.color = kind.innerColor
            canvas.drawCircle(0f, 0f, r * 0.72f, paint)
        }
    }

    private fun drawImpactFx(canvas: Canvas) {
        for (sl in logic.slashes) {
            val t = (sl.lifeMs.toFloat() / sl.maxLifeMs).coerceIn(0f, 1f)
            val alpha = (t * 245f).toInt().coerceIn(0, 245)
            val slashBm = if (sl.isPowerPunch) (assets.slash2 ?: assets.slash1) else assets.slash1
            canvas.withSave {
                translate(sl.x, sl.y)
                rotate(sl.angleDeg)
                if (slashBm != null) {
                    tintedBitmapPaint.colorFilter = tintFilter(if (sl.isPowerPunch) 0xFFFACC15.toInt() else sl.color)
                    tintedBitmapPaint.alpha = alpha
                    val sz = (128f + (1f - t) * 72f) * (if (sl.isPowerPunch) 1.28f else 1.0f)
                    rect.set(-sz, -sz, sz, sz)
                    drawBitmap(slashBm, null, rect, tintedBitmapPaint)
                } else {
                    strokePaint.color = ColorUtils.setAlphaComponent(sl.color, alpha)
                    strokePaint.strokeWidth = 14f * t
                    drawLine(-110f, 0f, 110f, 0f, strokePaint)
                }
                if (sl.isPowerPunch) {
                    assets.fxCollision?.let { col ->
                        bitmapPaint.alpha = (t * 215f).toInt().coerceIn(0, 215)
                        val cr = 68f + (1f - t) * 38f
                        rect.set(-cr, -cr, cr, cr)
                        drawBitmap(col, null, rect, bitmapPaint)
                    }
                }
            }
        }
        tintedBitmapPaint.colorFilter = null
        tintedBitmapPaint.alpha = 255
        bitmapPaint.alpha = 255

        for (b in logic.blasts) {
            val t = (b.lifeMs.toFloat() / b.maxLifeMs).coerceIn(0f, 1f)
            val progress = 1f - t
            val alpha = (t * 225f).toInt().coerceIn(0, 225)
            val radius = 110f + progress * 170f
            assets.smoke?.let { smoke ->
                bitmapPaint.alpha = (alpha * 0.85f).toInt()
                rect.set(b.x - radius, b.y - radius, b.x + radius, b.y + radius)
                canvas.drawBitmap(smoke, null, rect, bitmapPaint)
            }
            strokePaint.color = ColorUtils.setAlphaComponent(0xFFF97316.toInt(), alpha)
            strokePaint.strokeWidth = 12f * t + 3f
            canvas.drawCircle(b.x, b.y, radius * 0.88f, strokePaint)
        }
        bitmapPaint.alpha = 255
    }

    private fun drawBladeRibbonsAndGloves(canvas: Canvas) {
        val ribbonCore = when {
            logic.isFrenzyActive -> 0xFFFEF08A.toInt()
            logic.isFreezeActive -> 0xFFE0F2FE.toInt()
            else -> Color.WHITE
        }
        val ribbonEdgeOverride = when {
            logic.isFrenzyActive -> 0xFFF59E0B.toInt()
            logic.isFreezeActive -> 0xFF38BDF8.toInt()
            else -> null
        }

        for (slot in 0 until playerCount) {
            val col = ribbonEdgeOverride ?: Palette.player(slot)
            for (h in 0..1) {
                val trail = handTrails[slot][h]
                if (trail.isEmpty()) continue
                if (trail.size >= 2) {
                    val trailCount = trail.size
                    for (i in 1 until trailCount) {
                        val frac = i.toFloat() / trailCount
                        val prev = trail[i - 1]
                        val curr = trail[i]
                        strokePaint.color = ColorUtils.setAlphaComponent(col, (frac * 220).toInt())
                        strokePaint.strokeWidth = 8f + frac * 22f
                        canvas.drawLine(prev.x, prev.y, curr.x, curr.y, strokePaint)
                        strokePaint.color = ColorUtils.setAlphaComponent(ribbonCore, (frac * 200).toInt())
                        strokePaint.strokeWidth = 3f + frac * 9f
                        canvas.drawLine(prev.x, prev.y, curr.x, curr.y, strokePaint)
                    }
                }
                val tip = trail.last()
                val speed = handSpeeds[slot][h]
                val speedBoost = ((speed - 450f) / 1500f).coerceIn(0f, 0.35f)
                val gloveSize = 46f * (1f + speedBoost)
                val playerColor = Palette.player(slot)

                paint.color = ColorUtils.setAlphaComponent(playerColor, 68)
                canvas.drawCircle(tip.x, tip.y, gloveSize * 1.16f, paint)
                strokePaint.color = ColorUtils.setAlphaComponent(playerColor, 215)
                strokePaint.strokeWidth = 4f
                canvas.drawCircle(tip.x, tip.y, gloveSize * 0.98f, strokePaint)

                val gloveBm = assets.boxingGlove
                if (gloveBm != null) {
                    val tilt = ((handAngles[slot][h] * 0.14f)).coerceIn(-22f, 22f)
                    canvas.withSave {
                        translate(tip.x, tip.y)
                        rotate(tilt)
                        if (h == 1) scale(-1f, 1f)
                        rect.set(-gloveSize, -gloveSize, gloveSize, gloveSize)
                        drawBitmap(gloveBm, null, rect, bitmapPaint)
                    }
                } else {
                    paint.color = playerColor
                    canvas.drawCircle(tip.x, tip.y, 18f, paint)
                    paint.color = Color.WHITE
                    canvas.drawCircle(tip.x, tip.y, 9f, paint)
                }
            }
        }
    }

    private fun drawActiveModeBanner(canvas: Canvas) {
        val frenzy = logic.isFrenzyActive
        val freeze = logic.isFreezeActive
        if (!frenzy && !freeze) return
        val cx = GameSpace.WIDTH / 2f
        val bgColor = if (frenzy) 0xE83B1D06.toInt() else 0xE80A253D.toInt()
        val borderColor = if (frenzy) 0xFFFACC15.toInt() else 0xFF38BDF8.toInt()
        val label = if (frenzy) "PUNCH FRENZY!  •  NO BOMBS!" else "FREEZE TIME!  •  SLOW-MO!"
        val icon = if (frenzy) assets.iconFire else assets.iconFreeze

        ArcadeArt.drawGlassPill(canvas, cx - 330f, 184f, cx + 330f, 236f, 22f, bgColor, borderColor, 3f)
        icon?.let { bm ->
            rect.set(cx - 312f, 192f, cx - 276f, 228f)
            canvas.drawBitmap(bm, null, rect, bitmapPaint)
            rect.set(cx + 276f, 192f, cx + 312f, 228f)
            canvas.drawBitmap(bm, null, rect, bitmapPaint)
        }
        drawDisplayText(canvas, label, cx, 221f, 26f, if (frenzy) 0xFFFEF08A.toInt() else 0xFFE0F2FE.toInt(), outlineWidth = 4f)
    }

    private fun drawBottomHud(canvas: Canvas) {
        // Bottom-left arcade stats card
        ArcadeArt.drawGlassPill(canvas, 28f, 940f, 470f, 1054f, 26f, 0xDC1A1010.toInt(), 0xFFF59E0B.toInt(), 3f)
        val badge = assets.watermelon
        if (badge != null) {
            rect.set(46f, 958f, 122f, 1034f)
            canvas.drawBitmap(badge, null, rect, bitmapPaint)
        } else {
            paint.color = 0xFFEF4444.toInt()
            canvas.drawCircle(84f, 996f, 30f, paint)
        }
        drawDisplayText(canvas, "SLICED ${logic.slicedCount}", 136f, 991f, 34f, Color.WHITE, Paint.Align.LEFT, outlineWidth = 4f)
        ArcadeArt.drawOutlinedText(
            canvas,
            "BEST ×${logic.bestStreak}  •  PUNCHES ${logic.powerPunchCount}",
            136f,
            1031f,
            21f,
            0xFFFDE68A.toInt(),
            Paint.Align.LEFT,
            outlineWidth = 3f,
        )

        // Bottom-right Fruit Punch Meter card
        val frenzy = logic.isFrenzyActive
        val borderCol = if (frenzy) 0xFFFACC15.toInt() else 0xFFEC4899.toInt()
        ArcadeArt.drawGlassPill(canvas, 1368f, 940f, 1892f, 1054f, 26f, 0xDC1A1010.toInt(), borderCol, 3f)
        val cupBounce = if (logic.punchCharge > 0) sin(playTimeMs * 0.014f) * 4f else 0f
        val cup = assets.punchCup
        if (cup != null) {
            rect.set(1386f, 954f + cupBounce, 1468f, 1036f + cupBounce)
            canvas.drawBitmap(cup, null, rect, bitmapPaint)
        } else {
            paint.color = 0xFFEC4899.toInt()
            canvas.drawCircle(1427f, 996f + cupBounce, 28f, paint)
        }
        val title = if (frenzy) "PUNCH FRENZY!" else "PUNCH METER"
        drawDisplayText(
            canvas,
            title,
            1480f,
            986f,
            28f,
            if (frenzy) 0xFFFACC15.toInt() else Color.WHITE,
            Paint.Align.LEFT,
            outlineWidth = 4f,
        )
        ArcadeArt.drawOutlinedText(
            canvas,
            "${logic.punchCharge}%",
            1868f,
            986f,
            26f,
            0xFFFDE047.toInt(),
            Paint.Align.RIGHT,
            outlineWidth = 3.5f,
        )

        // Juice progress bar track + glossy gradient fill
        rect.set(1480f, 1004f, 1868f, 1034f)
        paint.color = 0xAA0C0709.toInt()
        canvas.drawRoundRect(rect, 15f, 15f, paint)
        val frac = (logic.punchCharge / 100f).coerceIn(0f, 1f)
        if (frac > 0.01f) {
            val fillRight = 1480f + (1868f - 1480f) * frac
            rect.set(1480f, 1004f, fillRight, 1034f)
            paint.shader = punchMeterGradient
            canvas.drawRoundRect(rect, 15f, 15f, paint)
            paint.shader = null
            if (fillRight - 1480f > 20f) {
                rect.set(1486f, 1007f, fillRight - 6f, 1016f)
                paint.color = 0x55FFFFFF
                canvas.drawRoundRect(rect, 6f, 6f, paint)
            }
        }
        strokePaint.color = 0x88FFFFFF.toInt()
        strokePaint.strokeWidth = 2f
        rect.set(1480f, 1004f, 1868f, 1034f)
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

    private class BlossomPetal(
        var x: Float,
        var y: Float,
        val vx: Float,
        val vy: Float,
        val size: Float,
        var angle: Float,
        val spin: Float,
    )

    private companion object {
        const val MAX_TRAIL_POINTS = 10
        const val TRACKING_GRACE_MS = 1_500L
        const val PETAL_COUNT = 8
    }
}
