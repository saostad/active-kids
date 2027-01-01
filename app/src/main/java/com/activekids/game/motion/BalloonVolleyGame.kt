package com.activekids.game.motion

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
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
import com.activekids.settings.LimbInputMode
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.math.hypot
import kotlin.math.sin

internal class BalloonVolleyGame(
    settings: AppSettings,
    sound: SoundFx,
    context: Context? = null,
    private val tradeWinds: Boolean = false,
) : TimedMotionGame(settings.copy(maxPlayers = minOf(settings.maxPlayers, 2)), sound) {
    override val kind = GameKind.BALLOON_VOLLEY
    override val scoreSound: SoundFx.Sfx? = null
    override val showWavePill = false
    override val feverPillLabel: String? = null
    override val countdownCaption
        get() = if (tradeWinds) tr("Wind bends high shots · Watch the streamers", "باد مسیر توپ بلند را عوض می‌کند. نوارها را ببین")
        else tr(
            "Hit or kick the ball over the net! Don't let it touch your sand.",
            "توپ را با دست یا پا از روی تور رد کن! نگذار به شن تو بخورد.",
        )

    private val assets = BalloonVolleyAssets.load(context)
    private val displayTypeface = assets.displayTypeface ?: Typeface.DEFAULT_BOLD
    /** Fruit Punch-style see-through beach wash so the camera picture and translucent skeletons stay crisp. */
    private val stage = SeeThroughStage(settings.sceneryOpacityPercent, tint = 0x07101C, topAlpha = 0x36, bottomAlpha = 0x7E, edgeAlpha = 0x86)
    private val playerCount = minOf(settings.maxPlayers, 2).coerceAtLeast(1)
    private val logic = BalloonVolleyLogic(playerCount, settings.difficultyFor(kind), settings, tradeWinds)

    private var hasStartedPlay = false
    private val lastPoses = arrayOfNulls<MotionPose>(2)
    private val limbTrails = LimbTrails(playerCount, LimbInputMode.HANDS_AND_FEET)
    private var missingMs = 0L

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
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

    private val armor = LinearGradient(
        -66f, 0f, 66f, 0f,
        intArrayOf(0xFFC04B25.toInt(), 0xFFFD853F.toInt(), 0xFFFFB751.toInt(), 0xFFE05A23.toInt()),
        floatArrayOf(0f, .25f, .7f, 1f), Shader.TileMode.CLAMP,
    )
    private val ballFallbackShader = RadialGradient(
        -22f, -24f, 88f,
        intArrayOf(0xFFFFFFFF.toInt(), 0xFFFDE047.toInt(), 0xFFEA580C.toInt()),
        floatArrayOf(0f, 0.55f, 1f),
        Shader.TileMode.CLAMP,
    )

    override val objective get() = logic.goalProgress
    internal val sharedReturns get() = logic.sharedReturns
    internal val returnsPerPoint get() = logic.returnsPerPoint
    override val mistakes get() = logic.collisions
    override val playerMistakes get() = logic.playerMistakes
    override val streak get() = logic.rallyCount
    override val feverActive get() = logic.rallyCount >= 4

    internal val aimForSim get() = logic.landingX
    internal val activeBalloonsForSim: List<VolleyBall> get() = logic.balloons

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
        for (slot in 0 until playerCount) lastPoses[slot] = poses[slot]
        limbTrails.update(poses)
        val gained = logic.advance(dtMs, poses)
        var anyScored = false
        for (i in 0 until playerCount) {
            if (gained[i] > 0) {
                scores[i] += gained[i]
                anyScored = true
            }
        }

        for (ev in logic.events) {
            when (ev.type) {
                VolleyEventType.HIT -> {
                    cue(SoundFx.Sfx.BALLOON_BOUNCE)
                    val col = when (ev.hitPart) {
                        VolleyHitPart.HEAD -> 0xFFFDE047.toInt()
                        VolleyHitPart.FOOT -> 0xFF4ADE80.toInt()
                        VolleyHitPart.HAND -> if (ev.side == VolleySide.LEFT) 0xFF38BDF8.toInt() else 0xFFFB923C.toInt()
                    }
                    val count = if (ev.impactSpeed > 780f) 16 else 9
                    fx.burst(ev.x, ev.y, ParticleStyle.SPARKLE, count, col, 300f, 11f, 360L)
                    val tag = when {
                        ev.slot < 0 -> null
                        ev.spike -> tr("SPIKE!", "آبشار!")
                        ev.block -> tr("BLOCK!", "دفاع!")
                        ev.hitPart == VolleyHitPart.FOOT -> tr("KICK!", "شوت!")
                        else -> null
                    }
                    if (tag != null) fx.popup(tag, ev.x, maxOf(195f, ev.y - 68f), col, 40f, 650L)
                }
                VolleyEventType.NET_HIT -> {
                    cue(SoundFx.Sfx.TICK)
                    fx.burst(ev.x, ev.y, ParticleStyle.SPARKLE, 7, Color.WHITE, 180f, 8f, 260L)
                }
                VolleyEventType.WALL_BOUNCE -> {
                    cue(SoundFx.Sfx.TICK)
                }
                VolleyEventType.POINT_SCORED -> {
                    if (!ev.scorerIsBot) {
                        if (ev.loserIsBot) cue(SoundFx.Sfx.HOOP_CHIME)
                        fx.confettiShower(GameSpace.WIDTH, 18)
                    }
                    fx.burst(ev.x, ev.y, ParticleStyle.BUBBLE_DROP, 14, 0xFFFCD34D.toInt(), 260f, 12f, 440L)
                    val label = when {
                        ev.scorerIsBot -> tr("CPU POINT!", "امتیاز ربات!")
                        logic.twoPlayerMode -> tr("P${ev.slot + 1} SCORES!", "امتیاز ${AppLocale.playerTag(ev.slot)}!")
                        else -> tr("POINT! +1", "امتیاز! +۱")
                    }
                    val bannerCol = if (ev.side == VolleySide.LEFT) leftColor else rightColor
                    fx.popup(label, CENTER_X, 270f, bannerCol, 58f, 1_150L)
                }
                VolleyEventType.STREAK_MILESTONE -> {
                    cue(SoundFx.Sfx.COOP_PING)
                    fx.popup(tr("RALLY ×${ev.rally}!", "رالی ×${AppLocale.num(ev.rally)}!"), CENTER_X, 210f, 0xFFFACC15.toInt(), 48f, 880L)
                }
            }
        }
        return anyScored
    }

    override fun drawPlay(canvas: Canvas) {
        drawBeachCourt(canvas)
        if (tradeWinds) {
            val d = logic.windDirection
            for (i in 0..8) {
                val f = ((playTimeMs / 2600f + i * .37f) % 1f)
                val x = if (d > 0) f * GameSpace.WIDTH else (1 - f) * GameSpace.WIDTH
                val y = 245f + i * 37f + 10f * sin(f * 12 + i)
                strokePaint.color = 0x99C6FCFF.toInt()
                strokePaint.strokeWidth = 4f
                canvas.drawLine(x - d * 82f, y, x, y, strokePaint)
                canvas.drawLine(x - d * 14f, y - 9f, x, y, strokePaint)
                canvas.drawLine(x - d * 14f, y + 9f, x, y, strokePaint)
            }
        }
        if (logic.bot.active) {
            drawAiBeachBuddy(canvas, logic.bot)
        }
        drawVolleyballNet(canvas)
        drawPlayerVolleyCues(canvas)
        drawScoreboard(canvas)
        drawServePrompt(canvas)
        drawBallAndFx(canvas)
    }

    private fun drawBeachCourt(canvas: Canvas) {
        (chapterBackdrop ?: assets.skyBg)?.let { beach ->
            bitmapPaint.alpha = stage.sceneryAlpha
            rect.set(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT)
            canvas.drawBitmap(beach, null, rect, bitmapPaint)
            bitmapPaint.alpha = 255
        }
        stage.shade(canvas)

        // Subtle court side color strips on the sand so Left vs Right halves are immediately obvious
        paint.color = ColorUtils.setAlphaComponent(leftColor, 48)
        canvas.drawRect(BalloonVolleyLogic.LEFT_WALL, FLOOR_Y - 12f, CENTER_X - 8f, FLOOR_Y + 26f, paint)
        paint.color = ColorUtils.setAlphaComponent(rightColor, 48)
        canvas.drawRect(CENTER_X + 8f, FLOOR_Y - 12f, BalloonVolleyLogic.RIGHT_WALL, FLOOR_Y + 26f, paint)

        // Crisp court floor line & side boundary markers
        val ball = logic.ball
        val danger = logic.phase == VolleyPhase.RALLY && ball.y > 720f && ball.vy > 0f
        val leftLineCol = if (danger && ball.x < CENTER_X) 0xFFFB7185.toInt() else 0xEEFFFFFF.toInt()
        val rightLineCol = if (danger && ball.x >= CENTER_X) 0xFFFB7185.toInt() else 0xEEFFFFFF.toInt()
        strokePaint.strokeWidth = 6f
        strokePaint.color = leftLineCol
        canvas.drawLine(BalloonVolleyLogic.LEFT_WALL, FLOOR_Y, CENTER_X - 8f, FLOOR_Y, strokePaint)
        strokePaint.color = rightLineCol
        canvas.drawLine(CENTER_X + 8f, FLOOR_Y, BalloonVolleyLogic.RIGHT_WALL, FLOOR_Y, strokePaint)

        // Subtle vertical court wall lines (ball bounces off these!)
        strokePaint.color = 0x38FFFFFF
        strokePaint.strokeWidth = 3f
        canvas.drawLine(BalloonVolleyLogic.LEFT_WALL, logic.ceilingY, BalloonVolleyLogic.LEFT_WALL, FLOOR_Y, strokePaint)
        canvas.drawLine(BalloonVolleyLogic.RIGHT_WALL, logic.ceilingY, BalloonVolleyLogic.RIGHT_WALL, FLOOR_Y, strokePaint)

    }

    private fun drawVolleyballNet(canvas: Canvas) {
        val netTop = BalloonVolleyLogic.NET_TOP_Y
        val netBot = FLOOR_Y
        val halfW = BalloonVolleyLogic.NET_HALF_W
        val shakeOffset = sin(playTimeMs * 0.065f) * logic.netShake * 10f
        val nx = CENTER_X + shakeOffset

        // Translucent net mesh body
        paint.color = 0x33FFFFFF
        rect.set(nx - halfW, netTop + 14f, nx + halfW, netBot)
        canvas.drawRect(rect, paint)

        // Crisp woven mesh lines
        strokePaint.color = 0xCCFFFFFF.toInt()
        strokePaint.strokeWidth = 2.4f
        var y = netTop + 26f
        while (y < netBot - 6f) {
            canvas.drawLine(nx - halfW + 1f, y, nx + halfW - 1f, y, strokePaint)
            y += 24f
        }
        canvas.drawLine(nx - 6f, netTop + 14f, nx - 6f, netBot, strokePaint)
        canvas.drawLine(nx + 6f, netTop + 14f, nx + 6f, netBot, strokePaint)

        // Steel center support pole
        paint.color = 0xFFCBD5E1.toInt()
        rect.set(CENTER_X - 5f, netTop + 8f, CENTER_X + 5f, netBot + 4f)
        canvas.drawRoundRect(rect, 5f, 5f, paint)

        // Rounded white top tape (matches the physical circle collider at NET_TOP_Y!)
        val tapeCol = ColorUtils.blendARGB(Color.WHITE, 0xFFFACC15.toInt(), logic.netShake.coerceIn(0f, 1f))
        paint.color = tapeCol
        canvas.drawCircle(nx, netTop, halfW + 4f, paint)
        strokePaint.color = 0xFF0F172A.toInt()
        strokePaint.strokeWidth = 3f
        canvas.drawCircle(nx, netTop, halfW + 4f, strokePaint)
    }

    // Two linked segments keep feet planted and the glove centered on the physical collider.
    private fun limb(canvas: Canvas, ax: Float, ay: Float, bx: Float, by: Float, bend: Float, length: Float) {
        val dx = bx - ax
        val dy = by - ay
        val d = hypot(dx, dy).coerceAtLeast(1f)
        val lift = bend * sqrt(maxOf(0f, length * length - d * d / 4f)) / d
        val mx = (ax + bx) * .5f - dy * lift
        val my = maxOf(ay, (ay + by) * .5f + dx * lift)
        strokePaint.color = 0xFF0B3140.toInt()
        strokePaint.strokeWidth = 33f
        canvas.drawLine(ax, ay, mx, my, strokePaint)
        canvas.drawLine(mx, my, bx, by, strokePaint)
        strokePaint.strokeWidth = 22f
        strokePaint.color = 0xFFD8E8E9.toInt()
        canvas.drawLine(ax, ay, mx, my, strokePaint)
        canvas.drawLine(mx, my, bx, by, strokePaint)
        paint.color = 0xFF0C4354.toInt()
        canvas.drawCircle(mx, my, 22f, paint)
        paint.color = 0xFF8CDDDB.toInt()
        canvas.drawCircle(mx, my, 10f, paint)
    }

    private fun drawAiBeachBuddy(canvas: Canvas, bot: VolleyBotState) {
        val hip = bot.y - 235f
        val shoulders = hip - bot.torsoHeight
        val head = shoulders - bot.torsoHeight * .26f
        val stride = sin(playTimeMs * .015f) * (bot.vx / 500f).coerceIn(-1f, 1f)
        val jump = (FLOOR_Y - bot.y) / bot.torsoHeight
        val mirror = logic.botSide == VolleySide.LEFT
        canvas.withSave {
            if (mirror) scale(-1f, 1f, CENTER_X, FLOOR_Y)
            translate(bot.x, 0f)
            paint.color = Color.argb((115 - 80 * jump).toInt(), 33, 20, 35)
            drawOval(-108f, FLOOR_Y - 14f, 108f, FLOOR_Y + 11f, paint)
            for (leg in -1..1 step 2) {
                val x = leg * (48f + 54f * stride)
                val y = bot.y - 23f - maxOf(0f, leg * stride) * 51f - jump * 66f
                limb(this, leg * 32f, hip, x, y, 1f, 119f)
                paint.color = 0xFF0A3549.toInt()
                drawRoundRect(x - 48f, y - 16f, x + 32f, y + 23f, 17f, 17f, paint)
                paint.color = 0xFFFF983B.toInt()
                drawRoundRect(x - 46f, y - 21f, x + 30f, y + 12f, 17f, 17f, paint)
            }
            limb(this, 48f, shoulders + 42f, 108f - stride * 26f, hip - 38f, -1f, 92f)
            paint.color = 0xFF12384A.toInt()
            drawRoundRect(-56f, shoulders + 14f, 56f, hip + 30f, 47f, 47f, paint)
            paint.color = Color.WHITE
            paint.shader = armor
            drawRoundRect(-69f, shoulders, 69f, hip - 23f, 52f, 52f, paint)
            paint.shader = null
            paint.color = 0xFF0E3542.toInt()
            drawRoundRect(-43f, shoulders + 78f, 30f, shoulders + 129f, 20f, 20f, paint)
            paint.color = 0xFF70FFEC.toInt()
            for (i in 0..2) drawRoundRect(-31f + i * 19, shoulders + 91f, -20f + i * 19, shoulders + 115f, 4f, 4f, paint)
            val visor = assets.buddy
            if (visor != null) {
                spriteRect.set(-65f, head - 65f, 65f, head + 65f)
                drawBitmap(visor, null, spriteRect, bitmapPaint)
            } else {
                paint.color = 0xFFFFB751.toInt()
                drawCircle(0f, head, 52f, paint)
            }
            val hx = bot.reachX - bot.x
            limb(this, -52f, shoulders + 28f, hx, bot.reachY, -1f, 113f)
            paint.color = 0xFF0A3549.toInt()
            drawCircle(hx, bot.reachY, 40f, paint)
            paint.color = 0xFFFFA53B.toInt()
            drawCircle(hx, bot.reachY, 35f, paint)
            paint.color = 0xFFFFE5B0.toInt()
            drawOval(hx - 24f, bot.reachY - 25f, hx + 12f, bot.reachY - 8f, paint)
        }
    }

    private fun drawBallAndFx(canvas: Canvas) {
        // Impact shockwave ripples
        for (rp in logic.ripples) {
            val prog = 1f - (rp.lifeMs.toFloat() / rp.maxLifeMs.coerceAtLeast(1L))
            val r = 24f + 84f * prog
            val alpha = ((1f - prog) * 215f).toInt().coerceIn(0, 220)
            strokePaint.color = ColorUtils.setAlphaComponent(rp.color, alpha)
            strokePaint.strokeWidth = (7f * (1f - prog)).coerceAtLeast(2f)
            canvas.drawCircle(rp.x, rp.y, r, strokePaint)
        }

        // Subtle aerodynamic motion trail when the ball is spiked or kicked fast
        val trail = logic.trail
        if (trail.size >= 2) {
            for (i in 1 until trail.size) {
                val frac = i.toFloat() / trail.size
                paint.color = ColorUtils.setAlphaComponent(0xFFFEF08A.toInt(), (frac * 75f).toInt())
                canvas.drawCircle(trail[i].x, trail[i].y, logic.ball.radius * (0.28f + 0.42f * frac), paint)
            }
        }

        val b = logic.ball
        // Dynamic ground shadow directly underneath the ball for real-world depth & landing cue
        val prox = ((b.y - logic.ceilingY) / (FLOOR_Y - logic.ceilingY)).coerceIn(0.1f, 1f)
        val shadowW = b.radius * (0.35f + 0.72f * prox)
        paint.color = ColorUtils.setAlphaComponent(0xFF451A03.toInt(), (prox * 110f).toInt())
        rect.set(b.x - shadowW, FLOOR_Y - 11f, b.x + shadowW, FLOOR_Y + 11f)
        canvas.drawOval(rect, paint)

        // The dark shadow shows height. These two chevrons bracket the predicted landing.
        if (logic.phase == VolleyPhase.RALLY && b.vy > 0f) {
            val x = logic.landingX
            val width = b.radius * (1.2f - .5f * prox)
            strokePaint.strokeWidth = 8f
            strokePaint.color = if (b.y > 710f) 0xFFFF7865.toInt() else 0xFFFFF1AB.toInt()
            for (i in -1..1 step 2) {
                canvas.drawLine(x + i * width, FLOOR_Y - 12f, x + i * (width + 24f), FLOOR_Y - 29f, strokePaint)
                canvas.drawLine(x + i * width, FLOOR_Y - 12f, x + i * (width + 24f), FLOOR_Y + 5f, strokePaint)
            }
        }

        // Directional elastic squash-and-stretch along the real impact normal angle
        val squashT = (b.squashMs / 180f).coerceIn(0f, 1f)
        val amount = sin(squashT * PI.toFloat()) * b.squash
        val scaleAlongNormal = 1f - amount * 0.75f
        val scalePerp = 1f + amount * 0.65f

        canvas.withSave {
            translate(b.x, b.y)
            if (amount > 0.005f) {
                rotate(b.squashAngleDeg)
                scale(scaleAlongNormal, scalePerp)
                rotate(-b.squashAngleDeg)
            }
            rotate(b.spinDeg)

            val vb = assets.volleyball
            if (vb != null) {
                val r = b.radius * 1.08f
                spriteRect.set(-r, -r, r, r)
                drawBitmap(vb, null, spriteRect, bitmapPaint)
            } else {
                paint.shader = ballFallbackShader
                drawCircle(0f, 0f, b.radius, paint)
                paint.shader = null
                strokePaint.color = 0xAAFFFFFF.toInt()
                strokePaint.strokeWidth = 4f
                drawCircle(0f, 0f, b.radius - 2f, strokePaint)
                // Seam arcs so real physics spin is always clearly visible
                drawArc(-b.radius * 0.7f, -b.radius, b.radius * 0.7f, b.radius, -75f, 150f, false, strokePaint)
                drawArc(-b.radius, -b.radius * 0.7f, b.radius, b.radius * 0.7f, 15f, 150f, false, strokePaint)
            }
        }
    }

    private fun drawPlayerVolleyCues(canvas: Canvas) {
        limbTrails.draw(canvas)
        for (slot in 0 until playerCount) {
            val pose = lastPoses[slot] ?: continue
            val sideColor = when {
                !logic.twoPlayerMode -> leftColor
                slot == logic.leftSlot -> leftColor
                else -> rightColor
            }
            for (pt in pose.limbPoints(includeFeet = true)) {
                paint.color = ColorUtils.setAlphaComponent(sideColor, 50)
                canvas.drawCircle(pt.x, pt.y, 26f, paint)
                strokePaint.color = ColorUtils.setAlphaComponent(sideColor, 200)
                strokePaint.strokeWidth = 3.5f
                canvas.drawCircle(pt.x, pt.y, 26f, strokePaint)
            }
            val hx = pose.shoulderCenter.x
            val hy = pose.shoulderCenter.y - pose.torsoHeight * 0.26f
            strokePaint.color = ColorUtils.setAlphaComponent(0xFFFACC15.toInt(), 145)
            strokePaint.strokeWidth = 3.5f
            canvas.drawCircle(hx, hy, 34f, strokePaint)
        }
    }

    private fun label(side: VolleySide) = when {
        logic.botSide == side -> tr("CPU", "ربات")
        !logic.twoPlayerMode -> tr("YOU", "تو")
        else -> AppLocale.playerTag(if (side == VolleySide.LEFT) logic.leftSlot else logic.rightSlot)
    }

    private fun drawScoreboard(canvas: Canvas) {
        // Compact top-center competition scoreboard (leaves the entire sky open for high volleys)
        val leftName = label(VolleySide.LEFT)
        val rightName = label(VolleySide.RIGHT)
        ArcadeArt.drawGlassPill(canvas, CENTER_X - 248f, 18f, CENTER_X + 248f, 94f, 28f, 0xCC0A1526.toInt(), 0x88FFFFFF.toInt(), 2.5f)
        drawDisplayText(canvas, leftName, CENTER_X - 165f, 68f, 28f, leftColor, outlineWidth = 4f)
        drawDisplayText(canvas, "${logic.leftScore}", CENTER_X - 66f, 72f, 44f, Color.WHITE, outlineWidth = 5f)
        drawDisplayText(canvas, "–", CENTER_X, 70f, 36f, 0xFF94A3B8.toInt(), outlineWidth = 4f)
        drawDisplayText(canvas, "${logic.rightScore}", CENTER_X + 66f, 72f, 44f, Color.WHITE, outlineWidth = 5f)
        drawDisplayText(canvas, rightName, CENTER_X + 165f, 68f, 28f, rightColor, outlineWidth = 4f)

        if (logic.rallyCount >= 2 && logic.phase == VolleyPhase.RALLY) {
            ArcadeArt.drawOutlinedText(
                canvas,
                tr("RALLY ${logic.rallyCount}", "رالی ${AppLocale.num(logic.rallyCount)}"),
                CENTER_X,
                126f,
                24f,
                0xFFFACC15.toInt(),
                outlineWidth = 3.5f,
            )
        }
    }

    private fun drawServePrompt(canvas: Canvas) {
        if (logic.phase != VolleyPhase.RALLY || logic.ball.lastHitSide != null) return
        if (!hints.show("volley-serve", logic.serveCount)) return
        val x = if (logic.nextServeSide == VolleySide.LEFT) 520f else 1400f
        val text = if (logic.botSide == logic.nextServeSide) {
            tr("CPU SERVE", "سرویس ربات")
        } else {
            tr("HIT OVER THE NET!", "از روی تور ردش کن!")
        }
        ArcadeArt.drawOutlinedText(canvas, text, x, 260f, 30f, 0xFFFEF08A.toInt(), outlineWidth = 4.5f)
    }

    override fun drawTopHud(canvas: Canvas) {
        val clock = "%d:%02d".format(secondsLeft / 60, secondsLeft % 60)
        ArcadeArt.drawOutlinedText(canvas, AppLocale.digits(clock), CENTER_X, 1050f, 36f, Color.WHITE, outlineWidth = 4.5f)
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

    private val leftColor get() = Palette.player(logic.leftSlot)
    private val rightColor get() = Palette.player(logic.rightSlot)

    private companion object {
        const val CENTER_X = GameSpace.WIDTH / 2f
        const val FLOOR_Y = BalloonVolleyLogic.FLOOR_Y
        const val TRACKING_GRACE_MS = 1_500L
    }
}
