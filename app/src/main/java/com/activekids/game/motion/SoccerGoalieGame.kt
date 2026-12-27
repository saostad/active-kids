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
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

internal class SoccerGoalieGame(
    settings: AppSettings,
    sound: SoundFx,
    context: Context? = null,
) : TimedMotionGame(settings.copy(maxPlayers = minOf(settings.maxPlayers, 2)), sound) {
    override val kind = GameKind.SOCCER_GOALIE
    override val scoreSound: SoundFx.Sfx? = null
    override val showWavePill = false
    override val countdownCaption
        get() = tr(
            "Watch the kick. Meet the ball with a hand or foot.",
            "به ضربه دقت کن! توپ را با دست یا پا مهار کن.",
        )

    private val playerCount = minOf(settings.maxPlayers, 2).coerceAtLeast(1)
    private val logic = SoccerGoalieLogic(playerCount, settings.difficultyFor(GameKind.SOCCER_GOALIE), settings.heartRecoveryMs)
    private val assets = SoccerGoalieAssets.load(context)
    /** Fruit Punch-style see-through stadium under a night wash, so the skeleton reads over the crowd. */
    private val stage = SeeThroughStage(settings.sceneryOpacityPercent, tint = 0x050B16, topAlpha = 0x30, bottomAlpha = 0x70, edgeAlpha = 0x90)
    private val displayTypeface = assets.displayTypeface ?: Typeface.DEFAULT_BOLD

    private var hasStartedPlay = false
    private var playedKickoffWhistle = false
    private val lastPoses = arrayOfNulls<MotionPose>(2)
    private var missingMs = 0L
    private var popupLane = 0
    private val handSpeeds = Array(2) { FloatArray(2) }
    private val handAngles = Array(2) { FloatArray(2) }
    private val prevHands = Array(2) { arrayOfNulls<Point>(2) }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val tintedPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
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

    private val stadiumWash = LinearGradient(
        0f, 0f, 0f, GameSpace.HEIGHT,
        intArrayOf(0x66060D1D, 0x380A192F, 0x26064E3B),
        floatArrayOf(0f, 0.45f, 1f),
        Shader.TileMode.CLAMP,
    )
    private val floodGlowLeft = RadialGradient(
        175f, 95f, 360f,
        intArrayOf(0x3CDCEEFF, 0x1680B8FF, 0x0080B8FF),
        floatArrayOf(0f, 0.45f, 1f),
        Shader.TileMode.CLAMP,
    )
    private val floodGlowRight = RadialGradient(
        GameSpace.WIDTH - 175f, 95f, 360f,
        intArrayOf(0x3CDCEEFF, 0x1680B8FF, 0x0080B8FF),
        floatArrayOf(0f, 0.45f, 1f),
        Shader.TileMode.CLAMP,
    )
    private val keeperMeterGradient = LinearGradient(
        1480f, 0f, 1868f, 0f,
        intArrayOf(0xFF10B981.toInt(), 0xFF34D399.toInt(), 0xFFFACC15.toInt()),
        null,
        Shader.TileMode.CLAMP,
    )

    override val mistakes get() = logic.collisions
    override val streak get() = logic.streak
    override val feverActive get() = logic.isGoldenGloveActive || logic.streak >= 4
    override val feverPillLabel: String? get() = null

    internal val nextShotForSim: SoccerShot? get() = logic.nextIncomingShot()
    internal val activeShotsForSim: List<SoccerShot> get() = logic.shots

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
        if (!playedKickoffWhistle) {
            playedKickoffWhistle = true
            cue(SoundFx.Sfx.WHISTLE)
        }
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
                val prev = prevHands[slot][h]
                if (pt != null && prev != null) {
                    val dx = pt.x - prev.x
                    val dy = pt.y - prev.y
                    val spd = hypot(dx, dy) / dtSec
                    handSpeeds[slot][h] += (spd - handSpeeds[slot][h]) * (1f - 0.55f.pow(dtMs / 16f))
                    if (hypot(dx, dy) > 4f) {
                        handAngles[slot][h] = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
                    }
                } else {
                    handSpeeds[slot][h] *= 0.65f.pow(dtMs / 16f)
                }
                prevHands[slot][h] = pt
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

        emitLogicEvents()
        return anyScored
    }

    private fun emitLogicEvents() {
        for (ev in logic.events) {
            when (ev.type) {
                SoccerEventType.SHOT_KICKED -> {
                    cue(SoundFx.Sfx.KICK)
                    fx.burst(ev.x, ev.y, ParticleStyle.SPARKLE, 8, 0xFF86EFAC.toInt(), 210f, 9f, 340L)
                }
                SoccerEventType.GOLDEN_SAVE -> {
                    cue(SoundFx.Sfx.PERFECT)
                    fx.confettiShower(GameSpace.WIDTH, 20)
                    fx.burst(ev.x, ev.y, ParticleStyle.SPARKLE, 18, 0xFFFACC15.toInt(), 380f, 14f, 480L)
                    fx.popup(
                        tr("SUPER SAVE! +${ev.points}", "مهار عالی! +${AppLocale.num(ev.points)}"),
                        ev.x,
                        nextPopupY(ev.y - 46f),
                        0xFFFACC15.toInt(),
                        46f,
                        760L,
                    )
                }
                SoccerEventType.SAVED -> {
                    val isKick = ev.saveStyle == SaveStyle.KICK_SAVE
                    cue(if (isKick) SoundFx.Sfx.KICK else SoundFx.Sfx.GLOVE_SAVE)
                    val burstCol = if (ev.saveStyle == SaveStyle.PUNCH_CLEAR) 0xFF38BDF8.toInt() else 0xFF4ADE80.toInt()
                    fx.burst(ev.x, ev.y, ParticleStyle.SPARKLE, 12, burstCol, 310f, 12f, 420L)
                    val headline = when (ev.saveStyle) {
                        SaveStyle.PUNCH_CLEAR -> tr("PUNCH CLEAR! +${ev.points}", "مشت محکم! +${AppLocale.num(ev.points)}")
                        SaveStyle.KICK_SAVE -> tr("KICK SAVE! +${ev.points}", "مهار با پا! +${AppLocale.num(ev.points)}")
                        SaveStyle.DIVE_SAVE -> tr("TOP SAVE! +${ev.points}", "شیرجه عالی! +${AppLocale.num(ev.points)}")
                        else -> "+${AppLocale.num(ev.points)}"
                    }
                    val popSize = if (ev.saveStyle == SaveStyle.CLEAN_CATCH) 38f else 44f
                    fx.popup(headline, ev.x, nextPopupY(ev.y - 44f), burstCol, popSize, 620L)
                }
                SoccerEventType.GOAL_CONCEDED -> {
                    cue(SoundFx.Sfx.HIT)
                    fx.shake(20f, 320L)
                    fx.flash(0xFFEF4444.toInt(), 90, 220L)
                    fx.popup(tr("GOAL!", "گل!"), ev.x, nextPopupY(ev.y - 38f), 0xFFFCA5A5.toInt(), 52f, 820L)
                }
                SoccerEventType.GOLDEN_GLOVE_ACTIVATED -> {
                    cue(SoundFx.Sfx.FEVER)
                    cue(SoundFx.Sfx.WHISTLE)
                    fx.flash(0xFFFACC15.toInt(), 82, 260L)
                    fx.confettiShower(GameSpace.WIDTH, 28)
                    fx.popup(tr("GOLDEN GLOVE!", "دستکش طلایی!"), CENTER_X, 340f, 0xFFFACC15.toInt(), 58f, 950L)
                }
                SoccerEventType.STREAK_MILESTONE -> {
                    cue(SoundFx.Sfx.WHISTLE)
                    fx.confettiShower(GameSpace.WIDTH, 22)
                    fx.popup(
                        tr("UNBEATABLE ×${ev.streak}!", "شکست‌ناپذیر ×${AppLocale.num(ev.streak)}!"),
                        CENTER_X,
                        270f,
                        0xFFFFD166.toInt(),
                        46f,
                        900L,
                    )
                }
                SoccerEventType.HEART_RECOVERED -> {
                    cue(SoundFx.Sfx.POWERUP)
                    fx.popup(tr("CLEAN SHEET!", "دروازه بسته!"), 1560f, 195f, 0xFF4ADE80.toInt(), 42f, 1_000L)
                }
            }
        }
    }

    private fun nextPopupY(preferredY: Float): Float {
        val y = (preferredY - popupLane * 52f).coerceIn(295f, 770f)
        popupLane = (popupLane + 1) % 3
        return y
    }

    override fun drawPlay(canvas: Canvas) {
        drawStadiumBackdrop(canvas)
        drawPerspectivePitch(canvas)
        drawGoalFrameAndNet(canvas)
        drawAnimatedStriker(canvas)
        drawDeflectedBalls(canvas)
        drawIncomingShots(canvas)
        drawSaveBursts(canvas)
        drawGoalkeeperGloves(canvas)
        drawActiveModeBanner(canvas)
        drawBottomKeeperMeter(canvas)
    }

    private fun drawStadiumBackdrop(canvas: Canvas) {
        val bg = assets.stadiumBg
        if (bg != null) {
            bitmapPaint.alpha = stage.sceneryAlpha
            rect.set(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT)
            canvas.drawBitmap(bg, null, rect, bitmapPaint)
            bitmapPaint.alpha = 255
        }
        paint.color = Color.WHITE
        paint.shader = stadiumWash
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        paint.shader = null
        stage.shade(canvas)

        // Subtle floodlight pools & lens flares outside the HUD
        paint.shader = floodGlowLeft
        canvas.drawCircle(175f, 95f, 340f, paint)
        paint.shader = floodGlowRight
        canvas.drawCircle(GameSpace.WIDTH - 175f, 95f, 340f, paint)
        paint.shader = null

        assets.fxFlare?.let { flare ->
            bitmapPaint.alpha = 145
            rect.set(85f, 80f, 205f, 200f)
            canvas.drawBitmap(flare, null, rect, bitmapPaint)
            rect.set(GameSpace.WIDTH - 205f, 80f, GameSpace.WIDTH - 85f, 200f)
            canvas.drawBitmap(flare, null, rect, bitmapPaint)
            bitmapPaint.alpha = 255
        }
    }

    private fun drawPerspectivePitch(canvas: Canvas) {
        // Translucent mowed turf stripes keeping live camera feet visible
        val stripeTops = floatArrayOf(HORIZON_Y, 635f, 725f, 830f, 955f, 1080f)
        for (i in 0 until stripeTops.size - 1) {
            paint.color = if (i % 2 == 0) 0x3A065F46 else 0x26047857
            canvas.drawRect(0f, stripeTops[i], GameSpace.WIDTH, stripeTops[i + 1], paint)
        }

        // Crisp white perspective 18-yard penalty box & 6-yard goal box
        strokePaint.color = 0x82FFFFFF.toInt()
        strokePaint.strokeWidth = 3.5f
        path.rewind()
        path.moveTo(490f, HORIZON_Y)
        path.lineTo(1430f, HORIZON_Y)
        path.lineTo(1710f, GOAL_BOT)
        path.lineTo(210f, GOAL_BOT)
        path.close()
        canvas.drawPath(path, strokePaint)

        // Goal line & penalty arc curve + glowing penalty spot
        canvas.drawLine(GOAL_LEFT, GOAL_BOT, GOAL_RIGHT, GOAL_BOT, strokePaint)
        rect.set(780f, 526f, 1140f, 654f)
        canvas.drawArc(rect, 20f, 140f, false, strokePaint)

        paint.color = 0xCCFFFFFF.toInt()
        rect.set(944f, 584f, 976f, 598f)
        canvas.drawOval(rect, paint)
    }

    private fun drawGoalFrameAndNet(canvas: Canvas) {
        val redNet = logic.netFlashMs > 0L
        val golden = logic.isGoldenGloveActive
        val meshColor = when {
            redNet -> 0x77FCA5A5
            golden -> 0x38FEF08A
            else -> 0x2EFFFFFF
        }
        strokePaint.color = meshColor
        strokePaint.strokeWidth = 2.2f

        val ripple = logic.netRipples.maxByOrNull { it.lifeMs }
        val ripStrength = ripple?.let {
            sin((1f - it.lifeMs.toFloat() / it.maxLifeMs) * PI).toFloat() * 28f
        } ?: 0f

        // Vertical net threads with sag & impact bulge
        for (x in 210..1710 step 100) {
            val xf = x.toFloat()
            val bulge = if (ripple != null) {
                val d = abs(xf - ripple.x)
                (1f - (d / 280f).coerceIn(0f, 1f)) * ripStrength * if (xf >= ripple.x) 1f else -1f
            } else {
                0f
            }
            path.rewind()
            path.moveTo(xf, GOAL_TOP + 12f)
            path.quadTo(xf + bulge, (GOAL_TOP + GOAL_BOT) * 0.5f, xf * 0.94f + CENTER_X * 0.06f, GOAL_BOT - 12f)
            canvas.drawPath(path, strokePaint)
        }

        // Horizontal net threads
        for (y in 240..900 step 94) {
            val yf = y.toFloat()
            val bulge = if (ripple != null) {
                val d = abs(yf - ripple.y)
                (1f - (d / 260f).coerceIn(0f, 1f)) * ripStrength
            } else {
                0f
            }
            path.rewind()
            path.moveTo(GOAL_LEFT + 14f, yf)
            path.quadTo(CENTER_X, yf + bulge * 0.65f + 12f, GOAL_RIGHT - 14f, yf)
            canvas.drawPath(path, strokePaint)
        }

        // Side depth net perspective frames
        strokePaint.color = if (redNet) 0xAAEF4444.toInt() else 0x66CBD5E1
        strokePaint.strokeWidth = 4f
        canvas.drawLine(GOAL_LEFT, GOAL_TOP, GOAL_LEFT + 54f, GOAL_TOP + 26f, strokePaint)
        canvas.drawLine(GOAL_LEFT, GOAL_BOT, GOAL_LEFT + 54f, GOAL_BOT - 18f, strokePaint)
        canvas.drawLine(GOAL_LEFT + 54f, GOAL_TOP + 26f, GOAL_LEFT + 54f, GOAL_BOT - 18f, strokePaint)
        canvas.drawLine(GOAL_RIGHT, GOAL_TOP, GOAL_RIGHT - 54f, GOAL_TOP + 26f, strokePaint)
        canvas.drawLine(GOAL_RIGHT, GOAL_BOT, GOAL_RIGHT - 54f, GOAL_BOT - 18f, strokePaint)
        canvas.drawLine(GOAL_RIGHT - 54f, GOAL_TOP + 26f, GOAL_RIGHT - 54f, GOAL_BOT - 18f, strokePaint)

        // Metallic 3D-shaded crossbar & posts
        val outerCol = when {
            redNet -> 0xFFEF4444.toInt()
            golden -> 0xFFFACC15.toInt()
            else -> 0xFFE2E8F0.toInt()
        }
        strokePaint.color = outerCol
        strokePaint.strokeWidth = 14f
        canvas.drawLine(GOAL_LEFT, GOAL_BOT, GOAL_LEFT, GOAL_TOP, strokePaint)
        canvas.drawLine(GOAL_LEFT, GOAL_TOP, GOAL_RIGHT, GOAL_TOP, strokePaint)
        canvas.drawLine(GOAL_RIGHT, GOAL_TOP, GOAL_RIGHT, GOAL_BOT, strokePaint)

        strokePaint.color = if (redNet) 0xFFFCA5A5.toInt() else Color.WHITE
        strokePaint.strokeWidth = 5f
        canvas.drawLine(GOAL_LEFT + 2f, GOAL_BOT, GOAL_LEFT + 2f, GOAL_TOP + 2f, strokePaint)
        canvas.drawLine(GOAL_LEFT, GOAL_TOP - 2f, GOAL_RIGHT, GOAL_TOP - 2f, strokePaint)
        canvas.drawLine(GOAL_RIGHT - 2f, GOAL_TOP + 2f, GOAL_RIGHT - 2f, GOAL_BOT, strokePaint)
    }

    private fun drawAnimatedStriker(canvas: Canvas) {
        val shot = logic.activeStrikerShot() ?: return
        val phase = if (!shot.inFlight) shot.windupFraction else 1f + (shot.progress / 0.25f)
        val approachOffset = if (!shot.inFlight) (1f - shot.windupFraction) * 34f else 0f
        val baseX = shot.startX - 28f - approachOffset
        val baseY = shot.startY - approachOffset * 0.45f

        // Turf shadow under striker
        paint.color = 0x62000000
        rect.set(baseX - 38f, baseY - 6f, baseX + 42f, baseY + 14f)
        canvas.drawOval(rect, paint)

        val kickSwingDeg = when {
            phase < 0.7f -> -38f * (phase / 0.7f)
            phase <= 1.0f -> -38f + 76f * ((phase - 0.7f) / 0.3f)
            else -> 38f * (1f - ((phase - 1f) * 0.5f).coerceIn(0f, 1f))
        }
        val jerseyCol = if (shot.isGolden) 0xFFF59E0B.toInt() else 0xFFE11D48.toInt()
        val trimCol = if (shot.isGolden) 0xFFFEF08A.toInt() else Color.WHITE

        canvas.withSave {
            translate(baseX, baseY)
            // Planted support leg + white sock + cleat
            strokePaint.color = 0xFFF1F5F9.toInt()
            strokePaint.strokeWidth = 11f
            drawLine(-10f, -52f, -16f, -4f, strokePaint)
            paint.color = 0xFF0F172A.toInt()
            rect.set(-28f, -6f, -6f, 6f)
            drawRoundRect(rect, 4f, 4f, paint)

            // Swinging kicking leg + sock + bright cleat
            withSave {
                translate(6f, -52f)
                rotate(kickSwingDeg)
                strokePaint.color = trimCol
                strokePaint.strokeWidth = 11f
                drawLine(0f, 0f, 10f, 48f, strokePaint)
                paint.color = if (shot.isGolden) 0xFFFACC15.toInt() else 0xFF38BDF8.toInt()
                rect.set(0f, 44f, 24f, 56f)
                drawRoundRect(rect, 5f, 5f, paint)
            }

            // Athletic shorts
            paint.color = 0xFF0F172A.toInt()
            rect.set(-18f, -64f, 18f, -44f)
            drawRoundRect(rect, 7f, 7f, paint)

            // Jersey torso + diagonal trim stripe
            paint.color = jerseyCol
            rect.set(-20f, -114f, 20f, -60f)
            drawRoundRect(rect, 10f, 10f, paint)
            paint.color = trimCol
            rect.set(-4f, -104f, 6f, -72f)
            drawRoundRect(rect, 3f, 3f, paint)

            // Balance arms
            strokePaint.color = jerseyCol
            strokePaint.strokeWidth = 10f
            drawLine(-18f, -106f, -38f, -74f, strokePaint)
            drawLine(18f, -106f, 38f, -84f, strokePaint)

            // Head & hair silhouette
            paint.color = 0xFFFDBA74.toInt()
            drawCircle(0f, -131f, 15f, paint)
            paint.color = 0xFF1E293B.toInt()
            rect.set(-15f, -148f, 15f, -133f)
            drawRoundRect(rect, 8f, 8f, paint)
        }
    }

    private fun drawIncomingShots(canvas: Canvas) {
        for (s in logic.shots.sortedBy { it.progress }) {
            val pt = s.currentPoint()
            if (!s.inFlight) {
                // Ball poised on penalty spot with pulsing windup ring
                val ringScale = 1.45f - s.windupFraction * 0.45f
                strokePaint.color = if (s.isGolden) 0xCCFACC15.toInt() else 0xAA38BDF8.toInt()
                strokePaint.strokeWidth = 4f
                canvas.drawCircle(pt.x, pt.y, 26f * ringScale, strokePaint)
                drawSoccerBall(canvas, pt.x, pt.y, 23f, s.spinDeg, s.isGolden, alpha = 255)
                continue
            }

            val p = s.progress.coerceIn(0f, 1f)
            val radius = 17f + 56f * p.pow(1.65f)
            val windowActive = p >= 0.72f

            // Subtle dotted trajectory guide between ball and target so kids read curve & loft
            paint.color = ColorUtils.setAlphaComponent(
                when (s.kind) {
                    SoccerShotKind.GOLDEN_POWER -> 0xFFFACC15.toInt()
                    SoccerShotKind.CURVEBALL -> 0xFF22D3EE.toInt()
                    SoccerShotKind.LOB_CHIP -> 0xFF34D399.toInt()
                    SoccerShotKind.STANDARD -> Color.WHITE
                },
                (95 + p * 85).toInt().coerceIn(80, 185),
            )
            for (step in 1..4) {
                val futureP = (p + (1f - p) * (step / 5f)).coerceAtMost(1f)
                val dotPt = s.pointAtProgress(futureP)
                canvas.drawCircle(dotPt.x, dotPt.y, 4.5f + step * 1.1f, paint)
            }

            // Target reticle on the goal plane
            val reticleR = (28f + 68f * (1f - p)).coerceAtLeast(42f)
            val targetCol = when {
                windowActive && s.isGolden -> 0xFFFACC15.toInt()
                windowActive -> 0xFF4ADE80.toInt()
                s.isGolden -> 0xFFF59E0B.toInt()
                else -> 0xFF38BDF8.toInt()
            }
            strokePaint.color = ColorUtils.setAlphaComponent(targetCol, (80 + p * 170).toInt().coerceIn(70, 250))
            strokePaint.strokeWidth = if (windowActive) 6.5f else 3f
            paint.color = ColorUtils.setAlphaComponent(targetCol, if (windowActive) 36 else 18)
            canvas.drawCircle(s.targetX, s.targetY, reticleR, paint)
            canvas.drawCircle(s.targetX, s.targetY, reticleR, strokePaint)
            if (windowActive) {
                canvas.drawLine(s.targetX - reticleR - 10f, s.targetY, s.targetX - reticleR + 10f, s.targetY, strokePaint)
                canvas.drawLine(s.targetX + reticleR - 10f, s.targetY, s.targetX + reticleR + 10f, s.targetY, strokePaint)
                canvas.drawLine(s.targetX, s.targetY - reticleR - 10f, s.targetX, s.targetY - reticleR + 10f, strokePaint)
                canvas.drawLine(s.targetX, s.targetY + reticleR - 10f, s.targetX, s.targetY + reticleR + 10f, strokePaint)
            }

            // Pitch ground shadow beneath airborne ball
            val shadow = s.shadowPoint()
            val heightGap = (shadow.y - pt.y).coerceAtLeast(0f)
            val shadowAlpha = (140f * (1f - (heightGap / 650f).coerceIn(0f, 0.72f))).toInt()
            val sw = radius * (0.95f - (heightGap / 1400f).coerceIn(0f, 0.4f))
            paint.color = Color.argb(shadowAlpha, 4, 10, 18)
            rect.set(shadow.x - sw, shadow.y - sw * 0.32f, shadow.x + sw, shadow.y + sw * 0.32f)
            canvas.drawOval(rect, paint)

            // Comet air trail behind approaching ball
            val trailColor = when (s.kind) {
                SoccerShotKind.GOLDEN_POWER -> 0xFFFACC15.toInt()
                SoccerShotKind.CURVEBALL -> 0xFF22D3EE.toInt()
                else -> Color.WHITE
            }
            for (k in 1..4) {
                val tp = (p - k * 0.045f).coerceAtLeast(0f)
                val tpt = s.pointAtProgress(tp)
                val frac = 1f - k * 0.22f
                paint.color = ColorUtils.setAlphaComponent(trailColor, (frac * 110f).toInt())
                canvas.drawCircle(tpt.x, tpt.y, radius * 0.66f * frac, paint)
            }

            if (s.isGolden) {
                paint.color = 0x55FACC15
                canvas.drawCircle(pt.x, pt.y, radius * 1.45f, paint)
                assets.fxFlare?.let { flare ->
                    bitmapPaint.alpha = 185
                    rect.set(pt.x - radius * 1.3f, pt.y - radius * 1.3f, pt.x + radius * 1.3f, pt.y + radius * 1.3f)
                    canvas.drawBitmap(flare, null, rect, bitmapPaint)
                    bitmapPaint.alpha = 255
                }
            }
            drawSoccerBall(canvas, pt.x, pt.y, radius, s.spinDeg, s.isGolden, alpha = 255)
        }
    }

    private fun drawDeflectedBalls(canvas: Canvas) {
        for (d in logic.deflected) {
            val alpha = ((d.lifeMs / 320f).coerceIn(0f, 1f) * 255f).toInt()
            drawSoccerBall(canvas, d.x, d.y, d.radius, d.angleDeg, d.isGolden, alpha)
        }
    }

    private fun drawSoccerBall(canvas: Canvas, x: Float, y: Float, radius: Float, angleDeg: Float, isGolden: Boolean, alpha: Int) {
        val bm = assets.ballSoccer
        if (bm != null) {
            canvas.withSave {
                translate(x, y)
                rotate(angleDeg)
                rect.set(-radius, -radius, radius, radius)
                if (isGolden) {
                    tintedPaint.colorFilter = tintFilter(0xFFFEF08A.toInt())
                    tintedPaint.alpha = alpha
                    drawBitmap(bm, null, rect, tintedPaint)
                    tintedPaint.colorFilter = null
                    tintedPaint.alpha = 255
                } else {
                    bitmapPaint.alpha = alpha
                    drawBitmap(bm, null, rect, bitmapPaint)
                    bitmapPaint.alpha = 255
                }
            }
        } else {
            paint.color = ColorUtils.setAlphaComponent(if (isGolden) 0xFFFACC15.toInt() else Color.WHITE, alpha)
            canvas.drawCircle(x, y, radius, paint)
            paint.color = ColorUtils.setAlphaComponent(0xFF0F172A.toInt(), alpha)
            canvas.drawCircle(x, y, radius * 0.36f, paint)
        }
    }

    private fun drawSaveBursts(canvas: Canvas) {
        for (b in logic.saveBursts) {
            val t = (b.lifeMs.toFloat() / b.maxLifeMs).coerceIn(0f, 1f)
            val progress = 1f - t
            val alpha = (t * 235f).toInt().coerceIn(0, 235)
            val rad = 64f + progress * 110f
            assets.fxRing?.let { ring ->
                tintedPaint.colorFilter = tintFilter(b.color)
                tintedPaint.alpha = alpha
                rect.set(b.x - rad, b.y - rad, b.x + rad, b.y + rad)
                canvas.drawBitmap(ring, null, rect, tintedPaint)
                tintedPaint.colorFilter = null
                tintedPaint.alpha = 255
            }
            assets.fxStar?.let { star ->
                bitmapPaint.alpha = alpha
                val sr = 48f * t + 16f
                rect.set(b.x - sr, b.y - sr, b.x + sr, b.y + sr)
                canvas.drawBitmap(star, null, rect, bitmapPaint)
                bitmapPaint.alpha = 255
            }
        }
    }

    private fun drawGoalkeeperGloves(canvas: Canvas) {
        val golden = logic.isGoldenGloveActive
        val reachR = if (golden) 64f else 50f
        for (slot in 0 until playerCount) {
            val pose = lastPoses[slot] ?: continue
            val playerColor = Palette.player(slot)
            val cuffColor = if (golden) 0xFFFACC15.toInt() else playerColor
            val hands = arrayOf(pose.left.hand, pose.right.hand)
            for (h in 0..1) {
                val pt = hands[h] ?: continue
                val boost = ((handSpeeds[slot][h] - 420f) / 1400f).coerceIn(0f, 0.25f)
                val gloveSize = 44f * (1f + boost)

                paint.color = ColorUtils.setAlphaComponent(cuffColor, if (golden) 72 else 46)
                canvas.drawCircle(pt.x, pt.y, reachR, paint)
                strokePaint.color = ColorUtils.setAlphaComponent(cuffColor, 200)
                strokePaint.strokeWidth = 3.5f
                canvas.drawCircle(pt.x, pt.y, reachR, strokePaint)

                val tilt = (handAngles[slot][h] * 0.12f).coerceIn(-18f, 18f)
                canvas.withSave {
                    translate(pt.x, pt.y)
                    rotate(tilt)
                    if (h == 1) scale(-1f, 1f)
                    drawKeeperGlove(this, gloveSize, cuffColor)
                }
            }

            // Cleat glow highlight on feet when reaching low shots
            val feet = listOfNotNull(pose.leftLeg?.foot, pose.rightLeg?.foot)
            for (ft in feet) {
                paint.color = ColorUtils.setAlphaComponent(cuffColor, 58)
                canvas.drawCircle(ft.x, ft.y, 34f, paint)
                strokePaint.color = ColorUtils.setAlphaComponent(Color.WHITE, 175)
                strokePaint.strokeWidth = 3f
                canvas.drawCircle(ft.x, ft.y, 34f, strokePaint)
            }
        }
    }

    private fun drawKeeperGlove(canvas: Canvas, size: Float, cuffColor: Int) {
        // Padded palm & sculpted keeper fingers
        paint.color = 0xFFF8FAFC.toInt()
        rect.set(-size * 0.62f, -size * 0.68f, size * 0.56f, size * 0.34f)
        canvas.drawRoundRect(rect, size * 0.36f, size * 0.36f, paint)

        // Thumb out right side (mirrored for right hand)
        rect.set(size * 0.32f, -size * 0.22f, size * 0.84f, size * 0.24f)
        canvas.drawRoundRect(rect, size * 0.22f, size * 0.22f, paint)

        // Finger grip ribs
        strokePaint.color = 0xFF94A3B8.toInt()
        strokePaint.strokeWidth = 2.5f
        for (fx in floatArrayOf(-size * 0.26f, 0f, size * 0.26f)) {
            canvas.drawLine(fx, -size * 0.60f, fx, -size * 0.24f, strokePaint)
        }

        // Outer palm border
        strokePaint.color = 0xFF0F172A.toInt()
        strokePaint.strokeWidth = 3f
        rect.set(-size * 0.62f, -size * 0.68f, size * 0.56f, size * 0.34f)
        canvas.drawRoundRect(rect, size * 0.36f, size * 0.36f, strokePaint)

        // Player-colored wrist cuff + strap
        paint.color = cuffColor
        rect.set(-size * 0.48f, size * 0.24f, size * 0.44f, size * 0.66f)
        canvas.drawRoundRect(rect, size * 0.14f, size * 0.14f, paint)
        strokePaint.color = Color.WHITE
        strokePaint.strokeWidth = 2.5f
        canvas.drawRoundRect(rect, size * 0.14f, size * 0.14f, strokePaint)
    }

    private fun drawActiveModeBanner(canvas: Canvas) {
        val golden = logic.isGoldenGloveActive
        val streakWall = !golden && logic.streak >= 4
        if (!golden && !streakWall) return
        val cx = CENTER_X
        val bgCol = if (golden) 0xE83B1D06.toInt() else 0xE80A2E20.toInt()
        val borderCol = if (golden) 0xFFFACC15.toInt() else 0xFF4ADE80.toInt()
        val label = if (golden) {
            tr("GOLDEN GLOVE!  •  WIDE REACH!", "دستکش طلایی!  •  برد بیشتر!")
        } else {
            tr(
                "BRICK WALL ×${logic.streak}!  •  SHUTOUT STREAK!",
                "سد محکم ×${AppLocale.num(logic.streak)}!  •  مهارهای پیاپی!",
            )
        }
        ArcadeArt.drawGlassPill(canvas, cx - 330f, 184f, cx + 330f, 236f, 22f, bgCol, borderCol, 3f)
        assets.iconFire?.let { bm ->
            rect.set(cx - 312f, 192f, cx - 276f, 228f)
            canvas.drawBitmap(bm, null, rect, bitmapPaint)
            rect.set(cx + 276f, 192f, cx + 312f, 228f)
            canvas.drawBitmap(bm, null, rect, bitmapPaint)
        }
        drawDisplayText(canvas, label, cx, 221f, 24f, 0xFFFEF08A.toInt(), outlineWidth = 4f)
    }

    private fun drawBottomKeeperMeter(canvas: Canvas) {
        val golden = logic.isGoldenGloveActive
        val borderCol = if (golden) 0xFFFACC15.toInt() else 0xFF34D399.toInt()
        ArcadeArt.drawGlassPill(canvas, 1368f, 940f, 1892f, 1054f, 26f, 0xDC0B1726.toInt(), borderCol, 3f)
        val trophyBounce = if (logic.keeperCharge > 0) sin(playTimeMs * 0.014f) * 4f else 0f
        val trophy = assets.trophyGold
        if (trophy != null) {
            rect.set(1386f, 954f + trophyBounce, 1468f, 1036f + trophyBounce)
            canvas.drawBitmap(trophy, null, rect, bitmapPaint)
        } else {
            paint.color = 0xFFFACC15.toInt()
            canvas.drawCircle(1427f, 996f + trophyBounce, 28f, paint)
        }
        val title = if (golden) tr("GOLDEN GLOVE!", "دستکش طلایی!") else tr("KEEPER METER", "نوار دروازه‌بان")
        drawDisplayText(
            canvas,
            title,
            1480f,
            986f,
            28f,
            if (golden) 0xFFFACC15.toInt() else Color.WHITE,
            Paint.Align.LEFT,
            outlineWidth = 4f,
        )
        ArcadeArt.drawOutlinedText(
            canvas,
            "${logic.keeperCharge}%",
            1868f,
            986f,
            26f,
            0xFFFEF08A.toInt(),
            Paint.Align.RIGHT,
            outlineWidth = 3.5f,
        )

        rect.set(1480f, 1004f, 1868f, 1034f)
        paint.color = 0xAA070E1A.toInt()
        canvas.drawRoundRect(rect, 15f, 15f, paint)
        val frac = (logic.keeperCharge / 100f).coerceIn(0f, 1f)
        if (frac > 0.01f) {
            val fillRight = 1480f + (1868f - 1480f) * frac
            rect.set(1480f, 1004f, fillRight, 1034f)
            paint.shader = keeperMeterGradient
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
        const val HORIZON_Y = 558f
        const val GOAL_LEFT = 132f
        const val GOAL_RIGHT = 1788f
        const val GOAL_TOP = 178f
        const val GOAL_BOT = 955f
        const val TRACKING_GRACE_MS = 1_500L
    }
}
