package com.activekids.game.motion

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.util.Log
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withSave
import com.activekids.audio.SoundFx
import com.activekids.core.NoticeCenter
import com.activekids.game.ArcadeArt
import com.activekids.game.GameKind
import com.activekids.game.GameSpace
import com.activekids.game.ParticleStyle
import com.activekids.game.difficultyFor
import com.activekids.pose.FrameTransform
import com.activekids.pose.PoseLandmarks
import com.activekids.pose.TrackedPlayer
import com.activekids.settings.AppSettings
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

internal class HorseJumpGame(
    settings: AppSettings,
    sound: SoundFx,
    context: Context? = null,
    roundDurationMs: Long = HorseJumpCourse.DURATION_MS,
) : TimedMotionGame(settings.copy(maxPlayers = 1), sound, roundDurationMs) {
    override val kind = GameKind.HORSE_JUMP
    override val scoreSound: SoundFx.Sfx? = null
    override val showPlayerScorePills = false
    override val showWavePill = false
    override val countdownCaption = "Stand tall. Jump as the fence reaches you."

    private val logic = HorseJumpLogic(
        jumpFraction = settings.runnerJumpPercent / 100f,
        jumpMs = (settings.runnerJumpSeconds * 1000f).toLong().coerceAtLeast(350L),
        difficulty = settings.difficultyFor(GameKind.HORSE_JUMP),
        fences = HorseJumpCourse.fencesWithin(roundDurationMs),
        footLiftFraction = settings.horseFootLiftPercent / 100f,
        footConfirmMs = (settings.horseFootConfirmSeconds * 1000f).toLong(),
    )
    private var videoPlayer: PovVideoPlayer? = context?.let {
        PovVideoPlayer(it, HorseJumpCourse.VIDEO_ASSET, loop = false)
    }

    private var hasStartedPlay = false
    private var lastPose: MotionPose? = null
    private var missingMs = 0L
    private var hoofTimerMs = 0L
    private var lastWindowTickFence = -1
    private var lastFeetVisible = true
    private var loggedRejections = 0
    private val footVisibility = settings.horseFootVisibility

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val rect = RectF()
    private val path = Path()
    private val videoDest = RectF(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT)
    /** Fruit Punch-style see-through footage under a warm dusk wash, so the skeleton stands out on bright turf. */
    private val stage = SeeThroughStage(settings.sceneryOpacityPercent, tint = 0x0B0A06, topAlpha = 0x50, bottomAlpha = 0x90, edgeAlpha = 0x90)
    private val topScrim = LinearGradient(
        0f, 0f, 0f, 165f,
        0xBA050D1A.toInt(), Color.TRANSPARENT, Shader.TileMode.CLAMP,
    )
    private val botScrim = LinearGradient(
        0f, 815f, 0f, GameSpace.HEIGHT,
        Color.TRANSPARENT, 0xB8050D1A.toInt(), Shader.TileMode.CLAMP,
    )
    private val skyFallback = LinearGradient(
        0f, 0f, 0f, 480f,
        0xFF38BDF8.toInt(), 0xFFBAE6FD.toInt(), Shader.TileMode.CLAMP,
    )
    private val turfFallback = LinearGradient(
        0f, 440f, 0f, GameSpace.HEIGHT,
        0xFF3F7D20.toInt(), 0xFF1F4E17.toInt(), Shader.TileMode.CLAMP,
    )

    override val mistakes get() = logic.collisions
    override val playerMistakes get() = mapOf(0 to logic.collisions)
    override val streak get() = logic.streak
    override val feverActive get() = logic.streak >= 3
    override val feverPillLabel get() = if (logic.streak >= 3) "STREAK ×${logic.streak}" else null

    internal val activeCueForSim: HorseCueState?
        get() = logic.activeCueFence(LEAD_CUE_MS)

    /**
     * Ankles blur and lose confidence mid-jump, so they are read at [footVisibility] (usually lower
     * than the general body-point threshold); everything else keeps the normal threshold.
     */
    override fun extractPose(player: TrackedPlayer, transform: FrameTransform, visibility: Float): MotionPose? {
        val pose = super.extractPose(player, transform, visibility) ?: return null
        fun ankle(index: Int): Point? = player.landmarks.getOrNull(index)
            ?.takeIf { it.visibility >= footVisibility && it.x.isFinite() && it.y.isFinite() }
            ?.let { Point(transform.mapX(it.x), transform.mapY(it.y)) }
        val a = ankle(PoseLandmarks.LEFT_ANKLE)
        val b = ankle(PoseLandmarks.RIGHT_ANKLE)
        // MotionPose orders legs by screen position; match each ankle to the nearer hip.
        val (screenLeft, screenRight) = when {
            a != null && b != null -> if (a.x <= b.x) a to b else b to a
            else -> {
                val only = a ?: b
                val leftHipX = pose.leftLeg?.hip?.x ?: pose.hipCenter.x
                val rightHipX = pose.rightLeg?.hip?.x ?: pose.hipCenter.x
                if (only == null) null to null
                else if (kotlin.math.abs(only.x - leftHipX) <= kotlin.math.abs(only.x - rightHipX)) only to null
                else null to only
            }
        }
        return pose.copy(
            leftLeg = (pose.leftLeg ?: Leg(pose.hipCenter, null, null)).copy(ankle = screenLeft, foot = screenLeft),
            rightLeg = (pose.rightLeg ?: Leg(pose.hipCenter, null, null)).copy(ankle = screenRight, foot = screenRight),
        )
    }

    override fun readyToPlay(poses: Map<Int, MotionPose>, dtMs: Long): Boolean {
        val pose = poses[0] ?: poses.values.firstOrNull()
        if (!hasStartedPlay) {
            if (pose == null) return false
            lastPose = pose
            missingMs = 0L
            logic.calibrate(pose)
            return true
        }
        return if (pose != null) {
            lastPose = pose
            missingMs = 0L
            true
        } else {
            missingMs += dtMs
            missingMs < TRACKING_GRACE_MS
        }
    }

    override fun updatePlay(dtMs: Long, poses: Map<Int, MotionPose>): Boolean {
        hasStartedPlay = true
        val pose = poses[0] ?: poses.values.firstOrNull() ?: lastPose ?: return false
        val gained = logic.advance(dtMs, pose)
        if (logic.feetVisible != lastFeetVisible) {
            lastFeetVisible = logic.feetVisible
            if (!lastFeetVisible) {
                Log.w(NoticeCenter.TAG, "[horse-jump] feet out of view; jumps paused until feet are visible elapsedMs=${logic.elapsedMs}")
            }
        }
        scores[0] += gained

        videoPlayer?.setTargetTimeMs(logic.elapsedMs)

        if (logic.rejectedTakeoffs != loggedRejections) {
            loggedRejections = logic.rejectedTakeoffs
            Log.i(NoticeCenter.TAG, "[horse-jump] takeoff rejected: feet did not lift peakFootLift=%.3f elapsedMs=%d".format(logic.lastTakeoffPeakFootLift, logic.elapsedMs))
        }
        if (logic.didJumpThisStep) {
            Log.i(NoticeCenter.TAG, "[horse-jump] jump accepted peakFootLift=%.3f elapsedMs=%d".format(logic.lastTakeoffPeakFootLift, logic.elapsedMs))
            cue(SoundFx.Sfx.JUMP)
            fx.burst(CENTER_X, 900f, ParticleStyle.SPARKLE, 12, 0xFF7DD3FC.toInt(), 280f, 14f, 400L)
        }

        if (!logic.airborne && logic.stumbleMs == 0L) {
            hoofTimerMs += dtMs
            if (hoofTimerMs >= HOOFBEAT_INTERVAL_MS) {
                hoofTimerMs = 0L
                cue(SoundFx.Sfx.HOOFBEAT)
            }
        } else {
            hoofTimerMs = 0L
        }

        val cueState = logic.activeCueFence(LEAD_CUE_MS)
        if (cueState != null && cueState.inJumpWindow && lastWindowTickFence != cueState.fence.number) {
            lastWindowTickFence = cueState.fence.number
            cue(SoundFx.Sfx.TICK)
        }

        for (ev in logic.events) {
            when (ev.type) {
                HorseJumpEventType.CLEARED -> {
                    val isWater = ev.fence?.isWater == true
                    val isPerfect = ev.grade == HorseJumpGrade.PERFECT
                    when {
                        isWater -> cue(SoundFx.Sfx.WATER_SPLASH)
                        isPerfect -> cue(SoundFx.Sfx.PERFECT)
                        else -> cue(SoundFx.Sfx.CLEAR)
                    }
                    val burstColor = if (isWater) 0xFF38BDF8.toInt() else (ev.grade?.color ?: 0xFF4ADE80.toInt())
                    fx.burst(CENTER_X, 460f, ParticleStyle.SPARKLE, 20, burstColor, 380f, 16f, 520L)
                    if (isPerfect) fx.confettiShower(GameSpace.WIDTH, 18)
                    val headline = if (isWater) {
                        "SPLASH! ${ev.grade?.label ?: ""} +${ev.points}"
                    } else {
                        "${ev.grade?.label ?: "CLEAR!"} +${ev.points}"
                    }
                    fx.popup(headline, CENTER_X, 310f, burstColor, 58f, 950L)
                }
                HorseJumpEventType.MISSED -> {
                    fx.shake(18f, 320L)
                    fx.flash(0xFFEF4444.toInt(), 90, 220L)
                    fx.popup("WHOA!", CENTER_X, 330f, 0xFFFCA5A5.toInt(), 58f, 1_100L)
                }
                HorseJumpEventType.STREAK_MILESTONE -> {
                    cue(SoundFx.Sfx.FEVER)
                    fx.confettiShower(GameSpace.WIDTH, 26)
                    fx.popup("GALLOP STREAK ×${ev.streak}!", CENTER_X, 235f, 0xFFFFD166.toInt(), 54f, 1_150L)
                }
                HorseJumpEventType.HEART_RECOVERED -> {
                    cue(SoundFx.Sfx.POWERUP)
                    fx.burst(1630f, 88f, ParticleStyle.SPARKLE, 20, 0xFFFB7185.toInt(), 300f, 15f, 700L)
                    fx.popup("APPLE BONUS!", 1560f, 170f, 0xFFFF8FAB.toInt(), 46f, 1_250L)
                }
            }
        }
        return gained > 0
    }

    override fun drawPlay(canvas: Canvas) {
        val jumpArc = if (logic.airborne) sin(logic.jumpProgress * PI).toFloat().coerceIn(0f, 1f) else 0f
        val zoom = 1f + jumpArc * 0.024f

        stage.scenery(canvas) {
            canvas.withSave {
                if (zoom > 1.001f) scale(zoom, zoom, CENTER_X, 440f)
                val drawn = videoPlayer?.drawFrame(canvas, videoDest, bitmapPaint) == true
                if (!drawn) {
                    drawFallbackRideScene(canvas, jumpArc)
                }
            }
        }
        stage.shade(canvas)

        if (logic.stumbleMs > 0L) {
            val alpha = ((logic.stumbleMs / 450f) * 90f).toInt().coerceIn(0, 90)
            paint.color = Color.argb(alpha, 239, 68, 68)
            canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        }

        paint.shader = topScrim
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, 165f, paint)
        paint.shader = botScrim
        canvas.drawRect(0f, 815f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        paint.shader = null

        drawJumpCue(canvas)
        drawJumpMeter(canvas)
        drawCourseProgress(canvas)
        drawFeetHint(canvas)
    }

    /** Jumps only count when the feet leave the floor, so say so when that's why nothing happened. */
    private fun drawFeetHint(canvas: Canvas) {
        val text = when {
            !logic.feetVisible -> "Step back so the camera can see your feet!"
            logic.feetPlantedHintMs > 0L -> "Jump with your feet, not just your arms!"
            else -> return
        }
        ArcadeArt.drawOutlinedText(canvas, text, CENTER_X, 760f, 50f, 0xFFFFE066.toInt(), outlineWidth = 5f)
    }

    override fun release() {
        videoPlayer?.release()
        videoPlayer = null
    }

    private fun drawJumpCue(canvas: Canvas) {
        val cue = logic.activeCueFence(LEAD_CUE_MS) ?: return
        val fence = cue.fence
        val total = logic.fences.size
        val badgeColor = when {
            fence.isWater -> 0xFF38BDF8.toInt()
            fence.isCombo -> 0xFFFBBF24.toInt()
            else -> 0xFF4ADE80.toInt()
        }
        val tagPrefix = if (fence.isWater) "WATER JUMP" else "FENCE ${fence.number}/$total"
        val bannerText = "$tagPrefix • ${fence.label.uppercase()}"
        ArcadeArt.drawGlassPill(canvas, CENTER_X - 285f, 122f, CENTER_X + 285f, 166f, 18f, 0xCC0A1526.toInt(), badgeColor, 2.5f)
        ArcadeArt.drawOutlinedText(canvas, bannerText, CENTER_X, 152f, 23f, Color.WHITE, outlineWidth = 3f)

        val ringCy = 410f
        val baseR = 92f
        val approachingFrac = ((LEAD_CUE_MS - cue.msUntilTakeoff).toFloat() / LEAD_CUE_MS).coerceIn(0f, 1.35f)
        val outerR = baseR + (1f - approachingFrac.coerceAtMost(1f)) * 125f

        if (cue.inJumpWindow) {
            val pulse = 1f + 0.08f * abs(sin(logic.elapsedMs / 85.0)).toFloat()
            val fillCol = if (fence.isWater) 0x5538BDF8 else 0x554ADE80
            val ringCol = if (fence.isWater) 0xFF7DD3FC.toInt() else 0xFF4ADE80.toInt()
            paint.color = fillCol
            canvas.drawCircle(CENTER_X, ringCy, baseR * pulse, paint)
            strokePaint.color = ringCol
            strokePaint.strokeWidth = 10f
            canvas.drawCircle(CENTER_X, ringCy, baseR * pulse, strokePaint)
            strokePaint.color = Color.WHITE
            strokePaint.strokeWidth = 4f
            canvas.drawCircle(CENTER_X, ringCy, outerR.coerceAtLeast(baseR * 0.86f), strokePaint)

            // Upward chevron arrow above ring
            val bob = sin(logic.elapsedMs / 90.0).toFloat() * 8f
            strokePaint.color = 0xFFFFE066.toInt()
            strokePaint.strokeWidth = 10f
            path.rewind()
            path.moveTo(CENTER_X - 36f, ringCy - 18f + bob)
            path.lineTo(CENTER_X, ringCy - 52f + bob)
            path.lineTo(CENTER_X + 36f, ringCy - 18f + bob)
            canvas.drawPath(path, strokePaint)

            val actionText = if (fence.isWater) "SPLASH JUMP!" else "JUMP!"
            if (hints.show(if (fence.isWater) "horse-splash" else "horse-jump", fence)) {
                ArcadeArt.drawDisplayText(canvas, actionText, CENTER_X, ringCy + 34f, 52f, 0xFFFFF3B0.toInt(), outlineWidth = 6f)
            }
        } else {
            val secLeft = ((cue.msUntilTakeoff + 499L) / 1000L).coerceAtLeast(1L)
            paint.color = 0x330B1424
            canvas.drawCircle(CENTER_X, ringCy, baseR, paint)
            strokePaint.color = ColorUtils.setAlphaComponent(0xFFFACC15.toInt(), 210)
            strokePaint.strokeWidth = 6f
            canvas.drawCircle(CENTER_X, ringCy, baseR, strokePaint)
            strokePaint.color = ColorUtils.setAlphaComponent(badgeColor, 185)
            strokePaint.strokeWidth = 5f
            canvas.drawCircle(CENTER_X, ringCy, outerR, strokePaint)
            if (hints.show("horse-get-ready", fence)) {
                ArcadeArt.drawDisplayText(canvas, "GET READY", CENTER_X, ringCy - 2f, 30f, 0xFFFDE68A.toInt(), outlineWidth = 4f)
                ArcadeArt.drawOutlinedText(canvas, "in ${secLeft}s", CENTER_X, ringCy + 36f, 28f, Color.WHITE, outlineWidth = 4f)
            }
        }
    }

    private fun drawJumpMeter(canvas: Canvas) {
        val l = 28f
        val t = 836f
        val r = 276f
        val b = 1054f
        val airborne = logic.airborne
        val border = if (airborne) 0xFF4ADE80.toInt() else 0xFF38BDF8.toInt()
        ArcadeArt.drawGlassPill(canvas, l, t, r, b, 26f, 0xCC0A1526.toInt(), border, 3f)
        ArcadeArt.drawDisplayText(canvas, if (airborne) "AIRBORNE!" else "JUMP METER", (l + r) * 0.5f, t + 36f, 22f, border, outlineWidth = 3f)

        val barL = l + 36f
        val barR = l + 76f
        val barT = t + 54f
        val barB = b - 24f
        val barH = barB - barT

        paint.color = 0xAA08101E.toInt()
        rect.set(barL, barT, barR, barB)
        canvas.drawRoundRect(rect, 12f, 12f, paint)

        val fillFrac = logic.liveLiftFraction.coerceIn(0f, 1f)
        val fillTop = barB - barH * fillFrac
        if (fillFrac > 0.02f) {
            paint.color = if (airborne || fillFrac >= 0.95f) 0xFF4ADE80.toInt() else 0xFF38BDF8.toInt()
            rect.set(barL + 4f, fillTop, barR - 4f, barB - 4f)
            canvas.drawRoundRect(rect, 9f, 9f, paint)
        }

        // Jump threshold marker line near top of meter
        val threshY = barT + barH * 0.15f
        strokePaint.color = 0xFFFACC15.toInt()
        strokePaint.strokeWidth = 3.5f
        canvas.drawLine(barL - 8f, threshY, barR + 8f, threshY, strokePaint)

        // Small bobbing rider silhouette indicator beside the bar
        val riderCx = (barR + r) * 0.5f
        val riderLift = (barH - 42f) * (if (airborne) sin(logic.jumpProgress * PI).toFloat() else fillFrac * 0.65f)
        val riderY = barB - 20f - riderLift
        paint.color = if (airborne) 0xFF4ADE80.toInt() else 0xFFBAE6FD.toInt()
        canvas.drawCircle(riderCx, riderY - 22f, 13f, paint)
        strokePaint.color = paint.color
        strokePaint.strokeWidth = 7f
        canvas.drawLine(riderCx, riderY - 10f, riderCx, riderY + 14f, strokePaint)
        canvas.drawLine(riderCx - 16f, riderY - 4f, riderCx + 16f, riderY - 4f, strokePaint)
        if (!hints.exhausted("horse-jump")) ArcadeArt.drawOutlinedText(canvas, "HOP ↑", riderCx, b - 18f, 20f, Color.WHITE, outlineWidth = 3f)
    }

    private fun drawCourseProgress(canvas: Canvas) {
        val total = logic.fences.size
        if (total == 0) return
        val cleared = logic.clearedCount
        val currentIdx = minOf(logic.nextFenceIndex + 1, total)
        val l = 1368f
        val t = 936f
        val r = 1892f
        val b = 1054f
        ArcadeArt.drawGlassPill(canvas, l, t, r, b, 24f, 0xCC0A1526.toInt(), 0x884ADE80.toInt(), 2.5f)
        ArcadeArt.drawOutlinedText(canvas, "FENCE $currentIdx / $total", l + 24f, t + 40f, 24f, Color.WHITE, Paint.Align.LEFT, outlineWidth = 3f)
        ArcadeArt.drawOutlinedText(canvas, "CLEARED: $cleared   ★ ${logic.perfectCount}", r - 24f, t + 40f, 22f, 0xFFFACC15.toInt(), Paint.Align.RIGHT, outlineWidth = 3f)

        val dotSpan = (r - 48f) - (l + 24f)
        val step = if (total > 1) dotSpan / (total - 1) else 0f
        val dotY = b - 34f
        for (i in 0 until total) {
            val dx = l + 36f + i * step
            val st = logic.fenceStatuses[i]
            paint.color = when (st) {
                HorseFenceStatus.PERFECT -> 0xFFFACC15.toInt()
                HorseFenceStatus.CLEARED -> 0xFF4ADE80.toInt()
                HorseFenceStatus.MISSED -> 0xFFEF4444.toInt()
                HorseFenceStatus.UPCOMING -> if (i == logic.nextFenceIndex) Color.WHITE else 0x5564748B
            }
            val rad = if (i == logic.nextFenceIndex) 8.5f else 6f
            canvas.drawCircle(dx, dotY, rad, paint)
        }
    }

    private fun drawFallbackRideScene(canvas: Canvas, jumpArc: Float) {
        paint.shader = skyFallback
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, 470f, paint)
        paint.shader = turfFallback
        canvas.drawRect(0f, 470f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        paint.shader = null

        val gallopBob = abs(sin(logic.elapsedMs / 150.0)).toFloat() * 14f
        val fenceScale = (1f - ((logic.activeCueFence(LEAD_CUE_MS)?.msUntilTakeoff ?: 2600L).toFloat() / LEAD_CUE_MS)).coerceIn(0f, 1f)
        if (fenceScale > 0.05f) {
            val fw = 120f + fenceScale * 480f
            val fh = 38f + fenceScale * 150f
            val fy = 490f + fenceScale * 260f
            paint.color = 0xFF6B3E26.toInt()
            rect.set(CENTER_X - fw * 0.5f, fy - fh, CENTER_X + fw * 0.5f, fy)
            canvas.drawRoundRect(rect, 12f, 12f, paint)
            paint.color = 0xFFE2E8F0.toInt()
            rect.set(CENTER_X - fw * 0.46f, fy - fh * 0.72f, CENTER_X + fw * 0.46f, fy - fh * 0.56f)
            canvas.drawRect(rect, paint)
        }

        // Horse neck + ears centered at bottom foreground
        val hx = CENTER_X
        val hy = GameSpace.HEIGHT - gallopBob - jumpArc * 75f
        paint.color = 0xFFE2E8F0.toInt()
        path.rewind()
        path.moveTo(hx - 150f, GameSpace.HEIGHT + 20f)
        path.quadTo(hx - 115f, hy - 210f, hx, hy - 255f)
        path.quadTo(hx + 115f, hy - 210f, hx + 150f, GameSpace.HEIGHT + 20f)
        path.close()
        canvas.drawPath(path, paint)

        // Pointed horse ears
        for (side in -1..1 step 2) {
            val ex = hx + side * 62f
            path.rewind()
            path.moveTo(ex - 26f, hy - 215f)
            path.lineTo(ex + side * 12f, hy - 345f)
            path.lineTo(ex + 26f, hy - 215f)
            path.close()
            canvas.drawPath(path, paint)
        }
    }

    private companion object {
        const val CENTER_X = GameSpace.WIDTH / 2f
        const val TRACKING_GRACE_MS = 1_500L
        const val HOOFBEAT_INTERVAL_MS = 440L
        const val LEAD_CUE_MS = 2_600L
    }
}
