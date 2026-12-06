package com.activekids.game.motion

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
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
    override val countdownCaption = "Paddle on either side to steer through gates."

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
    private val waterShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(
            0f, 0f, 1f,
            intArrayOf(0x55041B24, Color.TRANSPARENT),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP,
        )
    }
    private val kayakHullShader = LinearGradient(
        -76f, 0f, 76f, 0f,
        intArrayOf(0xFF9A3412.toInt(), 0xFFEA580C.toInt(), 0xFFFB923C.toInt(), 0xFF9A3412.toInt()),
        floatArrayOf(0f, 0.38f, 0.55f, 1f),
        Shader.TileMode.CLAMP,
    )
    private val kayakSurgeShader = LinearGradient(
        -76f, 0f, 76f, 0f,
        intArrayOf(0xFFB45309.toInt(), 0xFFF59E0B.toInt(), 0xFFFEF08A.toInt(), 0xFFB45309.toInt()),
        floatArrayOf(0f, 0.38f, 0.55f, 1f),
        Shader.TileMode.CLAMP,
    )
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
    /** Fruit Punch-style see-through footage under a shaded canyon teal wash, so the skeleton stands out. */
    private val stage = SeeThroughStage(settings.sceneryOpacityPercent, tint = 0x04110E, topAlpha = 0x50, bottomAlpha = 0x90, edgeAlpha = 0x90)
    private val topScrim = LinearGradient(
        0f, 0f, 0f, 155f,
        0x88071324.toInt(), Color.TRANSPARENT, Shader.TileMode.CLAMP,
    )
    private val botScrim = LinearGradient(
        0f, 825f, 0f, GameSpace.HEIGHT,
        Color.TRANSPARENT, 0xA8071324.toInt(), Shader.TileMode.CLAMP,
    )

    override val mistakes get() = logic.collisions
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
                    fx.burst(bowX - 280f, 940f, ParticleStyle.BUBBLE_DROP, 12, 0xCCFFFFFF.toInt(), 280f, 6f, 260L)
                }
                KayakEventType.STROKE_RIGHT -> {
                    cue(SoundFx.Sfx.KAYAK_PADDLE)
                    fx.burst(bowX + 280f, 940f, ParticleStyle.BUBBLE_DROP, 12, 0xCCFFFFFF.toInt(), 280f, 6f, 260L)
                }
                KayakEventType.SYNC_PADDLE -> {
                    cue(SoundFx.Sfx.POWERUP)
                    fx.confettiShower(GameSpace.WIDTH, 16)
                    fx.burst(bowX, 820f, ParticleStyle.SPARKLE, 18, 0xFFFACC15.toInt(), 400f, 14f, 500L)
                    fx.popup("SYNC PADDLE! +${ev.points}", CENTER_X, 330f, 0xFF38BDF8.toInt(), 50f, 920L)
                }
                KayakEventType.RING_CLEARED -> {
                    cue(SoundFx.Sfx.WATER_SPLASH)
                    cue(SoundFx.Sfx.KAYAK_RING)
                    fx.confettiShower(GameSpace.WIDTH, 14)
                    fx.popup("RAPIDS BUOYS! +${ev.points}", CENTER_X, 255f, 0xFFFACC15.toInt(), 54f, 900L)
                }
                KayakEventType.GATE_CLEARED -> {
                    cue(SoundFx.Sfx.CLEAR)
                    fx.burst(bowX, 540f, ParticleStyle.SPARKLE, 14, 0xFF4ADE80.toInt(), 280f, 11f, 440L)
                    fx.popup("GATE! +${ev.points}", CENTER_X, 255f, 0xFF4ADE80.toInt(), 50f, 820L)
                }
                KayakEventType.BOULDER_HIT -> {
                    cue(SoundFx.Sfx.KAYAK_BOULDER)
                    fx.shake(18f, 300L)
                    fx.flash(0xFFEF4444.toInt(), 65, 220L)
                    fx.popup("ROCK STRIKE!", CENTER_X, 275f, 0xFFFCA5A5.toInt(), 54f, 1_050L)
                }
                KayakEventType.STREAK_MILESTONE -> {
                    cue(SoundFx.Sfx.FEVER)
                    fx.confettiShower(GameSpace.WIDTH, 20)
                    fx.popup("WHITEWATER ×${ev.streak}!", CENTER_X, 680f, 0xFFFFD166.toInt(), 48f, 1_050L)
                }
                KayakEventType.HEART_RECOVERED -> {
                    cue(SoundFx.Sfx.POWERUP)
                    fx.popup("STEADY CREW!", 1560f, 175f, 0xFF4ADE80.toInt(), 44f, 1_200L)
                }
            }
        }
        return gained > 0
    }

    override fun drawPlay(canvas: Canvas) {
        val waveBob = sin(logic.elapsedMs / 240f) * 8f
        val roll = -logic.boatRoll * 4.5f
        val zoom = if (logic.surgeMs > 0L) 1.045f else 1f
        stage.scenery(canvas) {
            val drawn = videoPlayer?.drawFrame(
                canvas, videoDest, bitmapPaint, tiltDegrees = roll, zoom = zoom, offsetY = waveBob,
            ) == true
            if (!drawn) {
                drawFallbackRiver(canvas, roll)
            }
        }
        stage.shade(canvas)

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
        paint.shader = botScrim
        canvas.drawRect(0f, 825f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        paint.shader = null

        // Edge-only surge & rock hit vignettes keeping real POV canyon rapids razor clear
        if (logic.surgeMs > 0L) {
            val a = ((logic.surgeMs / 1_200f) * 70f).toInt().coerceIn(0, 70)
            strokePaint.color = Color.argb(a, 56, 189, 248)
            strokePaint.strokeWidth = 22f
            rect.set(11f, 11f, GameSpace.WIDTH - 11f, GameSpace.HEIGHT - 11f)
            canvas.drawRect(rect, strokePaint)
        }
        if (logic.rockFlashMs > 0L) {
            val a = ((logic.rockFlashMs / 450f) * 115f).toInt().coerceIn(0, 115)
            strokePaint.color = Color.argb(a, 239, 68, 68)
            strokePaint.strokeWidth = 28f
            rect.set(14f, 14f, GameSpace.WIDTH - 14f, GameSpace.HEIGHT - 14f)
            canvas.drawRect(rect, strokePaint)
        }
    }

    private fun drawRiverFeatures(canvas: Canvas) {
        for (item in logic.features.sortedBy { it.progress }) {
            val p = item.progress.coerceIn(0f, 1f)
            val depth = 0.20f + 0.80f * (p * p)
            val sx = CENTER_X + (item.x - logic.boatX * 0.42f) * 650f * depth
            val sy = 440f + depth * 450f
            val alpha = (155 + (p * 100).toInt()).coerceIn(155, 255)

            when (item.kind) {
                KayakFeatureKind.SLALOM_GATE -> {
                    val halfW = 54f + 140f * depth
                    val poleH = 48f + 135f * depth
                    val topY = sy - poleH

                    // Subtle vertical pole reflections & whitewater foam ripples where poles hover over rapids
                    strokePaint.color = Color.argb((alpha * 0.42f).toInt(), 224, 242, 254)
                    strokePaint.strokeWidth = 2.2f + 2f * depth
                    canvas.drawOval(sx - halfW - 15f * depth, sy - 5f * depth, sx - halfW + 15f * depth, sy + 7f * depth, strokePaint)
                    canvas.drawOval(sx + halfW - 15f * depth, sy - 5f * depth, sx + halfW + 15f * depth, sy + 7f * depth, strokePaint)

                    // Overhead catenary galvanized steel suspension wire
                    path.rewind()
                    path.moveTo(sx - halfW - 22f, topY - 4f * depth)
                    path.quadTo(sx, topY + 6f * depth, sx + halfW + 22f, topY - 4f * depth)
                    strokePaint.color = Color.argb((alpha * 0.45f).toInt(), 15, 23, 42)
                    strokePaint.strokeWidth = 3.5f + 2f * depth
                    canvas.drawPath(path, strokePaint)
                    strokePaint.color = Color.argb((alpha * 0.85f).toInt(), 203, 213, 225)
                    strokePaint.strokeWidth = 1.8f + 1.4f * depth
                    canvas.drawPath(path, strokePaint)

                    // Cylindrical shaded Olympic green/white fiberglass slalom poles
                    val poleW = 4.5f + 6.5f * depth
                    for (side in -1..1 step 2) {
                        val px = sx + side * halfW
                        // Water reflection beneath tip
                        strokePaint.color = Color.argb((alpha * 0.24f).toInt(), 22, 163, 74)
                        strokePaint.strokeWidth = poleW * 0.9f
                        canvas.drawLine(px, sy + 2f, px, sy + 22f * depth, strokePaint)

                        // Dark emerald shaded edge
                        strokePaint.color = Color.argb(alpha, 20, 83, 45)
                        strokePaint.strokeWidth = poleW
                        canvas.drawLine(px + 1.5f * depth, topY, px + 1.5f * depth, sy, strokePaint)

                        // Matte Olympic green fiberglass core
                        strokePaint.color = Color.argb(alpha, 22, 163, 74)
                        strokePaint.strokeWidth = poleW * 0.88f
                        canvas.drawLine(px, topY, px, sy, strokePaint)

                        // Matte white center international gate band
                        strokePaint.color = Color.argb(alpha, 241, 245, 249)
                        strokePaint.strokeWidth = poleW * 0.90f
                        canvas.drawLine(px, topY + poleH * 0.34f, px, topY + poleH * 0.64f, strokePaint)

                        // Thin sunlit specular highlight
                        strokePaint.color = Color.argb((alpha * 0.50f).toInt(), 187, 247, 208)
                        strokePaint.strokeWidth = 1.4f + depth
                        canvas.drawLine(px - poleW * 0.25f, topY, px - poleW * 0.25f, sy, strokePaint)
                    }
                }
                KayakFeatureKind.RAPIDS_RING -> {
                    val halfW = 58f + 130f * depth
                    val buoyW = 7f + 13f * depth
                    val buoyH = 18f + 42f * depth
                    val bob = sin(logic.elapsedMs * 0.005f + item.id) * 3f * depth
                    val topY = sy - buoyH + bob

                    // Translucent sunlit current guide arch curving between left & right marker buoys
                    path.rewind()
                    path.moveTo(sx - halfW, topY + 6f * depth)
                    path.quadTo(sx, topY - (34f + 74f * depth), sx + halfW, topY + 6f * depth)
                    strokePaint.color = Color.argb((alpha * 0.22f).toInt(), 250, 204, 21)
                    strokePaint.strokeWidth = 9f + 8f * depth
                    canvas.drawPath(path, strokePaint)
                    strokePaint.color = Color.argb((alpha * 0.72f).toInt(), 254, 243, 199)
                    strokePaint.strokeWidth = 2.8f + 3.5f * depth
                    canvas.drawPath(path, strokePaint)

                    // Left & right physical floating river-course marker buoys
                    for (side in -1..1 step 2) {
                        val bx = sx + side * halfW
                        val by = sy + bob
                        // Water shadow + foam collar around buoy base
                        canvas.withSave {
                            translate(bx, by + 3f * depth)
                            scale(buoyW * 1.45f, buoyW * 0.55f)
                            waterShadowPaint.alpha = (alpha * 0.65f).toInt()
                            drawCircle(0f, 0f, 1f, waterShadowPaint)
                        }
                        strokePaint.color = Color.argb((alpha * 0.62f).toInt(), 224, 242, 254)
                        strokePaint.strokeWidth = 2.2f + 2f * depth
                        canvas.drawArc(bx - buoyW * 1.3f, by - buoyW * 0.3f, bx + buoyW * 1.3f, by + buoyW * 0.5f, 10f, 160f, false, strokePaint)

                        // Buoy body (warm amber-orange shaded cylinder)
                        rect.set(bx - buoyW, topY, bx + buoyW, by)
                        paint.color = Color.argb(alpha, 154, 52, 18)
                        canvas.drawRoundRect(rect, buoyW * 0.65f, buoyW * 0.65f, paint)
                        rect.set(bx - buoyW * 0.88f, topY, bx + buoyW * 0.65f, by)
                        paint.color = Color.argb(alpha, 234, 88, 12)
                        canvas.drawRoundRect(rect, buoyW * 0.60f, buoyW * 0.60f, paint)

                        // Reflective matte white marine stripe around middle
                        rect.set(bx - buoyW * 0.96f, topY + buoyH * 0.36f, bx + buoyW * 0.96f, topY + buoyH * 0.56f)
                        paint.color = Color.argb(alpha, 241, 245, 249)
                        canvas.drawRoundRect(rect, 3f, 3f, paint)
                    }
                }
                KayakFeatureKind.RIVER_BOULDER -> {
                    val r = 28f + 80f * depth
                    val isBoulder = item.id % 2 == 0
                    val halfFootprint = if (isBoulder) r * 1.04f else r * 1.32f
                    val baseY = if (isBoulder) sy + r * 0.06f else sy - r * 0.02f

                    // Soft underwater dark-teal shadow beneath rock / driftwood
                    canvas.withSave {
                        translate(sx, baseY + r * 0.06f)
                        scale(halfFootprint * 1.02f, r * 0.32f)
                        waterShadowPaint.alpha = alpha
                        drawCircle(0f, 0f, 1f, waterShadowPaint)
                    }

                    // Soft organic whitewater foam clusters breaking around waterline
                    paint.color = Color.argb((alpha * 0.34f).toInt(), 224, 242, 254)
                    canvas.drawOval(sx - halfFootprint * 1.05f, baseY - r * 0.08f, sx + halfFootprint * 1.05f, baseY + r * 0.22f, paint)
                    paint.color = Color.argb((alpha * 0.42f).toInt(), 255, 255, 255)
                    canvas.drawOval(sx - halfFootprint * 0.85f, baseY + r * 0.02f, sx - halfFootprint * 0.18f, baseY + r * 0.18f, paint)
                    canvas.drawOval(sx + halfFootprint * 0.18f, baseY + r * 0.02f, sx + halfFootprint * 0.85f, baseY + r * 0.18f, paint)

                    val obstacleBmp = if (isBoulder) assets.realBoulder ?: assets.rock else assets.realDriftwood ?: assets.wood
                    if (obstacleBmp != null) {
                        bitmapPaint.alpha = alpha
                        if (isBoulder) {
                            val hs = r * 1.04f
                            spriteRect.set(sx - hs, sy - hs * 1.38f, sx + hs, sy + hs * 0.24f)
                        } else {
                            // Keep 1:1 square aspect of 384x384 driftwood sprite so log thickness stays natural
                            val hs = r * 1.28f
                            val cy = sy - r * 0.40f
                            spriteRect.set(sx - hs, cy - hs, sx + hs, cy + hs)
                        }
                        canvas.drawBitmap(obstacleBmp, null, spriteRect, bitmapPaint)
                        bitmapPaint.alpha = 255
                    } else {
                        paint.color = Color.argb(alpha, 71, 85, 105)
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

        // Subtle curved bow spray wisps breaking softly off cockpit waterline
        strokePaint.color = if (surging) 0x77FEF08A else 0x66E0F2FE
        strokePaint.strokeWidth = if (surging) 5f else 3.5f
        path.rewind()
        path.moveTo(bowX - 28f, bowY - 56f)
        path.quadTo(bowX - 72f, bowY - 26f, bowX - 108f, GameSpace.HEIGHT)
        path.moveTo(bowX + 28f, bowY - 56f)
        path.quadTo(bowX + 72f, bowY - 26f, bowX + 108f, GameSpace.HEIGHT)
        canvas.drawPath(path, strokePaint)

        // Realistic matte carbon shafts & contoured asymmetric fiberglass dihedral paddles
        for (side in -1..1 step 2) {
            val anim = if (side < 0) logic.leftPaddleAnim else logic.rightPaddleAnim
            val anchorX = bowX + side * 145f
            val anchorY = bowY - 180f - anim * 42f
            val tipX = bowX + side * (225f - anim * 48f)
            val tipY = 992f + anim * 38f

            if (anim > 0.14f) {
                val sz = 34f + anim * 42f
                val splashBmp = assets.fxSplash
                if (splashBmp != null) {
                    bitmapPaint.alpha = (anim * 215f).toInt().coerceIn(0, 220)
                    spriteRect.set(tipX - sz, tipY - sz * 1.15f, tipX + sz, tipY + sz * 0.55f)
                    canvas.drawBitmap(splashBmp, null, spriteRect, bitmapPaint)
                    bitmapPaint.alpha = 255
                }
            }

            // Soft drop shadow beneath paddle shaft (no cartoon comic outline)
            strokePaint.color = 0x38041520
            strokePaint.strokeWidth = 10f
            canvas.drawLine(anchorX, anchorY + 4f, tipX, tipY + 4f, strokePaint)

            // Matte carbon paddle shaft
            strokePaint.color = 0xFF1E293B.toInt()
            strokePaint.strokeWidth = 9f
            canvas.drawLine(anchorX, anchorY, tipX, tipY, strokePaint)

            // Subtle slate specular highlight along carbon shaft
            strokePaint.color = 0x55CBD5E1
            strokePaint.strokeWidth = 2.2f
            canvas.drawLine(anchorX - 1.5f, anchorY - 1f, tipX - 1.5f, tipY - 1f, strokePaint)

            // Subtle amber/orange drip-ring grip collar on shaft
            val midX = (anchorX + tipX) * 0.5f
            val midY = (anchorY + tipY) * 0.5f
            strokePaint.color = 0xFFEA580C.toInt()
            strokePaint.strokeWidth = 10.5f
            canvas.drawLine(midX - (tipX - anchorX) * 0.04f, midY - (tipY - anchorY) * 0.04f, midX + (tipX - anchorX) * 0.04f, midY + (tipY - anchorY) * 0.04f, strokePaint)

            // Contoured asymmetric fiberglass dihedral paddle blade
            canvas.withSave {
                translate(tipX, tipY)
                rotate(side * 12f - anim * side * 14f)
                path.rewind()
                path.moveTo(-16f, -34f)
                path.quadTo(0f, -42f, 18f, -30f)
                path.quadTo(24f, 0f, 16f, 26f)
                path.quadTo(0f, 34f, -18f, 24f)
                path.quadTo(-23f, -2f, -16f, -34f)
                path.close()

                paint.color = if (surging) 0xFFD97706.toInt() else 0xFF0E7490.toInt()
                drawPath(path, paint)

                // Matte shaded outer blade bevel & central dihedral spine
                strokePaint.color = 0x550F172A
                strokePaint.strokeWidth = 2.5f
                drawPath(path, strokePaint)
                strokePaint.color = 0x88E2E8F0.toInt()
                strokePaint.strokeWidth = 2.4f
                drawLine(0f, -32f, 0f, 24f, strokePaint)
            }
        }

        // Photorealistically shaded rotomolded composite whitewater kayak bow
        canvas.withSave {
            translate(bowX, GameSpace.HEIGHT)
            rotate(logic.boatRoll * 8f)

            path.rewind()
            path.moveTo(-76f, 12f)
            path.quadTo(0f, -126f + waveBob * 0.4f, 76f, 12f)
            path.close()

            // Soft waterline hull shadow
            withSave {
                translate(0f, 5f)
                paint.color = 0x44031520
                drawPath(path, paint)
            }

            paint.shader = if (surging) kayakSurgeShader else kayakHullShader
            drawPath(path, paint)
            paint.shader = null

            // Wet crown sunlight specular ridge reflection
            strokePaint.color = 0x66FFFFFF
            strokePaint.strokeWidth = 4f
            drawLine(0f, -98f + waveBob * 0.4f, 0f, 8f, strokePaint)

            // Charcoal matte bow grab-handle loop & crossed deck bungee cords
            strokePaint.color = 0xAA0F172A.toInt()
            strokePaint.strokeWidth = 4f
            drawArc(-14f, -110f + waveBob * 0.4f, 14f, -88f + waveBob * 0.4f, 180f, 180f, false, strokePaint)

            strokePaint.color = 0xBB1E293B.toInt()
            strokePaint.strokeWidth = 3f
            drawLine(-28f, -44f, 28f, -20f, strokePaint)
            drawLine(28f, -44f, -28f, -20f, strokePaint)
        }
    }

    private fun drawRiverDeck(canvas: Canvas) {
        val left = 1408f
        val top = 942f
        val right = 1894f
        val bot = 1054f
        val surging = logic.surgeMs > 0L || feverActive
        val border = if (surging) 0xFFFACC15.toInt() else 0xFF22D3EE.toInt()
        ArcadeArt.drawGlassPill(canvas, left, top, right, bot, 26f, 0xCC0A1526.toInt(), border, 2.5f)

        val dialCx = left + 58f
        val dialCy = top + 56f
        val dialR = 38f
        paint.color = 0xAA0B172A.toInt()
        canvas.drawCircle(dialCx, dialCy, dialR, paint)

        strokePaint.strokeWidth = 5.5f
        strokePaint.color = if (logic.leftPaddleAnim > 0.15f) 0xFFFACC15.toInt() else 0x4438BDF8
        canvas.drawArc(dialCx - dialR + 6f, dialCy - dialR + 6f, dialCx + dialR - 6f, dialCy + dialR - 6f, 130f, 100f, false, strokePaint)
        strokePaint.color = if (logic.rightPaddleAnim > 0.15f) 0xFFFACC15.toInt() else 0x4438BDF8
        canvas.drawArc(dialCx - dialR + 6f, dialCy - dialR + 6f, dialCx + dialR - 6f, dialCy + dialR - 6f, -50f, 100f, false, strokePaint)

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

        strokePaint.color = ColorUtils.setAlphaComponent(0xFF93C5FD.toInt(), 170)
        strokePaint.strokeWidth = 2f
        canvas.drawCircle(dialCx, dialCy, dialR, strokePaint)

        val tx = left + 108f
        val rx = right - 18f

        ArcadeArt.drawOutlinedText(
            canvas,
            "RIVER DECK",
            tx,
            top + 36f,
            21f,
            border,
            Paint.Align.LEFT,
            outlineWidth = 3f,
        )

        val badgeText = when {
            logic.surgeMs > 0L -> "CO-OP SURGE!"
            feverActive -> "RAPIDS ×${logic.streak}"
            else -> "${logic.gatesCleared} GATES"
        }
        val badgeColor = if (surging) 0xFFFACC15.toInt() else 0xFFBAE6FD.toInt()
        ArcadeArt.drawOutlinedText(canvas, badgeText, rx, top + 36f, 19f, badgeColor, Paint.Align.RIGHT, outlineWidth = 3f)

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

        val statLabel = if (playerCount > 1) "SYNC ${logic.syncSurges}" else "BUOYS ${logic.ringsCleared}"
        ArcadeArt.drawOutlinedText(
            canvas,
            statLabel,
            rx,
            top + 68f,
            18f,
            0xFFFACC15.toInt(),
            Paint.Align.RIGHT,
            outlineWidth = 3f,
        )

        val barTop = top + 84f
        val barBot = top + 96f
        paint.color = 0x77030A14
        rect.set(tx, barTop, rx, barBot)
        canvas.drawRoundRect(rect, 6f, 6f, paint)
        val fillFrac = (logic.knotsSpeed / 24f).coerceIn(0.20f, 1f)
        paint.color = border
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

    companion object {
        const val VIDEO_ASSET = "pov_adventures/river_kayak.mp4"
        private const val CENTER_X = GameSpace.WIDTH / 2f
        private const val TRACKING_GRACE_MS = 1_500L
    }
}
