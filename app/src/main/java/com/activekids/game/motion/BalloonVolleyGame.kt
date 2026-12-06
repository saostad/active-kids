package com.activekids.game.motion

import android.content.Context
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
import com.activekids.settings.LimbInputMode
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

internal class BalloonVolleyGame(
    settings: AppSettings,
    sound: SoundFx,
    context: Context? = null,
) : TimedMotionGame(settings.copy(maxPlayers = minOf(settings.maxPlayers, 2)), sound) {
    override val kind = GameKind.BALLOON_VOLLEY
    override val scoreSound: SoundFx.Sfx? = null
    override val showWavePill = false
    override val feverPillLabel: String? = null
    override val countdownCaption = "Tap the ball up before it touches the sand."

    private val assets = BalloonVolleyAssets.load(context)
    /** Fruit Punch-style twilight-beach wash over the camera picture, so the skeleton and balloons stand out. */
    private val stage = SeeThroughStage(settings.sceneryOpacityPercent, tint = 0x07101C, topAlpha = 0x30, bottomAlpha = 0x80, edgeAlpha = 0x90)
    private val playerCount = minOf(settings.maxPlayers, 2).coerceAtLeast(1)
    private val logic = BalloonVolleyLogic(playerCount, settings.difficultyFor(GameKind.BALLOON_VOLLEY))

    private var hasStartedPlay = false
    private var hoopScores = 0
    private val lastPoses = arrayOfNulls<MotionPose>(2)
    private val limbTrails = LimbTrails(playerCount, LimbInputMode.HANDS_AND_FEET)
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
    private val balloonShades = mutableMapOf<Int, Shader>()

    private val sandGradient = LinearGradient(
        0f, SAND_TOP_Y, 0f, GameSpace.HEIGHT,
        intArrayOf(0xCCFCD34D.toInt(), 0xE6F59E0B.toInt(), 0xF0D97706.toInt()),
        floatArrayOf(0f, 0.5f, 1f),
        Shader.TileMode.CLAMP,
    )
    private val partyMeterGradient = LinearGradient(
        1498f, 0f, 1868f, 0f,
        intArrayOf(0xFFF472B6.toInt(), 0xFF38BDF8.toInt(), 0xFFFACC15.toInt()),
        null,
        Shader.TileMode.CLAMP,
    )

    override val mistakes get() = logic.collisions
    override val streak get() = logic.streak
    override val feverActive get() = logic.isPartyFeverActive

    internal val activeBalloonsForSim: List<VolleyBalloon> get() = logic.balloons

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
        limbTrails.update(poses)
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
                VolleyEventType.BOUNCED -> {
                    cue(SoundFx.Sfx.BALLOON_BOUNCE)
                    val col = when (ev.hitPart) {
                        VolleyHitPart.HEAD -> 0xFFFDE047.toInt()
                        VolleyHitPart.FOOT -> 0xFF4ADE80.toInt()
                        VolleyHitPart.HAND -> 0xFFBAE6FD.toInt()
                    }
                    fx.burst(ev.x, ev.y, ParticleStyle.BUBBLE_DROP, 14, col, 280f, 12f, 400L)
                    val prefix = when (ev.hitPart) {
                        VolleyHitPart.HEAD -> "HEADER! "
                        VolleyHitPart.FOOT -> "KICK SAVE! "
                        VolleyHitPart.HAND -> ""
                    }
                    fx.popup("$prefix+${ev.points}", ev.x, ev.y - 52f, if (prefix.isNotEmpty()) col else Color.WHITE, 42f, 680L)
                }
                VolleyEventType.COOP_RALLY -> {
                    cue(SoundFx.Sfx.COOP_PING)
                    fx.burst(ev.x, ev.y, ParticleStyle.SPARKLE, 20, 0xFFFACC15.toInt(), 380f, 15f, 480L)
                    fx.popup("RALLY ×${ev.rally}! +${ev.points}", ev.x, ev.y - 60f, 0xFFFACC15.toInt(), 48f, 900L)
                }
                VolleyEventType.HOOP_BONUS -> {
                    hoopScores++
                    cue(SoundFx.Sfx.HOOP_CHIME)
                    fx.confettiShower(GameSpace.WIDTH, 20)
                    fx.popup("SKY HOOP! +${ev.points}", ev.x, ev.y - 56f, 0xFF4ADE80.toInt(), 50f, 950L)
                }
                VolleyEventType.PARTY_FEVER_STARTED -> {
                    cue(SoundFx.Sfx.FEVER)
                    fx.confettiShower(GameSpace.WIDTH, 28)
                }
                VolleyEventType.FLOOR_POP -> {
                    cue(SoundFx.Sfx.POP)
                    fx.shake(14f, 220L)
                    fx.flash(0xFFEF4444.toInt(), 75, 190L)
                    fx.popup("POP!", ev.x, 895f, 0xFFFCA5A5.toInt(), 52f, 900L)
                }
                VolleyEventType.STREAK_MILESTONE -> {
                    cue(SoundFx.Sfx.FEVER)
                    fx.popup("KEEPY STREAK ×${ev.streak}!", CENTER_X, 740f, 0xFFFFD166.toInt(), 46f, 1_000L)
                }
                VolleyEventType.HEART_RECOVERED -> {
                    cue(SoundFx.Sfx.POWERUP)
                    fx.popup("HIGH FLYER!", ev.x, ev.y - 75f, 0xFF4ADE80.toInt(), 44f, 1_200L)
                }
            }
        }
        return anyScored
    }

    override fun drawPlay(canvas: Canvas) {
        drawBeachAtmosphere(canvas)
        drawCourtFeature(canvas)
        drawBalloonsAndFx(canvas)
        drawPlayerVolleyCues(canvas)
        drawFeverBanner(canvas)
        drawBottomPartyMeter(canvas)
    }

    private fun drawBeachAtmosphere(canvas: Canvas) {
        // Sunny feathered sky exclusively across top perimeter; center camera stays crystal clear
        assets.skyBg?.let { bg ->
            bitmapPaint.alpha = 115
            rect.set(0f, 0f, GameSpace.WIDTH, 280f)
            canvas.drawBitmap(bg, null, rect, bitmapPaint)
            bitmapPaint.alpha = 255
        }
        stage.shade(canvas)

        // Decorative beach palm & sun neatly tucked at outer left/right edges outside playfield
        assets.palm?.let { palm ->
            bitmapPaint.alpha = 195
            spriteRect.set(-18f, 800f, 134f, 1002f)
            canvas.drawBitmap(palm, null, spriteRect, bitmapPaint)
            canvas.withSave {
                translate(GameSpace.WIDTH, 0f)
                scale(-1f, 1f)
                spriteRect.set(-18f, 775f, 128f, 965f)
                drawBitmap(palm, null, spriteRect, bitmapPaint)
            }
            bitmapPaint.alpha = 255
        }

        // Golden sand court floor along bottom edge
        paint.shader = sandGradient
        canvas.drawRect(0f, SAND_TOP_Y, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        paint.shader = null

        val danger = logic.balloons.any { it.y > 750f && it.vy > 0f }
        val lineCol = if (danger) {
            val pulse = 0.5f + 0.5f * abs(sin(playTimeMs * 0.018f))
            ColorUtils.blendARGB(0xFFFB7185.toInt(), 0xFFFDE047.toInt(), pulse)
        } else {
            0xDDFFFFFF.toInt()
        }
        strokePaint.color = lineCol
        strokePaint.strokeWidth = 6f
        canvas.drawLine(0f, FLOOR_LINE_Y, GameSpace.WIDTH, FLOOR_LINE_Y, strokePaint)

        if (logic.isPartyFeverActive) {
            val pulse = 125 + (sin(playTimeMs * 0.014f) * 65f).toInt()
            strokePaint.color = Color.argb(pulse.coerceIn(70, 210), 250, 204, 21)
            strokePaint.strokeWidth = 9f
            rect.set(16f, 12f, GameSpace.WIDTH - 16f, GameSpace.HEIGHT - 12f)
            canvas.drawRoundRect(rect, 22f, 22f, strokePaint)
        }
    }

    private fun drawCourtFeature(canvas: Canvas) {
        if (playerCount == 1) {
            val hx = logic.hoopX
            val hy = logic.hoopY
            val r = logic.hoopRadius
            val flash = (logic.hoopFlashMs / 460f).coerceIn(0f, 1f)

            // Soft golden portal glow
            paint.color = ColorUtils.setAlphaComponent(0xFFFACC15.toInt(), (26 + flash * 85f).toInt())
            canvas.drawCircle(hx, hy, r, paint)

            // Outer shimmer & hoop ring
            strokePaint.color = ColorUtils.setAlphaComponent(0xFFFDE047.toInt(), (95 + flash * 140f).toInt())
            strokePaint.strokeWidth = 16f
            canvas.drawCircle(hx, hy, r, strokePaint)

            strokePaint.color = 0xFFFACC15.toInt()
            strokePaint.strokeWidth = 6f
            canvas.drawCircle(hx, hy, r, strokePaint)

            // Rotating sparkles around hoop perimeter
            assets.fxSpark?.let { spark ->
                for (i in 0 until 2) {
                    val ang = playTimeMs * 0.0024f + i * PI.toFloat()
                    val sx = hx + cos(ang) * r
                    val sy = hy + sin(ang) * r
                    tintedBitmapPaint.colorFilter = tintFilter(0xFFFEF08A.toInt())
                    tintedBitmapPaint.alpha = 220
                    spriteRect.set(sx - 24f, sy - 24f, sx + 24f, sy + 24f)
                    canvas.drawBitmap(spark, null, spriteRect, tintedBitmapPaint)
                    tintedBitmapPaint.colorFilter = null
                    tintedBitmapPaint.alpha = 255
                }
            }

            // The label explains the hoop until the player has scored it a few times.
            if (hints.show("volley-hoop", hoopScores)) {
                drawDisplayText(canvas, "+3 HOOP", hx, hy + r + 26f, 24f, 0xFFFEF08A.toInt(), outlineWidth = 4f)
            }
        } else {
            // Crisp Beach Volleyball Net across center court
            val netTop = 656f
            val netBot = 996f
            val postW = 14f
            val flash = (logic.netRallyFlashMs / 380f).coerceIn(0f, 1f)

            // Translucent net mesh panel
            paint.color = 0x26FFFFFF
            rect.set(CENTER_X - 18f, netTop + 14f, CENTER_X + 18f, netBot)
            canvas.drawRect(rect, paint)

            // Mesh lattice strands
            strokePaint.color = 0xBBFFFFFF.toInt()
            strokePaint.strokeWidth = 2.5f
            var y = netTop + 26f
            while (y < netBot) {
                canvas.drawLine(CENTER_X - 16f, y, CENTER_X + 16f, y, strokePaint)
                y += 28f
            }
            canvas.drawLine(CENTER_X - 8f, netTop + 16f, CENTER_X - 8f, netBot, strokePaint)
            canvas.drawLine(CENTER_X + 8f, netTop + 16f, CENTER_X + 8f, netBot, strokePaint)

            // Steel net post + anchor base
            paint.color = 0xFFCBD5E1.toInt()
            rect.set(CENTER_X - postW * 0.5f, netTop, CENTER_X + postW * 0.5f, FLOOR_LINE_Y)
            canvas.drawRoundRect(rect, 7f, 7f, paint)

            // Top net tape (glows golden on Co-op Rally!)
            val tapeCol = ColorUtils.blendARGB(Color.WHITE, 0xFFFACC15.toInt(), flash)
            paint.color = tapeCol
            rect.set(CENTER_X - 24f, netTop - 6f, CENTER_X + 24f, netTop + 18f)
            canvas.drawRoundRect(rect, 8f, 8f, paint)
            strokePaint.color = 0xFF0F172A.toInt()
            strokePaint.strokeWidth = 2.5f
            canvas.drawRoundRect(rect, 8f, 8f, strokePaint)
        }
    }

    private fun drawBalloonsAndFx(canvas: Canvas) {
        // Bounce ripple shockwaves
        for (rp in logic.ripples) {
            val prog = 1f - (rp.lifeMs.toFloat() / rp.maxLifeMs.coerceAtLeast(1L))
            val r = 28f + 95f * prog
            val alpha = ((1f - prog) * 220f).toInt().coerceIn(0, 225)
            strokePaint.color = ColorUtils.setAlphaComponent(rp.color, alpha)
            strokePaint.strokeWidth = (8f * (1f - prog)).coerceAtLeast(2f)
            canvas.drawCircle(rp.x, rp.y, r, strokePaint)
        }

        for (b in logic.balloons) {
            // Dynamic floor contact shadow + low-drop red alert pulse
            val prox = (b.y / FLOOR_LINE_Y).coerceIn(0.15f, 1f)
            val shadowW = b.radius * (0.42f + 0.65f * prox)
            paint.color = ColorUtils.setAlphaComponent(0xFF451A03.toInt(), (prox * 95f).toInt())
            rect.set(b.x - shadowW, FLOOR_LINE_Y - 12f, b.x + shadowW, FLOOR_LINE_Y + 10f)
            canvas.drawOval(rect, paint)
            if (b.y > 750f && b.vy > 0f) {
                strokePaint.color = 0xEEFB7185.toInt()
                strokePaint.strokeWidth = 4.5f
                canvas.drawOval(rect, strokePaint)
            }

            // Elastic bounce squash-and-stretch factor
            val squashT = (b.squashMs / 200f).coerceIn(0f, 1f)
            val stretch = sin(squashT * PI.toFloat()) * 0.22f
            val sx = 1f + stretch
            val sy = 1f - stretch * 0.85f

            when (b.kind) {
                VolleyBallKind.RAINBOW_PARTY -> {
                    assets.fxSpark?.let { spark ->
                        canvas.withSave {
                            translate(b.x, b.y)
                            rotate((playTimeMs * 0.06f) % 360f)
                            tintedBitmapPaint.colorFilter = tintFilter(0xFFFACC15.toInt())
                            tintedBitmapPaint.alpha = 185
                            spriteRect.set(-b.radius * 1.45f, -b.radius * 1.45f, b.radius * 1.45f, b.radius * 1.45f)
                            drawBitmap(spark, null, spriteRect, tintedBitmapPaint)
                            tintedBitmapPaint.colorFilter = null
                            tintedBitmapPaint.alpha = 255
                        }
                    }
                    val orb = assets.confettiBall
                    if (orb != null) {
                        canvas.withSave {
                            translate(b.x, b.y)
                            scale(sx, sy)
                            rotate(b.spinDeg)
                            val r = b.radius * 1.12f
                            spriteRect.set(-r, -r, r, r)
                            drawBitmap(orb, null, spriteRect, bitmapPaint)
                        }
                    } else {
                        drawGlossyBalloon(canvas, b, sx, sy)
                    }
                }
                VolleyBallKind.BEACH_VOLLEY -> {
                    val vb = assets.volleyball
                    if (vb != null) {
                        canvas.withSave {
                            translate(b.x, b.y)
                            scale(sx, sy)
                            rotate(b.spinDeg)
                            val r = b.radius * 1.08f
                            spriteRect.set(-r, -r, r, r)
                            drawBitmap(vb, null, spriteRect, bitmapPaint)
                        }
                    } else {
                        drawGlossyBalloon(canvas, b, sx, sy)
                    }
                }
                VolleyBallKind.BALLOON -> drawGlossyBalloon(canvas, b, sx, sy)
            }
        }
    }

    private fun drawGlossyBalloon(canvas: Canvas, b: VolleyBalloon, scaleX: Float, scaleY: Float) {
        val r = b.radius
        // Flowing wavy ribbon string attached below knot
        path.reset()
        path.moveTo(b.x, b.y + r * scaleY + 4f)
        val sway1 = sin(b.ribbonPhase.toDouble()).toFloat() * 14f - b.vx * 0.04f
        val sway2 = cos((b.ribbonPhase * 1.3f).toDouble()).toFloat() * 18f - b.vx * 0.07f
        path.cubicTo(
            b.x + sway1, b.y + r * scaleY + 24f,
            b.x - sway1 * 0.6f, b.y + r * scaleY + 46f,
            b.x + sway2, b.y + r * scaleY + 64f,
        )
        strokePaint.color = 0xEEFFFFFF.toInt()
        strokePaint.strokeWidth = 3.5f
        canvas.drawPath(path, strokePaint)

        canvas.withSave {
            translate(b.x, b.y)
            scale(scaleX, scaleY)

            // Tied balloon knot triangle at bottom pole
            path.reset()
            path.moveTo(-9f, r * 1.02f)
            path.lineTo(9f, r * 1.02f)
            path.lineTo(0f, r * 0.86f)
            path.close()
            paint.color = ColorUtils.blendARGB(b.color, Color.BLACK, 0.25f)
            drawPath(path, paint)

            // 3D radial-shaded oval balloon body (slightly taller than wide)
            paint.shader = balloonShades.getOrPut(b.color) {
                RadialGradient(
                    -r * 0.34f, -r * 0.36f, r * 1.35f,
                    intArrayOf(
                        ColorUtils.blendARGB(b.color, Color.WHITE, 0.55f),
                        b.color,
                        ColorUtils.blendARGB(b.color, Color.BLACK, 0.28f),
                    ),
                    floatArrayOf(0f, 0.52f, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
            rect.set(-r * 0.94f, -r * 1.05f, r * 0.94f, r * 0.95f)
            drawOval(rect, paint)
            paint.shader = null

            // Crisp translucent edge rim & glossy curved specular reflection
            strokePaint.color = 0x55FFFFFF
            strokePaint.strokeWidth = 3f
            drawOval(rect, strokePaint)

            paint.color = 0x88FFFFFF.toInt()
            withSave {
                translate(-r * 0.34f, -r * 0.42f)
                rotate(-28f)
                rect.set(-r * 0.14f, -r * 0.26f, r * 0.14f, r * 0.26f)
                drawOval(rect, paint)
            }
        }
    }

    private fun drawPlayerVolleyCues(canvas: Canvas) {
        limbTrails.draw(canvas)
        for (slot in 0 until playerCount) {
            val pose = lastPoses[slot] ?: continue
            val pColor = Palette.player(slot)

            // Hand & Foot volley halos
            for (pt in pose.limbPoints(includeFeet = true)) {
                paint.color = ColorUtils.setAlphaComponent(pColor, 54)
                canvas.drawCircle(pt.x, pt.y, 26f, paint)
                strokePaint.color = ColorUtils.setAlphaComponent(pColor, 200)
                strokePaint.strokeWidth = 3.5f
                canvas.drawCircle(pt.x, pt.y, 26f, strokePaint)
            }

            // Head header ring cue
            val hx = pose.shoulderCenter.x
            val hy = pose.shoulderCenter.y - pose.torsoHeight * 0.25f
            strokePaint.color = ColorUtils.setAlphaComponent(0xFFFACC15.toInt(), 150)
            strokePaint.strokeWidth = 3.5f
            canvas.drawCircle(hx, hy, 34f, strokePaint)
        }
    }

    private fun drawFeverBanner(canvas: Canvas) {
        if (!logic.isPartyFeverActive) return
        val pulse = 0.5f + 0.5f * abs(sin(playTimeMs * 0.012f))
        val border = ColorUtils.blendARGB(0xFFF472B6.toInt(), 0xFFFACC15.toInt(), pulse)
        val left = CENTER_X - 315f
        val top = 182f
        val right = CENTER_X + 315f
        val bot = 244f
        ArcadeArt.drawGlassPill(canvas, left, top, right, bot, 22f, 0xE62E1038.toInt(), border, 3.5f)
        assets.partyPopper?.let { bm ->
            spriteRect.set(left + 16f, top + 8f, left + 62f, top + 54f)
            canvas.drawBitmap(bm, null, spriteRect, bitmapPaint)
            spriteRect.set(right - 62f, top + 8f, right - 16f, top + 54f)
            canvas.drawBitmap(bm, null, spriteRect, bitmapPaint)
        }
        drawDisplayText(canvas, "PARTY FEVER!  •  FLOATY BONUS!", CENTER_X, top + 41f, 26f, 0xFFFEF08A.toInt(), outlineWidth = 4.5f)
    }

    private fun drawBottomPartyMeter(canvas: Canvas) {
        val fever = logic.isPartyFeverActive
        val borderCol = if (fever) 0xFFFACC15.toInt() else 0xFFF472B6.toInt()
        ArcadeArt.drawGlassPill(canvas, 1388f, 944f, 1892f, 1052f, 26f, 0xE2160D24.toInt(), borderCol, 3f)

        val bob = if (logic.partyCharge > 0) sin(playTimeMs * 0.014f) * 3.5f else 0f
        val popper = assets.partyPopper
        if (popper != null) {
            spriteRect.set(1406f, 956f + bob, 1488f, 1038f + bob)
            canvas.drawBitmap(popper, null, spriteRect, bitmapPaint)
        } else {
            paint.color = borderCol
            canvas.drawCircle(1447f, 998f + bob, 26f, paint)
        }

        val label = if (fever) "PARTY FEVER!" else "PARTY METER"
        drawDisplayText(
            canvas,
            label,
            1498f,
            986f,
            26f,
            if (fever) 0xFFFACC15.toInt() else Color.WHITE,
            Paint.Align.LEFT,
            outlineWidth = 4f,
        )
        ArcadeArt.drawOutlinedText(
            canvas,
            "${logic.volleysCount} HITS · ${logic.partyCharge}%",
            1868f,
            986f,
            21f,
            0xFFF9A8D4.toInt(),
            Paint.Align.RIGHT,
            outlineWidth = 3.5f,
        )

        rect.set(1498f, 1004f, 1868f, 1034f)
        paint.color = 0xAA0C0714.toInt()
        canvas.drawRoundRect(rect, 15f, 15f, paint)
        val frac = (logic.partyCharge / 100f).coerceIn(0f, 1f)
        if (frac > 0.01f) {
            val fillRight = 1498f + (1868f - 1498f) * frac
            rect.set(1498f, 1004f, fillRight, 1034f)
            paint.shader = partyMeterGradient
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
        const val SAND_TOP_Y = 992f
        const val FLOOR_LINE_Y = 1030f
        const val TRACKING_GRACE_MS = 1_500L
    }
}
