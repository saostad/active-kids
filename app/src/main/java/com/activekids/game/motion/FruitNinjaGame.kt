package com.activekids.game.motion

import android.content.Context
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
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal class FruitNinjaGame(
    settings: AppSettings,
    sound: SoundFx,
    context: Context? = null,
    private val orchard: Boolean = false,
) : TimedMotionGame(settings.copy(maxPlayers = minOf(settings.maxPlayers, 2)), sound) {
    override val kind = GameKind.FRUIT_NINJA
    override val scoreSound: SoundFx.Sfx? = null
    override val showWavePill = false
    override val countdownCaption
        get() = if (orchard) tr("Slice along the gold line for double points", "روی خط طلایی ببُر تا دو برابر امتیاز بگیری")
        else tr(
            "Swipe fruit from any edge. Avoid bombs.",
            "میوه‌ها را از هر طرف ببُر. مراقب بمب‌ها باش.",
        )

    private val playerCount = minOf(settings.maxPlayers, 2).coerceAtLeast(1)
    private val logic = FruitNinjaLogic(
        playerCount, settings.difficultyFor(GameKind.FRUIT_NINJA),
        protectionMs = settings.heartRecoveryMs,
        swipeDistance = settings.fruitSwipeDistance,
        flightSpeedPercent = settings.fruitFlightSpeedPercent,
        orchard = orchard,
        chainLinks = settings.mechanics.fruitChainLinks, chainReach = settings.mechanics.fruitChainReach,
    )
    private val assets = FruitPunchAssets.load(context)
    private val displayTypeface = assets.displayTypeface ?: Typeface.DEFAULT_BOLD

    private var hasStartedPlay = false
    private var missingMs = 0L
    private val comboLabel = arrayOfNulls<String>(2)
    private val comboUntil = LongArray(2)
    private data class Link(val from: Point, val end: Point, val time: Long, val color: Int)
    private val chain = ArrayList<Link>()
    private val handTrails = LimbTrails(playerCount, maxPoints = MAX_TRAIL_POINTS)
    private val market = SeeThroughStage(settings.sceneryOpacityPercent, tint = 0x251728, topAlpha = 0x44, bottomAlpha = 0x66, edgeAlpha = 0x58)
    private val impact = settings.fruitImpactPercent / 100f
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

    private val punchMeterGradient = LinearGradient(
        1480f, 0f, 1868f, 0f,
        intArrayOf(0xFFEC4899.toInt(), 0xFFF97316.toInt(), 0xFFFACC15.toInt()),
        null,
        Shader.TileMode.CLAMP,
    )

    override val mistakes get() = logic.collisions
    override val playerMistakes get() = participants.associateWith { logic.mistakesFor(it) }
    override val streak get() = logic.streak
    override val feverActive get() = logic.isFrenzyActive || logic.streak >= 5
    override val feverPillLabel: String? get() = null

    internal val activeFruitsForSim: List<FruitEntity> get() = logic.fruits

    override fun readyToPlay(poses: Map<Int, MotionPose>, dtMs: Long): Boolean {
        if (!hasStartedPlay) {
            if (poses.isEmpty()) return false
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
        handTrails.update(poses)
        chain.removeAll { playTimeMs - it.time >= FruitNinjaLogic.COMBO_WINDOW_MS }

        val gained = logic.advance(dtMs, poses)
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

    private fun emitLogicEvents() {
        fruitSound(logic.events)?.let { cue(it) }
        for (ev in logic.events) {
            when (ev.type) {
                FruitEventType.FRUIT_SLICED -> {
                    val col = ev.kind?.innerColor ?: 0xFFFACC15.toInt()
                    fx.burst(ev.x, ev.y, ParticleStyle.BUBBLE_DROP, 7, col, 260f, 8f, 370L)
                }
                FruitEventType.POWER_PUNCH -> Unit
                FruitEventType.CHAIN_SLICE -> {
                    val color = Palette.player(ev.slot)
                    chain += Link(checkNotNull(ev.origin), Point(ev.x, ev.y), playTimeMs, color)
                    fx.burst(ev.x, ev.y, ParticleStyle.SPARKLE, 8, color)
                    comboLabel[ev.slot] = tr("CHAIN ×${ev.comboCount}", "زنجیره ×${AppLocale.num(ev.comboCount)}")
                    comboUntil[ev.slot] = playTimeMs + COMBO_LABEL_MS
                }
                FruitEventType.COMBO_BONUS -> {
                    comboLabel[ev.slot] = tr("${ev.comboCount} FRUIT COMBO", "کمبوی ${ev.comboCount} میوه!")
                    comboUntil[ev.slot] = playTimeMs + COMBO_LABEL_MS
                }
                FruitEventType.FREEZE_ACTIVATED -> {
                    fx.flash(0xFF38BDF8.toInt(), 70, 260L)
                    fx.burst(ev.x, ev.y, ParticleStyle.RING, 1, 0xFF7DD3FC.toInt(), 0f, 92f, 480L)
                    fx.burst(ev.x, ev.y, ParticleStyle.SNOW, 18, 0xFFE0F2FE.toInt(), 300f, 15f, 700L)
                }
                FruitEventType.FRENZY_ACTIVATED -> {
                    fx.flash(0xFFFACC15.toInt(), 88, 280L)
                }
                FruitEventType.BOMB_HIT -> {
                    fx.shake(26f * impact, 360L)
                    fx.flash(0xFFEF4444.toInt(), (120 * impact).toInt(), 260L)
                    fx.burst(ev.x, ev.y, ParticleStyle.EMBER, 22, 0xFFF97316.toInt(), 460f, 18f, 620L)
                    comboUntil[ev.slot] = 0L
                }
                FruitEventType.HEART_RECOVERED -> {
                    fx.popup(tr("JUICE BOOST!", "تقویت آبمیوه!"), 1560f, 195f, 0xFF4ADE80.toInt(), 40f, 950L)
                }
            }
        }
    }

    override fun drawPlay(canvas: Canvas) {
        drawMarketStand(canvas)
        drawJuiceSplats(canvas)
        drawLaunchTelegraphs(canvas)
        drawSlicedHalves(canvas)
        drawFruits(canvas)
        if (orchard) drawGrain(canvas)
        for (link in chain) {
            val remaining = 1f - (playTimeMs - link.time).toFloat() / FruitNinjaLogic.COMBO_WINDOW_MS
            strokePaint.strokeWidth = 19f * remaining
            strokePaint.color = ColorUtils.setAlphaComponent(link.color, (190f * remaining).toInt())
            canvas.drawLine(link.from.x, link.from.y, link.end.x, link.end.y, strokePaint)
            strokePaint.strokeWidth = 5f * remaining
            strokePaint.color = ColorUtils.setAlphaComponent(Color.WHITE, (245f * remaining).toInt())
            canvas.drawLine(link.from.x, link.from.y, link.end.x, link.end.y, strokePaint)
        }
        drawImpactFx(canvas)
        drawSwipeTrails(canvas)
        drawActiveModeBanner(canvas)
        drawBottomHud(canvas)
        for (slot in 0 until playerCount) {
            val label = comboLabel[slot] ?: continue
            if (playTimeMs < comboUntil[slot]) {
                val x = if (slot == 0) 200f else 540f
                drawDisplayText(canvas, label, x, 1010f, 34f, Palette.player(slot))
            }
        }
    }

    private fun drawMarketStand(canvas: Canvas) {
        market.backdrop(canvas) {
            (chapterBackdrop ?: assets.orchard)?.let {
                rect.set(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT)
                canvas.drawBitmap(it, null, rect, bitmapPaint)
            }
        }

        if (logic.isFrenzyActive) {
            drawFrenzyBorder(canvas)
        }
        if (logic.isFreezeActive) {
            drawFreezeBorder(canvas)
        }
        if (logic.bombFlashMs > 0L) {
            val alpha = ((logic.bombFlashMs / 450f) * 115f * impact).toInt().coerceIn(0, 115)
            paint.color = Color.argb(alpha, 239, 68, 68)
            canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        }
    }

    private fun drawFrenzyBorder(canvas: Canvas) {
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
            val (x, y, rotation) = when (f.launchEdge) {
                FruitEdge.TOP -> {
                    if (f.y >= 0f) continue
                    Triple(f.x, 128f, 180f)
                }
                FruitEdge.RIGHT -> {
                    if (f.x <= GameSpace.WIDTH) continue
                    Triple(GameSpace.WIDTH - 46f, f.y, -90f)
                }
                FruitEdge.BOTTOM -> {
                    if (f.y <= GameSpace.HEIGHT || f.vy >= 0f) continue
                    Triple(f.x, if (f.x >= 1368f) 895f else 1034f, 0f)
                }
                FruitEdge.LEFT -> {
                    if (f.x >= 0f) continue
                    Triple(46f, f.y, 90f)
                }
                null -> continue
            }
            val col = when (f.kind) {
                FruitKind.BOMB -> 0xFFEF4444.toInt()
                FruitKind.PINATA -> 0xFFEC4899.toInt()
                FruitKind.FREEZE_BANANA -> 0xFF38BDF8.toInt()
                else -> f.kind.innerColor
            }
            val pulse = 0.65f + 0.35f * sin(playTimeMs * 0.02f)
            strokePaint.color = ColorUtils.setAlphaComponent(col, (pulse * 220f).toInt().coerceIn(60, 230))
            strokePaint.strokeWidth = 5f
            canvas.withSave {
                translate(x, y)
                rotate(rotation)
                if (f.kind == FruitKind.BOMB) {
                    paint.color = 0xEB921B34.toInt()
                    drawCircle(0f, 12f, 30f, paint)
                    rotate(-rotation, 0f, 12f)
                    ArcadeArt.drawOutlinedText(this, "!", 0f, 26f, 40f, Color.WHITE, outlineWidth = 2f)
                    return@withSave
                }
                rect.set(-34f, -7f, 34f, 17f)
                drawOval(rect, strokePaint)
                path.rewind()
                path.moveTo(0f, -38f)
                path.lineTo(-16f, -14f)
                path.lineTo(16f, -14f)
                path.close()
                paint.color = col
                drawPath(path, paint)
            }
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
                    save()
                    if (h.side < 0) {
                        clipRect(-r * 1.15f, -r * 1.15f, r * 1.15f, 0f)
                    } else {
                        clipRect(-r * 1.15f, 0f, r * 1.15f, r * 1.15f)
                    }
                    rect.set(-r, -r, r, r)
                    rotate(h.spriteAngleDeg - h.cutAngleDeg)
                    drawBitmap(bm, null, rect, bitmapPaint)
                    restore()
                    if (h.kind != FruitKind.PINATA) {
                        rect.set(-r * 0.69f, -r * 0.15f, r * 0.69f, r * 0.15f)
                        paint.color = ColorUtils.setAlphaComponent(h.outerColor, alpha)
                        drawOval(rect, paint)
                        rect.inset(r * 0.05f, r * 0.035f)
                        paint.color = ColorUtils.setAlphaComponent(h.innerColor, alpha)
                        drawOval(rect, paint)
                        drawPulp(this, h.kind, r, alpha)
                    }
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

    /** Local cut coordinates rotate with the two separating halves. */
    private fun drawPulp(canvas: Canvas, kind: FruitKind, r: Float, alpha: Int) {
        paint.color = Color.argb(alpha, 255, 239, 177)
        when (kind) {
            FruitKind.ORANGE, FruitKind.PINEAPPLE -> {
                strokePaint.strokeWidth = r * .023f
                strokePaint.color = paint.color
                for (i in 0..7) {
                    val a = (i * PI / 4).toFloat()
                    canvas.drawLine(0f, 0f, r * .61f * cos(a), r * .105f * sin(a), strokePaint)
                }
            }
            FruitKind.KIWI, FruitKind.WATERMELON -> {
                if (kind == FruitKind.KIWI) canvas.drawOval(-r * .22f, -r * .06f, r * .22f, r * .06f, paint)
                paint.color = Color.argb(alpha, 48, 34, 35)
                for (i in 0..9) {
                    val a = (i * PI / 5).toFloat()
                    canvas.drawCircle(.42f * r * cos(a), .064f * r * sin(a), .027f * r, paint)
                }
            }
            else -> canvas.drawOval(-r * .32f, -r * .05f, r * .32f, r * .05f, paint)
        }
        paint.color = Color.argb(alpha / 2, 255, 255, 255)
        canvas.drawOval(-.49f * r, -.072f * r, -.23f * r, -.03f * r, paint)
    }

    private fun drawGrain(canvas: Canvas) {
        for (fruit in logic.fruits) {
            val vertical = fruit.verticalCut ?: continue
            canvas.withSave {
                translate(fruit.x, fruit.y)
                if (vertical) rotate(90f)
                val r = fruit.kind.radius
                strokePaint.color = 0xDF442307.toInt()
                strokePaint.strokeWidth = 13f
                drawLine(-r, 0f, r, 0f, strokePaint)
                strokePaint.color = 0xFFFFEA72.toInt()
                strokePaint.strokeWidth = 6f
                drawLine(-r, 0f, r, 0f, strokePaint)
                for (sign in intArrayOf(-1, 1)) {
                    val x = r * sign
                    drawLine(x, 0f, x * .72f, -13f, strokePaint)
                    drawLine(x, 0f, x * .72f, 13f, strokePaint)
                }
            }
        }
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
                    rect.set(-sz, -sz * 0.16f, sz, sz * 0.16f)
                    drawBitmap(slashBm, null, rect, tintedBitmapPaint)
                } else {
                    strokePaint.color = ColorUtils.setAlphaComponent(sl.color, alpha)
                    strokePaint.strokeWidth = 14f * t
                    drawLine(-110f, 0f, 110f, 0f, strokePaint)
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

    private fun drawSwipeTrails(canvas: Canvas) {
        val ribbonCore = when {
            logic.isFrenzyActive -> 0xFFFEF08A.toInt()
            logic.isFreezeActive -> 0xFFE0F2FE.toInt()
            else -> Color.WHITE
        }
        handTrails.draw(canvas, ribbonCore)
    }

    private fun drawActiveModeBanner(canvas: Canvas) {
        if (!logic.isFrenzyActive && !logic.isFreezeActive) return
        val both = logic.isFrenzyActive && logic.isFreezeActive
        fun mode(frenzy: Boolean, leftMs: Long) {
            val x = GameSpace.WIDTH / 2f + when {
                !both -> 0f
                frenzy -> -160f
                else -> 160f
            }
            val seconds = AppLocale.num((leftMs + 999L) / 1000L)
            val tint = if (frenzy) 0xFFFFDA79.toInt() else 0xFF7DD3FC.toInt()
            val icon = if (frenzy) assets.iconFire else assets.iconFreeze
            val title = if (frenzy) tr("Frenzy", "طوفان") else tr("Slow motion", "حرکت آهسته")
            ArcadeArt.drawGlassPill(canvas, x - 152f, 184f, x + 152f, 237f, 21f, 0xDF161629.toInt(), tint, 2f)
            icon?.let {
                rect.set(x - 133f, 191f, x - 95f, 229f)
                canvas.drawBitmap(it, null, rect, bitmapPaint)
            }
            drawDisplayText(canvas, "$title  ·  $seconds", x + 19f, 220f, 27f, tint, outlineWidth = 3f)
        }
        if (logic.isFrenzyActive) mode(true, logic.frenzyMs)
        if (logic.isFreezeActive) mode(false, logic.freezeMs)
    }

    private fun drawBottomHud(canvas: Canvas) {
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
        val title = if (frenzy) tr("PUNCH FRENZY!", "طوفان میوه!") else tr("FRENZY METER", "نوار طوفان")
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
            tr("${logic.punchCharge}%", "${logic.punchCharge}٪"),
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
        val text = AppLocale.digits(value)
        val face = DisplayFont.resolve(displayTypeface, display = true)
        displayOutlinePaint.typeface = face
        displayOutlinePaint.textSize = size
        displayOutlinePaint.textAlign = align
        displayOutlinePaint.color = outlineColor
        displayOutlinePaint.strokeWidth = outlineWidth
        canvas.drawText(text, x, y, displayOutlinePaint)
        displayTextPaint.typeface = face
        displayTextPaint.textSize = size
        displayTextPaint.textAlign = align
        displayTextPaint.color = color
        canvas.drawText(text, x, y, displayTextPaint)
    }

    private fun tintFilter(color: Int): PorterDuffColorFilter =
        tintFilters.getOrPut(color) { PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN) }

    private companion object {
        const val COMBO_LABEL_MS = 680L
        const val MAX_TRAIL_POINTS = 10
        const val TRACKING_GRACE_MS = 1_500L
    }
}


/** Several fruit may split on the same sweep. One accent carries the most important feedback. */
internal fun fruitSound(events: List<FruitEvent>): SoundFx.Sfx? = when {
    events.isEmpty() -> null
    events.any { it.type == FruitEventType.BOMB_HIT } -> SoundFx.Sfx.BOMB
    events.any { it.type == FruitEventType.HEART_RECOVERED } -> SoundFx.Sfx.POWERUP
    events.any { it.type == FruitEventType.FRENZY_ACTIVATED } -> SoundFx.Sfx.FEVER
    events.any { it.type == FruitEventType.FREEZE_ACTIVATED } -> SoundFx.Sfx.FREEZE
    events.any { it.type == FruitEventType.COMBO_BONUS } -> SoundFx.Sfx.COMBO_UP
    events.any { it.kind == FruitKind.PINATA } -> SoundFx.Sfx.PERFECT
    events.any { it.type == FruitEventType.POWER_PUNCH } -> SoundFx.Sfx.PUNCH
    else -> SoundFx.Sfx.SLICE
}
