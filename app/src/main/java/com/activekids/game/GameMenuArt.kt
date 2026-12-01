package com.activekids.game

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.os.SystemClock
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withSave
import com.activekids.game.motion.AlpineSkiAssets
import com.activekids.game.motion.AnimalSafariAssets
import com.activekids.game.motion.BalloonVolleyAssets
import com.activekids.game.motion.CoasterRushAssets
import com.activekids.game.motion.DinoStompAssets
import com.activekids.game.motion.FloorIsLavaAssets
import com.activekids.game.motion.FruitPunchAssets
import com.activekids.game.motion.MeteorShieldAssets
import com.activekids.game.motion.ReefDiveAssets
import com.activekids.game.motion.RiverKayakAssets
import com.activekids.game.motion.SkyGliderAssets
import com.activekids.game.motion.SoccerGoalieAssets
import com.activekids.game.motion.TaekwondoDojoAssets
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Vector emblem artwork for each game card in the console hub carousel. */
internal object GameMenuArt {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fruitSplatFilter = PorterDuffColorFilter(0xFFEF4444.toInt(), PorterDuff.Mode.SRC_IN)
    private val rect = RectF()
    private val spriteRect = RectF()
    private val path = Path()

    fun drawEmblem(canvas: Canvas, kind: GameKind, cx: Float, cy: Float, radius: Float, context: Context? = null) {
        val t = (SystemClock.uptimeMillis() % 4000L) / 4000f
        val bob = sin(t * 2f * PI.toFloat()) * radius * 0.05f

        // Emblem glow medallion
        fill.color = ColorUtils.setAlphaComponent(kind.accentColor, 42)
        canvas.drawCircle(cx, cy, radius * 1.06f, fill)
        fill.color = 0xEE101C34.toInt()
        canvas.drawCircle(cx, cy, radius * 0.94f, fill)
        stroke.color = ColorUtils.setAlphaComponent(kind.accentColor, 180)
        stroke.strokeWidth = 5f
        canvas.drawCircle(cx, cy, radius * 0.94f, stroke)

        when (kind) {
            GameKind.BUBBLE_POP -> {
                drawBubble(canvas, cx - radius * 0.25f, cy - radius * 0.1f + bob, radius * 0.42f, 0xFF56CCF2.toInt())
                drawBubble(canvas, cx + radius * 0.34f, cy + radius * 0.25f - bob, radius * 0.27f, 0xFFF472B6.toInt())
                drawBubble(canvas, cx + radius * 0.26f, cy - radius * 0.38f + bob * 0.7f, radius * 0.22f, 0xFFFFD166.toInt())
            }
            GameKind.STAR_REACH -> {
                stroke.color = 0xAA60A5FA.toInt()
                stroke.strokeWidth = 5f
                canvas.drawLine(cx - radius * 0.42f, cy + radius * 0.2f, cx, cy - radius * 0.25f, stroke)
                canvas.drawLine(cx, cy - radius * 0.25f, cx + radius * 0.42f, cy + radius * 0.1f, stroke)
                ArcadeArt.drawStar(canvas, cx, cy - radius * 0.16f + bob, radius * 0.44f, radius * 0.2f, 0xFFFFD166.toInt(), Color.WHITE, 4f, t * 25f)
                ArcadeArt.drawStar(canvas, cx - radius * 0.42f, cy + radius * 0.2f, radius * 0.2f, radius * 0.09f, 0xFF38BDF8.toInt())
                ArcadeArt.drawStar(canvas, cx + radius * 0.42f, cy + radius * 0.1f, radius * 0.2f, radius * 0.09f, 0xFFF472B6.toInt())
            }
            GameKind.POSE_MATCH -> {
                stroke.color = 0x5534D399.toInt()
                stroke.strokeWidth = 4f
                canvas.drawCircle(cx, cy, radius * 0.65f, stroke)
                stroke.color = 0xFF34D399.toInt()
                stroke.strokeWidth = 12f
                // Warrior-like pose icon
                fill.color = 0xFF99F6E4.toInt()
                canvas.drawCircle(cx, cy - radius * 0.42f, radius * 0.13f, fill)
                canvas.drawLine(cx, cy - radius * 0.28f, cx, cy + radius * 0.1f, stroke)
                canvas.drawLine(cx - radius * 0.5f, cy - radius * 0.2f, cx + radius * 0.5f, cy - radius * 0.2f, stroke)
                canvas.drawLine(cx, cy + radius * 0.1f, cx - radius * 0.35f, cy + radius * 0.25f, stroke)
                canvas.drawLine(cx - radius * 0.35f, cy + radius * 0.25f, cx - radius * 0.36f, cy + radius * 0.54f, stroke)
                canvas.drawLine(cx, cy + radius * 0.1f, cx + radius * 0.38f, cy + radius * 0.52f, stroke)
            }
            GameKind.TRAIL_DASH -> {
                path.rewind()
                path.moveTo(cx - radius * 0.62f, cy + radius * 0.56f)
                path.lineTo(cx - radius * 0.20f, cy - radius * 0.25f)
                path.lineTo(cx + radius * 0.20f, cy - radius * 0.25f)
                path.lineTo(cx + radius * 0.62f, cy + radius * 0.56f)
                path.close()
                fill.color = 0xFF1E3A5F.toInt()
                canvas.drawPath(path, fill)
                // Checkered racing edge stripes
                fill.color = 0xFFEF4444.toInt()
                canvas.drawRect(cx - radius * 0.50f, cy + radius * 0.34f, cx - radius * 0.36f, cy + radius * 0.52f, fill)
                canvas.drawRect(cx + radius * 0.36f, cy + radius * 0.34f, cx + radius * 0.50f, cy + radius * 0.52f, fill)
                // Cobalt speedster ball / runner crest
                fill.color = 0xFF2563EB.toInt()
                canvas.drawCircle(cx - radius * 0.08f, cy + radius * 0.04f + bob, radius * 0.28f, fill)
                stroke.color = 0xFF38BDF8.toInt()
                stroke.strokeWidth = 5f
                canvas.drawCircle(cx - radius * 0.08f, cy + radius * 0.04f + bob, radius * 0.34f, stroke)
                // Spinning golden ring
                stroke.color = 0xFFFFD166.toInt()
                stroke.strokeWidth = 6f
                canvas.drawCircle(cx + radius * 0.36f, cy - radius * 0.22f - bob * 0.8f, radius * 0.16f, stroke)
            }
            GameKind.HORSE_JUMP -> {
                // Green meadow hill + cross-country timber fence + white horse ears leaping
                fill.color = 0xFF15803D.toInt()
                rect.set(cx - radius * 0.72f, cy + radius * 0.08f, cx + radius * 0.72f, cy + radius * 0.68f)
                canvas.drawArc(rect, 180f, 180f, true, fill)

                // Cross-country wooden oxer fence
                fill.color = 0xFF7C3F1D.toInt()
                rect.set(cx - radius * 0.56f, cy - radius * 0.02f, cx + radius * 0.56f, cy + radius * 0.24f)
                canvas.drawRoundRect(rect, 8f, 8f, fill)
                fill.color = 0xFFE2E8F0.toInt()
                rect.set(cx - radius * 0.52f, cy + radius * 0.03f, cx + radius * 0.52f, cy + radius * 0.11f)
                canvas.drawRect(rect, fill)

                // Red & white eventing fence flags
                stroke.color = 0xFFCBD5E1.toInt()
                stroke.strokeWidth = 4f
                canvas.drawLine(cx - radius * 0.52f, cy + radius * 0.24f, cx - radius * 0.52f, cy - radius * 0.34f, stroke)
                canvas.drawLine(cx + radius * 0.52f, cy + radius * 0.24f, cx + radius * 0.52f, cy - radius * 0.34f, stroke)
                fill.color = 0xFFEF4444.toInt()
                path.rewind()
                path.moveTo(cx + radius * 0.52f, cy - radius * 0.34f)
                path.lineTo(cx + radius * 0.72f, cy - radius * 0.25f)
                path.lineTo(cx + radius * 0.52f, cy - radius * 0.16f)
                path.close()
                canvas.drawPath(path, fill)

                // First-person white horse neck, mane & pointed ears leaping
                val hy = cy + bob * 1.1f
                fill.color = 0xFFF1F5F9.toInt()
                path.rewind()
                path.moveTo(cx - radius * 0.26f, cy + radius * 0.62f)
                path.quadTo(cx - radius * 0.20f, hy - radius * 0.08f, cx, hy - radius * 0.18f)
                path.quadTo(cx + radius * 0.20f, hy - radius * 0.08f, cx + radius * 0.26f, cy + radius * 0.62f)
                path.close()
                canvas.drawPath(path, fill)
                for (side in -1..1 step 2) {
                    val ex = cx + side * radius * 0.14f
                    path.rewind()
                    path.moveTo(ex - radius * 0.06f, hy - radius * 0.10f)
                    path.lineTo(ex + side * radius * 0.03f, hy - radius * 0.42f)
                    path.lineTo(ex + radius * 0.06f, hy - radius * 0.10f)
                    path.close()
                    canvas.drawPath(path, fill)
                }
                stroke.color = 0xFF334155.toInt()
                stroke.strokeWidth = 5f
                canvas.drawLine(cx - radius * 0.13f, hy - radius * 0.02f, cx + radius * 0.13f, hy - radius * 0.02f, stroke)
                ArcadeArt.drawStar(canvas, cx - radius * 0.38f, cy - radius * 0.32f - bob * 0.5f, radius * 0.13f, radius * 0.06f, 0xFFFFD166.toInt())
            }
            GameKind.SKY_GLIDER -> {
                val skyAssets = SkyGliderAssets.load(context)
                // Fjord water arc + 3D clouds/sun + golden flight portal + gliding kite/wing
                fill.color = 0xFF0284C7.toInt()
                rect.set(cx - radius * 0.72f, cy + radius * 0.16f, cx + radius * 0.72f, cy + radius * 0.72f)
                canvas.drawArc(rect, 180f, 180f, true, fill)

                skyAssets.sun?.let { sunBmp ->
                    spriteRect.set(cx + radius * 0.24f, cy - radius * 0.70f, cx + radius * 0.74f, cy - radius * 0.20f)
                    canvas.drawBitmap(sunBmp, null, spriteRect, bitmapPaint)
                }
                skyAssets.cloud?.let { cloudBmp ->
                    spriteRect.set(cx - radius * 0.78f, cy - radius * 0.56f - bob * 0.4f, cx - radius * 0.14f, cy + radius * 0.08f - bob * 0.4f)
                    canvas.drawBitmap(cloudBmp, null, spriteRect, bitmapPaint)
                }

                // Glowing sky ring portal
                stroke.color = 0x9907162B.toInt()
                stroke.strokeWidth = 13f
                canvas.drawCircle(cx, cy - radius * 0.12f + bob * 0.4f, radius * 0.36f, stroke)
                stroke.color = 0xFFFACC15.toInt()
                stroke.strokeWidth = 7f
                canvas.drawCircle(cx, cy - radius * 0.12f + bob * 0.4f, radius * 0.36f, stroke)

                val wingBmp = skyAssets.wing
                val kiteBmp = skyAssets.kite
                if (kiteBmp != null && wingBmp != null) {
                    canvas.withSave {
                        translate(cx + radius * 0.12f, cy - radius * 0.02f - bob * 0.6f)
                        rotate(-14f)
                        spriteRect.set(-radius * 0.38f, -radius * 0.38f, radius * 0.38f, radius * 0.38f)
                        drawBitmap(kiteBmp, null, spriteRect, bitmapPaint)
                    }
                    canvas.withSave {
                        translate(cx - radius * 0.36f, cy + radius * 0.22f + bob * 0.5f)
                        rotate(-18f)
                        spriteRect.set(-radius * 0.30f, -radius * 0.30f, radius * 0.30f, radius * 0.30f)
                        drawBitmap(wingBmp, null, spriteRect, bitmapPaint)
                    }
                } else {
                    stroke.color = 0xFFBAE6FD.toInt()
                    stroke.strokeWidth = 8f
                    canvas.drawLine(cx - radius * 0.54f, cy + radius * 0.06f - bob, cx, cy - radius * 0.08f - bob, stroke)
                    canvas.drawLine(cx, cy - radius * 0.08f - bob, cx + radius * 0.54f, cy + radius * 0.06f - bob, stroke)
                }
            }
            GameKind.ALPINE_SKI -> {
                val skiAssets = AlpineSkiAssets.load(context)
                val mountainBmp = skiAssets.mountain
                val skisBmp = skiAssets.skis
                if (mountainBmp != null && skisBmp != null) {
                    // Snow-capped peak + pine tree + slalom flag + carving 3D skis
                    spriteRect.set(cx - radius * 0.56f, cy - radius * 0.68f, cx + radius * 0.52f, cy + radius * 0.40f)
                    canvas.drawBitmap(mountainBmp, null, spriteRect, bitmapPaint)

                    skiAssets.pineTree?.let { treeBmp ->
                        spriteRect.set(cx - radius * 0.80f, cy - radius * 0.14f, cx - radius * 0.22f, cy + radius * 0.48f)
                        canvas.drawBitmap(treeBmp, null, spriteRect, bitmapPaint)
                    }
                    skiAssets.snowflake?.let { flakeBmp ->
                        spriteRect.set(cx + radius * 0.30f, cy - radius * 0.72f - bob * 0.4f, cx + radius * 0.72f, cy - radius * 0.30f - bob * 0.4f)
                        canvas.drawBitmap(flakeBmp, null, spriteRect, bitmapPaint)
                    }
                    skiAssets.flag?.let { flagBmp ->
                        spriteRect.set(cx + radius * 0.22f, cy - radius * 0.08f, cx + radius * 0.68f, cy + radius * 0.38f)
                        canvas.drawBitmap(flagBmp, null, spriteRect, bitmapPaint)
                    }
                    // Foreground snow bank arc
                    fill.color = 0xFFE0F2FE.toInt()
                    rect.set(cx - radius * 0.72f, cy + radius * 0.18f, cx + radius * 0.72f, cy + radius * 0.74f)
                    canvas.drawArc(rect, 180f, 180f, true, fill)

                    canvas.withSave {
                        translate(cx, cy + radius * 0.16f + bob * 0.6f)
                        rotate(-8f)
                        spriteRect.set(-radius * 0.40f, -radius * 0.40f, radius * 0.40f, radius * 0.40f)
                        drawBitmap(skisBmp, null, spriteRect, bitmapPaint)
                    }
                } else {
                    fill.color = 0xFFE0F2FE.toInt()
                    path.rewind()
                    path.moveTo(cx - radius * 0.68f, cy + radius * 0.45f)
                    path.lineTo(cx - radius * 0.18f, cy - radius * 0.36f)
                    path.lineTo(cx + radius * 0.12f, cy + radius * 0.05f)
                    path.lineTo(cx + radius * 0.36f, cy - radius * 0.25f)
                    path.lineTo(cx + radius * 0.68f, cy + radius * 0.45f)
                    path.close()
                    canvas.drawPath(path, fill)
                    stroke.color = 0xFFEF4444.toInt()
                    stroke.strokeWidth = 6f
                    canvas.drawLine(cx - radius * 0.44f, cy + radius * 0.34f, cx - radius * 0.44f, cy - radius * 0.12f, stroke)
                    stroke.color = 0xFF3B82F6.toInt()
                    stroke.strokeWidth = 9f
                    canvas.drawLine(cx - radius * 0.12f, cy + radius * 0.56f, cx + radius * 0.14f, cy + radius * 0.12f + bob, stroke)
                    canvas.drawLine(cx + radius * 0.08f, cy + radius * 0.58f, cx + radius * 0.34f, cy + radius * 0.14f + bob, stroke)
                }
            }
            GameKind.RIVER_KAYAK -> {
                val riverAssets = RiverKayakAssets.load(context)
                val canoeBmp = riverAssets.canoe
                val waveBmp = riverAssets.wave
                if (canoeBmp != null && waveBmp != null) {
                    riverAssets.pine?.let { pineBmp ->
                        spriteRect.set(cx - radius * 0.78f, cy - radius * 0.68f, cx - radius * 0.22f, cy - radius * 0.12f)
                        canvas.drawBitmap(pineBmp, null, spriteRect, bitmapPaint)
                    }
                    // Glowing golden rapids ring behind kayak
                    stroke.color = 0x9907162B.toInt()
                    stroke.strokeWidth = 12f
                    canvas.drawCircle(cx + radius * 0.20f, cy - radius * 0.26f, radius * 0.30f, stroke)
                    stroke.color = 0xFFFACC15.toInt()
                    stroke.strokeWidth = 6f
                    canvas.drawCircle(cx + radius * 0.20f, cy - radius * 0.26f, radius * 0.30f, stroke)

                    spriteRect.set(cx - radius * 0.68f, cy - radius * 0.12f, cx + radius * 0.04f, cy + radius * 0.54f)
                    canvas.drawBitmap(waveBmp, null, spriteRect, bitmapPaint)

                    canvas.withSave {
                        translate(cx + radius * 0.06f, cy + radius * 0.18f + bob * 0.6f)
                        rotate(-8f)
                        spriteRect.set(-radius * 0.50f, -radius * 0.50f, radius * 0.50f, radius * 0.50f)
                        drawBitmap(canoeBmp, null, spriteRect, bitmapPaint)
                    }
                } else {
                    stroke.color = 0xFF38BDF8.toInt()
                    stroke.strokeWidth = 6f
                    canvas.drawArc(cx - radius * 0.62f, cy - radius * 0.05f, cx - radius * 0.05f, cy + radius * 0.35f, 180f, 180f, false, stroke)
                    canvas.drawArc(cx + radius * 0.05f, cy - radius * 0.05f, cx + radius * 0.62f, cy + radius * 0.35f, 180f, 180f, false, stroke)
                    fill.color = 0xFF22D3EE.toInt()
                    path.rewind()
                    path.moveTo(cx - radius * 0.24f, cy + radius * 0.56f)
                    path.quadTo(cx, cy - radius * 0.22f + bob, cx + radius * 0.24f, cy + radius * 0.56f)
                    path.close()
                    canvas.drawPath(path, fill)
                    stroke.color = 0xFFFACC15.toInt()
                    stroke.strokeWidth = 6f
                    canvas.drawLine(cx - radius * 0.46f, cy - radius * 0.26f - bob, cx + radius * 0.46f, cy + radius * 0.22f + bob, stroke)
                }
            }
            GameKind.COASTER_RUSH -> {
                val coasterAssets = CoasterRushAssets.load(context)
                val coasterBmp = coasterAssets.coaster
                if (coasterBmp != null) {
                    coasterAssets.sparkles?.let { spBmp ->
                        spriteRect.set(cx - radius * 0.72f, cy - radius * 0.72f - bob * 0.4f, cx - radius * 0.16f, cy - radius * 0.16f - bob * 0.4f)
                        canvas.drawBitmap(spBmp, null, spriteRect, bitmapPaint)
                    }
                    coasterAssets.fire?.let { fireBmp ->
                        spriteRect.set(cx + radius * 0.24f, cy - radius * 0.68f, cx + radius * 0.72f, cy - radius * 0.20f)
                        canvas.drawBitmap(fireBmp, null, spriteRect, bitmapPaint)
                    }
                    canvas.withSave {
                        translate(cx, cy + radius * 0.06f + bob * 0.5f)
                        spriteRect.set(-radius * 0.62f, -radius * 0.62f, radius * 0.62f, radius * 0.62f)
                        drawBitmap(coasterBmp, null, spriteRect, bitmapPaint)
                    }
                    coasterAssets.ticket?.let { ticketBmp ->
                        canvas.withSave {
                            translate(cx + radius * 0.36f, cy + radius * 0.36f - bob * 0.5f)
                            rotate(-14f)
                            spriteRect.set(-radius * 0.28f, -radius * 0.28f, radius * 0.28f, radius * 0.28f)
                            drawBitmap(ticketBmp, null, spriteRect, bitmapPaint)
                        }
                    }
                } else {
                    stroke.color = 0xFFFB923C.toInt()
                    stroke.strokeWidth = 8f
                    canvas.drawArc(cx - radius * 0.66f, cy - radius * 0.10f, cx + radius * 0.66f, cy + radius * 0.72f, 195f, 150f, false, stroke)
                    fill.color = 0xFFFACC15.toInt()
                    rect.set(cx - radius * 0.26f, cy - radius * 0.24f + bob, cx + radius * 0.26f, cy + radius * 0.08f + bob)
                    canvas.drawRoundRect(rect, 10f, 10f, fill)
                    stroke.color = Color.WHITE
                    stroke.strokeWidth = 5f
                    canvas.drawLine(cx - radius * 0.16f, cy - radius * 0.24f + bob, cx - radius * 0.28f, cy - radius * 0.48f + bob, stroke)
                    canvas.drawLine(cx + radius * 0.16f, cy - radius * 0.24f + bob, cx + radius * 0.28f, cy - radius * 0.48f + bob, stroke)
                }
            }
            GameKind.REEF_DIVE -> {
                val reefAssets = ReefDiveAssets.load(context)
                // Ocean teal lagoon base + photorealistic giant clam & translucent crystal jellyfish + sea pearl
                fill.color = 0xFF0F766E.toInt()
                rect.set(cx - radius * 0.72f, cy + radius * 0.14f, cx + radius * 0.72f, cy + radius * 0.72f)
                canvas.drawArc(rect, 180f, 180f, true, fill)

                val clamBmp = reefAssets.realClam
                val jellyBmp = reefAssets.realJellyfish
                if (clamBmp != null && jellyBmp != null) {
                    canvas.withSave {
                        translate(cx + radius * 0.24f, cy - radius * 0.20f - bob * 0.6f)
                        rotate(8f)
                        spriteRect.set(-radius * 0.34f, -radius * 0.44f, radius * 0.34f, radius * 0.44f)
                        bitmapPaint.alpha = 235
                        drawBitmap(jellyBmp, null, spriteRect, bitmapPaint)
                        bitmapPaint.alpha = 255
                    }
                    canvas.withSave {
                        translate(cx - radius * 0.12f, cy + radius * 0.14f + bob * 0.4f)
                        spriteRect.set(-radius * 0.46f, -radius * 0.38f, radius * 0.46f, radius * 0.38f)
                        drawBitmap(clamBmp, null, spriteRect, bitmapPaint)
                    }
                    // Luminous rising pearl beside the clam
                    fill.color = 0x557DD3FC
                    canvas.drawCircle(cx - radius * 0.48f, cy - radius * 0.26f - bob, radius * 0.16f, fill)
                    fill.color = 0xFFF0F9FF.toInt()
                    canvas.drawCircle(cx - radius * 0.48f, cy - radius * 0.26f - bob, radius * 0.11f, fill)
                    stroke.color = 0xFF5EEAD4.toInt()
                    stroke.strokeWidth = 3.5f
                    canvas.drawCircle(cx + radius * 0.50f, cy + radius * 0.22f, radius * 0.08f, stroke)
                } else {
                    ArcadeArt.drawStar(canvas, cx - radius * 0.24f, cy - radius * 0.10f + bob, radius * 0.26f, radius * 0.12f, 0xFFFACC15.toInt(), Color.WHITE, 3f)
                    fill.color = 0xFFE0F2FE.toInt()
                    canvas.drawCircle(cx + radius * 0.28f, cy - radius * 0.22f - bob, radius * 0.18f, fill)
                    stroke.color = 0xFF5EEAD4.toInt()
                    stroke.strokeWidth = 4f
                    canvas.drawCircle(cx + radius * 0.42f, cy + radius * 0.16f, radius * 0.09f, stroke)
                }
            }
            GameKind.FRUIT_NINJA -> {
                val assets = FruitPunchAssets.load(context)
                val melon = assets.watermelon
                if (melon != null) {
                    assets.splats.firstOrNull()?.let { splat ->
                        bitmapPaint.colorFilter = fruitSplatFilter
                        bitmapPaint.alpha = 140
                        spriteRect.set(cx - radius * 0.78f, cy - radius * 0.78f, cx + radius * 0.78f, cy + radius * 0.78f)
                        canvas.drawBitmap(splat, null, spriteRect, bitmapPaint)
                        bitmapPaint.colorFilter = null
                        bitmapPaint.alpha = 255
                    }
                    assets.pineapple?.let { pine ->
                        canvas.withSave {
                            translate(cx - radius * 0.30f, cy - radius * 0.14f - bob * 0.4f)
                            rotate(-14f)
                            spriteRect.set(-radius * 0.42f, -radius * 0.42f, radius * 0.42f, radius * 0.42f)
                            drawBitmap(pine, null, spriteRect, bitmapPaint)
                        }
                    }
                    canvas.withSave {
                        translate(cx + radius * 0.22f, cy + radius * 0.08f + bob)
                        rotate(10f)
                        spriteRect.set(-radius * 0.46f, -radius * 0.46f, radius * 0.46f, radius * 0.46f)
                        drawBitmap(melon, null, spriteRect, bitmapPaint)
                    }
                    stroke.color = 0xFFFACC15.toInt()
                    stroke.strokeWidth = 7f
                    canvas.drawLine(cx - radius * 0.54f, cy - radius * 0.46f, cx + radius * 0.56f, cy + radius * 0.20f, stroke)
                } else {
                    // Sliced watermelon half + glowing diagonal katana slash
                    fill.color = 0xFF16A34A.toInt()
                    rect.set(cx - radius * 0.56f, cy - radius * 0.10f + bob, cx + radius * 0.42f, cy + radius * 0.60f + bob)
                    canvas.drawArc(rect, 0f, 180f, true, fill)
                    fill.color = 0xFFEF4444.toInt()
                    rect.set(cx - radius * 0.44f, cy - radius * 0.04f + bob, cx + radius * 0.30f, cy + radius * 0.48f + bob)
                    canvas.drawArc(rect, 0f, 180f, true, fill)
                    stroke.color = 0xFFFACC15.toInt()
                    stroke.strokeWidth = 8f
                    canvas.drawLine(cx - radius * 0.52f, cy - radius * 0.48f, cx + radius * 0.56f, cy + radius * 0.18f, stroke)
                }
            }
            GameKind.SOCCER_GOALIE -> {
                val assets = SoccerGoalieAssets.load(context)
                val ball = assets.ballSoccer
                stroke.color = Color.WHITE
                stroke.strokeWidth = 6f
                canvas.drawLine(cx - radius * 0.56f, cy - radius * 0.44f, cx + radius * 0.56f, cy - radius * 0.44f, stroke)
                canvas.drawLine(cx - radius * 0.56f, cy - radius * 0.44f, cx - radius * 0.56f, cy + radius * 0.24f, stroke)
                canvas.drawLine(cx + radius * 0.56f, cy - radius * 0.44f, cx + radius * 0.56f, cy + radius * 0.24f, stroke)
                if (ball != null) {
                    stroke.color = 0xCC4ADE80.toInt()
                    stroke.strokeWidth = 5f
                    canvas.drawCircle(cx, cy + radius * 0.08f + bob, radius * 0.44f, stroke)
                    assets.fxStar?.let { star ->
                        bitmapPaint.alpha = 200
                        spriteRect.set(cx + radius * 0.12f, cy - radius * 0.42f - bob, cx + radius * 0.56f, cy + radius * 0.02f - bob)
                        canvas.drawBitmap(star, null, spriteRect, bitmapPaint)
                        bitmapPaint.alpha = 255
                    }
                    canvas.withSave {
                        translate(cx, cy + radius * 0.08f + bob)
                        rotate(t * 90f)
                        spriteRect.set(-radius * 0.36f, -radius * 0.36f, radius * 0.36f, radius * 0.36f)
                        drawBitmap(ball, null, spriteRect, bitmapPaint)
                    }
                } else {
                    fill.color = Color.WHITE
                    canvas.drawCircle(cx, cy + radius * 0.06f + bob, radius * 0.34f, fill)
                    fill.color = 0xFF0F172A.toInt()
                    canvas.drawCircle(cx, cy + radius * 0.06f + bob, radius * 0.12f, fill)
                    stroke.color = 0xFF4ADE80.toInt()
                    stroke.strokeWidth = 5f
                    canvas.drawCircle(cx, cy + radius * 0.06f + bob, radius * 0.44f, stroke)
                }
            }
            GameKind.FLOOR_IS_LAVA -> {
                val assets = FloorIsLavaAssets.load(context)
                // Flowing magma base + erupting fire/volcano + sculpted emerald rock + 3D crystal gem
                fill.color = 0xFFDC2626.toInt()
                rect.set(cx - radius * 0.76f, cy + radius * 0.24f, cx + radius * 0.76f, cy + radius * 0.68f)
                canvas.drawRoundRect(rect, 18f, 18f, fill)
                fill.color = 0xFFF97316.toInt()
                rect.set(cx - radius * 0.72f, cy + radius * 0.24f, cx + radius * 0.72f, cy + radius * 0.44f)
                canvas.drawRoundRect(rect, 14f, 14f, fill)
                assets.iconFire?.let { fire ->
                    bitmapPaint.alpha = 215
                    spriteRect.set(cx + radius * 0.14f, cy - radius * 0.68f, cx + radius * 0.66f, cy + radius * 0.02f)
                    canvas.drawBitmap(fire, null, spriteRect, bitmapPaint)
                    bitmapPaint.alpha = 255
                }
                assets.volcano?.let { vol ->
                    spriteRect.set(cx + radius * 0.04f, cy - radius * 0.50f, cx + radius * 0.74f, cy + radius * 0.20f)
                    canvas.drawBitmap(vol, null, spriteRect, bitmapPaint)
                }
                // Chamfered basalt safe rock ledge
                path.reset()
                path.moveTo(cx - radius * 0.48f, cy + radius * 0.02f + bob)
                path.lineTo(cx + radius * 0.28f, cy + radius * 0.02f + bob)
                path.lineTo(cx + radius * 0.38f, cy + radius * 0.20f + bob)
                path.lineTo(cx + radius * 0.30f, cy + radius * 0.36f + bob)
                path.lineTo(cx - radius * 0.50f, cy + radius * 0.36f + bob)
                path.lineTo(cx - radius * 0.58f, cy + radius * 0.20f + bob)
                path.close()
                fill.color = 0xFF374151.toInt()
                canvas.drawPath(path, fill)
                stroke.color = 0xFF4ADE80.toInt()
                stroke.strokeWidth = 5f
                canvas.drawPath(path, stroke)
                val gem = assets.gemSapphire
                if (gem != null) {
                    spriteRect.set(cx - radius * 0.44f, cy - radius * 0.56f - bob, cx + radius * 0.22f, cy + radius * 0.10f - bob)
                    canvas.drawBitmap(gem, null, spriteRect, bitmapPaint)
                } else {
                    ArcadeArt.drawStar(canvas, cx - radius * 0.12f, cy - radius * 0.28f - bob, radius * 0.22f, radius * 0.10f, 0xFFFACC15.toInt())
                }
            }
            GameKind.DINO_STOMP -> {
                val assets = DinoStompAssets.load(context)
                stroke.color = 0xFF84CC16.toInt()
                stroke.strokeWidth = 5f
                rect.set(cx - radius * 0.62f, cy + radius * 0.14f, cx + radius * 0.62f, cy + radius * 0.56f)
                canvas.drawOval(rect, stroke)
                assets.ufo?.let { ufo ->
                    spriteRect.set(cx + radius * 0.08f, cy - radius * 0.64f - bob, cx + radius * 0.68f, cy - radius * 0.04f - bob)
                    canvas.drawBitmap(ufo, null, spriteRect, bitmapPaint)
                }
                assets.fxBoom?.let { boom ->
                    bitmapPaint.alpha = 215
                    spriteRect.set(cx - radius * 0.58f, cy + radius * 0.02f, cx + radius * 0.10f, cy + radius * 0.56f)
                    canvas.drawBitmap(boom, null, spriteRect, bitmapPaint)
                    bitmapPaint.alpha = 255
                }
                val trex = assets.trex
                if (trex != null) {
                    spriteRect.set(cx - radius * 0.52f, cy - radius * 0.48f + bob, cx + radius * 0.28f, cy + radius * 0.32f + bob)
                    canvas.drawBitmap(trex, null, spriteRect, bitmapPaint)
                } else {
                    fill.color = 0xFF84CC16.toInt()
                    canvas.drawCircle(cx, cy + radius * 0.16f + bob, radius * 0.26f, fill)
                    canvas.drawCircle(cx - radius * 0.22f, cy - radius * 0.16f + bob, radius * 0.11f, fill)
                    canvas.drawCircle(cx, cy - radius * 0.24f + bob, radius * 0.11f, fill)
                    canvas.drawCircle(cx + radius * 0.22f, cy - radius * 0.16f + bob, radius * 0.11f, fill)
                }
            }
            GameKind.BALLOON_VOLLEY -> {
                val assets = BalloonVolleyAssets.load(context)
                stroke.color = 0xFFFACC15.toInt()
                stroke.strokeWidth = 5f
                canvas.drawCircle(cx + radius * 0.24f, cy - radius * 0.14f, radius * 0.44f, stroke)
                val balloon = assets.balloon
                val volley = assets.volleyball
                if (balloon != null && volley != null) {
                    spriteRect.set(cx + radius * 0.02f, cy - radius * 0.48f - bob, cx + radius * 0.56f, cy + radius * 0.06f - bob)
                    canvas.drawBitmap(volley, null, spriteRect, bitmapPaint)
                    spriteRect.set(cx - radius * 0.54f, cy - radius * 0.48f + bob, cx + radius * 0.18f, cy + radius * 0.24f + bob)
                    canvas.drawBitmap(balloon, null, spriteRect, bitmapPaint)
                    assets.confettiBall?.let { cb ->
                        spriteRect.set(cx - radius * 0.16f, cy + radius * 0.04f, cx + radius * 0.40f, cy + radius * 0.60f)
                        canvas.drawBitmap(cb, null, spriteRect, bitmapPaint)
                    }
                } else {
                    fill.color = 0xFFF472B6.toInt()
                    canvas.drawCircle(cx - radius * 0.20f, cy - radius * 0.18f + bob, radius * 0.28f, fill)
                    fill.color = 0xFF38BDF8.toInt()
                    canvas.drawCircle(cx + radius * 0.24f, cy - radius * 0.04f - bob, radius * 0.24f, fill)
                    stroke.color = Color.WHITE
                    stroke.strokeWidth = 4f
                    canvas.drawLine(cx - radius * 0.20f, cy + radius * 0.10f + bob, cx - radius * 0.26f, cy + radius * 0.46f, stroke)
                    canvas.drawLine(cx + radius * 0.24f, cy + radius * 0.20f - bob, cx + radius * 0.20f, cy + radius * 0.50f, stroke)
                }
            }
            GameKind.ANIMAL_SAFARI -> {
                val assets = AnimalSafariAssets.load(context)
                fill.color = 0xFF15803D.toInt()
                rect.set(cx - radius * 0.72f, cy + radius * 0.14f, cx + radius * 0.72f, cy + radius * 0.68f)
                canvas.drawArc(rect, 180f, 180f, true, fill)
                val eagle = assets.eagle
                val giraffe = assets.giraffe
                if (eagle != null && giraffe != null) {
                    spriteRect.set(cx + radius * 0.04f, cy - radius * 0.56f, cx + radius * 0.64f, cy + radius * 0.04f)
                    canvas.drawBitmap(giraffe, null, spriteRect, bitmapPaint)
                    spriteRect.set(cx - radius * 0.54f, cy - radius * 0.44f + bob, cx + radius * 0.14f, cy + radius * 0.24f + bob)
                    canvas.drawBitmap(eagle, null, spriteRect, bitmapPaint)
                    assets.camera?.let { cam ->
                        spriteRect.set(cx - radius * 0.18f, cy + radius * 0.04f, cx + radius * 0.40f, cy + radius * 0.62f)
                        canvas.drawBitmap(cam, null, spriteRect, bitmapPaint)
                    }
                } else {
                    ArcadeArt.drawStar(canvas, cx, cy - radius * 0.14f + bob, radius * 0.40f, radius * 0.18f, 0xFFFACC15.toInt(), Color.WHITE, 4f)
                }
            }
            GameKind.FREEZE_DANCE -> {
                fill.color = 0xFFCBD5E1.toInt()
                canvas.drawCircle(cx, cy - radius * 0.22f + bob, radius * 0.32f, fill)
                fill.color = 0xFF38BDF8.toInt()
                canvas.drawCircle(cx - radius * 0.12f, cy - radius * 0.28f + bob, 8f, fill)
                canvas.drawCircle(cx + radius * 0.12f, cy - radius * 0.18f + bob, 8f, fill)
                fill.color = 0xFFF472B6.toInt()
                canvas.drawCircle(cx + radius * 0.02f, cy - radius * 0.35f + bob, 7f, fill)
                ArcadeArt.drawOutlinedText(canvas, "♪  ♫", cx, cy + radius * 0.45f, radius * 0.34f, 0xFFFDE047.toInt(), outlineWidth = 4f)
            }
            GameKind.PENGUIN_PARADE -> {
                // Cozy belly-sliding penguin hero
                fill.color = 0xFF1E293B.toInt()
                canvas.drawCircle(cx - radius * 0.16f, cy + radius * 0.22f + bob, radius * 0.32f, fill)
                fill.color = 0xFFF4F9FF.toInt()
                canvas.drawCircle(cx - radius * 0.16f, cy + radius * 0.30f + bob, radius * 0.21f, fill)
                // Outstretched flippers
                stroke.color = 0xFF1E293B.toInt()
                stroke.strokeWidth = radius * 0.12f
                canvas.drawLine(cx - radius * 0.42f, cy + radius * 0.10f + bob, cx - radius * 0.62f, cy + radius * 0.24f + bob, stroke)
                canvas.drawLine(cx + radius * 0.10f, cy + radius * 0.10f + bob, cx + radius * 0.26f, cy + radius * 0.18f + bob, stroke)
                // Red scarf
                stroke.color = 0xFFEF4444.toInt()
                stroke.strokeWidth = radius * 0.11f
                canvas.drawLine(cx - radius * 0.34f, cy - radius * 0.02f + bob, cx + radius * 0.04f, cy - radius * 0.02f + bob, stroke)
                // Head, catchlight eyes, pointed triangular beak
                fill.color = 0xFF1E293B.toInt()
                canvas.drawCircle(cx - radius * 0.16f, cy - radius * 0.22f + bob, radius * 0.24f, fill)
                fill.color = Color.WHITE
                canvas.drawCircle(cx - radius * 0.24f, cy - radius * 0.26f + bob, radius * 0.06f, fill)
                canvas.drawCircle(cx - radius * 0.08f, cy - radius * 0.26f + bob, radius * 0.06f, fill)
                fill.color = 0xFF0F172A.toInt()
                canvas.drawCircle(cx - radius * 0.23f, cy - radius * 0.26f + bob, radius * 0.03f, fill)
                canvas.drawCircle(cx - radius * 0.07f, cy - radius * 0.26f + bob, radius * 0.03f, fill)
                path.rewind()
                path.moveTo(cx - radius * 0.23f, cy - radius * 0.18f + bob)
                path.lineTo(cx - radius * 0.09f, cy - radius * 0.18f + bob)
                path.lineTo(cx - radius * 0.16f, cy - radius * 0.08f + bob)
                path.close()
                fill.color = 0xFFF59E0B.toInt()
                canvas.drawPath(path, fill)

                // Real-shaped leaping salmon fish next to the penguin
                val fx = cx + radius * 0.42f
                val fy = cy - radius * 0.22f - bob * 0.9f
                val fs = radius * 0.30f
                // Forked tail fin
                path.rewind()
                path.moveTo(fx - fs * 0.55f, fy)
                path.lineTo(fx - fs * 1.15f, fy - fs * 0.48f)
                path.lineTo(fx - fs * 0.90f, fy)
                path.lineTo(fx - fs * 1.15f, fy + fs * 0.48f)
                path.close()
                fill.color = 0xFFEA580C.toInt()
                canvas.drawPath(path, fill)
                // Dorsal fin
                path.rewind()
                path.moveTo(fx - fs * 0.22f, fy - fs * 0.30f)
                path.quadTo(fx + fs * 0.02f, fy - fs * 0.72f, fx + fs * 0.22f, fy - fs * 0.34f)
                path.close()
                canvas.drawPath(path, fill)
                // Tapered fish body
                path.rewind()
                path.moveTo(fx + fs * 0.85f, fy)
                path.cubicTo(fx + fs * 0.55f, fy - fs * 0.50f, fx - fs * 0.25f, fy - fs * 0.48f, fx - fs * 0.65f, fy)
                path.cubicTo(fx - fs * 0.25f, fy + fs * 0.48f, fx + fs * 0.55f, fy + fs * 0.50f, fx + fs * 0.85f, fy)
                path.close()
                fill.color = 0xFFFB923C.toInt()
                canvas.drawPath(path, fill)
                // Eye & catchlight
                fill.color = Color.WHITE
                canvas.drawCircle(fx + fs * 0.44f, fy - fs * 0.08f, fs * 0.14f, fill)
                fill.color = 0xFF0F172A.toInt()
                canvas.drawCircle(fx + fs * 0.46f, fy - fs * 0.08f, fs * 0.08f, fill)
                fill.color = Color.WHITE
                canvas.drawCircle(fx + fs * 0.48f, fy - fs * 0.11f, fs * 0.03f, fill)
            }
            GameKind.METEOR_SHIELD -> {
                val assets = MeteorShieldAssets.load(context)
                val stationBmp = assets.station
                val meteorBmp = assets.meteor
                if (stationBmp != null && meteorBmp != null) {
                    val nowMs = SystemClock.uptimeMillis()
                    // Glowing energy barrier protecting the orbital station
                    stroke.color = 0x5538BDF8
                    stroke.strokeWidth = 15f
                    rect.set(cx - radius * 0.64f, cy - radius * 0.14f, cx + radius * 0.56f, cy + radius * 0.90f)
                    canvas.drawArc(rect, 195f, 150f, false, stroke)
                    stroke.color = 0xFF7DD3FC.toInt()
                    stroke.strokeWidth = 6f
                    canvas.drawArc(rect, 195f, 150f, false, stroke)

                    // Slowly rotating orbital station in lower-left
                    val stX = cx - radius * 0.22f
                    val stY = cy + radius * 0.22f
                    val stSize = radius * 0.66f
                    canvas.withSave {
                        translate(stX, stY)
                        rotate((nowMs % 18_000L) * 0.02f)
                        spriteRect.set(-stSize * 0.5f, -stSize * 0.5f, stSize * 0.5f, stSize * 0.5f)
                        drawBitmap(stationBmp, null, spriteRect, bitmapPaint)
                    }

                    // Fiery tail + tumbling molten meteor in upper-right
                    val mx = cx + radius * 0.25f
                    val my = cy - radius * 0.24f + bob
                    stroke.color = 0x99F97316.toInt()
                    stroke.strokeWidth = radius * 0.26f
                    canvas.drawLine(mx + radius * 0.28f, my - radius * 0.28f, mx, my, stroke)
                    stroke.color = 0xCCFDE047.toInt()
                    stroke.strokeWidth = radius * 0.11f
                    canvas.drawLine(mx + radius * 0.22f, my - radius * 0.22f, mx, my, stroke)
                    val mSize = radius * 0.58f
                    canvas.withSave {
                        translate(mx, my)
                        rotate((nowMs % 6_000L) * 0.06f)
                        spriteRect.set(-mSize * 0.5f, -mSize * 0.5f, mSize * 0.5f, mSize * 0.5f)
                        drawBitmap(meteorBmp, null, spriteRect, bitmapPaint)
                    }

                    // Small repair crystal glint lower-right
                    assets.crystal?.let { cBmp ->
                        val cH = radius * 0.36f
                        val cW = cH * cBmp.width / cBmp.height.coerceAtLeast(1)
                        val cX = cx + radius * 0.42f
                        val cY = cy + radius * 0.30f - bob * 0.7f
                        spriteRect.set(cX - cW * 0.5f, cY - cH * 0.5f, cX + cW * 0.5f, cY + cH * 0.5f)
                        canvas.drawBitmap(cBmp, null, spriteRect, bitmapPaint)
                    }
                } else {
                    stroke.color = 0xFF38BDF8.toInt()
                    stroke.strokeWidth = 9f
                    rect.set(cx - radius * 0.6f, cy - radius * 0.05f, cx + radius * 0.6f, cy + radius * 0.85f)
                    canvas.drawArc(rect, 195f, 150f, false, stroke)
                    fill.color = 0xFFFB923C.toInt()
                    canvas.drawCircle(cx + radius * 0.16f, cy - radius * 0.22f + bob, radius * 0.25f, fill)
                    fill.color = 0xFFFEF08A.toInt()
                    canvas.drawCircle(cx + radius * 0.16f, cy - radius * 0.22f + bob, radius * 0.14f, fill)
                }
            }
            GameKind.ZOMBIE_STREET -> com.activekids.game.motion.StreetZombieArt.draw(
                canvas, context, cx, cy + radius + bob, radius * 2f, 1, SystemClock.uptimeMillis())
            GameKind.DUCK_POND -> com.activekids.game.motion.MallardArt.draw(canvas, context, cx, cy + bob, radius, ((SystemClock.uptimeMillis() / 90) % 8).toInt())
            GameKind.SHAPE_GATE -> {
                stroke.color = 0xFFC084FC.toInt()
                stroke.strokeWidth = 9f
                rect.set(cx - radius * 0.52f, cy - radius * 0.45f, cx + radius * 0.52f, cy + radius * 0.5f)
                canvas.drawRoundRect(rect, 22f, 22f, stroke)
                stroke.color = 0xFF22D3EE.toInt()
                stroke.strokeWidth = 7f
                canvas.drawLine(cx, cy - radius * 0.22f, cx, cy + radius * 0.3f, stroke)
                canvas.drawLine(cx - radius * 0.35f, cy - radius * 0.1f, cx + radius * 0.35f, cy - radius * 0.1f, stroke)
            }
            GameKind.YOGA_TRAINER -> {
                stroke.color = 0xFF2DD4BF.toInt()
                stroke.strokeWidth = 7f
                canvas.drawCircle(cx, cy, radius * 0.66f, stroke)
                // Lotus + balanced tree pose icon
                fill.color = 0xFF99F6E4.toInt()
                canvas.drawCircle(cx, cy - radius * 0.42f + bob * 0.6f, radius * 0.13f, fill)
                stroke.color = 0xFF34D399.toInt()
                stroke.strokeWidth = 10f
                canvas.drawLine(cx, cy - radius * 0.26f, cx, cy + radius * 0.14f, stroke)
                canvas.drawLine(cx, cy - radius * 0.16f, cx - radius * 0.36f, cy - radius * 0.45f, stroke)
                canvas.drawLine(cx, cy - radius * 0.16f, cx + radius * 0.36f, cy - radius * 0.45f, stroke)
                canvas.drawLine(cx, cy + radius * 0.14f, cx, cy + radius * 0.54f, stroke)
                canvas.drawLine(cx, cy + radius * 0.14f, cx - radius * 0.26f, cy + radius * 0.30f, stroke)
                canvas.drawLine(cx - radius * 0.26f, cy + radius * 0.30f, cx, cy + radius * 0.38f, stroke)
            }
            GameKind.YOGA_FLOW -> {
                stroke.color = 0x66818CF8
                stroke.strokeWidth = 10f
                canvas.drawCircle(cx, cy, radius * 0.66f, stroke)
                stroke.color = 0xFF38BDF8.toInt()
                stroke.strokeWidth = 10f
                rect.set(cx - radius * 0.66f, cy - radius * 0.66f, cx + radius * 0.66f, cy + radius * 0.66f)
                canvas.drawArc(rect, -90f, 240f, false, stroke)
                // Lotus petals inside clock ring
                fill.color = 0xFF99F6E4.toInt()
                canvas.drawOval(RectF(cx - radius * 0.14f, cy - radius * 0.42f + bob, cx + radius * 0.14f, cy + radius * 0.25f + bob), fill)
                fill.color = 0xAA6EE7B7.toInt()
                canvas.drawOval(RectF(cx - radius * 0.38f, cy - radius * 0.18f + bob, cx - radius * 0.04f, cy + radius * 0.32f + bob), fill)
                canvas.drawOval(RectF(cx + radius * 0.04f, cy - radius * 0.18f + bob, cx + radius * 0.38f, cy + radius * 0.32f + bob), fill)
            }
            GameKind.BEAT_STUDIO -> {
                val eqColors = intArrayOf(0xFF38BDF8.toInt(), 0xFFA78BFA.toInt(), 0xFFF472B6.toInt(), 0xFF34D399.toInt())
                for (i in 0 until 4) {
                    val bx = cx + (i - 1.5f) * radius * 0.34f
                    val barH = radius * (if (i % 2 == 0) 0.55f else 0.78f)
                    fill.color = eqColors[i]
                    rect.set(bx - radius * 0.10f, cy + radius * 0.42f - barH + bob * (if (i % 2 == 0) 0.5f else -0.5f), bx + radius * 0.10f, cy + radius * 0.46f)
                    canvas.drawRoundRect(rect, 8f, 8f, fill)
                }
                stroke.color = 0xFFFFD166.toInt()
                stroke.strokeWidth = 6f
                canvas.drawCircle(cx, cy, radius * 0.64f, stroke)
                ArcadeArt.drawOutlinedText(canvas, "♪ ♫", cx, cy - radius * 0.28f + bob * 0.5f, radius * 0.34f, 0xFFFFE066.toInt(), outlineWidth = 4f)
            }
            GameKind.MORNING_WORKOUT -> {
                // Warm rising sunrise + rays
                fill.color = 0x55FB923C
                canvas.drawCircle(cx, cy - radius * 0.05f + bob * 0.4f, radius * 0.52f, fill)
                fill.color = 0xFFFBBF24.toInt()
                canvas.drawCircle(cx, cy - radius * 0.05f + bob * 0.4f, radius * 0.34f, fill)
                stroke.color = 0xFFFDE68A.toInt()
                stroke.strokeWidth = 6f
                for (i in 0 until 7) {
                    val a = (-160f + i * (140f / 6f)) * PI.toFloat() / 180f
                    val r0 = radius * 0.44f
                    val r1 = radius * 0.66f
                    canvas.drawLine(
                        cx + cos(a) * r0, cy - radius * 0.05f + sin(a) * r0 + bob * 0.4f,
                        cx + cos(a) * r1, cy - radius * 0.05f + sin(a) * r1 + bob * 0.4f,
                        stroke,
                    )
                }
                // Energetic stretching silhouette over horizon
                fill.color = 0xFFFFFFFF.toInt()
                canvas.drawCircle(cx, cy - radius * 0.16f, radius * 0.11f, fill)
                stroke.color = Color.WHITE
                stroke.strokeWidth = 9f
                canvas.drawLine(cx, cy - radius * 0.04f, cx, cy + radius * 0.28f, stroke)
                canvas.drawLine(cx, cy + radius * 0.05f, cx - radius * 0.34f, cy - radius * 0.26f, stroke)
                canvas.drawLine(cx, cy + radius * 0.05f, cx + radius * 0.34f, cy - radius * 0.26f, stroke)
                canvas.drawLine(cx, cy + radius * 0.28f, cx - radius * 0.22f, cy + radius * 0.58f, stroke)
                canvas.drawLine(cx, cy + radius * 0.28f, cx + radius * 0.22f, cy + radius * 0.58f, stroke)
            }
            GameKind.TAEKWONDO_DOJO -> {
                val tkdAssets = TaekwondoDojoAssets.load(context)
                val pRed = tkdAssets.paddleRed
                val pBlue = tkdAssets.paddleBlue
                val board = tkdAssets.pineBoard
                if (pRed != null && pBlue != null && board != null) {
                    // Subtle warm Korean dojang glow ring
                    fill.color = 0x33F59E0B
                    canvas.drawCircle(cx, cy, radius * 0.80f, fill)

                    // Blond pine breaking board anchored center-bottom
                    canvas.withSave {
                        translate(cx, cy + radius * 0.20f)
                        rotate(-4f)
                        spriteRect.set(-radius * 0.56f, -radius * 0.42f, radius * 0.56f, radius * 0.42f)
                        drawBitmap(board, null, spriteRect, bitmapPaint)
                    }

                    // Crossed photorealistic red & blue Taekwondo kicking paddles
                    canvas.withSave {
                        translate(cx - radius * 0.30f, cy - radius * 0.16f + bob * 0.45f)
                        rotate(-14f)
                        spriteRect.set(-radius * 0.48f, -radius * 0.48f, radius * 0.48f, radius * 0.48f)
                        drawBitmap(pRed, null, spriteRect, bitmapPaint)
                    }
                    canvas.withSave {
                        translate(cx + radius * 0.30f, cy - radius * 0.16f - bob * 0.45f)
                        rotate(14f)
                        spriteRect.set(-radius * 0.48f, -radius * 0.48f, radius * 0.48f, radius * 0.48f)
                        drawBitmap(pBlue, null, spriteRect, bitmapPaint)
                    }

                    // Crisp black belt with gold Dan bar at bottom
                    fill.color = 0xFF111827.toInt()
                    rect.set(cx - radius * 0.58f, cy + radius * 0.52f, cx + radius * 0.58f, cy + radius * 0.68f)
                    canvas.drawRoundRect(rect, 6f, 6f, fill)
                    fill.color = 0xFFF59E0B.toInt()
                    canvas.drawRect(cx + radius * 0.24f, cy + radius * 0.52f, cx + radius * 0.38f, cy + radius * 0.68f, fill)
                    stroke.color = 0xFFF59E0B.toInt()
                    stroke.strokeWidth = 2.5f
                    canvas.drawRoundRect(rect, 6f, 6f, stroke)
                } else {
                    // Fallback silhouette
                    fill.color = 0x44EF4444
                    canvas.drawCircle(cx + radius * 0.34f, cy - radius * 0.14f, radius * 0.30f, fill)
                    stroke.color = 0xFFFACC15.toInt()
                    stroke.strokeWidth = 5f
                    canvas.drawCircle(cx + radius * 0.34f, cy - radius * 0.14f, radius * 0.30f, stroke)
                    fill.color = 0xFFFACC15.toInt()
                    canvas.drawCircle(cx + radius * 0.34f, cy - radius * 0.14f, radius * 0.10f, fill)

                    fill.color = Color.WHITE
                    canvas.drawCircle(cx - radius * 0.20f, cy - radius * 0.34f, radius * 0.11f, fill)
                    stroke.color = Color.WHITE
                    stroke.strokeWidth = 9f
                    canvas.drawLine(cx - radius * 0.18f, cy - radius * 0.22f, cx - radius * 0.05f, cy + radius * 0.12f, stroke)
                    canvas.drawLine(cx - radius * 0.14f, cy - radius * 0.16f, cx + radius * 0.06f, cy - radius * 0.22f, stroke)
                    canvas.drawLine(cx - radius * 0.14f, cy - radius * 0.16f, cx - radius * 0.34f, cy - radius * 0.02f, stroke)
                    canvas.drawLine(cx - radius * 0.05f, cy + radius * 0.12f, cx - radius * 0.18f, cy + radius * 0.54f, stroke)
                    canvas.drawLine(cx - radius * 0.05f, cy + radius * 0.12f, cx + radius * 0.36f, cy - radius * 0.12f, stroke)

                    stroke.color = 0xFFF59E0B.toInt()
                    stroke.strokeWidth = 8f
                    canvas.drawLine(cx - radius * 0.42f, cy + radius * 0.64f, cx + radius * 0.42f, cy + radius * 0.64f, stroke)
                }
            }
        }
    }

    private fun drawBubble(canvas: Canvas, x: Float, y: Float, r: Float, color: Int) {
        fill.color = ColorUtils.setAlphaComponent(color, 130)
        canvas.drawCircle(x, y, r, fill)
        stroke.color = ColorUtils.setAlphaComponent(color, 245)
        stroke.strokeWidth = 5f
        canvas.drawCircle(x, y, r, stroke)
        fill.color = Color.argb(210, 255, 255, 255)
        canvas.drawCircle(x - r * 0.32f, y - r * 0.32f, r * 0.18f, fill)
    }
}
