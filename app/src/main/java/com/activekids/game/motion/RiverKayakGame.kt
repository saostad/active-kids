package com.activekids.game.motion

import android.content.Context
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
import com.activekids.audio.SoundFx
import com.activekids.game.ArcadeArt
import com.activekids.game.GameKind
import com.activekids.game.GameSpace
import com.activekids.game.ParticleStyle
import com.activekids.game.difficultyFor
import com.activekids.settings.AppSettings
import kotlin.math.sin

internal class RiverKayakGame(
    settings: AppSettings,
    sound: SoundFx,
    context: Context? = null,
) : TimedMotionGame(settings.copy(maxPlayers = minOf(settings.maxPlayers, 2)), sound) {
    override val kind = GameKind.RIVER_KAYAK
    override val scoreSound: SoundFx.Sfx? = null
    override val showWavePill = false
    override val feverPillLabel: String? = null
    override val countdownCaption = "Paddle left & right arms to steer through rapids gates!"

    private val assets = RiverKayakAssets.load(context)
    private val playerCount = minOf(settings.maxPlayers, 2).coerceAtLeast(1)
    private val logic = RiverKayakLogic(playerCount, settings.difficultyFor(GameKind.RIVER_KAYAK))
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
    private val videoDest = RectF(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT)
    private val forestFallback = LinearGradient(
        0f, 0f, 0f, 440f,
        0xFF065F46.toInt(), 0xFF34D399.toInt(), Shader.TileMode.CLAMP,
    )
    private val rapidsFallback = LinearGradient(
        0f, 420f, 0f, GameSpace.HEIGHT,
        0xFF0284C7.toInt(), 0xFF0F172A.toInt(), Shader.TileMode.CLAMP,
    )
    private val topScrim = LinearGradient(
        0f, 0f, 0f, 155f,
        0x88071324.toInt(), Color.TRANSPARENT, Shader.TileMode.CLAMP,
    )

    override val mistakes get() = logic.collisions
    override val playerMistakes get() = (0 until playerCount).associateWith { logic.collisions }
    override val streak get() = logic.streak
    override val feverActive get() = logic.streak >= 4 || logic.surgeMs > 0L

    internal val nextFeatureForSim: KayakFeature? get() = logic.nextFeature()
    internal val boatXForSim: Float get() = logic.boatX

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
        for (i in 0 until playerCount) {
            if (merged.containsKey(i)) scores[i] += gained
        }

        videoPlayer?.setTargetTimeMs(logic.elapsedMs)
        val bowX = CENTER_X + logic.boatX * 420f

        for (ev in logic.events) {
            when (ev.type) {
                KayakEventType.STROKE_LEFT -> {
                    cue(SoundFx.Sfx.KAYAK_PADDLE)
                    fx.burst(bowX - 310f, 890f, ParticleStyle.BUBBLE_DROP, 10, 0xFFE0F2FE.toInt(), 320f, 12f, 400L)
                }
                KayakEventType.STROKE_RIGHT -> {
                    cue(SoundFx.Sfx.KAYAK_PADDLE)
                    fx.burst(bowX + 310f, 890f, ParticleStyle.BUBBLE_DROP, 10, 0xFFE0F2FE.toInt(), 320f, 12f, 400L)
                }
                KayakEventType.SYNC_PADDLE -> {
                    cue(SoundFx.Sfx.POWERUP)
                    fx.confettiShower(GameSpace.WIDTH, 18)
                    fx.burst(bowX, 820f, ParticleStyle.SPARKLE, 20, 0xFFFACC15.toInt(), 420f, 15f, 520L)
                    fx.popup("SYNC PADDLE! +${ev.points}", CENTER_X, 330f, 0xFF38BDF8.toInt(), 52f, 920L)
                }
                KayakEventType.RING_CLEARED -> {
                    cue(SoundFx.Sfx.WATER_SPLASH)
                    cue(SoundFx.Sfx.KAYAK_RING)
                    fx.confettiShower(GameSpace.WIDTH, 16)
                    fx.popup("RAPIDS RING! +${ev.points}", CENTER_X, 255f, 0xFFFACC15.toInt(), 56f, 900L)
                }
                KayakEventType.GATE_CLEARED -> {
                    cue(SoundFx.Sfx.CLEAR)
                    fx.burst(bowX, 540f, ParticleStyle.SPARKLE, 16, 0xFF4ADE80.toInt(), 300f, 12f, 460L)
                    fx.popup("GATE! +${ev.points}", CENTER_X, 255f, 0xFF4ADE80.toInt(), 52f, 820L)
                }
                KayakEventType.BOULDER_HIT -> {
                    cue(SoundFx.Sfx.KAYAK_BOULDER)
                    fx.shake(18f, 300L)
                    fx.flash(0xFFEF4444.toInt(), 80, 220L)
                    fx.popup("BOULDER HIT! -1 ♥", CENTER_X, 275f, 0xFFFCA5A5.toInt(), 56f, 1_050L)
                }
                KayakEventType.STREAK_MILESTONE -> {
                    cue(SoundFx.Sfx.FEVER)
                    fx.confettiShower(GameSpace.WIDTH, 22)
                    fx.popup("WHITEWATER ×${ev.streak}!", CENTER_X, 680f, 0xFFFFD166.toInt(), 50f, 1_050L)
                }
                KayakEventType.HEART_RECOVERED -> {
                    cue(SoundFx.Sfx.POWERUP)
                    fx.popup("STEADY CREW! +1 ♥", 1560f, 175f, 0xFF4ADE80.toInt(), 44f, 1_200L)
                }
            }
        }
        return gained > 0
    }

    override fun drawPlay(canvas: Canvas) {
        val waveBob = sin(logic.elapsedMs / 240f) * 8f
        val roll = -logic.boatRoll * 4.5f
        val zoom = if (logic.surgeMs > 0L) 1.045f else 1f
        val drawn = videoPlayer?.drawFrame(
            canvas, videoDest, bitmapPaint, tiltDegrees = roll, zoom = zoom, offsetY = waveBob,
        ) == true
        if (!drawn) {
            drawFallbackRiver(canvas, roll)
        }

        drawRiverAtmosphere(canvas)
        drawRiverFeatures(canvas)
        drawKayakCockpit(canvas, waveBob)
        drawRiverDeck(canvas)
    }

    override fun release() {
        videoPlayer?.release()
        videoPlayer = null
    }

    private fun drawRiverAtmosphere(canvas: Canvas) {
        paint.shader = topScrim
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, 155f, paint)
        paint.shader = null

        // Subtle peripheral water-spray rush lines outside center canyon rapids
        val fastWater = logic.surgeMs > 0L || feverActive
        val sprayColor = if (fastWater) 0xFFFACC15.toInt() else 0xFFBAE6FD.toInt()
        val sprayAlpha = if (fastWater) 135 else 54
        strokePaint.color = ColorUtils.setAlphaComponent(sprayColor, sprayAlpha)
        strokePaint.strokeWidth = if (fastWater) 4.5f else 2.5f
        val phase = (logic.elapsedMs * (if (fastWater) 0.0036f else 0.0020f)) % 1f
        for (i in 0 until 6) {
            val frac = (phase + i / 6f) % 1f
            val yPos = 220f + i * 116f
            val len = 34f + frac * 76f
            val xL = 22f + (1f - frac) * 155f
            canvas.drawLine(xL, yPos, xL + len * 0.55f, yPos + len * 0.22f, strokePaint)
            val xR = GameSpace.WIDTH - 22f - (1f - frac) * 155f
            canvas.drawLine(xR, yPos + 30f, xR - len * 0.55f, yPos + 30f + len * 0.22f, strokePaint)
        }

        // Edge-only surge & rock hit vignettes keeping real POV rapids completely sharp
        if (logic.surgeMs > 0L) {
            val a = ((logic.surgeMs / 1_200f) * 95f).toInt().coerceIn(0, 95)
            strokePaint.color = Color.argb(a, 56, 189, 248)
            strokePaint.strokeWidth = 26f
            rect.set(13f, 13f, GameSpace.WIDTH - 13f, GameSpace.HEIGHT - 13f)
            canvas.drawRect(rect, strokePaint)
        }
        if (logic.rockFlashMs > 0L) {
            val a = ((logic.rockFlashMs / 450f) * 145f).toInt().coerceIn(0, 145)
            strokePaint.color = Color.argb(a, 239, 68, 68)
            strokePaint.strokeWidth = 34f
            rect.set(17f, 17f, GameSpace.WIDTH - 17f, GameSpace.HEIGHT - 17f)
            canvas.drawRect(rect, strokePaint)
        }
    }

    private fun drawRiverFeatures(canvas: Canvas) {
        for (item in logic.features.sortedBy { it.progress }) {
            val p = item.progress.coerceIn(0f, 1f)
            val depth = 0.20f + 0.80f * (p * p)
            val sx = CENTER_X + (item.x - logic.boatX * 0.42f) * 650f * depth
            val sy = 440f + depth * 450f

            when (item.kind) {
                KayakFeatureKind.SLALOM_GATE -> {
                    val halfW = 54f + 140f * depth
                    val poleH = 48f + 135f * depth
                    val topY = sy - poleH

                    // Subtle translucent emerald water target channel between gate poles
                    paint.color = 0x3322C55E
                    rect.set(sx - halfW + 8f, sy - 8f * depth, sx + halfW - 8f, sy + 10f * depth)
                    canvas.drawRoundRect(rect, 8f, 8f, paint)

                    // Whitewater foam splash rings where poles graze the rapids
                    strokePaint.color = Color.argb(185, 224, 242, 254)
                    strokePaint.strokeWidth = 3f + 3f * depth
                    canvas.drawOval(sx - halfW - 16f * depth, sy - 6f * depth, sx - halfW + 16f * depth, sy + 8f * depth, strokePaint)
                    canvas.drawOval(sx + halfW - 16f * depth, sy - 6f * depth, sx + halfW + 16f * depth, sy + 8f * depth, strokePaint)

                    // Overhead wire cable holding the slalom poles
                    strokePaint.color = 0xFF0A1426.toInt()
                    strokePaint.strokeWidth = 7f + 4f * depth
                    canvas.drawLine(sx - halfW - 24f, topY, sx + halfW + 24f, topY, strokePaint)
                    strokePaint.color = 0xFFE2E8F0.toInt()
                    strokePaint.strokeWidth = 3f + 2f * depth
                    canvas.drawLine(sx - halfW - 22f, topY, sx + halfW + 22f, topY, strokePaint)

                    // Alternating green & white Olympic hanging slalom poles with dark outline
                    for (side in -1..1 step 2) {
                        val px = sx + side * halfW
                        strokePaint.color = 0xFF0A1426.toInt()
                        strokePaint.strokeWidth = 10f + 10f * depth
                        canvas.drawLine(px, topY, px, sy, strokePaint)
                        strokePaint.color = 0xFF22C55E.toInt()
                        strokePaint.strokeWidth = 5f + 7f * depth
                        canvas.drawLine(px, topY, px, sy, strokePaint)

                        // White center stripe segment matching international kayak slalom poles
                        strokePaint.color = Color.WHITE
                        strokePaint.strokeWidth = 5f + 7f * depth
                        canvas.drawLine(px, topY + poleH * 0.34f, px, topY + poleH * 0.64f, strokePaint)
                    }
                }
                KayakFeatureKind.RAPIDS_RING -> {
                    val r = 28f + 98f * depth
                    val cy = sy - r * 0.65f
                    val alpha = (155 + (p * 100).toInt()).coerceIn(145, 255)

                    // Soft water reflection shimmer beneath ring
                    paint.color = 0x44FACC15
                    canvas.drawOval(sx - r * 0.72f, sy - 6f * depth, sx + r * 0.72f, sy + 12f * depth, paint)

                    assets.fxRing?.let { fxRing ->
                        canvas.withSave {
                            translate(sx, cy)
                            rotate((logic.elapsedMs * 0.055f + item.id * 45f) % 360f)
                            bitmapPaint.alpha = (alpha * 0.55f).toInt()
                            val hs = r * 1.38f
                            spriteRect.set(-hs, -hs, hs, hs)
                            drawBitmap(fxRing, null, spriteRect, bitmapPaint)
                            bitmapPaint.alpha = 255
                        }
                    }

                    // Dark navy halo + vivid gold/aqua portal ring
                    strokePaint.color = Color.argb((alpha * 0.72f).toInt(), 7, 22, 43)
                    strokePaint.strokeWidth = 14f + 14f * depth
                    canvas.drawCircle(sx, cy, r, strokePaint)
                    strokePaint.color = ColorUtils.setAlphaComponent(0xFFFACC15.toInt(), alpha)
                    strokePaint.strokeWidth = 6f + 9f * depth
                    canvas.drawCircle(sx, cy, r, strokePaint)
                    strokePaint.color = ColorUtils.setAlphaComponent(0xFF7DD3FC.toInt(), alpha)
                    strokePaint.strokeWidth = 2.5f + 2.5f * depth
                    canvas.drawCircle(sx, cy, r * 0.86f, strokePaint)

                    // Floating center prize star inside ring
                    assets.star?.let { starBmp ->
                        val badgeR = r * 0.34f
                        paint.color = 0x55061326
                        canvas.drawCircle(sx, cy, badgeR * 1.1f, paint)
                        canvas.withSave {
                            translate(sx, cy)
                            rotate(sin(logic.elapsedMs * 0.005f + item.id) * 14f)
                            spriteRect.set(-badgeR, -badgeR, badgeR, badgeR)
                            drawBitmap(starBmp, null, spriteRect, bitmapPaint)
                        }
                    }
                }
                KayakFeatureKind.RIVER_BOULDER -> {
                    val r = 28f + 80f * depth
                    // Grounded foaming whitewater collar + dark base shadow
                    paint.color = 0x77071324
                    canvas.drawOval(sx - r * 0.92f, sy - r * 0.22f, sx + r * 0.92f, sy + r * 0.28f, paint)

                    strokePaint.color = 0xCCFFFFFF.toInt()
                    strokePaint.strokeWidth = 4f + 5f * depth
                    canvas.drawArc(sx - r * 1.15f, sy - r * 0.22f, sx + r * 1.15f, sy + r * 0.36f, 10f, 160f, false, strokePaint)

                    // Grounded pulsing red warning ring on water surface
                    if (p > 0.34f) {
                        val pulse = 0.92f + 0.12f * sin(logic.elapsedMs * 0.016f + item.id)
                        strokePaint.color = 0xD8EF4444.toInt()
                        strokePaint.strokeWidth = 3.5f + 4.5f * depth
                        canvas.drawOval(
                            sx - r * 1.05f * pulse,
                            sy - r * 0.26f * pulse,
                            sx + r * 1.05f * pulse,
                            sy + r * 0.34f * pulse,
                            strokePaint,
                        )
                    }

                    val obstacleBmp = if (item.id % 2 == 0) assets.rock else assets.wood
                    if (obstacleBmp != null) {
                        val hs = r * 1.02f
                        spriteRect.set(sx - hs, sy - hs * 1.48f, sx + hs, sy + hs * 0.22f)
                        canvas.drawBitmap(obstacleBmp, null, spriteRect, bitmapPaint)
                    } else {
                        paint.color = 0xFF475569.toInt()
                        canvas.drawCircle(sx, sy - r * 0.35f, r, paint)
                    }
                }
            }
        }
    }

    private fun drawKayakCockpit(canvas: Canvas, waveBob: Float) {
        val bowX = CENTER_X + logic.boatX * 280f
        val bowY = GameSpace.HEIGHT - 28f + waveBob * 0.6f
        val surging = logic.surgeMs > 0L || feverActive

        // V-shaped churning whitewater wake trailing from kayak bow
        strokePaint.color = if (surging) 0xCCFEF08A.toInt() else 0xB8E0F2FE.toInt()
        strokePaint.strokeWidth = if (surging) 7f else 5f
        canvas.drawLine(bowX - 18f, bowY - 82f, bowX - 135f, GameSpace.HEIGHT + 6f, strokePaint)
        canvas.drawLine(bowX + 18f, bowY - 82f, bowX + 135f, GameSpace.HEIGHT + 6f, strokePaint)

        // Sculpted dipping left & right kayak paddles + real whitewater splash plumes
        for (side in -1..1 step 2) {
            val anim = if (side < 0) logic.leftPaddleAnim else logic.rightPaddleAnim
            val anchorX = bowX + side * 145f
            val anchorY = bowY - 180f - anim * 42f
            val tipX = bowX + side * (225f - anim * 48f)
            val tipY = 992f + anim * 38f

            // Whitewater splash burst where paddle blade digs into rapids
            if (anim > 0.14f) {
                val sz = 34f + anim * 42f
                val splashBmp = assets.fxSplash
                if (splashBmp != null) {
                    bitmapPaint.alpha = (anim * 235f).toInt().coerceIn(0, 240)
                    spriteRect.set(tipX - sz, tipY - sz * 1.15f, tipX + sz, tipY + sz * 0.55f)
                    canvas.drawBitmap(splashBmp, null, spriteRect, bitmapPaint)
                    bitmapPaint.alpha = 255
                }
            }

            // Dark-outlined paddle shaft
            strokePaint.color = 0xFF0A1426.toInt()
            strokePaint.strokeWidth = 13f
            canvas.drawLine(anchorX, anchorY, tipX, tipY, strokePaint)
            strokePaint.color = if (surging) 0xFFFACC15.toInt() else 0xFFFDE047.toInt()
            strokePaint.strokeWidth = 7.5f
            canvas.drawLine(anchorX, anchorY, tipX, tipY, strokePaint)

            // Dark-outlined sculpted dihedral paddle blade (fully visible above bottom bezel)
            rect.set(tipX - 24f, tipY - 34f, tipX + 24f, tipY + 26f)
            paint.color = 0xFF0A1426.toInt()
            canvas.drawRoundRect(rect, 13f, 13f, paint)
            rect.inset(3.5f, 3.5f)
            paint.color = if (surging) 0xFFF97316.toInt() else 0xFF06B6D4.toInt()
            canvas.drawRoundRect(rect, 10f, 10f, paint)
            paint.color = Color.argb(180, 224, 242, 254)
            rect.set(tipX - 5f, tipY - 26f, tipX + 5f, tipY + 14f)
            canvas.drawRoundRect(rect, 4f, 4f, paint)
        }

        // Dark-outlined Racing Kayak Bow rolling cleanly with rapids
        canvas.withSave {
            translate(bowX, GameSpace.HEIGHT)
            rotate(logic.boatRoll * 8f)

            path.rewind()
            path.moveTo(-74f, 12f)
            path.quadTo(0f, -124f + waveBob * 0.4f, 74f, 12f)
            path.close()

            strokePaint.color = 0xFF0A1426.toInt()
            strokePaint.strokeWidth = 9f
            drawPath(path, strokePaint)

            paint.color = if (surging) 0xFFF59E0B.toInt() else 0xFF06B6D4.toInt()
            drawPath(path, paint)

            // Center racing hull ridge & coral nose tip
            strokePaint.color = if (surging) 0xFFFEF08A.toInt() else 0xFFF97316.toInt()
            strokePaint.strokeWidth = 7f
            drawLine(0f, -94f + waveBob * 0.4f, 0f, 8f, strokePaint)
            strokePaint.color = Color.argb(190, 255, 255, 255)
            strokePaint.strokeWidth = 3f
            drawLine(-26f, -38f, 26f, -18f, strokePaint)
            drawLine(26f, -38f, -26f, -18f, strokePaint)
        }
    }

    private fun drawRiverDeck(canvas: Canvas) {
        val left = 1408f
        val top = 942f
        val right = 1894f
        val bot = 1054f
        val surging = logic.surgeMs > 0L || feverActive
        val border = if (surging) 0xFFFACC15.toInt() else 0xFF22D3EE.toInt()
        ArcadeArt.drawGlassPill(canvas, left, top, right, bot, 26f, 0xE2071526.toInt(), border, 3f)

        // Left Live Paddle & Heading Dial
        val dialCx = left + 58f
        val dialCy = top + 56f
        val dialR = 38f
        paint.color = 0xFF0B172A.toInt()
        canvas.drawCircle(dialCx, dialCy, dialR, paint)

        // Left & right paddle stroke meter arcs
        strokePaint.strokeWidth = 6f
        strokePaint.color = if (logic.leftPaddleAnim > 0.15f) 0xFFFACC15.toInt() else 0x4438BDF8
        canvas.drawArc(dialCx - dialR + 6f, dialCy - dialR + 6f, dialCx + dialR - 6f, dialCy + dialR - 6f, 130f, 100f, false, strokePaint)
        strokePaint.color = if (logic.rightPaddleAnim > 0.15f) 0xFFFACC15.toInt() else 0x4438BDF8
        canvas.drawArc(dialCx - dialR + 6f, dialCy - dialR + 6f, dialCx + dialR - 6f, dialCy + dialR - 6f, -50f, 100f, false, strokePaint)

        // Center bow heading chevron rotating with boatX
        canvas.withSave {
            translate(dialCx, dialCy)
            rotate(logic.boatX * 38f)
            path.rewind()
            path.moveTo(0f, -15f)
            path.lineTo(-9f, 10f)
            path.lineTo(0f, 4f)
            path.lineTo(9f, 10f)
            path.close()
            paint.color = border
            drawPath(path, paint)
        }

        strokePaint.color = 0xFF93C5FD.toInt()
        strokePaint.strokeWidth = 3f
        canvas.drawCircle(dialCx, dialCy, dialR, strokePaint)

        // Right Telemetry Block
        val tx = left + 108f
        val rx = right - 18f

        drawDisplayText(
            canvas,
            "RIVER DECK",
            tx,
            top + 36f,
            21f,
            border,
            Paint.Align.LEFT,
            outlineWidth = 3.5f,
        )

        val badgeText = when {
            logic.surgeMs > 0L -> "CO-OP SURGE!"
            feverActive -> "RAPIDS ×${logic.streak}"
            else -> "${logic.gatesCleared} GATES"
        }
        val badgeColor = if (surging) 0xFFFACC15.toInt() else 0xFFBAE6FD.toInt()
        drawDisplayText(canvas, badgeText, rx, top + 36f, 19f, badgeColor, Paint.Align.RIGHT, outlineWidth = 3f)

        ArcadeArt.drawOutlinedText(
            canvas,
            "${logic.knotsSpeed} KTS  ·  ${logic.distanceM}M",
            tx,
            top + 68f,
            18f,
            Color.WHITE,
            Paint.Align.LEFT,
            outlineWidth = 3f,
        )

        val secondaryStat = if (playerCount > 1) logic.syncSurges else logic.ringsCleared
        assets.trophy?.let { trophyBmp ->
            spriteRect.set(rx - 54f, top + 47f, rx - 28f, top + 73f)
            canvas.drawBitmap(trophyBmp, null, spriteRect, bitmapPaint)
        }
        ArcadeArt.drawOutlinedText(
            canvas,
            "$secondaryStat",
            rx,
            top + 68f,
            19f,
            0xFFFACC15.toInt(),
            Paint.Align.RIGHT,
            outlineWidth = 3f,
        )

        // Current-Speed / Surge Bar along bottom edge
        val barTop = top + 84f
        val barBot = top + 96f
        paint.color = 0x88030A14.toInt()
        rect.set(tx, barTop, rx, barBot)
        canvas.drawRoundRect(rect, 6f, 6f, paint)
        val fillFrac = (logic.knotsSpeed / 24f).coerceIn(0.20f, 1f)
        paint.color = if (surging) 0xFFFACC15.toInt() else 0xFF22D3EE.toInt()
        rect.set(tx, barTop, tx + (rx - tx) * fillFrac, barBot)
        canvas.drawRoundRect(rect, 6f, 6f, paint)
    }

    private fun drawFallbackRiver(canvas: Canvas, roll: Float) {
        canvas.withSave {
            rotate(roll, CENTER_X, 500f)
            paint.shader = forestFallback
            drawRect(-200f, -200f, GameSpace.WIDTH + 200f, 440f, paint)
            paint.shader = rapidsFallback
            drawRect(-200f, 420f, GameSpace.WIDTH + 200f, GameSpace.HEIGHT + 200f, paint)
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

    companion object {
        const val VIDEO_ASSET = "pov_adventures/river_kayak.mp4"
        private const val CENTER_X = GameSpace.WIDTH / 2f
        private const val TRACKING_GRACE_MS = 1_500L
    }
}
