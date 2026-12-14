package com.activekids.game

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import androidx.core.graphics.ColorUtils
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import kotlin.math.sin

/**
 * Draws the global configurable player-separating divider line(s), perspective play-zone floor mat,
 * back & closest depth boundary lines, live player depth markers, foreground step-back alerts,
 * and Settings-open live calibration preview with zero per-frame allocations.
 */
internal class PlayZoneOverlay {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val floorMatPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lineGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val dashedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        pathEffect = DashPathEffect(floatArrayOf(22f, 16f), 0f)
    }
    private val dividerDashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        pathEffect = DashPathEffect(floatArrayOf(20f, 18f), 0f)
    }
    private val solidStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val tagTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
        textSize = 20f
    }
    private val path = Path()
    private val quadPath = Path()
    private val rect = RectF()
    private val tooCloseSlots = IntArray(4)

    private var cachedMatFarY = Float.NaN
    private var cachedMatNearY = Float.NaN
    private var cachedMatCalibration = false
    private var cachedMatTooClose = false

    fun drawBaseLayer(
        canvas: Canvas,
        layout: PlayZoneLayout,
        markers: List<PlayZonePlayerMarker>,
        calibrationMode: Boolean,
    ) {
        if (!layout.showDividers && !layout.showDepthGuides) return

        val anyTooClose = markers.any { it.status == PlayerDepthStatus.TOO_CLOSE }
        val anyNearBack = markers.any { it.status == PlayerDepthStatus.NEAR_BACK_EDGE }
        val pulse = 0.5f + 0.5f * sin((SystemClock.uptimeMillis() % 1100L) / 1100f * (2f * Math.PI.toFloat()))

        if (layout.showDepthGuides) {
            // 1. Subtle corner/sofa margin shading outside play-zone side boundaries
            val marginAlpha = if (calibrationMode) 95 else 34
            fillPaint.color = Color.argb(marginAlpha, 6, 13, 26)
            canvas.drawRect(0f, layout.farLineY, layout.midLeftX, GameSpace.HEIGHT, fillPaint)
            canvas.drawRect(layout.midRightX, layout.farLineY, GameSpace.WIDTH, GameSpace.HEIGHT, fillPaint)

            // 2. Perspective floor mat inside [farLineY..nearLineY]
            ensureFloorShader(layout.farLineY, layout.nearLineY, calibrationMode, anyTooClose)
            path.rewind()
            path.moveTo(layout.farLeftX, layout.farLineY)
            path.lineTo(layout.farRightX, layout.farLineY)
            path.lineTo(layout.nearRightX, layout.nearLineY)
            path.lineTo(layout.nearLeftX, layout.nearLineY)
            path.close()
            canvas.drawPath(path, floorMatPaint)

            // 3. Per-player colored floor quadrant tints when dividers + multiplayer are enabled
            if (layout.showDividers && layout.playerCount >= 2) {
                val quadAlpha = if (calibrationMode) 38 else 20
                for (slot in 0 until layout.playerCount) {
                    val f0 = slot.toFloat() / layout.playerCount
                    val f1 = (slot + 1).toFloat() / layout.playerCount
                    quadPath.rewind()
                    quadPath.moveTo(layout.dividerAirX(f0), layout.farLineY)
                    quadPath.lineTo(layout.dividerAirX(f1), layout.farLineY)
                    quadPath.lineTo(layout.dividerNearX(f1), layout.nearLineY)
                    quadPath.lineTo(layout.dividerNearX(f0), layout.nearLineY)
                    quadPath.close()
                    fillPaint.color = ColorUtils.setAlphaComponent(Palette.player(slot), quadAlpha)
                    canvas.drawPath(quadPath, fillPaint)
                }
            }

            // 4. Left and right perspective side boundaries
            dashedPaint.strokeWidth = if (calibrationMode) 4f else 3f
            dashedPaint.color = if (calibrationMode) 0xCC7DD3FC.toInt() else 0x807DD3FC.toInt()
            canvas.drawLine(layout.farLeftX, layout.farLineY, layout.nearLeftX, layout.nearLineY, dashedPaint)
            canvas.drawLine(layout.farRightX, layout.farLineY, layout.nearRightX, layout.nearLineY, dashedPaint)

            // 5. Back (Far) detection limit line
            val farBaseColor = when {
                !layout.farLimitEnabled -> 0x6694A3B8.toInt()
                anyNearBack -> 0xFFFACC15.toInt()
                else -> 0xFF38BDF8.toInt()
            }
            val farGlowAlpha = if (calibrationMode) 82 else 46
            lineGlowPaint.color = ColorUtils.setAlphaComponent(farBaseColor, farGlowAlpha)
            lineGlowPaint.strokeWidth = if (calibrationMode) 14f else 10f
            canvas.drawLine(layout.farLeftX, layout.farLineY, layout.farRightX, layout.farLineY, lineGlowPaint)

            dashedPaint.strokeWidth = if (calibrationMode) 5f else 3.5f
            dashedPaint.color = ColorUtils.setAlphaComponent(farBaseColor, if (calibrationMode) 235 else 175)
            canvas.drawLine(layout.farLeftX, layout.farLineY, layout.farRightX, layout.farLineY, dashedPaint)
            drawCornerTicks(canvas, layout.farLeftX, layout.farRightX, layout.farLineY, 18f, farBaseColor, if (calibrationMode) 230 else 170)

            val farLabel = if (layout.farLimitEnabled) {
                tr("MAX DEPTH · ${layout.detectionDepthPercent}%", "عمق بیشینه · ${AppLocale.num(layout.detectionDepthPercent)}٪")
            } else {
                tr("MAX DEPTH · FULL", "عمق بیشینه · کامل")
            }
            val farTagX = if (layout.showDividers && layout.playerCount >= 2) layout.farLeftX + 120f else GameSpace.WIDTH / 2f
            drawLineLabel(canvas, farLabel, farTagX, layout.farLineY - 12f, farBaseColor, calibrationMode)

            // 6. Front (Closest) distance boundary line
            if (layout.nearLimitEnabled) {
                val nearBaseColor = if (anyTooClose) 0xFFFB7185.toInt() else 0xFFFBBF24.toInt()
                val nearGlowAlpha = when {
                    anyTooClose -> (95 + pulse * 85).toInt()
                    calibrationMode -> 90
                    else -> 52
                }
                lineGlowPaint.color = ColorUtils.setAlphaComponent(nearBaseColor, nearGlowAlpha)
                lineGlowPaint.strokeWidth = if (anyTooClose || calibrationMode) 16f else 11f
                canvas.drawLine(layout.nearLeftX, layout.nearLineY, layout.nearRightX, layout.nearLineY, lineGlowPaint)

                solidStrokePaint.color = ColorUtils.setAlphaComponent(nearBaseColor, if (anyTooClose || calibrationMode) 240 else 185)
                solidStrokePaint.strokeWidth = if (anyTooClose || calibrationMode) 5f else 3.5f
                canvas.drawLine(layout.nearLeftX, layout.nearLineY, layout.nearRightX, layout.nearLineY, solidStrokePaint)
                drawCornerTicks(canvas, layout.nearLeftX, layout.nearRightX, layout.nearLineY, -18f, nearBaseColor, if (anyTooClose || calibrationMode) 240 else 180)

                val nearLabel = if (anyTooClose) {
                    tr("STEP BEHIND LINE!", "پشت خط بایستید!")
                } else {
                    tr("CLOSEST LINE · ${layout.closestDepthPercent}%", "نزدیک‌ترین خط · ${AppLocale.num(layout.closestDepthPercent)}٪")
                }
                val nearTagX = if (layout.showDividers && layout.playerCount >= 2) layout.nearLeftX + 135f else GameSpace.WIDTH / 2f
                drawLineLabel(canvas, nearLabel, nearTagX, layout.nearLineY - 12f, nearBaseColor, calibrationMode || anyTooClose)
            } else {
                solidStrokePaint.color = 0x557DD3FC
                solidStrokePaint.strokeWidth = 2.5f
                canvas.drawLine(layout.nearLeftX, layout.nearLineY, layout.nearRightX, layout.nearLineY, solidStrokePaint)
            }
        }

        // 7. Vertical player-separating divider line(s) + floor zone extension + P1/P2 zone tags
        if (layout.showDividers && layout.dividerFractions.isNotEmpty()) {
            val airBottomY = if (layout.showDepthGuides) layout.farLineY else layout.dividerBottomY
            val airGlowAlpha = if (calibrationMode) 70 else 36
            val airCoreAlpha = if (calibrationMode) 215 else 155
            for (fraction in layout.dividerFractions) {
                val airX = layout.dividerAirX(fraction)
                lineGlowPaint.color = Color.argb(airGlowAlpha, 186, 230, 253)
                lineGlowPaint.strokeWidth = if (calibrationMode) 14f else 10f
                canvas.drawLine(airX, layout.dividerTopY, airX, airBottomY, lineGlowPaint)

                dividerDashPaint.color = Color.argb(airCoreAlpha, 224, 242, 254)
                dividerDashPaint.strokeWidth = if (calibrationMode) 4.5f else 3.5f
                canvas.drawLine(airX, layout.dividerTopY, airX, airBottomY, dividerDashPaint)

                if (layout.showDepthGuides) {
                    val nearX = layout.dividerNearX(fraction)
                    lineGlowPaint.color = Color.argb(if (calibrationMode) 96 else 56, 224, 242, 254)
                    lineGlowPaint.strokeWidth = 12f
                    canvas.drawLine(airX, layout.farLineY, nearX, layout.nearLineY, lineGlowPaint)

                    solidStrokePaint.color = Color.argb(if (calibrationMode) 235 else 185, 224, 242, 254)
                    solidStrokePaint.strokeWidth = if (calibrationMode) 4.5f else 3.5f
                    canvas.drawLine(airX, layout.farLineY, nearX, layout.nearLineY, solidStrokePaint)
                }
            }

            // Player zone tags inside each column
            val zoneLabelY = if (layout.showDepthGuides) (layout.farLineY + 34f).coerceAtMost(layout.nearLineY - 18f) else 222f
            for (slot in 0 until layout.playerCount) {
                val centerFrac = (slot + 0.5f) / layout.playerCount
                val zx = layout.xAtY(centerFrac, zoneLabelY)
                val pColor = Palette.player(slot)
                val zoneTag = tr("P${slot + 1} ZONE", "ناحیه ${AppLocale.playerTag(slot)}")
                if (calibrationMode) {
                    ArcadeArt.drawGlassPill(canvas, zx - 78f, zoneLabelY - 24f, zx + 78f, zoneLabelY + 10f, 14f, 0xCC0D182A.toInt(), pColor, 2f)
                    ArcadeArt.drawOutlinedText(canvas, zoneTag, zx, zoneLabelY, 21f, pColor, outlineWidth = 3f)
                } else {
                    ArcadeArt.drawOutlinedText(
                        canvas,
                        zoneTag,
                        zx,
                        zoneLabelY,
                        20f,
                        ColorUtils.setAlphaComponent(pColor, 185),
                        outlineColor = 0xAA081120.toInt(),
                        outlineWidth = 3f,
                    )
                }
            }
        }

        // 8. Live per-player floor depth rings on the perspective floor mat
        if (layout.showDepthGuides) {
            for (i in markers.indices) {
                val m = markers[i]
                val ringColor = when (m.status) {
                    PlayerDepthStatus.TOO_CLOSE -> 0xFFFB7185.toInt()
                    PlayerDepthStatus.NEAR_BACK_EDGE, PlayerDepthStatus.OUTSIDE_SIDE_ZONE -> 0xFFFACC15.toInt()
                    PlayerDepthStatus.GOOD -> Palette.player(m.slot)
                }
                val ringAlpha = if (calibrationMode) 240 else 190
                rect.set(m.screenX - 44f, m.floorY - 13f, m.screenX + 44f, m.floorY + 13f)
                fillPaint.color = ColorUtils.setAlphaComponent(ringColor, if (calibrationMode) 75 else 48)
                canvas.drawOval(rect, fillPaint)

                solidStrokePaint.color = ColorUtils.setAlphaComponent(ringColor, ringAlpha)
                solidStrokePaint.strokeWidth = if (m.status == PlayerDepthStatus.TOO_CLOSE || calibrationMode) 4f else 3f
                canvas.drawOval(rect, solidStrokePaint)

                fillPaint.color = ColorUtils.setAlphaComponent(Color.WHITE, ringAlpha)
                canvas.drawCircle(m.screenX, m.floorY, 5f, fillPaint)

                if (calibrationMode) {
                    ArcadeArt.drawOutlinedText(canvas, AppLocale.playerTag(m.slot), m.screenX, m.floorY - 18f, 19f, ringColor, outlineWidth = 3f)
                }
            }
        }
    }

    fun drawForegroundAlerts(
        canvas: Canvas,
        layout: PlayZoneLayout,
        markers: List<PlayZonePlayerMarker>,
    ) {
        if (!layout.showDepthGuides || !layout.nearLimitEnabled) return
        var count = 0
        for (i in markers.indices) {
            if (markers[i].status == PlayerDepthStatus.TOO_CLOSE && count < tooCloseSlots.size) {
                tooCloseSlots[count++] = markers[i].slot
            }
        }
        if (count == 0) return

        val msg = when {
            layout.playerCount <= 1 && count == 1 -> tr("⚠ TOO CLOSE — STEP BACK", "⚠ خیلی نزدیک هستید — عقب بروید")
            count == 1 -> tr("⚠ P${tooCloseSlots[0] + 1} TOO CLOSE — STEP BACK", "⚠ ${AppLocale.playerTag(tooCloseSlots[0])} خیلی نزدیک است — عقب بروید")
            count == 2 -> tr(
                "⚠ P${tooCloseSlots[0] + 1} & P${tooCloseSlots[1] + 1} TOO CLOSE — STEP BACK",
                "⚠ ${AppLocale.playerTag(tooCloseSlots[0])} و ${AppLocale.playerTag(tooCloseSlots[1])} خیلی نزدیک‌اند — عقب بروید",
            )
            else -> tr("⚠ STEP BACK BEHIND THE FRONT LINE", "⚠ به پشت خط جلو برگردید")
        }
        val cx = GameSpace.WIDTH / 2f
        val cy = (layout.nearLineY - 76f).coerceIn(720f, 940f)
        val halfW = if (msg.length > 30) 315f else 265f
        ArcadeArt.drawGlassPill(canvas, cx - halfW, cy - 28f, cx + halfW, cy + 28f, 22f, 0xEC3B0C18.toInt(), 0xFFFB7185.toInt(), 3.5f)
        ArcadeArt.drawOutlinedText(canvas, msg, cx, cy + 10f, 27f, 0xFFFFE4E6.toInt(), outlineWidth = 4f)
    }

    fun drawCalibrationOverlay(
        canvas: Canvas,
        layout: PlayZoneLayout,
        markers: List<PlayZonePlayerMarker>,
        untrackedMarkers: List<UntrackedPoseMarker>,
    ) {
        // 1. Muted ghost markers for untracked passersby / out-of-range people
        for (i in untrackedMarkers.indices) {
            val u = untrackedMarkers[i]
            solidStrokePaint.color = 0xAA94A3B8.toInt()
            solidStrokePaint.strokeWidth = 3f
            fillPaint.color = 0x441E293B
            canvas.drawCircle(u.screenX, u.screenY, 24f, fillPaint)
            canvas.drawCircle(u.screenX, u.screenY, 24f, solidStrokePaint)
            val halfW = (u.reason.length * 6.4f + 22f).coerceIn(92f, 175f)
            val pillY = (u.screenY - 46f).coerceIn(135f, GameSpace.HEIGHT - 55f)
            ArcadeArt.drawGlassPill(canvas, u.screenX - halfW, pillY - 18f, u.screenX + halfW, pillY + 12f, 12f, 0xCC0F172A.toInt(), 0xAA94A3B8.toInt(), 2f)
            ArcadeArt.drawOutlinedText(canvas, u.reason, u.screenX, pillY + 3f, 18f, 0xFFCBD5E1.toInt(), outlineWidth = 3f)
        }

        // 2. Per-player live calibration status pills above tracked players
        for (i in markers.indices) {
            val m = markers[i]
            val tag = AppLocale.playerTag(m.slot)
            val (label, col) = when (m.status) {
                PlayerDepthStatus.TOO_CLOSE -> tr("$tag · STEP BACK", "$tag · عقب برو") to 0xFFFB7185.toInt()
                PlayerDepthStatus.NEAR_BACK_EDGE -> tr("$tag · NEAR BACK EDGE", "$tag · نزدیک خط عقب") to 0xFFFACC15.toInt()
                PlayerDepthStatus.OUTSIDE_SIDE_ZONE -> tr("$tag · MOVE TO CENTER", "$tag · بیا وسط") to 0xFFFACC15.toInt()
                PlayerDepthStatus.GOOD -> tr("$tag · IN ZONE ✓", "$tag · در ناحیه ✓") to 0xFF4ADE80.toInt()
            }
            val py = (m.headY - 82f).coerceIn(145f, GameSpace.HEIGHT - 95f)
            val halfW = (label.length * 6.8f + 22f).coerceIn(105f, 175f)
            val px = m.headX.coerceIn(halfW + 16f, GameSpace.WIDTH - halfW - 16f)
            ArcadeArt.drawGlassPill(canvas, px - halfW, py - 22f, px + halfW, py + 12f, 14f, 0xE60B1528.toInt(), col, 2.5f)
            ArcadeArt.drawOutlinedText(canvas, label, px, py + 2f, 20f, col, outlineWidth = 3f)
        }

        // 3. Top header + live readout bar
        val cx = GameSpace.WIDTH / 2f
        ArcadeArt.drawGlassPill(canvas, cx - 390f, 18f, cx + 390f, 96f, 26f, 0xEA0B162C.toInt(), 0xFF38BDF8.toInt(), 3f)
        ArcadeArt.drawOutlinedText(
            canvas,
            tr("PLAY ZONE SETUP  •  Adjusting Settings on Phone", "تنظیم ناحیه بازی  •  در حال ویرایش روی گوشی"),
            cx, 66f, 30f, Color.WHITE, outlineWidth = 4f,
        )

        val farTxt = if (layout.farLimitEnabled) "${AppLocale.num(layout.detectionDepthPercent)}${tr("%", "٪")}" else tr("Full", "کامل")
        val nearTxt = if (layout.nearLimitEnabled) "${AppLocale.num(layout.closestDepthPercent)}${tr("%", "٪")}" else tr("Off", "خاموش")
        val divTxt = if (layout.showDividers && layout.playerCount >= 2) {
            tr("${layout.playerCount} Zones", "${AppLocale.num(layout.playerCount)} ناحیه")
        } else if (layout.showDividers) {
            tr("1 Zone", "۱ ناحیه")
        } else {
            tr("Off", "خاموش")
        }
        val readout = tr(
            "Dividers: $divTxt   •   Max Depth: $farTxt   •   Closest: $nearTxt",
            "جداکننده: $divTxt   •   عمق: $farTxt   •   نزدیک‌ترین: $nearTxt",
        )
        ArcadeArt.drawGlassPill(canvas, cx - 355f, 108f, cx + 355f, 152f, 18f, 0xDD0D1B30.toInt(), 0xFF7DD3FC.toInt(), 2f)
        ArcadeArt.drawOutlinedText(canvas, readout, cx, 138f, 22f, 0xFFBAE6FD.toInt(), outlineWidth = 3f)
    }

    private fun ensureFloorShader(farY: Float, nearY: Float, calibrationMode: Boolean, anyTooClose: Boolean) {
        if (cachedMatFarY == farY &&
            cachedMatNearY == nearY &&
            cachedMatCalibration == calibrationMode &&
            cachedMatTooClose == anyTooClose &&
            floorMatPaint.shader != null
        ) {
            return
        }
        cachedMatFarY = farY
        cachedMatNearY = nearY
        cachedMatCalibration = calibrationMode
        cachedMatTooClose = anyTooClose
        val topAlpha = if (calibrationMode) 48 else 22
        val botAlpha = if (anyTooClose) 86 else if (calibrationMode) 72 else 38
        val botRgb = if (anyTooClose) Color.argb(botAlpha, 244, 63, 94) else Color.argb(botAlpha, 45, 212, 191)
        floorMatPaint.shader = LinearGradient(
            0f,
            farY,
            0f,
            nearY,
            Color.argb(topAlpha, 56, 189, 248),
            botRgb,
            Shader.TileMode.CLAMP,
        )
    }

    private fun drawCornerTicks(canvas: Canvas, leftX: Float, rightX: Float, y: Float, dy: Float, color: Int, alpha: Int) {
        solidStrokePaint.color = ColorUtils.setAlphaComponent(color, alpha)
        solidStrokePaint.strokeWidth = 3.5f
        canvas.drawLine(leftX, y, leftX, y + dy, solidStrokePaint)
        canvas.drawLine(rightX, y, rightX, y + dy, solidStrokePaint)
    }

    private fun drawLineLabel(canvas: Canvas, text: String, cx: Float, y: Float, color: Int, prominent: Boolean) {
        val rendered = AppLocale.digits(text)
        tagTextPaint.typeface = DisplayFont.uiBold
        val clampedX = cx.coerceIn(135f, GameSpace.WIDTH - 135f)
        val halfW = (tagTextPaint.measureText(rendered) * 0.5f + 20f).coerceIn(90f, 185f)
        val bgAlpha = if (prominent) 220 else 155
        val borderAlpha = if (prominent) 235 else 155
        ArcadeArt.drawGlassPill(
            canvas,
            clampedX - halfW,
            y - 20f,
            clampedX + halfW,
            y + 8f,
            11f,
            Color.argb(bgAlpha, 11, 21, 40),
            ColorUtils.setAlphaComponent(color, borderAlpha),
            if (prominent) 2.5f else 1.5f,
        )
        tagTextPaint.color = ColorUtils.setAlphaComponent(color, if (prominent) 255 else 210)
        canvas.drawText(rendered, clampedX, y - 1f, tagTextPaint)
    }
}
