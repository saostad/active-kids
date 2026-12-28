package com.activekids.game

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
import com.activekids.i18n.AppLocale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

enum class ParticleStyle {
    CONFETTI, SPARKLE, RING, BUBBLE_DROP, EMBER, SNOW, NOTE, PETAL,
}

class Particle(
    var x: Float = 0f,
    var y: Float = 0f,
    var vx: Float = 0f,
    var vy: Float = 0f,
    var gravity: Float = 0f,
    var size: Float = 12f,
    var color: Int = Color.WHITE,
    var style: ParticleStyle = ParticleStyle.SPARKLE,
    var ageMs: Long = 0L,
    var lifeMs: Long = 600L,
    var angle: Float = 0f,
    var spin: Float = 0f,
)

class PopupText(
    var text: String,
    var x: Float,
    var y: Float,
    var color: Int,
    var size: Float = 52f,
    var ageMs: Long = 0L,
    var durationMs: Long = 850L,
    /** How far it floats up, per second. */
    val rise: Float = 70f,
)

/** Fixed-capacity ring buffer for smooth glowing hand trails with zero per-frame allocations. */
class HandTrail(private val capacity: Int = 8) {
    private val xs = FloatArray(capacity)
    private val ys = FloatArray(capacity)
    private var head = 0
    private var count = 0

    fun record(x: Float, y: Float) {
        xs[head] = x
        ys[head] = y
        head = (head + 1) % capacity
        if (count < capacity) count++
    }

    fun clear() {
        head = 0
        count = 0
    }

    fun draw(canvas: Canvas, color: Int, baseRadius: Float) {
        if (count < 2) return
        for (i in 0 until count) {
            val idx = (head - count + i + capacity) % capacity
            val t = (i + 1).toFloat() / count
            val alpha = (t * t * 145).toInt().coerceIn(0, 255)
            val r = baseRadius * (0.22f + 0.55f * t)
            ArcadeArt.drawGlowDot(canvas, xs[idx], ys[idx], r, ColorUtils.setAlphaComponent(color, alpha))
        }
    }
}

/** Pooled particle, popup, screen shake, and flash engine for arcade game feel. */
class GameEffects(private val random: Random = Random.Default) {
    /** Size of the canvas the effects are drawn on. */
    var width = GameSpace.WIDTH
    var height = GameSpace.HEIGHT

    private val particles = ArrayList<Particle>(MAX_PARTICLES)
    private val popups = ArrayList<PopupText>(MAX_POPUPS)

    private var shakeIntensity = 0f
    private var shakeRemainingMs = 0L
    private var shakeDurationMs = 1L

    private var flashColor = 0
    private var flashMaxAlpha = 0
    private var flashRemainingMs = 0L
    private var flashDurationMs = 1L

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    private val path = Path()
    private val rect = RectF()

    val particleCount: Int get() = particles.size
    val popupCount: Int get() = popups.size

    fun update(dtMs: Long) {
        if (dtMs <= 0L) return
        val dtSec = dtMs / 1000f

        var i = particles.size - 1
        while (i >= 0) {
            val p = particles[i]
            p.ageMs += dtMs
            if (p.ageMs >= p.lifeMs) {
                particles.removeAt(i)
            } else {
                p.vy += p.gravity * dtSec
                p.x += p.vx * dtSec
                p.y += p.vy * dtSec
                p.angle += p.spin * dtSec
            }
            i--
        }

        var j = popups.size - 1
        while (j >= 0) {
            val pop = popups[j]
            pop.ageMs += dtMs
            if (pop.ageMs >= pop.durationMs) {
                popups.removeAt(j)
            } else {
                pop.y = (pop.y - pop.rise * dtSec).coerceAtLeast(285f)
            }
            j--
        }

        if (shakeRemainingMs > 0L) {
            shakeRemainingMs = (shakeRemainingMs - dtMs).coerceAtLeast(0L)
        }
        if (flashRemainingMs > 0L) {
            flashRemainingMs = (flashRemainingMs - dtMs).coerceAtLeast(0L)
        }
    }

    fun burst(
        x: Float,
        y: Float,
        style: ParticleStyle,
        count: Int,
        color: Int,
        speed: Float = 320f,
        size: Float = 16f,
        lifeMs: Long = 650L,
    ) {
        if (style == ParticleStyle.RING) {
            addParticle(
                Particle(
                    x = x, y = y, size = size, color = color, style = style,
                    lifeMs = lifeMs,
                ),
            )
            return
        }
        val actual = count.coerceAtMost(24)
        for (n in 0 until actual) {
            val theta = (n.toFloat() / actual) * (2f * PI.toFloat()) + random.nextFloat() * 0.6f
            val spd = speed * (0.45f + random.nextFloat() * 0.75f)
            val gravity = when (style) {
                ParticleStyle.CONFETTI -> 520f
                ParticleStyle.BUBBLE_DROP -> 360f
                ParticleStyle.EMBER -> -120f
                ParticleStyle.SNOW -> 40f
                ParticleStyle.PETAL -> 95f
                ParticleStyle.NOTE -> -150f
                else -> 110f
            }
            addParticle(
                Particle(
                    x = x,
                    y = y,
                    vx = cos(theta) * spd,
                    vy = sin(theta) * spd - (if (style == ParticleStyle.CONFETTI) 180f else 0f),
                    gravity = gravity,
                    size = size * (0.7f + random.nextFloat() * 0.6f),
                    color = color,
                    style = style,
                    lifeMs = (lifeMs * (0.8f + random.nextFloat() * 0.4f)).toLong(),
                    angle = random.nextFloat() * 360f,
                    spin = (random.nextFloat() - 0.5f) * 420f,
                ),
            )
        }
    }

    fun ambientDrop(
        x: Float,
        y: Float,
        style: ParticleStyle,
        color: Int,
        vx: Float = 0f,
        vy: Float = 65f,
        size: Float = 10f,
        lifeMs: Long = 1600L,
    ) {
        addParticle(
            Particle(
                x = x, y = y, vx = vx, vy = vy,
                gravity = if (style == ParticleStyle.NOTE) -20f else 0f,
                size = size, color = color, style = style,
                lifeMs = lifeMs, angle = random.nextFloat() * 360f,
                spin = (random.nextFloat() - 0.5f) * 140f,
            ),
        )
    }

    fun confettiShower(width: Float = this.width, count: Int = 34) {
        for (i in 0 until count) {
            val c = CONFETTI_COLORS[i % CONFETTI_COLORS.size]
            addParticle(
                Particle(
                    x = random.nextFloat() * width,
                    y = -20f - random.nextFloat() * 140f,
                    vx = (random.nextFloat() - 0.5f) * 180f,
                    vy = 160f + random.nextFloat() * 240f,
                    gravity = 240f,
                    size = 13f + random.nextFloat() * 10f,
                    color = c,
                    style = ParticleStyle.CONFETTI,
                    lifeMs = 1700L + random.nextLong(900L),
                    angle = random.nextFloat() * 360f,
                    spin = (random.nextFloat() - 0.5f) * 520f,
                ),
            )
        }
    }

    fun popup(text: String, x: Float, y: Float, color: Int, size: Float = 50f, durationMs: Long = 850L, rise: Float = 70f) {
        if (popups.size >= MAX_POPUPS) popups.removeAt(0)
        popups.add(PopupText(text, x.within(130f, width - 130f), y.within(290f, height - 70f), color, size, 0L, durationMs, rise))
    }

    /** A small knock never cuts a stronger shake short. */
    fun shake(intensity: Float, durationMs: Long = 220L) {
        if (intensity <= 0f || shakeRemainingMs > 0L && shakeIntensity * shakeRemainingMs / shakeDurationMs > intensity) return
        shakeIntensity = intensity
        shakeDurationMs = durationMs.coerceAtLeast(1L)
        shakeRemainingMs = durationMs
    }

    fun flash(color: Int, alpha: Int = 80, durationMs: Long = 180L) {
        flashColor = color
        flashMaxAlpha = alpha.coerceIn(0, 255)
        flashDurationMs = durationMs.coerceAtLeast(1L)
        flashRemainingMs = durationMs
    }

    fun shakeOffset(): Pair<Float, Float> {
        if (shakeRemainingMs <= 0L) return 0f to 0f
        val ratio = shakeRemainingMs.toFloat() / shakeDurationMs
        val mag = shakeIntensity * ratio
        return (random.nextFloat() * 2f - 1f) * mag to (random.nextFloat() * 2f - 1f) * mag
    }

    fun draw(canvas: Canvas) {
        for (i in 0 until particles.size) {
            drawParticle(canvas, particles[i])
        }
        for (i in 0 until popups.size) {
            drawPopup(canvas, popups[i])
        }
        if (flashRemainingMs > 0L) {
            val alpha = (flashMaxAlpha * (flashRemainingMs.toFloat() / flashDurationMs)).toInt().coerceIn(0, 255)
            fillPaint.color = ColorUtils.setAlphaComponent(flashColor, alpha)
            canvas.drawRect(0f, 0f, width, height, fillPaint)
        }
    }

    private fun addParticle(p: Particle) {
        if (particles.size >= MAX_PARTICLES) particles.removeAt(0)
        particles.add(p)
    }

    private fun drawParticle(canvas: Canvas, p: Particle) {
        val t = (p.ageMs.toFloat() / p.lifeMs).coerceIn(0f, 1f)
        val alpha = ((1f - t) * 255).toInt().coerceIn(0, 255)
        val c = ColorUtils.setAlphaComponent(p.color, alpha)
        when (p.style) {
            ParticleStyle.RING -> {
                strokePaint.color = c
                strokePaint.strokeWidth = (14f * (1f - t) + 2f)
                canvas.drawCircle(p.x, p.y, p.size * (0.7f + t * 1.4f), strokePaint)
            }
            ParticleStyle.CONFETTI -> {
                fillPaint.color = c
                canvas.withSave {
                    translate(p.x, p.y)
                    rotate(p.angle)
                    val w = p.size
                    val h = p.size * (0.4f + 0.5f * kotlin.math.abs(cos(p.angle * 0.04f)))
                    rect.set(-w / 2f, -h / 2f, w / 2f, h / 2f)
                    drawRoundRect(rect, 3f, 3f, fillPaint)
                }
            }
            ParticleStyle.SPARKLE -> {
                val r = p.size * (1f - t * 0.35f)
                path.rewind()
                path.moveTo(p.x, p.y - r)
                path.lineTo(p.x + r * 0.28f, p.y - r * 0.28f)
                path.lineTo(p.x + r, p.y)
                path.lineTo(p.x + r * 0.28f, p.y + r * 0.28f)
                path.lineTo(p.x, p.y + r)
                path.lineTo(p.x - r * 0.28f, p.y + r * 0.28f)
                path.lineTo(p.x - r, p.y)
                path.lineTo(p.x - r * 0.28f, p.y - r * 0.28f)
                path.close()
                fillPaint.color = c
                canvas.drawPath(path, fillPaint)
            }
            ParticleStyle.BUBBLE_DROP -> {
                fillPaint.color = c
                canvas.drawCircle(p.x, p.y, p.size * (1f - t * 0.45f), fillPaint)
                fillPaint.color = ColorUtils.setAlphaComponent(Color.WHITE, (alpha * 0.7f).toInt())
                canvas.drawCircle(p.x - p.size * 0.25f, p.y - p.size * 0.25f, p.size * 0.25f, fillPaint)
            }
            ParticleStyle.EMBER -> {
                fillPaint.color = ColorUtils.setAlphaComponent(p.color, (alpha * 0.45f).toInt())
                canvas.drawCircle(p.x, p.y, p.size * 1.4f * (1f - t * 0.3f), fillPaint)
                fillPaint.color = ColorUtils.setAlphaComponent(0xFFFFF3C4.toInt(), alpha)
                canvas.drawCircle(p.x, p.y, p.size * 0.6f * (1f - t * 0.4f), fillPaint)
            }
            ParticleStyle.SNOW -> {
                fillPaint.color = c
                canvas.drawCircle(p.x, p.y, p.size * 0.55f, fillPaint)
            }
            ParticleStyle.NOTE -> {
                textPaint.textSize = p.size * 1.7f
                textPaint.color = c
                canvas.drawText("♪", p.x, p.y, textPaint)
            }
            ParticleStyle.PETAL -> {
                fillPaint.color = c
                canvas.withSave {
                    translate(p.x, p.y)
                    rotate(p.angle)
                    rect.set(-p.size * 0.6f, -p.size * 0.3f, p.size * 0.6f, p.size * 0.3f)
                    drawOval(rect, fillPaint)
                }
            }
        }
    }

    private fun drawPopup(canvas: Canvas, pop: PopupText) {
        val t = (pop.ageMs.toFloat() / pop.durationMs).coerceIn(0f, 1f)
        val alpha = if (t < 0.72f) 255 else (((1f - t) / 0.28f) * 255).toInt().coerceIn(0, 255)
        val popScale = if (t < 0.16f) 0.7f + (t / 0.16f) * 0.45f else 1.15f - ((t - 0.16f) * 0.15f)
        canvas.withSave {
            translate(pop.x, pop.y)
            scale(popScale, popScale)
            ArcadeArt.drawOutlinedText(
                this,
                pop.text,
                0f,
                0f,
                pop.size,
                ColorUtils.setAlphaComponent(pop.color, alpha),
                outlineColor = ColorUtils.setAlphaComponent(0xFF0A1220.toInt(), alpha),
                outlineWidth = 7f,
            )
        }
    }

    companion object {
        const val MAX_PARTICLES = 140
        const val MAX_POPUPS = 20
        private val CONFETTI_COLORS = intArrayOf(
            0xFFFFD166.toInt(),
            0xFF56CCF2.toInt(),
            0xFFFF6B9D.toInt(),
            0xFF6EE7B7.toInt(),
            0xFFC084FC.toInt(),
            0xFFFF9F43.toInt(),
        )
    }
}

/** Shared cached-paint vector primitives for console-grade HUD pills, icons, and ambient framing. */
object ArcadeArt {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }
    private val outlineTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()
    private val rect = RectF()

    private var cachedGradTop = 0
    private var cachedGradBottom = 0
    private var cachedGradHeight = -1f
    private var cachedGradPaint: Paint? = null

    fun drawGlowDot(canvas: Canvas, x: Float, y: Float, radius: Float, color: Int) {
        fillPaint.color = color
        canvas.drawCircle(x, y, radius, fillPaint)
    }

    fun drawButtBumper(
        canvas: Canvas,
        x: Float,
        y: Float,
        radius: Float,
        playerColor: Int,
        emphasized: Boolean = false,
    ) {
        val pink = 0xFFFF8FAB.toInt()
        fillPaint.color = ColorUtils.setAlphaComponent(pink, if (emphasized) 82 else 56)
        canvas.drawCircle(x, y, radius * 1.32f, fillPaint)
        fillPaint.color = ColorUtils.setAlphaComponent(pink, if (emphasized) 168 else 132)
        canvas.drawCircle(x, y, radius * 0.96f, fillPaint)

        strokePaint.color = Color.WHITE
        strokePaint.strokeWidth = if (emphasized) 5f else 4f
        canvas.drawCircle(x, y, radius * 0.96f, strokePaint)

        strokePaint.color = playerColor
        strokePaint.strokeWidth = 6f
        canvas.drawCircle(x, y, radius * 0.74f, strokePaint)

        fillPaint.color = 0xD8FFFFFF.toInt()
        canvas.drawCircle(x - radius * 0.24f, y - radius * 0.26f, (radius * 0.14f).coerceAtLeast(3f), fillPaint)
        canvas.drawCircle(x + radius * 0.16f, y - radius * 0.30f, (radius * 0.09f).coerceAtLeast(2f), fillPaint)
    }

    fun drawGlassPill(
        canvas: Canvas,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        corner: Float,
        bgColor: Int = 0xD8121E33.toInt(),
        borderColor: Int = 0x997AB8FF.toInt(),
        borderWidth: Float = 3f,
    ) {
        rect.set(left, top + 3f, right, bottom + 5f)
        fillPaint.color = 0x55000000
        canvas.drawRoundRect(rect, corner, corner, fillPaint)

        rect.set(left, top, right, bottom)
        fillPaint.color = bgColor
        canvas.drawRoundRect(rect, corner, corner, fillPaint)

        // Glossy top sheen
        val sheenHeight = ((bottom - top) * 0.38f).coerceAtLeast(6f)
        rect.set(left + 4f, top + 3f, right - 4f, top + sheenHeight)
        fillPaint.color = 0x18FFFFFF
        canvas.drawRoundRect(rect, corner * 0.7f, corner * 0.7f, fillPaint)

        rect.set(left, top, right, bottom)
        strokePaint.color = borderColor
        strokePaint.strokeWidth = borderWidth
        canvas.drawRoundRect(rect, corner, corner, strokePaint)
    }

    fun drawStar(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        outerR: Float,
        innerR: Float,
        fillColor: Int,
        strokeColor: Int? = null,
        strokeWidth: Float = 3f,
        rotationDeg: Float = 0f,
    ) {
        path.rewind()
        val rotRad = Math.toRadians(rotationDeg.toDouble())
        for (i in 0 until 10) {
            val angle = i * PI / 5 - PI / 2 + rotRad
            val r = if (i % 2 == 0) outerR else innerR
            val vx = cx + cos(angle).toFloat() * r
            val vy = cy + sin(angle).toFloat() * r
            if (i == 0) path.moveTo(vx, vy) else path.lineTo(vx, vy)
        }
        path.close()
        fillPaint.color = fillColor
        canvas.drawPath(path, fillPaint)
        if (strokeColor != null) {
            strokePaint.color = strokeColor
            strokePaint.strokeWidth = strokeWidth
            canvas.drawPath(path, strokePaint)
        }
    }

    fun drawHeart(canvas: Canvas, cx: Float, cy: Float, size: Float, fillColor: Int, strokeColor: Int) {
        path.rewind()
        val s = size
        path.moveTo(cx, cy + s * 0.72f)
        path.cubicTo(cx - s * 1.15f, cy + s * 0.08f, cx - s * 0.95f, cy - s * 0.82f, cx, cy - s * 0.25f)
        path.cubicTo(cx + s * 0.95f, cy - s * 0.82f, cx + s * 1.15f, cy + s * 0.08f, cx, cy + s * 0.72f)
        path.close()
        fillPaint.color = fillColor
        canvas.drawPath(path, fillPaint)
        strokePaint.color = strokeColor
        strokePaint.strokeWidth = (size * 0.14f).coerceAtLeast(2f)
        canvas.drawPath(path, strokePaint)
    }

    fun drawShield(canvas: Canvas, cx: Float, cy: Float, size: Float, fillColor: Int, strokeColor: Int) {
        path.rewind()
        path.moveTo(cx, cy - size * 0.8f)
        path.lineTo(cx + size * 0.72f, cy - size * 0.45f)
        path.cubicTo(cx + size * 0.72f, cy + size * 0.25f, cx + size * 0.25f, cy + size * 0.65f, cx, cy + size * 0.85f)
        path.cubicTo(cx - size * 0.25f, cy + size * 0.65f, cx - size * 0.72f, cy + size * 0.25f, cx - size * 0.72f, cy - size * 0.45f)
        path.close()
        fillPaint.color = fillColor
        canvas.drawPath(path, fillPaint)
        strokePaint.color = strokeColor
        strokePaint.strokeWidth = (size * 0.13f).coerceAtLeast(2f)
        canvas.drawPath(path, strokePaint)
    }

    fun drawCrown(canvas: Canvas, cx: Float, cy: Float, size: Float, fillColor: Int) {
        path.rewind()
        path.moveTo(cx - size * 0.75f, cy + size * 0.45f)
        path.lineTo(cx - size * 0.85f, cy - size * 0.45f)
        path.lineTo(cx - size * 0.35f, cy + size * 0.05f)
        path.lineTo(cx, cy - size * 0.6f)
        path.lineTo(cx + size * 0.35f, cy + size * 0.05f)
        path.lineTo(cx + size * 0.85f, cy - size * 0.45f)
        path.lineTo(cx + size * 0.75f, cy + size * 0.45f)
        path.close()
        fillPaint.color = fillColor
        canvas.drawPath(path, fillPaint)
        strokePaint.color = 0xFF7A4B00.toInt()
        strokePaint.strokeWidth = 3f
        canvas.drawPath(path, strokePaint)
    }

    fun drawArcRing(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        thickness: Float,
        progress: Float,
        bgColor: Int,
        fgColor: Int,
        startAngle: Float = -90f,
    ) {
        strokePaint.strokeCap = Paint.Cap.ROUND
        strokePaint.strokeWidth = thickness
        strokePaint.color = bgColor
        canvas.drawCircle(cx, cy, radius, strokePaint)
        if (progress > 0f) {
            rect.set(cx - radius, cy - radius, cx + radius, cy + radius)
            strokePaint.color = fgColor
            canvas.drawArc(rect, startAngle, 360f * progress.coerceIn(0f, 1f), false, strokePaint)
        }
    }

    fun drawOutlinedText(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        size: Float,
        color: Int,
        align: Paint.Align = Paint.Align.CENTER,
        outlineColor: Int = 0xD0091222.toInt(),
        outlineWidth: Float = 6f,
        typeface: Typeface? = null,
    ) {
        val face = DisplayFont.resolve(typeface)
        val rendered = AppLocale.digits(text)
        outlineTextPaint.typeface = face
        textPaint.typeface = face
        outlineTextPaint.textAlign = align
        outlineTextPaint.textSize = size
        outlineTextPaint.color = outlineColor
        outlineTextPaint.strokeWidth = outlineWidth
        canvas.drawText(rendered, x, y, outlineTextPaint)

        textPaint.textAlign = align
        textPaint.textSize = size
        textPaint.color = color
        canvas.drawText(rendered, x, y, textPaint)
    }

    /** [drawOutlinedText] in the shared cartoon display face (see [DisplayFont]), for titles, banners and HUD cards. */
    fun drawDisplayText(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        size: Float,
        color: Int,
        align: Paint.Align = Paint.Align.CENTER,
        outlineColor: Int = 0xD0091222.toInt(),
        outlineWidth: Float = 6f,
    ) = drawOutlinedText(canvas, text, x, y, size, color, align, outlineColor, outlineWidth, DisplayFont.resolve(display = true))

    fun drawGradientBackdrop(canvas: Canvas, topColor: Int, bottomColor: Int, height: Float = GameSpace.HEIGHT) {
        val paint = cachedGradPaint?.takeIf {
            cachedGradTop == topColor && cachedGradBottom == bottomColor && cachedGradHeight == height
        } ?: Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, height, topColor, bottomColor, Shader.TileMode.CLAMP)
        }.also {
            cachedGradTop = topColor
            cachedGradBottom = bottomColor
            cachedGradHeight = height
            cachedGradPaint = it
        }
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, height, paint)
    }

    fun drawAmbientVignette(canvas: Canvas, topBandColor: Int, bottomBandColor: Int, accentGlowColor: Int) {
        fillPaint.color = topBandColor
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, 188f, fillPaint)
        fillPaint.color = bottomBandColor
        canvas.drawRect(0f, GameSpace.HEIGHT - 46f, GameSpace.WIDTH, GameSpace.HEIGHT, fillPaint)
        rect.set(8f, 8f, GameSpace.WIDTH - 8f, GameSpace.HEIGHT - 8f)
        strokePaint.color = ColorUtils.setAlphaComponent(accentGlowColor, 110)
        strokePaint.strokeWidth = 6f
        canvas.drawRoundRect(rect, 26f, 26f, strokePaint)
    }
}

/** Between [low] and [high], or halfway where a part of the screen that is just opening has no room between them. */
internal fun Float.within(low: Float, high: Float) = if (low < high) coerceIn(low, high) else (low + high) / 2f
